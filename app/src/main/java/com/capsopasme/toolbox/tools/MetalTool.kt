package com.capsopasme.toolbox.tools

import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.MetalMeter
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.ChangeCounter
import com.capsopasme.toolbox.ui.KeepScreenOnWhileActive
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.SensorEffect
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.Toggle
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberResumed
import com.capsopasme.toolbox.ui.rememberSmooth
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/** 提示音：第一次用到时才创建；个别机型创建会抛异常，忽略即可。 */
private class Beeper {
    private var tone: ToneGenerator? = null

    fun beep() {
        try {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, 70).also { tone = it }
            t.startTone(ToneGenerator.TONE_PROP_BEEP, 40)
        } catch (_: RuntimeException) {
        }
    }

    fun release() {
        tone?.release()
        tone = null
    }
}

@Composable
fun MetalTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    val resumed = rememberResumed()
    val motion = remember { ChangeCounter(3f) }           // 磁场变了 3 µT 以上：手机还在移动

    var level by rememberIntPref("metal_level", 1)        // 0 低，1 中，2 高
    var sound by rememberBoolPref("metal_sound", false)
    val meter = remember { MetalMeter() }
    val beeper = remember { Beeper() }
    // 切到后台就把音频资源还给系统，回来再按需创建
    LifecycleResumeEffect(Unit) { onPauseOrDispose { beeper.release() } }

    var ready by remember { mutableStateOf(false) }
    var delta10 by remember { mutableIntStateOf(0) }       // 按 0.1 µT 取整，数值不变就不重组
    var field10 by remember { mutableIntStateOf(0) }
    var base10 by remember { mutableIntStateOf(0) }
    var strength by remember { mutableFloatStateOf(0f) }
    var detected by remember { mutableStateOf(false) }
    var accuracy by remember { mutableIntStateOf(SensorManager.SENSOR_STATUS_ACCURACY_HIGH) }

    val threshold = MetalMeter.THRESHOLDS[level.coerceIn(0, 2)]

    val available = SensorEffect(
        Sensor.TYPE_MAGNETIC_FIELD,
        periodUs = 50_000,
        onAccuracy = { accuracy = it },
    ) { v ->
        meter.push(v[0], v[1], v[2])
        val base = meter.baseline
        ready = base != null
        val d = meter.delta
        field10 = (meter.field * 10).roundToInt()
        motion.feed(meter.field.toFloat())
        base10 = ((base ?: 0.0) * 10).roundToInt()
        delta10 = (abs(d) * 10).roundToInt()
        strength = if (base != null) MetalMeter.strength(d, threshold) else 0f
        // 迟滞：刚好卡在阈值上时不来回跳
        detected = base != null && abs(d) >= if (detected) threshold * 0.75 else threshold
    }

    LaunchedEffect(detected, resumed) {
        if (!detected || !resumed) return@LaunchedEffect
        while (true) {
            haptics.detent()
            if (sound) beeper.beep()
            delay(MetalMeter.pulseInterval(strength))
        }
    }

    KeepScreenOnWhileActive(motion.count, busy = detected)

    val arc = rememberSmooth(tauMs = 90f, eps = 0.002f) { strength }
    val arcColor by animateColorAsState(if (detected) pal.danger else pal.accent, tween(160), label = "metalArc")

    ToolScaffold("金属探测", onBack, scroll = false) {
        if (!available) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AppText("此设备没有磁场传感器", style = T.body, color = pal.textSecondary)
            }
            return@ToolScaffold
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(1f).padding(18.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = 16.dp.toPx()
                    val tl = Offset(w / 2, w / 2)
                    val sz = Size(size.width - w, size.height - w)
                    val stroke = Stroke(w, cap = StrokeCap.Round)
                    drawArc(pal.surfaceAlt, 135f, 270f, false, tl, sz, style = stroke)
                    val v = arc.value.coerceIn(0f, 1f)
                    if (v > 0.001f) drawArc(arcColor, 135f, 270f * v, false, tl, sz, style = stroke)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AppText("磁场偏移", style = T.caption, color = pal.textSecondary)
                    AppText(
                        if (ready) Fmt.fixed(delta10 / 10.0, if (delta10 >= 1000) 0 else 1) else "—",
                        style = T.bigNumber.copy(fontSize = 62.sp, lineHeight = 70.sp),
                        color = if (detected) pal.danger else pal.text,
                    )
                    AppText("µT", style = T.title, color = pal.textSecondary)
                    Spacer(Modifier.height(12.dp))
                    AppText(
                        when {
                            !ready -> "取基线中，请别靠近金属"
                            detected -> "发现磁性金属"
                            else -> "移动手机开始探测"
                        },
                        style = T.label,
                        color = if (detected) pal.danger else pal.textSecondary,
                    )
                }
            }
        }
        AppText(
            "总场 ${Fmt.fixed(field10 / 10.0, 1)} µT · 基线 ${if (ready) Fmt.fixed(base10 / 10.0, 1) else "—"} µT",
            Modifier.fillMaxWidth(),
            T.numberSmall,
            pal.textSecondary,
            textAlign = TextAlign.Center,
        )
        Row(
            Modifier.fillMaxWidth().height(32.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW && field10 != 0) {
                AppIcon(Ic.Warning, pal.danger, size = 16.dp)
                AppText("精度较低：画 ∞ 字校准后归零", Modifier.padding(start = 6.dp), T.caption, pal.danger)
            }
        }
        AppText("灵敏度", Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp), T.section, pal.textSecondary)
        Segmented(listOf("低", "中", "高"), level, { level = it; haptics.tick() })
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AppText("提示音", Modifier.weight(1f).padding(start = 4.dp), T.body)
            Toggle(sound, { sound = it; haptics.tick() })
        }
        FlatButton(
            "归零（以当前环境为基准）",
            { meter.rezero(); ready = false; detected = false; strength = 0f; delta10 = 0; haptics.click() },
            Modifier.fillMaxWidth(),
            primary = false,
            icon = Ic.Reset,
        )
        Spacer(Modifier.height(10.dp))
        AppText(
            "靠磁场变化感应，只能发现铁、钢、镍和磁铁；铜、铝、金、银探不出。先用钥匙在机身上扫一遍，找到最灵敏的位置。",
            Modifier.fillMaxWidth(),
            T.caption,
            pal.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}
