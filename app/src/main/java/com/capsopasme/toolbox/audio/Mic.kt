package com.capsopasme.toolbox.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process

/** 麦克风采样来源（测试里换成合成信号）。 */
interface MicSource {
    val sampleRate: Int

    /** 是否用的是未经系统处理的录音源（决定分贝换算基准）。 */
    val unprocessed: Boolean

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
 */
class AndroidMic(context: Context, private val blockSize: Int) : MicSource {
    override val unprocessed: Boolean =
        context.getSystemService(AudioManager::class.java)
            ?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"

    override val sampleRate = 48_000

    private class Session(val record: AudioRecord) {
        @Volatile
        var running = true
        var released = false
        lateinit var thread: Thread
    }

    private var session: Session? = null

    @SuppressLint("MissingPermission") // 调用方先确认过权限；没有权限时构造会失败，下面接住了
    override fun start(onBlock: (FloatArray, Int) -> Unit, onError: () -> Unit): Boolean {
        stop()
        val source = if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        var record: AudioRecord? = null
        val opened = try {
            val min = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            if (min <= 0) return false
            val r = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(min * 2, blockSize * 4 * 2))
                .build()
            record = r
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                false
            } else {
                r.startRecording()
                r.recordingState == AudioRecord.RECORDSTATE_RECORDING
            }
        } catch (e: Exception) {
            false
        }
        val r = record
        if (!opened || r == null) {
            r?.release()
            return false
        }

        val s = Session(r)
        s.thread = Thread({ capture(s, onBlock, onError) }, "mic")
        session = s
        s.thread.start()
        return true
    }

    private fun capture(s: Session, onBlock: (FloatArray, Int) -> Unit, onError: () -> Unit) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val buf = FloatArray(blockSize)
        var filled = 0
        try {
            while (s.running) {
                val n = s.record.read(buf, filled, blockSize - filled, AudioRecord.READ_BLOCKING)
                if (n <= 0) {
                    if (s.running) onError()
                    break
                }
                filled += n
                if (filled >= blockSize) {
                    if (s.running) onBlock(buf, filled)
                    filled = 0
                }
            }
        } catch (e: RuntimeException) {
            if (s.running) onError()
        } finally {
            synchronized(s) {
                s.released = true
                s.record.release()
            }
        }
    }

    override fun stop() {
        val s = session ?: return
        session = null
        s.running = false
        synchronized(s) {
            if (!s.released) {
                try {
                    s.record.stop()
                } catch (_: IllegalStateException) {
                }
            }
        }
        try {
            s.thread.join(300)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
