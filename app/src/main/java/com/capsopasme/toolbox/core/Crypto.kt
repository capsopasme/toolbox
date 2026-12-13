package com.capsopasme.toolbox.core

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 字符串加解密：PBKDF2-HMAC-SHA256 派生密钥 + AES-256-GCM。
 *
 * 密文格式（Base64URL，无填充，前缀 `TBX1.`）：
 *   头部 24 字节 = 'T' 'B' | 版本(1) | KDF(0=PBKDF2-SHA256) | 迭代次数(4,BE) | 盐(16)
 *   随机数 IV 12 字节
 *   密文 + 128 位认证标签
 * 头部整体作为 GCM 的附加认证数据（AAD），篡改头部同样会导致解密失败。
 */
object TextCrypto {
    const val PREFIX = "TBX1."
    const val DEFAULT_ITERATIONS = 600_000

    private const val MAX_ITERATIONS = 10_000_000
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val HEADER_LEN = 24
    private const val TAG_LEN = 16

    class CryptoException(val kind: Kind, message: String) : Exception(message) {
        enum class Kind { Format, Unsupported, Auth }
    }

    /** 聊天软件转发时常混进换行和看不见的零宽字符，比对前一律去掉。 */
    private fun isNoise(c: Char): Boolean = c.isWhitespace() || c.category == CharCategory.FORMAT

    fun looksEncrypted(s: String): Boolean = s.dropWhile(::isNoise).startsWith(PREFIX)

    /** 自实现的 PBKDF2（输出长度 = HMAC-SHA256 的 32 字节，只有一个分组），底层 HMAC 走系统原生实现，比纯 Java 的 PBKDF2 快得多。 */
    fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        require(password.isNotEmpty()) { "empty password" }
        require(iterations >= 1) { "iterations" }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        mac.update(salt)
        mac.update(byteArrayOf(0, 0, 0, 1))
        val u = mac.doFinal()
        val t = u.copyOf()
        for (i in 1 until iterations) {
            // 原地写回同一个缓冲区，几十万次迭代不再各分配一个数组
            mac.update(u)
            mac.doFinal(u, 0)
            for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
        }
        java.util.Arrays.fill(u, 0)
        return t
    }

    private fun utf8(chars: CharArray): ByteArray {
        val bb = Charsets.UTF_8.encode(CharBuffer.wrap(chars))
        val out = ByteArray(bb.remaining())
        bb.get(out)
        if (bb.hasArray()) java.util.Arrays.fill(bb.array(), 0)
        return out
    }

    fun encrypt(
        plain: String,
        password: CharArray,
        iterations: Int = DEFAULT_ITERATIONS,
        rnd: SecureRandom = SecureRandom(),
    ): String {
        val pwd = utf8(password)
        val salt = ByteArray(SALT_LEN).also { rnd.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { rnd.nextBytes(it) }
        val header = ByteArray(HEADER_LEN)
        header[0] = 0x54
        header[1] = 0x42
        header[2] = 1
        header[3] = 0
        ByteBuffer.wrap(header, 4, 4).putInt(iterations)
        System.arraycopy(salt, 0, header, 8, SALT_LEN)
        var key: ByteArray? = null
        try {
            key = pbkdf2(pwd, salt, iterations)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LEN * 8, iv))
            c.updateAAD(header)
            val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
            val out = ByteArray(HEADER_LEN + IV_LEN + ct.size)
            System.arraycopy(header, 0, out, 0, HEADER_LEN)
            System.arraycopy(iv, 0, out, HEADER_LEN, IV_LEN)
            System.arraycopy(ct, 0, out, HEADER_LEN + IV_LEN, ct.size)
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out)
        } finally {
            key?.fill(0)
            pwd.fill(0)
        }
    }

    fun decrypt(token: String, password: CharArray): String {
        val t = token.filterNot(::isNoise)
        if (!t.startsWith(PREFIX)) throw CryptoException(CryptoException.Kind.Format, "不是本工具生成的密文")
        val raw = try {
            Base64.getUrlDecoder().decode(t.substring(PREFIX.length))
        } catch (e: IllegalArgumentException) {
            throw CryptoException(CryptoException.Kind.Format, "密文已损坏（Base64 无效）")
        }
        if (raw.size < HEADER_LEN + IV_LEN + TAG_LEN) throw CryptoException(CryptoException.Kind.Format, "密文太短或已被截断")
        if (raw[0] != 0x54.toByte() || raw[1] != 0x42.toByte()) throw CryptoException(CryptoException.Kind.Format, "不是本工具生成的密文")
        if (raw[2] != 1.toByte() || raw[3] != 0.toByte()) throw CryptoException(CryptoException.Kind.Unsupported, "密文版本不受支持")
        val iterations = ByteBuffer.wrap(raw, 4, 4).int
        if (iterations < 1 || iterations > MAX_ITERATIONS) throw CryptoException(CryptoException.Kind.Unsupported, "密文参数异常")
        val header = raw.copyOfRange(0, HEADER_LEN)
        val salt = raw.copyOfRange(8, 8 + SALT_LEN)
        val iv = raw.copyOfRange(HEADER_LEN, HEADER_LEN + IV_LEN)
        val pwd = utf8(password)
        var key: ByteArray? = null
        try {
            key = pbkdf2(pwd, salt, iterations)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LEN * 8, iv))
            c.updateAAD(header)
            val plain = c.doFinal(raw, HEADER_LEN + IV_LEN, raw.size - HEADER_LEN - IV_LEN)
            return String(plain, Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw CryptoException(CryptoException.Kind.Auth, "密码错误，或密文已被修改")
        } catch (e: BadPaddingException) {
            throw CryptoException(CryptoException.Kind.Auth, "密码错误，或密文已被修改")
        } finally {
            key?.fill(0)
            pwd.fill(0)
        }
    }
}
