package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SensingTest {
    @Test
    fun baselineThenDelta() {
        val m = MetalMeter(warmup = 4, smoothing = 1.0)
        repeat(3) { m.push(30f, 0f, 40f) }
        assertNull(m.baseline)
        assertEquals(0.0, m.delta, 0.0)
        m.push(0f, 50f, 0f)
        assertEquals(50.0, m.baseline!!, 1e-6)
        m.push(60f, 80f, 0f)
        assertEquals(50.0, m.delta, 1e-6)
        m.rezero()
        assertNull(m.baseline)
        repeat(4) { m.push(60f, 80f, 0f) }
        assertEquals(100.0, m.baseline!!, 1e-6)
    }

    @Test
    fun ignoresGarbage() {
        val m = MetalMeter(warmup = 1)
        m.push(Float.NaN, 0f, 0f)
        assertNull(m.baseline)
        m.push(0f, 0f, 45f)
        assertNotNull(m.baseline)
    }

    @Test
    fun strengthIsMonotonicAndBounded() {
        var last = -1f
        for (d in listOf(0.0, 1.0, 5.0, 20.0, 100.0, 400.0, 5000.0)) {
            val s = MetalMeter.strength(d, 10.0)
            assertTrue(s in 0f..1f && s >= last)
            last = s
        }
        assertTrue(MetalMeter.pulseInterval(1f) < MetalMeter.pulseInterval(0.2f))
        assertTrue(MetalMeter.pulseInterval(1f) >= 80)
    }

    @Test
    fun illuminance() {
        assertEquals(0f, Illuminance.fraction(0f), 0f)
        assertEquals(1f, Illuminance.fraction(1_000_000f), 0f)
        assertEquals(0.0, Illuminance.ev100(2.5f)!!, 1e-9)
        assertEquals(10.0, Illuminance.ev100(2560f)!!, 1e-9)
        assertNull(Illuminance.ev100(0f))
        assertEquals("3.2", Illuminance.format(3.24f))
        assertEquals("320", Illuminance.format(320.4f))
        assertTrue(Illuminance.describe(300f).isNotEmpty())
    }
}
