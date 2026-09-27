package com.gosplan.valenmetro

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric smoke tests for [TripPlannerActivity]: the screen launches,
 * renders its selection prompts, and the plan button surfaces the
 * missing-selection state instead of crashing.
 *
 * The planning engine itself is covered by routing/ tests; the geocoder
 * path needs a device (network service) and stays to instrumented testing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TripPlannerActivityTest {

    @Test
    fun `activity launches and renders selection prompts`() {
        ActivityScenario.launch(TripPlannerActivity::class.java).use { scenario ->
            scenario.onActivity { planner ->
                val origin =
                    planner.findViewById<android.widget.TextView>(R.id.plannerOriginValue)
                val destination =
                    planner.findViewById<android.widget.TextView>(R.id.plannerDestinationValue)

                assertThat(origin.text.toString()).isNotEmpty()
                assertThat(destination.text.toString()).isNotEmpty()
                assertThat(
                    planner.findViewById<android.widget.TextView>(R.id.plannerTitle).text
                ).isEqualTo(
                    ApplicationProvider.getApplicationContext<android.content.Context>()
                        .getString(R.string.planner_title)
                )
            }
        }
    }

    @Test
    fun `plan without selections shows missing-selection status`() {
        ActivityScenario.launch(TripPlannerActivity::class.java).use { scenario ->
            scenario.onActivity { planner ->
                val status =
                    planner.findViewById<android.widget.TextView>(R.id.plannerStatus)
                assertThat(status.visibility).isEqualTo(android.view.View.GONE)

                planner.findViewById<android.widget.TextView>(R.id.plannerPlanButton)
                    .performClick()

                assertThat(status.visibility).isEqualTo(android.view.View.VISIBLE)
                assertThat(status.text).isEqualTo(
                    ApplicationProvider.getApplicationContext<android.content.Context>()
                        .getString(R.string.planner_missing_selection)
                )
            }
        }
    }
}
