package com.bitfactory.slopswipekeyboard.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.bitfactory.slopswipekeyboard.CrashReporter
import com.bitfactory.slopswipekeyboard.Prefs

/** Settings, user dictionary and monitoring status. Built in code to keep the project free of UI libraries. */
class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var dict: UserDictionary
    private lateinit var root: LinearLayout
    private lateinit var setupStatus: TextView
    private lateinit var addResult: TextView
    private val dp by lazy { resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this); dict = UserDictionary(this)
        title = "Slop Swipe Keyboard"
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(12), px(16), px(32)) }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
        buildSetup(); buildDictionary(); buildOptions(); buildMonitoring()
        refreshWords()
    }

    override fun onResume() { super.onResume(); refreshSetupStatus() }

    // ---- 1. setup -----------------------------------------------------------------------------------------
    private fun buildSetup() {
        header("1. เปิดใช้แป้นพิมพ์")
        setupStatus = text("", 14f); root.addView(setupStatus)
        row(
            button("เปิดใช้งานแป้นพิมพ์") { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
            button("เลือกแป้นพิมพ์นี้") { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() },
        )
        root.addView(EditText(this).apply { hint = "แตะที่นี่เพื่อลองพิมพ์/swipe"; minLines = 2; gravity = Gravity.TOP })
    }

    private fun refreshSetupStatus() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty().startsWith("$packageName/")
        setupStatus.text = when {
            !enabled -> "สถานะ: ยังไม่ได้เปิดใช้งาน — กด \"เปิดใช้งานแป้นพิมพ์\" แล้วเปิดสวิตช์ Slop Swipe Keyboard"
            !current -> "สถานะ: เปิดใช้งานแล้ว แต่ยังไม่ได้เลือก — กด \"เลือกแป้นพิมพ์นี้\""
            else -> "สถานะ: กำลังใช้งาน ✓"
        }
    }

    // ---- 2. user dictionary -------------------------------------------------------------------------------
    private val REQ_EXPORT = 7101
    private val REQ_IMPORT = 7102
    private var addLanguage = UserDictionary.Language.THAI
    private lateinit var wordLists: Map<UserDictionary.Language, Pair<TextView, LinearLayout>>

    private fun buildDictionary() {
        header("2. คำศัพท์ของฉัน")
        root.addView(text("แยกตามภาษา: คำไทยใช้ตอน swipe บนแป้นไทย คำอังกฤษใช้บนแป้นอังกฤษ เลือกภาษา แล้วเพิ่มคำบรรทัดละคำ " +
            "จะใส่น้ำหนัก (boost) ต่อท้ายก็ได้ เช่น \"สวัสดี 6\" ไม่ใส่จะใช้ค่าเริ่มต้นด้านล่าง", 13f))
        root.addView(RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            val th = RadioButton(context).apply { text = "ไทย"; id = View.generateViewId() }
            val en = RadioButton(context).apply { text = "English"; id = View.generateViewId() }
            addView(th); addView(en)
            check(th.id)
            setOnCheckedChangeListener { _, id -> addLanguage = if (id == en.id) UserDictionary.Language.ENGLISH else UserDictionary.Language.THAI }
        })
        val input = EditText(this).apply {
            hint = "บิทแฟคตอรี่\nสวัสดี 6\n(English: bitfactory)"; minLines = 3; gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        root.addView(input)
        addResult = text("", 13f); root.addView(addResult)
        row(button("เพิ่มคำ") {
            val r = dict.add(input.text.toString(), addLanguage)
            input.setText("")
            addResult.text = buildString {
                append("เพิ่ม ${r.added} คำ, อัปเดต ${r.updated} คำ")
                if (r.rejected.isNotEmpty()) append("\nใช้ไม่ได้ ${r.rejected.size} คำ: " + r.rejected.joinToString("; ") { "${it.first} (${it.second})" })
            }
            refreshWords()
        })
        root.addView(text("สำรอง/ย้ายคำศัพท์ด้วยไฟล์ข้อความ เลือก Google Drive (หรือที่เก็บอื่น) จากหน้าต่างเลือกไฟล์ของระบบ " +
            "ต้องติดตั้งแอป Drive และล็อกอินไว้ ไม่ต้องตั้งค่าอะไรเพิ่ม นำเข้าจะรวมกับคำที่มีอยู่ (คำซ้ำจะอัปเดต boost)", 13f))
        row(
            button("ส่งออกไป Drive") {
                val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                    .putExtra(Intent.EXTRA_TITLE, "swipe-keyboard-my-words.txt")
                try { startActivityForResult(i, REQ_EXPORT) } catch (t: Throwable) { addResult.text = "เปิดหน้าต่างเลือกไฟล์ไม่ได้" }
            },
            button("นำเข้าจาก Drive") {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "text/*", "application/octet-stream"))
                try { startActivityForResult(i, REQ_IMPORT) } catch (t: Throwable) { addResult.text = "เปิดหน้าต่างเลือกไฟล์ไม่ได้" }
            },
        )
        wordLists = UserDictionary.Language.values().associateWith { lang ->
            val count = text("", 14f).apply { setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, px(16), 0, px(4)) }
            root.addView(count)
            row(button(if (lang == UserDictionary.Language.THAI) "ล้างคำไทย" else "ล้างคำอังกฤษ") {
                val n = dict.entries(lang).size
                if (n == 0) return@button
                AlertDialog.Builder(this).setMessage("ลบคำ${if (lang == UserDictionary.Language.THAI) "ไทย" else "อังกฤษ"}ทั้งหมด $n คำ?")
                    .setPositiveButton("ลบ") { _, _ -> dict.clear(lang); refreshWords() }.setNegativeButton("ยกเลิก", null).show()
            })
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            root.addView(list)
            count to list
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        try {
            when (requestCode) {
                REQ_EXPORT -> {
                    val text = dict.exportText()
                    contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    addResult.text = "ส่งออก ${dict.entries().size} คำแล้ว"
                }
                REQ_IMPORT -> {
                    val text = contentResolver.openInputStream(uri)!!.use { String(it.readBytes(), Charsets.UTF_8) }
                    val r = dict.add(text.removePrefix("\uFEFF"))
                    addResult.text = buildString {
                        append("นำเข้า: เพิ่ม ${r.added} คำ, อัปเดต ${r.updated} คำ")
                        if (r.rejected.isNotEmpty()) append("\nใช้ไม่ได้ ${r.rejected.size} คำ: " + r.rejected.take(10).joinToString("; ") { "${it.first} (${it.second})" } + if (r.rejected.size > 10) " …" else "")
                    }
                    refreshWords()
                }
            }
        } catch (t: Throwable) {
            CrashReporter.nonFatal(t, "dictionary-import-export")
            addResult.text = "ทำรายการไม่สำเร็จ: ${t.message ?: t.javaClass.simpleName}"
        }
    }

    private fun refreshWords() {
        for ((lang, views) in wordLists) {
            val (count, listView) = views
            val list = dict.entries(lang)
            val name = if (lang == UserDictionary.Language.THAI) "คำไทย" else "คำอังกฤษ"
            count.text = "$name: ${list.size} คำ" + if (list.isEmpty()) " (ยังไม่มี)" else ""
            listView.removeAllViews()
            for (e in list) {
                listView.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(context).apply { text = e.word; textSize = 18f }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(TextView(context).apply {
                        text = if (e.boost == null) "boost: ค่าเริ่มต้น" else "boost: ${if (e.boost == Math.rint(e.boost)) e.boost.toLong() else e.boost}"; textSize = 12f; alpha = .7f
                    })
                    addView(Button(context).apply { text = "ลบ"; setOnClickListener { dict.remove(e.word); refreshWords() } })
                })
            }
        }
    }

    // ---- 3. options ----------------------------------------------------------------------------------------
    private fun buildOptions() {
        header("3. ตัวเลือก")
        root.addView(text("ตำแหน่งแป้น (เว้นขอบประมาณ 1/4 ปุ่ม)", 14f))
        root.addView(RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            listOf("กลาง", "ถนัดซ้าย (ชิดซ้าย)", "ถนัดขวา (ชิดขวา)").forEachIndexed { i, label ->
                addView(RadioButton(context).apply { id = 100 + i; text = label; isChecked = prefs.handedness == i })
            }
            setOnCheckedChangeListener { _, id -> prefs.handedness = id - 100 }
        })
        switch("เว้นวรรคหลัง swipe ภาษาไทย (ปกติไม่เว้น)", prefs.spaceAfterSwipe) { prefs.spaceAfterSwipe = it }
        switch("เว้นวรรคหลัง swipe ภาษาอังกฤษ", prefs.spaceAfterSwipeEn) { prefs.spaceAfterSwipeEn = it }
        switch("สั่นเมื่อแตะ", prefs.haptic) { prefs.haptic = it }
        switch("แสดงเส้นทางนิ้วตอน swipe", prefs.showTrail) { prefs.showTrail = it }
        switch("แสดงคะแนน (score) ใต้แต่ละตัวเลือกคำ: score รวม และ l = ระยะตำแหน่ง, sh = ระยะรูปทรง (น้อย = ตรง)", prefs.debugScores) { prefs.debugScores = it }

        val heightLabel = text("", 14f); root.addView(heightLabel)
        fun setHeightText(v: Int) { heightLabel.text = "ความสูงแป้น: $v%" }
        setHeightText(prefs.heightPercent)
        root.addView(SeekBar(this).apply {
            max = 60; progress = prefs.heightPercent - 80
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { prefs.heightPercent = 80 + p; setHeightText(80 + p) }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })

        root.addView(text("boost เริ่มต้นของคำของฉัน (คำจะได้คะแนน ×(1+boost); ค่าเดิมของต้นแบบ = 4)", 14f))
        root.addView(EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(prefs.defaultBoost.let { if (it == Math.rint(it.toDouble()).toFloat()) it.toInt().toString() else it.toString() })
            setOnFocusChangeListener { _, focus -> if (!focus) text.toString().toFloatOrNull()?.takeIf { it >= 0 }?.let { prefs.defaultBoost = it } }
        })
    }

    // ---- 4. monitoring ----------------------------------------------------------------------------------------
    private fun buildMonitoring() {
        header("4. Firebase Crashlytics")
        root.addView(text("สถานะ: ${CrashReporter.statusText}", 14f))
        root.addView(text("ส่งเฉพาะข้อมูลเทคนิค (crash, เวลา decode, จำนวนคำ) ไม่ส่งข้อความที่พิมพ์/swipe หรือคำในดิกชันนารีของคุณ", 12f))
        root.addView(text("ชื่อผู้ทดสอบ (แสดงใน Crashlytics เพื่อแยกว่าใครเจอ):", 14f))
        root.addView(EditText(this).apply {
            setText(prefs.testerName); hint = "เช่น mid-pixel7"; inputType = InputType.TYPE_CLASS_TEXT
            setOnFocusChangeListener { _, focus -> if (!focus) { prefs.testerName = text.toString().trim(); CrashReporter.setTester(prefs.testerName) } }
        })
        row(
            button("ส่ง non-fatal ทดสอบ") {
                CrashReporter.sendTestNonFatal()
                Toast.makeText(this, if (CrashReporter.isActive) "ส่งแล้ว (รายงานขึ้นคอนโซลภายในไม่กี่นาที)" else "Firebase ยังไม่ได้ตั้งค่า — บันทึกใน logcat เท่านั้น", Toast.LENGTH_LONG).show()
            },
            button("ทดสอบ crash") {
                AlertDialog.Builder(this).setMessage("แอปจะปิดตัวทันที เปิดแอปอีกครั้งเพื่อให้ Crashlytics ส่งรายงาน")
                    .setPositiveButton("crash เลย") { _, _ -> CrashReporter.forceCrash() }.setNegativeButton("ยกเลิก", null).show()
            },
        )
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------
    private fun px(v: Int) = (v * dp).toInt()
    private fun header(s: String) = root.addView(TextView(this).apply { text = s; textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, px(24), 0, px(6)) })
    private fun text(s: String, size: Float) = TextView(this).apply { text = s; textSize = size; setPadding(0, px(4), 0, px(4)) }
    private fun button(label: String, onClick: () -> Unit) = Button(this).apply { text = label; setOnClickListener { onClick() } }
    private fun row(vararg views: View) = root.addView(LinearLayout(this).apply {
        views.forEach { addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
    })
    private fun switch(label: String, value: Boolean, onChange: (Boolean) -> Unit) = root.addView(Switch(this).apply {
        text = label; isChecked = value; setPadding(0, px(6), 0, px(6))
        setOnCheckedChangeListener { _: CompoundButton, c: Boolean -> onChange(c) }
    })
}
