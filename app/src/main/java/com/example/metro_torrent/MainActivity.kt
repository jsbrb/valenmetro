package com.example.metro_torrent

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.view.animation.AnimationUtils

import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.metro_torrent.data.TrainRepository
import com.example.metro_torrent.model.NextTrain
import com.example.metro_torrent.model.Stop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val DEFAULT_STOP_ID = 17
        private const val REFRESH_INTERVAL_MS = 15_000L
        private const val MAX_TRAINS = 10
    }

    private lateinit var repository: TrainRepository
    private var refreshJob: Job? = null
    private var clockJob: Job? = null
    private var isDataLoaded = false

    // Station selection
    private var currentStopId: Int = DEFAULT_STOP_ID
    private var stops: List<Stop> = emptyList()

    // Views
    private lateinit var clockDisplay: TextView
    private lateinit var stationName: TextView
    private lateinit var trainListContainer: LinearLayout
    private lateinit var statusMessage: TextView
    private lateinit var lastUpdate: TextView
    private lateinit var personalMessage: TextView
    private lateinit var exitButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep screen on — this is a station display
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_main)

        // Bind views
        clockDisplay = findViewById(R.id.clockDisplay)
        stationName = findViewById(R.id.stationName)
        trainListContainer = findViewById(R.id.trainListContainer)
        statusMessage = findViewById(R.id.statusMessage)
        lastUpdate = findViewById(R.id.lastUpdate)
        personalMessage = findViewById(R.id.personalMessage)
        exitButton = findViewById(R.id.exitButton)

        repository = TrainRepository(this)

        // Station selector: tapping the station name opens a dropdown
        stationName.setOnClickListener { showStationSelector() }

        // Exit button: close the app completely
        exitButton.setOnClickListener { finishAffinity() }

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
                stops = repository.getStops()
            }
            isDataLoaded = true
            refreshTrainList()
            startAutoRefresh()
        }
    }

    override fun onResume() {
        super.onResume()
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

    // ── Data Loading ────────────────────────────────────────────────────

    private fun refreshTrainList() {
        if (!isDataLoaded) return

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

        val stationNames = stops.map { it.name.uppercase() }.toTypedArray()
        val currentIndex = stops.indexOfFirst { it.id == currentStopId }.coerceAtLeast(0)

        AlertDialog.Builder(this, R.style.StationSelectorDialog)
            .setTitle("SELECCIONA ESTACIÓN")
            .setSingleChoiceItems(stationNames, currentIndex) { dialog, which ->
                val selected = stops[which]
                currentStopId = selected.id
                stationName.text = selected.name.uppercase()
                refreshTrainList()
                dialog.dismiss()
            }
            .setNegativeButton("CANCELAR", null)
            .show()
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

        // Minutes remaining
        val minutes = rowLayout.findViewById<TextView>(R.id.minutes)
        minutes.text = formatMinutes(train.minutes)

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
            Color.parseColor("#FF8C00") // Fallback to amber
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
