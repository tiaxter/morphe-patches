package io.github.tiaxter.extension.whatsposed.live

import android.app.Activity
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.util.Log

/** The main colour of WhatsApp, as changed by the theme of WhatsPosed. */
internal object ThemeColor {

    private const val TAG = "LiveTranscription"
    private const val DEFAULT = 0xFF25D366.toInt()

    fun of(activity: Activity, bridge: WhatsPosedBridge, preferences: SharedPreferences): Int {
        val color = try {
            materialExpressive(activity, preferences) ?: bridge.themedColor(ofWhatsApp(activity))
        } catch (e: Exception) {
            Log.e(TAG, "Error while reading the theme", e)
            DEFAULT
        }
        return color or Color.BLACK
    }

    private fun ofWhatsApp(activity: Activity): Int {
        val attributes = activity.obtainStyledAttributes(intArrayOf(android.R.attr.colorAccent))
        try {
            return attributes.getColor(0, DEFAULT)
        } finally {
            attributes.recycle()
        }
    }

    /** This theme does not change the colours of WhatsApp, but has its own: see resolvePalette in WhatsPosed. */
    private fun materialExpressive(activity: Activity, preferences: SharedPreferences): Int? {
        if (!preferences.getBoolean("me_enabled", false)) return null
        val theme = preferences.getString("active_ui_theme", null)
        val isActive = if (theme.isNullOrBlank()) {
            // The other themes come first
            listOf("skeuoui_enabled", "miuix_enabled", "ios27_enabled").none { preferences.getBoolean(it, false) }
        } else {
            theme == "material_expressive"
        }
        if (!isActive) return null

        val isDark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val base = if (isDark) DEFAULT else 0xFF128C4A.toInt()
        val target = when (preferences.getString("me_color_source", null) ?: "monet") {
            "monet" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                activity.getColor(
                    if (isDark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
                )
            } else {
                base
            }

            "custom" -> preferences.getInt("primary_color", 0).takeIf { it != 0 } ?: base
            else -> base
        }
        return blend(base, target, preferences.getInt("me_monet_intensity", 70).coerceIn(0, 100) / 100f)
    }

    private fun blend(from: Int, to: Int, ratio: Float): Int {
        fun mix(channel: (Int) -> Int) = (channel(from) * (1 - ratio) + channel(to) * ratio).toInt()
        return Color.rgb(mix(Color::red), mix(Color::green), mix(Color::blue))
    }
}
