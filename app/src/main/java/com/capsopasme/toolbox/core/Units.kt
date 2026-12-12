package com.capsopasme.toolbox.core

import kotlin.math.abs

/**
 * 单位定义：基准值 = 数值 × factor + offset。
 * 线性单位 offset = 0；温度类用 offset 表示零点差。
 */
class UnitDef(
    val id: String,
    val name: String,
    val symbol: String,
    val factor: Double,
    val offset: Double = 0.0,
)

class UnitCategory(
    val id: String,
    val name: String,
    val units: List<UnitDef>,
    val defaultFrom: String,
    val defaultTo: String,
) {
    fun unit(id: String): UnitDef = units.firstOrNull { it.id == id } ?: units.first()
}

object Units {
    fun convert(v: Double, from: UnitDef, to: UnitDef): Double {
        val scaled = v * from.factor
        var shifted = scaled + from.offset - to.offset
        // 温度换算里两个几乎相等的数相减，会残留 5.7e-14 这类舍入误差（应为 0）。
        val magnitude = maxOf(abs(scaled), abs(from.offset), abs(to.offset))
        if (abs(shifted) <= magnitude * 4e-15) shifted = 0.0
        return shifted / to.factor
    }

    private fun u(id: String, name: String, symbol: String, factor: Double, offset: Double = 0.0) =
        UnitDef(id, name, symbol, factor, offset)

    val categories: List<UnitCategory> = listOf(
        UnitCategory(
            "length", "长度",
            listOf(
                u("km", "千米", "km", 1000.0),
                u("m", "米", "m", 1.0),
                u("dm", "分米", "dm", 0.1),
                u("cm", "厘米", "cm", 0.01),
                u("mm", "毫米", "mm", 0.001),
                u("um", "微米", "μm", 1e-6),
                u("nm", "纳米", "nm", 1e-9),
                u("in", "英寸", "in", 0.0254),
                u("ft", "英尺", "ft", 0.3048),
                u("yd", "码", "yd", 0.9144),
                u("mi", "英里", "mi", 1609.344),
                u("nmi", "海里", "nmi", 1852.0),
                u("li", "里（市制）", "里", 500.0),
                u("zhang", "丈（市制）", "丈", 10.0 / 3.0),
                u("chi", "尺（市制）", "尺", 1.0 / 3.0),
                u("cun", "寸（市制）", "寸", 1.0 / 30.0),
                u("ly", "光年", "ly", 9.4607304725808e15),
            ),
            "m", "cm",
        ),
        UnitCategory(
            "area", "面积",
            listOf(
                u("km2", "平方千米", "km²", 1e6),
                u("ha", "公顷", "ha", 1e4),
                u("mu", "亩（市制）", "亩", 10000.0 / 15.0),
                u("m2", "平方米", "m²", 1.0),
                u("dm2", "平方分米", "dm²", 0.01),
                u("cm2", "平方厘米", "cm²", 1e-4),
                u("mm2", "平方毫米", "mm²", 1e-6),
                u("mi2", "平方英里", "mi²", 2589988.110336),
                u("acre", "英亩", "ac", 4046.8564224),
                u("yd2", "平方码", "yd²", 0.83612736),
                u("ft2", "平方英尺", "ft²", 0.09290304),
                u("in2", "平方英寸", "in²", 0.00064516),
                u("ping", "坪", "坪", 400.0 / 121.0),
            ),
            "m2", "mu",
        ),
        UnitCategory(
            "volume", "体积",
            listOf(
                u("m3", "立方米", "m³", 1000.0),
                u("l", "升", "L", 1.0),
                u("ml", "毫升", "mL", 0.001),
                u("dm3", "立方分米", "dm³", 1.0),
                u("cm3", "立方厘米", "cm³", 0.001),
                u("in3", "立方英寸", "in³", 0.016387064),
                u("ft3", "立方英尺", "ft³", 28.316846592),
                u("galus", "加仑（美）", "gal", 3.785411784),
                u("galuk", "加仑（英）", "gal", 4.54609),
                u("qt", "夸脱（美）", "qt", 0.946352946),
                u("pt", "品脱（美）", "pt", 0.473176473),
                u("cup", "杯（美）", "cup", 0.2365882365),
                u("floz", "液量盎司（美）", "fl oz", 0.0295735295625),
                u("tbsp", "汤匙（美）", "tbsp", 0.01478676478125),
                u("tsp", "茶匙（美）", "tsp", 0.00492892159375),
                u("bbl", "桶（石油）", "bbl", 158.987294928),
            ),
            "l", "ml",
        ),
        UnitCategory(
            "mass", "质量",
            listOf(
                u("t", "吨", "t", 1000.0),
                u("kg", "千克", "kg", 1.0),
                u("g", "克", "g", 0.001),
                u("mg", "毫克", "mg", 1e-6),
                u("ug", "微克", "μg", 1e-9),
                u("lb", "磅", "lb", 0.45359237),
                u("oz", "盎司", "oz", 0.028349523125),
                u("st", "英石", "st", 6.35029318),
                u("ct", "克拉", "ct", 0.0002),
                u("jin", "斤（市制）", "斤", 0.5),
                u("liang", "两（市制）", "两", 0.05),
                u("qian", "钱（市制）", "钱", 0.005),
                u("ozt", "金衡盎司", "ozt", 0.0311034768),
            ),
            "kg", "jin",
        ),
        UnitCategory(
            "temp", "温度",
            listOf(
                u("c", "摄氏度", "℃", 1.0, 0.0),
                u("f", "华氏度", "℉", 5.0 / 9.0, -160.0 / 9.0),
                u("k", "开尔文", "K", 1.0, -273.15),
                u("r", "兰氏度", "°R", 5.0 / 9.0, -273.15),
                u("re", "列氏度", "°Ré", 1.25, 0.0),
            ),
            "c", "f",
        ),
        UnitCategory(
            "speed", "速度",
            listOf(
                u("ms", "米/秒", "m/s", 1.0),
                u("kmh", "千米/时", "km/h", 1.0 / 3.6),
                u("mph", "英里/时", "mph", 0.44704),
                u("kn", "节", "kn", 1852.0 / 3600.0),
                u("fts", "英尺/秒", "ft/s", 0.3048),
                u("mach", "马赫", "Ma", 340.29),
                u("c", "光速", "c", 299792458.0),
            ),
            "kmh", "ms",
        ),
        UnitCategory(
            "time", "时间",
            listOf(
                u("yr", "年（365 天）", "yr", 31536000.0),
                u("mo", "月（30 天）", "mo", 2592000.0),
                u("wk", "周", "wk", 604800.0),
                u("d", "天", "d", 86400.0),
                u("h", "小时", "h", 3600.0),
                u("min", "分钟", "min", 60.0),
                u("s", "秒", "s", 1.0),
                u("ms", "毫秒", "ms", 0.001),
                u("us", "微秒", "μs", 1e-6),
                u("ns", "纳秒", "ns", 1e-9),
            ),
            "h", "min",
        ),
        UnitCategory(
            "data", "数据",
            listOf(
                u("bit", "比特", "bit", 0.125),
                u("b", "字节", "B", 1.0),
                u("kb", "千字节", "KB", 1e3),
                u("mb", "兆字节", "MB", 1e6),
                u("gb", "吉字节", "GB", 1e9),
                u("tb", "太字节", "TB", 1e12),
                u("pb", "拍字节", "PB", 1e15),
                u("kib", "KiB", "KiB", 1024.0),
                u("mib", "MiB", "MiB", 1048576.0),
                u("gib", "GiB", "GiB", 1073741824.0),
                u("tib", "TiB", "TiB", 1099511627776.0),
            ),
            "gib", "mb",
        ),
        UnitCategory(
            "pressure", "压强",
            listOf(
                u("pa", "帕", "Pa", 1.0),
                u("kpa", "千帕", "kPa", 1e3),
                u("mpa", "兆帕", "MPa", 1e6),
                u("bar", "巴", "bar", 1e5),
                u("mbar", "毫巴", "mbar", 100.0),
                u("atm", "标准大气压", "atm", 101325.0),
                u("mmhg", "毫米汞柱", "mmHg", 133.322387415),
                u("psi", "磅力/平方英寸", "psi", 6894.757293168),
            ),
            "bar", "psi",
        ),
        UnitCategory(
            "energy", "能量",
            listOf(
                u("j", "焦耳", "J", 1.0),
                u("kj", "千焦", "kJ", 1e3),
                u("cal", "卡", "cal", 4.184),
                u("kcal", "千卡", "kcal", 4184.0),
                u("wh", "瓦时", "Wh", 3600.0),
                u("kwh", "千瓦时", "kWh", 3.6e6),
                u("ev", "电子伏特", "eV", 1.602176634e-19),
                u("btu", "英热单位", "BTU", 1055.05585262),
                u("ftlbf", "英尺磅力", "ft·lbf", 1.3558179483314004),
            ),
            "kcal", "kj",
        ),
        UnitCategory(
            "power", "功率",
            listOf(
                u("w", "瓦", "W", 1.0),
                u("kw", "千瓦", "kW", 1e3),
                u("mw", "兆瓦", "MW", 1e6),
                u("ps", "公制马力", "PS", 735.49875),
                u("hp", "英制马力", "hp", 745.69987158227),
                u("btuh", "英热单位/时", "BTU/h", 0.29307107017),
                u("kcalh", "千卡/时", "kcal/h", 1.1622222222),
            ),
            "kw", "ps",
        ),
        UnitCategory(
            "angle", "角度",
            listOf(
                u("deg", "度", "°", 1.0),
                u("rad", "弧度", "rad", 180.0 / Math.PI),
                u("grad", "百分度", "grad", 0.9),
                u("arcmin", "角分", "′", 1.0 / 60.0),
                u("arcsec", "角秒", "″", 1.0 / 3600.0),
                u("turn", "圈", "turn", 360.0),
                u("mil", "密位", "mil", 0.05625),
            ),
            "deg", "rad",
        ),
    )
}
