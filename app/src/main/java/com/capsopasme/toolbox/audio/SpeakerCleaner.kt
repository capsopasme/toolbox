package com.capsopasme.toolbox.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.capsopasme.toolbox.core.CleanTone

/** 扬声器清理音的播放：有限次循环（播完自己停），且只走机身扬声器。 */
class SpeakerCleaner(context: Context, private val onInterrupted: () -> Unit) {
    private val audio = context.applicationContext.getSystemService(AudioManager::class.java)
    private var track: AudioTrack? = null

    /** 清理期间让别的声音先停一下；被抢走焦点（来电等）就停。 */
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setOnAudioFocusChangeListener { change -> if (change < 0) onInterrupted() }
        .build()

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            // 中途接上耳机 / 蓝牙：立刻停，清理音很响
            if (track != null && addedDevices?.any { it.isSink && it.type in EXTERNAL } == true) onInterrupted()
        }
    }

    /** 当前是否接着耳机 / 蓝牙等外部输出。 */
    fun externalOutput(): Boolean = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in EXTERNAL }

    /** 媒体音量占最大值的比例。 */
    fun volumeFraction(): Float {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        return if (max > 0) audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max else 0f
    }

    fun start(tone: CleanTone): Boolean {
        stop()
        val t = staticTrack(tone.samples, tone.sampleRate, AudioFormat.CHANNEL_OUT_MONO) ?: return false
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?.let { t.setPreferredDevice(it) }
        // loopCount 是“再重复几次”
        if (tone.loops > 1 && t.setLoopPoints(0, tone.samples.size, tone.loops - 1) != AudioTrack.SUCCESS) {
            t.release()
            return false
        }
        // 拿不到焦点（正在通话等）就不出声：清理音很响
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            t.release()
            return false
        }
        return try {
            t.play()
            track = t
            audio.registerAudioDeviceCallback(devices, null)
            true
        } catch (e: IllegalStateException) {
            audio.abandonAudioFocusRequest(focus)
            t.release()
            false
        }
    }

    fun stop() {
        val t = track ?: return
        track = null
        audio.unregisterAudioDeviceCallback(devices)
        audio.abandonAudioFocusRequest(focus)
        runCatching { t.pause() }
        runCatching { t.flush() }
        t.release()
    }

    private companion object {
        val EXTERNAL = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID,
            26, // TYPE_BLE_HEADSET（API 31）
            27, // TYPE_BLE_SPEAKER（API 31）
            30, // TYPE_BLE_BROADCAST（API 33）
            // Type-C 音箱 / 声卡、有线外放、投屏与底座：清理音同样不该从这些地方出来
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_AUX_LINE,
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            29, // TYPE_HDMI_EARC（API 31）
            AudioDeviceInfo.TYPE_DOCK,
            31, // TYPE_DOCK_ANALOG（API 34）
        )
    }
}
