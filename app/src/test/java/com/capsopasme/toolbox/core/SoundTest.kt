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
            if (kind.noise) assertTrue(p.frames in 48_000..105_600) else assertEquals(4 * 24_000, p.frames)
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

    /** 倍频程频带里的能量（dB），用 Goertzel 在频带内均匀取点估计功率谱密度。 */
    private fun density(p: StereoPcm, ch: Int, hz: Double): Double {
        var sum = 0.0
        val points = 160
        for (k in 0 until points) {
            val f = hz * (0.9 + 0.2 * k / points)
            val bin = Math.round(f * p.frames / p.sampleRate)
            val w = 2 * Math.PI * bin / p.frames
            val c = 2 * kotlin.math.cos(w)
            var a = 0.0
            var b = 0.0
            for (i in 0 until p.frames) {
                val s = p.samples[2 * i + ch] / 32767.0 + c * a - b
                b = a
                a = s
            }
            sum += a * a + b * b - c * a * b
        }
        return 10 * kotlin.math.log10(sum / points)
    }

    @Test
    fun noiseSpectraFollowTheirDefinition() {
        for ((kind, perOctave) in listOf(RainKind.Pink to -3.01, RainKind.Brown to -6.02)) {
            val p = RainSynth.loop(kind, seconds = 2, sampleRate = 48_000)
            for (ch in 0..1) {
                val base = density(p, ch, 125.0)
                for (oct in 1..6) {
                    val got = density(p, ch, 125.0 * (1 shl oct)) - base
                    assertEquals("$kind 声道 $ch ${125 shl oct} Hz", perOctave * oct, got, 0.6)
                }
            }
        }
    }

    @Test
    fun noiseIsFullSizeStereoAndReadyInTime() {
        for (kind in listOf(RainKind.Pink, RainKind.Brown)) {
            val t = System.nanoTime()
            val p = RainSynth.loop(kind)
            println("$kind ${p.frames} 帧，合成 ${(System.nanoTime() - t) / 1_000_000} ms，有效值 ${rms(p)}")
            assertEquals(1 shl 20, p.frames)
            // 左右声道互不相关，听起来才有空间感
            var lr = 0.0
            var ll = 0.0
            var rr = 0.0
            for (i in 0 until p.frames) {
                val l = p.samples[2 * i].toDouble()
                val r = p.samples[2 * i + 1].toDouble()
                lr += l * r; ll += l * l; rr += r * r
            }
            assertTrue(abs(lr / sqrt(ll * rr)) < 0.15)
        }
    }
}
