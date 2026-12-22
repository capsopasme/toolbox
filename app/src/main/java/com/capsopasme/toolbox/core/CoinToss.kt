package com.capsopasme.toolbox.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 硬币某一刻的位置与朝向。坐标 z 向上、桌面 z = 0，硬币半径为 1；三个轴是硬币自身 x、y 和正面法线。 */
class CoinPose {
    var x = 0f
    var y = 0f
    var z = CoinToss.HALF
    val u = floatArrayOf(1f, 0f, 0f)
    val v = floatArrayOf(0f, 1f, 0f)
    val n = floatArrayOf(0f, 0f, 1f)
}

/**
 * 一次抛掷的全过程，只由时间决定（结果在抛出前就由 SecureRandom 定好）：
 * 腾空是自由落体加匀速翻转；落地时还斜着一点，弹一下，再像真硬币那样边晃边越转越快，直到放平。
 */
class CoinToss(private val fromHeads: Boolean, val heads: Boolean, spins: Int, private val apex: Float) {
    private val turn = (2 * PI * spins + (if (fromHeads != heads) PI else 0.0) - LAND_TILT).toFloat()

    fun pose(seconds: Float, out: CoinPose) {
        if (seconds >= TOTAL) {
            rest(heads, out)
            return
        }
        if (seconds < FLIGHT) {
            val s = (seconds / FLIGHT).coerceAtLeast(0f)
            val arch = sin(PI * s).toFloat()
            orient(out, 0f, turn * spin(s), 0.30f * arch * (1 - s), fromHeads)
            // 桌面在下面托着：刚抛起和将落地时，币沿不会插进桌子
            val fall = HALF + 4 * apex * s * (1 - s)
            val touch = touch(out)
            val soft = 0.30f * arch
            val d = fall - touch
            out.z = touch + 0.5f * (d + sqrt(d * d + soft * soft))
            out.x = 0.10f * arch * (1 - 2 * s)
            out.y = 0.12f * arch
        } else {
            val s = (seconds - FLIGHT) / SETTLE
            val tilt = LAND_TILT * (1 - s).pow(1.6f)
            val swing = (2 * PI * (1.1 * s + 1.5 * s * s)).toFloat()
            orient(out, swing, -tilt, 0f, heads)
            val hop = s / HOP
            out.z = touch(out) + if (hop < 1f) 0.13f * 4 * hop * (1 - hop) else 0f
            out.x = 0f
            out.y = 0f
        }
    }

    companion object {
        /** 半厚，与 res/raw/coin.agsl 里的 H 一致。 */
        const val HALF = 0.085f
        const val FLIGHT = 1.02f
        const val SETTLE = 0.72f
        const val TOTAL = FLIGHT + SETTLE
        /** 弹起那一下占收尾阶段的比例。 */
        const val HOP = 0.34f
        private const val LAND_TILT = 0.36f

        /** 翻转进度：起手和落地前各有一小段加减速，中间匀速。 */
        private fun spin(s: Float): Float {
            val e = 0.18f
            val span = 1 - e
            return when {
                s < e -> s * s / (2 * e) / span
                s > 1 - e -> 1 - (1 - s) * (1 - s) / (2 * e) / span
                else -> (s - e / 2) / span
            }
        }

        fun rest(heads: Boolean, out: CoinPose) {
            orient(out, 0f, 0f, 0f, heads)
            out.x = 0f
            out.y = 0f
            out.z = HALF
        }

        /** 刚好碰到桌面时币心的高度。 */
        fun touch(p: CoinPose): Float = sqrt((1 - p.n[2] * p.n[2]).coerceAtLeast(0f)) + HALF * abs(p.n[2])

        /** 先摆成正面或反面朝上，再绕方位角 [azimuth] 的水平轴转 [angle]，最后绕竖直轴转 [yaw]。 */
        private fun orient(out: CoinPose, azimuth: Float, angle: Float, yaw: Float, heads: Boolean) {
            val ax = cos(azimuth)
            val ay = sin(azimuth)
            val c = cos(angle)
            val s = sin(angle)
            val k = 1 - c
            val flip = if (heads) 1f else -1f
            val cy = cos(yaw)
            val sy = sin(yaw)
            fun put(to: FloatArray, x: Float, y: Float, z: Float) {
                to[0] = x * cy - y * sy
                to[1] = x * sy + y * cy
                to[2] = z
            }
            put(out.u, c + ax * ax * k, ax * ay * k, -ay * s)
            put(out.v, ax * ay * k * flip, (c + ay * ay * k) * flip, ax * s * flip)
            put(out.n, ay * s * flip, -ax * s * flip, c * flip)
        }
    }
}
