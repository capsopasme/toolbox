package com.capsopasme.toolbox.tools

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.audio.AndroidMic
import com.capsopasme.toolbox.audio.MicSource
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.LevelMeter
import com.capsopasme.toolbox.core.Loudness
import com.capsopasme.toolbox.core.SoundLevel
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.KeepScreenOn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberResumed
import com.capsopasme.toolbox.ui.rememberSmooth
import kotlin.math.roundToInt

private const val BLOCK = 4800              // 48 kHz 下每块 100 ms
private const val HISTORY = 600             // 最近 60 秒
private const val CALIBRATION_RANGE = 30

/** 最近一分钟的读数（环形缓冲，只在内存里）。 */
private class History {
    val values = FloatArray(HISTORY)
    var size = 0
        private set
    private var next = 0

    fun add(v: Float) {
        values[next] = v
        next = (next + 1) % HISTORY
        if (size < HISTORY) size++
    }

    /** 从最早到最新的第 [i] 个。 */
    operator fun get(i: Int): Float = values[(next - size + i + HISTORY) % HISTORY]

    fun clear() {
        size = 0
        next = 0
    }
}

@Composable
fun MeterTool(onBack: () -> Unit) {
    val ctx = LocalContext.current
    if (!remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) }) {
        ToolScaffold("分贝仪", onBack, scroll = false) {
            NoticePanel(Ic.Mic, "此设备没有麦克风", "分贝仪需要麦克风。")
        }
        return
    }
    MeterScreen(onBack, remember { AndroidMic(ctx.applicationContext, BLOCK) })
}

@Composable
internal fun MeterScreen(onBack: () -> Unit, mic: MicSource) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    val resumed = rememberResumed()
    val access = rememberAccess(Manifest.permission.RECORD_AUDIO)
    val granted = access.granted.isNotEmpty()

    var weighting by rememberIntPref("meter_weighting", 0)        // 0 = A 计权，1 = 不计权
    var calibration by rememberIntPref("meter_calibration", 0)
    var paused by remember { mutableStateOf(false) }
    var level by remember { mutableStateOf<SoundLevel?>(null) }
    var failed by remember { mutableStateOf(false) }
    var deaf by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var frame by remember { mutableIntStateOf(0) }               // 只用来让曲线重画
    val history = remember { History() }
    val weighted = weighting == 0
    // 统计对象跨暂停保留；换计权方式时重新开始
    val meter = remember(weighted) { LevelMeter(mic.sampleRate, weighted) }

    val active = granted && resumed && !paused
    DisposableEffect(active, attempt, meter) {
        var alive = active
        if (active) {
            failed = false
            val main = Handler(Looper.getMainLooper())
            var zeros = 0
            meter.restart()
            val ok = mic.start(
                onBlock = { buf, n ->
                    // 整块全零说明系统没给声音（麦克风被关掉等），不计入统计
                    val empty = buf.all { it == 0f }
                    zeros = if (empty) zeros + 1 else 0
                    // 换算基准跟着实际录音源走
                    val offset = if (mic.unprocessed) Loudness.OFFSET_UNPROCESSED else Loudness.OFFSET_RECOGNITION
                    val reading = if (empty) null else meter.push(buf, n, offset)
                    val silent = zeros >= 35               // 3.5 秒，留出换录音源的时间
                    val mutedNow = mic.mutedBySystem
                    main.post {
                        if (alive) {
                            deaf = silent
                            muted = mutedNow
                            if (reading != null) {
                                level = reading
                                history.add(reading.fast.toFloat())
                                frame++
                            }
                        }
                    }
                },
                onError = { main.post { if (alive) failed = true } },
            )
            if (!ok) failed = true
        }
        onDispose {
            alive = false
            mic.stop()
            deaf = false
        }
    }
    // 换计权方式后旧读数不再可比
    DisposableEffect(weighted) {
        level = null
        history.clear()
        frame++
        onDispose { }
    }
    KeepScreenOn(active)

    fun shown(db: Double) = (db + calibration).coerceIn(0.0, 140.0)

    val now = level?.let { shown(it.fast) }
    val arc = rememberSmooth(tauMs = 90f, eps = 0.002f) { ((now ?: 0.0) / 120.0).toFloat().coerceIn(0f, 1f) }
    val loud = level != null && shown(level!!.leq) >= 85
    val unit = if (weighted) "dB(A)" else "dB"

    ToolScaffold("分贝仪", onBack, scroll = false) {
        if (!granted) {
            AccessPanel(access, Ic.Mic, "需要麦克风权限", "声音只用来计算音量大小，不录音、不保存，离开本页即停止。")
            return@ToolScaffold
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AppText(
                    now?.let { Fmt.fixed(it, 1) } ?: "—",
                    style = T.bigNumber.copy(fontSize = 80.sp, lineHeight = 90.sp),
                    color = if (now != null && now >= 85) pal.danger else pal.text,
                    maxLines = 1,
                )
                AppText(unit, style = T.title, color = pal.textSecondary)
                Spacer(Modifier.height(14.dp))
                AppText(
                    when {
                        failed -> "打不开麦克风，可能被其他应用占用"
                        deaf -> "收不到声音"
                        level?.clipped == true -> "声音超出麦克风量程，读数偏低"
                        now != null -> Loudness.describe(now)
                        paused -> "已暂停"
                        else -> "正在测量…"
                    },
                    style = T.heading,
                    color = if (failed || deaf || level?.clipped == true || (now != null && now >= 85)) pal.danger else pal.accent,
                    textAlign = TextAlign.Center,
                )
                if (deaf && !failed) DeafHint(muted)
                if (failed) {
                    Spacer(Modifier.height(10.dp))
                    Pill("重试", { attempt++ }, icon = Ic.Reset)
                }
                Spacer(Modifier.height(20.dp))
                Canvas(Modifier.fillMaxWidth().height(12.dp).padding(horizontal = 6.dp)) {
                    val y = size.height / 2
                    drawLine(pal.surfaceAlt, Offset(0f, y), Offset(size.width, y), size.height, cap = StrokeCap.Round)
                    val v = arc.value
                    if (v > 0.001f) drawLine(pal.accent, Offset(0f, y), Offset(size.width * v, y), size.height, cap = StrokeCap.Round)
                    val danger = size.width * (85f / 120f)
                    drawLine(pal.danger, Offset(danger, -4.dp.toPx()), Offset(danger, size.height + 4.dp.toPx()), 2.dp.toPx())
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf("0", "30", "60", "90", "120").forEach { AppText(it, style = T.caption, color = pal.textTertiary) }
                }
                Spacer(Modifier.height(14.dp))
                Canvas(Modifier.fillMaxWidth().height(72.dp)) {
                    frame                                     // 订阅重画
                    for (db in intArrayOf(30, 60, 90)) {
                        val y = size.height * (1 - db / 120f)
                        drawLine(pal.hairline, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    }
                    val n = history.size
                    if (n >= 2) {
                        val step = size.width / (HISTORY - 1)
                        val x0 = size.width - (n - 1) * step
                        val path = Path()
                        for (i in 0 until n) {
                            val v = ((history[i] + calibration) / 120f).coerceIn(0f, 1f)
                            val x = x0 + i * step
                            val y = size.height * (1 - v)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, pal.accent, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                AppText("最近 60 秒", Modifier.padding(top = 4.dp), T.caption, pal.textTertiary)
            }
        }
        if (RainPlayer.status == RainPlayer.Status.Playing) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppText("雨声正在播放，会计入读数", Modifier.weight(1f), T.caption, pal.danger)
                Pill("暂停雨声", { RainPlayer.pause(ctx) })
            }
        }
        AppCard(padding = 12.dp) {
            Row(Modifier.fillMaxWidth()) {
                MeterStat("最低", level?.let { Fmt.fixed(shown(it.min), 1) } ?: "—", Modifier.weight(1f))
                MeterStat("平均 Leq", level?.let { Fmt.fixed(shown(it.leq), 1) } ?: "—", Modifier.weight(1f), loud)
                MeterStat("最高", level?.let { Fmt.fixed(shown(it.max), 1) } ?: "—", Modifier.weight(1f))
            }
        }
        if (loud) {
            AppText(
                "平均已超过 85 dB，长时间停留建议戴耳塞",
                Modifier.fillMaxWidth().padding(top = 6.dp),
                T.caption,
                pal.danger,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(10.dp))
        Segmented(listOf("A 计权（人耳）", "不计权"), weighting, { weighting = it; haptics.tick() })
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppText("校准", Modifier.weight(1f).padding(start = 4.dp), T.body)
            IconBtn(Ic.Minus, { if (calibration > -CALIBRATION_RANGE) { calibration--; haptics.tick() } }, background = pal.surfaceAlt, size = 40.dp, iconSize = 18.dp)
            AppText(
                (if (calibration > 0) "+" else "") + "$calibration dB",
                Modifier.width(76.dp),
                T.title.copy(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            IconBtn(Ic.Plus, { if (calibration < CALIBRATION_RANGE) { calibration++; haptics.tick() } }, background = pal.surfaceAlt, size = 40.dp, iconSize = 18.dp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FlatButton(
                if (paused) "继续测量" else "暂停",
                { paused = !paused; haptics.click() },
                Modifier.weight(1f),
                icon = if (paused) Ic.Play else Ic.Pause,
            )
            FlatButton(
                "重新统计",
                {
                    meter.requestReset()
                    level = null
                    history.clear()
                    frame++
                    haptics.click()
                },
                Modifier.weight(1f),
                primary = false,
                icon = Ic.Reset,
            )
        }
        Spacer(Modifier.height(8.dp))
        AppText(
            "手机麦克风未经计量校准，读数仅供参考。\n有标准声级计时，可用“校准”对齐。",
            Modifier.fillMaxWidth(),
            T.caption,
            pal.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MeterStat(label: String, value: String, modifier: Modifier, warn: Boolean = false) {
    val pal = LocalPalette.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AppText(label, style = T.caption, color = pal.textSecondary, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        AppText(value, style = T.heading.copy(fontFeatureSettings = "tnum"), color = if (warn) pal.danger else pal.text, maxLines = 1)
    }
}
