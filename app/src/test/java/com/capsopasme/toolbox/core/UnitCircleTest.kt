package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sqrt

class UnitCircleTest {
    /** 把精确写法算回数值，验证表里没有写错。 */
    private fun eval(s: String): Double {
        var t = s
        var sign = 1.0
        if (t.startsWith("−")) {
            sign = -1.0
            t = t.substring(1)
        }
        val v = when (t) {
            "0" -> 0.0
            "1" -> 1.0
            "1/2" -> 0.5
            "√2/2" -> sqrt(2.0) / 2
            "√3/2" -> sqrt(3.0) / 2
            "√3/3" -> sqrt(3.0) / 3
            "√3" -> sqrt(3.0)
            "(√6−√2)/4" -> (sqrt(6.0) - sqrt(2.0)) / 4
            "(√6+√2)/4" -> (sqrt(6.0) + sqrt(2.0)) / 4
            "2−√3", "(2−√3)" -> 2 - sqrt(3.0)
            "2+√3", "(2+√3)" -> 2 + sqrt(3.0)
            else -> error("未知写法 $s")
        }
        return sign * v
    }

    @Test
    fun exactValuesMatchMath() {
        for (deg in 0 until 360 step 15) {
            val d = deg.toDouble()
            assertEquals("sin $deg", UnitCircle.sinOf(d), eval(UnitCircle.exactSin(deg)), 1e-12)
            assertEquals("cos $deg", UnitCircle.cosOf(d), eval(UnitCircle.exactCos(deg)), 1e-12)
            val tan = UnitCircle.exactTan(deg)
            if (deg % 180 == 90) {
                assertNull(tan)
                assertNull(UnitCircle.tanOf(d))
            } else {
                assertEquals("tan $deg", UnitCircle.tanOf(d)!!, eval(tan!!), 1e-9)
            }
        }
    }

    @Test
    fun radians() {
        assertEquals("0", UnitCircle.exactRadian(0))
        assertEquals("π/12", UnitCircle.exactRadian(15))
        assertEquals("π/6", UnitCircle.exactRadian(30))
        assertEquals("π/2", UnitCircle.exactRadian(90))
        assertEquals("5π/12", UnitCircle.exactRadian(75))
        assertEquals("π", UnitCircle.exactRadian(180))
        assertEquals("5π/4", UnitCircle.exactRadian(225))
        assertEquals("23π/12", UnitCircle.exactRadian(345))
        for (deg in 0 until 360 step 15) {
            val s = UnitCircle.exactRadian(deg)
            val parts = s.split("/")
            val v = if (s == "0") 0.0 else {
                val n = parts[0].removeSuffix("π").ifEmpty { "1" }.toInt()
                n * PI / (parts.getOrNull(1)?.toInt() ?: 1)
            }
            assertEquals(Math.toRadians(deg.toDouble()), v, 1e-12)
        }
    }

    @Test
    fun anglesAndSnapping() {
        assertEquals(0.0, UnitCircle.angleOf(10.0, 0.0), 1e-9)
        assertEquals(90.0, UnitCircle.angleOf(0.0, -10.0), 1e-9)   // 屏幕向上
        assertEquals(180.0, UnitCircle.angleOf(-10.0, 0.0), 1e-9)
        assertEquals(270.0, UnitCircle.angleOf(0.0, 10.0), 1e-9)
        assertEquals(30.0, UnitCircle.snap(32.9), 1e-9)
        assertEquals(37.0, UnitCircle.snap(37.0), 1e-9)
        assertEquals(0.0, UnitCircle.snap(358.0), 1e-9)
        assertEquals(350.0, UnitCircle.normalize(-10.0), 1e-9)
        assertEquals(45, UnitCircle.special(45.0))
        assertEquals(0, UnitCircle.special(360.0))
        assertNull(UnitCircle.special(45.4))
        assertEquals("第二象限", UnitCircle.region(120.0))
        assertEquals("y 轴负半轴", UnitCircle.region(270.0))
        assertEquals("0.0000", UnitCircle.decimal(-1e-9))
        assertEquals("−0.5000", UnitCircle.decimal(-0.5))
    }
}
