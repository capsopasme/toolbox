package com.capsopasme.toolbox.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.UnitCircle
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.Hue
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.Toggle
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberResumed
import kotlin.math.roundToInt

private const val PLAY_DEGREES_PER_SECOND = 45f

@Composable
fun CircleTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    val resumed = rememberResumed()
    val sinColor = pal.accent
    val cosColor = remember(pal) { pal.withHue(Hue.Coral).accent }
    val tanColor = remember(pal) { pal.withHue(Hue.Violet).accent }

    var degrees by rememberSaveable { mutableStateOf(30) }          // 0..359
    var snap by rememberBoolPref("circle_snap", true)
    var curve by rememberIntPref("circle_curve", 0)                 // 0 sin，1 cos，2 tan
    var playing by remember { mutableStateOf(false) }

    fun set(value: Int, feedback: Boolean = true) {
        val next = ((value % 360) + 360) % 360
        if (next != degrees) {
            degrees = next
            if (feedback && next % 15 == 0) haptics.detent()
        }
    }

    // 播放一圈后自动停下；离开页面立即停
    LaunchedEffect(playing, resumed) {
        if (!playing || !resumed) {
            playing = false
            return@LaunchedEffect
        }
        val from = degrees
        var turned = 0f
        var last = withFrameNanos { it }
        while (turned < 360f) {
            val now = withFrameNanos { it }
            turned += (now - last) / 1e9f * PLAY_DEGREES_PER_SECOND
            last = now
            degrees = (from + turned.coerceAtMost(360f).toInt()) % 360
        }
        playing = false
    }

    val onPoint by rememberUpdatedState { offset: Offset, side: Float ->
        val raw = UnitCircle.angleOf((offset.x - side / 2).toDouble(), (offset.y - side / 2).toDouble())
        playing = false
        set((if (snap) UnitCircle.snap(raw) else raw).roundToInt())
    }

    val d = degrees.toDouble()
    val special = UnitCircle.special(d)
    val sin = UnitCircle.sinOf(d)
    val cos = UnitCircle.cosOf(d)
    val tan = UnitCircle.tanOf(d)

    ToolScaffold("单位圆", onBack, scroll = false) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
            AppText("$degrees°", style = T.display.copy(fontFeatureSettings = "tnum"), maxLines = 1)
            Spacer(Modifier.width(16.dp))
            AppText(
                special?.let { UnitCircle.exactRadian(it) } ?: "${Fmt.fixed(Math.toRadians(d), 4)} rad",
                style = T.display.copy(fontFeatureSettings = "tnum"),
                color = pal.textSecondary,
                maxLines = 1,
            )
        }
        AppText(
            "${UnitCircle.region(d)} · (${UnitCircle.decimal(cos, 3)}, ${UnitCircle.decimal(sin, 3)})",
            Modifier.fillMaxWidth(),
            T.numberSmall,
            pal.textSecondary,
            textAlign = TextAlign.Center,
        )
        Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(1f)) {
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = "单位圆，拖动改变角度" }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                onPoint(down.position, size.width.toFloat())
                                down.consume()
                                drag(down.id) {
                                    onPoint(it.position, size.width.toFloat())
                                    it.consume()
                                }
                            }
                        },
                ) {
                    val c = center
                    val r = size.minDimension / 2 - 26.dp.toPx()
                    val p = Offset(c.x + (r * cos).toFloat(), c.y - (r * sin).toFloat())
                    val foot = Offset(p.x, c.y)
                    val line = 1.dp.toPx()

                    drawLine(pal.hairline, Offset(0f, c.y), Offset(size.width, c.y), line)
                    drawLine(pal.hairline, Offset(c.x, 0f), Offset(c.x, size.height), line)
                    drawCircle(pal.textTertiary, r, c, style = Stroke(1.5.dp.toPx()))
                    for (k in 0 until 24) {
                        val a = Math.toRadians(k * 15.0)
                        val dot = Offset(c.x + (r * kotlin.math.cos(a)).toFloat(), c.y - (r * kotlin.math.sin(a)).toFloat())
                        drawCircle(pal.textTertiary, (if (k % 3 == 0) 3 else 2).dp.toPx(), dot)
                    }
                    // 角度弧（逆时针）
                    val ar = r * 0.24f
                    drawArc(
                        pal.textSecondary, 0f, -degrees.toFloat(), false,
                        Offset(c.x - ar, c.y - ar), Size(ar * 2, ar * 2), style = Stroke(1.5.dp.toPx()),
                    )
                    // 正切：x = 1 处的切线与半径延长线的交点
                    if (tan != null) {
                        clipRect {
                            val base = Offset(c.x + r, c.y)
                            val hit = Offset(c.x + r, c.y - (r * tan.coerceIn(-50.0, 50.0)).toFloat())
                            val dashed = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
                            drawLine(pal.textSecondary, if (cos > 0) p else c, hit, line, pathEffect = dashed)
                            drawLine(tanColor, base, hit, 3.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                    drawLine(pal.text, c, p, 2.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(cosColor, c, foot, 4.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(sinColor, foot, p, 4.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(sinColor.copy(alpha = 0.18f), 16.dp.toPx(), p)
                    drawCircle(pal.text, 7.dp.toPx(), p)
                }
                AppText("90°", Modifier.align(Alignment.TopCenter).padding(start = 36.dp), T.caption, pal.textTertiary)
                AppText("270°", Modifier.align(Alignment.BottomCenter).padding(start = 40.dp), T.caption, pal.textTertiary)
                AppText("180°", Modifier.align(Alignment.CenterStart).padding(bottom = 24.dp), T.caption, pal.textTertiary)
                AppText("0°", Modifier.align(Alignment.CenterEnd).padding(top = 24.dp), T.caption, pal.textTertiary)
            }
        }
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val mid = size.height / 2
            val span = if (curve == 2) 4.0 else 1.0                // 纵轴半幅
            val amp = mid - 4.dp.toPx()
            fun y(v: Double) = (mid - v / span * amp).toFloat()
            fun x(deg: Double) = (deg / 360.0 * size.width).toFloat()
            drawLine(pal.hairline, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
            for (k in 0..4) drawLine(pal.hairline, Offset(x(k * 90.0), 0f), Offset(x(k * 90.0), size.height), 1.dp.toPx())
            val color = listOf(sinColor, cosColor, tanColor)[curve.coerceIn(0, 2)]
            val path = Path()
            var pen = false
            for (i in 0..360 step 2) {
                val v = when (curve) {
                    0 -> UnitCircle.sinOf(i.toDouble())
                    1 -> UnitCircle.cosOf(i.toDouble())
                    else -> UnitCircle.tanOf(i.toDouble())
                }
                if (v == null || v > span || v < -span) {
                    pen = false                                    // 正切的渐近线处断开
                    continue
                }
                if (pen) path.lineTo(x(i.toDouble()), y(v)) else path.moveTo(x(i.toDouble()), y(v))
                pen = true
            }
            drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val now = when (curve) {
                0 -> sin
                1 -> cos
                else -> tan
            }
            drawLine(pal.textSecondary, Offset(x(d), 0f), Offset(x(d), size.height), 1.dp.toPx())
            if (now != null && now <= span && now >= -span) drawCircle(color, 5.dp.toPx(), Offset(x(d), y(now)))
        }
        Spacer(Modifier.height(8.dp))
        Segmented(listOf("sin 曲线", "cos 曲线", "tan 曲线"), curve, { curve = it; haptics.tick() })
        Spacer(Modifier.height(8.dp))
        AppCard(padding = 12.dp) {
            TrigRow("sin θ", sinColor, special?.let { UnitCircle.exactSin(it) }, UnitCircle.decimal(sin))
            TrigRow("cos θ", cosColor, special?.let { UnitCircle.exactCos(it) }, UnitCircle.decimal(cos))
            TrigRow(
                "tan θ",
                tanColor,
                special?.let { UnitCircle.exactTan(it) ?: "无定义" },
                tan?.let { UnitCircle.decimal(it) } ?: "—",
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Pill("−15°", { playing = false; set(if (degrees % 15 == 0) degrees - 15 else degrees - degrees % 15) })
            Pill("−1°", { playing = false; set(degrees - 1) })
            Pill(if (playing) "停止" else "转一圈", { playing = !playing; haptics.click() }, icon = if (playing) Ic.Stop else Ic.Play)
            Pill("+1°", { playing = false; set(degrees + 1) })
            Pill("+15°", { playing = false; set(degrees - degrees % 15 + 15) })
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppText("拖动时吸附到特殊角", Modifier.weight(1f).padding(start = 4.dp), T.body)
            Toggle(snap, { snap = it; haptics.tick() })
        }
    }
}

@Composable
private fun TrigRow(name: String, color: Color, exact: String?, value: String) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        AppText(name, Modifier.width(58.dp).padding(start = 8.dp), T.label, pal.textSecondary, maxLines = 1)
        AppText(exact ?: "", Modifier.weight(1f), T.title, maxLines = 1)
        AppText(value, style = T.title.copy(fontFeatureSettings = "tnum"), color = if (exact != null) pal.textSecondary else pal.text, maxLines = 1)
    }
}
