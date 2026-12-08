package com.bitfactory.slopswipekeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import com.bitfactory.slopswipekeyboard.CrashReporter
import com.bitfactory.slopswipekeyboard.Prefs
import com.bitfactory.slopswipekeyboard.decoder.Candidate
import com.bitfactory.slopswipekeyboard.decoder.Dictionary
import com.bitfactory.slopswipekeyboard.decoder.KedmaneeLayout
import com.bitfactory.slopswipekeyboard.decoder.QwertyLayout
import com.bitfactory.slopswipekeyboard.decoder.SwipeDecoder
import com.bitfactory.slopswipekeyboard.decoder.SwipeLayout
import com.bitfactory.slopswipekeyboard.settings.UserDictionary
import java.util.concurrent.Executors

class SwipeInputMethodService : InputMethodService(), KeyboardView.Listener {

    private enum class DictState { LOADING, READY, FAILED }

    /** One decoder + dictionary per language. */
    private class Engine(val name: String, val layout: SwipeLayout, val asset: String) {
        val decoder = SwipeDecoder(layout)
        @Volatile var state = DictState.LOADING
        var userVersion = -1L
        var userBoost = Float.NaN
    }

    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "swipe-decoder").apply { isDaemon = true } }
    private val thai = Engine("th", KedmaneeLayout, "dict_th.tsv")
    private val english = Engine("en", QwertyLayout, "dict_en.tsv")
    private lateinit var prefs: Prefs
    private lateinit var userDict: UserDictionary
    private var keyboard: KeyboardView? = null
    private var bar: CandidateBar? = null
    private var swipeCount = 0

    /** The last swiped word, held as underlined composing text until the next input (see [ComposingText]). */
    private val text = ComposingText { currentInputConnection }
    private var shownLabels: List<String> = emptyList()
    private var shownDetails: List<Pair<String, String>> = emptyList()

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this); userDict = UserDictionary(this)
        CrashReporter.log("IME onCreate")
        worker.execute { loadEngine(thai); loadEngine(english) }
    }

    private fun loadEngine(e: Engine) {
        val t0 = SystemClock.elapsedRealtime()
        try {
            e.decoder.loadMain(assets.open(e.asset).use { Dictionary.readMain(it) })
            refreshUserWords(e)
            val ms = SystemClock.elapsedRealtime() - t0
            e.state = DictState.READY
            CrashReporter.key("dict_${e.name}_words", e.decoder.size); CrashReporter.key("dict_${e.name}_load_ms", ms)
            CrashReporter.log("dictionary ${e.name} ready: ${e.decoder.size} words in ${ms}ms")
        } catch (t: Throwable) {   // incl. OutOfMemoryError: the keyboard stays usable for taps
            e.state = DictState.FAILED
            CrashReporter.nonFatal(t, "loadDictionary-${e.name}")
        }
        ui.post { if (!text.active) bar?.clear() }
    }

    /** Runs on the worker thread. Each engine only receives the user words that can be swiped on its layout. */
    private fun refreshUserWords(e: Engine) {
        val boost = prefs.defaultBoost
        val v = userDict.version()
        if (v == e.userVersion && boost == e.userBoost) return
        val all = userDict.userWords()
        e.decoder.setUserWords(all.filter { e.layout.isSwipeable(it.word) }, boost.toDouble())
        e.userVersion = v; e.userBoost = boost
        CrashReporter.key("user_words", all.size)
    }

    override fun onCreateInputView(): View {
        val kb = KeyboardView(this).also { it.listener = this }
        val cb = CandidateBar(this).also { it.onPick = ::onCandidatePicked; it.onAddTyped = ::addTypedWord }
        keyboard = kb; bar = cb
        applyPrefs()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(cb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(kb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    override fun onEvaluateFullscreenMode() = false

    private fun applyPrefs() {
        keyboard?.apply { hand = KeyboardView.Hand.values()[prefs.handedness.coerceIn(0, 2)]; hapticEnabled = prefs.haptic; showTrail = prefs.showTrail; heightScale = prefs.heightPercent / 100f }
        bar?.apply { debug = prefs.debugScores; requestLayout() }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyPrefs()
        text.forget(); bar?.clear()
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val password = cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
        keyboard?.apply {
            swipeEnabled = !password
            shift = KeyboardView.Shift.OFF
            if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) layer = KeyboardView.Layer.NUMPAD
            else if (layer == KeyboardView.Layer.SYMBOLS || layer == KeyboardView.Layer.NUMPAD) showLetters()
            enterLabel = when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_GO -> "ไป"; EditorInfo.IME_ACTION_SEARCH -> "ค้นหา"; EditorInfo.IME_ACTION_SEND -> "ส่ง"
                EditorInfo.IME_ACTION_NEXT -> "ถัดไป"; EditorInfo.IME_ACTION_DONE -> "เสร็จ"; else -> "⏎"
            }
        }
        worker.execute {
            for (e in listOf(thai, english)) try { if (e.state == DictState.READY) refreshUserWords(e) } catch (t: Throwable) { CrashReporter.nonFatal(t, "refreshUserWords") }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        text.forget()
        currentInputConnection?.finishComposingText()
        super.onFinishInputView(finishingInput)
    }

    /** If the app (or the user moving the cursor) ended our composing region, forget it so Backspace behaves normally. */
    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candStart: Int, candEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candStart, candEnd)
        if (!text.active) return
        if (candStart == -1 && SystemClock.uptimeMillis() - text.lastEditAt > 300) { text.forget(); bar?.clear(); return }
        // The cursor left the underlined word (user tapped elsewhere): accept the word as plain text and drop our composing state.
        // Otherwise the next letter would replace the composing region at its old position and land at the end of the sentence.
        // Our own edits always leave the cursor inside the region, so they never trigger this.
        if (candStart != -1 && (newSelStart < minOf(candStart, candEnd) || newSelEnd > maxOf(candStart, candEnd) || newSelStart != newSelEnd)) {
            text.forget(); currentInputConnection?.finishComposingText(); bar?.clear()
        }
    }

    override fun onDestroy() { worker.shutdown(); super.onDestroy() }

    // ---- KeyboardView.Listener ---------------------------------------------------------------------------
    override fun onText(text: String) {
        if (text.length == 1 && isWordChar(text[0])) { this.text.typeLetter(text); bar?.showTyped(this.text.word!!.text) }
        else { bar?.clear(); this.text.commit(text) }
    }

    private fun isWordChar(c: Char) = Character.isLetter(c) || (c in '\u0E01'..'\u0E4E' && c != '\u0E3F')

    /** Long press on the underlined hand-typed word: add it to "คำศัพท์ของฉัน" and drop the underline. */
    private fun addTypedWord() {
        val w = text.word?.takeIf { it.typed } ?: return
        val report = try { userDict.add(w.text) } catch (t: Throwable) { CrashReporter.nonFatal(t, "addTypedWord"); null }
        if (report == null) { bar?.showMessage("เพิ่มคำไม่สำเร็จ"); return }
        if (report.rejected.isNotEmpty()) { bar?.showMessage("เพิ่มไม่ได้: ${report.rejected[0].second}"); return }   // underline stays
        text.keepTyped()
        bar?.showMessage("เพิ่ม “${w.text}” ใน คำศัพท์ของฉัน แล้ว")
        worker.execute { for (e in listOf(thai, english)) try { if (e.state == DictState.READY) refreshUserWords(e) } catch (t: Throwable) { CrashReporter.nonFatal(t, "refreshUserWords") } }
    }

    override fun onSpace() { text.space(); if (text.word?.typed == true) bar?.showTyped(text.word!!.text) else bar?.clear() }

    override fun onBackspace() {
        if (text.word?.typed == true && !text.word!!.closed && text.word!!.text.length > 1) { text.backspace(); bar?.showTyped(text.word!!.text); return }
        bar?.clear()
        if (text.backspace()) return          // removed the whole underlined word
        val ic = currentInputConnection ?: return
        if (!ic.getSelectedText(0).isNullOrEmpty()) ic.commitText("", 1) else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    override fun onEnter() {
        text.finish(false); bar?.clear()
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = info != null && (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED)
            currentInputConnection?.performEditorAction(action)
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
    }

    override fun onSwipe(points: DoubleArray, layer: KeyboardView.Layer, shifted: Boolean) {
        val engine = if (layer == KeyboardView.Layer.EN) english else thai
        when (engine.state) {
            DictState.LOADING -> { bar?.showMessage("กำลังโหลดดิกชันนารี…"); return }
            DictState.FAILED -> { bar?.showMessage("swipe ใช้ไม่ได้ (ดิกชันนารีโหลดไม่สำเร็จ)"); return }
            DictState.READY -> {}
        }
        worker.execute {
            val t0 = SystemClock.elapsedRealtime()
            val result = try { engine.decoder.decode(points, 5) } catch (t: Throwable) { CrashReporter.nonFatal(t, "decode-${engine.name}"); null }
            val ms = SystemClock.elapsedRealtime() - t0
            val nPts = points.size / 2
            swipeCount++
            CrashReporter.key("swipe_count", swipeCount); CrashReporter.key("last_decode_ms", ms)
            CrashReporter.log("swipe #$swipeCount ${engine.name} points=$nPts pruned=${result?.prunedCount} results=${result?.candidates?.size} ${ms}ms")
            if (ms > 150) CrashReporter.slowDecode(ms, nPts, result?.prunedCount ?: -1)
            ui.post { applySwipeResult(result?.candidates, engine, shifted) }
        }
    }

    private fun applySwipeResult(cands: List<Candidate>?, engine: Engine, shifted: Boolean) {
        val b = bar ?: return
        if (cands == null) { b.showMessage("เกิดข้อผิดพลาดตอนถอดรหัส swipe"); return }
        if (cands.isEmpty()) { b.showMessage("ไม่พบคำ (ลาก swipe ให้ยาวขึ้น)"); return }
        val english = engine === this.english
        val suffix = if (english) (if (prefs.spaceAfterSwipeEn) " " else "") else (if (prefs.spaceAfterSwipe) " " else "")
        // Shift on an English swipe capitalises the first letter (words that already have capitals are left alone).
        val words = cands.map { c -> if (english && shifted && c.word.none { it.isUpperCase() }) c.word.replaceFirstChar { it.uppercaseChar() } else c.word }
        val labels = words.mapIndexed { i, w -> if (cands[i].isUser) "$w ★" else w }
        val details = cands.map { "%.3f".format(it.score) to "l%.2f s%.2f".format(it.loc, it.shape) }
        text.swipe(words, suffix)   // previous swiped word becomes plain text (+ its space); this one is underlined
        shownLabels = labels; shownDetails = details
        b.show(labels, details, 0)
    }

    private fun onCandidatePicked(index: Int) {
        if (text.pick(index)) bar?.show(shownLabels, shownDetails, index)
    }
}
