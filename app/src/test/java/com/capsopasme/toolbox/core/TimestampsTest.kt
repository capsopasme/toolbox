package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId

class TimestampsTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun at(text: String) = Timestamps.parseDateTime(text, shanghai)?.toString()

    @Test
    fun detectsUnitByMagnitude() {
        fun d(s: String) = Timestamps.detect(BigDecimal(s))
        assertEquals(EpochUnit.Seconds, d("1700000000"))
        assertEquals(EpochUnit.Millis, d("1700000000000"))
        assertEquals(EpochUnit.Micros, d("1700000000000000"))
        assertEquals(EpochUnit.Nanos, d("1700000000000000000"))
        assertEquals(EpochUnit.Seconds, d("0"))
        assertEquals(EpochUnit.Seconds, d("-86400"))
    }

    @Test
    fun epochToInstantAndBack() {
        val i = Timestamps.toInstant(BigDecimal("1700000000123"), EpochUnit.Millis)!!
        assertEquals("2023-11-14T22:13:20.123Z", i.toString())
        assertEquals("1700000000123", Timestamps.toEpoch(i, EpochUnit.Millis))
        assertEquals("1700000000", Timestamps.toEpoch(i, EpochUnit.Seconds))
        assertEquals("1700000000123000", Timestamps.toEpoch(i, EpochUnit.Micros))
        assertEquals("1700000000123000000", Timestamps.toEpoch(i, EpochUnit.Nanos))
        assertEquals("2023-11-15 06:13:20.123", Timestamps.format(i, shanghai))
        assertEquals("UTC+08:00", Timestamps.offsetLabel(i, shanghai))
        assertEquals("星期三", Timestamps.weekday(i, shanghai))
    }

    @Test
    fun negativeAndFractionalEpochs() {
        assertEquals("1969-12-31T23:59:59Z", Timestamps.toInstant(BigDecimal("-1"), EpochUnit.Seconds).toString())
        assertEquals("1969-12-31T23:59:59.500Z", Timestamps.toInstant(BigDecimal("-0.5"), EpochUnit.Seconds).toString())
        assertEquals("-1", Timestamps.toEpoch(Instant.ofEpochMilli(-500), EpochUnit.Seconds))
        assertNull(Timestamps.toInstant(BigDecimal("1e30"), EpochUnit.Seconds))
    }

    @Test
    fun parsesEpochText() {
        assertEquals(BigDecimal("1700000000"), Timestamps.parseEpoch(" 1700000000 "))
        assertEquals(BigDecimal("1700000000"), Timestamps.parseEpoch("1_700_000_000"))
        assertNull(Timestamps.parseEpoch("abc"))
        assertNull(Timestamps.parseEpoch("1e9"))
        assertNull(Timestamps.parseEpoch(""))
    }

    @Test
    fun parsesManyDateForms() {
        val expected = "2024-03-05T06:07:08Z" // 上海时间 14:07:08
        for (s in listOf(
            "2024-03-05 14:07:08", "2024/3/5 14:07:08", "2024.03.05 14:07:08", "2024-03-05T14:07:08",
            "2024年3月5日 14时7分8秒", "2024年3月5日14点07分08秒", "2024年3月5日14:07:08", "20240305140708",
            "20240305 140708", "2024-03-05T06:07:08Z", "2024-03-05T14:07:08+08:00", "2024-03-05 14:07:08 +0800",
            "2024-03-05 06:07:08 UTC", "2024-03-05 01:07:08-05:00",
        )) {
            assertEquals(s, expected, at(s))
        }
        assertEquals("2024-03-04T16:00:00Z", at("2024-03-05"))
        assertEquals("2024-03-04T16:00:00Z", at("2024年3月5日"))
        assertEquals("2024-03-05T06:07:00Z", at("2024-03-05 14:07"))
        assertEquals("2024-03-05T06:00:00Z", at("2024年3月5日 14时"))
        assertEquals("2024-03-05T06:07:00Z", at("2024年3月5日 14时7分"))
        assertEquals("2024-03-05T06:07:08.250Z", at("2024-03-05 14:07:08.25"))
    }

    @Test
    fun rejectsImpossibleDates() {
        for (s in listOf(
            "2023-02-29", "2024-04-31", "2024-13-01", "2024-01-01 24:00", "2024-01-01 12:60",
            "2024-01", "0000-01-01", "hello", "", "2024-01-01 12:00 +25:00", "20241301",
        )) {
            assertNull(s, at(s))
        }
        assertEquals("2024-02-28T16:00:00Z", at("2024-02-29"))
    }

    @Test
    fun relativeWording() {
        val now = Instant.parse("2026-01-01T00:00:00Z")
        fun r(s: Long) = Timestamps.relative(now.plusSeconds(s), now)
        assertEquals("就是现在", r(0))
        assertEquals("30 秒后", r(30))
        assertEquals("5 分钟前", r(-300))
        assertEquals("2 小时后", r(7200))
        assertEquals("3 天前", r(-3 * 86_400L))
        assertEquals("3 个月后", r(92 * 86_400L))
        assertEquals("10 年前", r(-3653 * 86_400L))
    }
}
