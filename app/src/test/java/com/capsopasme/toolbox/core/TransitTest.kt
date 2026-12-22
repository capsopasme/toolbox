package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.random.Random

/** 用脚本化的卡片应答验证读卡流程。 */
class TransitTest {
    private fun b(hex: String) = hex.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val ok = "9000"
    private val sent = ArrayList<String>()

    private fun card(answers: Map<String, String>): (ByteArray) -> ByteArray = { apdu ->
        val hex = apdu.joinToString("") { "%02X".format(it) }
        sent += hex
        b(answers[hex] ?: "6A82")
    }

    private val tunion = "00A4040008A00000063201010500"
    private val info = "0011223344556677 8899 0123456789ABCDEF5678 20240101 20301231 00"
    private val spend = "0012 000000 00000168 09 112233445566 20261220 083105"
    private val topup = "0011 000000 00002710 02 112233445566 20261219 180000"

    @Test
    fun readsTUnionCard() {
        val r = Transit.read(
            card(
                mapOf(
                    tunion to "6F00$ok", "805C000204" to "80001388$ok", "00B0950000" to info + ok,
                    "00B201C400" to spend + ok, "00B202C400" to topup + ok, "00B203C400" to "FF".repeat(23) + ok,
                ),
            ),
        )!!
        assertEquals("交通联合卡", r.name)
        assertEquals(5000, r.cents)                                       // 最高位的杂讯被去掉
        assertEquals("5678", r.tail)
        assertEquals("2030-12-31", r.validUntil)
        assertEquals(listOf(TransitTrip(-360, "2026-12-20 08:31"), TransitTrip(10000, "2026-12-19 18:00")), r.trips)
        // 只允许出现选择、读余额、读文件三类只读指令
        assertTrue(sent.all { it.startsWith("00A404") || it.startsWith("805C") || it.startsWith("00B0") || it.startsWith("00B2") })
    }

    @Test
    fun overdraftAndWrongLength() {
        val r = Transit.read(card(mapOf(tunion to ok, "805C000204" to "00000000$ok", "805C010204" to "00000096$ok")))!!
        assertEquals(-150, r.cents)
        assertEquals("−1.50", Transit.yuan(r.cents))
        assertTrue(r.trips.isEmpty() && r.tail == null && r.validUntil == null)
        val retry = Transit.read(card(mapOf(tunion to "6C10", "00A4040008A00000063201010510" to ok, "805C000204" to "00000001$ok")))!!
        assertEquals("0.01", Transit.yuan(retry.cents))
    }

    @Test
    fun cityUnionAndOtherCards() {
        val city = "00A4040009A0000000038698070100"
        assertEquals("城市一卡通", Transit.read(card(mapOf(city to ok, "805C000204" to "000007D0$ok")))!!.name)
        assertEquals(-200, Transit.read(card(mapOf(city to ok, "805C000204" to "7FFFFF38$ok")))!!.cents)
        assertNull(Transit.read(card(emptyMap())))                        // 银行卡、门禁卡等
        assertNull(Transit.read { byteArrayOf() })
    }

    @Test
    fun garbageNeverCrashes() {
        val rnd = Random(7)
        repeat(20_000) {
            Transit.read { rnd.nextBytes(rnd.nextInt(0, 40)) + if (rnd.nextInt(4) > 0) b(ok) else byteArrayOf() }
            runCatching { Type2Chip.describe { rnd.nextBytes(rnd.nextInt(0, 20)) } }.onFailure { throw AssertionError(it) }
        }
    }

    @Test
    fun ntagModelsProtectionAndCounter() {
        fun tag(version: String, cfgPage: String, cfg: String) = card(mapOf("60" to version, "30$cfgPage" to cfg, "3902" to "800100"))
        val plain = Type2Chip.describe(tag("0004040201001103", "83", "04000000 00050000 00000000 00000000".replace("04000000", "040000FF")))
        assertEquals(listOf("芯片" to "NTAG215 · 504 字节", "密码保护" to "未启用"), plain)
        val locked = Type2Chip.describe(tag("0004040201000F03", "29", "04000004 90050000 00000000 00000000"))
        assertEquals("NTAG213 · 144 字节", locked[0].second)
        assertEquals("已启用（读写都要密码）", locked[1].second)
        assertEquals("被读次数" to "384", locked[2])
        assertEquals("NTAG216", Type2Chip.identify(b("0004040201001303"))!!.name)
        assertNull(Type2Chip.identify(b("0004030101000F03")))
        try {
            Type2Chip.describe { throw IOException() }
            throw AssertionError("应当把异常交给调用方")
        } catch (_: IOException) {
        }
    }
}
