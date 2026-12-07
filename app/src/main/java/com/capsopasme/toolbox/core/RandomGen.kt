package com.capsopasme.toolbox.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.security.SecureRandom

/** 基于 SecureRandom 的无偏随机工具。 */
object Rng {
    private val shared = SecureRandom()

    /** 输入范围上限（±1e15），避免 Long 溢出。 */
    const val LIMIT = 1_000_000_000_000_000L
    const val MAX_COUNT = 1000

    fun nextInt(bound: Int, r: SecureRandom = shared): Int = r.nextInt(bound)

    fun coin(r: SecureRandom = shared): Boolean = r.nextBoolean()

    /** [min, max] 闭区间内无偏取整数（拒绝采样）。 */
    fun long(min: Long, max: Long, r: SecureRandom = shared): Long {
        require(min <= max) { "min > max" }
        val span = max - min + 1
        if (span <= 0L) return r.nextLong()
        val limit = (Long.MAX_VALUE / span) * span
        while (true) {
            val v = r.nextLong() and Long.MAX_VALUE
            if (v < limit) return min + v % span
        }
    }

    fun integers(
        min: Long,
        max: Long,
        count: Int,
        unique: Boolean,
        sorted: Boolean,
        r: SecureRandom = shared,
    ): List<Long> {
        require(count in 1..MAX_COUNT) { "count" }
        require(min <= max) { "min > max" }
        val span = max - min + 1
        val out = ArrayList<Long>(count)
        if (!unique) {
            repeat(count) { out += long(min, max, r) }
        } else {
            require(count.toLong() <= span) { "range too small" }
            if (span <= 100_000L || span <= 4L * count) {
                val n = span.toInt()
                val pool = IntArray(n) { it }
                for (i in 0 until count) {
                    val j = i + r.nextInt(n - i)
                    val t = pool[i]; pool[i] = pool[j]; pool[j] = t
                    out += min + pool[i]
                }
            } else {
                val seen = HashSet<Long>(count * 2)
                while (out.size < count) {
                    val v = long(min, max, r)
                    if (seen.add(v)) out += v
                }
            }
        }
        if (sorted) out.sort()
        return out
    }

    fun decimals(
        min: Double,
        max: Double,
        digits: Int,
        count: Int,
        sorted: Boolean,
        r: SecureRandom = shared,
    ): List<Double> {
        require(count in 1..MAX_COUNT) { "count" }
        require(min <= max) { "min > max" }
        val arr = DoubleArray(count) {
            val x = min + r.nextDouble() * (max - min)
            BigDecimal(x).setScale(digits, RoundingMode.HALF_UP).toDouble().coerceIn(min, max)
        }
        if (sorted) arr.sort()
        return arr.toList()
    }
}
