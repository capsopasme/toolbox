package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigDecimal

class RngTest {
    @Test
    fun long_staysInRange() {
        repeat(20_000) {
            val v = Rng.long(-5, 5)
            assertTrue(v in -5..5)
        }
        assertEquals(7L, Rng.long(7, 7))
        repeat(1000) {
            val v = Rng.long(-Rng.LIMIT, Rng.LIMIT)
            assertTrue(v in -Rng.LIMIT..Rng.LIMIT)
        }
    }

    @Test
    fun long_isRoughlyUniform() {
        val n = 60_000
        val counts = IntArray(6)
        repeat(n) { counts[(Rng.long(1, 6) - 1).toInt()]++ }
        val expected = n / 6.0
        for (c in counts) assertTrue("分布偏差过大: ${counts.toList()}", c > expected * 0.9 && c < expected * 1.1)
    }

    @Test
    fun long_fullRangeDoesNotThrow() {
        repeat(100) { Rng.long(Long.MIN_VALUE, Long.MAX_VALUE) }
    }

    @Test
    fun integers_uniqueAndSorted() {
        val r = Rng.integers(1, 10, 10, unique = true, sorted = true)
        assertEquals((1L..10L).toList(), r)
    }

    @Test
    fun integers_uniqueLargeRange() {
        val r = Rng.integers(0, 1_000_000_000_000L, 500, unique = true, sorted = false)
        assertEquals(500, r.size)
        assertEquals(500, r.toSet().size)
        assertTrue(r.all { it in 0..1_000_000_000_000L })
    }

    @Test
    fun integers_uniqueMediumRangeUsesShuffle() {
        val r = Rng.integers(-50, 49, 100, unique = true, sorted = true)
        assertEquals((-50L..49L).toList(), r)
    }

    @Test
    fun integers_withRepeatsAndSorted() {
        val r = Rng.integers(1, 3, 200, unique = false, sorted = true)
        assertEquals(200, r.size)
        assertEquals(r.sorted(), r)
        assertTrue(r.all { it in 1..3 })
    }

    @Test
    fun integers_validation() {
        try {
            Rng.integers(1, 5, 6, unique = true, sorted = false)
            fail("范围不够应抛异常")
        } catch (_: IllegalArgumentException) {
        }
        try {
            Rng.integers(5, 1, 1, unique = false, sorted = false)
            fail("min > max 应抛异常")
        } catch (_: IllegalArgumentException) {
        }
        try {
            Rng.integers(1, 5, Rng.MAX_COUNT + 1, unique = false, sorted = false)
            fail("数量过大应抛异常")
        } catch (_: IllegalArgumentException) {
        }
        try {
            Rng.integers(1, 5, 0, unique = false, sorted = false)
            fail("数量为 0 应抛异常")
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun dec(s: String) = BigDecimal(s)

    @Test
    fun decimals_rangeAndPrecision() {
        val r = Rng.decimals(dec("-1.5"), dec("2.5"), 3, 500, sorted = true)
        assertEquals(500, r.size)
        assertEquals(r.sorted(), r)
        for (x in r) {
            assertTrue(x >= dec("-1.5") && x <= dec("2.5"))
            assertEquals(3, x.scale())
        }
    }

    @Test
    fun decimals_endpointsAreAsLikelyAsTheMiddle() {
        val r = Rng.decimals(dec("0"), dec("0.4"), 1, 1000, sorted = false) +
            Rng.decimals(dec("0"), dec("0.4"), 1, 1000, sorted = false)
        val counts = r.groupingBy { it.toPlainString() }.eachCount()
        assertEquals(setOf("0.0", "0.1", "0.2", "0.3", "0.4"), counts.keys)
        for ((value, c) in counts) assertTrue("$value: $c", c in 320..480)
    }

    @Test
    fun decimals_keepsLargeValuesExact() {
        val r = Rng.decimals(dec("999999999999999"), dec("999999999999999"), 10, 2, sorted = false)
        assertEquals("999999999999999.0000000000", r[0].toPlainString())
    }

    @Test
    fun decimals_degenerateRange() {
        val r = Rng.decimals(dec("3"), dec("3"), 2, 5, sorted = false)
        assertTrue(r.all { it.toPlainString() == "3.00" })
    }

    @Test
    fun decimals_noValueAtThisPrecision() {
        val (lo, hi) = Rng.grid(dec("0.12"), dec("0.18"), 1)
        assertTrue(lo > hi)
        try {
            Rng.decimals(dec("0.12"), dec("0.18"), 1, 1, sorted = false)
            fail("区间里没有一位小数，应抛异常")
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(Rng.decimals(dec("0.12"), dec("0.18"), 2, 20, false).all { it >= dec("0.12") && it <= dec("0.18") })
    }

    @Test
    fun coin_isRoughlyFair() {
        val n = 20_000
        var heads = 0
        repeat(n) { if (Rng.coin()) heads++ }
        assertTrue("正面次数 $heads", heads > n * 0.47 && heads < n * 0.53)
    }
}
