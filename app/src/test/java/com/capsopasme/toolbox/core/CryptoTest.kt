package com.capsopasme.toolbox.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class CryptoTest {
    private val iter = 1000

    private fun expectKind(kind: TextCrypto.CryptoException.Kind, block: () -> Unit) {
        try {
            block()
            fail("应当抛出 CryptoException($kind)")
        } catch (e: TextCrypto.CryptoException) {
            assertEquals(kind, e.kind)
        }
    }

    private fun raw(token: String): ByteArray =
        Base64.getUrlDecoder().decode(token.removePrefix(TextCrypto.PREFIX))

    private fun token(raw: ByteArray): String =
        TextCrypto.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(raw)

    @Test
    fun pbkdf2_matchesJca() {
        val pwd = "pässwörd密码"
        val salt = ByteArray(16) { (it * 7 + 3).toByte() }
        val expected = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pwd.toCharArray(), salt, 2000, 256)).encoded
        val actual = TextCrypto.pbkdf2(pwd.toByteArray(Charsets.UTF_8), salt, 2000)
        assertArrayEquals(expected, actual)
    }

    @Test
    fun pbkdf2_singleIteration_matchesJca() {
        val salt = "salt".toByteArray()
        val expected = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec("passwd".toCharArray(), salt, 1, 256)).encoded
        assertArrayEquals(expected, TextCrypto.pbkdf2("passwd".toByteArray(), salt, 1))
    }

    @Test
    fun roundTrip_variousTexts() {
        val texts = listOf("", "a", "Hello, World!", "中文与 emoji 😀 混合", "line1\nline2\r\n\ttab", "x".repeat(10_000))
        for (t in texts) {
            val c = TextCrypto.encrypt(t, "密码123".toCharArray(), iter)
            assertTrue(c.startsWith(TextCrypto.PREFIX))
            assertEquals(t, TextCrypto.decrypt(c, "密码123".toCharArray()))
        }
    }

    @Test
    fun encrypt_isRandomized() {
        val a = TextCrypto.encrypt("same", "pw".toCharArray(), iter)
        val b = TextCrypto.encrypt("same", "pw".toCharArray(), iter)
        assertNotEquals(a, b)
    }

    @Test
    fun decrypt_ignoresWhitespaceInToken() {
        val c = TextCrypto.encrypt("hi", "pw".toCharArray(), iter)
        val spaced = c.chunked(20).joinToString("\n  ")
        assertEquals("hi", TextCrypto.decrypt(spaced, "pw".toCharArray()))
    }

    @Test
    fun wrongPassword_isAuthError() {
        val c = TextCrypto.encrypt("secret", "right".toCharArray(), iter)
        expectKind(TextCrypto.CryptoException.Kind.Auth) { TextCrypto.decrypt(c, "wrong".toCharArray()) }
    }

    @Test
    fun tamperedCiphertext_isAuthError() {
        val r = raw(TextCrypto.encrypt("secret message", "pw".toCharArray(), iter))
        r[r.size - 1] = (r[r.size - 1].toInt() xor 1).toByte()
        expectKind(TextCrypto.CryptoException.Kind.Auth) { TextCrypto.decrypt(token(r), "pw".toCharArray()) }
    }

    @Test
    fun tamperedSalt_isAuthError() {
        val r = raw(TextCrypto.encrypt("secret message", "pw".toCharArray(), iter))
        r[10] = (r[10].toInt() xor 0x40).toByte()
        expectKind(TextCrypto.CryptoException.Kind.Auth) { TextCrypto.decrypt(token(r), "pw".toCharArray()) }
    }

    @Test
    fun badInputs_areFormatErrors() {
        expectKind(TextCrypto.CryptoException.Kind.Format) { TextCrypto.decrypt("hello", "pw".toCharArray()) }
        expectKind(TextCrypto.CryptoException.Kind.Format) { TextCrypto.decrypt("TBX1.!!!", "pw".toCharArray()) }
        expectKind(TextCrypto.CryptoException.Kind.Format) { TextCrypto.decrypt("TBX1.AAAA", "pw".toCharArray()) }
        val c = TextCrypto.encrypt("abc", "pw".toCharArray(), iter)
        expectKind(TextCrypto.CryptoException.Kind.Format) { TextCrypto.decrypt(c.dropLast(30), "pw".toCharArray()) }
    }

    @Test
    fun unsupportedVersionAndIterations() {
        val base = raw(TextCrypto.encrypt("abc", "pw".toCharArray(), iter))
        val v = base.copyOf().also { it[2] = 9 }
        expectKind(TextCrypto.CryptoException.Kind.Unsupported) { TextCrypto.decrypt(token(v), "pw".toCharArray()) }
        val bomb = base.copyOf().also { it[4] = 0x7f; it[5] = 0xff.toByte(); it[6] = 0xff.toByte(); it[7] = 0xff.toByte() }
        expectKind(TextCrypto.CryptoException.Kind.Unsupported) { TextCrypto.decrypt(token(bomb), "pw".toCharArray()) }
        val zero = base.copyOf().also { it[4] = 0; it[5] = 0; it[6] = 0; it[7] = 0 }
        expectKind(TextCrypto.CryptoException.Kind.Unsupported) { TextCrypto.decrypt(token(zero), "pw".toCharArray()) }
    }

    @Test
    fun looksEncrypted() {
        assertTrue(TextCrypto.looksEncrypted("TBX1.abcdef"))
        assertTrue(TextCrypto.looksEncrypted("  \nTBX1.abcdef"))
        assertFalse(TextCrypto.looksEncrypted("hello"))
        assertFalse(TextCrypto.looksEncrypted(""))
    }

    @Test
    fun invisibleCharactersInPastedTokenAreIgnored() {
        val token = TextCrypto.encrypt("零宽字符", "pw".toCharArray(), iterations = 1000)
        val dirty = "\uFEFF" + token.substring(0, 8) + "\u200B\n " + token.substring(8) + "\u2060"
        org.junit.Assert.assertTrue(TextCrypto.looksEncrypted(dirty))
        org.junit.Assert.assertEquals("零宽字符", TextCrypto.decrypt(dirty, "pw".toCharArray()))
    }
}
