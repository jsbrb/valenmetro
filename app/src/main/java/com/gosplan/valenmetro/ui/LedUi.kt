package com.gosplan.valenmetro.ui

import android.app.Activity
import android.content.Context
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Shared UI plumbing extracted VERBATIM from the eight activities so a single
 * fix (e.g. display-cutout handling) lands in one place instead of eight.
 *
 * Every helper here reproduces the original inlined code exactly — same call
 * order, same listeners, same values — so behavior is unchanged by design.
 */

/**
 * Handle system bar insets for SDK 35 edge-to-edge enforcement: the app draws
 * behind the status and navigation bars, so their height is added as padding
 * on the content frame. (Previously duplicated in all eight activities.)
 */
fun Activity.applySystemBarInsetsPadding() {
    ViewCompat.setOnApplyWindowInsetsListener(
        window.decorView.findViewById(android.R.id.content)
    ) { view, windowInsets ->
        val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
        view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
        WindowInsetsCompat.CONSUMED
    }
}

/**
 * Apply the theme color to the dialog chrome (title + negative button),
 * matching the retro LED look. The title lookup uses the framework's internal
 * `alertTitle` id because AlertDialog does not expose the title view.
 * (Previously duplicated three times.)
 */
fun AlertDialog.applyLedDialogChrome(color: Int) {
    val titleView = findViewById<TextView>(
        context.resources.getIdentifier("alertTitle", "id", context.packageName)
    )
    titleView?.setTextColor(color)

    val negativeButton = getButton(AlertDialog.BUTTON_NEGATIVE)
    negativeButton?.setTextColor(color)
}

/**
 * True when system animations are enabled (ANIMATOR_DURATION_SCALE > 0).
 * Respect this before starting decorative animations.
 * (Previously duplicated between the board and the home menu.)
 */
fun Context.areAnimationsEnabled(): Boolean =
    android.provider.Settings.Global.getFloat(
        contentResolver,
        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    ) > 0f
