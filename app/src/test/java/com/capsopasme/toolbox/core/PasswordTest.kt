package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class PasswordTest {
    @Test
    fun everySelectedClassAppears() {
        val o = Password.Options(length = 6)
        repeat(3000) {
            val p = Password.generate(o)
            assertEquals(6, p.length)
            for (pool in Password.pools(o)) assertTrue("$p 缺少一类", p.any { it in pool })
        }
    }

    @Test
    fun onlyRequestedCharacters() {
        val o = Password.Options(length = 40, upper = false, symbols = false, excludeAmbiguous = true)
        repeat(500) {
            val p = Password.generate(o)
            assertTrue(p, p.all { it in Password.LOWER || it in Password.DIGITS })
            assertFalse(p, p.any { it in Password.AMBIGUOUS })
        }
    }

    @Test
    fun differentEachTime() {
        assertNotEquals(Password.generate(Password.Options()), Password.generate(Password.Options()))
    }

    @Test
    fun validity() {
        assertFalse(Password.isValid(Password.Options(lower = false, upper = false, digits = false, symbols = false)))
        assertFalse(Password.isValid(Password.Options(length = Password.MIN_LENGTH - 1)))
        assertFalse(Password.isValid(Password.Options(length = Password.MAX_LENGTH + 1)))
        assertTrue(Password.isValid(Password.Options(length = Password.MAX_LENGTH)))
    }

    @Test
    fun entropyIsExact() {
        val digitsOnly = Password.Options(length = 6, lower = false, upper = false, symbols = false)
        assertEquals(BigInteger.valueOf(1_000_000), Password.combinations(digitsOnly))
        assertEquals(6 * Math.log(10.0) / Math.log(2.0), Password.entropyBits(digitsOnly), 1e-9)
        // 两类字符、长度 2 的手算：全部 36^2，减去只有字母 26^2 和只有数字 10^2
        val two = Password.Options(length = 6, upper = false, symbols = false)
        val total = BigInteger.valueOf(36).pow(6) - BigInteger.valueOf(26).pow(6) - BigInteger.valueOf(10).pow(6)
        assertEquals(total, Password.combinations(two))
        assertTrue(Password.entropyBits(Password.Options(length = 64)) > 390)
    }
}
