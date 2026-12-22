package com.capsopasme.toolbox.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** 标签里一条记录的可读内容。 */
sealed interface NfcContent {
    data class Text(val text: String, val lang: String) : NfcContent
    data class Link(val uri: String) : NfcContent
    data class Wifi(val ssid: String, val password: String, val open: Boolean) : NfcContent
    data class App(val packageName: String) : NfcContent
    data class Contact(val name: String, val phone: String, val email: String, val org: String) : NfcContent
    /** 打开本应用某个工具的快捷标签。 */
    data class Shortcut(val tool: String, val play: Boolean) : NfcContent
    data class Mime(val type: String, val size: Int, val preview: String?) : NfcContent
    data object Empty : NfcContent
    data class Unknown(val type: String, val size: Int) : NfcContent
}

/** 一条待写入或读出的 NDEF 记录（不依赖安卓类，便于测试）。 */
class NdefData(val tnf: Int, val type: ByteArray, val payload: ByteArray)

/** NDEF 记录与 Wi‑Fi 配置（WSC）的编解码。所有长度都做边界检查，坏数据不会导致崩溃。 */
object Ndef {
    const val TNF_EMPTY = 0
    const val TNF_WELL_KNOWN = 1
    const val TNF_MIME = 2
    const val TNF_ABSOLUTE_URI = 3
    const val TNF_EXTERNAL = 4

    const val WSC_MIME = "application/vnd.wfa.wsc"

    private val URI_PREFIXES = arrayOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:",
        "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://", "sftp://", "smb://", "nfs://", "ftp://",
        "dav://", "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:", "sip:", "sips:", "tftp:",
        "btspp://", "btl2cap://", "btgoep://", "tcpobex://", "irdaobex://", "file://", "urn:epc:id:",
        "urn:epc:tag:", "urn:epc:pat:", "urn:epc:raw:", "urn:epc:", "urn:nfc:",
    )

    fun textRecord(text: String, lang: String = "zh"): NdefData {
        val l = lang.toByteArray(Charsets.US_ASCII)
        val t = text.toByteArray(Charsets.UTF_8)
        val out = ByteArray(1 + l.size + t.size)
        out[0] = l.size.toByte()                        // 最高位 0 = UTF-8
        l.copyInto(out, 1)
        t.copyInto(out, 1 + l.size)
        return NdefData(TNF_WELL_KNOWN, byteArrayOf('T'.code.toByte()), out)
    }

    fun uriRecord(uri: String): NdefData {
        var code = 0
        for (i in 1 until URI_PREFIXES.size) {
            if (uri.startsWith(URI_PREFIXES[i]) && URI_PREFIXES[i].length > URI_PREFIXES[code].length) code = i
        }
        val rest = uri.substring(URI_PREFIXES[code].length).toByteArray(Charsets.UTF_8)
        return NdefData(TNF_WELL_KNOWN, byteArrayOf('U'.code.toByte()), byteArrayOf(code.toByte()) + rest)
    }

    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

    /** 把手输的网址补全成可写入的 URI；明显不是网址时返回 null。 */
    fun normalizeUri(input: String): String? {
        val t = input.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() || it.isISOControl() }) return null
        val scheme = SCHEME.find(t)?.value
        // “example.com:8080/x” 这种带端口的网址不能当成协议名
        val hasScheme = scheme != null && !(scheme.contains('.') && t.getOrNull(scheme.length)?.isDigit() == true)
        if (hasScheme) return if (t.length > scheme!!.length && t.substring(scheme.length).any { it != '/' }) t else null
        if (!t.contains('.') || t.startsWith('.') || t.startsWith('/')) return null
        return "https://$t"
    }

    /** 贴一下就打开指定应用（Android Application Record）。 */
    fun appRecord(packageName: String) =
        NdefData(TNF_EXTERNAL, APP_TYPE.toByteArray(Charsets.US_ASCII), packageName.toByteArray(Charsets.UTF_8))

    /** 去掉空格和短横；不像电话号码时返回 null。 */
    fun phoneUri(input: String): String? {
        val t = input.filterNot { it == ' ' || it == '-' || it == '（' || it == '）' || it == '(' || it == ')' }
        val digits = t.removePrefix("+")
        return if (digits.length in 3..20 && digits.all { it in '0'..'9' || it == '*' || it == '#' }) "tel:$t" else null
    }

    /** “纬度,经度”加可选的地名 → geo: 链接；坐标不合法时返回 null。 */
    fun geoUri(input: String, name: String): String? {
        val parts = input.trim().split(',', '，', ' ', '\t').filter { it.isNotEmpty() }
        if (parts.size != 2) return null
        val lat = parts[0].toDoubleOrNull() ?: return null
        val lng = parts[1].toDoubleOrNull() ?: return null
        if (!(lat in -90.0..90.0) || !(lng in -180.0..180.0)) return null
        val at = "${Fmt.fixed(lat, 6)},${Fmt.fixed(lng, 6)}"
        val label = name.trim()
        return if (label.isEmpty()) "geo:$at?q=$at" else "geo:$at?q=$at(${java.net.URLEncoder.encode(label, "UTF-8").replace("+", "%20")})"
    }

    // ---- 名片（vCard 3.0） ----

    private const val APP_TYPE = "android.com:pkg"
    private const val VCARD_MIME = "text/vcard"

    fun contactRecord(c: NfcContent.Contact): NdefData {
        fun esc(s: String) = s.trim().replace("\\", "\\\\").replace("\n", " ").replace(",", "\\,").replace(";", "\\;")
        val card = buildString {
            append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
            append("N:${esc(c.name)};;;;\r\nFN:${esc(c.name)}\r\n")
            if (c.phone.isNotBlank()) append("TEL;TYPE=CELL:${esc(c.phone)}\r\n")
            if (c.email.isNotBlank()) append("EMAIL:${esc(c.email)}\r\n")
            if (c.org.isNotBlank()) append("ORG:${esc(c.org)}\r\n")
            append("END:VCARD")
        }
        return NdefData(TNF_MIME, VCARD_MIME.toByteArray(Charsets.US_ASCII), card.toByteArray(Charsets.UTF_8))
    }

    private fun parseContact(p: ByteArray): NfcContent.Contact? {
        if (p.size > 8192) return null
        val text = p.toString(Charsets.UTF_8)
        if (!text.trimStart().startsWith("BEGIN:VCARD", ignoreCase = true)) return null
        fun plain(s: String) = buildString {
            var i = 0
            while (i < s.length) {
                if (s[i] == '\\' && i + 1 < s.length) i++
                append(s[i++])
            }
        }
        val found = HashMap<String, String>()
        // 折行（下一行以空格开头）先接回去
        for (line in text.replace(Regex("\r?\n[ \t]"), "").lineSequence()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).substringBefore(';').substringAfter('.').uppercase()
            val value = line.substring(colon + 1).trim()
            if (value.isNotEmpty()) found.putIfAbsent(key, if (key == "N") value.replace(";", " ").trim() else plain(value))
        }
        val name = found["FN"] ?: found["N"] ?: ""
        if (name.isEmpty() && "TEL" !in found && "EMAIL" !in found) return null
        return NfcContent.Contact(name, found["TEL"] ?: "", found["EMAIL"] ?: "", found["ORG"] ?: "")
    }

    // ---- 工具箱快捷标签 ----

    const val SHORTCUT_SCHEME = "toolbox"
    private const val SHORTCUT_PREFIX = "$SHORTCUT_SCHEME://open/"

    fun shortcutUri(tool: String, play: Boolean) = SHORTCUT_PREFIX + tool + if (play) "?play=1" else ""

    fun parseShortcut(uri: String?): NfcContent.Shortcut? {
        if (uri == null || !uri.startsWith(SHORTCUT_PREFIX)) return null
        val rest = uri.substring(SHORTCUT_PREFIX.length)
        val tool = rest.substringBefore('?')
        return if (tool.isNotEmpty() && tool.length <= 32 && tool.all { it in 'a'..'z' || it in 'A'..'Z' }) {
            NfcContent.Shortcut(tool, rest.substringAfter('?', "") == "play=1")
        } else {
            null
        }
    }

    // ---- Wi‑Fi（Wi‑Fi Simple Configuration 凭据） ----

    private const val ATTR_CREDENTIAL = 0x100E
    private const val ATTR_NETWORK_INDEX = 0x1026
    private const val ATTR_SSID = 0x1045
    private const val ATTR_AUTH = 0x1003
    private const val ATTR_ENCRYPTION = 0x100F
    private const val ATTR_KEY = 0x1027
    private const val ATTR_MAC = 0x1020
    private const val ATTR_VERSION = 0x104A
    private const val AUTH_OPEN = 0x0001
    private const val AUTH_WPA_WPA2_PSK = 0x0022
    private const val ENC_NONE = 0x0001
    private const val ENC_TKIP_AES = 0x000C

    /** 返回输入不合法的原因；合法时返回 null。 */
    fun wifiProblem(ssid: String, password: String, open: Boolean): String? {
        val s = ssid.toByteArray(Charsets.UTF_8).size
        if (s == 0) return "请填写网络名称"
        if (s > 32) return "网络名称太长（最多 32 字节）"
        if (open) return null
        val p = password.toByteArray(Charsets.UTF_8).size
        if (p < 8) return "密码至少 8 位"
        if (p > 64) return "密码太长（最多 64 位）"
        if (p == 64 && !password.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return "64 位密码只能是十六进制"
        return null
    }

    fun wifiRecord(ssid: String, password: String, open: Boolean): NdefData {
        val cred = ByteArrayOutputStream().apply {
            attr(ATTR_NETWORK_INDEX, byteArrayOf(1))
            attr(ATTR_SSID, ssid.toByteArray(Charsets.UTF_8))
            attr(ATTR_AUTH, u16(if (open) AUTH_OPEN else AUTH_WPA_WPA2_PSK))
            attr(ATTR_ENCRYPTION, u16(if (open) ENC_NONE else ENC_TKIP_AES))
            attr(ATTR_KEY, if (open) ByteArray(0) else password.toByteArray(Charsets.UTF_8))
            attr(ATTR_MAC, ByteArray(6) { -1 })
        }.toByteArray()
        val payload = ByteArrayOutputStream().apply {
            attr(ATTR_VERSION, byteArrayOf(0x10))
            attr(ATTR_CREDENTIAL, cred)
        }.toByteArray()
        return NdefData(TNF_MIME, WSC_MIME.toByteArray(Charsets.US_ASCII), payload)
    }

    private fun u16(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())

    private fun ByteArrayOutputStream.attr(id: Int, value: ByteArray) {
        write(u16(id))
        write(u16(value.size))
        write(value)
    }

    private fun attributes(data: ByteArray): Map<Int, ByteArray>? {
        val buf = ByteBuffer.wrap(data)
        val out = HashMap<Int, ByteArray>()
        while (buf.remaining() > 0) {
            if (buf.remaining() < 4) return null
            val id = buf.short.toInt() and 0xFFFF
            val len = buf.short.toInt() and 0xFFFF
            if (len > buf.remaining()) return null
            val v = ByteArray(len)
            buf.get(v)
            out[id] = v
        }
        return out
    }

    private fun parseWifi(payload: ByteArray): NfcContent.Wifi? {
        val top = attributes(payload) ?: return null
        val cred = attributes(top[ATTR_CREDENTIAL] ?: return null) ?: return null
        val ssid = cred[ATTR_SSID]?.toString(Charsets.UTF_8) ?: return null
        val auth = cred[ATTR_AUTH]?.takeIf { it.size == 2 }?.let { ((it[0].toInt() and 0xFF) shl 8) or (it[1].toInt() and 0xFF) }
        val key = cred[ATTR_KEY]?.toString(Charsets.UTF_8) ?: ""
        return NfcContent.Wifi(ssid, key, auth == AUTH_OPEN || (auth == null && key.isEmpty()))
    }

    // ---- 解析 ----

    fun parse(r: NdefData): NfcContent {
        val type = r.type.toString(Charsets.US_ASCII)
        val p = r.payload
        return when (r.tnf) {
            TNF_EMPTY -> NfcContent.Empty
            TNF_WELL_KNOWN -> when (type) {
                "T" -> parseText(p) ?: NfcContent.Unknown(type, p.size)
                "U" -> parseUri(p) ?: NfcContent.Unknown(type, p.size)
                else -> NfcContent.Unknown(type, p.size)
            }
            TNF_ABSOLUTE_URI -> NfcContent.Link(type)
            TNF_MIME ->
                if (type.equals(WSC_MIME, ignoreCase = true)) {
                    parseWifi(p) ?: NfcContent.Unknown(type, p.size)
                } else if (type.equals(VCARD_MIME, ignoreCase = true) || type.equals("text/x-vcard", ignoreCase = true)) {
                    parseContact(p) ?: NfcContent.Mime(type, p.size, utf8OrNull(p))
                } else {
                    NfcContent.Mime(type, p.size, utf8OrNull(p))
                }
            TNF_EXTERNAL ->
                if (type == APP_TYPE) NfcContent.App(p.toString(Charsets.UTF_8))
                else NfcContent.Unknown(type, p.size)
            else -> NfcContent.Unknown(type, p.size)
        }
    }

    private fun parseText(p: ByteArray): NfcContent.Text? {
        if (p.isEmpty()) return null
        val status = p[0].toInt()
        val langLen = status and 0x3F
        if (1 + langLen > p.size) return null
        val lang = String(p, 1, langLen, Charsets.US_ASCII)
        val charset = if (status and 0x80 == 0) Charsets.UTF_8 else Charsets.UTF_16
        return NfcContent.Text(String(p, 1 + langLen, p.size - 1 - langLen, charset), lang)
    }

    private fun parseUri(p: ByteArray): NfcContent? {
        if (p.isEmpty()) return null
        val prefix = URI_PREFIXES.getOrElse(p[0].toInt() and 0xFF) { "" }
        val uri = prefix + String(p, 1, p.size - 1, Charsets.UTF_8)
        return parseShortcut(uri) ?: NfcContent.Link(uri)
    }

    /** 能按 UTF-8 文本显示时返回前 200 个字符。 */
    private fun utf8OrNull(p: ByteArray): String? {
        if (p.isEmpty() || p.size > 8192) return null
        val s = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(p)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            return null
        }
        if (s.any { it.code < 32 && it != '\n' && it != '\r' && it != '\t' }) return null
        return s.take(200)
    }
}

/** 标签硬件信息的可读写法。 */
object TagNames {
    fun hex(bytes: ByteArray, sep: String = ":"): String = bytes.joinToString(sep) { "%02X".format(it) }

    fun tech(className: String): String = when (className.substringAfterLast('.')) {
        "NfcA" -> "NFC-A（ISO 14443-3A）"
        "NfcB" -> "NFC-B（ISO 14443-3B）"
        "NfcF" -> "NFC-F（FeliCa）"
        "NfcV" -> "NFC-V（ISO 15693）"
        "IsoDep" -> "ISO-DEP（ISO 14443-4）"
        "Ndef" -> "NDEF"
        "NdefFormatable" -> "可格式化为 NDEF"
        "MifareClassic" -> "MIFARE Classic"
        "MifareUltralight" -> "MIFARE Ultralight"
        "NfcBarcode" -> "NFC 条码"
        else -> className.substringAfterLast('.')
    }

    fun ndefType(type: String?): String? = when (type) {
        null -> null
        "org.nfcforum.ndef.type1" -> "NFC Forum Type 1"
        "org.nfcforum.ndef.type2" -> "NFC Forum Type 2（如 NTAG）"
        "org.nfcforum.ndef.type3" -> "NFC Forum Type 3"
        "org.nfcforum.ndef.type4" -> "NFC Forum Type 4"
        "com.nxp.ndef.mifareclassic" -> "MIFARE Classic"
        else -> type.substringAfterLast('.')
    }
}
