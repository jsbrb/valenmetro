package com.gosplan.valenmetro

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.view.animation.AnimationUtils
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.gosplan.valenmetro.data.incidencias.IncidenciasDisplay
import com.gosplan.valenmetro.data.incidencias.buildIncidenciaDisplayText
import com.gosplan.valenmetro.model.ErrorReason
import com.gosplan.valenmetro.model.Incidencia
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.Train
import com.gosplan.valenmetro.model.TrainResult
import com.gosplan.valenmetro.ui.IncidenciasUiState
import com.gosplan.valenmetro.ui.MainViewModel
import com.gosplan.valenmetro.ui.TrainUiState
import com.gosplan.valenmetro.ui.formatMinutes
import com.gosplan.valenmetro.ui.resolveRouteColor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Main activity. Displays upcoming metro trains at the selected station
 * in a retro LED panel style, with real-time data from MetroAPI when available.
 *
 * Rendering and dialogs live here; state and polling live in [MainViewModel],
 * so both survive rotation and the polling lifecycle follows this activity's
 * lifecycle (zero network calls while backgrounded).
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
        // Values frozen in SettingsManager (persisted-data contract).
        private const val PREFS_NAME = SettingsManager.PREFS_NAME
        private const val PREF_STOP_ID = SettingsManager.PREF_STOP_ID
        private const val PREF_STOP_NAME = SettingsManager.PREF_STOP_NAME

        /** Collapsed line count for incidencia texts; tap expands to full text. */
        private const val INCIDENCIA_COLLAPSED_LINES = 5

        /**
         * Trip-filter extras contract (T5): the planner passes the boarding
         * leg's line and the set of headsigns that serve it so the board can
         * show only relevant trains. Constants live here because MainActivity
         * is the consumer.
         */
        const val EXTRA_TRIP_FILTER_LINE = "extra_trip_filter_line"
        const val EXTRA_TRIP_FILTER_HEADSIGNS = "extra_trip_filter_headsigns"
    }

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.factory(
            AppContainer.createTrainRepository(applicationContext),
            AppContainer.createIncidenciasRepository(applicationContext)
        )
    }

    private var clockJob: Job? = null
    private var countdownJob: Job? = null

    /** Last real-time result — the source of truth for the client-side countdown. */
    private var lastRealTimeResult: TrainResult.RealTime? = null

    /**
     * References to the minutes TextViews in each train row, indexed by row position.
     * Used by [updateCountdownDisplay] to update only the text without re-inflating rows.
     * Cleared when rows are rebuilt (new data or station change).
     */
    private val minutesViews = mutableListOf<TextView>()

    // Station list delivered by the ViewModel — used by the selector dialog.
    private var stops: List<Stop> = emptyList()

    /** Cached render inputs so a theme change can re-render without refetching. */
    private var lastTrainResult: TrainResult? = null
    private var lastIncidenciasDisplay: IncidenciasDisplay? = null

    /** Guard so the forced station selector is auto-opened at most once per instance. */
    private var selectorAutoShown = false

    // Theme — lateinit because getSharedPreferences requires Activity base context
    // which is not available during construction (before attachBaseContext)
    private lateinit var themeColors: ThemeManager.ThemeColors

    // Views
    private lateinit var clockDisplay: TextView
    private lateinit var stationName: TextView
    private lateinit var trainListContainer: LinearLayout
    private lateinit var swipeRefreshLayout: androidx.swiperefreshlayout.widget.SwipeRefreshLayout
    private lateinit var statusMessage: TextView
    private lateinit var retryButton: TextView
    private lateinit var loadingSpinner: ProgressBar
    private lateinit var lastUpdate: TextView
    private lateinit var personalMessage: TextView
    private lateinit var menuButton: TextView
    private lateinit var exitButton: TextView
    private lateinit var infoButton: ImageButton
    private lateinit var settingsButton: ImageButton
    private lateinit var topSeparator: View
    private lateinit var headerRow: LinearLayout
    private lateinit var headerSeparator: View
    private lateinit var bottomSeparator: View

    // MetroAPI integration views
    private lateinit var provenanceIndicator: TextView
    private lateinit var incidenciasBanner: LinearLayout
    private lateinit var stopIncidencia: LinearLayout

    // Trip filter banner (planner handoff)
    private lateinit var tripFilterBanner: TextView

    override fun attachBaseContext(newBase: android.content.Context) {
        // Apply the user-selected app language before any resource is read.
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep screen on — this is a station display
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        enableEdgeToEdge()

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

        // Bind views
        clockDisplay = findViewById(R.id.clockDisplay)
        stationName = findViewById(R.id.stationName)
        trainListContainer = findViewById(R.id.trainListContainer)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        statusMessage = findViewById(R.id.statusMessage)
        retryButton = findViewById(R.id.retryButton)
        loadingSpinner = findViewById(R.id.loadingSpinner)
        lastUpdate = findViewById(R.id.lastUpdate)
        personalMessage = findViewById(R.id.personalMessage)
        menuButton = findViewById(R.id.menuButton)
        exitButton = findViewById(R.id.exitButton)
        infoButton = findViewById(R.id.infoButton)
        settingsButton = findViewById(R.id.settingsButton)
        topSeparator = findViewById(R.id.topSeparator)
        headerRow = findViewById(R.id.headerRow)
        headerSeparator = findViewById(R.id.headerSeparator)
        bottomSeparator = findViewById(R.id.bottomSeparator)

        // Retry button: retry GTFS load on error
        retryButton.setOnClickListener {
            viewModel.retry()
        }

        // Pull-to-refresh: manual refresh with throttle
        swipeRefreshLayout.setOnRefreshListener {
            lifecycleScope.launch {
                viewModel.refresh()
                swipeRefreshLayout.isRefreshing = false
            }
        }

        // Bind MetroAPI integration views
        provenanceIndicator = findViewById(R.id.provenanceIndicator)
        incidenciasBanner = findViewById(R.id.incidenciasBanner)
        stopIncidencia = findViewById(R.id.stopIncidencia)

        // Restore last selected station name from SharedPreferences.
        // The id itself is state-owned by the ViewModel's caller contract:
        // reselection restores it via the same prefs.
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val savedStopId = prefs.getInt(PREF_STOP_ID, NO_STATION)
        val savedStopName = prefs.getString(PREF_STOP_NAME, null)

        // Set restored station name or prompt to select
        stationName.text = if (savedStopId != NO_STATION && savedStopName != null) {
            savedStopName.uppercase()
        } else {
            getString(R.string.tap_to_select_station)
        }

        // Station selector: tapping the station name opens a dropdown
        findViewById<LinearLayout>(R.id.stationNameContainer).setOnClickListener { showStationSelector() }

        // Trip filter (planner handoff): banner + filtered board
        tripFilterBanner = findViewById(R.id.tripFilterBanner)
        setupTripFilter(intent)

        // Menu button: open the home menu (Main is singleTask root, so no duplicate stacks)
        menuButton.setOnClickListener { startActivity(Intent(this, HomeActivity::class.java)) }
        // Exit button: close the app
        exitButton.setOnClickListener { finishAffinity() }

        // Info button: open info screen
        infoButton.setOnClickListener {
            startActivity(Intent(this, InfoActivity::class.java))
        }

        // Theme button: open theme selector
        settingsButton.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        // Apply theme colors to all views
        applyTheme()

        // Start the clock immediately
        startClock()

        // Start subtle blink animation on personal message (if animations enabled)
        val animationScale = android.provider.Settings.Global.getFloat(
            contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        if (animationScale > 0f) {
            personalMessage.startAnimation(AnimationUtils.loadAnimation(this, R.anim.blink))
        }

        // Observe ViewModel state and kick off the initial GTFS load
        observeViewModel()
        if (savedStopId != NO_STATION) {
            viewModel.selectStop(savedStopId)
        }
        viewModel.start()
    }

    override fun onResume() {
        super.onResume()

        // Language changed in Settings while we were paused → recreate so
        // every string resource reloads in the new locale (attachBaseContext
        // re-wraps with the stored language on recreation).
        if (LocaleHelper.needsUpdate(this)) {
            recreate()
            return
        }

        // Reload theme in case it was changed and user navigated back
        val newColors = ThemeManager.getColors(this)
        if (newColors != themeColors) {
            themeColors = newColors
            applyTheme()
        }

        startClock()
        viewModel.onVisible()
    }

    override fun onPause() {
        super.onPause()
        clockJob?.cancel()
        countdownJob?.cancel()
        viewModel.onHidden()
    }

    // ── ViewModel observation ───────────────────────────────────────────

    /**
     * Collects ViewModel state while the activity is at least STARTED.
     * Collection restarts on every lifecycle re-entry (rotation, return from
     * background), re-rendering from the current state — the ViewModel's
     * StateFlows always replay the latest value.
     */
    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.trainState.collect { renderTrainState(it) } }
                launch { viewModel.incidenciasState.collect { renderIncidenciasUi(it) } }
                launch { viewModel.stops.collect { stops = it } }
            }
        }
    }

    /**
     * Maps [TrainUiState] onto the screen.
     */
    private fun renderTrainState(state: TrainUiState) {
        when (state) {
            is TrainUiState.Loading -> showLoading()
            is TrainUiState.NoStationSelected -> {
                trainListContainer.removeAllViews()
                minutesViews.clear()
                loadingSpinner.visibility = View.GONE
                retryButton.visibility = View.GONE
                statusMessage.visibility = View.VISIBLE
                statusMessage.text = getString(R.string.select_station_prompt)
                lastUpdate.text = ""
                provenanceIndicator.visibility = View.GONE
                lastTrainResult = null
                // Auto-open the (non-cancelable) selector once per instance,
                // matching the previous first-launch behavior. Reads the
                // StateFlow snapshot — the local collector may not have run yet.
                if (!selectorAutoShown && viewModel.stops.value.isNotEmpty()) {
                    selectorAutoShown = true
                    showStationSelector()
                }
            }
            is TrainUiState.Data -> {
                retryButton.visibility = View.GONE
                lastTrainResult = state.result
                updateUI(state.result)
            }
            is TrainUiState.Error -> {
                trainListContainer.removeAllViews()
                minutesViews.clear()
                loadingSpinner.visibility = View.GONE
                statusMessage.visibility = View.VISIBLE
                statusMessage.text = state.message
                retryButton.visibility = View.VISIBLE
                lastUpdate.text = ""
                provenanceIndicator.visibility = View.GONE
                lastTrainResult = null
            }
        }
    }

    /**
     * Maps [IncidenciasUiState] onto the banner and per-stop sections.
     */
    private fun renderIncidenciasUi(state: IncidenciasUiState) {
        when (state) {
            is IncidenciasUiState.Disabled -> {
                incidenciasBanner.visibility = View.GONE
                stopIncidencia.visibility = View.GONE
            }
            is IncidenciasUiState.Active -> {
                lastIncidenciasDisplay = state.display
                renderIncidencias(state.display)
            }
        }
    }

    // ── Theme ──────────────────────────────────────────────────────────

    private fun applyTheme() {
        val colors = themeColors

        // App title
        findViewById<TextView>(R.id.appTitle)?.setTextColor(colors.primary)

        // Text colors
        clockDisplay.setTextColor(colors.primary)
        stationName.setTextColor(colors.primary)

        // Loading spinner follows the active theme
        loadingSpinner.indeterminateTintList = ColorStateList.valueOf(colors.primary)
        findViewById<TextView>(R.id.stationCaret).setTextColor(colors.dim)
        statusMessage.setTextColor(colors.primary)
        lastUpdate.setTextColor(colors.dim)
        personalMessage.setTextColor(colors.dim)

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

        // Menu/exit buttons: black text on theme-colored background
        menuButton.setTextColor(Color.BLACK)
        menuButton.setBackgroundColor(colors.buttonBg)
        exitButton.setTextColor(Color.BLACK)
        exitButton.setBackgroundColor(colors.buttonBg)

        // Trip filter banner: same button treatment (visible only while filtering)
        tripFilterBanner.setTextColor(Color.BLACK)
        tripFilterBanner.setBackgroundColor(colors.buttonBg)

        // Button icons: no tint — PNGs render with original colors

        // Update existing train rows (if any are already rendered)
        for (i in 0 until trainListContainer.childCount) {
            val row = trainListContainer.getChildAt(i)
            val destination = row.findViewById<TextView>(R.id.destination)
            val arrivalTime = row.findViewById<TextView>(R.id.arrivalTime)
            val minutes = row.findViewById<TextView>(R.id.minutes)
            destination?.setTextColor(colors.primary)
            arrivalTime?.setTextColor(colors.dim)
            minutes?.setTextColor(colors.primary)
        }

        // Incidencias views: red text is always red (not theme-dependent),
        // but the provenance badge color is set per-result in updateUI.
    }

    // ── Station Selector ──────────────────────────────────────────────

    /**
     * Represents an item in the station selector list: either a section header
     * or an actual station.
     */
    private sealed class SelectorItem {
        data class Header(val title: String) : SelectorItem()
        data class Station(val stop: Stop) : SelectorItem()
    }

    /**
     * Applies (or clears) the trip filter from the planner handoff extras.
     *
     * Called from onCreate and [onNewIntent] — MainActivity is singleTask,
     * so a "VER TRENES" tap while the board is already open delivers a new
     * intent instead of a recreation. Opening the board WITHOUT extras
     * (e.g. from Home) resets any active filter: a plain open means "show
     * me everything".
     */
    private fun setupTripFilter(intent: Intent?) {
        val line = intent?.getStringExtra(EXTRA_TRIP_FILTER_LINE)
        val headsigns = intent?.getStringArrayListExtra(EXTRA_TRIP_FILTER_HEADSIGNS).orEmpty()

        if (line == null || headsigns.isEmpty()) {
            if (viewModel.tripFilter != null) {
                viewModel.clearTripFilter()
            }
            tripFilterBanner.visibility = View.GONE
            return
        }

        viewModel.setTripFilter(line, headsigns)
        tripFilterBanner.text = getString(R.string.trip_filter_banner, line, headsigns.first())
        tripFilterBanner.visibility = View.VISIBLE
        tripFilterBanner.setOnClickListener {
            viewModel.clearTripFilter()
            tripFilterBanner.visibility = View.GONE
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        setupTripFilter(intent)
    }

    private fun showStationSelector() {
        if (stops.isEmpty()) return

        val currentStopId = viewModel.selectedStopId.value
        val colors = themeColors
        var favorites = getFavoriteStops()
        val recents = getRecentStops()

        // Build ordered list with section headers
        val favoriteStops = stops.filter { it.id in favorites }
        val recentStops = stops.filter { it.id in recents && it.id !in favorites }
        val otherStops = stops.filter { it.id !in favorites && it.id !in recents }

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

        // ── Custom adapter with headers and station rows ──
        val items = mutableListOf<SelectorItem>()
        val filteredItems = mutableListOf<SelectorItem>()

        fun rebuildItems(query: String = "") {
            items.clear()
            val normalizedQuery = normalizeAccents(query)

            // Favorites section
            val filteredFavorites = if (query.isEmpty()) {
                favoriteStops
            } else {
                favoriteStops.filter { normalizeAccents(it.name).contains(normalizedQuery, ignoreCase = true) }
            }
            if (filteredFavorites.isNotEmpty()) {
                items.add(SelectorItem.Header(getString(R.string.header_favorite_stations)))
                filteredFavorites.forEach { items.add(SelectorItem.Station(it)) }
            }

            // Recents section
            val filteredRecents = if (query.isEmpty()) {
                recentStops
            } else {
                recentStops.filter { normalizeAccents(it.name).contains(normalizedQuery, ignoreCase = true) }
            }
            if (filteredRecents.isNotEmpty()) {
                items.add(SelectorItem.Header(getString(R.string.header_recent_stations)))
                filteredRecents.forEach { items.add(SelectorItem.Station(it)) }
            }

            // All stations section
            val filteredOthers = if (query.isEmpty()) {
                otherStops
            } else {
                otherStops.filter { normalizeAccents(it.name).contains(normalizedQuery, ignoreCase = true) }
            }
            if (filteredOthers.isNotEmpty()) {
                items.add(SelectorItem.Header(getString(R.string.header_all_stations)))
                filteredOthers.forEach { items.add(SelectorItem.Station(it)) }
            }
        }

        rebuildItems()
        filteredItems.addAll(items)

        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = filteredItems.size
            override fun getItem(position: Int) = filteredItems[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun isEnabled(position: Int) = filteredItems[position] is SelectorItem.Station

            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                val item = filteredItems[position]
                return when (item) {
                    is SelectorItem.Header -> {
                        val textView = convertView as? TextView ?: TextView(this@MainActivity).apply {
                            setTextColor(colors.dim)
                            textSize = 12f
                            typeface = android.graphics.Typeface.MONOSPACE
                            setPadding(24, 16, 24, 8)
                        }
                        textView.text = item.title
                        textView
                    }
                    is SelectorItem.Station -> {
                        val view = convertView?.takeIf { it.tag == "station" }
                            ?: layoutInflater.inflate(R.layout.item_station_row, parent, false).apply { tag = "station" }

                        val stationName = view.findViewById<TextView>(R.id.stationName)
                        val starButton = view.findViewById<ImageButton>(R.id.starButton)

                        // ImageButton's constructor forces focusable=true AFTER XML
                        // attributes are applied — override it here (post-inflation),
                        // otherwise the row's hasFocusable() makes ListView skip
                        // OnItemClick for the entire row.
                        starButton.isFocusable = false
                        starButton.isFocusableInTouchMode = false

                        stationName.text = item.stop.name.uppercase()
                        stationName.setTextColor(colors.primary)

                        val isFavorite = item.stop.id in favorites
                        starButton.setImageResource(
                            if (isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline
                        )
                        starButton.setColorFilter(colors.primary)

                        // Star click: toggle favorite
                        starButton.setOnClickListener {
                            toggleFavoriteStop(item.stop.id)
                            favorites = getFavoriteStops()
                            // Refresh the list
                            val query = searchField.text.toString()
                            filteredItems.clear()
                            rebuildItems(query)
                            filteredItems.addAll(items)
                            notifyDataSetChanged()
                        }

                        view
                    }
                }
            }
        }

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

        // Empty state message (shown when filter returns no results)
        val emptyMessage = TextView(this).apply {
            text = getString(R.string.no_stations_found)
            setTextColor(colors.dim)
            textSize = 16f
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = android.view.Gravity.CENTER
            setPadding(24, 32, 24, 32)
            visibility = View.GONE
        }
        container.addView(emptyMessage)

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
                filteredItems.clear()
                rebuildItems(query)
                filteredItems.addAll(items)
                adapter.notifyDataSetChanged()

                // Show/hide empty state
                val hasStations = filteredItems.any { it is SelectorItem.Station }
                emptyMessage.visibility = if (!hasStations && query.isNotEmpty()) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
            }
        })

        // ── Station click: select, save, and close ──
        listView.setOnItemClickListener { _, _, position, _ ->
            val item = filteredItems[position]
            if (item is SelectorItem.Station) {
                val selected = item.stop
                stationName.text = selected.name.uppercase()

                // Add to recents
                addRecentStop(selected.id)

                // Persist selection so it survives app restart
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putInt(PREF_STOP_ID, selected.id)
                    .putString(PREF_STOP_NAME, selected.name)
                    .apply()

                // Stop any running countdown from the previous station; the
                // ViewModel refresh will restart it when fresh data arrives.
                stopCountdown()

                // Recompute stop lines and refresh trains + incidencias
                viewModel.selectStop(selected.id)

                dialog.dismiss()
            }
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
        minutesViews.clear()
        loadingSpinner.visibility = View.VISIBLE
        retryButton.visibility = View.GONE
        statusMessage.visibility = View.VISIBLE
        statusMessage.text = getString(R.string.loading)
        // The badge belongs to the previous station's data — hide it while
        // the new station's data is in flight (station-switch path).
        provenanceIndicator.visibility = View.GONE
        lastUpdate.text = ""
    }

    /**
     * Renders the train list and provenance badge based on the [TrainResult] variant.
     *
     * - [TrainResult.RealTime] → trains + green "EN VIVO" badge + starts client-side countdown
     * - [TrainResult.Scheduled] → trains + amber "PROGRAMADO" badge (stops countdown)
     * - [TrainResult.Error] → differentiated message based on errorType + amber "PROGRAMADO" badge (stops countdown)
     *
     * A blank/empty result state is impossible by construction (the repository
     * falls back to GTFS before returning Error).
     */
    private fun updateUI(result: TrainResult) {
        trainListContainer.removeAllViews()
        minutesViews.clear()
        loadingSpinner.visibility = View.GONE
        retryButton.visibility = View.GONE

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
                statusMessage.text = when (result.errorType) {
                    ErrorReason.SERVICE_ENDED -> getString(R.string.service_ended)
                    ErrorReason.NO_DATA -> getString(R.string.no_data)
                    ErrorReason.STATION_CLOSED -> getString(R.string.station_closed)
                    ErrorReason.NETWORK_ERROR -> getString(R.string.network_error)
                    ErrorReason.STALE_DATA -> getString(R.string.stale_data)
                    ErrorReason.CALENDAR_GAP -> getString(R.string.calendar_gap)
                    ErrorReason.UNKNOWN -> getString(R.string.no_trains)
                }
                stopCountdown()
            }
        }

        // Update timestamp
        val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        lastUpdate.text = "${getString(R.string.last_update_prefix)} ${timeFormat.format(Date())}"
    }

    /**
     * Renders the train list, toggling the status message for empty results.
     * Also populates [minutesViews] with references to the minutes TextViews
     * for efficient countdown updates.
     */
    private fun renderTrains(trains: List<Train>) {
        if (trains.isEmpty()) {
            statusMessage.visibility = View.VISIBLE
            statusMessage.text = getString(R.string.no_trains)
            minutesViews.clear()
        } else {
            statusMessage.visibility = View.GONE
            minutesViews.clear()
            trains.forEach { train ->
                val row = createTrainRow(train)
                trainListContainer.addView(row)
                // Store reference to the minutes TextView for efficient updates
                val minutesView = row.findViewById<TextView>(R.id.minutes)
                if (minutesView != null) {
                    minutesViews.add(minutesView)
                }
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

        // Arrival time (HH:mm) — visibility controlled by settings
        val arrivalTime = rowLayout.findViewById<TextView>(R.id.arrivalTime)
        arrivalTime.text = train.arrivalTime
        arrivalTime.setTextColor(themeColors.dim)
        arrivalTime.visibility = if (SettingsManager.showArrivalTime(this)) {
            android.view.View.VISIBLE
        } else {
            android.view.View.GONE
        }

        // Minutes remaining
        val minutes = rowLayout.findViewById<TextView>(R.id.minutes)
        minutes.text = formatMinutes(train.minutes, getString(R.string.arriving))
        minutes.setTextColor(themeColors.primary)

        return rowLayout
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
     * Updates the minutes TextViews in-place without re-inflating rows.
     *
     * For each train: `remaining = train.seconds - elapsedSecondsSinceFetch`.
     * When remaining ≤ 0 the minutes field is set to 0, which triggers the
     * [formatMinutes] ">>>" (arriving) display.
     *
     * This is more efficient than the previous implementation that re-inflated
     * all rows every second. It also preserves TalkBack focus, which was lost
     * when views were destroyed and recreated.
     */
    private fun updateCountdownDisplay() {
        val result = lastRealTimeResult ?: return
        val elapsedMs = System.currentTimeMillis() - result.fetchedAt
        val elapsedSeconds = (elapsedMs / 1000).toInt()

        // Update each minutes TextView in-place
        result.trains.forEachIndexed { index, train ->
            if (index < minutesViews.size) {
                val remainingSeconds = train.seconds - elapsedSeconds
                val updatedMinutes = if (remainingSeconds > 0) remainingSeconds / 60 else 0
                minutesViews[index].text = formatMinutes(updatedMinutes, getString(R.string.arriving))
            }
        }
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
     * Long texts are collapsed to [INCIDENCIA_COLLAPSED_LINES] lines with an
     * ellipsis; tapping the view toggles the full text.
     *
     * @param incidencia The incident to render.
     * @param isGlobal   true for the global banner (prefix "AVISO"), false for per-stop.
     */
    private fun createIncidenciaTextView(incidencia: Incidencia, isGlobal: Boolean): TextView {
        val prefix = getString(
            if (isGlobal) R.string.incidencias_global_prefix else R.string.incidencias_stop_prefix
        )
        val displayText = buildIncidenciaDisplayText(prefix, incidencia)

        return TextView(this).apply {
            text = displayText
            setTextColor(getColor(R.color.led_red))
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            letterSpacing = 0.03f
            setPadding(8, 6, 8, 6)
            setBackgroundResource(R.color.incidencia_bg)
            maxLines = INCIDENCIA_COLLAPSED_LINES
            ellipsize = android.text.TextUtils.TruncateAt.END
            isClickable = true
            setOnClickListener {
                val expanded = maxLines == Int.MAX_VALUE
                maxLines = if (expanded) INCIDENCIA_COLLAPSED_LINES else Int.MAX_VALUE
                ellipsize = if (expanded) {
                    android.text.TextUtils.TruncateAt.END
                } else {
                    null
                }
                announceForAccessibility(
                    getString(
                        if (expanded) R.string.incidencia_collapsed else R.string.incidencia_expanded
                    )
                )
            }
        }
    }

    /**
     * Normalizes a string by removing diacritical marks (accents).
     * Used for accent-insensitive search in the station selector.
     */
    private fun normalizeAccents(text: String): String {
        val normalized = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
        return normalized.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    // ── Recents and Favorites ──────────────────────────────────────────

    private fun getRecentStops(): List<Int> {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val recentsJson = prefs.getString("recent_stops", "[]") ?: "[]"
        return try {
            val jsonArray = org.json.JSONArray(recentsJson)
            (0 until jsonArray.length()).map { jsonArray.getInt(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun addRecentStop(stopId: Int) {
        val recents = getRecentStops().toMutableList()
        recents.remove(stopId) // Remove if already exists
        recents.add(0, stopId) // Add to front
        val limitedRecents = recents.take(5) // Keep only last 5

        val jsonArray = org.json.JSONArray()
        limitedRecents.forEach { jsonArray.put(it) }

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString("recent_stops", jsonArray.toString())
            .apply()
    }

    private fun getFavoriteStops(): Set<Int> {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val favoritesJson = prefs.getString("favorite_stops", "[]") ?: "[]"
        return try {
            val jsonArray = org.json.JSONArray(favoritesJson)
            (0 until jsonArray.length()).map { jsonArray.getInt(it) }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    private fun toggleFavoriteStop(stopId: Int) {
        val favorites = getFavoriteStops().toMutableSet()
        if (stopId in favorites) {
            favorites.remove(stopId)
        } else {
            favorites.add(stopId)
        }

        val jsonArray = org.json.JSONArray()
        favorites.forEach { jsonArray.put(it) }

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString("favorite_stops", jsonArray.toString())
            .apply()
    }
}
