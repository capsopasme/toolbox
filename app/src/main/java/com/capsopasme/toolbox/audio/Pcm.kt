package com.capsopasme.toolbox.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * 把一段 PCM 整个装进静态缓冲区的 AudioTrack：之后循环由系统混音器完成，
 * 本应用不需要任何线程持续喂数据（省电、不会因为卡顿爆音），也不落盘。
 * 失败时返回 null。
 */
fun staticTrack(samples: ShortArray, sampleRate: Int, channelMask: Int): AudioTrack? {
    val bytes = samples.size * 2
    var track: AudioTrack? = null
    return try {
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(bytes)
            .build()
        val written = track.write(samples, 0, samples.size)
        if (written != samples.size || track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            null
        } else {
            track
        }
    } catch (e: Exception) {
        track?.release()
        null
    } catch (e: OutOfMemoryError) {
        track?.release()
        null
    }
}
