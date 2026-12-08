package com.bitfactory.slopswipekeyboard.ime

import android.os.SystemClock
import android.view.inputmethod.InputConnection

/**
 * The last swiped word lives in the editor as *composing text* (apps draw it underlined). It stays composing until
 * the next input, so Backspace can remove the whole word and a tap on another candidate can replace it in place.
 * A pending suffix (the auto-space) is only committed when the word is accepted, so Backspace never leaves a stray space.
 */
class ComposingText(private val connection: () -> InputConnection?) {
    /** [typed] = built from letter taps (not a swipe); [closed] = space already pressed (the space is the pending [suffix]). */
    class Word(val text: String, val alternatives: List<String>, val suffix: String, val typed: Boolean = false, val closed: Boolean = false)

    var word: Word? = null; private set
    val active get() = word != null
    /** uptime of our last edit, so selection updates caused by our own edits are not mistaken for the user moving the cursor */
    var lastEditAt = 0L; private set

    private fun touch() { lastEditAt = SystemClock.uptimeMillis() }

    /** Keep the underlined word as normal text, optionally followed by its pending suffix. */
    fun finish(withSuffix: Boolean) {
        val w = word ?: return
        word = null
        connection()?.apply {
            beginBatchEdit(); finishComposingText()
            if (withSuffix && w.suffix.isNotEmpty()) commitText(w.suffix, 1)
            endBatchEdit()
        }
        touch()
    }

    /** A tapped letter: extends the underlined hand-typed word, or starts a new one (the previous word is accepted). */
    fun typeLetter(ch: String) {
        val w = word
        if (w != null && w.typed && !w.closed) {
            val t = w.text + ch
            connection()?.setComposingText(t, 1)
            word = Word(t, listOf(t), "", typed = true)
        } else {
            finish(true)
            connection()?.setComposingText(ch, 1)
            word = Word(ch, listOf(ch), "", typed = true)
        }
        touch()
    }

    /** Hand-typed word, after its space: underline stays (the space is held back like a swipe's). Leaves the word as normal text. */
    fun keepTyped() { finish(true) }

    fun commit(text: String) {
        finish(true)
        connection()?.commitText(text, 1); touch()
    }

    /** The pending suffix, if it is a space, counts as this space press (no double space). */
    fun space() {
        val w = word
        if (w != null && w.typed && !w.closed) { word = Word(w.text, w.alternatives, " ", typed = true, closed = true); touch(); return }
        if (w != null && w.suffix == " " && !w.typed) { finish(true); return }
        commit(" ")
    }

    /** True if an underlined word was removed (consumes the key press). */
    fun backspace(): Boolean {
        val w = word ?: return false
        if (w.typed && !w.closed && w.text.length > 1) {   // still typing: delete one letter, keep it underlined
            val t = w.text.dropLast(1)
            connection()?.setComposingText(t, 1)
            word = Word(t, listOf(t), "", typed = true); touch(); return true
        }
        word = null
        connection()?.apply { beginBatchEdit(); setComposingText("", 1); finishComposingText(); endBatchEdit() }
        touch()
        return true
    }

    /** Accept the previous swiped word (with its space) and show [alternatives][0] as the new underlined word. */
    fun swipe(alternatives: List<String>, suffix: String) {
        finish(true)
        connection()?.setComposingText(alternatives[0], 1)
        word = Word(alternatives[0], alternatives, suffix); touch()
    }

    /** Replace the underlined word with another candidate. */
    fun pick(index: Int): Boolean {
        val w = word ?: return false
        if (index !in w.alternatives.indices) return false
        connection()?.setComposingText(w.alternatives[index], 1)
        word = Word(w.alternatives[index], w.alternatives, w.suffix); touch()
        return true
    }

    /** The editor dropped our composing region (cursor moved, field changed): forget it without touching text. */
    fun forget() { word = null }
}
