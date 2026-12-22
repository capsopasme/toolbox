package com.capsopasme.toolbox.tools

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.capsopasme.toolbox.core.CoinBeat
import com.capsopasme.toolbox.core.CoinPose
import com.capsopasme.toolbox.core.CoinToss
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.core.Rng
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.CoinHaptics
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.RollingText
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun DiceTool(onBack: () -> Unit) {
    var mode by rememberIntPref("dice_mode", 0)
    ToolScaffold("抛硬币 / 骰子", onBack) {
        Spacer(Modifier.height(4.dp))
        Segmented(listOf("硬币", "骰子"), mode, { mode = it })
        Spacer(Modifier.height(20.dp))
        if (mode == 0) CoinPane() else DicePane()
        Spacer(Modifier.height(12.dp))
    }
}

// ───────────────────────── 硬币 ─────────────────────────

/** 触感比画面提前的秒数，抵消马达的起振时间。 */
private const val BEAT_LEAD = 0.012f

@Composable
private fun CoinPane() {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    var heads by rememberSaveable { mutableIntStateOf(0) }
    var tails by rememberSaveable { mutableIntStateOf(0) }
    var faceUp by rememberSaveable { mutableStateOf(true) }          // 当前朝上：正面？
    var flipping by remember { mutableStateOf(false) }
    var last by rememberSaveable { mutableIntStateOf(-1) }           // -1 还没抛过，0 反，1 正

    val ctx = LocalContext.current
    val touchFeel = remember(haptics) { CoinHaptics(ctx, haptics) }
    var toss by remember { mutableStateOf<CoinToss?>(null) }
    var clock by remember { mutableFloatStateOf(0f) }               // 这一抛过去了多少秒；只在绘制时读，不触发重组
    // 着色器要 Android 13；更老的系统或个别驱动不支持时退回平面硬币
    var solid by remember { mutableStateOf(Build.VERSION.SDK_INT >= 33) }

    fun flip() {
        if (flipping) return
        flipping = true
        val next = Rng.coin()
        val t = CoinToss(faceUp, next, spins = 4 + Rng.nextInt(2), apex = 1.25f + Rng.nextInt(20) / 100f)
        clock = 0f
        toss = t
        scope.launch {
            val beats = t.beats()
            var due = 0
            val start = withFrameNanos { it }
            while (true) {
                // 马达起振要十几毫秒，提前一点点发，手感才和画面对得上；一帧里只发最新的一下
                val upTo = clock + BEAT_LEAD
                var beat: CoinBeat? = null
                while (due < beats.size && beats[due].time <= upTo) beat = beats[due++]
                if (beat != null) touchFeel.play(beat)
                if (clock >= CoinToss.TOTAL) break
                clock = withFrameNanos { (it - start) / 1e9f }
            }
            faceUp = next
            last = if (next) 1 else 0
            if (next) heads++ else tails++
            toss = null
            flipping = false
        }
    }

    val touch = Modifier
        .semantics { contentDescription = if (faceUp) "硬币，正面朝上，点按抛出" else "硬币，反面朝上，点按抛出" }
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { flip() }
    if (solid && Build.VERSION.SDK_INT >= 33) {
        // 画面左右出血到屏幕边，桌面的光影不会被页边距切断
        Coin3D(
            toss, faceUp, { clock }, onUnsupported = { solid = false },
            Modifier
                .layout { measurable, constraints ->
                    val bleed = 20.dp.roundToPx()
                    val w = constraints.maxWidth + bleed * 2
                    val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
                    layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
                }
                .height(330.dp)
                .then(touch),
        )
    } else {
        FlatCoin(toss, faceUp, { clock }, touch)
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        RollingText(
            when (last) { 1 -> "正面"; 0 -> "反面"; else -> "点击硬币或按钮" },
            style = T.heading,
            color = if (last == -1) pal.textSecondary else pal.text,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Tally("正", heads)
            Tally("反", tails)
        }
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FlatButton("清零", { heads = 0; tails = 0; last = -1; haptics.click() }, Modifier.weight(1f), primary = false, icon = Ic.Reset, enabled = !flipping && (heads + tails > 0))
            FlatButton("抛硬币", { flip() }, Modifier.weight(2f), icon = Ic.Dice, enabled = !flipping)
        }
    }
}

/** 平面硬币（后备）：同一套运动，只取高度和翻转角。 */
@Composable
private fun FlatCoin(toss: CoinToss?, heads: Boolean, seconds: () -> Float, touch: Modifier) {
    val pose = remember { CoinPose() }
    fun update() = if (toss != null) toss.pose(seconds(), pose) else CoinToss.rest(heads, pose)
    val front by remember(toss, heads) { derivedStateOf { update(); pose.n[2] >= 0f } }
    Box(Modifier.fillMaxWidth().height(290.dp).then(touch), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(COIN_SIZE).graphicsLayer {
                update()
                translationY = -(pose.z - CoinToss.HALF) * 48.dp.toPx()
                scaleY = abs(pose.n[2]).coerceAtLeast(0.03f)
            },
            contentAlignment = Alignment.Center,
        ) { CoinFace(front, Modifier) }
    }
}

private val COIN_SIZE = 188.dp
private val GOLD_LIGHT = Color(0xFFFFE394)
private val GOLD_MID = Color(0xFFF1BE4B)
private val GOLD_DARK = Color(0xFFD19A2F)
private val GOLD_RIM = Color(0xFFB9811F)
private val GOLD_INK = Color(0xFF7A4E0A)

/** 金币：渐变币面 + 外圈凸边 + 周边齿纹 + 内圈细线；正面带星点，反面带波纹，中间是凸起感的大字。 */
@Composable
private fun CoinFace(front: Boolean, modifier: Modifier) {
    Box(modifier.size(COIN_SIZE), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(COIN_SIZE)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f
            val sw = 1.dp.toPx()
            // 币面渐变：左上亮、右下暗，正反两面方向相反，翻转时有反光的变化
            val from = if (front) Offset(0f, 0f) else Offset(size.width, 0f)
            val to = if (front) Offset(size.width, size.height) else Offset(0f, size.height)
            drawCircle(GOLD_RIM, r, c)
            drawCircle(Brush.linearGradient(listOf(GOLD_LIGHT, GOLD_MID, GOLD_DARK), from, to), r - 4.dp.toPx(), c)
            // 齿纹
            val teeth = 72
            for (i in 0 until teeth) {
                val th = i * (2.0 * PI / teeth)
                val cs = kotlin.math.cos(th).toFloat()
                val sn = kotlin.math.sin(th).toFloat()
                drawLine(
                    GOLD_RIM.copy(alpha = 0.55f),
                    Offset(c.x + cs * (r - 5.dp.toPx()), c.y + sn * (r - 5.dp.toPx())),
                    Offset(c.x + cs * (r - 11.dp.toPx()), c.y + sn * (r - 11.dp.toPx())),
                    sw,
                )
            }
            // 内圈
            drawCircle(GOLD_RIM.copy(alpha = 0.75f), r - 14.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
            drawCircle(Color.White.copy(alpha = 0.35f), r - 16.dp.toPx(), c, style = Stroke(sw))
            // 装饰：正面五颗星点，反面三道波纹
            val deco = GOLD_INK.copy(alpha = 0.55f)
            if (front) {
                for (i in 0 until 5) {
                    val th = -PI / 2 + i * (2 * PI / 5)
                    val p = Offset(c.x + kotlin.math.cos(th).toFloat() * (r - 30.dp.toPx()), c.y + kotlin.math.sin(th).toFloat() * (r - 30.dp.toPx()))
                    drawCircle(deco, 2.2.dp.toPx(), p)
                }
            } else {
                val w = 34.dp.toPx()
                for (y in floatArrayOf(c.y + (r - 31.dp.toPx()), c.y - (r - 31.dp.toPx()))) {
                    val wave = androidx.compose.ui.graphics.Path().apply {
                        moveTo(c.x - w, y)
                        cubicTo(c.x - w / 2, y - 5.dp.toPx(), c.x - w / 4, y + 5.dp.toPx(), c.x, y)
                        cubicTo(c.x + w / 4, y - 5.dp.toPx(), c.x + w / 2, y + 5.dp.toPx(), c.x + w, y)
                    }
                    drawPath(wave, deco, style = Stroke(1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
            }
            // 高光弧
            drawArc(
                Color.White.copy(alpha = 0.45f),
                startAngle = 200f,
                sweepAngle = 60f,
                useCenter = false,
                topLeft = Offset(c.x - (r - 20.dp.toPx()), c.y - (r - 20.dp.toPx())),
                size = androidx.compose.ui.geometry.Size((r - 20.dp.toPx()) * 2, (r - 20.dp.toPx()) * 2),
                style = Stroke(3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round),
            )
        }
        // 字：先画一层浅色“凸起边”，再画深色字
        val ch = if (front) "正" else "反"
        val style = TextStyle(fontSize = 78.sp, fontWeight = FontWeight.Medium)
        AppText(ch, Modifier.offset(y = 2.dp), style, Color.White.copy(alpha = 0.55f))
        AppText(ch, style = style, color = GOLD_INK)
    }
}

@Composable
private fun Tally(label: String, n: Int) {
    val pal = LocalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        RollingText("$n", style = T.midNumber)
        AppText(label, style = T.caption, color = pal.textSecondary)
    }
}

// ───────────────────────── 骰子 ─────────────────────────

private val SIDES = listOf(4, 6, 8, 10, 12, 20)

@Composable
private fun DicePane() {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    var count by rememberIntPref("dice_count", 2)
    var sides by rememberIntPref("dice_sides", 6)
    var values by remember { mutableStateOf(listOf<Int>()) }
    var rolling by remember { mutableStateOf(false) }
    var rollKey by remember { mutableIntStateOf(0) }

    // 面数或数量变化后，旧结果作废
    LaunchedEffect(count, sides) {
        if (values.size != count || values.any { it > sides }) values = emptyList()
    }

    fun roll() {
        if (rolling) return
        rolling = true
        rollKey++
        val n = count
        val s = sides
        scope.launch {
            haptics.tick()
            // 滚动期间数字快速变化，最后落定到真正的随机结果
            repeat(8) { i ->
                values = List(n) { Rng.nextInt(s) + 1 }
                if (i == 2 || i == 5) haptics.tick()
                delay(70)
            }
            values = List(n) { Rng.nextInt(s) + 1 }
            haptics.thud()
            rolling = false
        }
    }

    // 数量
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AppText("数量", Modifier.weight(1f), T.body)
        IconBtn(Ic.Minus, { if (count > 1) { count--; haptics.tick() } }, enabled = count > 1 && !rolling, background = pal.surfaceAlt, size = 40.dp, iconSize = 20.dp)
        Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) { AppText("$count", style = T.title) }
        IconBtn(Ic.Plus, { if (count < 6) { count++; haptics.tick() } }, enabled = count < 6 && !rolling, background = pal.surfaceAlt, size = 40.dp, iconSize = 20.dp)
    }
    Spacer(Modifier.height(14.dp))
    // 面数
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (s in SIDES) Pill("D$s", { if (!rolling) { sides = s; haptics.tick() } }, selected = sides == s)
    }

    Spacer(Modifier.height(24.dp))
    // 骰子网格：每行最多 3 个
    val shown = if (values.size == count) values else List(count) { 0 }
    val rows = shown.withIndex().toList().chunked(3)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        for ((ri, row) in rows.withIndex()) {
            if (ri > 0) Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for ((idx, v) in row) Die(value = v, sides = sides, index = idx, rollKey = rollKey)
            }
        }
        Spacer(Modifier.height(22.dp))
        val total = values.sum()
        if (values.size == count && !rolling) {
            RollingText("$total", style = T.bigNumber)
            AppText(if (count > 1) "合计（${values.joinToString(" + ")}）" else "点数", style = T.caption, color = pal.textSecondary)
        } else {
            AppText(if (rolling) " " else "点击按钮开始", style = T.bigNumber.copy(fontSize = 20.sp, lineHeight = 58.sp), color = pal.textSecondary)
        }
    }
    Spacer(Modifier.height(22.dp))
    FlatButton(if (rolling) "掷骰中…" else "掷骰子", { roll() }, Modifier.fillMaxWidth(), icon = Ic.Dice, enabled = !rolling)
}

@Composable
private fun Die(value: Int, sides: Int, index: Int, rollKey: Int) {
    val pal = LocalPalette.current
    val rot = remember { Animatable(0f) }
    LaunchedEffect(rollKey) {
        if (rollKey > 0) {
            rot.snapTo(0f)
            rot.animateTo(if (index % 2 == 0) 360f else -360f, tween(620, easing = FastOutSlowInEasing))
        }
    }
    Box(
        Modifier
            .size(92.dp)
            .graphicsLayer {
                rotationZ = rot.value
                val s = 1f + 0.10f * sin(PI * abs(rot.value) / 360.0).toFloat()
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(22.dp))
            .background(pal.surface)
            .border(1.dp, pal.hairline, RoundedCornerShape(22.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (sides == 6 && value in 1..6) {
            Pips(value, pal.text)
        } else {
            AppText(if (value == 0) "·" else "$value", style = T.midNumber.copy(fontSize = 34.sp), color = pal.text)
        }
    }
}

@Composable
private fun Pips(n: Int, color: androidx.compose.ui.graphics.Color) {
    Canvas(Modifier.size(92.dp)) {
        val g = size.width / 4f
        fun p(c: Int, r: Int) = Offset(g * (c + 1), g * (r + 1))
        val pts = when (n) {
            1 -> listOf(p(1, 1))
            2 -> listOf(p(0, 0), p(2, 2))
            3 -> listOf(p(0, 0), p(1, 1), p(2, 2))
            4 -> listOf(p(0, 0), p(2, 0), p(0, 2), p(2, 2))
            5 -> listOf(p(0, 0), p(2, 0), p(1, 1), p(0, 2), p(2, 2))
            else -> listOf(p(0, 0), p(2, 0), p(0, 1), p(2, 1), p(0, 2), p(2, 2))
        }
        for (o in pts) drawCircle(color, size.width * 0.075f, o)
    }
}
