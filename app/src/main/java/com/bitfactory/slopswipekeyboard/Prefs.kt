package com.bitfactory.slopswipekeyboard

import android.content.Context
import android.content.SharedPreferences

/** All user-facing options. Read fresh by the IME every time an input view starts, so no change listeners are needed. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var spaceAfterSwipe: Boolean get() = sp.getBoolean("space_after_swipe", false); set(v) = sp.edit().putBoolean("space_after_swipe", v).apply()
    var spaceAfterSwipeEn: Boolean get() = sp.getBoolean("space_after_swipe_en", true); set(v) = sp.edit().putBoolean("space_after_swipe_en", v).apply()
    /** 0 = centred, 1 = left-handed (block at the left edge), 2 = right-handed */
    var handedness: Int get() = sp.getInt("handedness", 0); set(v) = sp.edit().putInt("handedness", v).apply()
    var haptic: Boolean get() = sp.getBoolean("haptic", true); set(v) = sp.edit().putBoolean("haptic", v).apply()
    var showTrail: Boolean get() = sp.getBoolean("show_trail", true); set(v) = sp.edit().putBoolean("show_trail", v).apply()
    var debugScores: Boolean get() = sp.getBoolean("debug_scores", false); set(v) = sp.edit().putBoolean("debug_scores", v).apply()
    /** 80..140 (%) */
    var heightPercent: Int get() = sp.getInt("height_percent", 115); set(v) = sp.edit().putInt("height_percent", v).apply()
    var defaultBoost: Float get() = sp.getFloat("default_boost", 4f); set(v) = sp.edit().putFloat("default_boost", v).apply()
    var testerName: String get() = sp.getString("tester_name", "") ?: ""; set(v) = sp.edit().putString("tester_name", v).apply()
}
