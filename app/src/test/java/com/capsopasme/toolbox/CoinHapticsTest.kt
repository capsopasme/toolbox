package com.capsopasme.toolbox

import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.view.View
import com.capsopasme.toolbox.core.CoinBeat
import com.capsopasme.toolbox.core.CoinToss
import com.capsopasme.toolbox.ui.CoinHaptics
import com.capsopasme.toolbox.ui.Haptics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoinHapticsTest {
    private val app = RuntimeEnvironment.getApplication()
    private val shadow = shadowOf(app.getSystemService(Vibrator::class.java))
    private val beats = CoinToss(fromHeads = true, heads = false, spins = 4, apex = 1.35f).beats()

    private fun make() = CoinHaptics(app, Haptics(View(app)))

    @Test
    fun usesPrimitivesWhenTheMotorOffersThem() {
        shadow.setHasVibrator(true)
        shadow.setSupportedPrimitives(
            listOf(Composition.PRIMITIVE_CLICK, Composition.PRIMITIVE_TICK, Composition.PRIMITIVE_LOW_TICK, Composition.PRIMITIVE_QUICK_RISE),
        )
        val h = make()
        h.play(beats.first { it.kind == CoinBeat.Kind.Land })
        assertEquals(2, shadow.primitiveSegmentsInPrimitiveEffects.size)
        beats.forEach(h::play)
    }

    @Test
    fun fallsBackToShortPulses() {
        shadow.setHasVibrator(true)
        shadow.setHasAmplitudeControl(true)
        shadow.setSupportedPrimitives(emptyList())
        val h = make()
        for (b in beats) {
            h.play(b)
            assertTrue("${b.kind}", shadow.isVibrating)
        }
    }

    @Test
    fun survivesWithoutAnyVibrator() {
        shadow.setHasVibrator(false)
        val h = make()
        beats.forEach(h::play)
    }
}
