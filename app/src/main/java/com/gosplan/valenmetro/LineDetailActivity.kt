package com.gosplan.valenmetro

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.gosplan.valenmetro.parser.GtfsParser
import com.gosplan.valenmetro.routing.LineCatalog
import com.gosplan.valenmetro.routing.LineInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Stop-by-stop route of one line. A destination chip selects the direction
 * (the feed's headsign IS the destination); the chain below renders the
 * ordered stops of that direction's longest trip, styled as a vertical rail
 * with the line's official color and a distinct marker at both terminals.
 */
class LineDetailActivity : AppCompatActivity() {

    private var catalog: List<LineInfo>? = null
    private var lineColor: Int = Color.parseColor("#FEC601")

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

        lifecycleScope.launch {
            val line = withContext(Dispatchers.IO) {
                val context = applicationContext
                LineCatalog.build(
                    routes = GtfsParser.parseRoutes(context),
                    trips = GtfsParser.parseTrips(context),
                    stopTimesByTrip = GtfsParser.parseStopTimesByTrip(context),
                    stops = GtfsParser.parseStops(context)
                ).firstOrNull { it.number == number }
            }
            if (line != null) {
                lineColor = line.colors.firstOrNull()
                    ?.let { runCatching { Color.parseColor("#$it") }.getOrNull() }
                    ?: lineColor
                renderChips(line)
            }
        }

        applyTheme()
    }

    override fun onResume() {
        super.onResume()
        applyTheme()
    }

    /** Builds one chip per destination; the first (longest) is selected. */
    private fun renderChips(line: LineInfo) {
        val chips = findViewById<LinearLayout>(R.id.lineDetailChips)
        chips.removeAllViews()
        val density = resources.displayMetrics.density
        var selected: TextView? = null

        line.destinations.forEach { destination ->
            val chip = TextView(this).apply {
                text = destination.headsign
                textSize = 14f
                typeface = Typeface.MONOSPACE
                setPadding(
                    (14 * density).toInt(), (8 * density).toInt(),
                    (14 * density).toInt(), (8 * density).toInt()
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (10 * density).toInt() }
                setOnClickListener { selectDestination(line, destination.headsign) }
            }
            chips.addView(chip)
            if (selected == null) selected = chip
        }
        selected?.let { styleChip(it, selected = true) }
        line.destinations.firstOrNull()?.let { selectDestination(line, it.headsign) }
    }

    /** Restyles the chip row and renders the chosen direction's stop chain. */
    private fun selectDestination(line: LineInfo, headsign: String) {
        val chips = findViewById<LinearLayout>(R.id.lineDetailChips)
        for (i in 0 until chips.childCount) {
            val chip = chips.getChildAt(i) as TextView
            styleChip(chip, selected = chip.text.toString() == headsign)
        }
        val destination = line.destinations.first { it.headsign == headsign }
        renderStops(destination.stops)
    }

    private fun styleChip(chip: TextView, selected: Boolean) {
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 20f
            if (selected) {
                setColor(lineColor)
                setStroke(2, lineColor)
            } else {
                setColor(Color.TRANSPARENT)
                setStroke(2, lineColor)
            }
        }
        chip.background = bg
        chip.setTextColor(if (selected) Color.BLACK else lineColor)
        chip.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
    }

    /**
     * Renders the vertical rail: one row per stop; interior rows carry a full
     * connecting line, the first/last rows half of it, and terminals get a
     * larger dot with the station name in bold.
     */
    private fun renderStops(stops: List<com.gosplan.valenmetro.model.Stop>) {
        val container = findViewById<LinearLayout>(R.id.lineDetailStops)
        container.removeAllViews()
        val colors = ThemeManager.getColors(this)
        val density = resources.displayMetrics.density
        val rowHeight = (44 * density).toInt()
        val railWidth = (3 * density).toInt()

        stops.forEachIndexed { index, stop ->
            val isFirst = index == 0
            val isLast = index == stops.lastIndex

            val name = TextView(this).apply {
                text = stop.name.uppercase()
                textSize = if (isFirst || isLast) 15f else 14f
                typeface = Typeface.MONOSPACE
                setTextColor(colors.primary)
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * density).toInt(), 0, 0, 0)
                if (isFirst || isLast) {
                    paint.isFakeBoldText = true
                }
            }

            val rail = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (24 * density).toInt(), ViewGroup.LayoutParams.MATCH_PARENT
                )
                // Connecting line: full for interior rows, half at the ends.
                val lineView = View(this@LineDetailActivity).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        railWidth, if (isFirst || isLast) rowHeight / 2 else rowHeight
                    ).apply {
                        gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
                        topMargin = if (isFirst) rowHeight / 2 else 0
                    }
                    setBackgroundColor(lineColor)
                }
                addView(lineView)
                // Stop dot: terminals are bigger.
                val dotSize = ((if (isFirst || isLast) 16 else 12) * density).toInt()
                val dot = View(this@LineDetailActivity).apply {
                    layoutParams = FrameLayout.LayoutParams(dotSize, dotSize).apply {
                        gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
                        topMargin = rowHeight / 2 - dotSize / 2
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(lineColor)
                        setStroke((2 * density).toInt(), Color.BLACK)
                    }
                }
                addView(dot)
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, rowHeight
                )
                addView(rail)
                addView(name, LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
                ))
            }
            container.addView(row)
        }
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
