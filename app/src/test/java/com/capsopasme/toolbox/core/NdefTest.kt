package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NdefTest {
    @Test
    fun textRoundTrip() {
        val r = Ndef.textRecord("你好，NFC")
        assertEquals(2, r.payload[0].toInt())
        assertEquals(NfcContent.Text("你好，NFC", "zh"), Ndef.parse(r))
        val utf16 = byteArrayOf(0x82.toByte(), 'e'.code.toByte(), 'n'.code.toByte()) + "hi".toByteArray(Charsets.UTF_16)
        assertEquals(NfcContent.Text("hi", "en"), Ndef.parse(NdefData(1, "T".toByteArray(), utf16)))
    }

    @Test
    fun uriPrefixes() {
        val r = Ndef.uriRecord("https://www.example.com/a?b=1")
        assertEquals(2, r.payload[0].toInt())
        assertEquals(NfcContent.Link("https://www.example.com/a?b=1"), Ndef.parse(r))
        assertEquals(4, Ndef.uriRecord("https://example.com").payload[0].toInt())
        assertEquals(5, Ndef.uriRecord("tel:10086").payload[0].toInt())
        assertEquals(0, Ndef.uriRecord("weixin://x").payload[0].toInt())
        assertEquals(NfcContent.Link("weixin://x"), Ndef.parse(Ndef.uriRecord("weixin://x")))
    }

    @Test
    fun addressNormalisation() {
        assertEquals("https://example.com", Ndef.normalizeUri(" example.com "))
        assertEquals("https://example.com:8080/a", Ndef.normalizeUri("example.com:8080/a"))
        assertEquals("http://a.cn/x?y=1", Ndef.normalizeUri("http://a.cn/x?y=1"))
        assertEquals("tel:10086", Ndef.normalizeUri("tel:10086"))
        assertEquals("weixin://dl/scan", Ndef.normalizeUri("weixin://dl/scan"))
        for (bad in listOf("", "   ", "hello", "a b.com", "https://", "mailto:", ".com", "/path.x")) {
            assertNull(bad, Ndef.normalizeUri(bad))
        }
    }

    @Test
    fun wifiRoundTripAndLayout() {
        val r = Ndef.wifiRecord("客厅 WiFi", "pa55word;\"x", false)
        assertEquals("application/vnd.wfa.wsc", String(r.type))
        assertEquals(NfcContent.Wifi("客厅 WiFi", "pa55word;\"x", false), Ndef.parse(r))
        // 版本属性之后就是凭据 0x100E；认证类型 0x1003 长度 2、值 0x0022
        assertEquals(0x10, r.payload[5].toInt())
        assertEquals(0x0E, r.payload[6].toInt())
        val hex = r.payload.joinToString("") { "%02x".format(it) }
        assertTrue(hex.contains("100300020022"))
        val open = Ndef.wifiRecord("guest", "ignored", true)
        assertEquals(NfcContent.Wifi("guest", "", true), Ndef.parse(open))
        assertTrue(open.payload.joinToString("") { "%02x".format(it) }.contains("100300020001"))
    }

    @Test
    fun wifiValidation() {
        assertNotNull(Ndef.wifiProblem("", "12345678", false))
        assertNotNull(Ndef.wifiProblem("a".repeat(33), "12345678", false))
        assertNotNull(Ndef.wifiProblem("中".repeat(11), "12345678", false))
        assertNotNull(Ndef.wifiProblem("a", "1234567", false))
        assertNotNull(Ndef.wifiProblem("a", "g".repeat(64), false))
        assertNull(Ndef.wifiProblem("a", "f".repeat(64), false))
        assertNull(Ndef.wifiProblem("a", "12345678", false))
        assertNull(Ndef.wifiProblem("a", "", true))
    }

    @Test
    fun otherRecords() {
        assertEquals(NfcContent.Empty, Ndef.parse(NdefData(0, ByteArray(0), ByteArray(0))))
        assertEquals(NfcContent.App("com.a.b"), Ndef.parse(NdefData(4, "android.com:pkg".toByteArray(), "com.a.b".toByteArray())))
        assertEquals(NfcContent.Link("http://x.y"), Ndef.parse(NdefData(3, "http://x.y".toByteArray(), ByteArray(0))))
        assertEquals(NfcContent.Mime("text/vcard", 3, "abc"), Ndef.parse(NdefData(2, "text/vcard".toByteArray(), "abc".toByteArray())))
        assertEquals(NfcContent.Mime("a/b", 2, null), Ndef.parse(NdefData(2, "a/b".toByteArray(), byteArrayOf(-1, 0))))
    }

    @Test
    fun corruptDataNeverThrows() {
        val rnd = Random(11)
        val types = listOf("T", "U", Ndef.WSC_MIME, "android.com:pkg", "Sp", "")
        repeat(20_000) {
            val payload = rnd.nextBytes(rnd.nextInt(0, 60))
            Ndef.parse(NdefData(rnd.nextInt(0, 8), types[rnd.nextInt(types.size)].toByteArray(), payload))
        }
        val good = Ndef.wifiRecord("net", "password1", false)
        for (len in 0 until good.payload.size) {
            Ndef.parse(NdefData(2, good.type, good.payload.copyOf(len)))
        }
    }

    @Test
    fun tagNames() {
        assertEquals("04:A2:FF", TagNames.hex(byteArrayOf(4, 0xA2.toByte(), -1)))
        assertEquals("NFC-A（ISO 14443-3A）", TagNames.tech("android.nfc.tech.NfcA"))
        assertEquals("NFC Forum Type 2（如 NTAG）", TagNames.ndefType("org.nfcforum.ndef.type2"))
        assertNull(TagNames.ndefType(null))
    }
}
