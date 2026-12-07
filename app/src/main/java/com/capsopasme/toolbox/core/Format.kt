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

    /** 把用户输入解析成 Double；接受逗号小数点与首尾空白。 */
    fun parse(text: String): Double? {
        val t = text.trim().replace(',', '.')
        if (t.isEmpty() || t == "-" || t == "." || t == "-.") return null
        return t.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
    }
}
