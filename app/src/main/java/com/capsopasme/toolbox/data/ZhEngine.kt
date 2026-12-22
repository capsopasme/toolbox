package com.capsopasme.toolbox.data

import android.content.Context
import com.capsopasme.toolbox.core.OpenCc
import com.capsopasme.toolbox.core.OpenCcDict

/** 简繁转换引擎：词典来自 assets/opencc，第一次用到某个方向时才读入，离开页面就放掉。 */
object ZhEngine {
    @Volatile
    private var instance: OpenCc? = null

    /** 转换会读词典，请在后台线程用。 */
    fun get(context: Context): OpenCc {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val assets = context.applicationContext.assets
            return OpenCc { name ->
                OpenCcDict.parse(assets.open("opencc/$name.txt").use { it.readBytes() }.toString(Charsets.UTF_8).toCharArray())
            }.also { instance = it }
        }
    }

    fun release() {
        instance = null
    }
}
