package com.gosplan.valenmetro.ui

import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.gosplan.valenmetro.R
import com.gosplan.valenmetro.ThemeManager
import com.gosplan.valenmetro.data.StationSelectionStore
import com.gosplan.valenmetro.model.Stop

/**
 * Station selector dialog: searchable station list with favorites/recents
 * sections.
 *
 * Extracted VERBATIM from `MainActivity.showStationSelector` (246 lines),
 * behavior pinned beforehand by StationSelectorCharacterizationTest:
 * - section order favorites → recents → all, headers only for non-empty groups;
 * - accent-insensitive, case-insensitive search filtering;
 * - empty-state message only when a non-empty query matches nothing;
 * - star toggles persist favorites and rebuild the visible list;
 * - row taps persist the selection + recents LRU, run [onStationSelected],
 *   and dismiss; header rows are non-clickable (adapter `isEnabled`).
 *
 * The ListView/star focus workarounds (ImageButton forcing focusable=true
 * after XML inflation) are AOSP behaviors and must stay post-inflation.
 *
 * @param context Activity context — theme, inflater and window services.
 * @param stops All selectable stations (board's loaded list).
 * @param store Persistence for favorites/recents/selected station.
 * @param colors Current theme colors for the LED look.
 * @param cancellable false while no station has been chosen yet, forcing an
 *                    explicit selection (matches the original NO_STATION rule).
 * @param onStationSelected board-side effects (header text, countdown stop,
 *                          ViewModel reselection).
 */
class StationSelectorDialog(
    private val context: Context,
    private val stops: List<Stop>,
    private val store: StationSelectionStore,
    private val colors: ThemeManager.ThemeColors,
    private val cancellable: Boolean,
    private val onStationSelected: (Stop) -> Unit
) {

    private sealed class SelectorItem {
        data class Header(val title: String) : SelectorItem()
        data class Station(val stop: Stop) : SelectorItem()
    }

    /** Shows the dialog; call site owns no further state. */
    fun show() {
        var favorites = store.getFavoriteStops()
        val recents = store.getRecentStops()

        // Build ordered list with section headers
        val favoriteStops = stops.filter { it.id in favorites }
        val recentStops = stops.filter { it.id in recents && it.id !in favorites }
        val otherStops = stops.filter { it.id !in favorites && it.id !in recents }

        // ── Build custom dialog layout programmatically ──
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 0)
        }

        // Search EditText with retro LED styling
        val searchField = EditText(context, null, 0, R.style.StationSearchEditText).apply {
            hint = context.getString(R.string.search_station_hint)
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
                items.add(SelectorItem.Header(context.getString(R.string.header_favorite_stations)))
                filteredFavorites.forEach { items.add(SelectorItem.Station(it)) }
            }

            // Recents section
            val filteredRecents = if (query.isEmpty()) {
                recentStops
            } else {
                recentStops.filter { normalizeAccents(it.name).contains(normalizedQuery, ignoreCase = true) }
            }
            if (filteredRecents.isNotEmpty()) {
                items.add(SelectorItem.Header(context.getString(R.string.header_recent_stations)))
                filteredRecents.forEach { items.add(SelectorItem.Station(it)) }
            }

            // All stations section
            val filteredOthers = if (query.isEmpty()) {
                otherStops
            } else {
                otherStops.filter { normalizeAccents(it.name).contains(normalizedQuery, ignoreCase = true) }
            }
            if (filteredOthers.isNotEmpty()) {
                items.add(SelectorItem.Header(context.getString(R.string.header_all_stations)))
                filteredOthers.forEach { items.add(SelectorItem.Station(it)) }
            }
        }

        rebuildItems()
        filteredItems.addAll(items)

        val adapter = object : BaseAdapter() {
            override fun getCount() = filteredItems.size
            override fun getItem(position: Int) = filteredItems[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun isEnabled(position: Int) = filteredItems[position] is SelectorItem.Station

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val item = filteredItems[position]
                return when (item) {
                    is SelectorItem.Header -> {
                        val textView = convertView as? TextView ?: TextView(context).apply {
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
                            ?: LayoutInflater.from(context)
                                .inflate(R.layout.item_station_row, parent, false)
                                .apply { tag = "station" }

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
                            store.toggleFavoriteStop(item.stop.id)
                            favorites = store.getFavoriteStops()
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
        val listView = ListView(context).apply {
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
        val emptyMessage = TextView(context).apply {
            text = context.getString(R.string.no_stations_found)
            setTextColor(colors.dim)
            textSize = 16f
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = android.view.Gravity.CENTER
            setPadding(24, 32, 24, 32)
            visibility = View.GONE
        }
        container.addView(emptyMessage)

        // ── Build the dialog ──
        val dialog = AlertDialog.Builder(context, R.style.StationSelectorDialog)
            .setTitle(context.getString(R.string.station_selector_title))
            .setView(container)
            .setNegativeButton(context.getString(R.string.station_selector_cancel), null)
            .create()

        // Prevent dismissing when no station is selected yet
        if (!cancellable) {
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
                onStationSelected(selected)
                store.addRecentStop(selected.id)
                store.saveSelectedStop(selected.id, selected.name)
                dialog.dismiss()
            }
        }

        // Auto-open keyboard when dialog appears
        dialog.setOnShowListener {
            searchField.requestFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT)

            // Apply theme color to dialog chrome
            dialog.applyLedDialogChrome(colors.primary)
        }

        dialog.show()

        // Pin the dialog window to a fixed height (~75% of the screen).
        val dm = context.resources.displayMetrics
        dialog.window?.setLayout(
            (dm.widthPixels * 0.9).toInt(),
            (dm.heightPixels * 0.75).toInt()
        )
    }

    /**
     * Normalizes a string by removing diacritical marks (accents).
     * Used for accent-insensitive search. (Moved with its only caller from
     * MainActivity; matches the original implementation exactly.)
     */
    private fun normalizeAccents(text: String): String {
        val normalized = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
        return normalized.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
