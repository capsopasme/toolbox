package com.capsopasme.toolbox.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import com.capsopasme.toolbox.core.SourceRotation

/** 麦克风采样来源（测试里换成合成信号）。 */
interface MicSource {
    val sampleRate: Int

    /** 当前用的是否是未经系统处理的录音源（决定分贝换算基准）；换源时跟着变，在 onBlock 里读。 */
    val unprocessed: Boolean

    /** 系统是否明确表示把本应用静音了（别的应用正占着麦克风等）。 */
    val mutedBySystem: Boolean get() = false

    /**
     * 开始采集，每凑满一块就在采集线程回调 [onBlock]（数组会被复用，回调返回后不要再读）。
     * 打不开麦克风返回 false；中途出错回调 [onError]。
     */
    fun start(onBlock: (FloatArray, Int) -> Unit, onError: () -> Unit): Boolean

    fun stop()
}

/**
 * [AudioRecord] 实现。声音只经过一个复用的内存缓冲区，不写文件、不外传。
 * AudioRecord 由采集线程独占并由它释放，[stop] 只负责让读取返回，避免“读的同时被释放”。
 *
 * 首选“语音识别”录音源（系统要求它不做自动增益，语音输入也用它）；有些机型的某个录音源只给纯零，
 * 这时按 [SourceRotation] 换下一个。统一用 16 位 PCM，这是所有设备都必须支持的格式。
 */
class AndroidMic(context: Context, private val blockSize: Int) : MicSource {
    override val sampleRate = 48_000

    private val rotation = SourceRotation(
        buildList {
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            add(MediaRecorder.AudioSource.MIC)
            val audio = context.getSystemService(AudioManager::class.java)
            if (audio?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") {
                add(MediaRecorder.AudioSource.UNPROCESSED)
            }
        },
        patience = sampleRate,
    )

    override val unprocessed: Boolean get() = rotation.current == MediaRecorder.AudioSource.UNPROCESSED

    @Volatile
    override var mutedBySystem = false
        private set

    /** [record] 为 null 表示已释放；读写它要锁住本对象。 */
    private class Session(var record: AudioRecord?) {
        @Volatile
        var running = true
        lateinit var thread: Thread
    }

    private var session: Session? = null

    override fun start(onBlock: (FloatArray, Int) -> Unit, onError: () -> Unit): Boolean {
        stop()
        rotation.restart()
        mutedBySystem = false
        val record = openAny() ?: return false
        val s = Session(record)
        s.thread = Thread({ capture(s, record, onBlock, onError) }, "mic")
        session = s
        s.thread.start()
        return true
    }

    /**
     * 从当前源开始依次尝试，返回第一个能录音的。[s] 是发起换源的采集会话：它一旦被叫停就不再动 [rotation]
     * （[stop] 只等 300ms，旧线程可能还卡在打开录音机上，这时新会话已经在用 rotation 了）。
     */
    private fun openAny(s: Session? = null): AudioRecord? {
        repeat(rotation.size) {
            if (s != null && !s.running) return null
            open(rotation.current)?.let { return it }
            synchronized(rotation) { if (s == null || s.running) rotation.skip() }
        }
        return null
    }

    @SuppressLint("MissingPermission") // 调用方先确认过权限；没有权限时构造会失败，下面接住了
    private fun open(source: Int): AudioRecord? {
        var record: AudioRecord? = null
        try {
            val min = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return null
            val r = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(min * 2, blockSize * 2 * 2))
                .build()
            record = r
            if (r.state == AudioRecord.STATE_INITIALIZED) {
                r.startRecording()
                if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) return r
            }
        } catch (e: Exception) {
            // 落到下面释放
        }
        record?.release()
        return null
    }

    private fun capture(s: Session, first: AudioRecord, onBlock: (FloatArray, Int) -> Unit, onError: () -> Unit) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val raw = ShortArray(blockSize)
        val buf = FloatArray(blockSize)
        var record = first
        var filled = 0
        try {
            while (s.running) {
                val n = record.read(raw, filled, blockSize - filled, AudioRecord.READ_BLOCKING)
                if (n <= 0) {
                    if (s.running) onError()
                    break
                }
                filled += n
                if (filled < blockSize) continue
                filled = 0
                var silent = true
                for (i in 0 until blockSize) {
                    val v = raw[i]
                    if (v.toInt() != 0) silent = false
                    buf[i] = v / 32768f
                }
                val muted = silent && record.activeRecordingConfiguration?.isClientSilenced == true
                if (!s.running) break
                mutedBySystem = muted
                onBlock(buf, blockSize)
                // 被系统静音时换源没有用
                if (!muted && synchronized(rotation) { s.running && rotation.onBlock(silent, blockSize) }) {
                    // 旧的在锁内释放，新的在锁外打开，免得界面线程的 stop() 干等
                    synchronized(s) { release(s) }
                    val next = openAny(s)
                    if (next == null) {
                        if (s.running) onError()
                        break
                    }
                    record = next
                    synchronized(s) { s.record = next }   // 即使刚被叫停，也由下面的 finally 释放
                }
            }
        } catch (e: RuntimeException) {
            if (s.running) onError()
        } finally {
            synchronized(s) { release(s) }
        }
    }

    private fun release(s: Session) {
        s.record?.release()
        s.record = null
    }

    override fun stop() {
        val s = session ?: return
        session = null
        synchronized(rotation) { s.running = false }   // 这之后旧线程不会再改 rotation
        synchronized(s) {
            try {
                s.record?.stop()
            } catch (_: IllegalStateException) {
            }
        }
        try {
            s.thread.join(300)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
