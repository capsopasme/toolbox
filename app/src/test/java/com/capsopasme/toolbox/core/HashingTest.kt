package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class HashingTest {
    private val all = HashAlgo.entries

    private fun digest(bytes: ByteArray, buf: Int = 256 * 1024) =
        Hashing.digest(ByteArrayInputStream(bytes), all, buf)

    @Test
    fun knownVectors_abc() {
        val r = digest("abc".toByteArray())
        assertEquals("900150983cd24fb0d6963f7d28e17f72", r[HashAlgo.MD5])
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", r[HashAlgo.SHA1])
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", r[HashAlgo.SHA256])
        assertEquals(
            "cb00753f45a35e8bb5a03d699ac65007272c32ab0eded1631a8b605a43ff5bed8086072ba1e7cc2358baeca134c825a7",
            r[HashAlgo.SHA384],
        )
        assertEquals(
            "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f",
            r[HashAlgo.SHA512],
        )
        assertEquals("352441c2", r[HashAlgo.CRC32])
    }

    @Test
    fun emptyInput() {
        val r = digest(ByteArray(0))
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", r[HashAlgo.MD5])
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", r[HashAlgo.SHA256])
        assertEquals("00000000", r[HashAlgo.CRC32])
    }

    @Test
    fun smallBufferGivesSameResultAsDirect() {
        val data = ByteArray(1_000_003) { (it * 31 + 7).toByte() }
        val expected = MessageDigest.getInstance("SHA-256").digest(data)
        val r = digest(data, buf = 777)
        assertEquals(Hashing.hex(expected), r[HashAlgo.SHA256])
    }

    @Test
    fun onChunkReportsMonotonicTotal() {
        val data = ByteArray(10_000)
        var last = 0L
        var calls = 0
        Hashing.digest(ByteArrayInputStream(data), listOf(HashAlgo.SHA256), 1024) { total ->
            assertTrue(total > last)
            last = total
            calls++
        }
        assertEquals(10_000L, last)
        assertEquals(10, calls)
    }

    @Test
    fun hexLengthsMatchEnum() {
        val r = digest("x".toByteArray())
        for (a in all) assertEquals(a.label, a.hexLen, r[a]!!.length)
    }

    @Test
    fun extractHash_variousFormats() {
        val h = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(h, Hashing.extractHash(h))
        assertEquals(h, Hashing.extractHash("  " + h.uppercase() + "\n"))
        assertEquals(h, Hashing.extractHash("sha256:$h"))
        assertEquals(h, Hashing.extractHash("$h  app-release.apk"))
        val colon = h.chunked(2).joinToString(":").uppercase()
        assertEquals(h, Hashing.extractHash(colon))
        assertEquals("", Hashing.extractHash("hello world"))
    }

    @Test
    fun compare_results() {
        val r = digest("abc".toByteArray())
        val sha256 = r[HashAlgo.SHA256]!!
        assertEquals(Hashing.Match.Equal(HashAlgo.SHA256), Hashing.compare(sha256.uppercase(), r))
        assertEquals(Hashing.Match.Equal(HashAlgo.MD5), Hashing.compare("MD5: 900150983CD24FB0D6963F7D28E17F72", r))
        val wrong = "0".repeat(64)
        assertEquals(Hashing.Match.Different(HashAlgo.SHA256), Hashing.compare(wrong, r))
        assertEquals(Hashing.Match.Unknown, Hashing.compare("abcdef0123456789abc", r))
        assertEquals(Hashing.Match.Unknown, Hashing.compare("not a hash", r))
        assertEquals(Hashing.Match.None, Hashing.compare("   ", r))
    }

    @Test
    fun otherHexRunsInTheLineDoNotWin() {
        val r = digest("abc".toByteArray())
        val sha = r[HashAlgo.SHA256]!!
        val bsd = "SHA256 (ubuntu-20241212.iso) = $sha"
        assertEquals(sha, Hashing.extractHash(bsd))
        assertEquals(Hashing.Match.Equal(HashAlgo.SHA256), Hashing.compare(bsd, r))
        // CRC32 和日期一样长：哪一段对得上就算哪一段
        assertEquals(Hashing.Match.Equal(HashAlgo.CRC32), Hashing.compare("backup_20241212.zip 352441C2", r))
        // 长的那段对不上时不能因为别处碰上一个短的就算通过
        val bad = "${"0".repeat(64)}  MD5=${r[HashAlgo.MD5]}"
        assertEquals(Hashing.Match.Different(HashAlgo.SHA256), Hashing.compare(bad, r))
    }
}
