package com.capsopasme.toolbox.audio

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
 * 声音是静态缓冲区循环，播放期间本进程基本不被唤醒；只有定时结束用一次延时回调。
 */
class RainService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val synth = Executors.newSingleThreadExecutor()
    private lateinit var audio: AudioManager
    private var session: MediaSession? = null
    private var track: AudioTrack? = null
    private var shaper: VolumeShaper? = null
    private var focus: AudioFocusRequest? = null
    private var kind = RainKind.Rain
    private var volume = 0.8f
    private var generation = 0
    private var pausedByFocus = false
    private var noisyRegistered = false

    private val timerEnd = Runnable { fadeOutAndStop(FADE_SLEEP_MS) }
    private val idleStop = Runnable { shutdown() }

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
                override fun onStop() = fadeOutAndStop(FADE_STOP_MS)
                override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                    if (action == ACTION_STOP) fadeOutAndStop(FADE_STOP_MS)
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
            ACTION_STOP -> fadeOutAndStop(FADE_STOP_MS)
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
        main.removeCallbacks(idleStop)
        // 正在放同一种：只需刷新；暂停中则继续。淡出中的旧音轨（状态已是 Preparing）要重建。
        if (sameKind && RainPlayer.status == RainPlayer.Status.Playing) {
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
        if (track == null) RainPlayer.status = RainPlayer.Status.Preparing
        val wanted = ++generation
        synth.execute {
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

    private fun fader(t: AudioTrack, from: Float, to: Float, millis: Long): VolumeShaper? = try {
        t.createVolumeShaper(
            VolumeShaper.Configuration.Builder()
                .setDuration(millis)
                .setCurve(floatArrayOf(0f, 1f), floatArrayOf(from, to))
                .setInterpolatorType(VolumeShaper.Configuration.INTERPOLATOR_TYPE_LINEAR)
                .build(),
        )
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
        runCatching { t.pause() }
        RainPlayer.status = RainPlayer.Status.Paused
        refresh()
        // 暂停太久就收工，不长期占着前台服务
        main.removeCallbacks(idleStop)
        main.postDelayed(idleStop, PAUSE_LIMIT_MS)
    }

    private fun resume() {
        val t = track ?: return
        if (RainPlayer.status != RainPlayer.Status.Paused) return
        if (RainPlayer.endAt != 0L && SystemClock.elapsedRealtime() >= RainPlayer.endAt) {
            shutdown()
            return
        }
        if (!requestFocus()) return
        main.removeCallbacks(idleStop)
        pausedByFocus = false
        runCatching { t.play() }
        RainPlayer.status = RainPlayer.Status.Playing
        armTimer()
        refresh()
    }

    private fun setTimer(minutes: Int) {
        RainPlayer.endAt = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0L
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
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rain)
            .setContentTitle("雨声 · ${kind.label}")
            .setContentText(if (paused) "已暂停" else "正在播放")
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

    private fun fadeOutAndStop(millis: Long) {
        val t = track
        if (t == null || RainPlayer.status != RainPlayer.Status.Playing) {
            shutdown()
            return
        }
        generation++
        main.removeCallbacks(timerEnd)
        RainPlayer.status = RainPlayer.Status.Stopped
        RainPlayer.endAt = 0L
        fader(t, from = 1f, to = 0f, millis = millis)?.apply(VolumeShaper.Operation.PLAY)
        main.postDelayed(idleStop, millis + 50)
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
        main.removeCallbacks(idleStop)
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
    }
}
