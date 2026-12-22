package com.capsopasme.toolbox.tools

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.audio.AndroidMic
import com.capsopasme.toolbox.audio.MicSource
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.Instrument
import com.capsopasme.toolbox.core.NoteMatch
import com.capsopasme.toolbox.core.Notes
import com.capsopasme.toolbox.core.PitchDetector
import com.capsopasme.toolbox.core.PitchSmoother
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppText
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
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val WINDOW = 4096
private const val IN_TUNE_CENTS = 5.0

@Composable
fun TunerTool(onBack: () -> Unit) {
    val ctx = LocalContext.current
    if (!remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) }) {
        ToolScaffold("调音器", onBack, scroll = false) {
            NoticePanel(Ic.Mic, "此设备没有麦克风", "调音器需要麦克风。")
        }
        return
    }
    TunerScreen(onBack, remember { AndroidMic(ctx.applicationContext, WINDOW) })
}

@Composable
internal fun TunerScreen(onBack: () -> Unit, mic: MicSource) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    val resumed = rememberResumed()
    val access = rememberAccess(Manifest.permission.RECORD_AUDIO)
    val granted = access.granted.isNotEmpty()

    var instrumentIndex by rememberIntPref("tuner_instrument", 0)
    var a4 by rememberIntPref("tuner_a4", 440)
    var locked by remember { mutableIntStateOf(-1) }        // 手动锁定的弦；-1 为自动
    var freq by remember { mutableStateOf<Double?>(null) }
    var failed by remember { mutableStateOf(false) }
    var deaf by remember { mutableStateOf(false) }          // 麦克风给的全是零
    var muted by remember { mutableStateOf(false) }         // 系统明确说静音了本应用
    var attempt by remember { mutableIntStateOf(0) }
    var idle by remember { mutableStateOf(false) }

    val active = granted && resumed
    DisposableEffect(active, attempt) {
        var alive = active
        if (active) {
            failed = false
            val detector = PitchDetector(mic.sampleRate, WINDOW)
            val smoother = PitchSmoother()
            val main = Handler(Looper.getMainLooper())
            var zeros = 0
            val ok = mic.start(
                onBlock = { buf, n ->
                    val reading = if (n >= WINDOW) detector.detect(buf) else null
                    val shown = smoother.push(reading?.freq, SystemClock.elapsedRealtime())
                    zeros = if (buf.all { it == 0f }) zeros + 1 else 0
                    val silent = zeros >= 40               // 约 3.4 秒，留出换录音源的时间
                    val mutedNow = mic.mutedBySystem
                    main.post {
                        if (alive) {
                            freq = shown
                            deaf = silent
                            muted = mutedNow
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
            freq = null
            deaf = false
        }
    }

    // 两分钟没听到任何音高就把熄屏交还给系统
    val hearing = freq != null
    LaunchedEffect(hearing, active) {
        idle = false
        if (!hearing) {
            delay(120_000)
            idle = true
        }
    }
    KeepScreenOn(active && !idle)

    val instrument = Instrument.entries.getOrElse(instrumentIndex) { Instrument.Chromatic }
    val match: NoteMatch? = freq?.let { f ->
        val midi = instrument.strings.getOrNull(locked)
        if (midi != null) {
            NoteMatch(midi, (Notes.midiOf(f, a4) - midi) * 100, Notes.frequency(midi, a4))
        } else {
            Notes.match(f, a4, instrument)
        }
    }
    val cents = match?.cents ?: 0.0
    val inTune = match != null && abs(cents) <= IN_TUNE_CENTS
    LaunchedEffect(inTune, match?.midi) {
        if (inTune) {
            delay(300)
            haptics.confirm()
        }
    }
    val tone by animateColorAsState(
        when {
            match == null -> pal.textTertiary
            inTune -> pal.success
            else -> pal.accent
        },
        tween(160),
        label = "tune",
    )
    val needle = rememberSmooth(tauMs = 80f, eps = 0.1f) { cents.toFloat().coerceIn(-50f, 50f) }

    ToolScaffold("调音器", onBack, scroll = false) {
        if (!granted) {
            AccessPanel(access, Ic.Mic, "需要麦克风权限", "声音只在内存里分析音高，不录音、不保存，离开本页即停止。")
            return@ToolScaffold
        }
        Segmented(
            Instrument.entries.map { it.label },
            instrumentIndex,
            { instrumentIndex = it; locked = -1; haptics.tick() },
        )
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.fillMaxWidth().height(150.dp)) {
                    val pivot = Offset(size.width / 2, size.height - 6.dp.toPx())
                    val r = minOf(size.height - 16.dp.toPx(), size.width * 0.6f)
                    val arcSize = Size(2 * r, 2 * r)
                    val topLeft = Offset(pivot.x - r, pivot.y - r)
                    drawArc(pal.surfaceAlt, 220f, 100f, false, topLeft, arcSize, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                    drawArc(pal.success, 265f, 10f, false, topLeft, arcSize, style = Stroke(5.dp.toPx()))
                    fun at(c: Float, radius: Float): Offset {
                        val a = Math.toRadians(c.toDouble())    // 1 音分 = 1°
                        return Offset(pivot.x + (radius * sin(a)).toFloat(), pivot.y - (radius * cos(a)).toFloat())
                    }
                    for (c in -50..50 step 5) {
                        val major = c % 25 == 0
                        val len = if (major) 16.dp.toPx() else if (c % 10 == 0) 11.dp.toPx() else 6.dp.toPx()
                        drawLine(
                            if (major) pal.textSecondary else pal.textTertiary,
                            at(c.toFloat(), r - 10.dp.toPx()),
                            at(c.toFloat(), r - 10.dp.toPx() - len),
                            if (major) 2.dp.toPx() else 1.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    drawLine(tone, pivot, at(needle.value, r - 4.dp.toPx()), 3.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(tone, 7.dp.toPx(), pivot)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    AppText(
                        match?.name ?: "—",
                        style = T.bigNumber.copy(fontSize = 88.sp, lineHeight = 100.sp, fontWeight = FontWeight.Medium),
                        color = if (match == null) pal.textTertiary else pal.text,
                        maxLines = 1,
                    )
                    if (match != null) {
                        AppText(match.octave.toString(), Modifier.padding(start = 4.dp, bottom = 16.dp), T.display, pal.textSecondary)
                    }
                }
                AppText(
                    if (match != null && freq != null) {
                        "${Fmt.fixed(freq!!, 1)} Hz · 目标 ${Fmt.fixed(match.targetFreq, 1)} Hz"
                    } else {
                        "检测范围约 30–4000 Hz"
                    },
                    style = T.numberSmall,
                    color = pal.textSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                val off = cents.roundToInt()
                val offText = if (off > 0) "+$off 音分" else "$off 音分"
                AppText(
                    when {
                        failed -> "打不开麦克风，可能被其他应用占用"
                        deaf -> "收不到声音"
                        match == null -> "请弹奏或发出一个长音"
                        inTune -> "音准 · $offText"
                        cents < 0 -> "偏低 · $offText"
                        else -> "偏高 · $offText"
                    },
                    style = T.heading,
                    color = if (failed || deaf) pal.danger else tone,
                    textAlign = TextAlign.Center,
                )
                if (deaf && !failed) DeafHint(muted)
                if (failed) {
                    Spacer(Modifier.height(10.dp))
                    Pill("重试", { attempt++ }, icon = Ic.Reset)
                }
            }
        }
        if (RainPlayer.status == RainPlayer.Status.Playing) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppText("声音正在播放，会干扰识别", Modifier.weight(1f), T.caption, pal.danger)
                Pill("暂停播放", { RainPlayer.pause(ctx) })
            }
        }
        if (instrument.strings.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                instrument.strings.forEachIndexed { i, midi ->
                    Pill(
                        Notes.label(midi),
                        { locked = if (locked == i) -1 else i; haptics.tick() },
                        selected = if (locked >= 0) locked == i else match?.midi == midi,
                    )
                }
            }
            AppText(
                if (locked >= 0) "已锁定这根弦，再点一次恢复自动" else "自动识别最接近的弦，点按可锁定",
                Modifier.fillMaxWidth().padding(top = 8.dp),
                T.caption,
                pal.textTertiary,
                textAlign = TextAlign.Center,
            )
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppText("基准音 A4", Modifier.weight(1f).padding(start = 4.dp), T.body)
            IconBtn(Ic.Minus, { if (a4 > Notes.A4_MIN) { a4--; haptics.tick() } }, background = pal.surfaceAlt, size = 40.dp, iconSize = 18.dp)
            AppText("$a4 Hz", Modifier.width(76.dp), T.title.copy(fontFeatureSettings = "tnum"), textAlign = TextAlign.Center, maxLines = 1)
            IconBtn(Ic.Plus, { if (a4 < Notes.A4_MAX) { a4++; haptics.tick() } }, background = pal.surfaceAlt, size = 40.dp, iconSize = 18.dp)
        }
        AppText(
            "声音只在内存里分析，不录音。安静处靠近乐器最准。",
            Modifier.fillMaxWidth(),
            T.caption,
            pal.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}
