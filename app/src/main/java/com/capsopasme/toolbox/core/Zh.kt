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

/**
 * 最长匹配的词组表。
 * “弱”词组（文件里以 `?` 开头）很容易跨词误匹配（如“这只是”里的“这只”），
 * 当它的后半截正好是另一个常用词的开头时让位。
 */
class PhraseMap(private val map: Map<String, String>, private val weak: Set<String> = emptySet()) {
    private val maxLen = map.keys.maxOfOrNull { it.length } ?: 0
    private val firsts: Set<Char> = map.keys.mapTo(HashSet()) { it[0] }

    /** 在 [i] 处做最长匹配，返回（匹配长度, 替换文本）。[accept] 可以否决弱词组。 */
    fun match(text: String, i: Int, accept: (len: Int) -> Boolean = { true }): Pair<Int, String>? {
        if (maxLen == 0 || i >= text.length || text[i] !in firsts) return null
        var e = minOf(text.length, i + maxLen)
        while (e > i) {
            val key = text.substring(i, e)
            val v = map[key]
            if (v != null && (key !in weak || accept(e - i))) return (e - i) to v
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
        val EMPTY = PhraseMap(emptyMap())

        /** 行格式：`源=目标`，`?源=目标` 表示弱词组，`#` 开头为注释。一行可写多条，用空格分隔。 */
        fun parse(lines: List<String>): PhraseMap {
            val m = LinkedHashMap<String, String>()
            val weak = HashSet<String>()
            for (raw in lines) {
                if (raw.startsWith("#")) continue
                for (tok in raw.split(' ', '\t', '\r', '\n')) {
                    val idx = tok.indexOf('=')
                    if (idx <= 0) continue
                    var key = tok.substring(0, idx)
                    val isWeak = key.startsWith("?")
                    if (isWeak) key = key.substring(1)
                    if (key.isEmpty() || key in m) continue
                    m[key] = tok.substring(idx + 1)
                    if (isWeak) weak.add(key)
                }
            }
            return PhraseMap(m, weak)
        }
    }
}

/**
 * 简繁转换：先按词组（含可选的台湾用词）做最长匹配，
 * 词组之外的片段再交给单字映射。词组的输出不会再被单字映射处理，避免“干/乾”之类被二次改写。
 *
 * [s2tGuards] 是常用词表：它们按词切开，防止词组表和单字映射跨词误判（如“管理发展”被认成“理发”）。
 */
class ZhConverter(
    private val chars: CharMapper,
    private val s2tPhrases: PhraseMap,
    private val t2sPhrases: PhraseMap,
    private val twVocab: PhraseMap,
    private val s2tGuards: PhraseMap = PhraseMap.EMPTY,
) {
    private val twVocabReversed = twVocab.reversed()

    fun s2t(text: String, vocab: Boolean): String = run(
        text,
        { applyStandardForms(it, chars.s2t(it)) },
        if (vocab) listOf(twVocab, s2tPhrases) else listOf(s2tPhrases),
        s2tGuards,
        locative = true,
    )

    fun t2s(text: String, vocab: Boolean): String = run(
        text,
        chars::t2s,
        if (vocab) listOf(twVocabReversed, t2sPhrases) else listOf(t2sPhrases),
        PhraseMap.EMPTY,
        locative = false,
    )

    private fun run(
        text: String,
        charFn: (String) -> String,
        maps: List<PhraseMap>,
        guards: PhraseMap,
        locative: Boolean,
    ): String {
        if (text.isEmpty()) return text
        val sb = StringBuilder(text.length)
        val pending = StringBuilder()
        var i = 0
        while (i < text.length) {
            var bestLen = 0
            var bestOut: String? = null
            val notStraddling = { len: Int ->
                (1 until len).none { k -> (guards.match(text, i + k)?.first ?: 0) > len - k }
            }
            for (m in maps) {
                val r = m.match(text, i, notStraddling)
                if (r != null && r.first > bestLen) {
                    bestLen = r.first
                    bestOut = r.second
                }
            }
            val g = guards.match(text, i)
            if (g != null && g.first > bestLen) {
                bestLen = g.first
                bestOut = g.second
            }
            if (bestOut == null && locative && isLocativeLi(text, i)) {
                bestLen = 1
                bestOut = "裡"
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

    /** 方位词“里”：单字映射分不清里程的里和里面的裡，看它跟在什么后面。 */
    private fun isLocativeLi(text: String, i: Int): Boolean {
        if (text[i] != '里' || i == 0) return false
        val p = text[i - 1]
        return p in LOCATIVE_BEFORE || p in 'a'..'z' || p in 'A'..'Z'
    }

    /** ICU 对个别字给的不是通行的标准字形（沈默、啓动、像片），按原字纠正。 */
    private fun applyStandardForms(src: String, out: String): String {
        if (src.length != out.length || src.none { it in STANDARD_FORMS }) return out
        val a = out.toCharArray()
        for (k in src.indices) STANDARD_FORMS[src[k]]?.let { a[k] = it }
        return String(a)
    }

    private companion object {
        const val LOCATIVE_BEFORE =
            "书间子包兜袋盒箱柜车房屋室园院村镇县区市省校厂店馆局部队组班团营库场站舱座巷街网机脑怀肚口嘴眼心手耳腹胸" +
                "水火雨雪雾林河湖池井洞土地田山天年月期话字文画歌信暗梦件境界会司厅屉象事影说戏统位堂楼层瓶杯碗锅缸桶炉" +
                "棚窝巢笼壳罐匣册页卷缝群堆丛圈坑沟谷头服套鞋帽被床窗门墙城家夜表台视帐血汤酒饭菜油镜寺庙宫府庄行社课题" +
                "句段章本剧片图单档乡洋》」』”’）】"

        val STANDARD_FORMS = mapOf('沉' to '沉', '启' to '啟', '钩' to '鉤', '相' to '相')
    }
}
