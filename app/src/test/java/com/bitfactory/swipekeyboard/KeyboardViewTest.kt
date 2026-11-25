package com.bitfactory.swipekeyboard

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.bitfactory.swipekeyboard.decoder.DecoderConfig
import com.bitfactory.swipekeyboard.decoder.Dictionary
import com.bitfactory.swipekeyboard.decoder.KedmaneeLayout
import com.bitfactory.swipekeyboard.decoder.QwertyLayout
import com.bitfactory.swipekeyboard.decoder.SwipeDecoder
import com.bitfactory.swipekeyboard.decoder.SwipeLayout
import com.bitfactory.swipekeyboard.ime.KeyboardView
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

    private class Rig(val layer: KeyboardView.Layer, heightScale: Float) {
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
            return (pad + (xOff + k.x) * unit) to (padTop + (k.y / SwipeLayout.ROW_PITCH + 0.5f + rowOff) * rowPx)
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

    @Test fun englishKeysAreThaiSized() {
        val th = Rig(KeyboardView.Layer.THAI, 1.15f); val en = Rig(KeyboardView.Layer.EN, 1.15f)
        assertEquals(th.view.measuredHeight, en.view.measuredHeight)
        val q = QwertyLayout.keys.first { it.base == "q" }.index; val w = QwertyLayout.keys.first { it.base == "w" }.index
        val thKeyW = th.px(KedmaneeLayout, 1).first - th.px(KedmaneeLayout, 0).first
        assertEquals(thKeyW, en.px(QwertyLayout, w).first - en.px(QwertyLayout, q).first, 0.01f)
    }

    @Test fun englishDigitRowIsTheSameShiftedOrNot() {
        val rig = Rig(KeyboardView.Layer.EN, 1.15f)
        val pad = 3 * rig.view.resources.displayMetrics.density; val padTop = 4 * rig.view.resources.displayMetrics.density
        val unit = (rig.view.width - 2 * pad) / KedmaneeLayout.width; val rowPx = unit * 1.25f * 1.15f
        fun digitAt(i: Int) = (pad + (1.75f + i + 0.5f) * unit) to (padTop + 0.5f * rowPx)
        rig.drag(listOf(digitAt(0))); rig.drag(listOf(digitAt(9)))
        rig.view.shift = KeyboardView.Shift.ONCE; rig.drag(listOf(digitAt(4)))
        assertEquals(listOf("1", "0", "5"), rig.texts)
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
