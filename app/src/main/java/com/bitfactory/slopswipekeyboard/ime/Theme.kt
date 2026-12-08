package com.bitfactory.slopswipekeyboard.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color

class Palette(
    val bg: Int, val key: Int, val keyFunc: Int, val keyPressed: Int, val text: Int, val hint: Int, val trail: Int, val accent: Int,
) {
    companion object {
        fun of(ctx: Context): Palette {
            val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return if (night) Palette(
                Color.parseColor("#1F2024"), Color.parseColor("#3A3C42"), Color.parseColor("#2B2D32"), Color.parseColor("#5A7FB8"),
                Color.parseColor("#F1F1F4"), Color.parseColor("#9A9EA6"), Color.parseColor("#FF922B"), Color.parseColor("#FF922B"))
            else Palette(
                Color.parseColor("#E8EAED"), Color.WHITE, Color.parseColor("#C9CDD3"), Color.parseColor("#B7D3FF"),
                Color.parseColor("#1B1B1F"), Color.parseColor("#7A7F87"), Color.parseColor("#E8590C"), Color.parseColor("#E8590C"))
        }
    }
}
