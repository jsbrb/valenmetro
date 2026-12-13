package com.gosplan.valenmetro

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.location.Address
import android.location.Geocoder
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.gosplan.valenmetro.ui.applySystemBarInsetsPadding
import androidx.lifecycle.lifecycleScope
import com.gosplan.valenmetro.location.LocationProvider
import com.gosplan.valenmetro.location.NearestStationFinder
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.parser.GtfsParser
import com.gosplan.valenmetro.routing.MetroGraph
import com.gosplan.valenmetro.routing.RoutePlanner
import com.gosplan.valenmetro.routing.RouteResult
import com.gosplan.valenmetro.routing.TripLeg
import com.gosplan.valenmetro.ui.LINE_COLORS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer

/**
 * "Plan your trip" screen: picks an origin (geolocated nearest station by
 * default, manually overridable) and a destination (a station, or an
 * address resolved via Geocoder to its nearest stations), computes the
 * fastest journey with [RoutePlanner], and renders one visual block per
 * leg — line badge in the official line color, direction, stops and
 * minutes — plus a per-leg shortcut to the departure board.
 *
 * The board shortcut passes the trip-filter contract (line + headsigns +
 * boarding stop) as intent extras (see [MainActivity.EXTRA_TRIP_FILTER_LINE]
 * and [MainActivity.EXTRA_TRIP_FILTER_HEADSIGNS]); MainActivity consumes them
 * to open the board filtered to that leg's trains.
 */
class TripPlannerActivity : AppCompatActivity() {

    // Views
    private lateinit var originValue: TextView
    private lateinit var destinationValue: TextView
    private lateinit var addressRow: View
    private lateinit var addressInput: EditText
    private lateinit var addressSearch: TextView
    private lateinit var planButton: TextView
    private lateinit var statusText: TextView
    private lateinit var results: LinearLayout

    // State
    private var stops: List<Stop> = emptyList()
    private var stopById: Map<Int, Stop> = emptyMap()
    private var originStop: Stop? = null
    private var destinationStop: Stop? = null
    private var planner: RoutePlanner? = null

    /** In-flight plan job — guards against double-tap re-entrancy. */
    private var planJob: kotlinx.coroutines.Job? = null

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onSaveInstanceState(outState: android.os.Bundle) {
        super.onSaveInstanceState(outState)
        // Survive rotation/process recreation (review finding
        // R3-selection-state-lost-on-recreate): the picks are plain
        // id+name pairs; stopById resolution happens after reload anyway.
        originStop?.let { outState.putInt(KEY_ORIGIN_ID, it.id); outState.putString(KEY_ORIGIN_NAME, it.name) }
        destinationStop?.let {
            outState.putInt(KEY_DESTINATION_ID, it.id)
            outState.putString(KEY_DESTINATION_NAME, it.name)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_trip_planner)

        applySystemBarInsetsPadding()

        applyTheme()

        originValue = findViewById(R.id.plannerOriginValue)
        destinationValue = findViewById(R.id.plannerDestinationValue)
        addressRow = findViewById(R.id.plannerAddressRow)
        addressInput = findViewById(R.id.plannerAddressInput)
        addressSearch = findViewById(R.id.plannerAddressSearch)
        planButton = findViewById(R.id.plannerPlanButton)
        statusText = findViewById(R.id.plannerStatus)
        results = findViewById(R.id.plannerResults)

        findViewById<TextView>(R.id.plannerBackButton).setOnClickListener { finish() }

        originValue.setOnClickListener { pickStation(isOrigin = true) }
        destinationValue.setOnClickListener { pickDestinationMode() }
        addressSearch.setOnClickListener { searchAddress() }
        planButton.setOnClickListener { planJourney() }

        // Restore picks after recreation before any rendering.
        savedInstanceState?.let { state ->
            val originId = state.getInt(KEY_ORIGIN_ID, NO_STOP)
            if (originId != NO_STOP) {
                originStop = Stop(originId, state.getString(KEY_ORIGIN_NAME).orEmpty())
            }
            val destinationId = state.getInt(KEY_DESTINATION_ID, NO_STOP)
            if (destinationId != NO_STOP) {
                destinationStop = Stop(destinationId, state.getString(KEY_DESTINATION_NAME).orEmpty())
            }
        }

        renderSelections()
        loadStopsAndAutoOrigin()
    }

    // ── Data loading ────────────────────────────────────────────────────

    /** Loads the stop list (cheap: 144 rows) and auto-selects the nearest station. */
    private fun loadStopsAndAutoOrigin() {
        lifecycleScope.launch {
            try {
                stops = withContext(Dispatchers.IO) {
                    GtfsParser.parseStops(this@TripPlannerActivity)
                }
                stopById = stops.associateBy { it.id }
                if (originStop == null && LocationProvider.hasLocationPermission(this@TripPlannerActivity)) {
                    val location = LocationProvider.currentLocation(this@TripPlannerActivity)
                    if (location != null) {
                        originStop = NearestStationFinder.nearestStops(
                            stops, location.latitude, location.longitude, limit = 1
                        ).firstOrNull()?.stop
                    }
                }
                renderSelections()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                showStatus(getString(R.string.planner_error))
            }
        }
    }

    // ── Selection flows ─────────────────────────────────────────────────

    /** Destination entry: choose between direct station and address search. */
    private fun pickDestinationMode() {
        val options = arrayOf(
            getString(R.string.planner_mode_station),
            getString(R.string.planner_mode_address)
        )
        AlertDialog.Builder(this, R.style.StationSelectorDialog)
            .setTitle(R.string.planner_destination)
            .setItems(options) { _, which ->
                if (which == 0) {
                    addressRow.visibility = View.GONE
                    pickStation(isOrigin = false)
                } else {
                    addressRow.visibility = View.VISIBLE
                }
            }
            .setNegativeButton(R.string.station_selector_cancel, null)
            .show()
    }

    /** Station picker dialog with search (simplified version of the board's). */
    private fun pickStation(
        isOrigin: Boolean,
        candidates: List<Stop> = stops,
        distanceLabels: Map<Int, String> = emptyMap()
    ) {
        if (candidates.isEmpty()) return
        val colors = ThemeManager.getColors(this)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 0)
        }
        val searchField = EditText(this, null, 0, R.style.StationSearchEditText).apply {
            hint = getString(R.string.search_station_hint)
            setTextColor(Color.BLACK)
            setHintTextColor(colors.dim)
        }
        container.addView(searchField)

        var visible = candidates
        val listView = ListView(this).apply { divider = null }
        val adapter = object : BaseAdapter() {
            override fun getCount() = visible.size
            override fun getItem(position: Int) = visible[position]
            override fun getItemId(position: Int) = visible[position].id.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView
                    ?: layoutInflater.inflate(R.layout.item_nearest_station, parent, false)
                val stop = visible[position]
                view.findViewById<TextView>(R.id.nearestStationName).apply {
                    text = stop.name.uppercase()
                    setTextColor(colors.primary)
                }
                view.findViewById<TextView>(R.id.nearestStationDistance).text =
                    distanceLabels[stop.id].orEmpty()
                return view
            }
        }
        listView.adapter = adapter

        searchField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = normalizeAccents(s?.toString().orEmpty())
                visible = candidates.filter {
                    normalizeAccents(it.name).contains(query, ignoreCase = true)
                }
                adapter.notifyDataSetChanged()
            }
        })

        // Weighted list: it fills the remaining height so the search field
        // stays pinned at the top while filtering shrinks the results —
        // same treatment as the board's station selector.
        container.addView(
            listView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        val dialog = AlertDialog.Builder(this, R.style.StationSelectorDialog)
            .setTitle(
                if (isOrigin) R.string.planner_origin else R.string.planner_destination
            )
            .setView(container)
            .setNegativeButton(R.string.station_selector_cancel, null)
            .show()

        // Fixed dialog size: a wrap-content dialog shrinks as the filtered
        // list shrinks, dragging the search field toward the center.
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.9).toInt(),
            (resources.displayMetrics.heightPixels * 0.75).toInt()
        )

        listView.setOnItemClickListener { _, _, position, _ ->
            val stop = visible[position]
            if (isOrigin) originStop = stop else destinationStop = stop
            renderSelections()
            dialog.dismiss()
        }
    }

    /**
     * Runs the platform geocoder off the main thread, returning every
     * candidate that carries coordinates. Empty when the device has no
     * geocoder backend or the lookup fails — the caller decides the message.
     */
    private suspend fun geocode(query: String, maxResults: Int): List<Address> =
        withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext emptyList()
            runCatching {
                @Suppress("DEPRECATION")
                Geocoder(this@TripPlannerActivity).getFromLocationName(query, maxResults)
            }.getOrNull().orEmpty()
        }.filter { it.hasLatitude() && it.hasLongitude() }

    /**
     * Address search with explicit user confirmation — the geocoder's first
     * match may be a same-named street anywhere in the world ("Avenida del
     * Puerto" can resolve to Oviedo), so nothing is applied automatically:
     *
     * 1. Geocode up to [ADDRESS_MAX_RESULTS] candidates.
     * 2. Keep only candidates within [ADDRESS_MAX_DISTANCE_METERS] of a
     *    network station (data-driven bound — [NearestStationFinder.isWithinNetworkArea]).
     * 3. [confirmAddress] lists every survivor with its full address line and
     *    locality; the tap is the user's confirmation.
     * 4. Street-level matches (no number) offer an optional number prompt
     *    ([maybeRefineWithNumber]) before the station picker opens.
     */
    private fun searchAddress() {
        val address = addressInput.text.toString().trim()
        if (address.isEmpty()) return

        showStatus(getString(R.string.planner_planning))
        lifecycleScope.launch {
            val points = geocode(address, ADDRESS_MAX_RESULTS)

            if (points.isEmpty() || stops.isEmpty()) {
                showStatus(getString(R.string.planner_address_none))
                return@launch
            }

            val inArea = points.filter {
                NearestStationFinder.isWithinNetworkArea(
                    stops, it.latitude, it.longitude, ADDRESS_MAX_DISTANCE_METERS
                )
            }
            if (inArea.isEmpty()) {
                showStatus(getString(R.string.planner_address_out_of_area))
                return@launch
            }

            hideStatus()
            confirmAddress(inArea)
        }
    }

    /**
     * Disambiguation/confirmation dialog: one row per geocoded candidate,
     * main line = full address line, subtitle = locality/admin area so the
     * user can tell the València match from a distant one. Selecting a row
     * is the confirmation that opens the station picker.
     */
    private fun confirmAddress(addresses: List<Address>) {
        val colors = ThemeManager.getColors(this)

        val listView = ListView(this).apply { divider = null }
        listView.adapter = object : BaseAdapter() {
            override fun getCount() = addresses.size
            override fun getItem(position: Int) = addresses[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = convertView
                    ?: layoutInflater.inflate(R.layout.item_address_confirm, parent, false)
                val address = addresses[position]
                view.findViewById<TextView>(R.id.addressLine).apply {
                    text = address.getAddressLine(0)?.trim().orEmpty()
                        .ifEmpty { String.format(java.util.Locale.US, "%.5f, %.5f", address.latitude, address.longitude) }
                    setTextColor(colors.primary)
                }
                view.findViewById<TextView>(R.id.addressLocality).apply {
                    text = listOfNotNull(
                        address.locality ?: address.subAdminArea,
                        address.adminArea?.takeIf { it != address.locality && it != address.subAdminArea }
                    ).joinToString(", ")
                    setTextColor(colors.dim)
                }
                return view
            }
        }

        val dialog = AlertDialog.Builder(this, R.style.StationSelectorDialog)
            .setTitle(R.string.planner_address_confirm)
            .setView(listView)
            .setNegativeButton(R.string.station_selector_cancel, null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val confirmed = addresses[position]
            dialog.dismiss()
            maybeRefineWithNumber(confirmed)
        }
        dialog.show()
    }

    /** Opens the station picker seeded from the confirmed address, with real distances. */
    private fun openStationsForAddress(address: Address) {
        val ranked = NearestStationFinder.nearestStops(
            stops, address.latitude, address.longitude, limit = 5
        )
        pickStation(
            isOrigin = false,
            candidates = ranked.map { it.stop },
            distanceLabels = ranked.associate {
                it.stop.id to NearestStationFinder.formatDistance(it.distanceMeters)
            }
        )
    }

    /**
     * Street-level matches ("Av. del Port" with no number) geocode to the
     * middle of a possibly very long street. When the confirmed line carries
     * no digits, offer an optional street-number prompt to pin the exact
     * point; lines that already include one (the user typed it) go straight
     * to the station picker.
     */
    private fun maybeRefineWithNumber(address: Address) {
        val line = address.getAddressLine(0).orEmpty()
        if (line.any { it.isDigit() }) {
            openStationsForAddress(address)
            return
        }

        val colors = ThemeManager.getColors(this)
        val street = address.thoroughfare
            ?: line.substringBefore(",").trim().ifEmpty { line }

        val input = EditText(this, null, 0, R.style.StationSearchEditText).apply {
            hint = getString(R.string.planner_address_number_hint)
            setTextColor(Color.BLACK)
            setHintTextColor(colors.dim)
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 0)
        }
        container.addView(input)

        val dialog = AlertDialog.Builder(this, R.style.StationSelectorDialog)
            .setTitle(R.string.planner_address_number_title)
            .setMessage(getString(R.string.planner_address_number_msg, street))
            .setView(container)
            .setPositiveButton(R.string.planner_address_number_continue, null)
            .setNegativeButton(R.string.planner_address_number_skip) { d, _ ->
                d.dismiss()
                openStationsForAddress(address)
            }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val number = input.text.toString().trim()
                if (number.isEmpty() || number.none { it.isDigit() }) {
                    input.error = getString(R.string.planner_address_number_invalid)
                    return@setOnClickListener
                }
                dialog.dismiss()
                refineWithNumber(address, street, number)
            }
        }
        dialog.show()
    }

    /**
     * Geocodes the confirmed street plus the entered number and opens the
     * picker from the precise point. Any failure falls back to the original
     * street-level point — the ranked station list stays useful either way.
     */
    private fun refineWithNumber(address: Address, street: String, number: String) {
        showStatus(getString(R.string.planner_planning))
        lifecycleScope.launch {
            val area = listOfNotNull(
                address.locality ?: address.adminArea,
                address.countryName
            ).joinToString(", ").ifEmpty { address.getAddressLine(0).orEmpty() }
            val refined = geocode("$street $number, $area", 1).firstOrNull()
                ?: address.takeIf { it.hasLatitude() && it.hasLongitude() }
            hideStatus()
            if (refined != null) {
                openStationsForAddress(refined)
            } else {
                showStatus(getString(R.string.planner_address_none))
            }
        }
    }

    // ── Planning ────────────────────────────────────────────────────────

    private fun planJourney() {
        val origin = originStop
        val destination = destinationStop
        if (origin == null || destination == null || stops.isEmpty()) {
            showStatus(getString(R.string.planner_missing_selection))
            return
        }
        if (origin.id == destination.id) {
            showStatus(getString(R.string.planner_same_station))
            return
        }
        // Re-entrancy guard (review finding R3-plan-reentrancy): a second
        // tap while a plan is in flight must not stack journeys or build
        // the planner twice.
        if (planJob?.isActive == true) return

        showStatus(getString(R.string.planner_planning))
        results.removeAllViews()
        planButton.isEnabled = false
        planJob = lifecycleScope.launch {
            try {
                val current = planner ?: withContext(Dispatchers.IO) {
                    RoutePlanner(
                        MetroGraph.fromGtfs(
                            GtfsParser.parseRoutes(this@TripPlannerActivity),
                            GtfsParser.parseTrips(this@TripPlannerActivity),
                            GtfsParser.parseStopTimesIndex(this@TripPlannerActivity)
                        )
                    )
                }.also { planner = it }

                val route = withContext(Dispatchers.Default) {
                    current.plan(origin.id, destination.id)
                }
                hideStatus()
                if (route == null) {
                    showStatus(getString(R.string.planner_no_route))
                } else {
                    renderRoute(route)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                showStatus(getString(R.string.planner_error))
            } finally {
                planButton.isEnabled = true
            }
        }
    }

    // ── Rendering ───────────────────────────────────────────────────────

    private fun renderSelections() {
        val noneOrigin = getString(R.string.planner_origin_none)
        val noneDestination = getString(R.string.planner_destination_none)
        originValue.text = originStop?.name?.uppercase() ?: noneOrigin
        destinationValue.text = destinationStop?.name?.uppercase() ?: noneDestination
    }

    /** Builds the visual journey: one block per leg with a colored line badge. */
    private fun renderRoute(route: RouteResult) {
        val colors = ThemeManager.getColors(this)
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val summary = TextView(this).apply {
            val minutes = (route.totalSeconds / 60).coerceAtLeast(1)
            text = if (route.transfers == 0) {
                getString(R.string.planner_total_no_transfers, minutes)
            } else {
                getString(R.string.planner_total, minutes, route.transfers)
            }
            setTextColor(colors.primary)
            textSize = 14f
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(12))
        }
        results.addView(summary)

        route.legs.forEachIndexed { index, leg ->
            if (index > 0) {
                val transferAt = stopById[route.legs[index - 1].toStopId]
                val transfer = TextView(this).apply {
                    text = getString(
                        R.string.planner_transfer,
                        transferAt?.name?.uppercase() ?: "?"
                    )
                    setTextColor(colors.dim)
                    textSize = 13f
                    typeface = android.graphics.Typeface.MONOSPACE
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, dp(6))
                }
                results.addView(transfer)
            }
            results.addView(buildLegView(leg, colors.primary, colors.dim))
        }
    }

    /** One leg block: colored line badge + direction + stops + minutes + board CTA. */
    private fun buildLegView(leg: TripLeg, primaryColor: Int, dimColor: Int): View {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }

        // Line badge in the official line color (falls back to amber).
        val hex = LINE_COLORS[leg.line]
        val badgeColor = if (hex != null) {
            runCatching { Color.parseColor("#$hex") }.getOrDefault(primaryColor)
        } else primaryColor

        val badge = TextView(this).apply {
            text = leg.line
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { setColor(badgeColor) }
        }
        val badgeParams = LinearLayout.LayoutParams(dp(44), dp(44))
        badgeParams.marginEnd = dp(12)
        row.addView(badge, badgeParams)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val direction = TextView(this).apply {
            text = getString(R.string.planner_leg_direction, leg.primaryHeadsign ?: "?")
            setTextColor(primaryColor)
            textSize = 15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val stations = TextView(this).apply {
            text = "${stopName(leg.fromStopId)} → ${stopName(leg.toStopId)}"
            setTextColor(dimColor)
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val minutes = TextView(this).apply {
            text = getString(R.string.planner_minutes, (leg.seconds / 60).coerceAtLeast(1))
            setTextColor(dimColor)
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
        }
        column.addView(direction)
        column.addView(stations)
        column.addView(minutes)
        row.addView(
            column,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        // Board shortcut carrying the future filtering contract (consumed in T5).
        val cta = TextView(this).apply {
            text = getString(R.string.planner_view_trains)
            setTextColor(Color.BLACK)
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { setColor(primaryColor) }
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { openBoardForLeg(leg) }
        }
        row.addView(cta)
        return row
    }

    private fun stopName(stopId: Int): String =
        stopById[stopId]?.name?.uppercase() ?: "?"

    /** Opens the departure board on the leg's boarding station with filter extras. */
    private fun openBoardForLeg(leg: TripLeg) {
        // Persist the boarding station so a later plain board open defaults to
        // it (same SettingsManager prefs contract the selector writes). The
        // authoritative handoff for THIS open travels as intent extras.
        getSharedPreferences(SettingsManager.PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putInt(SettingsManager.PREF_STOP_ID, leg.fromStopId)
            .putString(SettingsManager.PREF_STOP_NAME, stopName(leg.fromStopId))
            .apply()

        startActivity(boardIntent(this, leg, stopName(leg.fromStopId)))
    }

    private fun showStatus(message: String) {
        statusText.visibility = View.VISIBLE
        statusText.text = message
    }

    private fun hideStatus() {
        statusText.visibility = View.GONE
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
        findViewById<TextView>(R.id.plannerTitle)?.setTextColor(colors.primary)
        findViewById<View>(R.id.plannerSeparator)?.let {
            it.setBackgroundColor(colors.primary)
            it.alpha = 0.6f
        }
        findViewById<TextView>(R.id.plannerOriginLabel)?.setTextColor(colors.dim)
        findViewById<TextView>(R.id.plannerDestinationLabel)?.setTextColor(colors.dim)
        findViewById<TextView>(R.id.plannerStatus)?.setTextColor(colors.primary)
        findViewById<TextView>(R.id.plannerPlanButton)?.let {
            it.setTextColor(Color.BLACK)
            it.setBackgroundColor(colors.buttonBg)
        }
        findViewById<TextView>(R.id.plannerBackButton)?.let {
            it.setTextColor(Color.BLACK)
            it.setBackgroundColor(colors.buttonBg)
        }
    }

    private fun normalizeAccents(input: String): String =
        Normalizer.normalize(input, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()

    companion object {
        private const val NO_STOP = -1
        private const val KEY_ORIGIN_ID = "planner_origin_id"
        private const val KEY_ORIGIN_NAME = "planner_origin_name"
        private const val KEY_DESTINATION_ID = "planner_destination_id"
        private const val KEY_DESTINATION_NAME = "planner_destination_name"

        /** Geocoder candidates requested before the user confirms one. */
        private const val ADDRESS_MAX_RESULTS = 5

        /**
         * Geocoded candidates further than this from every station are
         * filtered out: they cannot produce a sensible metro route.
         */
        private const val ADDRESS_MAX_DISTANCE_METERS = 30_000.0

        /**
         * Builds the "VER TRENES" board intent for one leg: line + headsign
         * filter extras plus the boarding stop (id + uppercase name). The
         * extras are authoritative — MainActivity consumes them in both
         * `onCreate` and `onNewIntent` (the activity is singleTask, so a
         * prefs-only handoff would be ignored by an already-alive board).
         */
        @androidx.annotation.VisibleForTesting
        internal fun boardIntent(
            context: android.content.Context,
            leg: TripLeg,
            boardingStopName: String
        ): Intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_TRIP_FILTER_LINE, leg.line)
            putStringArrayListExtra(
                MainActivity.EXTRA_TRIP_FILTER_HEADSIGNS,
                ArrayList(leg.headsignCounts.keys)
            )
            putExtra(MainActivity.EXTRA_BOARD_STOP_ID, leg.fromStopId)
            putExtra(MainActivity.EXTRA_BOARD_STOP_NAME, boardingStopName)
        }
    }
}
