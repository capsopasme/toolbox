package com.capsopasme.toolbox.tools

import android.hardware.Sensor
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.Motion
import com.capsopasme.toolbox.data.LocalPrefs
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.ChangeCounter
import com.capsopasme.toolbox.ui.KeepScreenOnWhileActive
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.SensorEffect
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberSmooth
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun LevelTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val prefs = LocalPrefs.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()

    // 滤波后的重力方向（设备坐标系，指向“上”）
    var ax by remember { mutableFloatStateOf(0f) }
    var ay by remember { mutableFloatStateOf(0f) }
    var az by remember { mutableFloatStateOf(9.8f) }
    var got by remember { mutableStateOf(false) }
    var flat by remember { mutableStateOf(true) }
    var rollOff by remember { mutableFloatStateOf(prefs.levelRollOffset) }
    var pitchOff by remember { mutableFloatStateOf(prefs.levelPitchOffset) }
    var isLevel by remember { mutableStateOf(false) }
    val view = LocalView.current
    var rotation by remember { mutableIntStateOf(0) }     // 画面相对机身转了几个 90°
    val motion = remember { ChangeCounter(0.3f) }         // 约 2°：手机还在被摆弄
    KeepScreenOnWhileActive(motion.count)

    val available = SensorEffect(Sensor.TYPE_ACCELEROMETER, periodUs = 33_000) { v ->
        if (!got) {
            ax = v[0]; ay = v[1]; az = v[2]; got = true
        } else {
            // 自适应低通：变化大时跟得快，静止时更平滑
            val k = { d: Float -> (0.10f + abs(d) * 0.05f).coerceAtMost(0.6f) }
            ax += (v[0] - ax) * k(v[0] - ax)
            ay += (v[1] - ay) * k(v[1] - ay)
            az += (v[2] - az) * k(v[2] - az)
        }
        flat = Motion.isFlat(flat, ax, ay, az)
        rotation = view.display?.rotation ?: 0             // 横屏左右互换不会触发配置变化，读数时现取
        motion.feed(ax, ay, az)
        val off = if (flat) hypot(Motion.flatRoll(ax, az) - rollOff, Motion.flatPitch(ay, az) - pitchOff)
        else abs(Motion.nearestRightAngleError(Motion.horizonAngle(ax, ay)))
        // 迟滞：进入要小于 0.5°，超过 0.7° 才算离开，边界上不会反复震动
        isLevel = off < if (isLevel) 0.7f else 0.5f
    }

    val tiltX by remember { derivedStateOf { Motion.flatRoll(ax, az) - rollOff } }
    val tiltY by remember { derivedStateOf { Motion.flatPitch(ay, az) - pitchOff } }
    val total by remember { derivedStateOf { hypot(tiltX, tiltY) } }
    // 校准值按机身存，画气泡和读数时再转到当前画面方向
    val viewX by remember { derivedStateOf { Motion.screenX(tiltX, tiltY, rotation) } }
    val viewY by remember { derivedStateOf { Motion.screenY(tiltX, tiltY, rotation) } }
    val horizon by remember {
        derivedStateOf { Motion.horizonAngle(Motion.screenX(ax, ay, rotation), Motion.screenY(ax, ay, rotation)) }
    }
    val uprightErr by remember { derivedStateOf { Motion.nearestRightAngleError(horizon) } }
    // 只在屏幕上的数字真的变了才重组
    val big by remember { derivedStateOf { Fmt.fixed((if (flat) total else abs(uprightErr)).toDouble(), 1) } }
    val detail by remember {
        derivedStateOf {
            if (flat) "X ${Fmt.fixed(viewX.toDouble(), 1)}°    Y ${Fmt.fixed(viewY.toDouble(), 1)}°"
            else "相对最近的水平/垂直边"
        }
    }

    // 进入“水平”时给一次确认反馈，离开后再重新武装
    LaunchedEffect(isLevel) { if (isLevel && got) haptics.confirm() }

    val numColor by animateColorAsState(if (isLevel) pal.success else pal.text, tween(240), label = "levelNum")

    ToolScaffold("水平仪", onBack, scroll = false) {
        if (!available) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AppText("此设备没有加速度传感器", style = T.body, color = pal.textSecondary)
            }
            return@ToolScaffold
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Crossfade(targetState = flat, animationSpec = tween(260), label = "levelMode") { isFlat ->
                if (isFlat) {
                    // 按 0.05° 取整：传感器噪声不再让气泡动画一直跑
                    FlatLevel(getX = { (viewX * 20).roundToInt() / 20f }, getY = { (viewY * 20).roundToInt() / 20f }, level = isLevel)
                } else {
                    UprightLevel(getAngle = { (horizon * 10).roundToInt() / 10f }, level = isLevel)
                }
            }
        }
        // 读数
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AppText(
                "$big°",
                style = T.bigNumber,
                color = numColor,
            )
            Spacer(Modifier.height(4.dp))
            AppText(
                detail,
                style = T.numberSmall,
                color = pal.textSecondary,
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
            Pill("校准归零", {
                // 把手机平放在已知水平的桌面上，再点此按钮
                rollOff = Motion.flatRoll(ax, az)
                pitchOff = Motion.flatPitch(ay, az)
                prefs.levelRollOffset = rollOff
                prefs.levelPitchOffset = pitchOff
                haptics.confirm()
                toast("已校准：请确保手机平放在水平面上")
            }, icon = Ic.Tune, enabled = flat)
            Spacer(Modifier.width(10.dp))
            Pill("清除校准", {
                rollOff = 0f; pitchOff = 0f
                prefs.levelRollOffset = 0f; prefs.levelPitchOffset = 0f
                haptics.click()
                toast("已清除校准")
            }, icon = Ic.Reset, enabled = rollOff != 0f || pitchOff != 0f)
        }
    }
}

/** 平放：圆形气泡水平仪。气泡永远漂向“高”的一侧。 */
@Composable
private fun FlatLevel(getX: () -> Float, getY: () -> Float, level: Boolean) {
    val pal = LocalPalette.current
    val bx = rememberSmooth(tauMs = 70f, eps = 0.002f) { getX() }
    val by = rememberSmooth(tauMs = 70f, eps = 0.002f) { getY() }
    val levelColor by animateColorAsState(if (level) pal.success else pal.accent, tween(260), label = "levelColor")
    // 进入水平时目标圈“咬合”一下：先过冲再回稳
    val lock by animateFloatAsState(if (level) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 260f), label = "levelLock")
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).padding(8.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = min(size.width, size.height) / 2f - 4.dp.toPx()
        val stroke = 1.5.dp.toPx()
        val lk = lock
        drawCircle(pal.surface, r, c)
        drawCircle(pal.hairline, r, c, style = Stroke(stroke))
        // 外圈刻度：每 5° 一格，每 30° 一长格
        for (i in 0 until 72) {
            val th = i * (2.0 * PI / 72.0)
            val cs = cos(th).toFloat()
            val sn = sin(th).toFloat()
            val long = i % 6 == 0
            val len = if (long) 10.dp.toPx() else 5.dp.toPx()
            val r0 = r - 6.dp.toPx()
            drawLine(
                if (long) pal.textTertiary else pal.hairline,
                Offset(c.x + cs * r0, c.y + sn * r0),
                Offset(c.x + cs * (r0 - len), c.y + sn * (r0 - len)),
                1.dp.toPx(),
            )
        }
        drawCircle(pal.hairline, r * 0.66f, c, style = Stroke(stroke))
        drawCircle(pal.hairline, r * 0.33f, c, style = Stroke(stroke))
        drawLine(pal.hairline, Offset(c.x - r, c.y), Offset(c.x + r, c.y), stroke)
        drawLine(pal.hairline, Offset(c.x, c.y - r), Offset(c.x, c.y + r), stroke)
        // 目标圈（±0.5°）
        val range = 8f                       // 满量程 8°
        val targetR = r * 0.5f / range
        drawCircle(levelColor.copy(alpha = 0.14f * lk), targetR + 14.dp.toPx(), c)
        drawCircle(levelColor.copy(alpha = 0.9f), targetR + 14.dp.toPx(), c, style = Stroke((2f + 2f * lk).dp.toPx()))
        // 气泡
        val bubbleR = 22.dp.toPx()
        var dx = bx.value
        var dy = -by.value
        val mag = hypot(dx, dy)
        if (mag > range) {
            dx = dx / mag * range
            dy = dy / mag * range
        }
        val maxTravel = r - bubbleR - 6.dp.toPx()
        val p = Offset(c.x + dx / range * maxTravel, c.y + dy / range * maxTravel)
        drawCircle(levelColor.copy(alpha = 0.22f), bubbleR + 8.dp.toPx(), p)
        drawCircle(levelColor, bubbleR, p)
        drawCircle(Color.White.copy(alpha = 0.55f), bubbleR * 0.28f, Offset(p.x - bubbleR * 0.3f, p.y - bubbleR * 0.32f))
    }
}

/** 竖立：一条始终保持地平的线 + 两侧固定刻度，读出与最近水平/垂直方向的偏差。 */
@Composable
private fun UprightLevel(getAngle: () -> Float, level: Boolean) {
    val pal = LocalPalette.current
    // 角度可能在 ±180 处回绕，先展开成连续值再平滑
    val cont = remember { floatArrayOf(getAngle()) }
    val smooth = rememberSmooth(tauMs = 70f, eps = 0.01f) {
        cont[0] += Motion.wrapDiff(getAngle(), cont[0])
        cont[0]
    }
    val color by animateColorAsState(if (level) pal.success else pal.accent, tween(260), label = "uprightColor")
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).padding(8.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val half = size.width / 2f - 8.dp.toPx()
        val stroke = 1.5.dp.toPx()
        // 固定参考刻度（与设备边平行）
        val ref = pal.textTertiary
        drawLine(ref, Offset(c.x - half, c.y), Offset(c.x - half + 28.dp.toPx(), c.y), 3.dp.toPx(), cap = StrokeCap.Round)
        drawLine(ref, Offset(c.x + half, c.y), Offset(c.x + half - 28.dp.toPx(), c.y), 3.dp.toPx(), cap = StrokeCap.Round)
        drawLine(ref, Offset(c.x, c.y - half), Offset(c.x, c.y - half + 28.dp.toPx()), 3.dp.toPx(), cap = StrokeCap.Round)
        drawLine(ref, Offset(c.x, c.y + half), Offset(c.x, c.y + half - 28.dp.toPx()), 3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(pal.hairline, half * 0.62f, c, style = Stroke(stroke))
        // 地平线：随真实地平旋转
        rotate(smooth.value, c) {
            drawLine(color, Offset(c.x - half, c.y), Offset(c.x + half, c.y), 3.dp.toPx(), cap = StrokeCap.Round)
            drawLine(color.copy(alpha = 0.35f), Offset(c.x, c.y - half * 0.5f), Offset(c.x, c.y + half * 0.5f), 1.5.dp.toPx(), cap = StrokeCap.Round)
        }
        drawCircle(color, 5.dp.toPx(), c)
    }
}
