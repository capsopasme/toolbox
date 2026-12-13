package com.capsopasme.toolbox.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 单位圆上的计算：特殊角给出精确值，其余角度给小数。角度制，逆时针为正。 */
object UnitCircle {
    fun normalize(deg: Double): Double {
        val r = deg % 360.0
        return if (r < 0) r + 360.0 else r
    }

    /** 屏幕坐标（y 向下）里相对圆心的偏移 → 角度 0..360。 */
    fun angleOf(dx: Double, dy: Double): Double = normalize(Math.toDegrees(atan2(-dy, dx)))

    /** 靠近 15° 的整数倍时吸附过去。 */
    fun snap(deg: Double, tolerance: Double = 4.0): Double {
        val n = normalize(deg)
        val k = (n / 15.0).roundToInt() * 15.0
        return if (abs(n - k) <= tolerance) normalize(k) else n
    }

    /** 恰好是 15° 的整数倍时返回它（0..345），否则 null。 */
    fun special(deg: Double): Int? {
        val n = normalize(deg)
        val k = (n / 15.0).roundToInt() * 15
        return if (abs(n - k) < 1e-9) k % 360 else null
    }

    // 第一象限 0°..90° 每 15° 的正弦
    private val SIN = arrayOf("0", "(√6−√2)/4", "1/2", "√2/2", "√3/2", "(√6+√2)/4", "1")
    private val TAN = arrayOf("0", "2−√3", "√3/3", "1", "√3", "2+√3", null)

    /** 正弦的精确写法；[deg] 必须是 15 的整数倍。 */
    fun exactSin(deg: Int): String {
        val a = ((deg % 360) + 360) % 360
        val ref = when {
            a <= 90 -> a
            a <= 180 -> 180 - a
            a <= 270 -> a - 180
            else -> 360 - a
        }
        return signed(SIN[ref / 15], a > 180 && ref != 0)
    }

    fun exactCos(deg: Int): String = exactSin(deg + 90)

    /** 正切的精确写法；90° 与 270° 没有定义，返回 null。 */
    fun exactTan(deg: Int): String? {
        val a = ((deg % 180) + 180) % 180
        val ref = if (a <= 90) a else 180 - a
        val t = TAN[ref / 15] ?: return null
        return signed(t, a > 90 && ref != 0)
    }

    private fun signed(v: String, negative: Boolean): String = when {
        !negative -> v
        // “2−√3”这类和差式取负要整体加括号
        !v.startsWith("(") && (v.contains('+') || v.contains('−')) -> "−($v)"
        else -> "−$v"
    }

    /** 15° 整数倍的弧度写法：0、π/12、π/2、5π/4 …… */
    fun exactRadian(deg: Int): String {
        val a = ((deg % 360) + 360) % 360
        if (a == 0) return "0"
        val g = gcd(a, 180)
        val num = a / g
        val den = 180 / g
        val top = if (num == 1) "π" else "${num}π"
        return if (den == 1) top else "$top/$den"
    }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    /** 小数表示，去掉 -0。 */
    fun decimal(v: Double, digits: Int = 4): String {
        val s = Fmt.fixed(v, digits)
        return if (s.startsWith("-") && s.all { it == '-' || it == '0' || it == '.' }) s.substring(1) else s.replace('-', '−')
    }

    fun sinOf(deg: Double): Double = sin(Math.toRadians(deg))
    fun cosOf(deg: Double): Double = cos(Math.toRadians(deg))

    /** 90°、270° 附近返回 null（无定义）。 */
    fun tanOf(deg: Double): Double? {
        val c = cosOf(deg)
        return if (abs(c) < 1e-9) null else sinOf(deg) / c
    }

    fun region(deg: Double): String {
        val n = normalize(deg)
        return when {
            n < 1e-9 || n > 360 - 1e-9 -> "x 轴正半轴"
            abs(n - 90) < 1e-9 -> "y 轴正半轴"
            abs(n - 180) < 1e-9 -> "x 轴负半轴"
            abs(n - 270) < 1e-9 -> "y 轴负半轴"
            n < 90 -> "第一象限"
            n < 180 -> "第二象限"
            n < 270 -> "第三象限"
            else -> "第四象限"
        }
    }
}
