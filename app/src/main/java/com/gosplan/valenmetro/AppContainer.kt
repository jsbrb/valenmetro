package com.gosplan.valenmetro

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.gosplan.valenmetro.data.TrainRepository
import com.gosplan.valenmetro.data.datasource.LocalGtfsDataSource
import com.gosplan.valenmetro.data.datasource.RemoteMetroApiDataSource
import com.gosplan.valenmetro.data.incidencias.FileIncidentAuditLogger
import com.gosplan.valenmetro.data.incidencias.IncidenciasCache
import com.gosplan.valenmetro.data.incidencias.IncidenciasRepository
import com.gosplan.valenmetro.network.MetroApi
import com.gosplan.valenmetro.network.createMetroApiClient
import io.ktor.client.HttpClient

/**
 * Manual dependency injection container (service locator pattern).
 *
 * The app has no DI framework (no Hilt/Dagger/Koin). With just two repositories
 * and one HTTP client, a thin `object` is simpler and avoids the annotation-processor
 * migration overhead.
 *
 * ## Feature flag gating
 *
 * When [BuildConfig.ENABLE_METROAPI] is `false`:
 * - The remote train data source is `null` → [TrainRepository] uses pure GTFS.
 * - The [IncidenciasRepository] is `null` → no incidencias UI is shown.
 * - No HTTP client is created → zero networking overhead.
 *
 * When the flag is `true`:
 * - A single shared [HttpClient] / [MetroApi] instance serves both repositories.
 * - Remote predictions are fetched with GTFS fallback.
 * - Incidencias are fetched, cached, and displayed.
 *
 * ## Lifecycle
 *
 * The [HttpClient] is lazily initialized and intentionally never closed — it
 * lives for the duration of the application process. This is the standard
 * pattern for process-scoped HTTP clients on Android.
 */
object AppContainer {

    /**
     * SharedPreferences name for the incidencias cache. The legacy
     * `metro_torrent_` value is persisted-data contract: do not rename.
     */
    private const val INCIDENCIAS_PREFS = "metro_torrent_incidencias"

    /**
     * Test override for the [TrainRepository] factory.
     *
     * When non-null, [createTrainRepository] delegates to this lambda instead of
     * building the default repository. Tests set this in `@Before` and clear it in
     * `@After` to restore production behavior.
     */
    @VisibleForTesting
    @Volatile
    var trainRepositoryFactory: ((Context) -> TrainRepository)? = null

    /**
     * Test override for the [IncidenciasRepository] factory.
     *
     * When non-null, [createIncidenciasRepository] delegates to this lambda instead
     * of building the default repository. Tests set this in `@Before` and clear it
     * in `@After` to restore production behavior.
     */
    @VisibleForTesting
    @Volatile
    var incidenciasRepositoryFactory: ((Context) -> IncidenciasRepository?)? = null

    @Volatile
    private var httpClient: HttpClient? = null

    @Volatile
    private var metroApi: MetroApi? = null

    /**
     * Returns the shared [MetroApi] instance, or null if the feature flag is off.
     *
     * Thread-safe double-checked locking — the client is created once per process.
     */
    private fun getMetroApi(): MetroApi? {
        if (!BuildConfig.ENABLE_METROAPI) return null

        metroApi?.let { return it }
        return synchronized(this) {
            metroApi?.let { return it }
            val client = createMetroApiClient()
            httpClient = client
            MetroApi(client).also { metroApi = it }
        }
    }

    /**
     * Creates the [TrainRepository] wired with local and (optionally) remote sources.
     *
     * @param context Android context (application context is extracted internally
     *                to avoid leaking activity references).
     */
    fun createTrainRepository(context: Context): TrainRepository {
        trainRepositoryFactory?.let { return it(context) }

        val appContext = context.applicationContext
        val local = LocalGtfsDataSource(appContext)
        val api = getMetroApi()
        val remote = api?.let { RemoteMetroApiDataSource(it) }
        return TrainRepository(remote, local)
    }

    /**
     * Creates the [IncidenciasRepository], or null if the feature flag is off.
     *
     * @param context Android context (application context is extracted internally).
     */
    fun createIncidenciasRepository(context: Context): IncidenciasRepository? {
        incidenciasRepositoryFactory?.let { return it(context) }

        val appContext = context.applicationContext
        val api = getMetroApi() ?: return null
        val prefs = appContext.getSharedPreferences(INCIDENCIAS_PREFS, Context.MODE_PRIVATE)
        val cache = IncidenciasCache(prefs)
        val auditLogger = FileIncidentAuditLogger(appContext)
        return IncidenciasRepository(api, cache, auditLogger)
    }
}
