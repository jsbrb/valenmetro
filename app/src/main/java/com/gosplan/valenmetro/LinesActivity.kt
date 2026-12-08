package com.gosplan.valenmetro

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.gosplan.valenmetro.ui.applySystemBarInsetsPadding
import androidx.lifecycle.lifecycleScope
import com.gosplan.valenmetro.parser.GtfsParser
import com.gosplan.valenmetro.routing.LineCatalog
import com.gosplan.valenmetro.routing.LineInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "View lines" screen: the ten rider-facing lines of the network with their
 * official GTFS colors and destinations. Tapping a line opens
 * [LineDetailActivity] for its stop-by-stop route.
 */
class LinesActivity : AppCompatActivity() {

    companion object {
        /**
         * Test seam: replaces the GTFS catalog build when set. Production
         * leaves it null; tests inject a failing loader to exercise the
         * graceful-degradation path (previously an uncaught coroutine crash).
         */
        @Volatile
        @androidx.annotation.VisibleForTesting
        var catalogOverride: ((android.content.Context) -> List<LineInfo>)? = null
    }

    private lateinit var list: ListView
    private lateinit var loading: ProgressBar
    private lateinit var errorView: TextView

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lines)

        applySystemBarInsetsPadding()

        list = findViewById(R.id.linesList)
        loading = findViewById(R.id.linesLoading)
        errorView = findViewById(R.id.linesError)

        findViewById<TextView>(R.id.linesBackButton).setOnClickListener { finish() }

        lifecycleScope.launch {
            try {
                val catalog = withContext(Dispatchers.IO) {
                    val context = applicationContext
                    catalogOverride?.invoke(context) ?: LineCatalog.build(
                        routes = GtfsParser.parseRoutes(context),
                        trips = GtfsParser.parseTrips(context),
                        stopTimesByTrip = GtfsParser.parseStopTimesByTrip(context),
                        stops = GtfsParser.parseStops(context)
                    )
                }
                loading.visibility = View.GONE
                list.adapter = LinesAdapter(catalog)
                list.setOnItemClickListener { _, _, position, _ ->
                    startActivity(
                        Intent(this@LinesActivity, LineDetailActivity::class.java)
                            .putExtra(LineDetailActivity.EXTRA_LINE_NUMBER, catalog[position].number)
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Graceful degradation (same contract as the nearest-station
                // and planner screens): a catalog build failure shows the
                // error state instead of crashing the process.
                loading.visibility = View.GONE
                errorView.visibility = View.VISIBLE
            }
        }

        applyTheme()
    }

    override fun onResume() {
        super.onResume()

        // Language changed in Settings while we were paused → recreate so
        // attachBaseContext re-wraps every resource in the new locale.
        if (LocaleHelper.needsUpdate(this)) {
            recreate()
            return
        }

        // Theme may have changed in Settings while we were paused → re-apply
        // fresh colors (applyTheme is idempotent over this screen's views).
        applyTheme()
    }

    private fun applyTheme() {
        val colors = ThemeManager.getColors(this)
        findViewById<TextView>(R.id.linesTitle)?.setTextColor(colors.primary)
        findViewById<View>(R.id.linesSeparator)?.let {
            it.setBackgroundColor(colors.primary)
            it.alpha = 0.6f
        }
        loading.indeterminateTintList = android.content.res.ColorStateList.valueOf(colors.primary)
        findViewById<TextView>(R.id.linesBackButton)?.let {
            it.setTextColor(Color.BLACK)
            it.setBackgroundColor(colors.buttonBg)
        }
        (list.adapter as? LinesAdapter)?.retheme(colors.primary, colors.dim)
    }

    /** Re-themes bound rows after a theme change; cheap (≤10 rows). */
    private class LinesAdapter(
        private val lines: List<LineInfo>
    ) : BaseAdapter() {

        private var primary = Color.parseColor("#FEC601")
        private var dim = Color.GRAY

        fun retheme(primary: Int, dim: Int) {
            this.primary = primary
            this.dim = dim
            notifyDataSetChanged()
        }

        override fun getCount() = lines.size
        override fun getItem(position: Int) = lines[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView
                ?: LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_line, parent, false)
            val line = lines[position]

            val badges = view.findViewById<LinearLayout>(R.id.lineBadges)
            if (badges.tag != line.number) {
                badges.removeAllViews()
                line.colors.take(2).forEach { hex ->
                    val circle = View(badges.context).apply {
                        val size = (16 * resources.displayMetrics.density).toInt()
                        layoutParams = LinearLayout.LayoutParams(size, size).apply {
                            marginEnd = (4 * resources.displayMetrics.density).toInt()
                        }
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(runCatching { Color.parseColor("#$hex") }
                                .getOrDefault(Color.WHITE))
                        }
                    }
                    badges.addView(circle)
                }
                badges.tag = line.number
            }

            view.findViewById<TextView>(R.id.lineNumber).apply {
                text = parent.context.getString(R.string.line_number_label, line.number)
                setTextColor(primary)
            }
            view.findViewById<TextView>(R.id.lineDestinations).apply {
                text = line.destinations.joinToString(" · ") { it.headsign }
                setTextColor(dim)
            }
            return view
        }
    }
}
