package com.gosplan.valenmetro.data

/**
 * Maps GTFS stop_ids to MetroAPI :parada ids.
 *
 * ## Why this exists (Phase 0 discovery)
 *
 * GTFS and MetroAPI use completely independent numbering schemes. There is no
 * arithmetic transformation between them — the mapping was built empirically
 * by name-matching during the Phase 0 live API verification.
 *
 * Concrete proof of the mismatch:
 * - GTFS 1 = Castelló      | API 1 = Rafelbunyol
 * - GTFS 17 = Torrent      | API 17 = Àngel Guimerà
 * - GTFS 70 = Colón        | API 70 = Benaguasil
 *
 * Using a GTFS stop_id directly as the API :parada would silently show the
 * WRONG station. This mapper prevents that.
 *
 * ## Coverage
 *
 * 39 of ~143 stops are mapped (those that were OPEN during the Saturday
 * evening scan). The remaining ~103 were closed at scan time and return null
 * here, which triggers the GTFS fallback in [RemoteMetroApiDataSource].
 *
 * To complete the mapping: query `/prevision/{id}/estado` for each unmapped
 * stop during weekday full-service hours when all stations are open.
 *
 * @see <a href="engram:discovery/metroapi-stop-id-mapping">Phase 0 discovery artifact</a>
 */
object StopIdMapper {

    /** GTFS stop_id → MetroAPI :parada id. */
    private val gtfsToApi: Map<Int, Int> = mapOf(
        // L3 North corridor (Rafelbunyol direction)
        64 to 1,   // Rafelbunyol
        63 to 2,   // Massalfassar
        62 to 3,   // Puçol (Valencia)
        61 to 4,   // Albuixech
        60 to 5,   // Massamagrell
        59 to 6,   // Foios
        58 to 7,   // Almàssera
        57 to 8,   // Tavernes Blanques
        79 to 10,  // Alboraya-Peris Aragó
        66 to 11,  // Alboraya
        67 to 12,  // Primat Reig
        68 to 13,  // Universitat
        69 to 14,  // Aragó
        70 to 15,  // Colón
        71 to 16,  // Xàtiva

        // Central hub
        25 to 17,  // Àngel Guimerà
        73 to 18,  // Bailén

        // L3 / L5 / L9 West corridor
        75 to 20,  // Mislata
        76 to 21,  // Nou d'Octubre

        // L1 / L2 / L7 Southwest corridor
        23 to 25,  // Safranar
        22 to 26,  // Paiporta
        21 to 27,  // Picanya
        78 to 28,  // Sant Isidre
        20 to 30,  // València Sud
        19 to 31,  // Sedaví
        18 to 32,  // Torrent Avinguda
        17 to 33,  // Torrent
        107 to 34, // Montortal
        1 to 35,   // L'Alcúdia
        2 to 36,   // Carlet (guarderia)
        3 to 37,   // Massanasser
        4 to 38,   // Alcàsser
        5 to 39,   // Silla
        6 to 40,   // Beniparrell
        7 to 41,   // Aeroport
        8 to 42,   // Roses
        9 to 43,   // El Saler

        // Other lines
        53 to 70,  // Benaguasil
        33 to 75   // Rocafort
    )

    /** Total number of currently mapped stops. */
    val mappedCount: Int get() = gtfsToApi.size

    /**
     * Returns the MetroAPI :parada id for the given GTFS stop_id.
     *
     * @param gtfsStopId The stop_id from GTFS stops.txt.
     * @return The MetroAPI id, or null if the stop is not yet mapped.
     *         Null triggers the GTFS fallback in the remote data source.
     */
    fun toApiId(gtfsStopId: Int): Int? = gtfsToApi[gtfsStopId]

    /**
     * Returns true if a mapping exists for the given GTFS stop_id.
     */
    fun isMapped(gtfsStopId: Int): Boolean = gtfsStopId in gtfsToApi
}
