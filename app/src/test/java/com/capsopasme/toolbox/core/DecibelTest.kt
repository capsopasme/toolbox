package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class DecibelTest {
    /** IEC 61672 的 A 计权标称值。 */
    private val table = listOf(
        31.5 to -39.4, 63.0 to -26.2, 125.0 to -16.1, 250.0 to -8.6, 500.0 to -3.2,
        1000.0 to 0.0, 2000.0 to 1.2, 4000.0 to 1.0, 8000.0 to -1.1,
    )

    @Test
    fun aWeightingMatchesStandard() {
        for (rate in intArrayOf(48_000, 44_100)) {
            val a = AWeighting(rate)
            for ((f, db) in table) {
                val tol = when {
                    f <= 2000 -> 0.3
                    f <= 4000 -> 0.8
                    else -> 2.2
                }
                assertEquals("$rate Hz=$f", db, a.responseDb(f), tol)
            }
        }
    }

    private fun sine(freq: Double, amp: Double, n: Int, rate: Int = 48_000) =
        FloatArray(n) { (amp * sin(2 * PI * freq * it / rate)).toFloat() }

    private fun run(meter: LevelMeter, signal: FloatArray, offset: Double): SoundLevel? {
        var last: SoundLevel? = null
        var i = 0
        while (i < signal.size) {
            val n = minOf(2048, signal.size - i)
            last = meter.push(signal.copyOfRange(i, i + n), n, offset) ?: last
            i += n
        }
        return last
    }

    @Test
    fun sineLevelIsExact() {
        // CDD：94 dB SPL 的 1 kHz 正弦在未处理录音源上是 -36 dBFS
        val amp = Math.pow(10.0, -36.0 / 20) * sqrt(2.0)
        for (weighted in booleanArrayOf(false, true)) {
            val l = run(LevelMeter(48_000, weighted), sine(1000.0, amp, 96_000), Loudness.OFFSET_UNPROCESSED)!!
            assertEquals(94.0, l.fast, 0.1)
            assertEquals(94.0, l.leq, 0.1)
            assertEquals(94.0, l.max, 0.2)
            assertEquals(94.0, l.min, 0.2)
            assertFalse(l.clipped)
        }
    }

    @Test
    fun weightingCutsLowFrequency() {
        val flat = run(LevelMeter(48_000, false), sine(63.0, 0.1, 96_000), 130.0)!!
        val weighted = run(LevelMeter(48_000, true), sine(63.0, 0.1, 96_000), 130.0)!!
        assertEquals(26.2, flat.leq - weighted.leq, 0.4)
    }

    @Test
    fun warmupClipAndReset() {
        val m = LevelMeter(48_000, false)
        assertNull(m.push(FloatArray(2048) { 0.1f }, 2048, 0.0))
        val loud = run(m, sine(1000.0, 1.0, 48_000), 0.0)!!
        assertTrue(loud.clipped)
        assertEquals(20 * log10(1 / sqrt(2.0)), loud.fast, 0.1)
        m.requestReset()
        val quiet = run(m, sine(1000.0, 0.01, 96_000), 0.0)!!
        assertEquals(-43.0, quiet.fast, 0.2)
        assertFalse(quiet.clipped)
        // 全零也不会算出负无穷
        assertTrue(run(LevelMeter(48_000, true), FloatArray(96_000), 130.0)!!.fast.isFinite())
    }

    @Test
    fun restartKeepsStatisticsAndSettlesAgain() {
        val m = LevelMeter(48_000, false)
        val before = run(m, sine(1000.0, 0.1, 96_000), 0.0)!!
        m.restart()
        assertNull(m.push(FloatArray(2048) { 0.0001f }, 2048, 0.0))
        val after = run(m, sine(1000.0, 0.1, 96_000), 0.0)!!
        assertEquals(before.leq, after.leq, 0.05)
        assertEquals(before.min, after.min, 0.1)
    }

    @Test
    fun restartForgetsAnOldClipWarning() {
        val meter = LevelMeter(48_000, weighted = false)
        val loud = FloatArray(48_000) { if (it % 2 == 0) 1f else -1f }
        assertTrue(meter.push(loud, loud.size, 100.0)!!.clipped)
        meter.restart()
        val quiet = FloatArray(30_000) { 0.001f }
        assertFalse(meter.push(quiet, quiet.size, 100.0)!!.clipped)
    }
}
