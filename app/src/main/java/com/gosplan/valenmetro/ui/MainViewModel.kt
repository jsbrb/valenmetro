package com.gosplan.valenmetro.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gosplan.valenmetro.data.TrainRepository
import com.gosplan.valenmetro.data.incidencias.IncidenciasDisplay
import com.gosplan.valenmetro.data.incidencias.IncidenciasRepository
import com.gosplan.valenmetro.model.Stop
import com.gosplan.valenmetro.model.Train
import com.gosplan.valenmetro.model.TrainResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/**
 * UI state for the train list, rendered by `MainActivity`.
 *
 * - [Loading] — initial GTFS load in progress.
 * - [NoStationSelected] — data loaded but no station chosen yet (the Activity
 *   shows the selection prompt and opens the station selector).
 * - [Data] — a [TrainResult] is available (including [TrainResult.Error],
 *   which the Activity renders as the "no trains" message).
 * - [Error] — initial GTFS load failed (the Activity shows an error message
 *   with a retry button).
 */
sealed interface TrainUiState {
    data object Loading : TrainUiState
    data object NoStationSelected : TrainUiState
    data class Data(val result: TrainResult) : TrainUiState
    data class Error(val message: String) : TrainUiState
}

/**
 * UI state for the incidencias sections.
 *
 * - [Disabled] — the MetroAPI feature flag is off (null repository); the
 *   Activity hides both sections entirely.
 * - [Active] — classified incidencias ready to render. Initial value is
 *   [IncidenciasDisplay.EMPTY]; the Activity hides empty sections.
 */
sealed interface IncidenciasUiState {
    data object Disabled : IncidenciasUiState
    data class Active(val display: IncidenciasDisplay) : IncidenciasUiState
}

/**
 * Active journey filter for the departure board ("only the trains that
 * serve my trip").
 *
 * Both [line] and [destinations] are stored NORMALIZED (lowercase, accents
 * stripped — see [normalizeStationName]) because GTFS headsigns and the
 * real-time API's `destino` field spell the same station differently.
 *
 * @param line         Line short name (normalized).
 * @param destinations Every headsign that moves the rider forward on that
 *                     line (normalized) — any of them is a valid train.
 */
data class TripFilter(
    val line: String,
    val destinations: Set<String>
)

/**
 * Holds the main screen's state and drives both polling refresh loops.
 *
 * ## Design notes
 *
 * - **State ownership**: selected stop, train result, incidencias display and
 *   the stop list live here, so they survive configuration changes (rotation).
 *   Persistence of the selected stop stays in the Activity's
 *   SharedPreferences — this ViewModel is deliberately context-free and
 *   therefore fully testable on the JVM.
 * - **Polling lifecycle**: the loops run in `viewModelScope` but are gated by
 *   the Activity's lifecycle via [onVisible]/[onHidden] (called from
 *   onResume/onPause). This preserves the previous behavior exactly:
 *   backgrounded apps make zero network calls, and returning to the
 *   foreground triggers an immediate refresh followed by the periodic loop.
 * - **Countdown and clock stay in the Activity**: they are pure visual tickers
 *   (1 s) derived from already-delivered state; keeping them out of the
 *   ViewModel avoids re-emitting the whole list every second.
 *
 * @param trainRepository      Back-end for GTFS + online-first predictions.
 * @param incidenciasRepository Optional incidencias repository — null when the
 *                             MetroAPI feature flag is disabled.
 */
class MainViewModel(
    private val trainRepository: TrainRepository,
    private val incidenciasRepository: IncidenciasRepository?,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    companion object {
        /** Sentinel for "no station selected". */
        private const val NO_STATION = -1

        /** Previsions refresh interval (spec: 60–90s window, 75s = midpoint). */
        private const val PREVISIONS_REFRESH_MS = 75_000L

        /** Incidencias refresh interval (spec: 120s, matches cache TTL). */
        private const val INCIDENCIAS_REFRESH_MS = 120_000L

        private const val MAX_TRAINS = 10

        /** Minimum interval between pull-to-refresh executions. */
        private const val MANUAL_REFRESH_THROTTLE_MS = 5_000L

        /**
         * Fetch window while a trip filter is active: the board keeps only
         * trains of one line+direction, so it needs a wider window to still
         * show a useful number of rows.
         */
        private const val FILTERED_MAX_TRAINS = 30

        /**
         * Creates the classic factory used by the Activity's `by viewModels()`
         * delegate. The Activity supplies repositories from `AppContainer`.
         */
        fun factory(
            trainRepository: TrainRepository,
            incidenciasRepository: IncidenciasRepository?
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MainViewModel(trainRepository, incidenciasRepository) as T
            }
        }
    }

    private val _trainState = MutableStateFlow<TrainUiState>(TrainUiState.Loading)
    val trainState: StateFlow<TrainUiState> = _trainState.asStateFlow()

    private val _incidenciasState: MutableStateFlow<IncidenciasUiState> =
        if (incidenciasRepository == null) {
            MutableStateFlow(IncidenciasUiState.Disabled)
        } else {
            MutableStateFlow(IncidenciasUiState.Active(IncidenciasDisplay.EMPTY))
        }
    val incidenciasState: StateFlow<IncidenciasUiState> = _incidenciasState.asStateFlow()

    private val _stops = MutableStateFlow<List<Stop>>(emptyList())
    val stops: StateFlow<List<Stop>> = _stops.asStateFlow()

    private val _selectedStopId = MutableStateFlow(NO_STATION)
    val selectedStopId: StateFlow<Int> = _selectedStopId.asStateFlow()

    /** Line codes serving the current stop — input for incidencias classification. */
    private var activeStopLines: Set<String> = emptySet()

    /**
     * Stop id whose serving lines are currently in [activeStopLines]. Avoids
     * recomputing the lines when `selectStop` already did it before `start`
     * finished loading (the cold-start-with-saved-stop path).
     */
    private var linesComputedForStop: Int = NO_STATION

    private var dataLoaded = false
    private var startJob: Job? = null
    private var refreshJob: Job? = null
    private var incidenciasJob: Job? = null

    // ── Trip filter ("only the trains that serve my journey") ───────────

    /** Active journey filter, or null for the unfiltered board. */
    var tripFilter: TripFilter? = null
        private set

    /**
     * Activates (or replaces) the journey filter and immediately re-fetches
     * with the wider window so the board reflects it without waiting for
     * the next poll.
     */
    fun setTripFilter(line: String, headsigns: List<String>) {
        tripFilter = TripFilter(
            line = normalizeStationName(line),
            destinations = headsigns.map { normalizeStationName(it) }.toSet()
        )
        refetchOrReapply()
    }

    /** Removes the journey filter and restores the full board. */
    fun clearTripFilter() {
        if (tripFilter == null) return
        tripFilter = null
        refetchOrReapply()
    }

    private fun refetchOrReapply() {
        if (dataLoaded && _selectedStopId.value != NO_STATION) {
            viewModelScope.launch { fetchTrains() }
        } else {
            // No fetch possible yet — re-filter whatever is on screen.
            val state = _trainState.value
            val result = (state as? TrainUiState.Data)?.result ?: return
            _trainState.value = TrainUiState.Data(applyTripFilter(result))
        }
    }

    /**
     * Kicks off the initial GTFS load. Idempotent — rotation must not
     * trigger a second load. After loading:
     * - with a saved stop → computes its lines, fetches trains + incidencias
     *   and starts both polling loops;
     * - without a saved stop → emits [TrainUiState.NoStationSelected].
     *
     * If loadData() throws, emits [TrainUiState.Error] with the exception message.
     * Call [retry] to attempt the load again.
     */
    fun start() {
        if (startJob != null) return
        startJob = viewModelScope.launch {
            _trainState.value = TrainUiState.Loading
            try {
                withContext(ioDispatcher) {
                    trainRepository.loadData()
                    val spanishCollator =
                        Collator.getInstance(Locale("es", "ES")).apply { strength = Collator.PRIMARY }
                    _stops.value = trainRepository.getStops()
                        .sortedWith(compareBy(spanishCollator) { it.name })
                }
                dataLoaded = true

                if (_selectedStopId.value == NO_STATION) {
                    _trainState.value = TrainUiState.NoStationSelected
                } else {
                    val stopId = _selectedStopId.value
                    if (linesComputedForStop != stopId) {
                        activeStopLines = withContext(ioDispatcher) {
                            trainRepository.getLinesForStop(stopId)
                        }
                        linesComputedForStop = stopId
                    }
                    startAutoRefreshLoops()
                }
            } catch (e: Exception) {
                _trainState.value = TrainUiState.Error(e.message ?: "Failed to load data")
            }
        }
    }

    /**
     * Retries the initial GTFS load after a failure. Resets [startJob] so
     * [start] can run again.
     */
    fun retry() {
        startJob = null
        start()
    }

    /**
     * Selects a station. Recomputes the lines serving it (for incidencias
     * classification), immediately refreshes trains + incidencias and
     * (re)starts both polling loops.
     *
     * When the station actually changes, the previous station's data is
     * dropped synchronously — trains go back to [TrainUiState.Loading] and
     * incidencias to [IncidenciasDisplay.EMPTY] — so the screen never shows
     * the old station's trains or avisos under the new station's name while
     * the fetch is in flight. Same-stop calls (the rotation path from the
     * Activity's onCreate) keep the current state, so rotating does not
     * flash the loading screen.
     *
     * Note: this also starts polling on the very first selection — the
     * previous Activity implementation only started the loops on the next
     * onResume cycle after a first selection, leaving a window without
     * auto-refresh.
     */
    fun selectStop(stopId: Int) {
        val stationChanged = stopId != _selectedStopId.value
        _selectedStopId.value = stopId
        if (stationChanged) {
            _trainState.value = TrainUiState.Loading
            if (incidenciasRepository != null) {
                _incidenciasState.value =
                    IncidenciasUiState.Active(IncidenciasDisplay.EMPTY)
            }
        }
        viewModelScope.launch {
            activeStopLines = withContext(ioDispatcher) {
                trainRepository.getLinesForStop(stopId)
            }
            linesComputedForStop = stopId
            if (dataLoaded) {
                startAutoRefreshLoops()
            }
        }
    }

    /**
     * Called from the Activity's onResume. Restarts both polling loops with
     * an immediate refresh, mirroring the previous behavior of refreshing on
     * every resume. No-op while the initial GTFS load is still in flight.
     */
    fun onVisible() {
        if (!dataLoaded) return
        startAutoRefreshLoops()
    }

    /**
     * Called from the Activity's onPause. Cancels both polling loops — a
     * backgrounded app must make zero network calls.
     */
    fun onHidden() {
        refreshJob?.cancel()
        incidenciasJob?.cancel()
    }

    /**
     * Manual refresh triggered by pull-to-refresh. Fetches trains and incidencias
     * immediately, then restarts the polling loops. Includes a 5-second throttle
     * to prevent spam.
     *
     * @return true if refresh was executed, false if throttled.
     */
    private var lastManualRefreshMs = 0L

    suspend fun refresh(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastManualRefreshMs < MANUAL_REFRESH_THROTTLE_MS) {
            return false // Throttled
        }
        lastManualRefreshMs = now

        if (!dataLoaded) return false

        fetchTrains()
        fetchIncidencias()
        startAutoRefreshLoops()
        return true
    }

    // ── Internal: polling and fetching ─────────────────────────────────

    /**
     * Starts (or restarts) both refresh loops:
     * - previsions: immediate fetch, then every [PREVISIONS_REFRESH_MS];
     * - incidencias: immediate fetch, then every [INCIDENCIAS_REFRESH_MS].
     */
    private fun startAutoRefreshLoops() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            fetchTrains()
            while (true) {
                delay(PREVISIONS_REFRESH_MS)
                fetchTrains()
            }
        }
        startIncidenciasLoop()
    }

    private fun startIncidenciasLoop() {
        if (incidenciasRepository == null) return
        incidenciasJob?.cancel()
        incidenciasJob = viewModelScope.launch {
            fetchIncidencias()
            while (true) {
                delay(INCIDENCIAS_REFRESH_MS)
                fetchIncidencias()
            }
        }
    }

    /**
     * Fetches the next trains for the selected stop and emits the result.
     * Emits [TrainUiState.NoStationSelected] (and clears nothing else) when
     * no stop is selected.
     */
    private suspend fun fetchTrains() {
        val stopId = _selectedStopId.value
        if (stopId == NO_STATION) {
            _trainState.value = TrainUiState.NoStationSelected
            return
        }
        val limit = if (tripFilter != null) FILTERED_MAX_TRAINS else MAX_TRAINS
        val result = withContext(ioDispatcher) {
            trainRepository.getNextTrains(stopId, limit)
        }
        _trainState.value = TrainUiState.Data(applyTripFilter(result))
    }

    /**
     * Narrows a result to the trains matching the active [TripFilter]
     * (normalized line + destination comparison). Errors pass through
     * untouched; RealTime keeps its [com.gosplan.valenmetro.model.TrainResult.RealTime.fetchedAt]
     * so the client-side countdown stays anchored.
     */
    private fun applyTripFilter(result: TrainResult): TrainResult = when (result) {
        is TrainResult.RealTime -> result.copy(trains = result.trains.filter(::servesActiveTrip))
        is TrainResult.Scheduled -> result.copy(trains = result.trains.filter(::servesActiveTrip))
        is TrainResult.Error -> result
    }

    private fun servesActiveTrip(train: Train): Boolean {
        val filter = tripFilter ?: return true
        return normalizeStationName(train.line) == filter.line &&
            normalizeStationName(train.destination) in filter.destinations
    }

    /**
     * Fetches classified incidencias for the active stop's lines and emits
     * them. Never throws — repository failures degrade to empty/stale data
     * internally.
     */
    private suspend fun fetchIncidencias() {
        val repo = incidenciasRepository ?: return
        val lines = activeStopLines
        val display = withContext(ioDispatcher) {
            repo.getIncidencias(lines)
        }
        _incidenciasState.value = IncidenciasUiState.Active(display)
    }
}
