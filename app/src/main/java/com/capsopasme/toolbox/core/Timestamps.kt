package com.capsopasme.toolbox.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.util.Locale
import kotlin.math.abs

/** 时间戳的单位；[digits] 表示 1 个单位等于 10^-digits 秒。 */
enum class EpochUnit(val label: String, val digits: Int) {
    Seconds("秒", 0),
    Millis("毫秒", 3),
    Micros("微秒", 6),
    Nanos("纳秒", 9),
}

object Timestamps {
    /** 只接受公元 1 年到 9999 年。 */
    private val MIN_SECOND = LocalDateTime.of(1, 1, 1, 0, 0).toEpochSecond(ZoneOffset.UTC)
    private val MAX_SECOND = LocalDateTime.of(9999, 12, 31, 23, 59, 59).toEpochSecond(ZoneOffset.UTC)

    /** 按数量级猜单位：当下的秒级时间戳是 10 位，毫秒 13 位，微秒 16 位，纳秒 19 位。 */
    fun detect(value: BigDecimal): EpochUnit {
        val a = value.abs()
        return when {
            a < BigDecimal("1e11") -> EpochUnit.Seconds
            a < BigDecimal("1e14") -> EpochUnit.Millis
            a < BigDecimal("1e17") -> EpochUnit.Micros
            else -> EpochUnit.Nanos
        }
    }

    /** 接受整数或小数（如 `1700000000.5`），容忍首尾空白与 `_` 分隔。 */
    fun parseEpoch(text: String): BigDecimal? {
        val t = text.trim().replace("_", "").replace('−', '-')
        if (t.length > 32 || !Regex("""[+-]?\d+(\.\d+)?""").matches(t)) return null
        return t.toBigDecimalOrNull()
    }

    fun toInstant(value: BigDecimal, unit: EpochUnit): Instant? {
        val seconds = value.movePointLeft(unit.digits)
        val whole = seconds.setScale(0, RoundingMode.FLOOR)
        if (whole < BigDecimal.valueOf(MIN_SECOND) || whole > BigDecimal.valueOf(MAX_SECOND)) return null
        val nanos = seconds.subtract(whole).movePointRight(9).setScale(0, RoundingMode.DOWN)
        return Instant.ofEpochSecond(whole.toLong(), nanos.toLong())
    }

    fun toEpoch(instant: Instant, unit: EpochUnit): String {
        val seconds = BigDecimal.valueOf(instant.epochSecond).add(BigDecimal.valueOf(instant.nano.toLong(), 9))
        return seconds.movePointRight(unit.digits).setScale(0, RoundingMode.FLOOR).toPlainString()
    }

    private val SEPARATED = Regex(
        """(\d{4})\s*[-/.年]\s*(\d{1,2})\s*[-/.月]\s*(\d{1,2})\s*[日号]?""" + // 日期
            """(?:(?:\s*[Tt]\s*|\s+|(?<=[日号]))""" + // 日期与时间之间
            """(\d{1,2})\s*(?:""" +
            """[:：时点]\s*(\d{1,2})(?:\s*(?:[:：]|分)\s*(\d{1,2})(?:\.(\d{1,9}))?\s*秒?|\s*分)?""" +
            """|[时点]))?""" +
            """\s*(Z|z|(?:UTC|GMT)?\s*[+-]\d{1,2}(?::?\d{2})?|UTC|GMT)?""",
    )
    private val COMPACT = Regex("""(\d{4})(\d{2})(\d{2})(?:[ T_-]?(\d{2})(\d{2})(\d{2})?)?""")

    /**
     * 解析常见的日期时间写法；没写时区时按 [zone] 理解。
     * 不存在的日期（2 月 30 日、25 点）返回 null，不会悄悄进位。
     */
    fun parseDateTime(text: String, zone: ZoneId): Instant? {
        val t = text.trim()
        val compact = COMPACT.matchEntire(t)
        val m = compact ?: SEPARATED.matchEntire(t) ?: return null
        val g = m.groupValues
        fun int(i: Int): Int = g.getOrNull(i)?.takeIf { it.isNotEmpty() }?.toInt() ?: 0
        val fraction = if (compact == null) g[7] else ""
        val nanos = if (fraction.isEmpty()) 0 else fraction.padEnd(9, '0').toInt()
        return try {
            val local = LocalDateTime.of(int(1), int(2), int(3), int(4), int(5), int(6), nanos)
            if (local.year < 1) return null
            val suffix = if (compact == null) g[8] else ""
            if (suffix.isEmpty()) local.atZone(zone).toInstant() else local.toInstant(offsetOf(suffix))
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun offsetOf(suffix: String): ZoneOffset {
        var s = suffix.uppercase(Locale.US).removePrefix("UTC").removePrefix("GMT").trim()
        if (s.isEmpty() || s == "Z") return ZoneOffset.UTC
        val sign = if (s[0] == '-') -1 else 1
        s = s.substring(1).replace(":", "")
        val hours = if (s.length <= 2) s.toInt() else s.dropLast(2).toInt()
        val minutes = if (s.length <= 2) 0 else s.takeLast(2).toInt()
        return ZoneOffset.ofHoursMinutes(sign * hours, sign * minutes)
    }

    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val DATE_TIME_MILLIS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val WEEKDAYS = listOf("一", "二", "三", "四", "五", "六", "日")

    fun format(instant: Instant, zone: ZoneId): String {
        val z = ZonedDateTime.ofInstant(instant, zone)
        return z.format(if (instant.nano >= 1_000_000) DATE_TIME_MILLIS else DATE_TIME)
    }

    fun offsetLabel(instant: Instant, zone: ZoneId): String {
        val id = zone.rules.getOffset(instant).id
        return if (id == "Z") "UTC+00:00" else "UTC$id"
    }

    fun iso8601(instant: Instant, zone: ZoneId): String =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(ZonedDateTime.ofInstant(instant, zone))

    fun weekday(instant: Instant, zone: ZoneId): String =
        "星期" + WEEKDAYS[ZonedDateTime.ofInstant(instant, zone).dayOfWeek.value - 1]

    fun dayInfo(instant: Instant, zone: ZoneId): String {
        val z = ZonedDateTime.ofInstant(instant, zone)
        return "当年第 ${z.dayOfYear} 天 · ISO 第 ${z.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)} 周"
    }

    /** “3 天前”“2 小时后”之类；按整单位向下取整。 */
    fun relative(instant: Instant, now: Instant): String {
        val diff = instant.epochSecond - now.epochSecond
        val a = abs(diff)
        if (a < 1) return "就是现在"
        val (n, unit) = when {
            a < 60 -> a to "秒"
            a < 3600 -> a / 60 to "分钟"
            a < 86_400 -> a / 3600 to "小时"
            a < 86_400L * 60 -> a / 86_400 to "天"
            a < 86_400L * 730 -> (a / (86_400L * 30.436875)).toLong() to "个月"
            else -> (a / (86_400L * 365.2425)).toLong() to "年"
        }
        return "$n $unit${if (diff < 0) "前" else "后"}"
    }
}
