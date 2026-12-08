package com.gosplan.valenmetro

import android.os.Looper
import android.view.View
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.routing.LineDestination
import com.gosplan.valenmetro.routing.LineInfo
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Regression tests for [LinesActivity] catalog loading.
 *
 * Locks the graceful-degradation fix: previously a catalog build failure
 * escaped the lifecycleScope coroutine and crashed the app; now it renders
 * the error state. The success path must remain exactly as before:
 * spinner gone, list populated, error hidden.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LinesActivityTest {

    @After
    fun tearDown() {
        LinesActivity.catalogOverride = null
    }

    /**
     * Drains the main looper until [condition] or timeout. The catalog block
     * runs on Dispatchers.IO (a real background thread), so one idle() pass
     * may race the coroutine completion.
     */
    private fun settleUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20)
        }
    }

    @Test
    fun `catalog failure shows the error state instead of crashing`() {
        LinesActivity.catalogOverride = { throw IllegalStateException("feed broken") }

        // setup() must not blow up: the exception is caught by the activity.
        val controller = Robolectric.buildActivity(LinesActivity::class.java).setup()
        val activity = controller.get()
        settleUntil {
            activity.findViewById<TextView>(R.id.linesError).visibility == View.VISIBLE
        }

        assertThat(activity.findViewById<TextView>(R.id.linesError).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(activity.findViewById<ProgressBar>(R.id.linesLoading).visibility)
            .isEqualTo(View.GONE)
        assertThat(activity.findViewById<ListView>(R.id.linesList).adapter).isNull()
    }

    @Test
    fun `catalog success renders the list and keeps the error hidden`() {
        LinesActivity.catalogOverride = {
            listOf(
                LineInfo(
                    number = "1",
                    colors = listOf("E3AD43"),
                    destinations = listOf(LineDestination(headsign = "Betera", stops = emptyList()))
                )
            )
        }

        val controller = Robolectric.buildActivity(LinesActivity::class.java).setup()
        val activity = controller.get()
        settleUntil {
            activity.findViewById<ListView>(R.id.linesList).adapter != null
        }

        assertThat(activity.findViewById<TextView>(R.id.linesError).visibility)
            .isEqualTo(View.GONE)
        val list = activity.findViewById<ListView>(R.id.linesList)
        assertThat(list.adapter).isNotNull()
        assertThat(list.adapter.count).isEqualTo(1)
        assertThat(list.adapter.getItem(0)).isEqualTo(
            LinesActivityTestHelper.lineOne
        )
    }
}

/** Shared fixture so the success assertion compares by value, not identity. */
private object LinesActivityTestHelper {
    val lineOne = LineInfo(
        number = "1",
        colors = listOf("E3AD43"),
        destinations = listOf(LineDestination(headsign = "Betera", stops = emptyList()))
    )
}
