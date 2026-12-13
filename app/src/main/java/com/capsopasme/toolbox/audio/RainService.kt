package com.capsopasme.toolbox.audio

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.VolumeShaper
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.capsopasme.toolbox.MainActivity
import com.capsopasme.toolbox.R
import com.capsopasme.toolbox.core.RainKind
import com.capsopasme.toolbox.core.RainSynth
import java.util.concurrent.Executors

/**
 * 雨声的前台服务（mediaPlayback）：熄屏、切到别的应用时继续播放。
 * 声音是静态缓冲区循环，播放期间本进程基本不被唤醒；定时结束用一次延时回调（出声期间系统本来就醒着）。
 */
class RainService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val synth = Executors.newSingleThreadExecutor()
    private lateinit var audio: AudioManager
    private lateinit var alarms: AlarmManager
    private var session: MediaSession? = null
    private var track: AudioTrack? = null
    private var shaper: VolumeShaper? = null
    private var focus: AudioFocusRequest? = null
    private var kind = RainKind.Rain
    private var volume = 0.8f
    @Volatile
    private var generation = 0      // 只在主线程写；合成线程读它来丢掉过时的任务
    private var pausedByFocus = false
    private var noisyRegistered = false

    private val timerEnd = Runnable { fadeOutForSleep() }

    /** 淡出走完，收工。 */
    private val fadeDone = Runnable { shutdown() }

    /**
     * 暂停太久的回收用系统闹钟而不是 Handler：Handler 按 uptimeMillis 走，熄屏休眠时会停表。
     * 这个闹钟不唤醒设备（到点后等设备下一次醒来再执行），进程内回调，不需要精确闹钟权限。
     */
    private val idleAlarm = AlarmManager.OnAlarmListener { shutdown() }

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // 耳机拔出 / 蓝牙断开：停掉，免得突然外放
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause(byFocus = false)
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> shutdown()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (RainPlayer.status == RainPlayer.Status.Playing) pause(byFocus = true)
            AudioManager.AUDIOFOCUS_GAIN -> if (pausedByFocus) resume()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        alarms = getSystemService(AlarmManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "雨声播放", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                setSound(null, null)
            },
        )
        session = MediaSession(this, "rain").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resume()
                override fun onPause() = pause(byFocus = false)
                override fun onStop() = stopPlayback()
                override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                    if (action == ACTION_STOP) stopPlayback()
                }
            }, main)
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                val next = RainKind.entries.getOrElse(intent.getIntExtra(EXTRA_KIND, 1)) { RainKind.Rain }
                volume = intent.getFloatExtra(EXTRA_VOLUME, 0.8f).coerceIn(0f, 1f)
                val minutes = intent.getIntExtra(EXTRA_MINUTES, KEEP_TIMER)
                if (minutes != KEEP_TIMER) setTimer(minutes)
                play(next)
            }
            ACTION_TIMER -> {
                setTimer(intent.getIntExtra(EXTRA_MINUTES, 0))
                refresh()
            }
            ACTION_VOLUME -> {
                volume = intent.getFloatExtra(EXTRA_VOLUME, volume).coerceIn(0f, 1f)
                track?.setVolume(volume)
            }
            ACTION_PAUSE -> pause(byFocus = false)
            ACTION_RESUME -> resume()
            ACTION_STOP -> stopPlayback()
            else -> shutdown()
        }
        // 进程重启后点到残留的通知按钮时，没有东西可控，别让服务空挂着
        if (intent?.action != ACTION_PLAY && track == null && RainPlayer.status == RainPlayer.Status.Stopped) stopSelf()
        return START_NOT_STICKY
    }

    private fun play(next: RainKind) {
        val sameKind = next == kind && track != null
        kind = next
        RainPlayer.kind = next
        // 必须尽快进入前台（合成之前），否则系统会以超时为由结束服务
        if (!goForeground()) return
        alarms.cancel(idleAlarm)
        // 正在放同一种：只需刷新（定时淡出中就拉回来）；暂停中则继续。
        // 按了停止后正在收尾的旧音轨（状态已是 Preparing）要重建。
        if (sameKind && RainPlayer.status == RainPlayer.Status.Playing) {
            if (RainPlayer.fading) revive()
            refresh()
            return
        }
        if (sameKind && RainPlayer.status == RainPlayer.Status.Paused) {
            resume()
            return
        }
        if (!requestFocus()) {
            RainPlayer.error = "现在无法获得音频焦点（可能正在通话）"
            shutdown()
            return
        }
        cancelFade()
        if (track == null) RainPlayer.status = RainPlayer.Status.Preparing
        val wanted = ++generation
        synth.execute {
            if (wanted != generation) return@execute      // 连着换音色时，过时的那些不必合成
            val built = build(next)
            main.post {
                if (wanted != generation) {
                    built?.release()
                    return@post
                }
                if (built == null) {
                    RainPlayer.error = "无法创建音频通道"
                    shutdown()
                } else {
                    start(built)
                }
            }
        }
    }

    private fun build(kind: RainKind): AudioTrack? {
        // 静态缓冲区偶尔分配失败时，退到更短的循环
        for (seconds in intArrayOf(20, 8)) {
            val pcm = try {
                RainSynth.loop(kind, seconds, SAMPLE_RATE)
            } catch (e: OutOfMemoryError) {
                continue
            }
            val t = staticTrack(pcm.samples, pcm.sampleRate, AudioFormat.CHANNEL_OUT_STEREO) ?: continue
            if (t.setLoopPoints(0, pcm.frames, -1) == AudioTrack.SUCCESS) return t
            t.release()
        }
        return null
    }

    private fun start(next: AudioTrack) {
        cancelFade()
        releaseTrack()
        track = next
        next.setVolume(volume)
        shaper = fader(next, from = 0f, to = 1f, millis = FADE_IN_MS)
        pausedByFocus = false
        try {
            next.play()
            shaper?.apply(VolumeShaper.Operation.PLAY)
        } catch (e: IllegalStateException) {
            RainPlayer.error = "播放失败"
            shutdown()
            return
        }
        if (!noisyRegistered) {
            ContextCompat.registerReceiver(
                this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyRegistered = true
        }
        RainPlayer.status = RainPlayer.Status.Playing
        refresh()
    }

    private fun curve(from: Float, to: Float, millis: Long): VolumeShaper.Configuration =
        VolumeShaper.Configuration.Builder()
            .setDuration(millis)
            .setCurve(floatArrayOf(0f, 1f), floatArrayOf(from, to))
            .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_LINEAR)
            .build()

    private fun fader(t: AudioTrack, from: Float, to: Float, millis: Long): VolumeShaper? = try {
        t.createVolumeShaper(curve(from, to, millis))
    } catch (e: Exception) {
        null
    }

    private fun pause(byFocus: Boolean) {
        val t = track ?: return
        if (RainPlayer.status != RainPlayer.Status.Playing) {
            if (!byFocus) pausedByFocus = false
            return
        }
        pausedByFocus = byFocus
        // 定时淡出途中按暂停或被打断：反正马上要停了，直接收工
        if (RainPlayer.fading) {
            shutdown()
            return
        }
        runCatching { t.pause() }
        RainPlayer.status = RainPlayer.Status.Paused
        refresh()
        // 暂停太久就收工，不长期占着前台服务
        alarms.setExact(
            AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + PAUSE_LIMIT_MS, ALARM_TAG, idleAlarm, main,
        )
    }

    private fun resume() {
        val t = track ?: return
        if (RainPlayer.status != RainPlayer.Status.Paused) return
        if (RainPlayer.endAt != 0L && SystemClock.elapsedRealtime() >= RainPlayer.endAt) {
            shutdown()
            return
        }
        if (!requestFocus()) return
        alarms.cancel(idleAlarm)
        pausedByFocus = false
        runCatching { t.play() }
        RainPlayer.status = RainPlayer.Status.Playing
        armTimer()
        refresh()
    }

    private fun setTimer(minutes: Int) {
        RainPlayer.endAt = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0L
        // 淡出途中改了定时（含改成不限）：说明还想听，把音量拉回来
        if (RainPlayer.fading) revive()
        armTimer()
    }

    private fun armTimer() {
        main.removeCallbacks(timerEnd)
        val end = RainPlayer.endAt
        if (end != 0L) main.postDelayed(timerEnd, (end - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
    }

    private fun requestFocus(): Boolean {
        val request = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setOnAudioFocusChangeListener(focusListener, main)
            .build()
            .also { focus = it }
        return audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun goForeground(): Boolean = try {
        startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        true
    } catch (e: Exception) {
        RainPlayer.error = "系统不允许后台播放"
        shutdown()
        false
    }

    /** 同步通知与锁屏媒体控件。 */
    private fun refresh() {
        val playing = RainPlayer.status != RainPlayer.Status.Paused
        session?.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "雨声 · ${kind.label}")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "工具箱")
                .build(),
        )
        session?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
                .addCustomAction(PlaybackState.CustomAction.Builder(ACTION_STOP, "停止", R.drawable.ic_stat_stop).build())
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    1f,
                )
                .build(),
        )
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(code: Int, name: String, icon: Int, title: String) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), title,
            PendingIntent.getService(
                this, code, Intent(this, RainService::class.java).setAction(name),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        ).build()
        val paused = RainPlayer.status == RainPlayer.Status.Paused
        val text = when {
            paused -> "已暂停"
            RainPlayer.fading -> "定时结束，正在淡出"
            else -> "正在播放"
        }
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rain)
            .setContentTitle("雨声 · ${kind.label}")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                if (paused) action(1, ACTION_RESUME, R.drawable.ic_stat_play, "继续")
                else action(2, ACTION_PAUSE, R.drawable.ic_stat_pause, "暂停"),
            )
            .addAction(action(3, ACTION_STOP, R.drawable.ic_stat_stop, "停止"))
        val style = Notification.MediaStyle().setShowActionsInCompactView(0, 1)
        session?.let { style.setMediaSession(it.sessionToken) }
        return builder.setStyle(style).build()
    }

    /** 用户点停止：界面立刻变为已停止，声音用很短的淡出收尾。 */
    private fun stopPlayback() {
        val t = track
        if (t == null || RainPlayer.status != RainPlayer.Status.Playing) {
            shutdown()
            return
        }
        generation++
        main.removeCallbacks(timerEnd)
        cancelFade()
        RainPlayer.status = RainPlayer.Status.Stopped
        RainPlayer.endAt = 0L
        ramp(t, to = 0f, millis = FADE_STOP_MS)
        main.postDelayed(fadeDone, FADE_STOP_MS + 50)
    }

    /** 定时到点：慢慢淡出。这段时间声音还在，状态仍是“播放中”，暂停、停止、续时照常可用。 */
    private fun fadeOutForSleep() {
        val t = track
        if (t == null || RainPlayer.status != RainPlayer.Status.Playing) {
            shutdown()
            return
        }
        generation++
        RainPlayer.fading = true
        RainPlayer.endAt = 0L
        ramp(t, to = 0f, millis = FADE_SLEEP_MS)
        main.postDelayed(fadeDone, FADE_SLEEP_MS + 50)
        refresh()
    }

    /** 把淡出中的声音拉回来。 */
    private fun revive() {
        cancelFade()
        track?.let { ramp(it, to = 1f, millis = FADE_IN_MS) }
    }

    private fun cancelFade() {
        main.removeCallbacks(fadeDone)
        RainPlayer.fading = false
    }

    /** 从当前的淡入淡出音量平滑走到 [to]（0 或 1），不管上一段走到了哪里。 */
    private fun ramp(t: AudioTrack, to: Float, millis: Long) {
        val from = 1f - to
        val current = shaper
        if (current != null) {
            // join = true：新曲线从此刻的音量接着走
            runCatching { current.replace(curve(from, to, millis), VolumeShaper.Operation.PLAY, true) }
        } else {
            shaper = fader(t, from, to, millis)?.also { it.apply(VolumeShaper.Operation.PLAY) }
        }
    }

    private fun releaseTrack() {
        shaper?.let { runCatching { it.close() } }
        shaper = null
        track?.let { t ->
            runCatching { t.pause() }
            runCatching { t.flush() }
            t.release()
        }
        track = null
    }

    private fun shutdown() {
        releaseAll()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseAll() {
        generation++
        main.removeCallbacks(timerEnd)
        cancelFade()
        alarms.cancel(idleAlarm)
        releaseTrack()
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
        if (noisyRegistered) {
            unregisterReceiver(noisy)
            noisyRegistered = false
        }
        RainPlayer.status = RainPlayer.Status.Stopped
        RainPlayer.endAt = 0L
    }

    override fun onDestroy() {
        releaseAll()
        session?.release()
        session = null
        synth.shutdown()
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "com.capsopasme.toolbox.rain.PLAY"
        const val ACTION_STOP = "com.capsopasme.toolbox.rain.STOP"
        const val ACTION_PAUSE = "com.capsopasme.toolbox.rain.PAUSE"
        const val ACTION_RESUME = "com.capsopasme.toolbox.rain.RESUME"
        const val ACTION_VOLUME = "com.capsopasme.toolbox.rain.VOLUME"
        const val ACTION_TIMER = "com.capsopasme.toolbox.rain.TIMER"
        const val EXTRA_KIND = "kind"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_VOLUME = "volume"

        /** [EXTRA_MINUTES] 取此值表示沿用当前的定时。 */
        const val KEEP_TIMER = -1

        private const val CHANNEL = "rain"
        private const val NOTIFICATION_ID = 41
        private const val SAMPLE_RATE = 48_000
        private const val FADE_IN_MS = 900L
        private const val FADE_STOP_MS = 350L
        private const val FADE_SLEEP_MS = 8_000L
        private const val PAUSE_LIMIT_MS = 10 * 60_000L
        private const val ALARM_TAG = "rain.idle"
    }
}
