package com.example.metro_torrent

import android.graphics.Color
import android.os.Bundle
import com.example.metro_torrent.BuildConfig
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Info / About screen. Displays app metadata in the same retro LED style.
 * Keeps screen on (station display aesthetic).
 * Applies the current color theme to all views.
 */
class InfoActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep screen on — same as main display
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_info)

        // Apply current theme colors
        applyTheme()

        // Back button: close this activity and return to main
        val backButton = findViewById<TextView>(R.id.backButton)
        backButton.setOnClickListener { finish() }
    }

    private fun applyTheme() {
        val colors = ThemeManager.getColors(this)

        // Title
        findViewById<TextView>(R.id.infoTitle)?.setTextColor(colors.primary)

        // Top separator (amber with 60% alpha)
        findViewById<View>(R.id.infoSeparator1)?.let {
            it.setBackgroundColor(colors.primary)
            it.alpha = 0.6f
        }

        // App name
        findViewById<TextView>(R.id.infoAppName)?.setTextColor(colors.primary)

        // Version (dim) — read from BuildConfig instead of hardcoded string
        findViewById<TextView>(R.id.infoVersion)?.let {
            it.text = "v${BuildConfig.VERSION_NAME}"
            it.setTextColor(colors.dim)
        }

        // Description
        findViewById<TextView>(R.id.infoDescription)?.setTextColor(colors.primary)

        // Middle separator
        findViewById<View>(R.id.infoSeparator2)?.setBackgroundColor(colors.divider)

        // Developer
        findViewById<TextView>(R.id.infoDeveloper)?.setTextColor(colors.primary)

        // Personal message (dim)
        findViewById<TextView>(R.id.infoPersonalMsg)?.setTextColor(colors.dim)

        // Back button: black text on theme-colored background
        val backButton = findViewById<TextView>(R.id.backButton)
        backButton?.setTextColor(Color.BLACK)
        backButton?.setBackgroundColor(colors.buttonBg)
    }
}
