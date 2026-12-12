package com.capsopasme.toolbox.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class SoundTest {
    private fun rms(p: StereoPcm): Double = sqrt(p.samples.sumOf { (it / 32767.0) * (it / 32767.0) } / p.samples.size)

    @Test
    fun rainIsSeamlessAndUnclipped() {
        for (kind in RainKind.entries) {
            val p = RainSynth.loop(kind, seconds = 4, sampleRate = 24_000)
            assertEquals(4 * 24_000, p.frames)
            val peak = p.samples.maxOf { abs(it.toInt()) }
            assertTrue("$kind peak=$peak", peak in 2000..32000)
            assertTrue("$kind rms=${rms(p)}", rms(p) in 0.04..0.25)

            // 接缝处的跳变不应明显大于段内相邻样本的跳变
            for (ch in 0..1) {
                val steps = IntArray(p.frames - 1) { abs(p.samples[2 * (it + 1) + ch] - p.samples[2 * it + ch]) }
                steps.sort()
                val typicalMax = steps[(steps.size * 0.999).toInt()]
                val seam = abs(p.samples[ch] - p.samples[2 * (p.frames - 1) + ch])
                assertTrue("$kind 接缝 $seam > $typicalMax", seam <= typicalMax)
            }
            // 直流分量可以忽略
            val mean = p.samples.sumOf { it.toLong() }.toDouble() / p.samples.size / 32767
            assertTrue("$kind dc=$mean", abs(mean) < 0.01)
        }
    }

    @Test
    fun rainKindsDifferAndAreDeterministic() {
        val a = RainSynth.loop(RainKind.Rain, seconds = 1, sampleRate = 16_000)
        val b = RainSynth.loop(RainKind.Rain, seconds = 1, sampleRate = 16_000)
        assertArrayEquals(a.samples, b.samples)
        val drizzle = RainSynth.loop(RainKind.Drizzle, seconds = 1, sampleRate = 16_000)
        val storm = RainSynth.loop(RainKind.Storm, seconds = 1, sampleRate = 16_000)
        assertTrue(rms(storm) > rms(drizzle) * 1.5)
    }

    @Test
    fun cleaningTonesAreBoundedAndFinite() {
        for (mode in CleanMode.entries) {
            val t = SpeakerClean.tone(mode)
            assertTrue(t.loops in 1..100)
            assertTrue("$mode ${t.totalMillis}", t.totalMillis in 27_000..33_000)
            val peak = t.samples.maxOf { abs(it.toInt()) }
            assertTrue(peak <= (SpeakerClean.PEAK * 32767).toInt())
            assertTrue(peak > 20_000)
            // 周期首尾归零，循环处不会爆音
            assertEquals(0, t.samples.first().toInt())
            assertTrue(abs(t.samples.last().toInt()) < 200)
        }
    }
}
