package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class UnitsTest {
    private fun conv(cat: String, v: Double, from: String, to: String): Double {
        val c = Units.categories.first { it.id == cat }
        return Units.convert(v, c.unit(from), c.unit(to))
    }

    private fun assertClose(expected: Double, actual: Double, rel: Double = 1e-9) {
        val tol = maxOf(abs(expected) * rel, 1e-12)
        assertTrue("expected $expected but was $actual", abs(expected - actual) <= tol)
    }

    @Test
    fun length() {
        assertClose(1000.0, conv("length", 1.0, "km", "m"))
        assertClose(1.609344, conv("length", 1.0, "mi", "km"))
        assertClose(2.54, conv("length", 1.0, "in", "cm"))
        assertClose(500.0, conv("length", 1.0, "li", "m"))
        assertClose(100.0, conv("length", 3.0, "chi", "cm"))   // 3 尺 = 1 米
    }

    @Test
    fun temperature() {
        assertClose(212.0, conv("temp", 100.0, "c", "f"))
        assertClose(-40.0, conv("temp", -40.0, "c", "f"))
        assertClose(0.0, conv("temp", 32.0, "f", "c"), 1e-9)
        assertClose(-273.15, conv("temp", 0.0, "k", "c"))
        assertClose(373.15, conv("temp", 100.0, "c", "k"))
        assertClose(80.0, conv("temp", 100.0, "c", "re"))
        assertClose(491.67, conv("temp", 0.0, "c", "r"), 1e-9)
    }

    @Test
    fun marketUnits() {
        assertClose(0.5, conv("mass", 1.0, "jin", "kg"))
        assertClose(500.0, conv("mass", 1.0, "jin", "g"))
        assertClose(10.0, conv("mass", 1.0, "jin", "liang"))
        assertClose(10000.0 / 15.0, conv("area", 1.0, "mu", "m2"))
    }

    @Test
    fun dataAndTime() {
        assertClose(1024.0, conv("data", 1.0, "kib", "b"))
        assertClose(8.0, conv("data", 1.0, "b", "bit"))
        assertClose(3600.0, conv("time", 1.0, "h", "s"))
        assertClose(1440.0, conv("time", 1.0, "d", "min"))
    }

    @Test
    fun everyCategoryIsConsistent() {
        for (cat in Units.categories) {
            val ids = cat.units.map { it.id }
            assertEquals("${cat.id} 单位 id 重复", ids.size, ids.toSet().size)
            assertTrue("${cat.id} 缺少 defaultFrom", cat.defaultFrom in ids)
            assertTrue("${cat.id} 缺少 defaultTo", cat.defaultTo in ids)
            assertNotEquals("${cat.id} 默认两端相同", cat.defaultFrom, cat.defaultTo)
            for (u in cat.units) assertTrue("${cat.id}/${u.id} factor", u.factor != 0.0 && u.factor.isFinite())
        }
    }

    @Test
    fun roundTripAcrossAllPairs() {
        val v = 1234.5678
        for (cat in Units.categories) {
            for (a in cat.units) for (b in cat.units) {
                val back = Units.convert(Units.convert(v, a, b), b, a)
                assertClose(v, back, 1e-9)
            }
        }
    }

    @Test
    fun identityConversion() {
        for (cat in Units.categories) for (u in cat.units) assertClose(42.0, Units.convert(42.0, u, u))
    }

    @Test
    fun temperatureHasNoCancellationResidue() {
        assertEquals("0", Fmt.number(conv("temp", 491.67, "r", "c")))
        assertEquals("0", Fmt.number(conv("temp", 459.67, "r", "f")))
        assertEquals("0", Fmt.number(conv("temp", 273.15, "k", "c")))
        // 真正很小的结果不能被抹掉
        assertEquals("1e-07", Fmt.number(conv("temp", 1e-7, "c", "c")))
        assertEquals("1e-09", Fmt.number(conv("length", 1.0, "nm", "m")))
    }

    @Test
    fun parsingNumbers() {
        assertEquals(1000.0, Fmt.parse("1,000")!!, 0.0)
        assertEquals(1234567.5, Fmt.parse("1,234,567.5")!!, 0.0)
        assertEquals(3.5, Fmt.parse("3,5")!!, 0.0)
        assertEquals(1234.5, Fmt.parse("1.234,5")!!, 0.0)
        assertEquals(-0.5, Fmt.parse(" -.5 ")!!, 0.0)
        assertEquals(1500.0, Fmt.parse("1.5e3")!!, 0.0)
        assertEquals(2.5, Fmt.parse("2。5")!!, 0.0)
        for (bad in listOf("", "-", ".", "5d", "5f", "NaN", "Infinity", "0x10", "1e999", "1,23.4", "1,2,3", "abc")) {
            assertEquals(bad, null, Fmt.parse(bad))
        }
    }
}
