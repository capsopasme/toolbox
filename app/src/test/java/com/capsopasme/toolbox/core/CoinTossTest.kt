package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CoinTossTest {
    private val cases = listOf(true, false).flatMap { a -> listOf(true, false).flatMap { b -> (4..5).map { Triple(a, b, it) } } }

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    @Test
    fun startsFromTheOldFaceAndRestsOnTheResult() {
        for ((from, to, spins) in cases) {
            val t = CoinToss(from, to, spins, 1.4f)
            val a = CoinPose()
            val b = CoinPose()
            t.pose(0f, a)
            CoinToss.rest(from, b)
            assertTrue(dot(a.n, b.n) > 0.9999f && dot(a.u, b.u) > 0.9999f && abs(a.z - b.z) < 1e-4)
            t.pose(CoinToss.TOTAL - 1e-4f, a)
            CoinToss.rest(to, b)
            assertTrue("$from→$to", dot(a.n, b.n) > 0.9999f && dot(a.v, b.v) > 0.9999f && abs(a.z - b.z) < 1e-2)
            assertEquals(if (to) 1f else -1f, b.n[2], 0f)
        }
    }

    @Test
    fun motionIsContinuousRigidAndNeverEntersTheTable() {
        val p = CoinPose()
        for ((from, to, spins) in cases) {
            val t = CoinToss(from, to, spins, 1.45f)
            var lastZ = Float.NaN
            var lastN = floatArrayOf(0f, 0f, 0f)
            var top = 0f
            val dt = 1f / 240
            for (i in 0..(CoinToss.TOTAL / dt).toInt() + 2) {
                t.pose(i * dt, p)
                assertTrue("第 $i 帧穿桌", p.z >= CoinToss.touch(p) - 1e-3f)
                for (a in listOf(p.u, p.v, p.n)) assertEquals(1f, dot(a, a), 1e-3f)
                assertEquals(0f, dot(p.u, p.v), 1e-3f)
                assertEquals(0f, dot(p.v, p.n), 1e-3f)
                // 右手系：u × v = n
                assertEquals(p.n[2], p.u[0] * p.v[1] - p.u[1] * p.v[0], 1e-3f)
                if (!lastZ.isNaN()) {
                    assertTrue("高度跳变 $lastZ→${p.z} @${i * dt}", abs(p.z - lastZ) < 0.07f)
                    assertTrue("朝向跳变 @${i * dt}", dot(lastN, p.n) > 0.97f)
                }
                lastZ = p.z
                lastN = p.n.copyOf()
                top = maxOf(top, p.z)
            }
            assertTrue("$top", top in 1.3f..1.75f)
        }
    }
}
