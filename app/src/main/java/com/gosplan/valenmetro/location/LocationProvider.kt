package com.gosplan.valenmetro.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * One-shot user location, framework-only (no play-services dependency).
 *
 * Permission model: the app requests ACCESS_FINE_LOCATION together with
 * ACCESS_COARSE_LOCATION. FINE keeps the nearest-station ranking accurate
 * (Android 12+ redacts coarse-only fixes to ~km scale — review finding
 * R3-coarse-redaction); if the user chooses "approximate", COARSE alone
 * still works with degraded ranking accuracy, and if both are denied the
 * caller renders its no-permission state.
 *
 * Strategy:
 * - API 30+: [LocationManager.getCurrentLocation], NETWORK provider first
 *   (fast, works indoors) with GPS as fallback. Each attempt gets its own
 *   half of the total budget, so a pending attempt can never starve the
 *   fallback (review finding R3-shared-timeout-starves-network). When no
 *   fresh fix arrives, the best cached fix is used if it is recent enough
 *   (see [LAST_KNOWN_MAX_AGE_MS]) — closes review finding
 *   R3-stale-last-known with an explicit bound instead of trusting any age.
 * - API 26–29: best recent cached fix; if none, one
 *   [LocationManager.requestSingleUpdate] (deprecated but functional below
 *   API 30) bounded by the same half-budget rule.
 * - Every failure mode returns null — callers render the "location
 *   unavailable" state, never crash.
 */
object LocationProvider {

    /** Total budget to obtain any fix (split across provider attempts). */
    private const val DEFAULT_TIMEOUT_MS = 12_000L

    /**
     * A cached fix older than this is rejected: a stale fix can describe a
     * different city (hours-old lastKnown), which would rank stations
     * wrong while looking confident.
     */
    const val LAST_KNOWN_MAX_AGE_MS: Long = 15 * 60_000L

    /** True when either location permission is granted. */
    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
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
    ): Location? {
        val lm = context.getSystemService(LocationManager::class.java)
            ?: return null
        if (!hasLocationPermission(context)) return null

        val attemptBudget = timeoutMs / 2
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getCurrentLocation(context, lm, LocationManager.NETWORK_PROVIDER, attemptBudget)
                ?: getCurrentLocation(context, lm, LocationManager.GPS_PROVIDER, attemptBudget)
                ?: freshestLastKnownWithin(lm)
        } else {
            freshestLastKnownWithin(lm) ?: requestSingleUpdate(lm, attemptBudget)
        }
    }

    /** Best cached fix across providers, accepted only when fresh enough. */
    private fun freshestLastKnownWithin(lm: LocationManager): Location? =
        bestLastKnown(lm)?.takeIf { acceptCachedFix(it.mockFlag(), it.time, System.currentTimeMillis()) }

    /**
     * API-31+ exposes [Location.isMock]; the pre-31 equivalent is the
     * (later deprecated) `isFromMockProvider()`. Direct `isMock` use would
     * throw NoSuchMethodError on minSdk 26–30 devices whenever a cached fix
     * existed — real crash found by lint.
     */
    @Suppress("DEPRECATION")
    private fun Location.mockFlag(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) isMock else isFromMockProvider

    /**
     * Pure acceptance predicate for a cached fix. Mock fixes (developer/demo
     * console injection) bypass the freshness cap: their timestamp is frozen
     * at injection time, so age carries no information — without this
     * exemption a console-injected demo location dies after
     * [LAST_KNOWN_MAX_AGE_MS] even though it is the only location the
     * environment has.
     */
    fun acceptCachedFix(isMock: Boolean, fixTimeMs: Long, nowMs: Long): Boolean =
        isMock || isFreshFix(fixTimeMs, nowMs)

    /**
     * True when a fix timestamp is within [LAST_KNOWN_MAX_AGE_MS] of now.
     * Pure — unit-testable on the JVM without Android.
     */
    fun isFreshFix(fixTimeMs: Long, nowMs: Long): Boolean =
        nowMs - fixTimeMs <= LAST_KNOWN_MAX_AGE_MS

    /**
     * One-shot location on API 30+, bounded by its own [timeoutMs].
     * The only caller ([currentLocation]) branches on SDK_INT >= R, so
     * [RequiresApi] is satisfied at every call site (lint tracks the guard
     * through the annotation instead of across the private helper).
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun getCurrentLocation(
        context: Context,
        lm: LocationManager,
        provider: String,
        timeoutMs: Long
    ): Location? = withTimeoutOrNull(timeoutMs) {
        if (!lm.isProviderEnabled(provider)) return@withTimeoutOrNull null
        try {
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

    /**
     * Most recent fix across providers, or null when none was ever recorded.
     *
     * [SuppressLint] justification: every caller runs only after
     * [hasLocationPermission] returned true, and each provider read is wrapped
     * in runCatching — a permission revoked between check and call surfaces as
     * a caught SecurityException, never a crash (lint cannot see through
     * runCatching).
     */
    @SuppressLint("MissingPermission")
    private fun bestLastKnown(lm: LocationManager): Location? =
        listOf(
            LocationManager.PASSIVE_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER
        ).mapNotNull { provider ->
            runCatching {
                if (lm.isProviderEnabled(provider)) lm.getLastKnownLocation(provider) else null
            }.getOrNull()
        }.maxByOrNull { it.time }

    /** Active single fix for API 26–29 devices, bounded by [timeoutMs]. */
    @Suppress("DEPRECATION")
    private suspend fun requestSingleUpdate(lm: LocationManager, timeoutMs: Long): Location? {
        val provider = when {
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ->
                LocationManager.NETWORK_PROVIDER
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ->
                LocationManager.GPS_PROVIDER
            else -> return null
        }
        return withTimeoutOrNull(timeoutMs) {
            try {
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
}
