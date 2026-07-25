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
import com.gosplan.valenmetro.data.incidencias.IncidenciasDisplay
import com.gosplan.valenmetro.data.incidencias.IncidenciasRepository
import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.Train
import com.gosplan.valenmetro.model.TrainResult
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
 * Main activity. Displays upcoming metro trains at the selected station
 * in a retro LED panel style, with real-time data from MetroAPI when available.
 *
 * Key features:
 * - Keeps screen on while active (like a real station display)
 * - Online-first with GTFS fallback — provenance badge shows data source
 * - Previsions auto-refresh every 75 seconds
 * - Incidencias auto-refresh every 120 seconds
 * - Global incidencias banner + per-stop incidencia section (zero noise when empty)
 * - Works in both portrait and landscape
 * - Switchable color themes (Ámbar, Verde, Azul)
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val NO_STATION = -1
        private const val PREFS_NAME = "metro_torrent_prefs"
        private const val PREF_STOP_ID = "selected_stop_id"
        private const val PREF_STOP_NAME = "selected_stop_name"

        /** Previsions refresh interval (spec: 60–90s window, 75s = midpoint). */
        private const val PREVISIONS_REFRESH_MS = 75_000L

        /** Incidencias refresh interval (spec: 120s, matches cache TTL). */
        private const val INCIDENCIAS_REFRESH_MS = 120_000L

        private const val MAX_TRAINS = 10

        /**
         * Static line → hex-color map for resolving badge colors on real-time
         * trains, which carry no route color from the API.
         * Mirrors GTFS routes.txt official FGV colors.
         */
        private val LINE_COLORS = mapOf(
            "1" to "E3AD43",
            "2" to "D2438C",
            "3" to "C31F3D",
            "4" to "054F8C",
            "5" to "008D62",
            "6" to "8466A9",
            "7" to "DA852C",
            "8" to "39B4C9",
            "9" to "A47852",
            "10" to "1B3967"
        )
    }

    private lateinit var repository: TrainRepository
    private var incidenciasRepository: IncidenciasRepository? = null

    private var refreshJob: Job? = null
    private var incidenciasJob: Job? = null
    private var clockJob: Job? = null
    private var countdownJob: Job? = null
    private var isDataLoaded = false

    /** Last real-time result — the source of truth for the client-side countdown. */
    private var lastRealTimeResult: TrainResult.RealTime? = null

    // Station selection
    private var currentStopId: Int = NO_STATION
    private var stops: List<Stop> = emptyList()

    /** Line codes serving the current stop — used for incidencias classification. */
    private var activeStopLines: Set<String> = emptySet()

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

    // MetroAPI integration views
    private lateinit var provenanceIndicator: TextView
    private lateinit var incidenciasBanner: LinearLayout
    private lateinit var stopIncidencia: LinearLayout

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

        // Bind MetroAPI integration views
        provenanceIndicator = findViewById(R.id.provenanceIndicator)
        incidenciasBanner = findViewById(R.id.incidenciasBanner)
        stopIncidencia = findViewById(R.id.stopIncidencia)

        // Set restored station name or prompt to select
        stationName.text = if (currentStopId != NO_STATION && savedStopName != null) {
            savedStopName.uppercase()
        } else {
            getString(R.string.tap_to_select_station)
        }

        // Wire repositories via manual DI container.
        // When ENABLE_METROAPI is false, remote=null and incidenciasRepository=null —
        // the app behaves identically to the pre-integration offline version.
        repository = AppContainer.createTrainRepository(this)
        incidenciasRepository = AppContainer.createIncidenciasRepository(this)

        // Station selector: tapping the station name opens a dropdown
        findViewById<LinearLayout>(R.id.stationNameContainer).setOnClickListener { showStationSelector() }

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

                // Pre-compute which lines serve the saved stop for incidencias classification
                if (currentStopId != NO_STATION) {
                    activeStopLines = repository.getLinesForStop(currentStopId)
                }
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
        incidenciasJob?.cancel()
        clockJob?.cancel()
        countdownJob?.cancel()
    }

    // ── Theme ──────────────────────────────────────────────────────────

    private fun applyTheme() {
        val colors = themeColors

        // App title
        findViewById<TextView>(R.id.appTitle)?.setTextColor(colors.primary)

        // Text colors
        clockDisplay.setTextColor(colors.primary)
        stationName.setTextColor(colors.primary)
        findViewById<TextView>(R.id.stationCaret).setTextColor(colors.dim)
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

        // Incidencias views: red text is always red (not theme-dependent),
        // but the provenance badge color is set per-result in updateUI.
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
            provenanceIndicator.visibility = View.GONE
            return
        }

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.getNextTrains(currentStopId, MAX_TRAINS)
            }
            updateUI(result)
        }
    }

    private fun startAutoRefresh() {
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch {
            while (true) {
                delay(PREVISIONS_REFRESH_MS)
                refreshTrainList()
            }
        }

        // Start incidencias refresh alongside previsions
        startIncidenciasRefresh()
    }

    /**
     * Starts the incidencias refresh loop (120s interval).
     *
     * No-ops when [incidenciasRepository] is null (feature flag off).
     * Performs an immediate first fetch, then loops.
     */
    private fun startIncidenciasRefresh() {
        val repo = incidenciasRepository ?: return

        incidenciasJob?.cancel()
        incidenciasJob = lifecycleScope.launch {
            // Immediate first fetch
            doIncidenciasRefresh(repo)
            while (true) {
                delay(INCIDENCIAS_REFRESH_MS)
                doIncidenciasRefresh(repo)
            }
        }
    }

    /**
     * Fetches classified incidencias and renders them.
     *
     * getIncidencias handles all internal errors (returns EMPTY on failure),
     * so this method never throws.
     */
    private suspend fun doIncidenciasRefresh(repo: IncidenciasRepository) {
        val display = withContext(Dispatchers.IO) {
            repo.getIncidencias(activeStopLines)
        }
        renderIncidencias(display)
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

        // ── Station click: select, save, compute lines, and close ──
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

                // Stop any running countdown from the previous station
                stopCountdown()

                // Recompute which lines serve this stop for incidencias classification,
                // then refresh both previsions and incidencias
                lifecycleScope.launch {
                    activeStopLines = withContext(Dispatchers.IO) {
                        repository.getLinesForStop(selected.id)
                    }
                    refreshTrainList()
                    // Immediate incidencias refresh with new stop lines
                    incidenciasRepository?.let { repo ->
                        doIncidenciasRefresh(repo)
                    }
                }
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

        // Pin the dialog window to a fixed height (~75% of the screen).
        //
        // AlertDialog defaults to WRAP_CONTENT: as the user types and the
        // filter shrinks the station list, the whole dialog resizes and
        // re-centers vertically, making the search field "jump down" on every
        // keystroke. Setting the window layout AFTER show() is the only
        // reliable fix — the container's own LayoutParams are overridden by
        // the AlertDialog's internal layout structure during show().
        //
        // With a fixed window height, the search EditText stays anchored at
        // the top (WRAP_CONTENT, no weight) and the ListView (weight=1,
        // height=0) fills a constant area and scrolls internally.
        val dm = resources.displayMetrics
        dialog.window?.setLayout(
            (dm.widthPixels * 0.9).toInt(),
            (dm.heightPixels * 0.75).toInt()
        )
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

    /**
     * Renders the train list and provenance badge based on the [TrainResult] variant.
     *
     * - [TrainResult.RealTime] → trains + green "EN VIVO" badge + starts client-side countdown
     * - [TrainResult.Scheduled] → trains + amber "PROGRAMADO" badge (stops countdown)
     * - [TrainResult.Error] → "no trains" message + amber "PROGRAMADO" badge (stops countdown)
     *
     * A blank/empty result state is impossible by construction (the repository
     * falls back to GTFS before returning Error).
     */
    private fun updateUI(result: TrainResult) {
        trainListContainer.removeAllViews()

        when (result) {
            is TrainResult.RealTime -> {
                showProvenanceBadge(live = true)
                renderTrains(result.trains)
                lastRealTimeResult = result
                startCountdown()
            }
            is TrainResult.Scheduled -> {
                showProvenanceBadge(live = false)
                renderTrains(result.trains)
                stopCountdown()
            }
            is TrainResult.Error -> {
                showProvenanceBadge(live = false)
                statusMessage.visibility = View.VISIBLE
                statusMessage.text = getString(R.string.no_trains)
                stopCountdown()
            }
        }

        // Update timestamp
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        lastUpdate.text = "${getString(R.string.last_update_prefix)} ${timeFormat.format(Date())}"
    }

    /**
     * Renders the train list, toggling the status message for empty results.
     */
    private fun renderTrains(trains: List<Train>) {
        if (trains.isEmpty()) {
            statusMessage.visibility = View.VISIBLE
            statusMessage.text = getString(R.string.no_trains)
        } else {
            statusMessage.visibility = View.GONE
            trains.forEach { train ->
                trainListContainer.addView(createTrainRow(train))
            }
        }
    }

    /**
     * Shows the provenance badge with appropriate text and color.
     *
     * @param live true for real-time data (green EN VIVO), false for scheduled (amber PROGRAMADO).
     */
    private fun showProvenanceBadge(live: Boolean) {
        provenanceIndicator.visibility = View.VISIBLE
        if (live) {
            provenanceIndicator.text = getString(R.string.provenance_live)
            provenanceIndicator.setTextColor(getColor(R.color.led_green))
        } else {
            provenanceIndicator.text = getString(R.string.provenance_scheduled)
            provenanceIndicator.setTextColor(themeColors.dim)
        }
    }

    /**
     * Creates a single train row view programmatically.
     * This approach avoids the RecyclerView overhead for a list of max 10 items.
     */
    private fun createTrainRow(train: Train): View {
        val rowLayout = layoutInflater.inflate(
            R.layout.item_train,
            trainListContainer,
            false
        )

        // Line badge with route color (resolve from static map for real-time data)
        val lineBadge = rowLayout.findViewById<TextView>(R.id.lineBadge)
        lineBadge.text = train.line
        lineBadge.background = createLineBadgeBackground(resolveRouteColor(train))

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
     * Resolves the route color hex string for a train.
     *
     * GTFS data carries the color from routes.txt; real-time data does not,
     * so we fall back to the static [LINE_COLORS] map by line number.
     */
    private fun resolveRouteColor(train: Train): String {
        return train.routeColor.ifEmpty { LINE_COLORS[train.line] ?: "" }
    }

    /**
     * Creates a rounded rectangle background for the line badge
     * using the route's color from GTFS data.
     */
    private fun createLineBadgeBackground(hexColor: String): GradientDrawable {
        val color = if (hexColor.isNotEmpty()) {
            try {
                Color.parseColor("#$hexColor")
            } catch (e: Exception) {
                themeColors.primary // Fallback to current theme color
            }
        } else {
            themeColors.primary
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

    // ── Client-side countdown ─────────────────────────────────────────

    /**
     * Starts a 1-second ticking countdown that recalculates displayed minutes
     * from the raw [Train.seconds] and the [TrainResult.RealTime.fetchedAt] timestamp.
     *
     * This makes the number on screen tick down every second between API refreshes
     * (every 75 s) instead of staying frozen. The countdown is automatically
     * restarted whenever fresh real-time data arrives via [updateUI].
     *
     * Only active for [TrainResult.RealTime] — scheduled (GTFS) data is static
     * and does not count down.
     */
    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = lifecycleScope.launch {
            while (true) {
                delay(1_000L)
                updateCountdownDisplay()
            }
        }
    }

    /**
     * Stops the countdown timer and clears the cached real-time result.
     *
     * Called when the data source switches away from real-time (scheduled,
     * error), when the activity is paused, or when the user selects a
     * different station.
     */
    private fun stopCountdown() {
        countdownJob?.cancel()
        lastRealTimeResult = null
    }

    /**
     * Recalculates remaining minutes for every train and re-renders the list.
     *
     * For each train: `remaining = train.seconds - elapsedSecondsSinceFetch`.
     * When remaining ≤ 0 the minutes field is set to 0, which triggers the
     * existing [formatMinutes] ">>>" (arriving) display.
     *
     * Re-rendering the full list every second is acceptable because there are
     * at most [MAX_TRAINS] rows and no RecyclerView is involved.
     */
    private fun updateCountdownDisplay() {
        val result = lastRealTimeResult ?: return
        val elapsedMs = System.currentTimeMillis() - result.fetchedAt
        val elapsedSeconds = (elapsedMs / 1000).toInt()

        val updatedTrains = result.trains.map { train ->
            val remainingSeconds = train.seconds - elapsedSeconds
            val updatedMinutes = if (remainingSeconds > 0) remainingSeconds / 60 else 0
            train.copy(minutes = updatedMinutes)
        }

        trainListContainer.removeAllViews()
        renderTrains(updatedTrains)
    }

    // ── Incidencias UI ─────────────────────────────────────────────────

    /**
     * Renders classified incidencias into the global banner and per-stop section.
     *
     * Both sections are hidden (visibility=gone) when their respective lists are
     * empty — zero noise for the user when there are no relevant incidents.
     */
    private fun renderIncidencias(display: IncidenciasDisplay) {
        // Global banner
        if (display.globalBanner.isEmpty()) {
            incidenciasBanner.visibility = View.GONE
            incidenciasBanner.removeAllViews()
        } else {
            incidenciasBanner.visibility = View.VISIBLE
            incidenciasBanner.removeAllViews()
            display.globalBanner.forEach { incidencia ->
                incidenciasBanner.addView(
                    createIncidenciaTextView(incidencia, isGlobal = true)
                )
            }
        }

        // Per-stop section
        if (display.perStop.isEmpty()) {
            stopIncidencia.visibility = View.GONE
            stopIncidencia.removeAllViews()
        } else {
            stopIncidencia.visibility = View.VISIBLE
            stopIncidencia.removeAllViews()
            display.perStop.forEach { incidencia ->
                stopIncidencia.addView(
                    createIncidenciaTextView(incidencia, isGlobal = false)
                )
            }
        }
    }

    /**
     * Creates a styled TextView for a single incidencia, matching the retro
     * LED aesthetic with red text on a dark background.
     *
     * @param incidencia The incident to render.
     * @param isGlobal   true for the global banner (prefix "AVISO"), false for per-stop.
     */
    private fun createIncidenciaTextView(incidencia: Incidencia, isGlobal: Boolean): TextView {
        val linesLabel = incidencia.affectedLines.joinToString(" ")
        val typesLabel = incidencia.incidentTypes.joinToString(", ").uppercase()
        val prefix = getString(
            if (isGlobal) R.string.incidencias_global_prefix else R.string.incidencias_stop_prefix
        )

        val displayText = buildString {
            append(prefix)
            if (linesLabel.isNotEmpty()) append(" ").append(linesLabel)
            if (typesLabel.isNotEmpty()) append(" \u2014 ").append(typesLabel)
            // Full bilingual description from the API. Shown on its own visual
            // block with a " | " separator so it never leaves a dangling em
            // dash when typesLabel is empty (e.g. "AVISO L1 L2 L7 | <text>").
            if (incidencia.text.isNotBlank()) append(" | ").append(incidencia.text)
        }

        return TextView(this).apply {
            text = displayText
            setTextColor(getColor(R.color.led_red))
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            letterSpacing = 0.03f
            setPadding(8, 6, 8, 6)
            setBackgroundResource(R.color.incidencia_bg)
            maxLines = 5
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    }
}
