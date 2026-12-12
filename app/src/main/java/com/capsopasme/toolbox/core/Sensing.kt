package com.capsopasme.toolbox.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 金属探测：看地磁场强度偏离基线多少。用总强度（与手机朝向无关），
 * 先用前几十个读数做基线，之后读数经一阶低通。
 */
class MetalMeter(private val warmup: Int = 12, private val smoothing: Double = 0.35) {
    private var sum = 0.0
    private var seen = 0
    private var smoothed = 0.0

    /** 基线（µT）；还在采样时为 null。 */
    var baseline: Double? = null
        private set

    /** 最新的平滑场强（µT）。 */
    val field: Double get() = smoothed

    /** 相对基线的偏移（µT），带符号；基线未就绪时为 0。 */
    val delta: Double get() = baseline?.let { smoothed - it } ?: 0.0

    fun push(x: Float, y: Float, z: Float) {
        val m = sqrt(x.toDouble() * x + y.toDouble() * y + z.toDouble() * z)
        if (!m.isFinite()) return
        smoothed = if (seen == 0) m else smoothed + smoothing * (m - smoothed)
        seen++
        if (baseline == null) {
            sum += m
            if (seen >= warmup) baseline = sum / seen
        }
    }

    /** 以当前环境重新取基线。 */
    fun rezero() {
        sum = 0.0
        seen = 0
        baseline = null
    }

    companion object {
        /** 灵敏度：偏移超过多少 µT 算“探到了”。 */
        val THRESHOLDS = doubleArrayOf(25.0, 10.0, 4.0) // 低 / 中 / 高
        private const val FULL_SCALE = 400.0

        /** 0..1 的对数刻度读数。 */
        fun strength(delta: Double, threshold: Double): Float =
            (ln(1 + abs(delta) / threshold) / ln(1 + FULL_SCALE / threshold)).coerceIn(0.0, 1.0).toFloat()

        /** 提示节拍间隔（毫秒），越强越急。 */
        fun pulseInterval(strength: Float): Long = (650 - 560 * strength.coerceIn(0f, 1f)).toLong()
    }
}

/** 照度读数的解释。 */
object Illuminance {
    fun describe(lux: Float): String = when {
        lux < 1f -> "几乎全黑"
        lux < 10f -> "很暗，夜间氛围"
        lux < 75f -> "昏暗，适合休息"
        lux < 200f -> "一般室内活动"
        lux < 500f -> "适合阅读书写"
        lux < 1000f -> "明亮，适合精细工作"
        lux < 10_000f -> "很亮，窗边或阴天户外"
        lux < 30_000f -> "户外阴影处"
        else -> "阳光直射"
    }

    /** 对数刻度上的位置：1 lx → 0，10 万 lx → 1。 */
    fun fraction(lux: Float): Float = (log10(maxOf(lux, 1f).toDouble()) / 5.0).coerceIn(0.0, 1.0).toFloat()

    /** 入射式测光的曝光值（ISO 100，校准常数 C = 250）。 */
    fun ev100(lux: Float): Double? = if (lux > 0f) ln(lux / 2.5) / ln(2.0) else null

    fun format(lux: Float): String = when {
        lux < 10f -> Fmt.fixed(lux.toDouble(), 1)
        else -> Fmt.fixed(lux.toDouble(), 0)
    }
}
