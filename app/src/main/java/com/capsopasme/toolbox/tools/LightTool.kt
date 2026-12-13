package com.capsopasme.toolbox.tools

import android.hardware.Sensor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.Illuminance
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.ChangeCounter
import com.capsopasme.toolbox.ui.KeepScreenOnWhileActive
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.SensorEffect
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberSmooth
import kotlin.math.ln

@Composable
fun LightTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    val motion = remember { ChangeCounter(0.25f) }        // 按对数比较：亮度变化两三成才算

    // -1 表示还没有读数
    var lux by remember { mutableFloatStateOf(-1f) }
    var low by remember { mutableFloatStateOf(-1f) }
    var high by remember { mutableFloatStateOf(-1f) }
    var hold by remember { mutableStateOf(false) }
    // 定格时不用常亮：按系统时间熄屏即可
    KeepScreenOnWhileActive(motion.count, on = !hold)

    val available = SensorEffect(Sensor.TYPE_LIGHT, periodUs = 200_000) { v ->
        val x = v[0]
        if (!hold && x.isFinite() && x >= 0f) {
            lux = x
            motion.feed(ln(x + 5f))
            if (low < 0f || x < low) low = x
            if (x > high) high = x
        }
    }

    val bar = rememberSmooth(tauMs = 120f, eps = 0.002f) { if (lux < 0f) 0f else Illuminance.fraction(lux) }

    ToolScaffold("光照强度", onBack, scroll = false) {
        if (!available) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AppText("此设备没有光线传感器", style = T.body, color = pal.textSecondary)
            }
            return@ToolScaffold
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AppText(
                    if (lux < 0f) "—" else Illuminance.format(lux),
                    style = T.bigNumber.copy(fontSize = 76.sp, lineHeight = 86.sp),
                )
                AppText("lx（勒克斯）", style = T.title, color = pal.textSecondary)
                Spacer(Modifier.height(16.dp))
                AppText(
                    if (lux < 0f) "等待读数…" else Illuminance.describe(lux),
                    style = T.heading,
                    color = pal.accent,
                )
                Spacer(Modifier.height(28.dp))
                Canvas(Modifier.fillMaxWidth().height(12.dp).padding(horizontal = 6.dp)) {
                    val y = size.height / 2
                    drawLine(pal.surfaceAlt, Offset(0f, y), Offset(size.width, y), size.height, cap = StrokeCap.Round)
                    val v = bar.value.coerceIn(0f, 1f)
                    if (v > 0.001f) {
                        drawLine(pal.accent, Offset(0f, y), Offset(size.width * v, y), size.height, cap = StrokeCap.Round)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf("1", "10", "100", "1千", "1万", "10万").forEach {
                        AppText(it, style = T.caption, color = pal.textTertiary)
                    }
                }
            }
        }
        AppCard {
            Row(Modifier.fillMaxWidth()) {
                Stat("最低", if (low < 0f) "—" else Illuminance.format(low), Modifier.weight(1f))
                Stat("最高", if (high < 0f) "—" else Illuminance.format(high), Modifier.weight(1f))
                Stat("曝光值 EV", Illuminance.ev100(lux)?.let { Fmt.fixed(it, 1) } ?: "—", Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FlatButton(
                if (hold) "继续测量" else "定格读数",
                { hold = !hold; haptics.click() },
                Modifier.weight(1f),
                icon = if (hold) Ic.Play else Ic.Pause,
            )
            FlatButton(
                "重置极值",
                { low = lux; high = lux; haptics.click() },
                Modifier.weight(1f),
                primary = false,
                icon = Ic.Reset,
            )
        }
        Spacer(Modifier.height(10.dp))
        AppText(
            "读数来自正面的环境光传感器：屏幕朝向光源、别遮住机身顶部。仅供参考，不能代替专业照度计。EV 按 ISO 100 计。",
            Modifier.fillMaxWidth(),
            T.caption,
            pal.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AppText(label, style = T.caption, color = LocalPalette.current.textSecondary, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        AppText(value, style = T.heading.copy(fontFeatureSettings = "tnum"), maxLines = 1)
    }
}
