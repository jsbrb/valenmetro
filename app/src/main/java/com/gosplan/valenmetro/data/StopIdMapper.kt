package com.gosplan.valenmetro.data

/**
 * Maps GTFS stop_ids to MetroAPI :parada ids.
 *
 * ## Why this exists (Phase 0 discovery)
 *
 * GTFS and MetroAPI use completely independent numbering schemes. There is no
 * arithmetic transformation between them — the mapping must be built empirically.
 *
 * Concrete proof of the mismatch:
 * - GTFS 1 = Castelló      | API 1 = Rafelbunyol
 * - GTFS 17 = Torrent      | API 17 = Àngel Guimerà
 * - GTFS 70 = Colón        | API 70 = Benaguasil
 *
 * Using a GTFS stop_id directly as the API :parada would silently show the
 * WRONG station. This mapper prevents that.
 *
 * ## How the mapping was built
 *
 * Both GTFS (`stops.txt`) and MetroAPI (`/metrodata/paradas`) expose latitude /
 * longitude for every station. Because they describe the same physical stops,
 * the coordinates match **exactly** (distance == 0.0, well within the ~50 m
 * tolerance of 0.0005°). Matching by coordinate sidesteps the name-encoding
 * pitfalls between the two sources (e.g. `Àngel Guimerà`, `L'Alcúdia`,
 * `Massalavés`, `Mislata Almassil` vs `Mislata - Almassil`).
 *
 * ## Coverage
 *
 * **141 of 144** GTFS stops are mapped — every stop for which a MetroAPI
 * counterpart exists. The three remaining GTFS stops have **no** MetroAPI
 * station at matching coordinates and therefore cannot be mapped:
 *
 * - GTFS 100 `Fira València` — no MetroAPI stop at matching coordinates
 * - GTFS 122 `Ayora`   — nearest MetroAPI stop (`Marítim`, id 115) is ~550 m away
 * - GTFS 121 `Amistat` — nearest MetroAPI stop (`Aragó`, id 24) is ~900 m away
 *
 * These three return null from [toApiId], which triggers the GTFS fallback in
 * [RemoteMetroApiDataSource]. If MetroAPI later exposes them, add the entries
 * here and bump [mappedCount].
 */
object StopIdMapper {

    /** GTFS stop_id → MetroAPI :parada id. Built by exact lat/lon coordinate match. */
    private val gtfsToApi: Map<Int, Int> = mapOf(
        // ── GTFS 1–20: Castelló → València Sud ──────────────────────────────
          1 to  35,  // Castelló
          2 to  36,  // Alberic
          3 to  37,  // Massalavés
          4 to  38,  // Montortal
          5 to  39,  // L'Alcúdia
          6 to  40,  // Benimodo
          7 to  41,  // Carlet
          8 to  42,  // Ausiàs March
          9 to  43,  // Alginet
         10 to  44,  // Font Almaguer
         11 to  45,  // Espioca
         12 to  46,  // Omet
         13 to  47,  // Picassent
         14 to  48,  // Sant Ramon
         15 to  49,  // Realón
         16 to  50,  // Col·legi El Vedat
         17 to  33,  // Torrent
         18 to  32,  // Picanya
         19 to  31,  // Paiporta
         20 to  30,  // València Sud

        // ── GTFS 21–29: Safranar → Empalme ──────────────────────────────────
         21 to  27,  // Safranar
         22 to  26,  // Patraix
         23 to  25,  // Jesús
         24 to  51,  // Pl. Espanya
         25 to  17,  // Àngel Guimerà
         26 to  52,  // Túria
         27 to  53,  // Campanar
         28 to  54,  // Beniferri
         29 to  55,  // Empalme

        // ── GTFS 30–39: Burjassot → Bétera ──────────────────────────────────
         30 to  72,  // Burjassot
         31 to  73,  // Burjassot - Godella
         32 to  74,  // Godella
         33 to  75,  // Rocafort
         34 to  76,  // Massarrojos
         35 to  77,  // Moncada - Alfara
         36 to  78,  // Seminari - CEU
         37 to  79,  // Masies
         38 to  80,  // Horta Vella
         39 to 107,  // Bétera

        // ── GTFS 40–54: Cantereria → Llíria ─────────────────────────────────
         40 to  56,  // Cantereria
         41 to  57,  // Benimàmet
         42 to  58,  // Les Carolines - Fira
         43 to  59,  // Campament
         44 to  60,  // Paterna
         45 to  62,  // Fuente del Jarro
         46 to  63,  // La Canyada
         47 to  64,  // La Vallesa
         48 to 108,  // El Clot
         49 to  66,  // Montesol
         50 to  67,  // L'Eliana
         51 to  68,  // La Pobla de Vallbona
         52 to  69,  // Fondo de Benaguasil
         53 to  70,  // Benaguasil
         54 to  71,  // Llíria

        // ── GTFS 55–79: Palau de Congressos → Alboraia Palmaret ─────────────
         55 to 100,  // Palau de Congressos
         56 to   9,  // Alboraia Peris Aragó
         57 to   8,  // Almàssera
         58 to   7,  // Meliana
         59 to   6,  // Foios
         60 to   5,  // Albalat dels Sorells
         61 to   4,  // Museros
         62 to   3,  // Massamagrell
         63 to   2,  // La Pobla de Farnals
         64 to   1,  // Rafelbunyol
         65 to  65,  // Entrepins
         66 to  11,  // Machado
         67 to  12,  // Benimaclet
         68 to  13,  // Facultats - Manuel Broseta
         69 to  14,  // Alameda
         70 to  15,  // Colón
         71 to  16,  // Xàtiva
         73 to  18,  // Av. del Cid
         74 to  19,  // Nou d'Octubre
         75 to  20,  // Mislata
         76 to  21,  // Mislata Almassil
         77 to  61,  // Santa Rita
         78 to  28,  // Sant Isidre
         79 to  10,  // Alboraia Palmaret

        // ── GTFS 80–99: Florista → Cabanyal ─────────────────────────────────
         80 to  99,  // Florista
         81 to  98,  // Garbí
         82 to  97,  // Benicalap
         83 to  96,  // Trànsits
         84 to  95,  // Marxalenes
         85 to  94,  // Reus
         86 to  93,  // Sagunt
         87 to  92,  // Pont de Fusta
         88 to  91,  // Trinitat
         90 to  90,  // Vicente Zaragozá
         91 to  89,  // Universitat Politècnica
         92 to  88,  // La Carrasca
         93 to  87,  // Tarongers - Ernest Lluch
         94 to  86,  // Beteró
         95 to  85,  // La Cadena
         96 to  81,  // Platja Malva-rosa
         97 to  82,  // Platja les Arenes
         98 to  83,  // Dr. Lluch
         99 to  84,  // Cabanyal

        // ── GTFS 102–132: Vicent Andrés Estellés → Tossal del Rei ───────────
        102 to 104,  // Vicent Andrés Estellés
        103 to 103,  // Campus
        104 to 102,  // Sant Joan
        105 to 101,  // La Granja
        107 to  34,  // Torrent Avinguda
        108 to 109,  // Bailén
        110 to 105,  // À Punt
        111 to 113,  // Parc Científic
        112 to 112,  // Tomás y Valiente
        113 to 111,  // La Coma
        114 to 110,  // Mas del Rosari
        115 to 114,  // Ll. Llarga - Terramelar
        119 to 201,  // Gallipont - Torre del Virrei
        120 to  24,  // Aragó
        123 to 115,  // Marítim
        124 to 122,  // Francesc Cubells
        125 to 123,  // Grau - La Marina
        126 to 126,  // Neptú
        127 to 127,  // Canyamelar
        128 to 128,  // Alfauir
        129 to 129,  // Orriols
        130 to 130,  // Estadi Ciutat de València
        131 to 131,  // Sant Miquel dels Reis
        132 to 132,  // Tossal del Rei

        // ── GTFS 177–198: Faitanar → Font del Barranc ───────────────────────
        177 to 200,  // Faitanar
        178 to 117,  // Quart de Poblet
        179 to 118,  // Salt de l'Aigua
        180 to 119,  // Manises
        181 to 120,  // Roses
        182 to 121,  // Aeroport
        183 to 183,  // La Cova
        184 to 184,  // La Presa
        185 to 185,  // Masia de Traver
        186 to 186,  // Riba-roja de Túria
        188 to 188,  // València la Vella
        190 to 190,  // Alacant
        191 to 191,  // Russafa
        192 to 192,  // Amado Granell - Montolivet
        193 to 193,  // Quatre Carreres
        194 to 194,  // Ciutat Arts i Ciències - Justícia
        195 to 195,  // Oceanogràfic
        196 to 196,  // Moreres
        197 to 197,  // Natzaret
        198 to 198,  // Font del Barranc

        // Unmapped (no MetroAPI counterpart at matching coordinates):
        //   100 Fira València   121 Amistat   122 Ayora
    )

    /** Total number of currently mapped stops. */
    val mappedCount: Int get() = gtfsToApi.size

    /**
     * Returns the MetroAPI :parada id for the given GTFS stop_id.
     *
     * @param gtfsStopId The stop_id from GTFS stops.txt.
     * @return The MetroAPI id, or null if the stop is not mapped (e.g. GTFS 100
     *         Fira València / 121 Amistat / 122 Ayora, which have no MetroAPI
     *         counterpart). Null triggers the GTFS fallback in the remote data source.
     */
    fun toApiId(gtfsStopId: Int): Int? = gtfsToApi[gtfsStopId]

    /**
     * Returns true if a mapping exists for the given GTFS stop_id.
     */
    fun isMapped(gtfsStopId: Int): Boolean = gtfsStopId in gtfsToApi
}
