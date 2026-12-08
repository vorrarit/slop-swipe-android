package com.bitfactory.slopswipekeyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.bitfactory.slopswipekeyboard.decoder.KedmaneeLayout
import com.bitfactory.slopswipekeyboard.decoder.QwertyLayout
import com.bitfactory.slopswipekeyboard.decoder.SwipeLayout
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Draws the Kedmanee / QWERTY layouts and turns touches into taps or swipes.
 *
 * Swipe coordinates are handed to the decoder in key-width units in the layout's frame: x = (px - padX) / unit,
 * y = ((py - top) / rowPx - 0.5) * ROW_PITCH, so row-0 key centres sit at y = 0. Because the drawn key centres are
 * exactly where the decoder's templates are, any key-height setting stays consistent with the decoder.
 */
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onText(text: String)
        fun onBackspace()
        fun onSpace()
        fun onEnter()
        /** [layer] says which language was swiped; [shifted] = shift was on when the swipe was made. */
        fun onSwipe(points: DoubleArray, layer: Layer, shifted: Boolean)
    }

    private companion object {
        const val EDGE_MARGIN = 0.25f
        /** Left edge of the widest rows (Thai shift row, bottom row); the right edge mirrors it: layoutWidth - BLOCK_LEFT. */
        const val BLOCK_LEFT = 0.75f
    }   // key widths, left/right-handed gap to the screen edge

    enum class Layer { THAI, EN, SYMBOLS, NUMPAD }
    enum class Shift { OFF, ONCE, LOCK }
    /** CENTER = key block centred; LEFT/RIGHT = block pushed to that edge, leaving a quarter key of margin. */
    enum class Hand { CENTER, LEFT, RIGHT }
    private enum class Kind { LETTER, CHAR, SHIFT, BACKSPACE, SPACE, ENTER, LAYER }

    /** x0/x1 in key-width units of the current layer (13.5 wide for Thai/symbols, 10 for English); the last row is the bottom row, outside the decoder frame. */
    private class Btn(val kind: Kind, val label: String, val hint: String?, val x0: Float, val x1: Float, val row: Int, val shifted: String? = null) {
        val rect = RectF()
        val cx get() = (x0 + x1) / 2
    }

    var listener: Listener? = null
    var swipeEnabled = true
    var hapticEnabled = true
    var showTrail = true
    var heightScale = 1.15f; set(v) { field = v; requestLayout() }
    var enterLabel = "⏎"; set(v) { field = v; invalidate() }
    var hand = Hand.CENTER; set(v) { if (field != v) { field = v; buildButtons(); cancelAll(); invalidate() } }
    var layer = Layer.THAI
        set(v) {
            if (field == v) return
            if (v == Layer.THAI || v == Layer.EN) lastLetterLayer = v
            field = v; buildButtons(); cancelAll(); requestLayout(); invalidate()
        }
    private var lastLetterLayer = Layer.THAI
    /** Every layer uses the Thai key size (unit = width / 13.5) so keys are identical across languages. */
    private val layoutWidth = KedmaneeLayout.width
    private val rowCount = 5
    /** English: 10-key rows are centred, and a digit row sits above the decoder's row 0. Both shift the decoder frame. */
    private val centeringOffset get() = if (layer == Layer.EN) (layoutWidth - QwertyLayout.width) / 2 else 0f
    /** Total horizontal shift between decoder key units and view units (centring of English + handedness shift). */
    private var frameOffset = 0f
    private val rowOffset get() = if (layer == Layer.EN) 1 else 0
    private val swipeLayout: SwipeLayout? get() = when (layer) { Layer.THAI -> KedmaneeLayout; Layer.EN -> QwertyLayout; else -> null }
    var shift = Shift.OFF; set(v) { field = v; invalidate() }

    private val dp = resources.displayMetrics.density
    private val padX = 3 * dp
    private val padTop = 4 * dp
    private val padBottom = 6 * dp
    private val gap = 1.5f * dp
    private var palette = Palette.of(context)
    private var buttons: List<Btn> = emptyList()
    private var unit = 1f
    private var rowPx = 1f

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 5 * dp
    }
    private val trailPath = Path()

    private class Ptr(val id: Int, val btn: Btn?, val startX: Float, val startY: Float) {
        val xs = ArrayList<Float>(64); val ys = ArrayList<Float>(64)
        var swiping = false
        var langSwitch = false
        var pressed: Btn? = btn
    }
    private val ptrs = SparseArray<Ptr>()
    private val handler = Handler(Looper.getMainLooper())
    private var lastShiftTap = 0L

    private val clearTrail = Runnable { trailPath.reset(); invalidate() }
    private val repeatBackspace = object : Runnable {
        override fun run() { listener?.onBackspace(); handler.postDelayed(this, 55) }
    }

    init { buildButtons() }

    // ---- layout --------------------------------------------------------------------------------------
    private val currentLanguage get() = if (layer == Layer.THAI || layer == Layer.EN) layer else lastLetterLayer

    private fun buildButtons() {
        val list = ArrayList<Btn>()
        val bottom = rowCount - 1
        val centre = layoutWidth / 2
        // Shift, backspace and the symbols key are ordinary 1-unit keys; every row block is centred on the same axis.
        when (layer) {
            Layer.THAI -> {
                for (k in KedmaneeLayout.keys) list.add(Btn(Kind.LETTER, k.base, k.shifted, k.x - 0.5f, k.x + 0.5f, k.row, k.shifted))
                list.add(Btn(Kind.SHIFT, "⇧", null, 0.75f, 1.75f, 3))        // left of the 10-key bottom letter row (1.75..11.75)
                list.add(Btn(Kind.BACKSPACE, "⌫", null, 11.75f, 12.75f, 3))
            }
            Layer.EN -> {
                val o = centeringOffset; val p = QwertyLayout.pitch; val gap = p - 1f
                // digits sit above q..p at the same pitch; same digit with or without shift
                "1234567890".forEachIndexed { i, ch -> val cx = o + (i + 0.5f) * p; list.add(Btn(Kind.CHAR, ch.toString(), null, cx - 0.5f, cx + 0.5f, 0)) }
                for (k in QwertyLayout.keys) list.add(Btn(Kind.LETTER, k.base, null, o + k.x - 0.5f, o + k.x + 0.5f, k.row + 1, k.shifted))
                val z = QwertyLayout.keys.first { it.row == 2 }; val m = QwertyLayout.keys.last { it.row == 2 }
                // shift/backspace stretch outwards so this row is exactly as wide as the bottom row (BLOCK_LEFT..BLOCK_RIGHT)
                list.add(Btn(Kind.SHIFT, "⇧", null, BLOCK_LEFT, o + z.x - 0.5f - gap, 3))
                list.add(Btn(Kind.BACKSPACE, "⌫", null, o + m.x + 0.5f + gap, layoutWidth - BLOCK_LEFT, 3))
            }
            Layer.NUMPAD -> {
                // digits only, 4 columns x 4 rows, block 12 wide; no bottom row. Rows are stretched in layoutRects to keep the keyboard height.
                val g = QwertyLayout.pitch - 1f
                val w = (layoutWidth - 2 * BLOCK_LEFT - 3 * g) / 4f
                fun nk(kind: Kind, label: String, col: Int, row: Int) = list.add(Btn(kind, label, null, BLOCK_LEFT + col * (w + g), BLOCK_LEFT + col * (w + g) + w, row))
                listOf("123", "456", "789").forEachIndexed { r, str -> str.forEachIndexed { c, ch -> nk(Kind.CHAR, ch.toString(), c, r) } }
                nk(Kind.BACKSPACE, "\u232b", 3, 0); nk(Kind.ENTER, "\u23ce", 3, 1); nk(Kind.CHAR, ".", 3, 2)
                nk(Kind.CHAR, "0", 1, 3); nk(Kind.CHAR, ",", 3, 3)
            }
            Layer.SYMBOLS -> {
                val rows = listOf("1234567890", "๑๒๓๔๕๖๗๘๙๐", "@#฿%&*-+()", "!?,.:;\"'")
                rows.forEachIndexed { r, str ->
                    val x0 = centre - str.length / 2f
                    str.forEachIndexed { i, ch -> list.add(Btn(Kind.CHAR, ch.toString(), null, x0 + i, x0 + i + 1, r)) }
                }
                list.add(Btn(Kind.BACKSPACE, "⌫", null, 11.75f, 12.75f, 3))
            }
        }
        if (layer != Layer.NUMPAD) {
            // Bottom row = the full block width: ?123, comma, space, period (all 1 unit except space) and enter (2 units).
            // Identical in every layer, so switching language never moves the bottom row.
            val enP = QwertyLayout.pitch
            val x0 = BLOCK_LEFT
            val total = layoutWidth - 2 * BLOCK_LEFT
            // Same horizontal gap as between English letter keys (pitch - 1), in every layer; the row keeps its total width.
            val g = enP - 1f
            val spaceW = total - 5f - 4 * g
            fun bb(kind: Kind, label: String, from: Float, to: Float) = list.add(Btn(kind, label, null, x0 + from, x0 + to, bottom))
            val afterSpace = 2f + 2 * g + spaceW
            bb(Kind.LAYER, if (layer == Layer.SYMBOLS || layer == Layer.NUMPAD) (if (lastLetterLayer == Layer.EN) "abc" else "ก") else "?123", 0f, 1f)
            bb(Kind.CHAR, ",", 1f + g, 2f + g)
            bb(Kind.SPACE, "", 2f + 2 * g, afterSpace)
            bb(Kind.CHAR, ".", afterSpace + g, afterSpace + g + 1f)
            bb(Kind.ENTER, "⏎", afterSpace + 2 * g + 1f, total)
        }
        // Handedness: slide the whole key block so it sits a quarter key (EDGE_MARGIN) from the chosen screen edge.
        val left = list.minOf { it.x0 }; val right = list.maxOf { it.x1 }
        val dx = when (hand) {
            Hand.CENTER -> 0f
            Hand.LEFT -> EDGE_MARGIN - left
            Hand.RIGHT -> (layoutWidth - EDGE_MARGIN) - right
        }
        frameOffset = centeringOffset + dx
        buttons = if (dx == 0f) list else list.map { Btn(it.kind, it.label, it.hint, it.x0 + dx, it.x1 + dx, it.row, it.shifted) }
        layoutRects()
    }

    /** Swiping across the space bar switches Thai <-> English (also while the symbols layer is showing). */
    fun toggleLanguage() {
        val other = if (currentLanguage == Layer.EN) Layer.THAI else Layer.EN
        if (layer == Layer.SYMBOLS || layer == Layer.NUMPAD) { lastLetterLayer = other; buildButtons(); invalidate() } else layer = other
    }

    /** Back from the symbols layer (or any layer) to the current language's letters. */
    fun showLetters() { layer = currentLanguage }

    private fun layoutRects() {
        if (width == 0) return
        unit = (width - 2 * padX) / layoutWidth
        rowPx = unit * SwipeLayout.ROW_PITCH * heightScale * (if (layer == Layer.NUMPAD) rowCount / 4f else 1f)
        // A row cell is ROW_PITCH tall but the key only KEY_HEIGHT of it, centred: the remainder is the gap between rows.
        val keyH = rowPx * SwipeLayout.KEY_HEIGHT / SwipeLayout.ROW_PITCH
        val inset = (rowPx - keyH) / 2
        for (b in buttons) {
            val top = padTop + b.row * rowPx + inset
            b.rect.set(padX + b.x0 * unit + gap / 2, top + gap / 2, padX + b.x1 * unit - gap / 2, top + keyH - gap / 2)
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val u = (w - 2 * padX) / layoutWidth
        setMeasuredDimension(w, (padTop + rowCount * u * SwipeLayout.ROW_PITCH * heightScale + padBottom).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { layoutRects() }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration?) { palette = Palette.of(context); invalidate() }

    // ---- drawing -------------------------------------------------------------------------------------
    override fun onDraw(c: Canvas) {
        c.drawColor(palette.bg)
        val pressed = HashSet<Btn>().also { s -> for (i in 0 until ptrs.size()) ptrs.valueAt(i).pressed?.let { s.add(it) } }
        val r = 5 * dp
        val shifted = shift != Shift.OFF
        for (b in buttons) {
            keyPaint.color = when {
                b in pressed -> palette.keyPressed
                b.kind == Kind.LETTER || b.kind == Kind.CHAR || b.kind == Kind.SPACE -> palette.key
                b.kind == Kind.SHIFT && shift != Shift.OFF -> palette.keyPressed
                else -> palette.keyFunc
            }
            c.drawRoundRect(b.rect, r, r, keyPaint)
            val cx = b.rect.centerX(); val cy = b.rect.centerY()
            textPaint.color = palette.text
            when (b.kind) {
                Kind.LETTER -> {
                    val main = if (shifted) b.shifted!! else b.label
                    drawLabel(c, main, cx, cy, unit * 0.62f, textPaint)   // no superscript hint for the shifted character
                }
                Kind.SPACE -> { hintPaint.color = palette.hint; drawLabel(c, if (currentLanguage == Layer.EN) "EN  ⇄  ไทย" else "ไทย  ⇄  EN", cx, cy, unit * 0.4f, hintPaint) }
                Kind.ENTER -> drawLabel(c, enterLabel, cx, cy, unit * 0.55f, textPaint)
                Kind.SHIFT -> drawLabel(c, if (shift == Shift.LOCK) "⇪" else "⇧", cx, cy, unit * 0.55f, textPaint)
                else -> drawLabel(c, b.label, cx, cy, unit * (if (b.kind == Kind.LAYER) 0.4f else 0.55f), textPaint)
            }
        }
        if (showTrail && !trailPath.isEmpty) { trailPaint.color = palette.trail; trailPaint.alpha = 200; c.drawPath(trailPath, trailPaint) }
    }

    private fun drawLabel(c: Canvas, s: String, cx: Float, cy: Float, size: Float, p: Paint) {
        p.textSize = size
        val text = if (s.length == 1 && Character.getType(s[0]) == Character.NON_SPACING_MARK.toInt()) "◌$s" else s
        c.drawText(text, cx, cy - (p.ascent() + p.descent()) / 2, p)
    }

    // ---- touch -----------------------------------------------------------------------------------------
    /** The nearest key of the touched row, but only if the touch is within 0.4 key of it; empty space does nothing. */
    private fun hit(x: Float, y: Float): Btn? {
        if (buttons.isEmpty()) return null
        val reach = unit * 0.4f
        if (y < padTop - reach || y > padTop + rowCount * rowPx + reach) return null
        val row = ((y - padTop) / rowPx).toInt().coerceIn(0, rowCount - 1)
        var best: Btn? = null; var bestD = Float.MAX_VALUE
        for (b in buttons) {
            if (b.row != row) continue
            val d = if (x < b.rect.left) b.rect.left - x else if (x > b.rect.right) x - b.rect.right else 0f
            if (d < bestD) { bestD = d; best = b }
        }
        return if (bestD <= reach) best else null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val x = e.getX(i); val y = e.getY(i)
                val p = Ptr(e.getPointerId(i), hit(x, y), x, y)
                p.xs.add(x); p.ys.add(y)
                ptrs.put(p.id, p)
                if (hapticEnabled) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (p.btn?.kind == Kind.BACKSPACE) {
                    listener?.onBackspace(); handler.removeCallbacks(repeatBackspace); handler.postDelayed(repeatBackspace, 400)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> for (n in 0 until e.pointerCount) {
                val p = ptrs.get(e.getPointerId(n)) ?: continue
                for (h in 0 until e.historySize) { p.xs.add(e.getHistoricalX(n, h)); p.ys.add(e.getHistoricalY(n, h)) }
                p.xs.add(e.getX(n)); p.ys.add(e.getY(n))
                if (!p.swiping && swipeEnabled && swipeLayout != null && p.btn?.kind == Kind.LETTER &&
                    hypot(e.getX(n) - p.startX, e.getY(n) - p.startY) > unit * 0.9f) {
                    p.swiping = true; p.pressed = null
                    handler.removeCallbacks(clearTrail)
                }
                if (p.btn?.kind == Kind.SPACE && !p.langSwitch) {
                    val dx = abs(e.getX(n) - p.startX); val dy = abs(e.getY(n) - p.startY)
                    if (dx > unit * 2f && dx > dy * 1.5f) {      // clearly horizontal drag along the space bar
                        p.langSwitch = true; p.pressed = null
                        if (hapticEnabled) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                }
                if (p.swiping) rebuildTrail(p)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val n = e.actionIndex
                val p = ptrs.get(e.getPointerId(n))
                if (p != null) { p.xs.add(e.getX(n)); p.ys.add(e.getY(n)); finish(p) }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> cancelAll()
        }
        return true
    }

    private fun rebuildTrail(p: Ptr) {
        trailPath.reset()
        for (i in p.xs.indices) if (i == 0) trailPath.moveTo(p.xs[i], p.ys[i]) else trailPath.lineTo(p.xs[i], p.ys[i])
    }

    private fun finish(p: Ptr) {
        ptrs.remove(p.id)
        if (p.btn?.kind == Kind.BACKSPACE) { handler.removeCallbacks(repeatBackspace); return }   // acted on press
        if (p.langSwitch) { toggleLanguage(); return }
        if (p.swiping) {
            val pts = DoubleArray(p.xs.size * 2)
            for (i in p.xs.indices) {
                pts[2 * i] = ((p.xs[i] - padX) / unit - frameOffset).toDouble()
                pts[2 * i + 1] = (((p.ys[i] - padTop) / rowPx - 0.5 - rowOffset) * SwipeLayout.ROW_PITCH).toDouble()
            }
            handler.removeCallbacks(clearTrail); handler.postDelayed(clearTrail, 180)
            val wasShifted = shift != Shift.OFF
            if (shift == Shift.ONCE) shift = Shift.OFF
            listener?.onSwipe(pts, layer, wasShifted)
            return
        }
        val b = p.btn ?: return
        when (b.kind) {
            Kind.LETTER -> { listener?.onText(if (shift != Shift.OFF) b.shifted!! else b.label); if (shift == Shift.ONCE) shift = Shift.OFF }
            Kind.CHAR -> listener?.onText(b.label)
            Kind.SPACE -> listener?.onSpace()
            Kind.ENTER -> listener?.onEnter()
            Kind.LAYER -> layer = if (layer == Layer.SYMBOLS || layer == Layer.NUMPAD) lastLetterLayer else Layer.SYMBOLS
            Kind.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                shift = when {
                    shift == Shift.LOCK -> Shift.OFF
                    shift == Shift.ONCE && now - lastShiftTap < 350 -> Shift.LOCK
                    shift == Shift.ONCE -> Shift.OFF
                    else -> Shift.ONCE
                }
                lastShiftTap = now
            }
            Kind.BACKSPACE -> {}
        }
    }

    private fun cancelAll() {
        handler.removeCallbacks(repeatBackspace); handler.removeCallbacks(clearTrail)
        ptrs.clear(); trailPath.reset(); invalidate()
    }

    override fun onDetachedFromWindow() { cancelAll(); super.onDetachedFromWindow() }
}
