package com.bitfactory.slopswipekeyboard.decoder

import java.io.BufferedReader
import java.io.InputStream
import java.text.Normalizer

/** Parsing for the bundled dictionary (word<TAB>freq) and for user-dictionary text (word or word<TAB>boost). */
object Dictionary {
    fun nfc(s: String): String = Normalizer.normalize(s.trim(), Normalizer.Form.NFC)

    fun readMain(input: InputStream): List<WordEntry> {
        val out = ArrayList<WordEntry>(62000)
        input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                val t = line.indexOf('\t')
                if (t <= 0) continue
                out.add(WordEntry(line.substring(0, t), line.substring(t + 1).trim().toLongOrNull() ?: 0L))
            }
        }
        return out
    }

    class ParsedLine(val word: String, val boost: Double?)

    /**
     * One entry per line. `word`, `word<TAB>boost` or `word boost` (last token numeric).
     * `#` starts a comment line. Blank lines are ignored.
     */
    fun parseUserText(text: String): List<ParsedLine> {
        val out = ArrayList<ParsedLine>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split('\t', ' ').filter { it.isNotEmpty() }
            val last = parts.last().toDoubleOrNull()
            if (parts.size >= 2 && last != null) out.add(ParsedLine(nfc(parts.dropLast(1).joinToString("")), last))
            else out.add(ParsedLine(nfc(parts.joinToString("")), null))
        }
        return out
    }
}
