package com.bitfactory.slopswipekeyboard

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.bitfactory.slopswipekeyboard.decoder.DecoderConfig
import com.bitfactory.slopswipekeyboard.decoder.Dictionary
import com.bitfactory.slopswipekeyboard.decoder.KedmaneeLayout
import com.bitfactory.slopswipekeyboard.decoder.QwertyLayout
import com.bitfactory.slopswipekeyboard.decoder.SwipeDecoder
import com.bitfactory.slopswipekeyboard.decoder.SwipeLayout
import com.bitfactory.slopswipekeyboard.ime.KeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Drives the real KeyboardView with synthetic MotionEvents along a word's ideal path (key centres, in *pixels* of the
 * drawn keys) and checks that view -> decoder gives the word back. This covers the pixel -> key-unit frame, which the
 * Python parity test cannot.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeyboardViewTest {
    private class Swipe(val points: DoubleArray, val layer: KeyboardView.Layer, val shifted: Boolean)

    private class Rig(val layer: KeyboardView.Layer, heightScale: Float, val hand: KeyboardView.Hand = KeyboardView.Hand.CENTER) {
        val view = KeyboardView(ApplicationProvider.getApplicationContext())
        val texts = ArrayList<String>(); var swipe: Swipe? = null; var backspaces = 0
        init {
            view.heightScale = heightScale; view.hapticEnabled = false
            view.listener = object : KeyboardView.Listener {
                override fun onText(text: String) { texts.add(text) }
                override fun onBackspace() { backspaces++ }
                override fun onSpace() { texts.add(" ") }
                override fun onEnter() {}
                override fun onSwipe(points: DoubleArray, layer: KeyboardView.Layer, shifted: Boolean) { swipe = Swipe(points, layer, shifted) }
            }
            view.layer = layer
            view.hand = hand
            view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        }

        /** pixel position of a key centre, derived independently of the view's internals */
        fun px(layout: SwipeLayout, key: Int): Pair<Float, Float> {
            val pad = 3 * view.resources.displayMetrics.density; val padTop = 4 * view.resources.displayMetrics.density
            val unit = (view.width - 2 * pad) / KedmaneeLayout.width          // same key size for every language
            val rowPx = unit * SwipeLayout.ROW_PITCH * (view.heightScale)
            val k = layout.keys[key]
            val xOff = (KedmaneeLayout.width - layout.width) / 2             // English rows are centred
            val rowOff = if (layout === QwertyLayout) 1 else 0               // English has a digit row on top
            // key block extent (bottom row, shift/backspace): 0.75..12.75 in both languages
            val (bl, br) = 0.75f to 12.75f
            val dx = when (hand) { KeyboardView.Hand.CENTER -> 0f; KeyboardView.Hand.LEFT -> 0.25f - bl; KeyboardView.Hand.RIGHT -> (KedmaneeLayout.width - 0.25f) - br }
            return (pad + (xOff + dx + k.x) * unit) to (padTop + (k.y / SwipeLayout.ROW_PITCH + 0.5f + rowOff) * rowPx)
        }

        fun drag(pts: List<Pair<Float, Float>>) {
            val t0 = SystemClock.uptimeMillis()
            fun ev(a: Int, p: Pair<Float, Float>, t: Long) = MotionEvent.obtain(t0, t0 + t, a, p.first, p.second, 0)
            view.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, pts.first(), 0))
            pts.drop(1).forEachIndexed { i, p -> view.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, p, 10L * (i + 1))) }
            view.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, pts.last(), 10L * pts.size))
        }

        fun swipeWord(layout: SwipeLayout, word: String) {
            val kp = layout.keyPath(word)!!
            val corners = kp.map { px(layout, it) }
            // densify straight segments like a real finger (5 px steps)
            val pts = ArrayList<Pair<Float, Float>>()
            for (i in 0 until corners.size - 1) {
                val (a, b) = corners[i] to corners[i + 1]
                val n = (kotlin.math.hypot(b.first - a.first, b.second - a.second) / 5f).toInt().coerceAtLeast(1)
                for (j in 0 until n) pts.add((a.first + (b.first - a.first) * j / n) to (a.second + (b.second - a.second) * j / n))
            }
            pts.add(corners.last())
            drag(pts)
        }
    }

    /** Decoder output for the word's ideal path given directly in key units (no view involved). */
    private fun ideal(dec: SwipeDecoder, layout: SwipeLayout, word: String): List<String> {
        val kp = layout.keyPath(word)!!
        val pts = DoubleArray(kp.size * 2) { if (it % 2 == 0) layout.centersX[kp[it / 2]].toDouble() else layout.centersY[kp[it / 2]].toDouble() }
        return dec.decode(pts, 5).candidates.map { it.word }
    }

    private fun decoder(layout: SwipeLayout, asset: String) = SwipeDecoder(layout, DecoderConfig()).also {
        it.loadMain(Dictionary.readMain(File("src/main/assets/$asset").inputStream()))
    }

    @Test fun englishSwipeThroughViewDecodesWords() {
        val dec = decoder(QwertyLayout, "dict_en.tsv")
        for (scale in listOf(0.9f, 1.15f, 1.4f)) for (w in listOf("hello", "keyboard", "swipe", "thanks", "phone")) {
            val rig = Rig(KeyboardView.Layer.EN, scale); rig.swipeWord(QwertyLayout, w)
            val s = rig.swipe ?: throw AssertionError("no swipe reported for $w")
            assertEquals(KeyboardView.Layer.EN, s.layer)
            val top = dec.decode(s.points, 5).candidates.map { it.word }
            val want = ideal(dec, QwertyLayout, w)
            assertTrue("scale=$scale '$w' -> $top (ideal path gives $want)", top.firstOrNull() == want.first() && w in top)
        }
    }

    @Test fun thaiSwipeThroughViewDecodesWords() {
        val dec = decoder(KedmaneeLayout, "dict_th.tsv")
        for (scale in listOf(0.9f, 1.15f, 1.4f)) for (w in listOf("สวัสดี", "ขอบคุณ", "ประเทศ", "โทรศัพท์")) {
            val rig = Rig(KeyboardView.Layer.THAI, scale); rig.swipeWord(KedmaneeLayout, w)
            val s = rig.swipe ?: throw AssertionError("no swipe reported for $w")
            val top = dec.decode(s.points, 5).candidates.map { it.word }
            val want = ideal(dec, KedmaneeLayout, w)
            assertTrue("scale=$scale '$w' -> $top (ideal path gives $want)", top.firstOrNull() == want.first() && w in top)
        }
    }

    @Test fun tapsCommitCharactersAndShift() {
        val rig = Rig(KeyboardView.Layer.EN, 1.15f)
        val q = QwertyLayout.keys.first { it.base == "h" }.index
        rig.drag(listOf(rig.px(QwertyLayout, q)))
        assertEquals(listOf("h"), rig.texts); assertTrue(rig.swipe == null)
        rig.view.shift = KeyboardView.Shift.ONCE
        rig.drag(listOf(rig.px(QwertyLayout, q)))
        assertEquals(listOf("h", "H"), rig.texts); assertEquals(KeyboardView.Shift.OFF, rig.view.shift)
    }

    @Test fun englishHasSameHeightAsThaiAndGapsBetweenKeys() {
        val th = Rig(KeyboardView.Layer.THAI, 1.15f); val en = Rig(KeyboardView.Layer.EN, 1.15f)
        assertEquals(th.view.measuredHeight, en.view.measuredHeight)
        val q = QwertyLayout.keys.first { it.base == "q" }.index; val w = QwertyLayout.keys.first { it.base == "w" }.index
        val thPitch = th.px(KedmaneeLayout, 1).first - th.px(KedmaneeLayout, 0).first
        val enPitch = en.px(QwertyLayout, w).first - en.px(QwertyLayout, q).first
        assertEquals(1.2f, enPitch / thPitch, 0.001f)        // same key size, 0.2 key of extra gap
        // widest English row (10 keys + gaps) spans 12 units, the same as the widest Thai row
        assertEquals(12f, QwertyLayout.width, 0.001f)
    }

    @Test fun englishDigitRowIsTheSameShiftedOrNot() {
        val rig = Rig(KeyboardView.Layer.EN, 1.15f)
        val pad = 3 * rig.view.resources.displayMetrics.density; val padTop = 4 * rig.view.resources.displayMetrics.density
        val unit = (rig.view.width - 2 * pad) / KedmaneeLayout.width; val rowPx = unit * SwipeLayout.ROW_PITCH * 1.15f
        fun digitAt(i: Int) = (pad + (0.75f + (i + 0.5f) * 1.2f) * unit) to (padTop + 0.5f * rowPx)
        rig.drag(listOf(digitAt(0))); rig.drag(listOf(digitAt(9)))
        rig.view.shift = KeyboardView.Shift.ONCE; rig.drag(listOf(digitAt(4)))
        assertEquals(listOf("1", "0", "5"), rig.texts)
    }

    private fun spaceAt(rig: Rig, xUnits: Float): Pair<Float, Float> {
        val pad = 3 * rig.view.resources.displayMetrics.density; val padTop = 4 * rig.view.resources.displayMetrics.density
        val unit = (rig.view.width - 2 * pad) / KedmaneeLayout.width; val rowPx = unit * SwipeLayout.ROW_PITCH * 1.15f
        return (pad + xUnits * unit) to (padTop + 4.5f * rowPx)       // bottom (5th) row
    }

    @Test fun swipingAlongTheSpaceBarSwitchesLanguageInsteadOfTyping() {
        val rig = Rig(KeyboardView.Layer.THAI, 1.15f)
        rig.drag(listOf(spaceAt(rig, 4f), spaceAt(rig, 5f), spaceAt(rig, 7f), spaceAt(rig, 8.5f)))
        assertEquals(KeyboardView.Layer.EN, rig.view.layer); assertTrue(rig.texts.isEmpty()); assertTrue(rig.swipe == null)
        rig.drag(listOf(spaceAt(rig, 8f), spaceAt(rig, 6f), spaceAt(rig, 4f), spaceAt(rig, 3f)))   // either direction
        assertEquals(KeyboardView.Layer.THAI, rig.view.layer)
    }

    @Test fun tappingTheSpaceBarStillTypesASpace() {
        val rig = Rig(KeyboardView.Layer.EN, 1.15f)
        rig.drag(listOf(spaceAt(rig, 5f), spaceAt(rig, 5.3f)))
        assertEquals(listOf(" "), rig.texts); assertEquals(KeyboardView.Layer.EN, rig.view.layer)
    }

    @Test fun languageSwitchWorksFromTheSymbolsLayerToo() {
        val rig = Rig(KeyboardView.Layer.SYMBOLS, 1.15f)
        rig.drag(listOf(spaceAt(rig, 4f), spaceAt(rig, 6f), spaceAt(rig, 8f)))
        assertEquals(KeyboardView.Layer.SYMBOLS, rig.view.layer)
        rig.view.showLetters()
        assertEquals(KeyboardView.Layer.EN, rig.view.layer)     // Thai was the language, so the swipe made it English
    }

    @Test fun handednessShiftsKeysAndStillDecodes() {
        val en = decoder(QwertyLayout, "dict_en.tsv"); val th = decoder(KedmaneeLayout, "dict_th.tsv")
        for (hand in listOf(KeyboardView.Hand.LEFT, KeyboardView.Hand.RIGHT, KeyboardView.Hand.CENTER)) {
            val e = Rig(KeyboardView.Layer.EN, 1.15f, hand); e.swipeWord(QwertyLayout, "keyboard")
            assertEquals("en $hand", ideal(en, QwertyLayout, "keyboard").first(), en.decode(e.swipe!!.points, 5).candidates.first().word)
            val t = Rig(KeyboardView.Layer.THAI, 1.15f, hand); t.swipeWord(KedmaneeLayout, "ขอบคุณ")
            assertEquals("th $hand", ideal(th, KedmaneeLayout, "ขอบคุณ").first(), th.decode(t.swipe!!.points, 5).candidates.first().word)
        }
    }

    @Test fun outermostBottomKeysSitWhereHandednessPutsThem() {
        // Bottom row's outermost keys are ?123 (left) and enter (right); their centres must be reachable a quarter key in from the edge.
        for ((hand, edgeUnits) in listOf(KeyboardView.Hand.LEFT to 0.25f, KeyboardView.Hand.RIGHT to 13.25f)) {
            val rig = Rig(KeyboardView.Layer.EN, 1.15f, hand)
            val pad = 3 * rig.view.resources.displayMetrics.density; val padTop = 4 * rig.view.resources.displayMetrics.density
            val unit = (rig.view.width - 2 * pad) / KedmaneeLayout.width; val rowPx = unit * SwipeLayout.ROW_PITCH * 1.15f
            val inside = if (hand == KeyboardView.Hand.LEFT) edgeUnits + 0.5f else edgeUnits - 0.5f   // middle of the outermost key
            rig.drag(listOf((pad + inside * unit) to (padTop + 4.5f * rowPx)))
            if (hand == KeyboardView.Hand.LEFT) assertEquals(KeyboardView.Layer.SYMBOLS, rig.view.layer)   // ?123 is the leftmost bottom key
            else { assertEquals(KeyboardView.Layer.EN, rig.view.layer); assertTrue(rig.texts.isEmpty()) }   // outermost right key = enter: no text
        }
    }

    @Test fun bottomRowHasSymbolsCommaSpacePeriodEnter() {
        val rig = Rig(KeyboardView.Layer.THAI, 1.15f)
        rig.drag(listOf(spaceAt(rig, 2.25f)))          // comma: 1.75..2.75
        rig.drag(listOf(spaceAt(rig, 10.25f)))         // period: 9.75..10.75
        rig.drag(listOf(spaceAt(rig, 5f)))             // space
        assertEquals(listOf(",", ".", " "), rig.texts)
        rig.drag(listOf(spaceAt(rig, 1.25f)))          // ?123: 0.75..1.75
        assertEquals(KeyboardView.Layer.SYMBOLS, rig.view.layer)
    }

    @Test fun numpadHasFourRowsNoBottomRow() {
        val rig = Rig(KeyboardView.Layer.NUMPAD, 1.15f)
        val d = rig.view.resources.displayMetrics.density
        val unit = (rig.view.width - 6 * d) / KedmaneeLayout.width; val rowPx = unit * SwipeLayout.ROW_PITCH * 1.15f * 5 / 4
        fun tap(xUnits: Float, row: Int) = rig.drag(listOf((3 * d + xUnits * unit) to (4 * d + (row + 0.5f) * rowPx)))
        // columns: 0.75..3.6, 3.8..6.65, 6.85..9.7, 9.9..12.75
        tap(2.2f, 0); tap(5.2f, 2); tap(8.3f, 1); tap(5.2f, 3); tap(11.3f, 2); tap(11.3f, 3)
        assertEquals(listOf("1", "8", "6", "0", ".", ","), rig.texts)
        tap(2.2f, 3)   // empty col 0 of the last row is far from every key: types nothing
        assertEquals(6, rig.texts.size)
        assertEquals(KeyboardView.Layer.NUMPAD, rig.view.layer)
    }

    @Test fun tappingEmptySpaceBesideAKeyTypesNothingButGapsAndEdgesStillHit() {
        val rig = Rig(KeyboardView.Layer.EN, 1.15f)
        val d = rig.view.resources.displayMetrics.density
        val unit = (rig.view.width - 6 * d) / KedmaneeLayout.width; val rowPx = unit * SwipeLayout.ROW_PITCH * 1.15f
        fun tap(xUnits: Float, row: Int) = rig.drag(listOf((3 * d + xUnits * unit) to (4 * d + (row + 0.5f) * rowPx)))
        tap(0.5f, 0)                      // just left of the first digit key (block starts at 0.75): within reach
        assertEquals(listOf("1"), rig.texts)
        rig.texts.clear()
        tap(0.0f, 0); tap(13.5f, 0)       // the far margin is more than 0.4 key from any key: nothing
        assertTrue(rig.texts.isEmpty())
    }

    /** (left, right, row) in px of every drawn key, read from the view's private button list. */
    private fun rects(view: KeyboardView): List<Triple<Float, Float, Int>> {
        val list = KeyboardView::class.java.getDeclaredField("buttons").also { it.isAccessible = true }.get(view) as List<*>
        return list.map { b ->
            val c = b!!.javaClass
            val r = c.getDeclaredField("rect").also { it.isAccessible = true }.get(b) as android.graphics.RectF
            val row = c.getDeclaredField("row").also { it.isAccessible = true }.getInt(b)
            Triple(r.left, r.right, row)
        }
    }

    @Test fun bottomRowHasTheEnglishHorizontalGapInEveryLayer() {
        for (layer in listOf(KeyboardView.Layer.THAI, KeyboardView.Layer.EN, KeyboardView.Layer.SYMBOLS)) {
            val rig = Rig(layer, 1.15f)
            val d = rig.view.resources.displayMetrics.density
            val unit = (rig.view.width - 2 * 3 * d) / KedmaneeLayout.width
            val bottom = rects(rig.view).filter { it.third == 4 }.sortedBy { it.first }
            assertEquals(5, bottom.size)
            // visible gap = 0.2 key (the English pitch gap) + the 1.5 dp drawn inset
            val expected = 0.2f * unit + 1.5f * d
            for (i in 0 until bottom.size - 1) assertEquals("$layer gap $i", expected, bottom[i + 1].first - bottom[i].second, 0.5f)
        }
    }

    @Test fun bottomRowIsIdenticalInThaiAndEnglishAndShiftRowIsAsWide() {
        val th = Rig(KeyboardView.Layer.THAI, 1.15f); val en = Rig(KeyboardView.Layer.EN, 1.15f)
        fun row(r: Rig, i: Int) = rects(r.view).filter { it.third == i }.sortedBy { it.first }
        val a = row(th, 4); val b = row(en, 4)
        assertEquals(a.size, b.size)
        for (i in a.indices) { assertEquals("left $i", a[i].first, b[i].first, 0.01f); assertEquals("right $i", a[i].second, b[i].second, 0.01f) }
        for ((name, r) in listOf("th" to th, "en" to en)) {      // row 4 (shift .. backspace) spans exactly the bottom row
            val shiftRow = row(r, 3); val bottom = row(r, 4)
            assertEquals("$name left", bottom.first().first, shiftRow.first().first, 0.01f)
            assertEquals("$name right", bottom.last().second, shiftRow.last().second, 0.01f)
        }
    }

    @Test fun englishLetterKeysHaveTheSameGap() {
        val rig = Rig(KeyboardView.Layer.EN, 1.15f); val d = rig.view.resources.displayMetrics.density
        val unit = (rig.view.width - 2 * 3 * d) / KedmaneeLayout.width
        val row1 = rects(rig.view).filter { it.third == 1 }.sortedBy { it.first }
        assertEquals(0.2f * unit + 1.5f * d, row1[1].first - row1[0].second, 0.5f)
    }

    @Test fun shiftedSwipeIsReported() {
        val rig = Rig(KeyboardView.Layer.EN, 1.15f); rig.view.shift = KeyboardView.Shift.ONCE
        rig.swipeWord(QwertyLayout, "hello")
        assertTrue(rig.swipe!!.shifted)
    }

    @Test fun symbolsLayerNeverSwipes() {
        val rig = Rig(KeyboardView.Layer.SYMBOLS, 1.15f)
        rig.drag((0..40).map { (100f + it * 15f) to 80f })
        assertTrue(rig.swipe == null)
    }
}
