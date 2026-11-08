package com.gosplan.valenmetro.ui

import android.content.Context
import android.text.TextUtils.TruncateAt
import android.view.LayoutInflater
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.gosplan.valenmetro.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pins the departure board marquee contract: train-row destinations scroll
 * horizontally (forever) in both orientations instead of truncating with an
 * ellipsis — like real station departure boards.
 *
 * The per-row `isSelected = true` that arms the marquee lives in
 * MainActivity.createTrainRow and is verified visually on the emulator with a
 * forced overflow (font_scale 2.0): a selected state cannot be expressed as
 * an XML attribute, and a full MainActivity launch would be a disproportionate
 * test.
 *
 * Note: destinations in the Metrovalencia network are short stop names, so
 * nothing scrolls at default font scale on most stations — the marquee only
 * runs when the text actually overflows (e.g. large accessibility font
 * scales). That overflow demo is part of the emulator verification, not a
 * unit test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoardMarqueeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `train row destination uses marquee in portrait`() {
        val destination = inflateTrainRowDestination()
        assertThat(destination.ellipsize).isEqualTo(TruncateAt.MARQUEE)
        assertThat(destination.marqueeRepeatLimit).isEqualTo(-1) // marquee_forever
    }

    @Test
    @Config(qualifiers = "land")
    fun `train row destination uses marquee in landscape`() {
        val destination = inflateTrainRowDestination()
        assertThat(destination.ellipsize).isEqualTo(TruncateAt.MARQUEE)
        assertThat(destination.marqueeRepeatLimit).isEqualTo(-1) // marquee_forever
    }

    /** Inflates item_train.xml and returns the destination TextView. */
    private fun inflateTrainRowDestination(): TextView {
        context.setTheme(R.style.Theme_MetroTorrent)
        val row = LayoutInflater.from(context).inflate(R.layout.item_train, null)
        return row.findViewById(R.id.destination)
    }
}
