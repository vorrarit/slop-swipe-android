package com.bitfactory.slopswipekeyboard

import androidx.test.core.app.ApplicationProvider
import com.bitfactory.slopswipekeyboard.settings.UserDictionary
import com.bitfactory.slopswipekeyboard.settings.UserDictionary.Language
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserDictionaryTest {
    private val d = UserDictionary(ApplicationProvider.getApplicationContext()).also { it.clear() }

    @Test fun wordsAreGroupedByLanguage() {
        d.add("บิทแฟคตอรี่\nสวัสดี 6\nbitfactory\niPhone")
        assertEquals(listOf("บิทแฟคตอรี่", "สวัสดี"), d.entries(Language.THAI).map { it.word })
        assertEquals(listOf("bitfactory", "iPhone"), d.entries(Language.ENGLISH).map { it.word })
    }

    @Test fun addingToTheWrongLanguageIsRejected() {
        val r = d.add("hello\nสวัสดี", only = Language.THAI)
        assertEquals(1, r.added); assertEquals(listOf("hello"), r.rejected.map { it.first })
        assertEquals(listOf("สวัสดี"), d.entries().map { it.word })
    }

    @Test fun clearingOneLanguageKeepsTheOther() {
        d.add("สวัสดี\nhello")
        d.clear(Language.ENGLISH)
        assertEquals(listOf("สวัสดี"), d.entries().map { it.word })
    }

    @Test fun exportThenImportRoundTrips() {
        d.add("สวัสดี 6\nbitfactory\niPhone 2.5")
        val text = d.exportText()
        d.clear()
        val r = d.add(text)
        assertEquals(3, r.added)
        assertEquals(listOf("สวัสดี" to 6.0, "bitfactory" to null, "iPhone" to 2.5), d.entries().map { it.word to it.boost })
    }
}
