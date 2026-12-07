package com.capsopasme.toolbox.core

/** 单字级别的简繁映射（ICU 或后备表）。 */
interface CharMapper {
    fun s2t(text: String): String
    fun t2s(text: String): String
}

/** 由码点对照表驱动的后备映射。 */
class TableMapper(private val s2tMap: Map<Int, Int>, private val t2sMap: Map<Int, Int>) : CharMapper {
    private fun map(text: String, m: Map<Int, Int>): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            sb.appendCodePoint(m[cp] ?: cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    override fun s2t(text: String): String = map(text, s2tMap)
    override fun t2s(text: String): String = map(text, t2sMap)

    companion object {
        /** 行格式见 assets/zh/chars.txt。 */
        fun parse(lines: List<String>): TableMapper {
            val s2t = HashMap<Int, Int>()
            val t2s = HashMap<Int, Int>()
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                for (tok0 in line.split(' ', '\t')) {
                    if (tok0.isEmpty()) continue
                    var tok = tok0
                    var mode = ' '
                    if (tok[0] == '<' || tok[0] == '>') {
                        mode = tok[0]
                        tok = tok.substring(1)
                    }
                    val cps = tok.codePoints().toArray()
                    if (cps.size != 2) continue
                    val s: Int
                    val t: Int
                    if (mode == '<') { t = cps[0]; s = cps[1] } else { s = cps[0]; t = cps[1] }
                    if (mode != '<') s2t.putIfAbsent(s, t)
                    if (mode != '>') t2s.putIfAbsent(t, s)
                }
            }
            return TableMapper(s2t, t2s)
        }
    }
}

/** 最长匹配的词组表。 */
class PhraseMap(private val map: Map<String, String>) {
    private val maxLen = map.keys.maxOfOrNull { it.length } ?: 0
    private val firsts: Set<Char> = map.keys.mapTo(HashSet()) { it[0] }

    /** 在 [i] 处做最长匹配，返回（匹配长度, 替换文本）。 */
    fun match(text: String, i: Int): Pair<Int, String>? {
        if (maxLen == 0 || text[i] !in firsts) return null
        val end = minOf(text.length, i + maxLen)
        var e = end
        while (e > i) {
            val v = map[text.substring(i, e)]
            if (v != null) return (e - i) to v
            e--
        }
        return null
    }

    fun reversed(): PhraseMap {
        val r = HashMap<String, String>()
        for ((k, v) in map) r.putIfAbsent(v, k)
        return PhraseMap(r)
    }

    companion object {
        /** 行格式：`源=目标`，`#` 开头为注释。 */
        fun parse(lines: List<String>): PhraseMap {
            val m = LinkedHashMap<String, String>()
            for (raw in lines) {
                val line = raw.trimEnd('\r', '\n')
                if (line.isBlank() || line.startsWith("#")) continue
                val idx = line.indexOf('=')
                if (idx <= 0) continue
                m.putIfAbsent(line.substring(0, idx).trim(), line.substring(idx + 1).trim())
            }
            return PhraseMap(m)
        }
    }
}

/**
 * 简繁转换：先按词组（含可选的台湾用词）做最长匹配，
 * 词组之外的片段再交给单字映射。词组的输出不会再被单字映射处理，避免“干/乾”之类被二次改写。
 */
class ZhConverter(
    private val chars: CharMapper,
    private val s2tPhrases: PhraseMap,
    private val t2sPhrases: PhraseMap,
    private val twVocab: PhraseMap,
) {
    private val twVocabReversed = twVocab.reversed()

    fun s2t(text: String, vocab: Boolean): String =
        run(text, chars::s2t, if (vocab) listOf(twVocab, s2tPhrases) else listOf(s2tPhrases))

    fun t2s(text: String, vocab: Boolean): String =
        run(text, chars::t2s, if (vocab) listOf(twVocabReversed, t2sPhrases) else listOf(t2sPhrases))

    private fun run(text: String, charFn: (String) -> String, maps: List<PhraseMap>): String {
        if (text.isEmpty()) return text
        val sb = StringBuilder(text.length)
        val pending = StringBuilder()
        var i = 0
        while (i < text.length) {
            var bestLen = 0
            var bestOut: String? = null
            for (m in maps) {
                val r = m.match(text, i)
                if (r != null && r.first > bestLen) {
                    bestLen = r.first
                    bestOut = r.second
                }
            }
            if (bestOut != null) {
                if (pending.isNotEmpty()) {
                    sb.append(charFn(pending.toString()))
                    pending.setLength(0)
                }
                sb.append(bestOut)
                i += bestLen
            } else {
                pending.append(text[i])
                i++
            }
        }
        if (pending.isNotEmpty()) sb.append(charFn(pending.toString()))
        return sb.toString()
    }
}
