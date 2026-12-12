package com.capsopasme.toolbox.data

import android.content.Context
import android.icu.text.Transliterator
import com.capsopasme.toolbox.core.CharMapper
import com.capsopasme.toolbox.core.PhraseMap
import com.capsopasme.toolbox.core.TableMapper
import com.capsopasme.toolbox.core.ZhConverter

/** 系统 ICU 的 Hans-Hant / Hant-Hans 转换（字数全、体积为零）。 */
private class IcuMapper(private val toT: Transliterator, private val toS: Transliterator) : CharMapper {
    private val lock = Any()
    override fun s2t(text: String): String = synchronized(lock) { toT.transliterate(text) }
    override fun t2s(text: String): String = synchronized(lock) { toS.transliterate(text) }

    companion object {
        fun create(): IcuMapper? = try {
            val a = Transliterator.getInstance("Hans-Hant")
            val b = Transliterator.getInstance("Hant-Hans")
            val m = IcuMapper(a, b)
            // 自检：不通过就放弃 ICU，改用内置后备表。
            if (m.s2t("汉语简体") == "漢語簡體" && m.t2s("漢語簡體") == "汉语简体") m else null
        } catch (e: Throwable) {
            null
        }
    }
}

object ZhEngine {
    @Volatile
    private var instance: ZhConverter? = null

    /** 首次调用会读取 assets 并初始化（毫秒级），请在后台线程调用。 */
    fun get(context: Context): ZhConverter {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val am = context.applicationContext.assets
            fun lines(name: String): List<String> = am.open("zh/$name").bufferedReader(Charsets.UTF_8).use { it.readLines() }
            val mapper: CharMapper = IcuMapper.create() ?: TableMapper.parse(lines("chars.txt"))
            val conv = ZhConverter(
                chars = mapper,
                s2tPhrases = PhraseMap.parse(lines("phrases_s2t.txt")),
                t2sPhrases = PhraseMap.parse(lines("phrases_t2s.txt")),
                twVocab = PhraseMap.parse(lines("vocab_tw.txt")),
                s2tGuards = PhraseMap.parse(lines("guards_s2t.txt")),
            )
            instance = conv
            return conv
        }
    }
}
