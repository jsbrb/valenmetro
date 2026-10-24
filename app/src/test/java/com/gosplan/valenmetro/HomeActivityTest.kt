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
 * Robolectric tests for [HomeActivity], the home menu screen.
 *
 * Covers the contracts the screens depend on:
 * 1. MainActivity (the departure board) is THE launcher activity (the board
 *    is the app's entry point; the menu opens from the MENÚ button).
 * 2. The "departure board" option opens [MainActivity].
 * 3. Every home option is present and enabled.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeActivityTest {

    private val application: Application =
        ApplicationProvider.getApplicationContext()

    @Test
    fun `MainActivity is the launcher activity`() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(application.packageName)

        val resolved = application.packageManager.resolveActivity(intent, PackageManager.MATCH_ALL)

        assertThat(resolved).isNotNull()
        assertThat(resolved!!.activityInfo.name).isEqualTo(MainActivity::class.java.name)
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
    fun `planner option launches TripPlannerActivity`() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { home ->
                home.findViewById<android.widget.TextView>(R.id.optionPlanner).performClick()

                val started = shadowOf(application).nextStartedActivity
                assertThat(started.component?.className)
                    .isEqualTo(TripPlannerActivity::class.java.name)
            }
        }
    }

    @Test
    fun `every home option is enabled`() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { home ->
                for (id in listOf(R.id.optionNearest, R.id.optionBoard, R.id.optionPlanner)) {
                    assertThat(home.findViewById<android.widget.TextView>(id).isEnabled).isTrue()
                }
            }
        }
    }

    @Test
    fun `home renders footer with personal message and exit button`() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { home ->
                val context = ApplicationProvider.getApplicationContext<android.content.Context>()

                val message =
                    home.findViewById<android.widget.TextView>(R.id.homePersonalMessage)
                assertThat(message.text).isEqualTo(context.getString(R.string.personal_message))

                val exit =
                    home.findViewById<android.widget.TextView>(R.id.homeExitButton)
                assertThat(exit.text).isEqualTo(context.getString(R.string.exit_button))
                assertThat(exit.isClickable).isTrue()
            }
        }
    }

    @Test
    fun `home shows the app version under the title`() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            scenario.onActivity { home ->
                val version =
                    home.findViewById<android.widget.TextView>(R.id.homeVersion)
                assertThat(version.text).isEqualTo("v" + BuildConfig.VERSION_NAME)
            }
        }
    }
}
