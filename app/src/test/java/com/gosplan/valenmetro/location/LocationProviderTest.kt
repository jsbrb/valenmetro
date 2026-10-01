package com.gosplan.valenmetro.location

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * JVM tests for the pure freshness predicate of the last-known-location
 * fallback ([LocationProvider.isFreshFix]).
 *
 * Boundary arithmetic is hand-computed against
 * [LocationProvider.LAST_KNOWN_MAX_AGE_MS] (15 minutes).
 */
class LocationProviderTest {

    private val now = 1_000_000_000L

    @Test
    fun `a fix exactly at the age limit is still fresh`() {
        assertThat(
            LocationProvider.isFreshFix(fixTimeMs = now - LocationProvider.LAST_KNOWN_MAX_AGE_MS, nowMs = now)
        ).isTrue()
    }

    @Test
    fun `a fix one millisecond past the limit is stale`() {
        assertThat(
            LocationProvider.isFreshFix(fixTimeMs = now - LocationProvider.LAST_KNOWN_MAX_AGE_MS - 1, nowMs = now)
        ).isFalse()
    }

    @Test
    fun `a just-acquired fix is fresh`() {
        assertThat(LocationProvider.isFreshFix(fixTimeMs = now, nowMs = now)).isTrue()
    }

    @Test
    fun `a future timestamp (clock skew) counts as fresh`() {
        // nowMs - fix is negative, well under the limit — skew must not
        // reject an otherwise good fix.
        assertThat(LocationProvider.isFreshFix(fixTimeMs = now + 5_000, nowMs = now)).isTrue()
    }

    @Test
    fun `a MOCK fix is accepted regardless of age`() {
        // Console-injected demo locations freeze their timestamp at
        // injection time — age must not reject them.
        val ancient = now - LocationProvider.LAST_KNOWN_MAX_AGE_MS - 3_600_000 // 1h past the cap

        assertThat(LocationProvider.acceptCachedFix(isMock = true, fixTimeMs = ancient, nowMs = now)).isTrue()
    }

    @Test
    fun `a non-mock stale fix is still rejected`() {
        val ancient = now - LocationProvider.LAST_KNOWN_MAX_AGE_MS - 3_600_000

        assertThat(LocationProvider.acceptCachedFix(isMock = false, fixTimeMs = ancient, nowMs = now)).isFalse()
    }

    @Test
    fun `a non-mock fresh fix is accepted`() {
        assertThat(LocationProvider.acceptCachedFix(isMock = false, fixTimeMs = now, nowMs = now)).isTrue()
    }
}
