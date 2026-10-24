package com.gosplan.valenmetro

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.animation.AnimationUtils
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Home menu screen, opened from the departure board's MENÚ button. Presents
 * the app's three functions: nearest station, departure board, and trip planner.
 *
 * The two new features (nearest station, trip planner) are delivered in later
 * phases; until then their buttons render disabled with a "coming soon" label
 * so every intermediate release ships a coherent menu.
 *
 * Follows the same conventions as [InfoActivity]: retro LED styling, colors
 * applied programmatically via [ThemeManager], and locale applied before any
 * resource is read. Unlike the station display screens, it does NOT keep the
 * screen on — a menu does not need it.
 */
class HomeActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) {
        // Apply the user-selected app language before any resource is read.
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)

        // Handle system bar insets for SDK 35 edge-to-edge enforcement
        ViewCompat.setOnApplyWindowInsetsListener(
            window.decorView.findViewById(android.R.id.content)
        ) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }

        applyTheme()

        // Start subtle blink animation on personal message (if animations
        // enabled) — same treatment the departure board gives its footer.
        val animationScale = android.provider.Settings.Global.getFloat(
            contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        if (animationScale > 0f) {
            findViewById<TextView>(R.id.homePersonalMessage)?.startAnimation(
                AnimationUtils.loadAnimation(this, R.anim.blink)
            )
        }

        // Option: departure board — the current app.
        findViewById<TextView>(R.id.optionBoard).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }

        // Option: nearest station by geolocation.
        findViewById<TextView>(R.id.optionNearest).setOnClickListener {
            startActivity(Intent(this, NearestStationActivity::class.java))
        }

        // Option: trip planner.
        findViewById<TextView>(R.id.optionPlanner).setOnClickListener {
            startActivity(Intent(this, TripPlannerActivity::class.java))
        }

        // Option: view lines.
        findViewById<TextView>(R.id.optionLines).setOnClickListener {
            startActivity(Intent(this, LinesActivity::class.java))
        }

        // Bottom row quick access (icon+label stacks).
        findViewById<View>(R.id.homeInfoButton).setOnClickListener {
            startActivity(Intent(this, InfoActivity::class.java))
        }
        findViewById<View>(R.id.homeSettingsButton).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        // Exit: the app is closed from the home root.
        findViewById<TextView>(R.id.homeExitButton).setOnClickListener { finishAffinity() }
    }

    override fun onResume() {
        super.onResume()

        // Theme may have changed in Settings while we were paused → re-apply
        // fresh colors (applyTheme is idempotent over this screen's views).
        applyTheme()
    }

    /**
     * Applies the current theme colors. Enabled option buttons use the theme
     * button background (black text, like every button in the app); disabled
     * ones keep the background but the alpha set in [onCreate] tones them down.
     */
    private fun applyTheme() {
        val colors = ThemeManager.getColors(this)

        findViewById<TextView>(R.id.homeTitle)?.setTextColor(colors.primary)

        // App version under the title (same pattern as InfoActivity).
        findViewById<TextView>(R.id.homeVersion)?.let {
            it.text = "v${BuildConfig.VERSION_NAME}"
            it.setTextColor(colors.dim)
        }

        findViewById<View>(R.id.homeSeparator)?.let {
            it.setBackgroundColor(colors.primary)
            it.alpha = 0.6f
        }

        listOf(
            R.id.optionNearest, R.id.optionBoard, R.id.optionPlanner
        ).forEach { id ->
            findViewById<TextView>(id)?.let { option ->
                option.setTextColor(Color.BLACK)
                option.setBackgroundColor(colors.buttonBg)
            }
        }

        listOf(
            R.id.optionNearestDesc,
            R.id.optionBoardDesc,
            R.id.optionPlannerDesc,
            R.id.optionLinesDesc,
            R.id.homeInfoLabel, R.id.homeSettingsLabel,
            R.id.homePersonalMessage
        ).forEach { id ->
            findViewById<TextView>(id)?.setTextColor(colors.dim)
        }

        // Exit button: black text on theme-colored background.
        findViewById<TextView>(R.id.homeExitButton)?.let {
            it.setTextColor(Color.BLACK)
            it.setBackgroundColor(colors.buttonBg)
        }
    }
}
