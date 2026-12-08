package com.bitfactory.slopswipekeyboard.decoder

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * SHARK2-style dictionary decoder, ported from swipe_decoder/geometry.py + decoder.py.
 * Pure logic (no Android, no I/O). Input points are in key-width units, same frame as [KedmaneeLayout].
 *
 *   score = exp(-(alpha*loc + beta*shape)) * (1 + user_boost) * freq_weight
 */
data class DecoderConfig(
    val nPoints: Int = 50,
    val alpha: Double = 1.0,
    val beta: Double = 1.0,
    val locRadius: Double = 0.5,
    val pruneRadius: Double = 1.75,
    val shapeSize: Double = 1.0,
    val freqFloor: Double = 0.3,
    val defaultUserBoost: Double = 4.0,
    val minKeys: Int = 2,
    val minPathLength: Double = 0.5,
)

class WordEntry(val word: String, val freq: Long)

/** boost == null -> [DecoderConfig.defaultUserBoost] */
class UserWord(val word: String, val boost: Double?)

class Candidate(
    val word: String, val loc: Double, val shape: Double, val cost: Double, val pathScore: Double,
    val boostFactor: Double, val freq: Long, val freqWeight: Double, val score: Double, val isUser: Boolean,
)

class DecodeResult(val candidates: List<Candidate>, val prunedCount: Int)

/** Resampled templates for a set of words, flat arrays so a 60k dictionary stays ~25 MB. */
private class WordIndex(
    val words: Array<String>, val tpl: FloatArray, val first: IntArray, val last: IntArray, val freq: LongArray,
) {
    val size get() = words.size
}

private class Snapshot(
    val main: WordIndex, val mainBoost: FloatArray, val mainIsUser: BooleanArray,
    val extra: WordIndex, val extraBoost: FloatArray, val fmax: Long,
)

class SwipeDecoder(val layout: SwipeLayout, val config: DecoderConfig = DecoderConfig()) {
    @Volatile private var snap: Snapshot? = null
    private var mainIndexByWord: HashMap<String, Int> = HashMap()
    @Volatile var skippedCount = 0; private set

    val size: Int get() = snap?.let { it.main.size + it.extra.size } ?: 0
    val isReady: Boolean get() = snap != null

    /** Heavy (resamples every word). Call once, off the UI thread. Replaces user words with an empty set. */
    fun loadMain(entries: Iterable<WordEntry>) {
        val n = config.nPoints
        val words = ArrayList<String>(); val first = ArrayList<Int>(); val last = ArrayList<Int>(); val freq = ArrayList<Long>()
        val paths = ArrayList<IntArray>(); var skipped = 0
        val seen = HashSet<String>()
        for (e in entries) {
            if (!seen.add(e.word)) continue
            val kp = layout.keyPath(e.word)
            if (kp == null || kp.size < config.minKeys) { skipped++; continue }
            words.add(e.word); paths.add(kp); first.add(kp.first()); last.add(kp.last()); freq.add(e.freq)
        }
        val tpl = FloatArray(words.size * n * 2)
        val buf = DoubleArray(2 * n)
        for (i in words.indices) {
            resampleKeys(layout, paths[i], n, buf)
            val o = i * n * 2
            for (j in 0 until 2 * n) tpl[o + j] = buf[j].toFloat()
        }
        val idx = WordIndex(words.toTypedArray(), tpl, first.toIntArray(), last.toIntArray(), freq.toLongArray())
        mainIndexByWord = HashMap<String, Int>(words.size * 2).also { m -> words.forEachIndexed { i, w -> m[w] = i } }
        skippedCount = skipped
        snap = Snapshot(idx, FloatArray(idx.size), BooleanArray(idx.size), emptyIndex(), FloatArray(0), idx.freq.maxOrNull()?.coerceAtLeast(1L) ?: 1L)
    }

    /** Cheap (user dictionaries are small). Words already in the main dictionary get a boost, others are added. */
    fun setUserWords(userWords: List<UserWord>, defaultBoost: Double = config.defaultUserBoost): List<String> {
        val s = snap ?: return emptyList()
        val n = config.nPoints
        val mainBoost = FloatArray(s.main.size); val mainIsUser = BooleanArray(s.main.size)
        val extraBoost = LinkedHashMap<String, Float>(); val rejected = ArrayList<String>()
        for (u in userWords) {
            val b = (u.boost ?: defaultBoost).toFloat()
            val i = mainIndexByWord[u.word]
            if (i != null) { mainBoost[i] = max(mainBoost[i], b); mainIsUser[i] = true; continue }
            val kp = layout.keyPath(u.word)
            if (kp == null || kp.size < config.minKeys) { rejected.add(u.word); continue }
            extraBoost[u.word] = max(extraBoost[u.word] ?: 0f, b)
        }
        val ws = extraBoost.keys.toTypedArray()
        val tpl = FloatArray(ws.size * n * 2); val buf = DoubleArray(2 * n)
        val first = IntArray(ws.size); val last = IntArray(ws.size)
        for (i in ws.indices) {
            val kp = layout.keyPath(ws[i])!!
            first[i] = kp.first(); last[i] = kp.last()
            resampleKeys(layout, kp, n, buf)
            for (j in 0 until 2 * n) tpl[i * n * 2 + j] = buf[j].toFloat()
        }
        val extra = WordIndex(ws, tpl, first, last, LongArray(ws.size))
        snap = Snapshot(s.main, mainBoost, mainIsUser, extra, extraBoost.values.toFloatArray(), s.fmax)
        return rejected
    }

    private fun emptyIndex() = WordIndex(emptyArray(), FloatArray(0), IntArray(0), IntArray(0), LongArray(0))

    /** points = [x0, y0, x1, y1, ...] in key-width units. */
    fun decode(points: DoubleArray, k: Int = 5): DecodeResult {
        val s = snap ?: return DecodeResult(emptyList(), 0)
        val cfg = config; val n = cfg.nPoints
        val p = dedupe(points)
        if (p.size < 4 || pathLength(p) < cfg.minPathLength) return DecodeResult(emptyList(), 0)
        val u = DoubleArray(2 * n); resample(p, n, u)
        val un = DoubleArray(2 * n); normalizeShape(u, n, cfg.shapeSize, un)

        val cxs = layout.centersX; val cys = layout.centersY
        val nearS = BooleanArray(cxs.size) { dist(cxs[it] - u[0], cys[it] - u[1]) <= cfg.pruneRadius }
        val nearE = BooleanArray(cxs.size) { dist(cxs[it] - u[2 * n - 2], cys[it] - u[2 * n - 1]) <= cfg.pruneRadius }

        val top = TopK(k)
        var pruned = 0
        val tpl = DoubleArray(2 * n)
        fun scan(idx: WordIndex, boost: FloatArray, fwOf: (Int) -> Double, group: Int) {
            for (w in 0 until idx.size) {
                if (!nearS[idx.first[w]] || !nearE[idx.last[w]]) continue
                pruned++
                val base = w * n * 2
                var cx = 0.0; var cy = 0.0
                var minx = Double.MAX_VALUE; var maxx = -Double.MAX_VALUE; var miny = Double.MAX_VALUE; var maxy = -Double.MAX_VALUE
                for (i in 0 until n) {
                    val x = idx.tpl[base + 2 * i].toDouble(); val y = idx.tpl[base + 2 * i + 1].toDouble()
                    tpl[2 * i] = x; tpl[2 * i + 1] = y
                    cx += x; cy += y
                    if (x < minx) minx = x; if (x > maxx) maxx = x; if (y < miny) miny = y; if (y > maxy) maxy = y
                }
                cx /= n; cy /= n
                val ext = max(maxx - minx, maxy - miny)
                val sc = if (ext > 1e-6) cfg.shapeSize / ext else 1.0
                var l = 0.0; var sh = 0.0
                for (i in 0 until n) {
                    val x = tpl[2 * i]; val y = tpl[2 * i + 1]
                    l += max(dist(x - u[2 * i], y - u[2 * i + 1]) - cfg.locRadius, 0.0)
                    sh += dist((x - cx) * sc - un[2 * i], (y - cy) * sc - un[2 * i + 1])
                }
                l /= n; sh /= n
                val cost = cfg.alpha * l + cfg.beta * sh
                val b = boost[w].toDouble()
                val score = exp(-cost) * (1.0 + b) * fwOf(w)
                top.offer(score, group, w, l, sh)
            }
        }
        val fmaxLog = ln(1.0 + s.fmax)
        scan(s.main, s.mainBoost,
            { w -> if (s.mainIsUser[w]) 1.0 else cfg.freqFloor + (1 - cfg.freqFloor) * ln(1.0 + s.main.freq[w]) / fmaxLog }, 0)
        scan(s.extra, s.extraBoost, { 1.0 }, 1)

        val out = top.sorted().map { e ->
            val idx = if (e.group == 0) s.main else s.extra
            val boost = (if (e.group == 0) s.mainBoost[e.index] else s.extraBoost[e.index]).toDouble()
            val user = e.group == 1 || s.mainIsUser[e.index]
            val cost = cfg.alpha * e.loc + cfg.beta * e.shape
            val fw = if (user) 1.0 else cfg.freqFloor + (1 - cfg.freqFloor) * ln(1.0 + idx.freq[e.index]) / fmaxLog
            Candidate(idx.words[e.index], e.loc, e.shape, cost, exp(-cost), 1.0 + boost, idx.freq[e.index], fw, e.score, user)
        }
        return DecodeResult(out, pruned)
    }

    // ---- top-k with stable tie-break (earlier word wins) ---------------------------------------
    private class Entry(val score: Double, val group: Int, val index: Int, val loc: Double, val shape: Double)
    private class TopK(val k: Int) {
        private val items = ArrayList<Entry>(k + 1)
        fun offer(score: Double, group: Int, index: Int, loc: Double, shape: Double) {
            if (items.size == k && score <= items.last().score) return
            var pos = items.size
            while (pos > 0 && items[pos - 1].score < score) pos--
            items.add(pos, Entry(score, group, index, loc, shape))
            if (items.size > k) items.removeAt(items.size - 1)
        }
        fun sorted(): List<Entry> = items
    }

    // ---- geometry (geometry.py) ----------------------------------------------------------------
    companion object {
        private fun dist(dx: Double, dy: Double) = sqrt(dx * dx + dy * dy)

        /** Drop consecutive duplicate points. Flat [x0,y0,x1,y1,...]. */
        fun dedupe(p: DoubleArray, eps: Double = 1e-9): DoubleArray {
            if (p.size < 4) return p.copyOf()
            val out = DoubleArray(p.size); out[0] = p[0]; out[1] = p[1]; var m = 1
            for (i in 1 until p.size / 2) {
                if (dist(p[2 * i] - out[2 * m - 2], p[2 * i + 1] - out[2 * m - 1]) > eps) { out[2 * m] = p[2 * i]; out[2 * m + 1] = p[2 * i + 1]; m++ }
            }
            return out.copyOf(2 * m)
        }

        fun pathLength(p: DoubleArray): Double {
            var s = 0.0
            for (i in 1 until p.size / 2) s += dist(p[2 * i] - p[2 * i - 2], p[2 * i + 1] - p[2 * i - 1])
            return s
        }

        /** Resample to n points equally spaced by arc length (endpoints kept) into out (len 2n). */
        fun resample(pts: DoubleArray, n: Int, out: DoubleArray) {
            val p = dedupe(pts); val m = p.size / 2
            if (m == 1) { for (i in 0 until n) { out[2 * i] = p[0]; out[2 * i + 1] = p[1] }; return }
            val d = DoubleArray(m)
            for (i in 1 until m) d[i] = d[i - 1] + dist(p[2 * i] - p[2 * i - 2], p[2 * i + 1] - p[2 * i - 1])
            val total = d[m - 1]; var j = 0
            for (i in 0 until n) {
                val t = if (n == 1) 0.0 else total * i / (n - 1)
                while (j < m - 2 && d[j + 1] < t) j++
                val seg = d[j + 1] - d[j]
                val f = if (seg > 0) min(1.0, max(0.0, (t - d[j]) / seg)) else 0.0
                out[2 * i] = p[2 * j] + (p[2 * j + 2] - p[2 * j]) * f
                out[2 * i + 1] = p[2 * j + 1] + (p[2 * j + 3] - p[2 * j + 1]) * f
            }
        }

        fun resampleKeys(layout: SwipeLayout, keyPath: IntArray, n: Int, out: DoubleArray) {
            val pts = DoubleArray(keyPath.size * 2)
            keyPath.forEachIndexed { i, k -> pts[2 * i] = layout.centersX[k].toDouble(); pts[2 * i + 1] = layout.centersY[k].toDouble() }
            resample(pts, n, out)
        }

        /** centroid -> origin, longest bbox side -> size. */
        fun normalizeShape(src: DoubleArray, n: Int, size: Double, dst: DoubleArray) {
            var cx = 0.0; var cy = 0.0
            var minx = Double.MAX_VALUE; var maxx = -Double.MAX_VALUE; var miny = Double.MAX_VALUE; var maxy = -Double.MAX_VALUE
            for (i in 0 until n) {
                val x = src[2 * i]; val y = src[2 * i + 1]
                cx += x; cy += y
                if (x < minx) minx = x; if (x > maxx) maxx = x; if (y < miny) miny = y; if (y > maxy) maxy = y
            }
            cx /= n; cy /= n
            val ext = max(maxx - minx, maxy - miny); val s = if (ext > 1e-6) size / ext else 1.0
            for (i in 0 until n) { dst[2 * i] = (src[2 * i] - cx) * s; dst[2 * i + 1] = (src[2 * i + 1] - cy) * s }
        }
    }
}
