package com.gosplan.valenmetro

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Robolectric tests for [HomeActivity], the app's launcher screen.
 *
 * Covers the two contracts later phases depend on:
 * 1. HomeActivity is THE launcher activity (the manifest change that made the
 *    home menu the app's entry point).
 * 2. The "departure board" option opens [MainActivity].
 * 3. Features not yet delivered (nearest station, trip planner) are present
 *    but disabled — the menu ships coherent on every intermediate release.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeActivityTest {

    private val application: Application =
        ApplicationProvider.getApplicationContext()

    @Test
    fun `HomeActivity is the launcher activity`() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(application.packageName)

        val resolved = application.packageManager.resolveActivity(intent, PackageManager.MATCH_ALL)

        assertThat(resolved).isNotNull()
        assertThat(resolved!!.activityInfo.name).isEqualTo(HomeActivity::class.java.name)
    }

    @Test
    fun `board option launches MainActivity`() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { home ->
                home.findViewById<android.widget.TextView>(R.id.optionBoard).performClick()

                val started = shadowOf(application).nextStartedActivity
                assertThat(started.component?.className)
                    .isEqualTo(MainActivity::class.java.name)
            }
        }
    }

    @Test
    fun `nearest option launches NearestStationActivity`() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { home ->
                home.findViewById<android.widget.TextView>(R.id.optionNearest).performClick()

                val started = shadowOf(application).nextStartedActivity
                assertThat(started.component?.className)
                    .isEqualTo(NearestStationActivity::class.java.name)
            }
        }
    }

    @Test
    fun `unreleased planner option is rendered disabled`() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { home ->
                val planner =
                    home.findViewById<android.widget.TextView>(R.id.optionPlanner)

                assertThat(planner.isEnabled).isFalse()

                // Clicking a disabled control must not start anything.
                planner.performClick()
                assertThat(shadowOf(application).nextStartedActivity).isNull()
            }
        }
    }
}
