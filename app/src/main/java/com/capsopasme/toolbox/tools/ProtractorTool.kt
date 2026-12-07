package com.capsopasme.toolbox.tools

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.Motion
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.ImmersiveEffect
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val DEG: Float = (PI / 180.0).toFloat()

@Composable
fun ProtractorTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    val tm = rememberTextMeasurer()
    val ringLabelStyle = remember(pal) { TextStyle(color = pal.textSecondary, fontSize = 10.sp, fontFeatureSettings = "tnum") }

    // 顶点位置用“占屏幕的比例”保存，旋转屏幕后仍在合理位置。
    var vx by rememberSaveable { mutableFloatStateOf(0.5f) }
    var vy by rememberSaveable { mutableFloatStateOf(0.5f) }
    var alpha by rememberSaveable { mutableFloatStateOf(0f) }     // 基准臂，屏幕角度（顺时针为正）
    var beta by rememberSaveable { mutableFloatStateOf(315f) }    // 测量臂

    ImmersiveEffect()

    // 刻度环朝向：测量臂在基准臂顺时针 ≤180° 内时读数顺时针增加，否则逆时针——读数永远指向“较小的角”。
    val cwNow = Motion.normalize360(beta - alpha)
    val dirAnim by animateFloatAsState(if (cwNow <= 180f) 1f else -1f, tween(260), label = "ringDir")

    Box(Modifier.fillMaxSize().background(pal.bg)) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        val ringR = min(w, h) * 0.40f
                        val c = Offset(vx * w, vy * h)
                        val ha = c + Offset(cos(alpha * DEG), sin(alpha * DEG)) * ringR
                        val hb = c + Offset(cos(beta * DEG), sin(beta * DEG)) * ringR
                        val dA = (down.position - ha).getDistance()
                        val dB = (down.position - hb).getDistance()
                        val dC = (down.position - c).getDistance()
                        val limit = 84.dp.toPx()
                        val best = minOf(dA, dB, dC)
                        if (best > limit) return@awaitEachGesture
                        val target = when (best) {
                            dC -> 0
                            dB -> 2
                            else -> 1
                        }
                        val grab = c - down.position
                        var lastDeg = Int.MIN_VALUE
                        drag(down.id) { ch ->
                            val p = ch.position
                            when (target) {
                                0 -> {
                                    val np = p + grab
                                    vx = (np.x / w).coerceIn(0.04f, 0.96f)
                                    vy = (np.y / h).coerceIn(0.04f, 0.96f)
                                }
                                else -> {
                                    val cc = Offset(vx * w, vy * h)
                                    val v = p - cc
                                    if (hypot(v.x, v.y) > 8f) {
                                        val ang = Motion.normalize360(atan2(v.y, v.x) / DEG)
                                        if (target == 1) alpha = ang else beta = ang
                                        val cw = Motion.normalize360(beta - alpha)
                                        val deg = (if (cw <= 180f) cw else 360f - cw).roundToInt()
                                        if (deg != lastDeg) {
                                            lastDeg = deg
                                            if (deg % 15 == 0) haptics.detent() else haptics.tick()
                                        }
                                    }
                                }
                            }
                            ch.consume()
                        }
                    }
                }
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val d = density
                    val ringR = min(w, h) * 0.40f
                    // 刻度环（局部坐标：圆心在原点，0° 沿 +x，顺时针）
                    val ticks = Path()
                    for (deg in 0 until 360) {
                        val l = when {
                            deg % 10 == 0 -> 14f
                            deg % 5 == 0 -> 10f
                            else -> 6f
                        } * d
                        val c = cos(deg * DEG)
                        val s = sin(deg * DEG)
                        ticks.moveTo(c * ringR, s * ringR)
                        ticks.lineTo(c * (ringR - l), s * (ringR - l))
                    }
                    val labels = ArrayList<Pair<Int, TextLayoutResult>>()
                    for (deg in 0 until 360 step 10) labels += deg to tm.measure(deg.toString(), ringLabelStyle)
                    val labelR = ringR - 28f * d

                    val ringColor = pal.textTertiary
                    val tickColor = pal.text
                    val accent = pal.accent
                    val armA = pal.text
                    val surface = pal.surface

                    onDrawBehind {
                        val c = Offset(vx * w, vy * h)
                        val a = alpha
                        val b = beta
                        val dir = dirAnim
                        val cw = Motion.normalize360(b - a)
                        val start = if (cw <= 180f) a else b
                        val sweep = if (cw <= 180f) cw else 360f - cw

                        // 夹角扇形
                        drawArc(
                            color = accent.copy(alpha = 0.16f),
                            startAngle = start,
                            sweepAngle = sweep,
                            useCenter = true,
                            topLeft = Offset(c.x - ringR, c.y - ringR),
                            size = Size(ringR * 2, ringR * 2),
                        )
                        drawCircle(ringColor, ringR, c, style = Stroke(1.dp.toPx()))
                        // 刻度（随基准臂旋转，必要时镜像）
                        withTransform({
                            translate(c.x, c.y)
                            rotate(a, Offset.Zero)
                            scale(1f, dir, Offset.Zero)
                        }) {
                            drawPath(ticks, tickColor, style = Stroke(1.dp.toPx(), cap = StrokeCap.Butt))
                        }
                        // 刻度数字（位置随环转动，文字保持直立）
                        val ar = a * DEG
                        val ca = cos(ar)
                        val sa = sin(ar)
                        for ((deg, lay) in labels) {
                            val th = deg * DEG
                            val lx = labelR * cos(th)
                            val ly = labelR * sin(th) * dir
                            val sx = c.x + lx * ca - ly * sa
                            val sy = c.y + lx * sa + ly * ca
                            drawText(lay, topLeft = Offset(sx - lay.size.width / 2f, sy - lay.size.height / 2f))
                        }
                        // 两条臂（延伸到屏幕边缘）
                        val far = hypot(w, h)
                        drawLine(armA, c, c + Offset(cos(a * DEG), sin(a * DEG)) * far, 1.6.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(accent, c, c + Offset(cos(b * DEG), sin(b * DEG)) * far, 1.6.dp.toPx(), cap = StrokeCap.Round)
                        // 手柄
                        val hr = 13.dp.toPx()
                        val ha = c + Offset(cos(a * DEG), sin(a * DEG)) * ringR
                        val hb = c + Offset(cos(b * DEG), sin(b * DEG)) * ringR
                        drawCircle(surface, hr, ha); drawCircle(armA, hr, ha, style = Stroke(2.dp.toPx()))
                        drawCircle(surface, hr, hb); drawCircle(accent, hr, hb, style = Stroke(2.dp.toPx()))
                        drawCircle(surface, 9.dp.toPx(), c); drawCircle(accent, 4.dp.toPx(), c)
                    }
                },
        )

        // 读数
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(top = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val cw = Motion.normalize360(beta - alpha)
            val main = if (cw <= 180f) cw else 360f - cw
            Row(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(pal.surface.copy(alpha = 0.94f))
                    .padding(horizontal = 22.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AppText(Fmt.fixed(main.toDouble(), 1) + "°", style = T.bigNumber.copy(fontSize = 40.sp, lineHeight = 46.sp))
                    AppText(
                        "补角 " + Fmt.fixed((180f - main).toDouble(), 1) + "°  ·  优角 " + Fmt.fixed((360f - main).toDouble(), 1) + "°  ·  " +
                            Fmt.fixed((main * DEG).toDouble(), 3) + " rad",
                        style = T.numberSmall,
                        color = pal.textSecondary,
                    )
                }
            }
        }

        // 底部操作条
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 20.dp), contentAlignment = Alignment.BottomCenter) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(28.dp))
                    .background(pal.surface.copy(alpha = 0.94f))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBtn(Ic.Back, onBack)
                IconBtn(Ic.Swap, {
                    val t = alpha; alpha = beta; beta = t
                    haptics.click()
                }, tint = pal.accent)
                IconBtn(Ic.Reset, {
                    alpha = 0f; beta = 315f; vx = 0.5f; vy = 0.5f
                    haptics.click()
                })
            }
        }
    }
}
