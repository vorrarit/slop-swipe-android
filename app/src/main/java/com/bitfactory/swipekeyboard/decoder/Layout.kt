package com.bitfactory.swipekeyboard.decoder

/**
 * Kedmanee layout as pure data, ported from swipe_decoder/layout.py (keep in sync).
 * Units: 1.0 = key width. Row-0 key centres are at y = 0; y grows downward.
 * A shifted char shares the coordinates of its base key (a swipe never presses shift).
 */
class Key(val index: Int, val base: String, val shifted: String, val x: Float, val y: Float, val row: Int)

class RowSpec(val x0: Float, val base: String, val shifted: String)

/** What the decoder needs from a keyboard layout: key centres and the key sequence of a word. */
abstract class SwipeLayout(val id: String, val width: Float, rows: List<RowSpec>, swipeable: (Char) -> Boolean) {
    val keys: List<Key> = buildList {
        rows.forEachIndexed { r, spec ->
            val b = spec.base.split(" "); val s = spec.shifted.split(" ")
            require(b.size == s.size) { "row $r: ${b.size} base keys but ${s.size} shifted" }
            b.indices.forEach { i -> add(Key(size, b[i], s[i], spec.x0 + i, r * ROW_PITCH, r)) }
        }
    }
    val rowCount = rows.size
    val centersX = FloatArray(keys.size) { keys[it].x }
    val centersY = FloatArray(keys.size) { keys[it].y }

    private val charToKey: Map<Char, Int> = buildMap {
        for (k in this@SwipeLayout.keys) for (s in listOf(k.base, k.shifted)) { val ch = s[0]; if (swipeable(ch)) put(ch, k.index) }
    }

    /** Key per char with consecutive duplicates removed (what the finger visits); null if a char is not on the layout. */
    fun keyPath(word: String): IntArray? {
        val out = ArrayList<Int>(word.length)
        for (ch in word) {
            val k = charToKey[ch] ?: return null
            if (out.isEmpty() || out.last() != k) out.add(k)
        }
        return out.toIntArray()
    }

    fun isSwipeable(word: String, minKeys: Int = 2): Boolean = (keyPath(word)?.size ?: 0) >= minKeys

    companion object { const val ROW_PITCH = 1.25f }
}

/** Mirrors swipe_decoder/layout.py QWERTY. */
object QwertyLayout : SwipeLayout(
    "qwerty-3row-v1", 10f,
    listOf(
        RowSpec(0.5f, "q w e r t y u i o p", "Q W E R T Y U I O P"),
        RowSpec(1.0f, "a s d f g h j k l", "A S D F G H J K L"),
        RowSpec(2.0f, "z x c v b n m", "Z X C V B N M"),
    ),
    { it in 'a'..'z' || it in 'A'..'Z' },
)

object KedmaneeLayout : SwipeLayout(
    "kedmanee-4row-v1", 13.5f,
    listOf(
        RowSpec(0.5f, "ๅ / - ภ ถ ุ ึ ค ต จ ข ช", "+ ๑ ๒ ๓ ๔ ู ฿ ๕ ๖ ๗ ๘ ๙"),
        RowSpec(1.0f, "ๆ ไ ำ พ ะ ั ี ร น ย บ ล ฃ", "๐ \" ฎ ฑ ธ ํ ๊ ณ ฯ ญ ฐ , ฅ"),
        RowSpec(1.25f, "ฟ ห ก ด เ ้ ่ า ส ว ง", "ฤ ฆ ฏ โ ฌ ็ ๋ ษ ศ ซ ."),
        RowSpec(1.75f, "ผ ป แ อ ิ ื ท ม ใ ฝ", "( ) ฉ ฮ ฺ ์ ? ฒ ฬ ฦ"),
    ),
    { it in '฀'..'๿' },
)
