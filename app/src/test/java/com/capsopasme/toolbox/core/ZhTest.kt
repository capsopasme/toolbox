package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/** 用后备码表（assets/zh）验证简繁转换；ICU 在 JVM 上不可用，设备上优先走 ICU，行为由同一套词组层兜底。 */
class ZhTest {
    companion object {
        private lateinit var conv: ZhConverter
        private lateinit var mapper: TableMapper

        private fun lines(name: String): List<String> {
            val f = listOf("src/main/assets/zh/$name", "app/src/main/assets/zh/$name").map { File(it) }.first { it.exists() }
            return f.readLines(Charsets.UTF_8)
        }

        @BeforeClass
        @JvmStatic
        fun load() {
            mapper = TableMapper.parse(lines("chars.txt"))
            conv = ZhConverter(
                mapper,
                PhraseMap.parse(lines("phrases_s2t.txt")),
                PhraseMap.parse(lines("phrases_t2s.txt")),
                PhraseMap.parse(lines("vocab_tw.txt")),
            )
        }
    }

    private fun s2t(s: String, vocab: Boolean = false) = conv.s2t(s, vocab)
    private fun t2s(s: String, vocab: Boolean = false) = conv.t2s(s, vocab)

    @Test
    fun basicCharacters() {
        assertEquals("漢語簡體", s2t("汉语简体"))
        assertEquals("汉语简体", t2s("漢語簡體"))
        assertEquals("學習電腦", s2t("学习电脑"))
    }

    @Test
    fun nonChineseUntouched() {
        val s = "Hello, World! 123 😀 ——"
        assertEquals(s, s2t(s))
        assertEquals(s, t2s(s))
        assertEquals("", s2t(""))
    }

    @Test
    fun ambiguousSimplifiedToTraditional() {
        assertEquals("頭髮", s2t("头发"))
        assertEquals("發財", s2t("发财"))
        assertEquals("乾淨", s2t("干净"))
        assertEquals("後面", s2t("后面"))
        assertEquals("皇后", s2t("皇后"))
        assertEquals("了解", s2t("了解"))
    }

    @Test
    fun ambiguousTraditionalToSimplified() {
        assertEquals("头发", t2s("頭髮"))
        assertEquals("后面", t2s("後面"))
        assertEquals("乾坤", t2s("乾坤"))
        assertEquals("皇后", t2s("皇后"))
    }

    @Test
    fun taiwanVocabularyOnlyWhenEnabled() {
        assertEquals("軟件", s2t("软件", vocab = false))
        assertEquals("軟體", s2t("软件", vocab = true))
        assertEquals("記憶體", s2t("内存", vocab = true))
        assertEquals("软件", t2s("軟體", vocab = true))
        assertEquals("内存", t2s("記憶體", vocab = true))
    }

    @Test
    fun mixedSentence() {
        assertEquals("我的頭髮很乾淨，後面還有軟體。", s2t("我的头发很干净，后面还有软件。", vocab = true))
    }

    @Test
    fun phraseOutputIsNotReMapped() {
        // “乾淨”是词组输出，不应再被单字表改写
        assertEquals("乾淨", s2t("干净"))
        assertEquals("乾坤", t2s("乾坤"))
    }

    @Test
    fun surrogatePairsSurvive() {
        assertEquals("𠮷野家 軟件", s2t("𠮷野家 软件"))
    }

    @Test
    fun tableMapperLoadedSensibly() {
        assertTrue(s2t("国").contains("國"))
        val s = (0x4E00..0x9FFF).map { String(Character.toChars(it)) }.joinToString("")
        // 对全部常用汉字做一次来回，保证不会抛异常且长度不变
        assertEquals(s.length, mapper.s2t(s).length)
        assertEquals(s.length, mapper.t2s(s).length)
    }

    @Test
    fun roundTripOnCommonText() {
        val text = "中华人民共和国是一个统一的多民族国家。学习使用电脑软件需要耐心。"
        val back = t2s(s2t(text))
        assertEquals(text, back)
    }
}
