package com.gosplan.valenmetro

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.view.animation.AnimationUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.gosplan.valenmetro.data.TrainRepository
import com.gosplan.valenmetro.model.NextTrain
import com.gosplan.valenmetro.model.Stop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Main (and only) activity. Displays upcoming metro trains at Torrent station
 * in a retro LED panel style.
 *
 * Key features:
 * - Keeps screen on while active (like a real station display)
 * - Auto-refreshes every 15 seconds
 * - Works in both portrait and landscape
 * - All data parsed locally from bundled GTFS files
 * - Switchable color themes (Ámbar, Verde, Azul)
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val NO_STATION = -1
        private const val DEFAULT_STOP_NAME = "Torrent"
        private const val PREFS_NAME = "metro_torrent_prefs"
        private const val PREF_STOP_ID = "selected_stop_id"
        private const val PREF_STOP_NAME = "selected_stop_name"
        private const val REFRESH_INTERVAL_MS = 15_000L
        private const val MAX_TRAINS = 10
    }

    private lateinit var repository: TrainRepository
    private var refreshJob: Job? = null
    private var clockJob: Job? = null
    private var isDataLoaded = false

    // Station selection
    private var currentStopId: Int = NO_STATION
    private var stops: List<Stop> = emptyList()

    // Theme — lateinit because getSharedPreferences requires Activity base context
    // which is not available during construction (before attachBaseContext)
    private lateinit var themeColors: ThemeManager.ThemeColors

    // Views
    private lateinit var clockDisplay: TextView
    private lateinit var stationName: TextView
    private lateinit var trainListContainer: LinearLayout
    private lateinit var statusMessage: TextView
    private lateinit var lastUpdate: TextView
    private lateinit var personalMessage: TextView
    private lateinit var exitButton: TextView
    private lateinit var infoButton: ImageButton
    private lateinit var themeButton: ImageButton
    private lateinit var topSeparator: View
    private lateinit var headerRow: LinearLayout
    private lateinit var headerSeparator: View
    private lateinit var bottomSeparator: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep screen on — this is a station display
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_main)

        // Handle system bar insets for SDK 35 edge-to-edge enforcement.
        // On Android 15+ the app draws behind the status and navigation bars,
        // so we add their height as padding on the content frame.
        ViewCompat.setOnApplyWindowInsetsListener(
            window.decorView.findViewById(android.R.id.content)
        ) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }

        // Load theme colors
        themeColors = ThemeManager.getColors(this)

        // Restore last selected station from SharedPreferences
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        currentStopId = prefs.getInt(PREF_STOP_ID, NO_STATION)
        val savedStopName = prefs.getString(PREF_STOP_NAME, null)

        // Bind views
        clockDisplay = findViewById(R.id.clockDisplay)
        stationName = findViewById(R.id.stationName)
        trainListContainer = findViewById(R.id.trainListContainer)
        statusMessage = findViewById(R.id.statusMessage)
        lastUpdate = findViewById(R.id.lastUpdate)
        personalMessage = findViewById(R.id.personalMessage)
        exitButton = findViewById(R.id.exitButton)
        infoButton = findViewById(R.id.infoButton)
        themeButton = findViewById(R.id.themeButton)
        topSeparator = findViewById(R.id.topSeparator)
        headerRow = findViewById(R.id.headerRow)
        headerSeparator = findViewById(R.id.headerSeparator)
        bottomSeparator = findViewById(R.id.bottomSeparator)

        // Set restored station name or prompt to select
        stationName.text = if (currentStopId != NO_STATION && savedStopName != null) {
            savedStopName.uppercase()
        } else {
            getString(R.string.tap_to_select_station)
        }

        repository = TrainRepository(this)

        // Station selector: tapping the station name opens a dropdown
        stationName.setOnClickListener { showStationSelector() }

        // Exit button: close the app completely
        exitButton.setOnClickListener { finishAffinity() }

        // Info button: open info screen
        infoButton.setOnClickListener {
            startActivity(Intent(this, InfoActivity::class.java))
        }

        // Theme button: open theme selector
        themeButton.setOnClickListener { showThemeSelector() }

        // Apply theme colors to all views
        applyTheme()

        // Start the clock immediately
        startClock()

        // Start subtle blink animation on personal message
        val blinkAnim = AnimationUtils.loadAnimation(this, R.anim.blink)
        personalMessage.startAnimation(blinkAnim)

        // Load GTFS data in background, then start auto-refresh
        lifecycleScope.launch {
            showLoading()
            withContext(Dispatchers.IO) {
                repository.loadData()
                val spanishCollator = Collator.getInstance(Locale("es", "ES")).apply { strength = Collator.PRIMARY }
                stops = repository.getStops().sortedWith(compareBy(spanishCollator) { it.name })
            }
            isDataLoaded = true
            if (currentStopId == NO_STATION) {
                trainListContainer.removeAllViews()
                statusMessage.visibility = View.VISIBLE
                statusMessage.text = getString(R.string.select_station_prompt)
                lastUpdate.text = ""
                showStationSelector()
            } else {
                refreshTrainList()
                startAutoRefresh()
            }
        }
    }

    override fun onResume() {
        super.onResume()

        // Reload theme in case it was changed and user navigated back
        val newColors = ThemeManager.getColors(this)
        if (newColors != themeColors) {
            themeColors = newColors
            applyTheme()
        }

        startClock()
        if (isDataLoaded) {
            refreshTrainList()
            startAutoRefresh()
        }
    }

    override fun onPause() {
        super.onPause()
        refreshJob?.cancel()
        clockJob?.cancel()
    }

    // ── Theme ──────────────────────────────────────────────────────────

    private fun applyTheme() {
        val colors = themeColors

        // App title
        findViewById<TextView>(R.id.appTitle)?.setTextColor(colors.primary)

        // Text colors
        clockDisplay.setTextColor(colors.primary)
        stationName.setTextColor(colors.primary)
        statusMessage.setTextColor(colors.primary)
        personalMessage.setTextColor(colors.dim)
        lastUpdate.setTextColor(colors.dim)

        // Separator colors
        topSeparator.setBackgroundColor(colors.primary)
        topSeparator.alpha = 0.6f
        headerSeparator.setBackgroundColor(colors.divider)
        bottomSeparator.setBackgroundColor(colors.divider)

        // Header row text (dim color for column headers)
        for (i in 0 until headerRow.childCount) {
            val child = headerRow.getChildAt(i)
            if (child is TextView) {
                child.setTextColor(colors.dim)
            }
        }

        // Exit button: black text on theme-colored background
        exitButton.setTextColor(Color.BLACK)
        exitButton.setBackgroundColor(colors.buttonBg)

        // Button icons: no tint — PNGs render with original colors

        // Update existing train rows (if any are already rendered)
        for (i in 0 until trainListContainer.childCount) {
            val row = trainListContainer.getChildAt(i)
            val destination = row.findViewById<TextView>(R.id.destination)
            val minutes = row.findViewById<TextView>(R.id.minutes)
            destination?.setTextColor(colors.primary)
            minutes?.setTextColor(colors.primary)
        }
    }

    private fun showThemeSelector() {
        val currentTheme = ThemeManager.getCurrentTheme(this)
        val colors = themeColors

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 0)
        }

        var dialog: AlertDialog? = null

        ThemeManager.Theme.values().forEach { theme ->
            val themeColors = ThemeManager.getColorsForTheme(theme)
            val isSelected = theme == currentTheme
            val label = if (isSelected) "\u25CF ${theme.displayName}" else "  ${theme.displayName}"

            val optionView = TextView(this).apply {
                text = label
                setTextColor(themeColors.primary)
                textSize = 20f
                typeface = android.graphics.Typeface.MONOSPACE
                letterSpacing = 0.1f
                setPadding(32, 20, 32, 20)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    ThemeManager.saveTheme(this@MainActivity, theme)
                    this@MainActivity.themeColors = ThemeManager.getColors(this@MainActivity)
                    applyTheme()
                    refreshTrainList()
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
            // Apply current theme color to dialog chrome
            val titleView = dialog.findViewById<TextView>(
                resources.getIdentifier("alertTitle", "id", packageName)
            )
            titleView?.setTextColor(colors.primary)

            val negativeButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            negativeButton?.setTextColor(colors.primary)
        }

        dialog.show()
    }

    // ── Data Loading ────────────────────────────────────────────────────

    private fun refreshTrainList() {
        if (!isDataLoaded) return

        if (currentStopId == NO_STATION) {
            trainListContainer.removeAllViews()
            statusMessage.visibility = View.VISIBLE
            statusMessage.text = getString(R.string.select_station_prompt)
            lastUpdate.text = ""
            return
        }

        lifecycleScope.launch {
            val trains = withContext(Dispatchers.IO) {
                repository.getNextTrains(currentStopId, MAX_TRAINS)
            }
            updateUI(trains)
        }
    }

    private fun startAutoRefresh() {
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch {
            while (true) {
                delay(REFRESH_INTERVAL_MS)
                refreshTrainList()
            }
        }
    }

    // ── Station Selector ──────────────────────────────────────────────

    private fun showStationSelector() {
        if (stops.isEmpty()) return

        val colors = themeColors
        val allStationNames = stops.map { it.name.uppercase() }

        // ── Custom adapter that styles each item with retro LED look ──
        val filteredNames = ArrayList(allStationNames)
        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, filteredNames) {
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val view = super.getView(position, convertView, parent)
                val text = view as TextView
                text.setTextColor(colors.primary)
                text.textSize = 16f
                text.typeface = android.graphics.Typeface.MONOSPACE
                text.setPadding(24, 12, 24, 12)
                return view
            }
        }

        // ── Build custom dialog layout programmatically ──
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 0)
        }

        // Search EditText with retro LED styling
        val searchField = EditText(this, null, 0, R.style.StationSearchEditText).apply {
            hint = getString(R.string.search_station_hint)
            setTextColor(Color.BLACK)
            setHintTextColor(colors.dim)
        }
        container.addView(searchField)

        // ListView for filtered stations
        val listView = ListView(this).apply {
            this.adapter = adapter
            dividerHeight = 0
        }
        container.addView(
            listView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        // ── Build the dialog ──
        val dialog = AlertDialog.Builder(this, R.style.StationSelectorDialog)
            .setTitle(getString(R.string.station_selector_title))
            .setView(container)
            .setNegativeButton(getString(R.string.station_selector_cancel), null)
            .create()

        // Prevent dismissing when no station is selected yet
        if (currentStopId == NO_STATION) {
            dialog.setCancelable(false)
            dialog.setCanceledOnTouchOutside(false)
        }

        // ── Filter logic: TextWatcher updates the adapter in real-time ──
        searchField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                val query = s.toString().trim()
                filteredNames.clear()
                if (query.isEmpty()) {
                    filteredNames.addAll(allStationNames)
                } else {
                    allStationNames.filterTo(filteredNames) {
                        it.contains(query, ignoreCase = true)
                    }
                }
                adapter.notifyDataSetChanged()
            }
        })

        // ── Station click: select, save, and close ──
        listView.setOnItemClickListener { _, _, position, _ ->
            val selectedName = filteredNames[position]
            val indexInAll = allStationNames.indexOf(selectedName)
            if (indexInAll >= 0) {
                val selected = stops[indexInAll]
                currentStopId = selected.id
                stationName.text = selected.name.uppercase()

                // Persist selection so it survives app restart
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putInt(PREF_STOP_ID, selected.id)
                    .putString(PREF_STOP_NAME, selected.name)
                    .apply()

                refreshTrainList()
            }
            dialog.dismiss()
        }

        // Auto-open keyboard when dialog appears
        dialog.setOnShowListener {
            searchField.requestFocus()
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT)

            // Apply theme color to dialog chrome
            val titleView = dialog.findViewById<TextView>(
                resources.getIdentifier("alertTitle", "id", packageName)
            )
            titleView?.setTextColor(colors.primary)

            val negativeButton = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            negativeButton?.setTextColor(colors.primary)
        }

        dialog.show()
    }

    // ── Clock ──────────────────────────────────────────────────────────

    private val clockFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private fun startClock() {
        clockJob?.cancel()
        // Update immediately
        clockDisplay.text = clockFormat.format(Date())
        clockJob = lifecycleScope.launch {
            while (true) {
                delay(1_000L)
                clockDisplay.text = clockFormat.format(Date())
            }
        }
    }

    // ── UI ──────────────────────────────────────────────────────────────

    private fun showLoading() {
        trainListContainer.removeAllViews()
        statusMessage.visibility = View.VISIBLE
        statusMessage.text = getString(R.string.loading)
        lastUpdate.text = ""
    }

    private fun updateUI(trains: List<NextTrain>) {
        trainListContainer.removeAllViews()

        if (trains.isEmpty()) {
            statusMessage.visibility = View.VISIBLE
            statusMessage.text = getString(R.string.no_trains)
        } else {
            statusMessage.visibility = View.GONE
            trains.forEach { train ->
                trainListContainer.addView(createTrainRow(train))
            }
        }

        // Update timestamp
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        lastUpdate.text = "${getString(R.string.last_update_prefix)} ${timeFormat.format(Date())}"
    }

    /**
     * Creates a single train row view programmatically.
     * This approach avoids the RecyclerView overhead for a list of max 10 items.
     */
    private fun createTrainRow(train: NextTrain): View {
        val rowLayout = layoutInflater.inflate(
            R.layout.item_train,
            trainListContainer,
            false
        )

        // Line badge with route color
        val lineBadge = rowLayout.findViewById<TextView>(R.id.lineBadge)
        lineBadge.text = train.line
        lineBadge.background = createLineBadgeBackground(train.routeColor)

        // Destination
        val destination = rowLayout.findViewById<TextView>(R.id.destination)
        destination.text = train.destination
        destination.setTextColor(themeColors.primary)

        // Minutes remaining
        val minutes = rowLayout.findViewById<TextView>(R.id.minutes)
        minutes.text = formatMinutes(train.minutes)
        minutes.setTextColor(themeColors.primary)

        return rowLayout
    }

    /**
     * Creates a rounded rectangle background for the line badge
     * using the route's color from GTFS data.
     */
    private fun createLineBadgeBackground(hexColor: String): GradientDrawable {
        val color = try {
            Color.parseColor("#$hexColor")
        } catch (e: Exception) {
            themeColors.primary // Fallback to current theme color
        }

        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = 4f
        }
    }

    /**
     * Formats minutes for display:
     * - 0 min → ">>>" (train arriving now)
     * - 1+ min → number
     */
    private fun formatMinutes(minutes: Int): String {
        return if (minutes <= 0) {
            getString(R.string.arriving)
        } else {
            minutes.toString()
        }
    }
}
