package com.bitfactory.slopswipekeyboard

import android.view.inputmethod.BaseInputConnection
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.bitfactory.slopswipekeyboard.ime.ComposingText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs ComposingText against a real Editable (with composing spans) through BaseInputConnection. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComposingTextTest {
    private val edit = EditText(ApplicationProvider.getApplicationContext())
    private val ic = BaseInputConnection(edit, true)
    private val ct = ComposingText { ic }
    private val text get() = ic.editable.toString()

    private fun underlined(): String? {
        val e = ic.editable!!
        val s = BaseInputConnection.getComposingSpanStart(e); val en = BaseInputConnection.getComposingSpanEnd(e)
        return if (s < 0) null else e.substring(s, en)
    }

    @Test fun swipedWordIsUnderlinedAndBackspaceRemovesItWhole() {
        ic.commitText("hi ", 1)
        ct.swipe(listOf("hello", "help", "hell"), " ")
        assertEquals("hi hello", text); assertEquals("hello", underlined())
        assertTrue(ct.backspace())
        assertEquals("hi ", text); assertEquals(null, underlined()); assertFalse(ct.active)
        assertFalse("second backspace is left to the app", ct.backspace())
    }

    @Test fun nextSwipeAcceptsPreviousWordWithItsSpace() {
        ct.swipe(listOf("hello"), " ")
        ct.swipe(listOf("world"), " ")
        assertEquals("hello world", text); assertEquals("world", underlined())
        ct.backspace()
        assertEquals("hello ", text)
    }

    @Test fun pickReplacesInPlace() {
        ic.commitText("x ", 1)
        ct.swipe(listOf("hello", "help"), " ")
        assertTrue(ct.pick(1))
        assertEquals("x help", text); assertEquals("help", underlined())
        assertFalse(ct.pick(5))
    }

    @Test fun typingAfterSwipeCommitsWordSpaceThenChar() {
        ct.swipe(listOf("hello"), " ")
        ct.commit("!")
        assertEquals("hello !", text); assertEquals(null, underlined())
    }

    @Test fun spaceAfterSwipeDoesNotDoubleUp() {
        ct.swipe(listOf("hello"), " ")
        ct.space()
        assertEquals("hello ", text)
    }

    @Test fun thaiWithoutSuffixThenSpaceKey() {
        ct.swipe(listOf("สวัสดี"), "")
        ct.space()
        assertEquals("สวัสดี ", text)
        ct.swipe(listOf("ครับ"), "")
        ct.backspace()
        assertEquals("สวัสดี ", text)
    }

    @Test fun finishWithoutSuffixForEnter() {
        ct.swipe(listOf("hello"), " ")
        ct.finish(false)
        assertEquals("hello", text); assertEquals(null, underlined())
    }

    @Test fun forgetLeavesTextAlone() {
        ct.swipe(listOf("hello"), " ")
        ct.forget()
        assertFalse(ct.backspace()); assertEquals("hello", text)
    }

    @Test fun typedWordIsUnderlinedAndStaysAfterSpace() {
        ct.typeLetter("h"); ct.typeLetter("i")
        assertEquals("hi", text); assertEquals("hi", underlined())
        ct.backspace(); assertEquals("h", underlined())               // still typing: one letter at a time
        ct.typeLetter("i"); ct.space()
        assertEquals("hi", text); assertEquals("hi", underlined())     // space held back, underline kept
        ct.typeLetter("x")                                             // next word accepts the previous one with its space
        assertEquals("hi x", text); assertEquals("x", underlined())
    }

    @Test fun backspaceAfterSpaceRemovesWholeTypedWord() {
        ct.typeLetter("a"); ct.typeLetter("b"); ct.space()
        assertTrue(ct.backspace()); assertEquals("", text)
    }

    @Test fun keepTypedDropsUnderlineAndCommitsSpace() {
        ct.typeLetter("a"); ct.typeLetter("b"); ct.space()
        ct.keepTyped()
        assertEquals("ab ", text); assertEquals(null, underlined()); assertFalse(ct.active)
    }
}
