package com.gosplan.valenmetro

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.gosplan.valenmetro.location.LocationProvider
import com.gosplan.valenmetro.location.MapsDeepLink
import com.gosplan.valenmetro.location.NearestStationFinder
import com.gosplan.valenmetro.location.StationDistance
import com.gosplan.valenmetro.parser.GtfsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Nearest station" screen: ranks GTFS stations by straight-line distance
 * from the user's coarse location and opens walking directions in Google
 * Maps on tap.
 *
 * Permission flow: ACCESS_COARSE_LOCATION is requested on first entry via
 * [ActivityResultContracts.RequestPermission]. When denied (or when no fix
 * is available) the screen degrades gracefully to an explanatory status
 * with a shortcut to the departure board — it never blocks the app.
 *
 * Stop list source: [GtfsParser.parseStops] reads only stops.txt (144 rows)
 * — deliberately NOT [com.gosplan.valenmetro.data.datasource.LocalGtfsDataSource],
 * whose loadData() builds the full 262K-line stop_times index this screen
 * does not need.
 */
class NearestStationActivity : AppCompatActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        // FINE + COARSE are requested together; Android 12+ lets the user
        // pick "approximate", so any granted permission is enough to try.
        if (grants.values.any { it }) locate() else renderDenied()
    }

    // Views
    private lateinit var statusArea: View
    private lateinit var statusText: TextView
    private lateinit var actionButton: TextView
    private lateinit var nearestList: ListView

    private var adapter: NearestAdapter? = null

    /** Last known user location — origin of every Maps deep link. */
    private var userLat: Double = 0.0
    private var userLon: Double = 0.0

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_nearest_station)

        ViewCompat.setOnApplyWindowInsetsListener(
            window.decorView.findViewById(android.R.id.content)
        ) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }

        applyTheme()

        statusArea = findViewById(R.id.nearestStatusArea)
        statusText = findViewById(R.id.nearestStatusText)
        actionButton = findViewById(R.id.nearestActionButton)
        nearestList = findViewById(R.id.nearestList)

        findViewById<TextView>(R.id.nearestBackButton).setOnClickListener { finish() }

        nearestList.setOnItemClickListener { _, _, position, _ ->
            adapter?.item(position)?.let { openWalkingDirections(it) }
        }

        if (LocationProvider.hasLocationPermission(this)) {
            locate()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    /** In-flight locate guard + visual feedback for the retry button. */
    private var locating = false

    /** Runs the locate → rank → render flow. Safe to call repeatedly (retry). */
    private fun locate() {
        if (locating) return
        locating = true
        renderLocating()
        lifecycleScope.launch {
            try {
                val location = LocationProvider.currentLocation(this@NearestStationActivity)
                if (location == null) {
                    renderUnavailable()
                    return@launch
                }

                userLat = location.latitude
                userLon = location.longitude

                val stops = withContext(Dispatchers.IO) {
                    GtfsParser.parseStops(this@NearestStationActivity)
                }
                val ranked = NearestStationFinder.nearestStops(
                    stops, userLat, userLon, limit = NEAREST_LIMIT
                )

                if (ranked.isEmpty()) {
                    renderUnavailable()
                    return@launch
                }

                adapter = NearestAdapter(ranked)
                nearestList.adapter = adapter
                nearestList.visibility = View.VISIBLE
                statusArea.visibility = View.GONE
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // The screen promised graceful degradation (class KDoc):
                // asset read or rendering failures must render the retry
                // state, never crash the process.
                renderUnavailable()
            } finally {
                locating = false
            }
        }
    }

    /** "Searching" state: the retry button stays visible but disabled (work in progress). */
    private fun renderLocating() {
        nearestList.visibility = View.GONE
        statusArea.visibility = View.VISIBLE
        statusText.text = getString(R.string.nearest_locating)
        actionButton.visibility = View.VISIBLE
        actionButton.text = getString(R.string.nearest_retry)
        actionButton.isEnabled = false
        actionButton.alpha = 0.5f
    }

    /** Retryable "location unavailable" state (no fix, empty ranking, IO failure). */
    private fun renderUnavailable() {
        renderStatus(
            getString(R.string.nearest_unavailable),
            actionLabel = getString(R.string.nearest_retry),
            action = { locate() }
        )
    }

    /** Denied-permission state: explanation + shortcut to the board. */
    private fun renderDenied() {
        nearestList.visibility = View.GONE
        statusArea.visibility = View.VISIBLE
        statusText.text = getString(R.string.nearest_denied)
        actionButton.visibility = View.VISIBLE
        actionButton.isEnabled = true
        actionButton.alpha = 1f
        actionButton.text = getString(R.string.nearest_open_board)
        actionButton.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }
    }

    /** Shows a status message with an optional action button. */
    private fun renderStatus(message: String, actionLabel: String?, action: (() -> Unit)?) {
        nearestList.visibility = View.GONE
        statusArea.visibility = View.VISIBLE
        statusText.text = message
        if (actionLabel != null && action != null) {
            actionButton.visibility = View.VISIBLE
            actionButton.isEnabled = true
            actionButton.alpha = 1f
            actionButton.text = actionLabel
            actionButton.setOnClickListener { action() }
        } else {
            actionButton.visibility = View.GONE
        }
    }

    /** Opens Google Maps walking directions from the user to the station. */
    private fun openWalkingDirections(item: StationDistance) {
        val url = MapsDeepLink.walkingDirectionsUrl(
            fromLat = userLat, fromLon = userLon,
            toLat = item.stop.lat, toLon = item.stop.lon
        )
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    override fun onResume() {
        super.onResume()

        // Theme may have changed in Settings while we were paused → re-apply
        // fresh colors (applyTheme is idempotent over this screen's views).
        applyTheme()
    }

    private fun applyTheme() {
        val colors = ThemeManager.getColors(this)

        findViewById<TextView>(R.id.nearestTitle)?.setTextColor(colors.primary)

        findViewById<View>(R.id.nearestSeparator)?.let {
            it.setBackgroundColor(colors.primary)
            it.alpha = 0.6f
        }

        findViewById<TextView>(R.id.nearestStatusText)?.setTextColor(colors.primary)
        findViewById<TextView>(R.id.nearestFootnote)?.setTextColor(colors.dim)

        findViewById<TextView>(R.id.nearestActionButton)?.let {
            it.setTextColor(Color.BLACK)
            it.setBackgroundColor(colors.buttonBg)
        }

        findViewById<TextView>(R.id.nearestBackButton)?.let {
            it.setTextColor(Color.BLACK)
            it.setBackgroundColor(colors.buttonBg)
        }
    }

    /**
     * Minimal bind-style adapter over the ranked list. Colors come from XML
     * resources (same convention as the station selector rows).
     */
    private inner class NearestAdapter(private val items: List<StationDistance>) :
        BaseAdapter() {

        fun item(position: Int): StationDistance = items[position]

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): StationDistance = items[position]

        override fun getItemId(position: Int): Long = items[position].stop.id.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView
                ?: layoutInflater.inflate(R.layout.item_nearest_station, parent, false)
            val entry = items[position]
            view.findViewById<TextView>(R.id.nearestStationName).text = entry.stop.name
            view.findViewById<TextView>(R.id.nearestStationDistance).text =
                NearestStationFinder.formatDistance(entry.distanceMeters)
            return view
        }
    }

    companion object {
        /** How many stations to show. 10 ≈ two screens, plenty for choice. */
        private const val NEAREST_LIMIT = 10
    }
}
