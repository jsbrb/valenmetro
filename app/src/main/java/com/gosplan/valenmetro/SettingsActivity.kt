package com.gosplan.valenmetro

import android.graphics.Color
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
 *
 * Follows the same pattern as [InfoActivity]: applies theme colors programmatically,
 * keeps screen on, handles edge-to-edge insets.
 */
class SettingsActivity : AppCompatActivity() {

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
    }

    override fun onResume() {
        super.onResume()
        // Refresh theme display in case it changed
        applyTheme()
        updateCurrentThemeDisplay()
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
        themeDisplay.text = currentTheme.displayName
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
            val label = if (isSelected) "● ${theme.displayName}" else "  ${theme.displayName}"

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
}
