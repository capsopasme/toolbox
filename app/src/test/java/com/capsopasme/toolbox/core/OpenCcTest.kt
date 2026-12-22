package com.capsopasme.toolbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 与官方 OpenCC 程序的输出逐字比对；用例由 tools/opencc/update.py 生成。 */
class OpenCcTest {
    private val loaded = ArrayList<String>()
    private val cc = OpenCc { name -> loaded += name; OpenCcDict.parse(file(name).readText().toCharArray()) }

    private fun file(name: String) =
        listOf("src/main/assets/opencc/$name.txt", "app/src/main/assets/opencc/$name.txt").map(::File).first { it.exists() }

    private fun convert(config: String, s: String): String = when (config) {
        "s2t" -> cc.toTraditional(s, ZhRegion.OpenCc, false)
        "s2tw" -> cc.toTraditional(s, ZhRegion.Taiwan, false)
        "s2twp" -> cc.toTraditional(s, ZhRegion.Taiwan, true)
        "s2hk" -> cc.toTraditional(s, ZhRegion.HongKong, false)
        "s2hkp" -> cc.toTraditional(s, ZhRegion.HongKong, true)
        "t2s" -> cc.toSimplified(s, ZhRegion.OpenCc, false)
        "tw2s" -> cc.toSimplified(s, ZhRegion.Taiwan, false)
        "tw2sp" -> cc.toSimplified(s, ZhRegion.Taiwan, true)
        "hk2s" -> cc.toSimplified(s, ZhRegion.HongKong, false)
        "hk2sp" -> cc.toSimplified(s, ZhRegion.HongKong, true)
        else -> error(config)
    }

    private fun compare(lines: Sequence<String>): Int {
        var n = 0
        for (line in lines) {
            val (config, input, expected) = line.split('\t')
            assertEquals("$config：$input", expected, convert(config, input))
            n++
        }
        return n
    }

    @Test
    fun matchesOfficialOutput() {
        val n = javaClass.getResourceAsStream("/opencc_cases.tsv")!!.bufferedReader().useLines(::compare)
        assertTrue("$n", n > 2000)
    }

    /** 本地大语料比对：OPENCC_BIG 指向同样格式的文件时才跑。 */
    @Test
    fun matchesOfficialOutputOnLargeCorpus() {
        val path = System.getenv("OPENCC_BIG") ?: return
        println("OpenCC 大语料比对：" + File(path).useLines(block = ::compare) + " 条一致")
    }

    @Test
    fun dictionariesAreSortedAndLoadLazily() {
        for (f in file("STPhrases").parentFile!!.listFiles()!!.filter { it.name.endsWith(".txt") }) {
            val d = OpenCcDict.parse(f.readText().toCharArray())
            for (i in 1 until d.size) assertTrue("${f.name} 第 ${i + 1} 行顺序不对", d.key(i - 1) < d.key(i))
        }
        assertEquals("头发", convert("t2s", "頭髮"))
        assertFalse("繁→简不该读入简→繁词组", "STPhrases" in loaded)
    }

    @Test
    fun edgeCases() {
        assertEquals("", convert("s2twp", ""))
        val ascii = "Hello, World! 123 😀 ——"
        assertEquals(ascii, convert("s2twp", ascii))
        val broken = "发\uD83D展\uDE00"                   // 半个代理对也不能崩
        assertEquals(broken.length, convert("s2tw", broken).length)
        val all = (0x3400..0x9FFF).map { it.toChar() }.joinToString("")
        for (c in listOf("s2tw", "tw2sp", "s2hkp")) assertTrue(convert(c, all).length > all.length * 9 / 10)
    }

    @Test
    fun fiftyThousandCharactersAreQuick() {
        val text = "里面的发票为何在台湾后面？干净的头发，软件和内存都要重新启动。".repeat(1700).take(50_000)
        convert("s2twp", text)
        val t = System.nanoTime()
        convert("s2twp", text)
        val ms = (System.nanoTime() - t) / 1_000_000
        println("5 万字：$ms ms")
        assertTrue("$ms ms", ms < 1500)
    }
}
