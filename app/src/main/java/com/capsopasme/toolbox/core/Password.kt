package com.capsopasme.toolbox.core

import java.math.BigInteger
import java.security.SecureRandom
import kotlin.math.ln

/** 随机密码：SecureRandom 均匀抽取，保证每个勾选的字符类别至少出现一次。 */
object Password {
    const val MIN_LENGTH = 6
    const val MAX_LENGTH = 64

    const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    const val DIGITS = "0123456789"
    const val SYMBOLS = "!@#\$%^&*-_=+?.,:;()[]{}"

    /** 手抄时容易认错的字符。 */
    const val AMBIGUOUS = "Il1O0o"

    data class Options(
        val length: Int = 16,
        val lower: Boolean = true,
        val upper: Boolean = true,
        val digits: Boolean = true,
        val symbols: Boolean = true,
        val excludeAmbiguous: Boolean = false,
    )

    fun pools(o: Options): List<String> = listOfNotNull(
        LOWER.takeIf { o.lower },
        UPPER.takeIf { o.upper },
        DIGITS.takeIf { o.digits },
        SYMBOLS.takeIf { o.symbols },
    ).map { pool -> if (o.excludeAmbiguous) pool.filterNot { it in AMBIGUOUS } else pool }

    fun isValid(o: Options): Boolean =
        o.length in MIN_LENGTH..MAX_LENGTH && pools(o).let { it.isNotEmpty() && it.size <= o.length }

    /**
     * 在全部可用字符上均匀抽样，缺类别就整串重抽（拒绝采样），
     * 因此结果在“每类至少一个”的所有密码里仍是等概率的——不像“先各放一个再打乱”那样有偏。
     */
    fun generate(o: Options, r: SecureRandom = SecureRandom()): String {
        require(isValid(o)) { "options" }
        val pools = pools(o)
        val all = pools.joinToString("")
        val out = CharArray(o.length)
        while (true) {
            for (i in out.indices) out[i] = all[r.nextInt(all.length)]
            if (pools.all { pool -> out.any { it in pool } }) break
        }
        return String(out).also { out.fill('\u0000') }
    }

    /** 可能的密码总数（容斥原理，精确值）。 */
    fun combinations(o: Options): BigInteger {
        val sizes = pools(o).map { it.length }
        val total = sizes.sum()
        var sum = BigInteger.ZERO
        for (mask in 0 until (1 shl sizes.size)) {
            var excluded = 0
            for (k in sizes.indices) if (mask and (1 shl k) != 0) excluded += sizes[k]
            val term = BigInteger.valueOf((total - excluded).toLong()).pow(o.length)
            sum = if (Integer.bitCount(mask) % 2 == 0) sum + term else sum - term
        }
        return sum
    }

    fun entropyBits(o: Options): Double {
        if (!isValid(o)) return 0.0
        val n = combinations(o)
        val shift = maxOf(0, n.bitLength() - 53)
        return shift + ln(n.shiftRight(shift).toDouble()) / ln(2.0)
    }

    fun strengthLabel(bits: Double): String = when {
        bits < 40 -> "很弱"
        bits < 60 -> "偏弱"
        bits < 80 -> "较强"
        bits < 110 -> "很强"
        else -> "极强"
    }
}
