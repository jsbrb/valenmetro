package com.gosplan.valenmetro.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * One-shot user location, framework-only (no play-services dependency).
 *
 * The app only needs station-level accuracy — the network of Metrovalencia
 * stations is densest at ~300 m spacing — so ACCESS_COARSE_LOCATION is
 * enough and the privacy footprint stays minimal.
 *
 * Strategy:
 * - API 30+: [LocationManager.getCurrentLocation] (GPS first, network fallback).
 * - API 26–29: best recent [LocationManager.getLastKnownLocation] across
 *   providers; if none, one [LocationManager.requestSingleUpdate] (deprecated
 *   but functional below API 30).
 * - Everything is wrapped in a timeout and returns null on failure — callers
 *   render the "location unavailable" state, never crash.
 */
object LocationProvider {

    /** How long to wait for a fix before giving up. */
    private const val DEFAULT_TIMEOUT_MS = 10_000L

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Returns the current location, or null if unavailable within
     * [timeoutMs] (no fix, no provider, no permission at call time).
     */
    suspend fun currentLocation(
        context: Context,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): Location? = withTimeoutOrNull(timeoutMs) {
        val lm = context.getSystemService(LocationManager::class.java)
            ?: return@withTimeoutOrNull null
        if (!hasLocationPermission(context)) return@withTimeoutOrNull null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getCurrentLocation(context, lm, LocationManager.GPS_PROVIDER)
                ?: getCurrentLocation(context, lm, LocationManager.NETWORK_PROVIDER)
        } else {
            bestLastKnown(lm) ?: requestSingleUpdate(lm)
        }
    }

    /** One-shot location on API 30+; null if the provider is disabled. */
    private suspend fun getCurrentLocation(
        context: Context,
        lm: LocationManager,
        provider: String
    ): Location? {
        if (!lm.isProviderEnabled(provider)) return null
        return try {
            suspendCancellableCoroutine<Location?> { cont ->
                lm.getCurrentLocation(provider, null, context.mainExecutor) { location ->
                    cont.resume(location)
                }
            }
        } catch (e: SecurityException) {
            // Permission revoked between check and call — treat as unavailable.
            null
        }
    }

    /** Most recent fix across providers, or null when none was ever recorded. */
    private fun bestLastKnown(lm: LocationManager): Location? =
        listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { provider ->
            runCatching {
                if (lm.isProviderEnabled(provider)) lm.getLastKnownLocation(provider) else null
            }.getOrNull()
        }.maxByOrNull { it.time }

    /** Active single fix for API 26–29 devices with no cached location. */
    @Suppress("DEPRECATION")
    private suspend fun requestSingleUpdate(lm: LocationManager): Location? {
        val provider = when {
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ->
                LocationManager.NETWORK_PROVIDER
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ->
                LocationManager.GPS_PROVIDER
            else -> return null
        }
        return try {
            suspendCancellableCoroutine<Location?> { cont ->
                lm.requestSingleUpdate(provider, { location ->
                    cont.resume(location)
                }, Looper.getMainLooper())
            }
        } catch (e: SecurityException) {
            null
        }
    }
}
