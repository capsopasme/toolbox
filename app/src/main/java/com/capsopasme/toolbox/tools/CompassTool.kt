package com.capsopasme.toolbox.tools

import android.hardware.Sensor
import android.hardware.SensorManager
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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.core.Motion
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.ChangeCounter
import com.capsopasme.toolbox.ui.KeepScreenOnWhileActive
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.SensorEffect
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberSmooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun CompassTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    val tm = rememberTextMeasurer()
    val view = LocalView.current
    val motion = remember { ChangeCounter(5f) }
    KeepScreenOnWhileActive(motion.count)

    val rot = remember { FloatArray(9) }
    val cont = remember { floatArrayOf(0f) }          // 展开后的连续角度，避免 359→0 时转一整圈
    var heading by remember { mutableFloatStateOf(0f) }
    var flat by remember { mutableStateOf(true) }
    var got by remember { mutableStateOf(false) }
    var accuracy by remember { mutableIntStateOf(SensorManager.SENSOR_STATUS_ACCURACY_HIGH) }

    val available = SensorEffect(
        Sensor.TYPE_ROTATION_VECTOR,
        periodUs = 33_000,
        onAccuracy = { accuracy = it },
    ) { v ->
        SensorManager.getRotationMatrixFromVector(rot, v)
        flat = Motion.compassFlat(flat, rot[8])
        val h = Motion.heading(rot, flat, view.display?.rotation ?: 0)
        if (!got) {
            cont[0] = h
            got = true
        } else {
            cont[0] += Motion.wrapDiff(h, cont[0])
        }
        // 小于 0.3° 的抖动不刷新：放着不动时不再逐帧重绘
        if (abs(cont[0] - heading) >= 0.3f) heading = cont[0]
        motion.feed(cont[0])
    }

    val dial = rememberSmooth(tauMs = 80f, eps = 0.02f) { heading }
    val shown by remember { derivedStateOf { Motion.normalize360(heading).roundToInt() % 360 } }
    // 正方位给一下刻度感；离开 3° 以上才重新武装，在边界上抖动不会连震
    val armed = remember { booleanArrayOf(true) }
    LaunchedEffect(shown) {
        val off = min(shown % 90, 90 - shown % 90)
        if (got && off == 0 && armed[0]) {
            armed[0] = false
            haptics.detent()
        } else if (off >= 3) {
            armed[0] = true
        }
    }

    val labelStyle = remember(pal) { TextStyle(color = pal.textSecondary, fontSize = 11.sp, fontFeatureSettings = "tnum") }
    val cardStyle = remember(pal) { TextStyle(color = pal.text, fontSize = 20.sp, fontWeight = FontWeight.Medium) }
    val northStyle = remember(pal) { TextStyle(color = pal.accent, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }

    ToolScaffold("指南针", onBack, scroll = false) {
        if (!available) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AppText("此设备没有方向传感器", style = T.body, color = pal.textSecondary)
            }
            return@ToolScaffold
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Top) {
                AppText("$shown", style = T.bigNumber.copy(fontSize = 64.sp, lineHeight = 70.sp))
                AppText("°", Modifier.padding(top = 6.dp), T.midNumber, pal.textSecondary)
            }
            AppText(Motion.cardinal(shown.toFloat()), style = T.title, color = pal.textSecondary)
        }
        Spacer(Modifier.height(20.dp))
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                // 表盘：只做旋转（graphicsLayer），不重绘
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(14.dp)
                        .graphicsLayer { rotationZ = -dial.value }
                        .drawWithCache {
                            val c = Offset(size.width / 2f, size.height / 2f)
                            val r = min(size.width, size.height) / 2f
                            val d = density
                            val ticks = Path()
                            val major = Path()
                            for (deg in 0 until 360 step 5) {
                                val th = (deg - 90) * (PI / 180.0)
                                val cs = cos(th).toFloat()
                                val sn = sin(th).toFloat()
                                val len = (if (deg % 30 == 0) 14f else if (deg % 10 == 0) 9f else 5f) * d
                                val p = if (deg % 30 == 0) major else ticks
                                p.moveTo(c.x + cs * r, c.y + sn * r)
                                p.lineTo(c.x + cs * (r - len), c.y + sn * (r - len))
                            }
                            val labs = ArrayList<Pair<Int, TextLayoutResult>>()
                            val names = mapOf(0 to "N", 90 to "E", 180 to "S", 270 to "W")
                            for (deg in 0 until 360 step 30) {
                                val nm = names[deg]
                                val lay = if (nm != null) tm.measure(nm, if (deg == 0) northStyle else cardStyle)
                                else tm.measure(deg.toString(), labelStyle)
                                labs += deg to lay
                            }
                            val tickColor = pal.textTertiary
                            val majorColor = pal.text
                            val ring = pal.hairline
                            val surface = pal.surface
                            val labelInset = 30f * d
                            onDrawBehind {
                                drawCircle(surface, r, c)
                                drawCircle(ring, r, c, style = Stroke(1.dp.toPx()))
                                drawCircle(ring, r - 66f * d, c, style = Stroke(1.dp.toPx()))
                                drawPath(ticks, tickColor, style = Stroke(1.dp.toPx(), cap = StrokeCap.Butt))
                                drawPath(major, majorColor, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Butt))
                                for ((deg, lay) in labs) {
                                    rotate(deg.toFloat(), c) {
                                        drawText(lay, topLeft = Offset(c.x - lay.size.width / 2f, c.y - r + labelInset))
                                    }
                                }
                            }
                        },
                )
                // 固定指示：顶部三角 + 中心点
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val w = 8.dp.toPx()
                    val p = Path().apply {
                        moveTo(c.x, 4.dp.toPx() + 10.dp.toPx())
                        lineTo(c.x - w, 4.dp.toPx())
                        lineTo(c.x + w, 4.dp.toPx())
                        close()
                    }
                    drawPath(p, pal.accent)
                    drawCircle(pal.accent, 4.dp.toPx(), c)
                    drawLine(pal.accent.copy(alpha = 0.5f), c, Offset(c.x, 44.dp.toPx()), 1.5.dp.toPx(), cap = StrokeCap.Round)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().height(40.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW && got) {
                AppIcon(Ic.Warning, pal.danger, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                AppText("精度较低：握住手机在空中画 ∞ 字校准", style = T.caption, color = pal.danger)
            } else {
                AppText(
                    if (flat) "平放时以屏幕上方为准" else "竖持时以后摄方向为准",
                    style = T.caption,
                    color = pal.textTertiary,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        AppText(
            "显示磁北方向，未叠加磁偏角（无需定位权限）。远离磁铁与金属。",
            Modifier.fillMaxWidth(),
            T.caption,
            pal.textTertiary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}
