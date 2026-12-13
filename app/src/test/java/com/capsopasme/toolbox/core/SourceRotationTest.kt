package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceRotationTest {
    private fun rotation() = SourceRotation(listOf(6, 1, 9), patience = 1000)

    @Test
    fun staysWhenSoundArrives() {
        val r = rotation()
        repeat(10) { assertFalse(r.onBlock(silent = false, samples = 500)) }
        assertEquals(6, r.current)
    }

    @Test
    fun triesEverySourceOnceThenWaitsOnTheFirst() {
        val r = rotation()
        val seen = mutableListOf(r.current)
        repeat(40) { if (r.onBlock(silent = true, samples = 500)) seen.add(r.current) }
        assertEquals(listOf(6, 1, 9, 6), seen)
    }

    @Test
    fun switchesOnlyAfterFullPatience() {
        val r = rotation()
        assertFalse(r.onBlock(true, 999))
        assertTrue(r.onBlock(true, 1))
        assertEquals(1, r.current)
    }

    @Test
    fun keepsAWorkingSourceWhenMutedLater() {
        val r = rotation()
        assertTrue(r.onBlock(true, 1000))
        assertFalse(r.onBlock(false, 500))
        repeat(20) { assertFalse(r.onBlock(true, 500)) }
        r.restart()
        assertEquals(1, r.current)
    }

    @Test
    fun startsOverIfNothingWasHeard() {
        val r = rotation()
        r.onBlock(true, 1000)
        r.restart()
        assertEquals(6, r.current)
        assertTrue(r.onBlock(true, 1000))
    }

    @Test
    fun skippingPastTheLastSourceStopsRotation() {
        val r = rotation()
        repeat(3) { r.skip() }
        assertEquals(6, r.current)
        assertFalse(r.onBlock(true, 5000))
    }
}
