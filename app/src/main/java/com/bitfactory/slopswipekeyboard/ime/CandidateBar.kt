package com.bitfactory.slopswipekeyboard.ime

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Strip above the keys: top-5 words for the last swipe (first = already committed), or a status message. */
class CandidateBar(context: Context) : LinearLayout(context) {
    var onPick: ((Int) -> Unit)? = null
    var onAddTyped: (() -> Unit)? = null
    var debug = false

    /** The first cell holds a hand-typed word: a long press adds it to the user dictionary. */
    private var addable = false

    private val dp = resources.displayMetrics.density
    private var palette = Palette.of(context)
    private val cells = List(5) { i ->
        TextView(context).apply {
            gravity = Gravity.CENTER; maxLines = 3; textSize = 18f
            setPadding((4 * dp).toInt(), 0, (4 * dp).toInt(), 0)
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { if (text.isNotEmpty() && tag == true) onPick?.invoke(i) }
            setOnLongClickListener { if (i == 0 && addable) { onAddTyped?.invoke(); true } else false }
        }
    }

    init {
        orientation = HORIZONTAL
        cells.forEach { addView(it) }
        minimumHeight = (44 * dp).toInt()
        applyPalette()
        clear()
    }

    private fun applyPalette() { palette = Palette.of(context); setBackgroundColor(palette.bg); cells.forEach { it.setTextColor(palette.text) } }

    override fun onMeasure(w: Int, h: Int) {
        val want = ((if (debug) 78 else 44) * dp).toInt()
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(want, MeasureSpec.EXACTLY))
    }

    fun clear() { addable = false; cells.forEach { it.text = ""; it.tag = false } }

    /** Hand-typed word [word] (underlined in the editor) with a hint about long-pressing it. */
    fun showTyped(word: String) {
        clear(); addable = true
        cells.forEach { it.visibility = View.VISIBLE; it.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f); it.textSize = 18f }
        cells[0].apply { text = word; tag = false; setTypeface(null, Typeface.BOLD); setTextColor(palette.accent) }
        cells[1].apply {
            text = "กดค้างที่คำเพื่อเพิ่มใน “คำศัพท์ของฉัน”"; textSize = 12f; setTextColor(palette.hint)
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 4f)
        }
        cells.drop(2).forEach { it.visibility = View.GONE }
    }

    fun showMessage(msg: String) {
        clear()
        cells[0].setTypeface(null, Typeface.NORMAL)
        cells[0].apply { text = msg; textSize = 14f; setTextColor(palette.hint); layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 5f) }
        cells.drop(1).forEach { it.visibility = View.GONE }
    }

    /** [details] = (score text, breakdown text) per word, shown only when [debug] is on. */
    fun show(words: List<String>, details: List<Pair<String, String>>, selected: Int) {
        cells.forEachIndexed { i, c ->
            c.visibility = View.VISIBLE
            c.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            c.textSize = 18f
            if (i < words.size) {
                c.text = if (debug) SpannableStringBuilder(words[i]).append("\n").append(details[i].first, RelativeSizeSpan(0.62f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE).append("\n").append(details[i].second, RelativeSizeSpan(0.45f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) else words[i]
                c.tag = true
                c.setTypeface(null, if (i == selected) Typeface.BOLD else Typeface.NORMAL)
                c.setTextColor(if (i == selected) palette.accent else palette.text)
            } else { c.text = ""; c.tag = false }
        }
    }
}
