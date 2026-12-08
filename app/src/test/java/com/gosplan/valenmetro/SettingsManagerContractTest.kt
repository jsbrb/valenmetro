package com.gosplan.valenmetro

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Freezes the SharedPreferences persistence contract.
 *
 * These string values are the on-device storage keys of every existing
 * installation (selected station, theme, language, favorites). They are
 * deliberately legacy-named (`metro_torrent_*`) and MUST NOT be renamed —
 * doing so would silently wipe user settings on app update. If this test
 * ever fails, restore the old value; do not update the expectation.
 */
class SettingsManagerContractTest {

    @Test
    fun `prefs file name is frozen to the legacy value`() {
        assertThat(SettingsManager.PREFS_NAME).isEqualTo("metro_torrent_prefs")
    }

    @Test
    fun `station selection keys are frozen`() {
        assertThat(SettingsManager.PREF_STOP_ID).isEqualTo("selected_stop_id")
        assertThat(SettingsManager.PREF_STOP_NAME).isEqualTo("selected_stop_name")
    }
}
