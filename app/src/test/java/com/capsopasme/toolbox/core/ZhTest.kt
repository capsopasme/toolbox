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
                PhraseMap.parse(lines("guards_s2t.txt")),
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

    /** 词组/常用词层要挡住跨词误匹配；这些用例不依赖单字映射的覆盖面。 */
    @Test
    fun phrasesDoNotStraddleWords() {
        fun keeps(src: String, vararg wrong: String) {
            val out = s2t(src)
            for (w in wrong) assertTrue("$src -> $out 不应出现 $w", w !in out)
        }
        keeps("管理发展", "髮")
        keeps("处理发现", "髮")
        keeps("资金发放", "髮")
        keeps("总结发言", "髮")
        keeps("优秀发展", "髮")
        keeps("里面包括", "麵")
        keeps("动手表演", "錶")
        keeps("代表带领", "錶")
        keeps("这只是开始", "隻")
        keeps("最多只能", "隻")
        keeps("完全只有", "隻")
        keeps("晚上签字", "籤")
        keeps("创新历史", "曆")
        keeps("体系带来", "繫")
    }

    @Test
    fun weakPhrasesStillApplyOnTheirOwn() {
        assertTrue("隻" in s2t("这只猫"))
        assertTrue("麵包" in s2t("买面包"))
        assertTrue("錶" in s2t("我的手表"))
        assertTrue("籤" in s2t("抽签决定"))
        assertTrue("曆" in s2t("农历新年"))
        assertTrue("髮" in s2t("他去理发"))
    }

    @Test
    fun locativeLi() {
        // 单字映射换成恒等，只看词组表和“方位里”规则
        fun lines(n: String) = listOf("src/main/assets/zh/$n", "app/src/main/assets/zh/$n").map { File(it) }.first { it.exists() }.readLines(Charsets.UTF_8)
        val identity = object : CharMapper {
            override fun s2t(text: String) = text
            override fun t2s(text: String) = text
        }
        val c = ZhConverter(identity, PhraseMap.parse(lines("phrases_s2t.txt")), PhraseMap.EMPTY, PhraseMap.EMPTY, PhraseMap.parse(lines("guards_s2t.txt")))
        for (src in listOf("书里", "房间里", "箱子里", "山谷里", "日子里", "APP里", "心里正想着", "事故里")) {
            assertTrue("$src -> ${c.s2t(src, false)}", "裡" in c.s2t(src, false))
        }
        for (src in listOf("公里", "千里", "里程碑", "走了十里路", "邻里", "阿里巴巴", "克里斯")) {
            assertTrue("$src -> ${c.s2t(src, false)}", "裡" !in c.s2t(src, false))
        }
    }

    @Test
    fun standardGlyphForms() {
        // 单字映射若给出 沈默 / 啓动 这类写法，按原字纠正
        val icuLike = ZhConverter(
            object : CharMapper {
                override fun s2t(text: String) = text.replace('沉', '沈').replace('启', '啓')
                override fun t2s(text: String) = text
            },
            PhraseMap.EMPTY, PhraseMap.EMPTY, PhraseMap.EMPTY,
        )
        assertEquals("沉默啟动", icuLike.s2t("沉默启动", false))
    }

    @Test
    fun traditionalOnlyVariantsFoldBack() {
        assertEquals("答复", t2s("答覆"))
        assertEquals("反复", t2s("反覆"))
        assertEquals("复苏", t2s("復甦"))
        assertEquals("硅谷", t2s("矽谷"))
        assertEquals("瞭望", t2s("瞭望"))
    }

    @Test
    fun weakFlagParsing() {
        val m = PhraseMap.parse(listOf("# 注释=忽略", "?甲乙=子 丙丁=丑"))
        assertEquals(2 to "子", m.match("甲乙", 0))
        assertEquals(null, m.match("甲乙", 0) { false })
        assertEquals(2 to "丑", m.match("丙丁", 0) { false })
    }
}
