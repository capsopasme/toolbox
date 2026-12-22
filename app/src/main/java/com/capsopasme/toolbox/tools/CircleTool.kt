package com.capsopasme.toolbox.tools

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.UnitCircle
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.pressable
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberResumed
import kotlin.math.roundToInt

private const val PLAY_DEGREES_PER_SECOND = 45f

/** 0 sin，1 cos，2 tan。 */
private fun valueOf(function: Int, deg: Double): Double? = when (function) {
    0 -> UnitCircle.sinOf(deg)
    1 -> UnitCircle.cosOf(deg)
    else -> UnitCircle.tanOf(deg)
}

/**
 * 单位圆。整页只有一支主色，留给当前选中的那个函数；其余都是墨色的深浅。
 * 点下方的 sin / cos / tan 切换，圆里的线段和底部的曲线一起跟着换。
 */
@Composable
fun CircleTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    val resumed = rememberResumed()

    var degrees by rememberSaveable { mutableStateOf(30) }          // 0..359，读数用
    val shown = remember { Animatable(degrees.toFloat()) }          // 画面上的角度，带一点弹性地跟过去
    var snap by rememberBoolPref("circle_snap", true)
    var function by rememberIntPref("circle_curve", 0)
    var playing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }

    fun set(value: Int) {
        val next = ((value % 360) + 360) % 360
        if (next != degrees) {
            degrees = next
            if (next % 15 == 0) haptics.detent()
        }
    }

    fun step(direction: Int) {
        playing = false
        haptics.tick()
        // 吸附时每次走到下一个 15° 的整数倍
        set(if (!snap) degrees + direction else if (direction > 0) degrees - degrees % 15 + 15 else (degrees + 14) / 15 * 15 - 15)
    }

    // 沿近的方向转过去
    LaunchedEffect(degrees, playing) {
        if (playing) return@LaunchedEffect
        val delta = ((degrees - shown.value) % 360f + 540f) % 360f - 180f
        shown.animateTo(shown.value + delta, spring(dampingRatio = 0.86f, stiffness = 900f))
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
            turned = (turned + (now - last) / 1e9f * PLAY_DEGREES_PER_SECOND).coerceAtMost(360f)
            last = now
            shown.snapTo((from + turned) % 360f)
            degrees = (from + turned.toInt()) % 360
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
    val marks by animateFloatAsState(if (dragging) 1f else 0f, tween(260), label = "marks")

    ToolScaffold(
        "单位圆", onBack, scroll = false,
        actions = { Pill("吸附 15°", { snap = !snap; haptics.tick() }, selected = snap) },
    ) {
        Spacer(Modifier.height(12.dp))
        AppText("$degrees°", Modifier.fillMaxWidth(), T.bigNumber, textAlign = TextAlign.Center, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        AppText(
            (special?.let { UnitCircle.exactRadian(it) } ?: "${Fmt.fixed(Math.toRadians(d), 4)} rad") + "　" + UnitCircle.region(d),
            Modifier.fillMaxWidth(),
            T.label,
            pal.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )

        Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier
                    .aspectRatio(1f)
                    .fillMaxSize()
                    .semantics { contentDescription = "单位圆，拖动改变角度" }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            dragging = true
                            onPoint(down.position, size.width.toFloat())
                            down.consume()
                            drag(down.id) {
                                onPoint(it.position, size.width.toFloat())
                                it.consume()
                            }
                            dragging = false
                        }
                    },
            ) {
                val angle = UnitCircle.normalize(shown.value.toDouble())
                val sin = UnitCircle.sinOf(angle).toFloat()
                val cos = UnitCircle.cosOf(angle).toFloat()
                val c = center
                val r = size.minDimension / 2 - 20.dp.toPx()
                val p = Offset(c.x + r * cos, c.y - r * sin)
                val foot = Offset(p.x, c.y)
                val hair = 1.dp.toPx()
                val thin = 1.5.dp.toPx()
                val bold = 4.dp.toPx()
                val quiet = pal.textTertiary

                drawLine(pal.hairline, Offset(c.x - r, c.y), Offset(c.x + r, c.y), hair)
                drawLine(pal.hairline, Offset(c.x, c.y - r), Offset(c.x, c.y + r), hair)
                drawCircle(pal.hairline, r, c, style = Stroke(thin))
                // 特殊角的刻度只在拖动时浮现
                if (marks > 0f) {
                    for (k in 0 until 24) {
                        val a = Math.toRadians(k * 15.0)
                        val dir = Offset(kotlin.math.cos(a).toFloat(), -kotlin.math.sin(a).toFloat())
                        val len = (if (k % 6 == 0) 10 else if (k % 2 == 0 || k % 3 == 0) 7 else 4).dp.toPx() * marks
                        drawLine(quiet.copy(alpha = quiet.alpha * marks), c + dir * (r + 5.dp.toPx()), c + dir * (r + 5.dp.toPx() + len), hair)
                    }
                }
                // 扫过的扇面；圆周上那段弧长就是弧度
                val box = Size(r * 2, r * 2)
                val corner = Offset(c.x - r, c.y - r)
                drawArc(pal.accent.copy(alpha = 0.07f), 0f, -angle.toFloat(), true, corner, box)
                drawArc(pal.text, 0f, -angle.toFloat(), false, corner, box, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))

                if (function == 2) {
                    // 正切：x = 1 处的切线，与半径延长线相交
                    val tan = UnitCircle.tanOf(angle)
                    if (tan != null) clipRect {
                        val base = Offset(c.x + r, c.y)
                        val hit = Offset(base.x, c.y - (r * tan.coerceIn(-50.0, 50.0)).toFloat())
                        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))
                        drawLine(quiet, if (cos > 0) p else c, hit, thin, pathEffect = dash)
                        drawLine(pal.accent, base, hit, bold, cap = StrokeCap.Round)
                    }
                }
                drawLine(if (function == 1) pal.accent else quiet, c, foot, if (function == 1) bold else thin, cap = StrokeCap.Round)
                drawLine(if (function == 0) pal.accent else quiet, foot, p, if (function == 0) bold else thin, cap = StrokeCap.Round)
                drawLine(pal.text, c, p, 2.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(pal.bg, 12.dp.toPx(), p)
                drawCircle(pal.accent, 8.dp.toPx() + 2.dp.toPx() * marks, p)
            }
        }

        Row(Modifier.fillMaxWidth()) {
            for ((i, name) in listOf("sin", "cos", "tan").withIndex()) {
                val exact = special?.let {
                    when (i) {
                        0 -> UnitCircle.exactSin(it)
                        1 -> UnitCircle.exactCos(it)
                        else -> UnitCircle.exactTan(it) ?: "无定义"
                    }
                }
                val decimal = valueOf(i, d)?.let { UnitCircle.decimal(it) } ?: "—"
                TrigValue(name, exact ?: decimal, if (exact != null) decimal else " ", i == function, Modifier.weight(1f)) {
                    function = i
                    haptics.tick()
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Canvas(Modifier.fillMaxWidth().height(56.dp)) {
            val mid = size.height / 2
            val span = if (function == 2) 4.0 else 1.0             // 纵轴半幅
            val inset = 6.dp.toPx()
            val amp = mid - inset
            fun y(v: Double) = (mid - v / span * amp).toFloat()
            fun x(deg: Double) = (inset + deg / 360.0 * (size.width - inset * 2)).toFloat()
            drawLine(pal.hairline, Offset(x(0.0), mid), Offset(x(360.0), mid), 1.dp.toPx())
            val path = Path()
            var pen = false
            for (i in 0..360 step 3) {
                val v = valueOf(function, i.toDouble())
                if (v == null || v > span || v < -span) {
                    pen = false                                    // 正切的渐近线处断开
                    continue
                }
                if (pen) path.lineTo(x(i.toDouble()), y(v)) else path.moveTo(x(i.toDouble()), y(v))
                pen = true
            }
            val line = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(path, pal.textTertiary.copy(alpha = 0.55f), style = line)
            val angle = UnitCircle.normalize(shown.value.toDouble())
            clipRect(right = x(angle)) { drawPath(path, pal.accent, style = line) }
            val now = valueOf(function, angle)
            if (now != null && now <= span && now >= -span) drawCircle(pal.accent, 5.dp.toPx(), Offset(x(angle), y(now)))
        }

        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val by = if (snap) "15 度" else "1 度"
            IconBtn(Ic.Minus, { step(-1) }, Modifier.semantics { contentDescription = "减少 $by" }, background = pal.surfaceAlt, size = 48.dp, iconSize = 20.dp)
            IconBtn(
                if (playing) Ic.Pause else Ic.Play,
                { playing = !playing; haptics.click() },
                Modifier.semantics { contentDescription = if (playing) "停止" else "转一圈" },
                tint = pal.onAccent,
                background = pal.accent,
                size = 60.dp,
                iconSize = 26.dp,
            )
            IconBtn(Ic.Plus, { step(1) }, Modifier.semantics { contentDescription = "增加 $by" }, background = pal.surfaceAlt, size = 48.dp, iconSize = 20.dp)
        }
    }
}

@Composable
private fun TrigValue(name: String, value: String, note: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val pal = LocalPalette.current
    val ink by animateColorAsState(if (selected) pal.accent else pal.text, tween(180), label = "trigInk")
    val label by animateColorAsState(if (selected) pal.accent else pal.textSecondary, tween(180), label = "trigLabel")
    Column(
        modifier.semantics { this.selected = selected }.pressable(pressedScale = 0.94f, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppText(name, style = T.label, color = label, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        AppText(value, style = T.heading.copy(fontFeatureSettings = "tnum"), color = ink, maxLines = 1)
        AppText(note, style = T.numberSmall, color = pal.textSecondary, maxLines = 1)
    }
}
