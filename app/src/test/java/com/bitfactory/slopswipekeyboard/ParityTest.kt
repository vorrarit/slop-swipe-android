package com.bitfactory.slopswipekeyboard

import com.bitfactory.slopswipekeyboard.decoder.DecoderConfig
import com.bitfactory.slopswipekeyboard.decoder.Dictionary
import com.bitfactory.slopswipekeyboard.decoder.KedmaneeLayout
import com.bitfactory.slopswipekeyboard.decoder.QwertyLayout
import com.bitfactory.slopswipekeyboard.decoder.SwipeDecoder
import com.bitfactory.slopswipekeyboard.decoder.SwipeLayout
import com.bitfactory.slopswipekeyboard.decoder.UserWord
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/** The Kotlin decoder must rank and score like swipe_decoder (Python). Fixtures: tools/gen_android_assets.py */
class ParityTest {
    private class Fx(layout: SwipeLayout, dict: String, fixtureName: String) {
        val fixture = JSONObject(ParityTest::class.java.classLoader!!.getResource(fixtureName)!!.readText())
        val dec = SwipeDecoder(layout, DecoderConfig())

        init {
            dec.loadMain(Dictionary.readMain(File("src/main/assets/$dict").inputStream()))
            val u = fixture.getJSONArray("user")
            val rejected = dec.setUserWords((0 until u.length()).map {
                val a = u.getJSONArray(it); UserWord(a.getString(0), if (a.isNull(1)) null else a.getDouble(1))
            })
            assertTrue("user words rejected: $rejected", rejected.isEmpty())
        }

        fun flat(case: JSONObject): DoubleArray {
            val pts = case.getJSONArray("points")
            return DoubleArray(pts.length() * 2) { pts.getJSONArray(it / 2).getDouble(it % 2) }
        }

        fun check(label: String) {
            assertEquals("$label dictionary size", fixture.getInt("dict_size"), dec.size)
            val cases = fixture.getJSONArray("cases")
            var rankMismatch = 0; var worst = 0.0; var top1Same = 0
            val ms = ArrayList<Double>()
            for (c in 0 until cases.length()) {
                val case = cases.getJSONObject(c)
                val exp = case.getJSONArray("expected")
                val t0 = System.nanoTime()
                val got = dec.decode(flat(case), 5).candidates
                ms.add((System.nanoTime() - t0) / 1e6)
                assertEquals("$label result count, case $c (${case.getString("word")})", exp.length(), got.size)
                var sameOrder = true
                for (i in got.indices) {
                    val e = exp.getJSONArray(i)
                    val rel = abs(got[i].score - e.getDouble(1)) / max(1e-12, abs(e.getDouble(1)))
                    worst = max(worst, rel)
                    // words may legitimately swap only when scores are (near) tied
                    if (got[i].word != e.getString(0) && rel > 1e-6) sameOrder = false
                }
                if (!sameOrder) rankMismatch++
                if (got.isNotEmpty() && got[0].word == exp.getJSONArray(0).getString(0)) top1Same++
            }
            ms.sort()
            println("$label: cases=${cases.length()} rank mismatches=$rankMismatch top1 same=$top1Same worst rel score diff=$worst " +
                "decode ms median=${ms[ms.size / 2]} p95=${ms[(ms.size * 0.95).toInt()]}")
            assertEquals(0, rankMismatch)
            assertTrue("score diff too large: $worst", worst < 1e-4)
        }
    }

    @Test fun thaiMatchesPython() = Fx(KedmaneeLayout, "dict_th.tsv", "parity.json").check("th")

    @Test fun englishMatchesPython() = Fx(QwertyLayout, "dict_en.tsv", "parity_en.json").check("en")

    @Test fun emptyInputIsNoOp() {
        val fx = Fx(QwertyLayout, "dict_en.tsv", "parity_en.json")
        assertTrue(fx.dec.decode(DoubleArray(0), 5).candidates.isEmpty())
        assertTrue(fx.dec.decode(doubleArrayOf(1.0, 0.0), 5).candidates.isEmpty())
    }

    @Test fun englishUserWordIsCaseInsensitiveOnTheLayout() {
        assertEquals(QwertyLayout.keyPath("iPhone")!!.toList(), QwertyLayout.keyPath("iphone")!!.toList())
        assertTrue(QwertyLayout.keyPath("กา") == null && KedmaneeLayout.keyPath("go") == null)
    }

    @Test fun userParsing() {
        val p = Dictionary.parseUserText("# c\nสวัสดี\t6\nบิทแฟคตอรี่\n\nคำ 2.5\nwifi 6\n")
        assertEquals(listOf("สวัสดี", "บิทแฟคตอรี่", "คำ", "wifi"), p.map { it.word })
        assertEquals(listOf<Double?>(6.0, null, 2.5, 6.0), p.map { it.boost })
    }
}
