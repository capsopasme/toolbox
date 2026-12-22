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

/** 一下触感：什么时候（秒）、哪一种、多强（0..1）。 */
class CoinBeat(val time: Float, val kind: Kind, val strength: Float) {
    enum class Kind { Flick, Air, Land, Bounce, Rattle, Rest }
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
            orient(out, swing(s).toFloat(), -tilt, 0f, heads)
            val hop = s / HOP
            out.z = touch(out) + if (hop < 1f) 0.13f * 4 * hop * (1 - hop) else 0f
            out.x = 0f
            out.y = 0f
        }
    }

    /**
     * 这一抛该有的触感，按时间排好。不是另编的节奏，全部从上面的运动里取：
     * 弹出 → 空中每翻半圈一丝轻颤（离手近时明显，最高处几乎没有）→ 落桌 → 弹起再落 → 币沿越来越急、越来越轻的碎响 → 放平。
     */
    fun beats(): List<CoinBeat> {
        val out = ArrayList<CoinBeat>()
        out += CoinBeat(0f, CoinBeat.Kind.Flick, 0.8f)

        var half = 1
        var s = 0f
        while (s < 1f) {
            s += 0.002f
            if (turn * spin(s) < half * PI) continue
            half++
            val low = abs(2 * s - 1)                                // 0 = 最高点，1 = 桌面
            val t = s * FLIGHT
            if (t > 0.05f && t < FLIGHT - 0.05f) out += CoinBeat(t, CoinBeat.Kind.Air, 0.10f + 0.22f * low * low)
        }

        out += CoinBeat(FLIGHT, CoinBeat.Kind.Land, 1f)
        val hop = FLIGHT + SETTLE * HOP
        out += CoinBeat(hop, CoinBeat.Kind.Bounce, 0.55f)

        // 晃动时着地点沿币沿滚动，每走过一段碰一下桌面
        var step = Math.floor(swing(HOP) / RATTLE_STEP).toInt() + 1
        var last = hop
        s = HOP
        while (s < 0.97f) {
            s += 0.002f
            if (swing(s) < step * RATTLE_STEP) continue
            step++
            val t = FLIGHT + SETTLE * s
            if (t - last < MIN_GAP) continue                        // 再密马达就糊成一片了
            last = t
            out += CoinBeat(t, CoinBeat.Kind.Rattle, 0.08f + 0.42f * (1 - s) / (1 - HOP))
        }
        out += CoinBeat(TOTAL, CoinBeat.Kind.Rest, 0.12f)
        return out
    }

    private fun swing(s: Float): Double = 2 * PI * (1.1 * s + 1.5 * s * s)

    companion object {
        private const val RATTLE_STEP = PI / 2
        const val MIN_GAP = 0.034f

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
