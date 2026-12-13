package com.capsopasme.toolbox.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

/** 二阶 IIR 节（直接 II 型转置）。 */
internal class Biquad(
    private val b0: Double,
    private val b1: Double,
    private val b2: Double,
    private val a1: Double,
    private val a2: Double,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    /** 在角频率 [w]（弧度/采样）处的幅度响应。 */
    fun gain(w: Double): Double {
        val c1 = cos(w)
        val s1 = sin(w)
        val c2 = cos(2 * w)
        val s2 = sin(2 * w)
        val num = hypot(b0 + b1 * c1 + b2 * c2, b1 * s1 + b2 * s2)
        val den = hypot(1 + a1 * c1 + a2 * c2, a1 * s1 + a2 * s2)
        return num / den
    }

    companion object {
        /** 模拟原型 (n2 s² + n1 s + n0)/(d2 s² + d1 s + d0) 经双线性变换。 */
        fun bilinear(n2: Double, n1: Double, n0: Double, d2: Double, d1: Double, d0: Double, fs: Int): Biquad {
            val k = 2.0 * fs
            val a0 = d2 * k * k + d1 * k + d0
            return Biquad(
                (n2 * k * k + n1 * k + n0) / a0,
                (2 * n0 - 2 * n2 * k * k) / a0,
                (n2 * k * k - n1 * k + n0) / a0,
                (2 * d0 - 2 * d2 * k * k) / a0,
                (d2 * k * k - d1 * k + d0) / a0,
            )
        }
    }
}

/** IEC 61672 的 A 计权滤波器（按 1 kHz = 0 dB 归一）。 */
class AWeighting(private val sampleRate: Int) {
    private val sections: List<Biquad>
    private val norm: Double

    init {
        val w1 = 2 * Math.PI * 20.598997
        val w2 = 2 * Math.PI * 107.65265
        val w3 = 2 * Math.PI * 737.86223
        val w4 = 2 * Math.PI * 12194.217
        sections = listOf(
            Biquad.bilinear(1.0, 0.0, 0.0, 1.0, 2 * w1, w1 * w1, sampleRate),
            Biquad.bilinear(1.0, 0.0, 0.0, 1.0, w2 + w3, w2 * w3, sampleRate),
            Biquad.bilinear(0.0, 0.0, w4 * w4, 1.0, 2 * w4, w4 * w4, sampleRate),
        )
        norm = 1.0 / rawGain(1000.0)
    }

    private fun rawGain(freq: Double): Double {
        val w = 2 * Math.PI * freq / sampleRate
        return sections.fold(1.0) { g, s -> g * s.gain(w) }
    }

    /** 某频率处的计权值（dB），供测试核对。 */
    fun responseDb(freq: Double): Double = 20 * log10(rawGain(freq) * norm)

    fun process(x: Double): Double {
        var y = x
        for (s in sections) y = s.process(y)
        return y * norm
    }
}

/** 当前读数（单位 dB，已含校准偏移）。 */
data class SoundLevel(
    val fast: Double,
    val min: Double,
    val max: Double,
    val leq: Double,
    val clipped: Boolean,
)

/**
 * 声级计：逐采样做计权、Fast（125 ms）时间平滑和等效连续声级 Leq 累积。
 * [offset] 把数字满刻度换算到声压级：dB SPL ≈ dBFS + offset。
 * 不分配内存、不保存任何音频。
 */
class LevelMeter(private val sampleRate: Int, val weighted: Boolean) {
    private val filter = if (weighted) AWeighting(sampleRate) else null
    private val alpha = 1 - exp(-1.0 / (0.125 * sampleRate))
    private var fastPower = 0.0
    private var sum = 0.0
    private var count = 0L
    private var seen = 0L
    private var minDb = Double.POSITIVE_INFINITY
    private var maxDb = Double.NEGATIVE_INFINITY
    private var clipHold = 0L

    /** 前半秒只让滤波器和平滑器稳定下来，不计入统计。 */
    private val warmup = sampleRate / 2L

    @Volatile
    private var resetRequested = false

    /** 重新开始采集前调用（此时没有处理线程在跑）：滤波器重新稳定，已有统计保留。 */
    fun restart() {
        seen = 0
        fastPower = 0.0
        clipHold = 0        // 暂停前的削顶提示不带到下一次
    }

    /** 界面线程调用；下一块数据到达时由处理线程清零统计，避免两个线程同时改数。 */
    fun requestReset() {
        resetRequested = true
    }

    /** 处理一块 -1..1 的采样；稳定之前返回 null。 */
    fun push(samples: FloatArray, length: Int, offset: Double): SoundLevel? {
        val len = length.coerceIn(0, samples.size)
        if (resetRequested) {
            resetRequested = false
            sum = 0.0
            count = 0
            minDb = Double.POSITIVE_INFINITY
            maxDb = Double.NEGATIVE_INFINITY
        }
        for (i in 0 until len) {
            val raw = samples[i].toDouble()
            if (abs(raw) >= 0.999) clipHold = sampleRate.toLong()
            else if (clipHold > 0) clipHold--
            val v = filter?.process(raw) ?: raw
            val p = v * v
            fastPower += alpha * (p - fastPower)
            seen++
            if (seen > warmup) {
                sum += p
                count++
            }
        }
        if (count == 0L || seen <= warmup) return null
        val fast = db(fastPower)
        if (fast < minDb) minDb = fast
        if (fast > maxDb) maxDb = fast
        return SoundLevel(fast + offset, minDb + offset, maxDb + offset, db(sum / count) + offset, clipHold > 0)
    }

    private fun db(power: Double): Double = 10 * log10(power.coerceAtLeast(1e-13))
}

object Loudness {
    /** 安卓兼容性定义给出的两种录音源灵敏度换算值（dB SPL − dBFS）。 */
    const val OFFSET_UNPROCESSED = 130.0      // 94 dB SPL → -36 dBFS
    const val OFFSET_RECOGNITION = 112.0      // 90 dB SPL → RMS 2500（约 -22 dBFS）

    fun describe(db: Double): String = when {
        db < 30 -> "极安静"
        db < 40 -> "很安静，像深夜的卧室"
        db < 50 -> "安静，像图书馆"
        db < 60 -> "一般室内环境"
        db < 70 -> "正常交谈"
        db < 80 -> "比较吵，像热闹的餐厅"
        db < 85 -> "很吵，像繁忙的马路"
        db < 100 -> "长时间暴露会损伤听力"
        else -> "极响，请尽快远离"
    }
}
