package com.capsopasme.toolbox.core

/**
 * 录音源轮换。某个源一上来就只送纯零时换下一个；全部试过仍是零，就回到首选源上等声音恢复。
 * 一旦听到过非零数据，就认定当前源可用、不再轮换：之后的纯零是被外部静音，换源也没用。
 * 本身不加锁，跨线程使用时由调用方同步。
 *
 * @param patience 连续多少个纯零采样后换源
 */
class SourceRotation(private val sources: List<Int>, private val patience: Int) {
    private var index = 0
    private var silentSamples = 0
    private var exhausted = false
    private var heard = false

    init {
        require(sources.isNotEmpty() && patience > 0)
    }

    val size: Int get() = sources.size
    val current: Int get() = sources[index]

    /** 每次开始采集前调用。听到过声音就沿用那个源（分贝统计跨暂停保留，换算基准不能变）。 */
    fun restart() {
        silentSamples = 0
        if (!heard) {
            index = 0
            exhausted = false
        }
    }

    /** 换到下一个源；走完一圈后不再因静音轮换。 */
    fun skip() {
        silentSamples = 0
        index++
        if (index == sources.size) {
            index = 0
            exhausted = true
        }
    }

    /** 每块数据调用一次；返回 true 表示应按新的 [current] 重新打开。 */
    fun onBlock(silent: Boolean, samples: Int): Boolean {
        if (!silent) {
            heard = true
            silentSamples = 0
            return false
        }
        if (heard || exhausted || sources.size == 1) return false
        silentSamples += samples
        if (silentSamples < patience) return false
        skip()
        return true
    }
}
