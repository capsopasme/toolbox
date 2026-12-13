package com.capsopasme.toolbox.core

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.ChecksumException
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.FormatException
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.EnumMap

/** 二维码模块矩阵（不含静区）。 */
class QrBits(val size: Int, private val bits: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = bits[y * size + x]
}

object QrEncoder {
    /** [level] 0..3 → L / M / Q / H。内容过长会抛异常。 */
    fun encode(text: String, level: Int): QrBits {
        require(text.isNotEmpty()) { "empty" }
        val ec = when (level) {
            0 -> ErrorCorrectionLevel.L
            1 -> ErrorCorrectionLevel.M
            2 -> ErrorCorrectionLevel.Q
            else -> ErrorCorrectionLevel.H
        }
        val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java)
        hints[EncodeHintType.ERROR_CORRECTION] = ec
        // 只有含非 ASCII 字符时才声明编码：纯英文网址 / Wi‑Fi 不带多余的 ECI 段，老扫码器也认得
        if (text.any { it.code > 127 }) hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        hints[EncodeHintType.MARGIN] = 0
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val n = m.width
        val bits = BooleanArray(n * n)
        for (y in 0 until n) for (x in 0 until n) bits[y * n + x] = m.get(x, y)
        return QrBits(n, bits)
    }
}

/** Wi‑Fi 二维码载荷：`WIFI:T:WPA;S:名称;P:密码;H:true;;` */
object WifiPayload {
    private fun esc(s: String): String {
        val sb = StringBuilder(s.length + 4)
        for (c in s) {
            if (c == '\\' || c == ';' || c == ',' || c == ':' || c == '"') sb.append('\\')
            sb.append(c)
        }
        return sb.toString()
    }

    /** [security]：0 = WPA/WPA2/WPA3，1 = WEP，2 = 无密码。 */
    fun build(ssid: String, password: String, security: Int, hidden: Boolean): String {
        val t = when (security) {
            0 -> "WPA"
            1 -> "WEP"
            else -> "nopass"
        }
        val sb = StringBuilder("WIFI:T:").append(t).append(";S:").append(esc(ssid)).append(';')
        if (security != 2) sb.append("P:").append(esc(password)).append(';')
        if (hidden) sb.append("H:true;")
        sb.append(';')
        return sb.toString()
    }
}

object QrDecoder {
    private val FORMATS = listOf(
        BarcodeFormat.QR_CODE,
        BarcodeFormat.DATA_MATRIX,
        BarcodeFormat.AZTEC,
        BarcodeFormat.PDF_417,
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.UPC_A,
        BarcodeFormat.UPC_E,
        BarcodeFormat.CODE_128,
        BarcodeFormat.CODE_39,
    )

    private fun newReader(tryHarder: Boolean): MultiFormatReader {
        val hints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java)
        hints[DecodeHintType.POSSIBLE_FORMATS] = FORMATS
        hints[DecodeHintType.TRY_HARDER] = tryHarder
        hints[DecodeHintType.CHARACTER_SET] = "UTF-8"
        return MultiFormatReader().also { it.setHints(hints) }
    }

    private fun decodeOne(reader: MultiFormatReader, bitmap: BinaryBitmap): String? = try {
        reader.decodeWithState(bitmap).text
    } catch (e: NotFoundException) {
        null
    } catch (e: ChecksumException) {
        null
    } catch (e: FormatException) {
        null
    } finally {
        reader.reset()
    }

    /** 相机逐帧解码器：每个实例只在一个线程里使用。 */
    class Live {
        private val reader = newReader(false)
        private var frame = 0
        private var turned = ByteArray(0)

        /**
         * 解一帧相机画面（只用亮度平面里 [left]/[top] 起的裁剪区）。
         * [sideways] 表示画面相对用户看到的方向转了 90°：条形码只按行扫描，
         * 竖持手机时要转正了才读得到，所以隔几帧转一次再试。
         */
        fun decodeFrame(
            luma: ByteArray, rowStride: Int, dataHeight: Int,
            left: Int, top: Int, width: Int, height: Int, sideways: Boolean,
        ): String? {
            decode(PlanarYUVLuminanceSource(luma, rowStride, dataHeight, left, top, width, height, false))?.let { return it }
            if (!sideways || frame % 3 != 1) return null
            if (turned.size < width * height) turned = ByteArray(width * height)
            for (y in 0 until height) {
                val row = (top + y) * rowStride + left
                val column = height - 1 - y
                for (x in 0 until width) turned[x * height + column] = luma[row + x]
            }
            val upright = PlanarYUVLuminanceSource(turned, height, width, 0, 0, height, width, false)
            return decodeOne(reader, BinaryBitmap(HybridBinarizer(upright)))
        }

        fun decode(source: LuminanceSource): String? {
            frame++
            decodeOne(reader, BinaryBitmap(HybridBinarizer(source)))?.let { return it }
            // 反色码（深底浅码）较少见，隔几帧才试一次，省电。
            if (frame % 3 == 0) {
                decodeOne(reader, BinaryBitmap(HybridBinarizer(source.invert())))?.let { return it }
            }
            return null
        }
    }

    /** 透明像素按白底合成：很多二维码 PNG 是“黑码 + 透明背景”，直接当 RGB 读会一片全黑。 */
    private fun flattenOnWhite(pixels: IntArray): IntArray {
        if (pixels.all { it ushr 24 == 0xFF }) return pixels
        return IntArray(pixels.size) { i ->
            val c = pixels[i]
            val a = c ushr 24
            val white = 255 * (255 - a)
            val r = ((c ushr 16 and 0xFF) * a + white) / 255
            val g = ((c ushr 8 and 0xFF) * a + white) / 255
            val b = ((c and 0xFF) * a + white) / 255
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** 相册图片解码时的像素预算；超过就按 2 的幂降采样。 */
    private const val MAX_PIXELS = 8_000_000L

    /** 按总像素数决定降采样倍数。只看长边的话，长截图会被缩到码糊掉。 */
    fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (width.toLong() * height / (sample.toLong() * sample) > MAX_PIXELS) sample *= 2
        return sample
    }

    /** 静态图片解码（相册选图）：多种二值化 + 反色 + 转 90°，尽量识别。 */
    fun decodeImage(pixels: IntArray, width: Int, height: Int): String? {
        val flat = flattenOnWhite(pixels)
        decodeUpright(flat, width, height)?.let { return it }
        // 横着拍的条形码：整张转 90° 再试一次
        val turned = IntArray(flat.size)
        for (y in 0 until height) for (x in 0 until width) turned[x * height + (height - 1 - y)] = flat[y * width + x]
        decodeUpright(turned, height, width)?.let { return it }
        return decodeTiles(flat, width, height)
    }

    /** 长截图 / 全景图：码在整张里太不起眼时，按短边切成互相重叠一半的方块逐个找。 */
    private fun decodeTiles(pixels: IntArray, width: Int, height: Int): String? {
        val side = minOf(width, height)
        val length = maxOf(width, height)
        if (length < side * 2) return null
        val source = RGBLuminanceSource(width, height, pixels)
        val reader = newReader(true)
        var start = 0
        while (true) {
            val at = minOf(start, length - side)
            val tile = if (height > width) source.crop(0, at, side, side) else source.crop(at, 0, side, side)
            decodeOne(reader, BinaryBitmap(HybridBinarizer(tile)))?.let { return it }
            if (at == length - side) return null
            start += (side / 2).coerceAtLeast(1)
        }
    }

    private fun decodeUpright(pixels: IntArray, width: Int, height: Int): String? {
        val reader = newReader(true)
        val src: LuminanceSource = RGBLuminanceSource(width, height, pixels)
        decodeOne(reader, BinaryBitmap(HybridBinarizer(src)))?.let { return it }
        decodeOne(reader, BinaryBitmap(GlobalHistogramBinarizer(src)))?.let { return it }
        val inv = src.invert()
        decodeOne(reader, BinaryBitmap(HybridBinarizer(inv)))?.let { return it }
        return decodeOne(reader, BinaryBitmap(GlobalHistogramBinarizer(inv)))
    }
}

/** 扫码结果里的链接分析。只认 http/https 与 `www.` 开头的网址。 */
data class UrlInfo(val url: String, val host: String, val warnings: Set<Warning>) {
    enum class Warning { UserInfo, Idn, Insecure }

    /** 有“带账号的网址”或“国际化域名”这类常见钓鱼特征时，不自动跳转。 */
    val suspicious: Boolean get() = Warning.UserInfo in warnings || Warning.Idn in warnings
}

object Links {
    fun parse(text: String): UrlInfo? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 4096 || t.any { it.isWhitespace() || it.isISOControl() }) return null
        val url = when {
            t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true) -> t
            t.startsWith("www.", ignoreCase = true) -> "https://$t"
            else -> return null
        }
        val rest = url.substring(url.indexOf("://") + 3)
        // 浏览器把 http(s) 网址里的反斜杠当斜杠：`https://a.com\@b.com` 实际打开的是 a.com
        val authority = rest.substringBefore('/').substringBefore('\\').substringBefore('?').substringBefore('#')
        if (authority.isEmpty()) return null
        val hasUserInfo = authority.contains('@')
        val hostPort = authority.substringAfterLast('@')
        val host = if (hostPort.startsWith("[")) {
            val end = hostPort.indexOf(']')
            if (end < 0) return null
            hostPort.substring(0, end + 1)
        } else {
            hostPort.substringBefore(':')
        }
        if (host.isEmpty() || host == ".") return null
        val warnings = LinkedHashSet<UrlInfo.Warning>()
        if (hasUserInfo) warnings += UrlInfo.Warning.UserInfo
        if (host.any { it.code > 127 } || host.split('.').any { it.startsWith("xn--", ignoreCase = true) }) {
            warnings += UrlInfo.Warning.Idn
        }
        if (url.startsWith("http://", ignoreCase = true)) warnings += UrlInfo.Warning.Insecure
        return UrlInfo(url, host, warnings)
    }
}
