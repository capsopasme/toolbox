package com.capsopasme.toolbox.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale

/** 数字格式化：去掉浮点噪声，长短自适应。纯 JVM，可单测。 */
object Fmt {
    /** 保留 [sig] 位有效数字并去掉多余的 0；极大/极小的数用科学计数法。 */
    fun number(v: Double, sig: Int = 10): String {
        if (v.isNaN() || v.isInfinite()) return "—"
        if (v == 0.0) return "0"
        val a = kotlin.math.abs(v)
        if (a >= 1e15 || a < 1e-6) {
            val s = String.format(Locale.US, "%." + (sig - 1) + "e", v)
            val idx = s.indexOf('e')
            var mant = s.substring(0, idx)
            val exp = s.substring(idx)
            if (mant.contains('.')) mant = mant.trimEnd('0').trimEnd('.')
            return mant + exp
        }
        return BigDecimal(v).round(MathContext(sig, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()
    }

    /** 固定小数位，不使用本地化分隔符。 */
    fun fixed(v: Double, digits: Int): String = String.format(Locale.US, "%.${digits}f", v)

    private val NUMBER = Regex("""[+-]?(\d+(\.\d*)?|\.\d+)([eE][+-]?\d{1,4})?""")
    private val GROUPED = Regex("""[+-]?\d{1,3}(,\d{3})+""")

    /**
     * 把用户输入整理成标准数字字面量；不是数字时返回 null。
     * 逗号：`1,000`、`12,345.6` 是千分位；`3,5` 是小数点；`1.234,5` 按欧式写法处理。
     */
    fun normalize(text: String): String? {
        var t = text.trim().replace('，', ',').replace('。', '.').replace('−', '-')
        if (',' in t) {
            val dot = t.lastIndexOf('.')
            val comma = t.lastIndexOf(',')
            t = when {
                dot > comma -> {
                    if (!GROUPED.matches(t.substring(0, dot))) return null
                    t.replace(",", "")
                }
                dot >= 0 -> t.replace(".", "").replace(',', '.')
                GROUPED.matches(t) -> t.replace(",", "")
                else -> t.replace(',', '.')
            }
        }
        return t.takeIf { NUMBER.matches(it) }
    }

    /** 把用户输入解析成有限的 Double。 */
    fun parse(text: String): Double? = normalize(text)?.toDoubleOrNull()?.takeIf { it.isFinite() }
}
