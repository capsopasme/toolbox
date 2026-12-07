package com.capsopasme.toolbox.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 水平仪 / 指南针的纯数学部分（不依赖 Android）。 */
object Motion {
    fun normalize360(d: Float): Float {
        var x = d % 360f
        if (x < 0f) x += 360f
        return x
    }

    /** 从 [from] 转到 [to] 的最短有符号角差，范围 (-180, 180]。 */
    fun wrapDiff(to: Float, from: Float): Float {
        var d = (to - from) % 360f
        if (d > 180f) d -= 360f
        if (d <= -180f) d += 360f
        return d
    }

    /** 手机是否“平放”：带滞回，避免在临界角抖动。比值 = |az| / |g|。 */
    fun isFlat(prevFlat: Boolean, ax: Float, ay: Float, az: Float): Boolean {
        val g = sqrt(ax * ax + ay * ay + az * az)
        if (g < 1e-3f) return prevFlat
        val c = abs(az) / g
        return if (prevFlat) c > 0.82f else c > 0.94f
    }

    /** 平放时的两个倾角（度）：X 向右为正的横滚，Y 向上为正的俯仰。 */
    fun flatRoll(ax: Float, az: Float): Float = Math.toDegrees(atan2(ax, abs(az)).toDouble()).toFloat()
    fun flatPitch(ay: Float, az: Float): Float = Math.toDegrees(atan2(ay, abs(az)).toDouble()).toFloat()

    /** 竖立时：地平线相对屏幕的转角（度）。 */
    fun horizonAngle(ax: Float, ay: Float): Float = Math.toDegrees(atan2(ax, ay).toDouble()).toFloat()

    /** 与最近的 90° 倍数之间的误差，范围 [-45, 45]。 */
    fun nearestRightAngleError(deg: Float): Float = deg - 90f * (deg / 90f).roundToInt()

    /** 朝向：平放用机顶方向，竖立用后摄方向。[r] 是 9 元旋转矩阵（设备→世界）。 */
    fun heading(r: FloatArray, useTop: Boolean): Float {
        val deg = if (useTop) {
            Math.toDegrees(atan2(r[1], r[4]).toDouble())
        } else {
            Math.toDegrees(atan2(-r[2], -r[5]).toDouble())
        }.toFloat()
        return normalize360(deg)
    }

    /** 带滞回的“平放”判断，用于指南针：|R[8]| 越大越平。 */
    fun compassFlat(prevFlat: Boolean, r8: Float): Boolean = if (prevFlat) abs(r8) > 0.6f else abs(r8) > 0.72f

    private val NAMES = arrayOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")

    fun cardinal(deg: Float): String {
        val idx = floor((normalize360(deg) + 22.5f) / 45f).toInt() % 8
        return NAMES[idx]
    }
}
