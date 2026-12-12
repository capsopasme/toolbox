package com.capsopasme.toolbox.core

import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32

enum class HashAlgo(val label: String, val jca: String?, val hexLen: Int) {
    MD5("MD5", "MD5", 32),
    SHA1("SHA-1", "SHA-1", 40),
    SHA256("SHA-256", "SHA-256", 64),
    SHA384("SHA-384", "SHA-384", 96),
    SHA512("SHA-512", "SHA-512", 128),
    CRC32("CRC32", null, 8),
}

object Hashing {
    private val HEX = "0123456789abcdef".toCharArray()

    fun hex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX[v ushr 4]
            out[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(out)
    }

    /**
     * 单次遍历同时计算多个摘要，返回小写十六进制。
     * [onChunk] 每读一块调用一次（参数为已读字节数），可在其中检查取消/刷新进度。
     */
    fun digest(
        input: InputStream,
        algos: Collection<HashAlgo>,
        bufferSize: Int = 256 * 1024,
        onChunk: (Long) -> Unit = {},
    ): Map<HashAlgo, String> {
        val mds = LinkedHashMap<HashAlgo, MessageDigest>()
        var crc: CRC32? = null
        for (a in algos) {
            if (a == HashAlgo.CRC32) crc = CRC32() else mds[a] = MessageDigest.getInstance(a.jca!!)
        }
        val buf = ByteArray(bufferSize)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) continue
            for (md in mds.values) md.update(buf, 0, n)
            crc?.update(buf, 0, n)
            total += n
            onChunk(total)
        }
        val result = LinkedHashMap<HashAlgo, String>()
        for (a in algos) {
            result[a] = if (a == HashAlgo.CRC32) String.format("%08x", crc!!.value) else hex(mds.getValue(a).digest())
        }
        return result
    }

    private val PAIRS = Regex("^([0-9a-f]{2}[: -])+[0-9a-f]{2}$")
    private val RUN = Regex("[0-9a-f]{8,}")

    private fun hexRuns(s: String): List<String> {
        val t = s.trim().lowercase()
        if (PAIRS.matches(t)) return listOf(t.filter { it in '0'..'9' || it in 'a'..'f' })
        return RUN.findAll(t).map { it.value }.toList()
    }

    /**
     * 从用户粘贴的内容里提取十六进制摘要（支持 `sha256:xxx`、`AA:BB:..`、校验文件的一行）。
     * 一行里可能还有别的十六进制串（文件名里的日期等），优先取长度像摘要的、最长的那段。
     */
    fun extractHash(s: String): String = pick(hexRuns(s))

    private fun pick(runs: List<String>): String {
        val known = runs.filter { run -> HashAlgo.entries.any { it.hexLen == run.length } }
        return known.ifEmpty { runs }.maxByOrNull { it.length } ?: ""
    }

    sealed interface Match {
        data object None : Match
        data class Equal(val algo: HashAlgo) : Match
        data class Different(val algo: HashAlgo) : Match
        data object Unknown : Match
    }

    /** 把用户给的期望值与已算出的摘要比对。 */
    fun compare(expectedRaw: String, computed: Map<HashAlgo, String>): Match {
        val runs = hexRuns(expectedRaw)
        val h = pick(runs)
        if (h.isEmpty()) return if (expectedRaw.isBlank()) Match.None else Match.Unknown
        computed.entries.firstOrNull { e -> runs.any { it.length == h.length && it == e.value } }
            ?.let { return Match.Equal(it.key) }
        computed.entries.firstOrNull { it.key.hexLen == h.length }?.let { return Match.Different(it.key) }
        computed.entries.firstOrNull { it.value in runs }?.let { return Match.Equal(it.key) }
        return Match.Unknown
    }
}
