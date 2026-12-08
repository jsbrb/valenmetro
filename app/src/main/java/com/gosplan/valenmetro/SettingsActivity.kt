package com.gosplan.valenmetro

import android.graphics.Typeface
import android.os.Bundle
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Settings screen with retro LED aesthetic.
 *
 * Provides:
 * - Theme selection (Ámbar/Verde/Azul)
 * - Show arrival time toggle (default OFF)
 * - Language selection (Spanish/Valencian)
 *
 * Follows the same pattern as [InfoActivity]: applies theme colors programmatically,
 * keeps screen on, handles edge-to-edge insets.
 */
class SettingsActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) {
        // Apply the user-selected app language before any resource is read.
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep screen on — consistent with other screens
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_settings)

        // Handle system bar insets for SDK 35 edge-to-edge enforcement
        ViewCompat.setOnApplyWindowInsetsListener(
            window.decorView.findViewById(android.R.id.content)
        ) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }

        // Apply theme colors
        applyTheme()

        // Setup theme row
        setupThemeRow()

        // Setup arrival time switch
        setupArrivalTimeSwitch()

        // Setup language row
        setupLanguageRow()

        // Setup back button
        setupBackButton()
    }

    override fun onResume() {
        super.onResume()
        // Refresh theme display in case it changed
        applyTheme()
        updateCurrentThemeDisplay()
        updateCurrentLanguageDisplay()
    }

    private fun applyTheme() {
        val colors = ThemeManager.getColors(this)

        // Title
        findViewById<TextView>(R.id.settingsTitle)?.setTextColor(colors.primary)

        // Theme row
        findViewById<TextView>(R.id.themeLabel)?.setTextColor(colors.primary)
        findViewById<TextView>(R.id.currentTheme)?.setTextColor(colors.dim)

        // Arrival time row
        findViewById<TextView>(R.id.arrivalTimeLabel)?.setTextColor(colors.primary)

        // Language row
        findViewById<TextView>(R.id.languageLabel)?.setTextColor(colors.primary)
        findViewById<TextView>(R.id.currentLanguage)?.setTextColor(colors.dim)

        // Back button
        findViewById<TextView>(R.id.backButton)?.let {
            it.setTextColor(android.graphics.Color.BLACK)
            it.setBackgroundColor(colors.buttonBg)
        }

        // Switch tint
        val switch = findViewById<SwitchCompat>(R.id.showArrivalTimeSwitch)
        switch?.thumbTintList = android.content.res.ColorStateList.valueOf(colors.primary)
        switch?.trackTintList = android.content.res.ColorStateList.valueOf(colors.dim)
    }

    private fun setupThemeRow() {
        val themeRow = findViewById<LinearLayout>(R.id.themeRow)
        themeRow.setOnClickListener {
            showThemeSelector()
        }
        updateCurrentThemeDisplay()
    }

    private fun updateCurrentThemeDisplay() {
        val currentTheme = ThemeManager.getCurrentTheme(this)
        val themeDisplay = findViewById<TextView>(R.id.currentTheme)
        themeDisplay.text = getString(currentTheme.labelRes)
    }

    private fun setupArrivalTimeSwitch() {
        val switch = findViewById<SwitchCompat>(R.id.showArrivalTimeSwitch)
        switch.isChecked = SettingsManager.showArrivalTime(this)
        switch.setOnCheckedChangeListener { _, isChecked ->
            SettingsManager.setShowArrivalTime(this, isChecked)
        }
    }

    private fun showThemeSelector() {
        val currentTheme = ThemeManager.getCurrentTheme(this)
        val colors = ThemeManager.getColors(this)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 0)
        }

        var dialog: AlertDialog? = null

        ThemeManager.Theme.values().forEach { theme ->
            val themeColors = ThemeManager.getColorsForTheme(theme)
            val isSelected = theme == currentTheme
            val name = getString(theme.labelRes)
            val label = if (isSelected) "● $name" else "  $name"

            val optionView = TextView(this).apply {
                text = label
                setTextColor(themeColors.primary)
                textSize = 20f
                typeface = Typeface.MONOSPACE
                letterSpacing = 0.1f
                setPadding(32, 20, 32, 20)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    ThemeManager.saveTheme(this@SettingsActivity, theme)
                    applyTheme()
                    updateCurrentThemeDisplay()
                    dialog?.dismiss()
                }
            }
            container.addView(optionView)
        }

        dialog = AlertDialog.Builder(this, R.style.StationSelectorDialog)
            .setTitle(getString(R.string.theme_selector_title))
            .setView(container)
            .setNegativeButton(getString(R.string.theme_selector_cancel), null)
            .create()

        dialog.setOnShowListener {
            val titleView = dialog.findViewById<TextView>(
                resources.getIdentifier("alertTitle", "id", packageName)
            )
            titleView?.setTextColor(colors.primary)

            val negativeButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            negativeButton?.setTextColor(colors.primary)
        }

        dialog.show()
    }

    private fun setupBackButton() {
        findViewById<TextView>(R.id.backButton)?.setOnClickListener {
            finish()
        }
    }

    private fun setupLanguageRow() {
        val languageRow = findViewById<LinearLayout>(R.id.languageRow)
        languageRow.setOnClickListener {
            showLanguageSelector()
        }
        updateCurrentLanguageDisplay()
    }

    private fun updateCurrentLanguageDisplay() {
        val currentLang = SettingsManager.getLanguage(this)
        val languageDisplay = findViewById<TextView>(R.id.currentLanguage)
        languageDisplay.text = when (currentLang) {
            SettingsManager.LANG_SPANISH -> getString(R.string.language_spanish)
            SettingsManager.LANG_VALENCIAN -> getString(R.string.language_valencian)
            else -> getString(R.string.language_spanish)
        }
    }

    private fun showLanguageSelector() {
        val currentLang = SettingsManager.getLanguage(this)
        val colors = ThemeManager.getColors(this)

        val languages = listOf(
            SettingsManager.LANG_SPANISH to getString(R.string.language_spanish),
            SettingsManager.LANG_VALENCIAN to getString(R.string.language_valencian)
        )

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 0)
        }

        var dialog: AlertDialog? = null

        languages.forEach { (code, displayName) ->
            val isSelected = code == currentLang
            val label = if (isSelected) "● $displayName" else "  $displayName"

            val optionView = TextView(this).apply {
                text = label
                setTextColor(colors.primary)
                textSize = 20f
                typeface = Typeface.MONOSPACE
                letterSpacing = 0.1f
                setPadding(32, 20, 32, 20)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    SettingsManager.setLanguage(this@SettingsActivity, code)
                    applyTheme()
                    updateCurrentLanguageDisplay()
                    // Apply locale change
                    applyLocale(code)
                    dialog?.dismiss()
                }
            }
            container.addView(optionView)
        }

        dialog = AlertDialog.Builder(this, R.style.StationSelectorDialog)
            .setTitle(getString(R.string.settings_language))
            .setView(container)
            .setNegativeButton(getString(R.string.theme_selector_cancel), null)
            .create()

        dialog.setOnShowListener {
            val titleView = dialog.findViewById<TextView>(
                resources.getIdentifier("alertTitle", "id", packageName)
            )
            titleView?.setTextColor(colors.primary)

            val negativeButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            negativeButton?.setTextColor(colors.primary)
        }

        dialog.show()
    }

    private fun applyLocale(languageCode: String) {
        // Language is already persisted by the caller. Recreating the activity
        // re-runs attachBaseContext → LocaleHelper.wrap, which loads every
        // string resource in the new language. MainActivity picks the change
        // up in its own onResume (LocaleHelper.needsUpdate → recreate).
        recreate()
    }
}
