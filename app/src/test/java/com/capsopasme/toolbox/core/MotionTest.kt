package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test
    fun normalize360() {
        assertEquals(350f, Motion.normalize360(-10f), 1e-4f)
        assertEquals(0f, Motion.normalize360(360f), 1e-4f)
        assertEquals(10f, Motion.normalize360(730f), 1e-4f)
        assertEquals(0f, Motion.normalize360(0f), 1e-4f)
    }

    @Test
    fun wrapDiff() {
        assertEquals(20f, Motion.wrapDiff(10f, 350f), 1e-4f)
        assertEquals(-20f, Motion.wrapDiff(350f, 10f), 1e-4f)
        assertEquals(180f, Motion.wrapDiff(180f, 0f), 1e-4f)
        assertEquals(180f, Motion.wrapDiff(0f, 180f), 1e-4f)
        assertEquals(0f, Motion.wrapDiff(90f, 90f), 1e-4f)
        assertEquals(-90f, Motion.wrapDiff(0f, 90f), 1e-4f)
    }

    @Test
    fun flatDetectionHasHysteresis() {
        val g = 9.81f
        // 45° 左右倾斜：cos ≈ 0.707，无论之前状态都判为非平放
        assertFalse(Motion.isFlat(true, g * 0.7071f, 0f, g * 0.7071f))
        assertFalse(Motion.isFlat(false, g * 0.7071f, 0f, g * 0.7071f))
        // 约 30° 倾斜：cos ≈ 0.866，处在滞回带内：保持原状态
        assertTrue(Motion.isFlat(true, g * 0.5f, 0f, g * 0.866f))
        assertFalse(Motion.isFlat(false, g * 0.5f, 0f, g * 0.866f))
        // 几乎水平：两种状态都判为平放
        assertTrue(Motion.isFlat(true, 0f, 0f, g))
        assertTrue(Motion.isFlat(false, 0f, 0f, g))
        // 屏幕朝下同样算平放
        assertTrue(Motion.isFlat(false, 0f, 0f, -g))
        // 零向量保持原状态
        assertTrue(Motion.isFlat(true, 0f, 0f, 0f))
        assertFalse(Motion.isFlat(false, 0f, 0f, 0f))
    }

    @Test
    fun flatTilt() {
        assertEquals(0f, Motion.flatRoll(0f, 9.81f), 1e-3f)
        assertEquals(45f, Motion.flatRoll(9.81f, 9.81f), 1e-3f)
        assertEquals(-45f, Motion.flatPitch(-9.81f, 9.81f), 1e-3f)
        // 屏幕朝下时倾角同样可读
        assertEquals(45f, Motion.flatRoll(9.81f, -9.81f), 1e-3f)
    }

    @Test
    fun uprightHorizon() {
        assertEquals(0f, Motion.horizonAngle(0f, 9.81f), 1e-3f)
        assertEquals(90f, Motion.horizonAngle(9.81f, 0f), 1e-3f)
        assertEquals(-90f, Motion.horizonAngle(-9.81f, 0f), 1e-3f)
        assertEquals(180f, Math.abs(Motion.horizonAngle(0f, -9.81f)), 1e-3f)
    }

    @Test
    fun rightAngleError() {
        assertEquals(0f, Motion.nearestRightAngleError(0f), 1e-4f)
        assertEquals(-1f, Motion.nearestRightAngleError(89f), 1e-4f)
        assertEquals(1f, Motion.nearestRightAngleError(91f), 1e-4f)
        assertEquals(2f, Motion.nearestRightAngleError(-178f), 1e-4f)
        assertEquals(-44f, Motion.nearestRightAngleError(-44f), 1e-4f)
        for (d in -180..180) assertTrue(Math.abs(Motion.nearestRightAngleError(d.toFloat())) <= 45.0001f)
    }

    @Test
    fun headingFromRotationMatrix() {
        // 平放、机顶指向正东（azimuth = 90°）
        val east = floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
        assertEquals(90f, Motion.heading(east, true), 1e-3f)
        // 平放、机顶指向正北
        val north = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        assertEquals(0f, Motion.heading(north, true), 1e-3f)
        // 竖持（机顶朝天）、后摄朝北：设备 x→东，y→天，z→南
        val upright = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        val h = Motion.heading(upright, false)
        assertTrue("heading=$h", h < 1e-3f || h > 359.999f)
        // 竖持且后摄朝东：绕竖直轴顺时针转 90°
        val uprightEast = floatArrayOf(0f, 0f, -1f, -1f, 0f, 0f, 0f, 1f, 0f)
        assertEquals(90f, Motion.heading(uprightEast, false), 1e-3f)
    }

    @Test
    fun compassFlatHysteresis() {
        assertTrue(Motion.compassFlat(false, 0.9f))
        assertFalse(Motion.compassFlat(false, 0.65f))
        assertTrue(Motion.compassFlat(true, 0.65f))
        assertFalse(Motion.compassFlat(true, 0.3f))
        assertTrue(Motion.compassFlat(true, -0.9f))
    }

    @Test
    fun cardinal() {
        assertEquals("北", Motion.cardinal(0f))
        assertEquals("北", Motion.cardinal(22.4f))
        assertEquals("东北", Motion.cardinal(22.6f))
        assertEquals("东", Motion.cardinal(90f))
        assertEquals("南", Motion.cardinal(180f))
        assertEquals("西", Motion.cardinal(270f))
        assertEquals("西北", Motion.cardinal(315f))
        assertEquals("北", Motion.cardinal(359f))
        assertEquals("北", Motion.cardinal(-10f))
    }

    @Test
    fun screenAxesFollowDisplayRotation() {
        // 机身 +x 这个方向，在各个画面旋转下落在画面的哪边
        val expected = listOf(1f to 0f, 0f to 1f, -1f to 0f, 0f to -1f)
        for ((rotation, e) in expected.withIndex()) {
            assertEquals(e.first, Motion.screenX(1f, 0f, rotation), 0f)
            assertEquals(e.second, Motion.screenY(1f, 0f, rotation), 0f)
        }
        // 旋转只换方向，不改长度和相互垂直
        for (rotation in 0..3) {
            val x = Motion.screenX(3f, 4f, rotation)
            val y = Motion.screenY(3f, 4f, rotation)
            assertEquals(25f, x * x + y * y, 1e-4f)
        }
    }

    @Test
    fun compassUsesTheTopOfThePicture() {
        // 平放、机顶朝北：设备坐标系与世界坐标系重合
        val r = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        assertEquals(0f, Motion.heading(r, true, 0), 1e-3f)
        // 手机逆时针横过来（rotation 1）：画面上方是机身右侧，指向东
        assertEquals(90f, Motion.heading(r, true, 1), 1e-3f)
        assertEquals(180f, Motion.heading(r, true, 2), 1e-3f)
        assertEquals(270f, Motion.heading(r, true, 3), 1e-3f)
    }
}
