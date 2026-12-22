package com.capsopasme.toolbox.tools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.audio.RainService
import com.capsopasme.toolbox.core.RainKind
import com.capsopasme.toolbox.data.Prefs
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppSlider
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.pressable
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberResumed
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val TIMERS = intArrayOf(0, 15, 30, 60, 90)

/** 按上次选的声音、定时和音量播放（快捷标签用）。 */
internal fun playLastSound(ctx: Context, prefs: Prefs) {
    val kind = RainKind.entries.getOrElse(prefs.getInt("rain_kind", RainKind.Rain.ordinal)) { RainKind.Rain }
    val minutes = TIMERS[prefs.getInt("rain_timer", 0).coerceIn(0, TIMERS.lastIndex)]
    RainPlayer.play(ctx, kind, minutes, prefs.getInt("rain_volume", 80) / 100f)
}

/** 剩余时间：不足一小时显示 分:秒。 */
internal fun formatRemaining(ms: Long): String {
    val s = (ms.coerceAtLeast(0L) + 999) / 1000
    val h = s / 3600
    val m = s / 60 % 60
    val sec = s % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}"
    else "${m.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}"
}

@Composable
fun RainTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()
    val resumed = rememberResumed()

    var kindPref by rememberIntPref("rain_kind", RainKind.Rain.ordinal)
    var timerPref by rememberIntPref("rain_timer", 0)
    var volume by rememberIntPref("rain_volume", 80)        // 百分比
    var askedNotify by rememberBoolPref("rain_asked_notify", false)

    val status = RainPlayer.status
    val active = status != RainPlayer.Status.Stopped
    val kind = if (active) RainPlayer.kind else RainKind.entries.getOrElse(kindPref) { RainKind.Rain }
    val minutes = TIMERS[timerPref.coerceIn(0, TIMERS.lastIndex)]

    fun start(k: RainKind, timer: Int) = RainPlayer.play(ctx, k, timer, volume / 100f)

    // 通知权限只问一次；不给也照常播放，只是看不到通知栏控制
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start(kind, minutes) }

    fun startFresh(k: RainKind) {
        if (Build.VERSION.SDK_INT >= 33 && !askedNotify &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotify = true
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            start(k, minutes)
        }
    }

    LaunchedEffect(RainPlayer.error) {
        RainPlayer.error?.let {
            toast(it)
            RainPlayer.error = null       // 提示过就清掉，下次进页面不重复弹
        }
    }

    // 倒计时只在界面可见时走表
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val endAt = RainPlayer.endAt
    LaunchedEffect(endAt, resumed) {
        while (resumed && endAt != 0L) {
            now = SystemClock.elapsedRealtime()
            delay(1000 - (now % 1000))
        }
    }

    ToolScaffold("雨声与海浪", onBack) {
        for (row in RainKind.shelf.chunked(2)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (k in row) {
                    KindCard(k, k == kind, Modifier.weight(1f)) {
                        haptics.tick()
                        kindPref = k.ordinal
                        // 淡出途中点音色 = 还想听：按当前选的时长重新定时
                        if (active) RainPlayer.play(ctx, k, if (RainPlayer.fading) minutes else RainService.KEEP_TIMER, volume / 100f)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val playing = status == RainPlayer.Status.Playing
            Box(
                Modifier
                    .size(96.dp)
                    .semantics { contentDescription = if (playing) "暂停" else "播放" }
                    .pressable(enabled = status != RainPlayer.Status.Preparing, pressedScale = 0.9f) {
                        haptics.click()
                        when (status) {
                            RainPlayer.Status.Stopped -> startFresh(kind)
                            RainPlayer.Status.Playing -> RainPlayer.pause(ctx)
                            RainPlayer.Status.Paused -> RainPlayer.resume(ctx)
                            RainPlayer.Status.Preparing -> {}
                        }
                    }
                    .clip(CircleShape)
                    .background(pal.accent),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(if (playing) Ic.Pause else Ic.Play, pal.onAccent, size = 40.dp)
            }
            Spacer(Modifier.height(12.dp))
            AppText(
                when (status) {
                    RainPlayer.Status.Stopped -> "点按播放"
                    RainPlayer.Status.Preparing -> "正在合成…"
                    RainPlayer.Status.Playing -> when {
                        RainPlayer.fading -> "定时结束，正在淡出"
                        endAt != 0L -> "${formatRemaining(endAt - now)} 后停止"
                        else -> "正在播放"
                    }
                    RainPlayer.Status.Paused -> "已暂停"
                },
                style = T.label.copy(fontFeatureSettings = "tnum"),
                color = pal.textSecondary,
            )
        }

        Spacer(Modifier.height(20.dp))
        AppText("定时停止", Modifier.padding(start = 4.dp, bottom = 8.dp), T.section, pal.textSecondary)
        Segmented(
            TIMERS.map { if (it == 0) "不限" else "$it 分" },
            timerPref.coerceIn(0, TIMERS.lastIndex),
            {
                timerPref = it
                haptics.tick()
                if (active) RainPlayer.setTimer(ctx, TIMERS[it])
                now = SystemClock.elapsedRealtime()
            },
        )

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AppText("音量", Modifier.weight(1f), T.section, pal.textSecondary)
            AppText("$volume%", style = T.numberSmall, color = pal.textSecondary)
        }
        AppSlider(
            volume / 100f,
            {
                // 按 2% 取整：拖动时不必给服务发上百条指令
                val next = ((it * 50).roundToInt() * 2).coerceIn(0, 100)
                if (next != volume) {
                    volume = next
                    if (active) RainPlayer.setVolume(ctx, next / 100f)
                }
            },
            0f..1f,
        )

        AnimatedVisibility(active) {
            FlatButton(
                "停止播放",
                { haptics.click(); RainPlayer.stop(ctx) },
                Modifier.fillMaxWidth().padding(top = 8.dp),
                primary = false,
                icon = Ic.Stop,
            )
        }

        Spacer(Modifier.height(16.dp))
        AppText(
            "声音由手机现场合成、无缝循环，不带音频文件。\n粉红噪声是均匀的沙沙声，棕噪声更低沉，两者都没有起伏，用来盖住环境杂音。棕噪声以低频为主，戴耳机效果才完整。\n熄屏后继续播放；若中途被停，请把省电策略设为“无限制”。",
            style = T.caption,
            color = pal.textTertiary,
        )
    }
}

@Composable
private fun KindCard(kind: RainKind, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val pal = LocalPalette.current
    val bg by animateColorAsState(if (selected) pal.accent else pal.surface, tween(200), label = "rainBg")
    val fg by animateColorAsState(if (selected) pal.onAccent else pal.text, tween(200), label = "rainFg")
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .pressable(pressedScale = 0.96f, onClick = onClick)
            .clip(shape)
            .background(bg)
            .border(1.dp, pal.hairline, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        AppText(kind.label, style = T.tileTitle, color = fg)
        Spacer(Modifier.height(4.dp))
        AppText(kind.hint, style = T.caption, color = fg.copy(alpha = 0.75f), textAlign = TextAlign.Start)
    }
}
