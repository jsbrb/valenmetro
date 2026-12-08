package com.gosplan.valenmetro

import android.content.Context
import android.graphics.Color
import androidx.annotation.StringRes

/**
 * Manages color themes for the retro LED display.
 * Supports three themes: Ámbar (default), Verde, and Azul.
 * Persists the selection in SharedPreferences alongside station preference.
 */
object ThemeManager {

    private const val PREF_THEME = "selected_theme"
    // Value frozen in SettingsManager (persisted-data contract).
    private const val PREFS_NAME = SettingsManager.PREFS_NAME

    // UI labels live in strings.xml (extracted from this enum; displayed values
    // unchanged). Resolution needs a Context, so the enum carries the resource id.
    enum class Theme(val key: String, @StringRes val labelRes: Int) {
        AMBER("amber", R.string.theme_amber),
        GREEN("green", R.string.theme_green),
        BLUE("blue", R.string.theme_blue)
    }

    data class ThemeColors(
        val primary: Int,
        val bright: Int,
        val dim: Int,
        val divider: Int,
        val buttonBg: Int
    )

    private val themeColors = mapOf(
        Theme.AMBER to ThemeColors(
            primary = Color.parseColor("#FF8C00"),
            bright = Color.parseColor("#FFA500"),
            dim = Color.parseColor("#CC7000"),
            divider = Color.parseColor("#4DFF8C00"),
            buttonBg = Color.parseColor("#FF8C00")
        ),
        Theme.GREEN to ThemeColors(
            primary = Color.parseColor("#00FF41"),
            bright = Color.parseColor("#33FF66"),
            dim = Color.parseColor("#009926"),
            divider = Color.parseColor("#4D00FF41"),
            buttonBg = Color.parseColor("#00FF41")
        ),
        Theme.BLUE to ThemeColors(
            primary = Color.parseColor("#00BFFF"),
            bright = Color.parseColor("#33CCFF"),
            dim = Color.parseColor("#0088AA"),
            divider = Color.parseColor("#4D00BFFF"),
            buttonBg = Color.parseColor("#00BFFF")
        )
    )

    fun getCurrentTheme(context: Context): Theme {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = prefs.getString(PREF_THEME, Theme.AMBER.key) ?: Theme.AMBER.key
        return Theme.values().find { it.key == key } ?: Theme.AMBER
    }

    fun saveTheme(context: Context, theme: Theme) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_THEME, theme.key)
            .apply()
    }

    fun getColors(context: Context): ThemeColors {
        return themeColors[getCurrentTheme(context)]!!
    }

    fun getColorsForTheme(theme: Theme): ThemeColors {
        return themeColors[theme]!!
    }
}
