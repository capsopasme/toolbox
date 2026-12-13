package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.sin
import kotlin.random.Random

class PitchTest {
    private fun tone(freq: Double, rate: Int = 48_000, amp: Double = 0.3, harmonics: DoubleArray = doubleArrayOf(1.0), noise: Double = 0.0): FloatArray {
        val rnd = Random(7)
        return FloatArray(4096) { i ->
            var v = 0.0
            for ((h, a) in harmonics.withIndex()) v += a * sin(2 * PI * freq * (h + 1) * i / rate + h * 0.7)
            (amp * v + noise * (rnd.nextDouble() * 2 - 1)).toFloat()
        }
    }

    private fun cents(a: Double, b: Double) = 1200 * log2(a / b)

    @Test
    fun pureTonesWithinOneCent() {
        for (rate in intArrayOf(48_000, 44_100)) {
            val d = PitchDetector(rate)
            for (midi in 28..96) {
                for (off in doubleArrayOf(-0.31, 0.0, 0.27)) {
                    val f = 440.0 * Math.pow(2.0, (midi + off - 69) / 12)
                    val r = d.detect(tone(f, rate))
                    assertNotNull("$rate midi=$midi", r)
                    assertTrue("$rate f=$f got=${r!!.freq}", abs(cents(r.freq, f)) < 1.5)
                }
            }
        }
    }

    @Test
    fun richTonesKeepTheFundamental() {
        val d = PitchDetector(48_000)
        // 弦乐常见：二、三次泛音比基频还强
        for (f in doubleArrayOf(41.2, 55.0, 82.41, 110.0, 146.83, 196.0, 246.94, 329.63, 659.26)) {
            val r = d.detect(tone(f, amp = 0.15, harmonics = doubleArrayOf(0.6, 1.0, 0.8, 0.4, 0.2), noise = 0.005))
            assertNotNull("f=$f", r)
            assertTrue("f=$f got=${r!!.freq}", abs(cents(r.freq, f)) < 3.0)
        }
    }

    @Test
    fun quietToneStillDetected() {
        val r = PitchDetector(48_000).detect(tone(220.0, amp = 0.0008))
        assertNotNull(r)
        assertTrue(abs(cents(r!!.freq, 220.0)) < 1.0)
    }

    @Test
    fun silenceAndNoiseGiveNothing() {
        val d = PitchDetector(48_000)
        assertNull(d.detect(FloatArray(4096)))
        val rnd = Random(3)
        repeat(50) {
            assertNull(d.detect(FloatArray(4096) { (rnd.nextFloat() - 0.5f) * 0.4f }))
        }
        assertNull(d.detect(FloatArray(100)))
    }

    @Test
    fun noteMatching() {
        val a = Notes.match(440.0)
        assertEquals("A", a.name)
        assertEquals(4, a.octave)
        assertEquals(0.0, a.cents, 1e-9)
        assertEquals("C4", Notes.label(60))
        assertEquals(261.6256, Notes.frequency(60), 1e-3)
        assertEquals(432.0, Notes.frequency(69, 432), 1e-9)
        val sharp = Notes.match(445.0)
        assertEquals(19.56, sharp.cents, 0.01)
        // 吉他模式：偏低很多的 E2 仍然指向六弦
        val e = Notes.match(78.0, 440, Instrument.Guitar)
        assertEquals(40, e.midi)
        assertTrue(e.cents < -90)
        assertEquals(listOf("E2", "A2", "D3", "G3", "B3", "E4"), Instrument.Guitar.strings.map { Notes.label(it) })
        assertEquals(listOf("G4", "C4", "E4", "A4"), Instrument.Ukulele.strings.map { Notes.label(it) })
        assertEquals(listOf("G3", "D4", "A4", "E5"), Instrument.Violin.strings.map { Notes.label(it) })
        assertEquals(listOf("E1", "A1", "D2", "G2"), Instrument.Bass.strings.map { Notes.label(it) })
    }

    @Test
    fun smoothingIgnoresGlitchesAndFollowsNewNotes() {
        val s = PitchSmoother()
        assertNull(s.push(null, 0))
        assertEquals(110.0, s.push(110.0, 100)!!, 1e-9)
        assertEquals(110.0, s.push(110.1, 200)!!, 0.2)
        // 偶发的倍频误判不影响显示
        assertEquals(110.0, s.push(220.0, 300)!!, 0.2)
        assertEquals(110.0, s.push(110.0, 400)!!, 0.2)
        // 连续两帧都是新音高：马上切换
        s.push(146.8, 500)
        assertEquals(146.8, s.push(146.9, 600)!!, 0.2)
        // 停声后先保留，过一会儿清掉
        assertEquals(146.8, s.push(null, 1500)!!, 0.2)
        assertNull(s.push(null, 2200))
        // 很久以后重新发声，不被旧读数拖住
        assertEquals(329.6, s.push(329.6, 9000)!!, 1e-9)
    }
}
