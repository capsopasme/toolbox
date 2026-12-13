package com.capsopasme.toolbox.audio

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.capsopasme.toolbox.core.RainKind

/**
 * 雨声的播放状态（界面读）与控制入口（界面调）。真正的播放在 [RainService] 里，
 * 两者同进程；进程没了状态自然清零。只在主线程读写。
 */
object RainPlayer {
    enum class Status { Stopped, Preparing, Playing, Paused }

    var status by mutableStateOf(Status.Stopped)
        internal set

    var kind by mutableStateOf(RainKind.Rain)
        internal set

    /** 定时到点后的淡出阶段（此时 [status] 仍是 [Status.Playing]）。 */
    var fading by mutableStateOf(false)
        internal set

    /** 定时结束的时刻（elapsedRealtime 毫秒）；0 表示不定时。 */
    var endAt by mutableStateOf(0L)
        internal set

    /** 最近一次启动失败的原因。 */
    var error by mutableStateOf<String?>(null)
        internal set

    fun play(ctx: Context, kind: RainKind, minutes: Int, volume: Float) {
        this.kind = kind
        error = null
        if (status == Status.Stopped) status = Status.Preparing
        val intent = Intent(ctx, RainService::class.java)
            .setAction(RainService.ACTION_PLAY)
            .putExtra(RainService.EXTRA_KIND, kind.ordinal)
            .putExtra(RainService.EXTRA_MINUTES, minutes)
            .putExtra(RainService.EXTRA_VOLUME, volume)
        try {
            ctx.startForegroundService(intent)
        } catch (e: Exception) {
            status = Status.Stopped
            error = "系统不允许启动播放服务"
        }
    }

    fun stop(ctx: Context) = send(ctx, Intent(ctx, RainService::class.java).setAction(RainService.ACTION_STOP))

    fun pause(ctx: Context) = send(ctx, Intent(ctx, RainService::class.java).setAction(RainService.ACTION_PAUSE))

    fun resume(ctx: Context) = send(ctx, Intent(ctx, RainService::class.java).setAction(RainService.ACTION_RESUME))

    fun setVolume(ctx: Context, volume: Float) =
        send(ctx, Intent(ctx, RainService::class.java).setAction(RainService.ACTION_VOLUME).putExtra(RainService.EXTRA_VOLUME, volume))

    fun setTimer(ctx: Context, minutes: Int) =
        send(ctx, Intent(ctx, RainService::class.java).setAction(RainService.ACTION_TIMER).putExtra(RainService.EXTRA_MINUTES, minutes))

    /** 只对已经在运行的服务发指令。 */
    private fun send(ctx: Context, intent: Intent) {
        if (status == Status.Stopped) return
        try {
            ctx.startService(intent)
        } catch (e: Exception) {
            status = Status.Stopped
        }
    }
}
