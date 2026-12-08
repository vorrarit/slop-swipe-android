package com.bitfactory.slopswipekeyboard.settings

import android.content.Context
import com.bitfactory.slopswipekeyboard.decoder.Dictionary
import com.bitfactory.slopswipekeyboard.decoder.KedmaneeLayout
import com.bitfactory.slopswipekeyboard.decoder.QwertyLayout
import com.bitfactory.slopswipekeyboard.decoder.UserWord
import java.io.File

/**
 * The user's own words, stored as `word` or `word<TAB>boost` per line in filesDir/user_dict.txt (same format as
 * data/user_dict.txt in the Python prototype). Shared by the settings screen (writes) and the IME (reads,
 * re-reading whenever [version] changes).
 */
class UserDictionary(context: Context) {
    private val file = File(context.applicationContext.filesDir, "user_dict.txt")

    /** A word belongs to exactly one language, decided by its letters (Thai-only or a-z only), so one file serves both. */
    enum class Language { THAI, ENGLISH }

    class Entry(val word: String, val boost: Double?) { val language: Language? get() = languageOf(word) }
    class AddReport(val added: Int, val updated: Int, val rejected: List<Pair<String, String>>)

    companion object {
        fun languageOf(word: String): Language? = when {
            KedmaneeLayout.keyPath(word) != null -> Language.THAI
            QwertyLayout.keyPath(word) != null -> Language.ENGLISH
            else -> null
        }
    }

    fun entries(language: Language): List<Entry> = entries().filter { it.language == language }

    fun version(): Long = if (file.exists()) file.lastModified() * 31 + file.length() else 0L

    @Synchronized fun entries(): List<Entry> =
        if (!file.exists()) emptyList() else Dictionary.parseUserText(file.readText()).map { Entry(it.word, it.boost) }

    fun userWords(): List<UserWord> = entries().map { UserWord(it.word, it.boost) }

    @Synchronized private fun save(list: Collection<Entry>) {
        val tmp = File(file.parentFile, "user_dict.tmp")
        tmp.writeText(list.joinToString("") { if (it.boost == null) "${it.word}\n" else "${it.word}\t${fmt(it.boost)}\n" })
        if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
    }

    private fun fmt(d: Double) = if (d == Math.rint(d)) d.toLong().toString() else d.toString()

    /** [text] may hold many lines, each `word` or `word boost`. Words that can't be swiped are rejected with a reason. */
    @Synchronized fun add(text: String, only: Language? = null): AddReport {
        val map = LinkedHashMap<String, Entry>().also { m -> entries().forEach { m[it.word] = it } }
        var added = 0; var updated = 0; val rejected = ArrayList<Pair<String, String>>()
        for (line in Dictionary.parseUserText(text)) {
            val w = line.word
            val path = KedmaneeLayout.keyPath(w) ?: QwertyLayout.keyPath(w)
            when {
                w.isEmpty() -> continue
                only != null && languageOf(w) != null && languageOf(w) != only ->
                    rejected.add(w to if (only == Language.THAI) "ไม่ใช่คำไทย (เลือกภาษาอังกฤษถ้าต้องการเพิ่มคำนี้)" else "ไม่ใช่คำอังกฤษ (เลือกภาษาไทยถ้าต้องการเพิ่มคำนี้)")
                path == null -> rejected.add(w to "ต้องเป็นอักษรไทยล้วน หรือ a-z ล้วน")
                path.size < 2 -> rejected.add(w to "ใช้ปุ่มเดียวกันทั้งคำ swipe ไม่ได้")
                else -> { if (map.containsKey(w)) updated++ else added++; map[w] = Entry(w, line.boost) }
            }
        }
        save(map.values)
        return AddReport(added, updated, rejected)
    }

    /** Whole dictionary in the file format (`word` or `word<TAB>boost` per line): what export writes and import reads. */
    fun exportText(): String = entries().joinToString("") { if (it.boost == null) "${it.word}\n" else "${it.word}\t${fmt(it.boost)}\n" }

    @Synchronized fun remove(word: String) = save(entries().filter { it.word != word })
    @Synchronized fun clear() { file.delete() }
    @Synchronized fun clear(language: Language) = save(entries().filter { it.language != language })
}
