package com.capsopasme.toolbox.core

import com.google.zxing.RGBLuminanceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class QrTest {
    /** 把二维码画成 ARGB 像素（与 App 里的位图渲染一致：白底黑码 + 静区）。 */
    private fun render(bits: QrBits, scale: Int = 6, quiet: Int = 4, invert: Boolean = false): Triple<IntArray, Int, Int> {
        val n = bits.size + quiet * 2
        val side = n * scale
        val bg = if (invert) 0xFF000000.toInt() else -1
        val fg = if (invert) -1 else 0xFF000000.toInt()
        val px = IntArray(side * side) { bg }
        for (y in 0 until bits.size) for (x in 0 until bits.size) {
            if (!bits[x, y]) continue
            for (dy in 0 until scale) for (dx in 0 until scale) {
                px[((y + quiet) * scale + dy) * side + (x + quiet) * scale + dx] = fg
            }
        }
        return Triple(px, side, side)
    }

    private fun roundTrip(text: String, level: Int = 1, invert: Boolean = false): String? {
        val (px, w, h) = render(QrEncoder.encode(text, level), invert = invert)
        return QrDecoder.decodeImage(px, w, h)
    }

    @Test
    fun roundTrip_ascii() {
        assertEquals("hello", roundTrip("hello"))
        assertEquals("https://example.com/a?b=1&c=2#x", roundTrip("https://example.com/a?b=1&c=2#x"))
    }

    @Test
    fun roundTrip_chineseAndEmoji() {
        assertEquals("二维码测试：你好，世界！", roundTrip("二维码测试：你好，世界！"))
        assertEquals("mix 中文 😀 text", roundTrip("mix 中文 😀 text"))
    }

    @Test
    fun roundTrip_allLevels() {
        for (lv in 0..3) assertEquals("level $lv", "ErrorCorrection-$lv", roundTrip("ErrorCorrection-$lv", lv))
    }

    @Test
    fun roundTrip_longText() {
        val t = "0123456789abcdef".repeat(60)
        assertEquals(t, roundTrip(t, 0))
    }

    @Test
    fun roundTrip_invertedImage() {
        assertEquals("inverted code", roundTrip("inverted code", invert = true))
    }

    @Test
    fun liveDecoder_decodesFrame() {
        val (px, w, h) = render(QrEncoder.encode("live frame", 1))
        val live = QrDecoder.Live()
        assertEquals("live frame", live.decode(RGBLuminanceSource(w, h, px)))
    }

    @Test
    fun liveDecoder_noCodeReturnsNull() {
        val live = QrDecoder.Live()
        val blank = IntArray(200 * 200) { -1 }
        repeat(6) { assertNull(live.decode(RGBLuminanceSource(200, 200, blank))) }
    }

    @Test
    fun encoder_rejectsEmptyAndTooLong() {
        try {
            QrEncoder.encode("", 1)
            fail("空内容应抛异常")
        } catch (_: IllegalArgumentException) {
        }
        try {
            QrEncoder.encode("x".repeat(8000), 3)
            fail("超长内容应抛异常")
        } catch (_: Exception) {
        }
    }

    @Test
    fun encoder_sizeFollowsVersion() {
        val s = QrEncoder.encode("a", 0).size
        assertEquals(21, s)             // 版本 1
        assertTrue(QrEncoder.encode("a".repeat(500), 1).size > s)
    }

    @Test
    fun wifi_payload() {
        assertEquals("WIFI:T:WPA;S:Home;P:12345678;;", WifiPayload.build("Home", "12345678", 0, false))
        assertEquals("WIFI:T:WPA;S:Home;P:12345678;H:true;;", WifiPayload.build("Home", "12345678", 0, true))
        assertEquals("WIFI:T:WEP;S:Old;P:abcde;;", WifiPayload.build("Old", "abcde", 1, false))
        assertEquals("WIFI:T:nopass;S:Cafe;;", WifiPayload.build("Cafe", "ignored", 2, false))
    }

    @Test
    fun wifi_payloadEscapesSpecialCharacters() {
        assertEquals(
            "WIFI:T:WPA;S:My\\;Net\\:5G;P:p\\\\a\\\"s\\,s;;",
            WifiPayload.build("My;Net:5G", "p\\a\"s,s", 0, false),
        )
    }

    @Test
    fun links_plainHttps() {
        val i = Links.parse("https://example.com/a?b=1")
        assertNotNull(i)
        assertEquals("example.com", i!!.host)
        assertEquals("https://example.com/a?b=1", i.url)
        assertTrue(i.warnings.isEmpty())
        assertFalse(i.suspicious)
    }

    @Test
    fun links_wwwGetsHttps() {
        val i = Links.parse("  www.baidu.com  ")!!
        assertEquals("https://www.baidu.com", i.url)
        assertEquals("www.baidu.com", i.host)
    }

    @Test
    fun links_caseInsensitiveScheme() {
        val i = Links.parse("HTTP://EXAMPLE.COM")!!
        assertEquals("EXAMPLE.COM", i.host)
        assertTrue(UrlInfo.Warning.Insecure in i.warnings)
        assertFalse(i.suspicious)       // 仅 http 不算可疑，只提示
    }

    @Test
    fun links_userInfoIsSuspicious() {
        val i = Links.parse("https://www.bank.com@evil.example/login")!!
        assertEquals("evil.example", i.host)
        assertTrue(UrlInfo.Warning.UserInfo in i.warnings)
        assertTrue(i.suspicious)
    }

    @Test
    fun links_idnIsSuspicious() {
        val unicode = Links.parse("https://аррӏе.com/")!!      // 西里尔字母仿冒
        assertTrue(UrlInfo.Warning.Idn in unicode.warnings)
        assertTrue(unicode.suspicious)
        val puny = Links.parse("https://xn--80ak6aa92e.com")!!
        assertTrue(UrlInfo.Warning.Idn in puny.warnings)
    }

    @Test
    fun links_ipv6AndPort() {
        val i = Links.parse("https://[::1]:8080/x")!!
        assertEquals("[::1]", i.host)
        assertEquals("example.com", Links.parse("https://example.com:8443/p")!!.host)
    }

    @Test
    fun links_rejectsNonWebAndGarbage() {
        assertNull(Links.parse("javascript:alert(1)"))
        assertNull(Links.parse("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(Links.parse("ftp://example.com"))
        assertNull(Links.parse("tel:10086"))
        assertNull(Links.parse("hello world"))
        assertNull(Links.parse("https://exa mple.com"))
        assertNull(Links.parse("https://"))
        assertNull(Links.parse("https:///path"))
        assertNull(Links.parse(""))
        assertNull(Links.parse("WIFI:T:WPA;S:Home;P:1234;;"))
        assertNull(Links.parse("https://" + "a".repeat(5000)))
    }

    @Test
    fun links_backslashEndsAuthority() {
        val i = Links.parse("https://evil.com\\@good.com/login")!!
        assertEquals("evil.com", i.host)
        assertEquals("example.com", Links.parse("https://example.com\\path")!!.host)
    }

    @Test
    fun transparentBackgroundIsReadAsWhite() {
        val (px, w, h) = render(QrEncoder.encode("transparent png", 1))
        for (i in px.indices) if (px[i] == -1) px[i] = 0          // 白底 → 全透明
        assertEquals("transparent png", QrDecoder.decodeImage(px, w, h))
    }

    /** 画一张条形码（竖条，宽 > 高），返回亮度平面。 */
    private fun barcode(text: String): Triple<ByteArray, Int, Int> {
        val m = com.google.zxing.oned.Code128Writer().encode(text, com.google.zxing.BarcodeFormat.CODE_128, 600, 240)
        val y = ByteArray(m.width * m.height) { i -> if (m.get(i % m.width, i / m.width)) 0 else -1 }
        return Triple(y, m.width, m.height)
    }

    /** 逆时针转 90°：模拟竖持手机时传感器画面里的条形码。 */
    private fun turnLeft(y: ByteArray, w: Int, h: Int): Triple<ByteArray, Int, Int> {
        val out = ByteArray(y.size)
        for (j in 0 until h) for (i in 0 until w) out[(w - 1 - i) * h + j] = y[j * w + i]
        return Triple(out, h, w)
    }

    @Test
    fun liveDecoder_readsBarcodeHeldSideways() {
        val (up, w, h) = barcode("TOOLBOX-128")
        val (side, sw, sh) = turnLeft(up, w, h)
        val straight = QrDecoder.Live()
        repeat(9) { assertNull(straight.decodeFrame(side, sw, sh, 0, 0, sw, sh, sideways = false)) }
        val live = QrDecoder.Live()
        val got = (0 until 6).firstNotNullOfOrNull { live.decodeFrame(side, sw, sh, 0, 0, sw, sh, sideways = true) }
        assertEquals("TOOLBOX-128", got)
    }

    @Test
    fun imageDecoder_readsBarcodeTurned90() {
        val (up, w, h) = barcode("TOOLBOX-128")
        val (side, sw, sh) = turnLeft(up, w, h)
        val px = IntArray(side.size) { i -> if (side[i] == 0.toByte()) 0xFF000000.toInt() else -1 }
        assertEquals("TOOLBOX-128", QrDecoder.decodeImage(px, sw, sh))
    }

    @Test
    fun sampleSizeGoesByPixelCountNotLongestSide() {
        assertEquals(1, QrDecoder.sampleSize(1080, 2400))
        assertEquals(2, QrDecoder.sampleSize(1080, 12_000))    // 长截图：旧算法会缩到 1/8
        assertEquals(2, QrDecoder.sampleSize(4000, 3000))
        assertEquals(4, QrDecoder.sampleSize(8160, 6120))
    }

    @Test
    fun imageDecoder_findsCodeInLongScreenshot() {
        val text = "https://example.com/a/rather/long/link?id=1234567890&from=screenshot"
        val bits = QrEncoder.encode(text, 1)
        // 一张塞满文字块和方框图标的长图：整张直接解会被这些干扰带偏，靠分块才认得出
        val random = java.util.Random(1)
        val width = 1080
        val height = 7000
        val black = 0xFF000000.toInt()
        val px = IntArray(width * height) { -1 }
        fun rect(left: Int, top: Int, w: Int, h: Int, color: Int) {
            for (y in top until minOf(height, top + h)) px.fill(color, y * width + left, y * width + minOf(width, left + w))
        }
        repeat(2500) { rect(random.nextInt(width), random.nextInt(height), 3 + random.nextInt(26), 3 + random.nextInt(30), 0xFF202020.toInt()) }
        repeat(40) {
            val s = 40 + random.nextInt(80)
            val x = random.nextInt(width - s)
            val y = random.nextInt(height - s)
            rect(x, y, s, s, black)
            rect(x + s / 7, y + s / 7, s * 5 / 7, s * 5 / 7, -1)
            rect(x + s * 2 / 7, y + s * 2 / 7, s * 3 / 7, s * 3 / 7, black)
        }
        val scale = 4 + random.nextInt(5)
        val side = (bits.size + 8) * scale
        val left = random.nextInt(width - side)
        val top = random.nextInt(height - side)
        rect(left, top, side, side, -1)
        for (y in 0 until bits.size) for (x in 0 until bits.size) {
            if (bits[x, y]) rect(left + (x + 4) * scale, top + (y + 4) * scale, scale, scale, black)
        }
        assertEquals(text, QrDecoder.decodeImage(px, width, height))
    }
}
