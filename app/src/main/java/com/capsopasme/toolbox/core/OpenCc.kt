package com.capsopasme.toolbox.core

/**
 * 一本 OpenCC 词典：整份文本留在一个字符数组里，只另记每行的起点和制表符位置，
 * 五万条词也只占 1 MB 出头，不产生零碎对象。文件必须按 UTF-16 码元升序（见 tools/opencc/update.py）。
 */
class OpenCcDict private constructor(
    private val data: CharArray,
    private val start: IntArray,        // 第 i 条的起点；多存一个末尾哨兵
    private val tab: IntArray,
) {
    val size: Int get() = tab.size
    private val firsts = LongArray(1024).also { bits ->
        for (i in tab.indices) {
            val c = data[start[i]].code
            bits[c shr 6] = bits[c shr 6] or (1L shl (c and 63))
        }
    }

    fun keyLength(i: Int): Int = tab[i] - start[i]
    fun key(i: Int): String = String(data, start[i], keyLength(i))
    fun value(i: Int): String = String(data, tab[i] + 1, start[i + 1] - 1 - (tab[i] + 1))
    fun appendValue(i: Int, out: StringBuilder) {
        out.append(data, tab[i] + 1, start[i + 1] - 1 - (tab[i] + 1))
    }

    /** [text] 从 [from] 起（不越过 [to]）最长能匹配的词条序号，没有则 -1。逐字缩小有序区间，不生成子串。 */
    fun match(text: CharSequence, from: Int, to: Int): Int {
        if (from >= to) return -1
        val first = text[from].code
        if (firsts[first shr 6] ushr (first and 63) and 1L == 0L) return -1
        var lo = 0
        var hi = tab.size
        var best = -1
        var depth = 0
        while (from + depth < to) {
            val c = text[from + depth].code
            lo = bound(lo, hi, depth, c)
            hi = bound(lo, hi, depth, c + 1)
            if (lo >= hi) break
            depth++
            if (keyLength(lo) == depth) best = lo
        }
        return best
    }

    /** 区间内第一个“第 [depth] 个字 ≥ [c]”的词条；词长不足的排在最前。 */
    private fun bound(from: Int, to: Int, depth: Int, c: Int): Int {
        var lo = from
        var hi = to
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val at = start[mid] + depth
            val v = if (at < tab[mid]) data[at].code else -1
            if (v < c) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        /** 每行「词⇥译法」。 */
        fun parse(text: CharArray): OpenCcDict {
            var lines = 0
            for (c in text) if (c == '\n') lines++
            val start = IntArray(lines + 1)
            val tab = IntArray(lines)
            var line = 0
            var tabAt = -1
            for (i in text.indices) {
                when (text[i]) {
                    '\t' -> if (tabAt < 0) tabAt = i
                    '\n' -> {
                        require(tabAt > start[line]) { "第 ${line + 1} 行格式不对" }
                        tab[line++] = tabAt
                        start[line] = i + 1
                        tabAt = -1
                    }
                }
            }
            require(start[lines] == text.size) { "文件末尾缺少换行" }
            return OpenCcDict(text, start, tab)
        }
    }
}

/** 繁体的地区标准。 */
enum class ZhRegion(val label: String) { Taiwan("台湾"), HongKong("香港"), OpenCc("OpenCC 标准") }

/**
 * OpenCC 的转换流程，纯 Kotlin 实现：兼容汉字归一 → 按词典做正向最大匹配分段 → 每段依次过各级词典。
 * 词典和配置与官方一致，结果由单元测试与官方程序的输出逐字比对。
 */
class OpenCc(private val load: (name: String) -> OpenCcDict) {
    private val dicts = HashMap<String, OpenCcDict>()

    /** 词典按需载入：只做繁→简时不会读入简→繁的五万条词组。 */
    private fun dict(name: String): OpenCcDict = synchronized(dicts) { dicts.getOrPut(name) { load(name) } }

    /** 从前往后找，第一本有匹配的词典说了算；同一组里的几本取最长的匹配。 */
    private class Stage(val groups: List<List<OpenCcDict>>)

    private fun stage(vararg names: String) = Stage(names.map { g -> g.split('+').map(::dict) })

    fun toTraditional(text: String, region: ZhRegion, vocab: Boolean): String {
        val phrases = "STPhrases+STPhrases_GeneratedFromRegionalPhrases"
        val base = stage(phrases, "STCharacters")
        return when (region) {
            ZhRegion.OpenCc -> run(text, null, listOf(base))
            ZhRegion.Taiwan -> run(
                text, stage(phrases),
                listOf(base, if (vocab) stage("TWPhrases", "TWVariantsPhrases", "TWVariants") else stage("TWVariantsPhrases", "TWVariants")),
            )
            ZhRegion.HongKong -> run(
                text, stage(phrases),
                listOf(base, if (vocab) stage("HKPhrases", "HKVariantsPhrases", "HKVariants") else stage("HKVariantsPhrases", "HKVariants")),
            )
        }
    }

    fun toSimplified(text: String, region: ZhRegion, vocab: Boolean): String {
        val base = stage("TSPhrases", "TSCharacters")
        return when (region) {
            ZhRegion.OpenCc -> run(text, null, listOf(base))
            ZhRegion.Taiwan -> run(
                text, stage("TSPhrases"),
                listOf(if (vocab) stage("TWPhrasesRev", "TWVariantsRevPhrases", "TWVariantsRev") else stage("TWVariantsRevPhrases", "TWVariantsRev"), base),
            )
            ZhRegion.HongKong -> run(
                text, stage("TSPhrases"),
                listOf(if (vocab) stage("HKPhrasesRev", "HKVariantsRevPhrases", "HKVariantsRev") else stage("HKVariantsRevPhrases", "HKVariantsRev"), base),
            )
        }
    }

    private fun run(text: String, segmentation: Stage?, chain: List<Stage>): String {
        if (text.isEmpty()) return text
        val source = StringBuilder(text.length + 16)
        apply(stage("CJK_Compatibility_Ideographs"), text, 0, text.length, source)
        if (segmentation == null) return through(chain, source, 0, source.length).toString()

        val out = StringBuilder(source.length + 16)
        var i = 0
        var pending = 0                                     // 还没匹配上任何词的一段从这里开始
        while (i < source.length) {
            val hit = find(segmentation, source, i, source.length)
            if (hit == null) {
                i += step(source, i, source.length)
                continue
            }
            if (i > pending) out.append(through(chain, source, pending, i))
            val end = i + hit.first.keyLength(hit.second)
            out.append(through(chain, source, i, end))
            i = end
            pending = end
        }
        if (i > pending) out.append(through(chain, source, pending, i))
        return out.toString()
    }

    private fun through(chain: List<Stage>, text: CharSequence, from: Int, to: Int): CharSequence {
        var current = StringBuilder(to - from + 8)
        apply(chain[0], text, from, to, current)
        for (k in 1 until chain.size) {
            val next = StringBuilder(current.length + 8)
            apply(chain[k], current, 0, current.length, next)
            current = next
        }
        return current
    }

    private fun apply(stage: Stage, text: CharSequence, from: Int, to: Int, out: StringBuilder) {
        var i = from
        while (i < to) {
            val hit = find(stage, text, i, to)
            if (hit != null) {
                hit.first.appendValue(hit.second, out)
                i += hit.first.keyLength(hit.second)
            } else {
                val n = step(text, i, to)
                out.append(text, i, i + n)
                i += n
            }
        }
    }

    private fun find(stage: Stage, text: CharSequence, i: Int, to: Int): Pair<OpenCcDict, Int>? {
        for (group in stage.groups) {
            var best: OpenCcDict? = null
            var bestEntry = -1
            for (d in group) {
                val e = d.match(text, i, to)
                if (e >= 0 && (best == null || d.keyLength(e) > best.keyLength(bestEntry))) {
                    best = d
                    bestEntry = e
                }
            }
            if (best != null) return best to bestEntry
        }
        return null
    }

    /** 没匹配上时前进多少：一个完整的字；表意文字描述序列（⿰亻尔 这类）整串跳过。 */
    private fun step(text: CharSequence, i: Int, to: Int): Int {
        val ids = describedLength(text, i, to)
        return if (ids > 0) ids else codePointLength(text, i, to)
    }

    private fun codePointLength(text: CharSequence, i: Int, to: Int): Int =
        if (text[i].isHighSurrogate() && i + 1 < to && text[i + 1].isLowSurrogate()) 2 else 1

    private fun arity(c: Char): Int = when (c.code) {
        0x2FF2, 0x2FF3 -> 3
        0x2FFE, 0x2FFF -> 1
        in 0x2FF0..0x2FFD -> 2
        else -> 0
    }

    private fun describedLength(text: CharSequence, from: Int, to: Int): Int {
        if (arity(text[from]) == 0) return 0
        var i = from
        var wanted = 1
        var count = 0
        while (wanted > 0) {
            if (i >= to || ++count > 64) return 0
            wanted += arity(text[i]) - 1
            i += codePointLength(text, i, to)
        }
        return i - from
    }
}
