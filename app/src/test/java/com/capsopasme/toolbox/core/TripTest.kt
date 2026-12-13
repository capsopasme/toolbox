package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripTest {
    private val perDegLat = 111_195.0

    private fun fix(sec: Double, meters: Double, speed: Float?, acc: Float? = 5f, spdAcc: Float? = 0.3f) =
        Fix((sec * 1000).toLong(), 30.0 + meters / perDegLat, 120.0, acc, speed, spdAcc)

    @Test
    fun steadyDrive() {
        val t = Trip()
        for (s in 0..100) t.add(fix(s.toDouble(), s * 20.0, 20f))
        assertEquals(20.0, t.speed!!, 1e-9)
        assertEquals(20.0, t.maxSpeed, 1e-9)
        assertEquals(2000.0, t.distance, 1e-6)
        assertEquals(100_000L, t.movingMs)
        assertEquals(20.0, t.averageSpeed, 1e-9)
    }

    @Test
    fun standingStillAccumulatesNothing() {
        val t = Trip()
        for (s in 0..60) t.add(fix(s.toDouble(), (s % 3).toDouble(), 0.3f))
        assertEquals(0.0, t.speed!!, 0.0)
        assertEquals(0.0, t.distance, 0.0)
        assertEquals(0L, t.movingMs)
        assertEquals(0.0, t.averageSpeed, 0.0)
    }

    @Test
    fun poorFixesAreIgnored() {
        val t = Trip()
        t.add(fix(0.0, 0.0, 10f))
        t.add(fix(1.0, 500.0, 90f, acc = 120f))
        assertNull(t.speed)
        t.add(fix(2.0, 20.0, 10f, acc = null))
        t.add(fix(3.0, 30.0, 10f))
        assertEquals(30.0, t.distance, 1e-6)
        assertEquals(10.0, t.maxSpeed, 1e-9)
    }

    @Test
    fun spikesDoNotSetMaxSpeed() {
        val t = Trip()
        t.add(fix(0.0, 0.0, 10f))
        t.add(fix(1.0, 10.0, 60f, spdAcc = 12f))
        t.add(fix(2.0, 20.0, 55f, acc = 40f))
        assertEquals(10.0, t.maxSpeed, 1e-9)
    }

    @Test
    fun pauseDoesNotCountTheJump() {
        val t = Trip()
        t.add(fix(0.0, 0.0, 10f))
        t.add(fix(1.0, 10.0, 10f))
        t.pause()
        assertNull(t.speed)
        t.add(fix(600.0, 30_000.0, 10f))
        t.add(fix(601.0, 30_010.0, 10f))
        assertEquals(20.0, t.distance, 1e-6)
        t.reset()
        assertEquals(0.0, t.distance, 0.0)
        assertEquals(0.0, t.maxSpeed, 0.0)
    }

    @Test
    fun tunnelGapUsesStraightLine() {
        val t = Trip()
        t.add(fix(0.0, 0.0, 20f))
        t.add(fix(30.0, 600.0, 20f))
        assertEquals(600.0, t.distance, 1.0)
        // 不可能的跳变不算
        t.add(fix(40.0, 50_000.0, 20f))
        assertEquals(600.0, t.distance, 1.0)
    }

    @Test
    fun speedDerivedWhenMissingAndTimeGoingBackIgnored() {
        val t = Trip()
        t.add(fix(0.0, 0.0, null))
        assertNull(t.speed)
        t.add(fix(1.0, 15.0, null))
        assertEquals(15.0, t.speed!!, 0.1)
        t.add(fix(0.5, 900.0, 99f))
        assertEquals(15.0, t.speed!!, 0.1)
    }

    @Test
    fun formatting() {
        assertEquals("00:00", Trip.duration(0))
        assertEquals("02:05", Trip.duration(125_000))
        assertEquals("1:00:01", Trip.duration(3_601_000))
        assertEquals("北", Trip.direction(0f))
        assertEquals("北", Trip.direction(359f))
        assertEquals("东北", Trip.direction(45f))
        assertEquals("西", Trip.direction(-90f))
        assertEquals(36.0, SpeedUnit.Kmh.speed(10.0), 1e-9)
        assertEquals(22.369, SpeedUnit.Mph.speed(10.0), 1e-3)
        assertEquals(19.438, SpeedUnit.Knot.speed(10.0), 1e-3)
        assertEquals(1.0, SpeedUnit.Mph.distance(1609.344), 1e-12)
    }

    @Test
    fun driftWithinTheReportedSpeedErrorIsStill() {
        val t = Trip()
        for (s in 0..30) t.add(fix(s.toDouble(), (s % 3).toDouble(), 1.2f, acc = 20f, spdAcc = 1.5f))
        assertEquals(0.0, t.speed!!, 0.0)
        assertEquals(0.0, t.distance, 0.0)
        // 高速时误差再大也不按静止处理
        t.add(fix(31.0, 20.0, 20f, spdAcc = 25f))
        assertEquals(20.0, t.speed!!, 1e-9)
    }

    @Test
    fun waitingBeforeAGapIsNotMovingTime() {
        val t = Trip()
        t.add(fix(0.0, 0.0, 0f))
        t.add(fix(120.0, 100.0, 10f))       // 停了两分钟（期间丢星），开出 100 米后收到信号
        assertEquals(100.0, t.distance, 1.0)
        assertEquals(10_000.0, t.movingMs.toDouble(), 100.0)
    }
}
