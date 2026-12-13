package com.capsopasme.toolbox.core

import java.math.BigDecimal
import java.math.BigInteger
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
            // 要取的占范围不小一部分时洗牌；否则直接抽、撞上重来，不为几个数建一个大数组
            if (span <= 4L * count) {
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

    /**
     * 在 [min, max] 内按 [digits] 位小数均匀取数：先算出区间里所有可表示的格点，再等概率抽格点，
     * 所以端点与中间值概率相同，结果也不会带浮点尾数。区间里没有格点时抛异常。
     */
    fun decimals(
        min: BigDecimal,
        max: BigDecimal,
        digits: Int,
        count: Int,
        sorted: Boolean,
        r: SecureRandom = shared,
    ): List<BigDecimal> {
        require(count in 1..MAX_COUNT) { "count" }
        require(min <= max) { "min > max" }
        val (lo, hi) = grid(min, max, digits)
        require(lo <= hi) { "no value at this precision" }
        val span = hi - lo + BigInteger.ONE
        val out = ArrayList<BigDecimal>(count)
        repeat(count) { out += BigDecimal(lo + below(span, r), digits) }
        if (sorted) out.sort()
        return out
    }

    /** [min, max] 内 [digits] 位小数的首末格点（以 10^-digits 为单位）；first > last 表示没有。 */
    fun grid(min: BigDecimal, max: BigDecimal, digits: Int): Pair<BigInteger, BigInteger> =
        min.movePointRight(digits).setScale(0, RoundingMode.CEILING).toBigIntegerExact() to
            max.movePointRight(digits).setScale(0, RoundingMode.FLOOR).toBigIntegerExact()

    private fun below(bound: BigInteger, r: SecureRandom): BigInteger {
        while (true) {
            val v = BigInteger(bound.bitLength(), r)
            if (v < bound) return v
        }
    }
}
