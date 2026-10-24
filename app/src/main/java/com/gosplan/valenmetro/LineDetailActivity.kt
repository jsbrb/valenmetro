package com.gosplan.valenmetro

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Stop-by-stop route of one line. T3 fills in the destination chips and the
 * visual stop chain; for now it proves the navigation contract (number
 * handoff, theme, back) so T2 ships a coherent screen.
 */
class LineDetailActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_line_detail)

        ViewCompat.setOnApplyWindowInsetsListener(
            window.decorView.findViewById(android.R.id.content)
        ) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }

        val number = intent.getStringExtra(EXTRA_LINE_NUMBER).orEmpty()
        findViewById<TextView>(R.id.lineDetailTitle).text =
            getString(R.string.line_number_label, number)

        findViewById<TextView>(R.id.lineDetailBackButton).setOnClickListener { finish() }

        applyTheme()
    }

    override fun onResume() {
        super.onResume()
        applyTheme()
    }

    private fun applyTheme() {
        val colors = ThemeManager.getColors(this)
        findViewById<TextView>(R.id.lineDetailTitle)?.setTextColor(colors.primary)
        findViewById<View>(R.id.lineDetailSeparator)?.let {
            it.setBackgroundColor(colors.primary)
            it.alpha = 0.6f
        }
        findViewById<TextView>(R.id.lineDetailBackButton)?.let {
            it.setTextColor(Color.BLACK)
            it.setBackgroundColor(colors.buttonBg)
        }
    }

    companion object {
        const val EXTRA_LINE_NUMBER = "extra_line_number"
    }
}
