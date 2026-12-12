package com.capsopasme.toolbox.tools

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.data.LocalPrefs
import com.capsopasme.toolbox.ui.AppSlider
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.DockBar
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.ImmersiveEffect
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.panel
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val CARD_LONG_MM = 85.6f
private const val CARD_SHORT_MM = 53.98f

@Composable
fun RulerTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val prefs = LocalPrefs.current
    val dm = LocalContext.current.resources.displayMetrics
    val haptics = rememberHaptics()

    var calib by remember { mutableFloatStateOf(prefs.rulerScale) }
    var flip by remember { mutableStateOf(prefs.rulerFlip) }
    var mA by rememberSaveable { mutableFloatStateOf(15f) }
    var mB by rememberSaveable { mutableFloatStateOf(55f) }
    var calibrating by rememberSaveable { mutableStateOf(false) }
    // 分段接力：每“记一段”就把当前两标线间的长度存进来，总长 = 已记各段之和 + 当前段。
    var segs by rememberSaveable(stateSaver = listSaver<List<Float>, Float>(save = { it }, restore = { it })) {
        mutableStateOf(emptyList<Float>())
    }

    // 刚记完一段：标线停在“下一段的预设位置”上，动过标线之前不能再算进合计
    var fresh by rememberSaveable { mutableStateOf(false) }

    ImmersiveEffect()
    // 校准值只在关掉面板时写一次，拖滑块的过程中不落盘
    fun closeCalibration() {
        prefs.rulerScale = calib
        calibrating = false
    }
    BackHandler(enabled = calibrating) { closeCalibration() }
    DisposableEffect(Unit) { onDispose { prefs.rulerScale = calib } }

    BoxWithConstraints(Modifier.fillMaxSize().background(pal.bg)) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val vertical = hPx >= wPx
        val lenPx = if (vertical) hPx else wPx
        val dpi = if (vertical) dm.ydpi else dm.xdpi
        val pxPerMm = dpi / 25.4f * calib
        val maxMm = lenPx / pxPerMm
        // 横竖屏切换 / 重新校准后，把标线收回屏幕内
        LaunchedEffect(maxMm) {
            mA = min(mA, maxMm)
            mB = min(mB, maxMm)
        }

        fun bank() {
            val seg = abs(mB - mA)
            if (seg < 0.5f) { haptics.reject(); return }
            segs = segs + seg
            // 下一段从起始边重新开始（把手机沿物体平移后继续量），终点标线保持同样的跨度，方便等距接力
            mA = 0f
            mB = min(seg, maxMm)
            fresh = true
            haptics.confirm()
        }

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(vertical, flip, pxPerMm) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val len = if (vertical) size.height.toFloat() else size.width.toFloat()
                        fun along(o: Offset) = if (vertical) o.y else o.x
                        fun scr(mm: Float) = if (flip) len - mm * pxPerMm else mm * pxPerMm
                        val pa = scr(mA)
                        val pb = scr(mB)
                        val d0 = along(down.position)
                        val pickA = abs(d0 - pa) <= abs(d0 - pb)
                        val grab = (if (pickA) pa else pb) - d0
                        var lastStep = ((if (pickA) mA else mB) / 5f).toInt()
                        drag(down.id) { ch ->
                            fresh = false
                            val p = along(ch.position) + grab
                            val mm = ((if (flip) len - p else p) / pxPerMm).coerceIn(0f, len / pxPerMm)
                            if (pickA) mA = mm else mB = mm
                            val step = (mm / 5f).toInt()
                            if (step != lastStep) {
                                lastStep = step
                                if (step % 2 == 0) haptics.detent() else haptics.tick()
                            }
                            ch.consume()
                        }
                    }
                },
        ) {
            RulerTicks(vertical, flip, pxPerMm, Modifier.fillMaxSize())
            RulerMarkers(vertical, flip, pxPerMm, { mA }, { mB }, pal.accent, Modifier.fillMaxSize())
            RulerReadout(vertical, flip, pxPerMm, lenPx, { mA }, { mB }, segs, fresh)
        }

        // 底部悬浮操作条
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 20.dp), contentAlignment = Alignment.BottomCenter) {
            DockBar {
                IconBtn(Ic.Back, onBack, tint = pal.bg)
                IconBtn(Ic.Flip, { flip = !flip; prefs.rulerFlip = flip; haptics.click() }, tint = pal.bg)
                IconBtn(Ic.Tune, { calibrating = true; haptics.click() }, tint = pal.bg)
                if (segs.isNotEmpty()) {
                    IconBtn(Ic.Undo, { segs = segs.dropLast(1); fresh = false; haptics.click() }, tint = pal.bg)
                    IconBtn(Ic.Trash, { segs = emptyList(); fresh = false; haptics.click() }, tint = pal.bg)
                }
                Spacer(Modifier.width(4.dp))
                Pill(if (segs.isEmpty()) "接力" else "接力 · ${segs.size}", { bank() }, icon = Ic.Plus, selected = true)
                Spacer(Modifier.width(6.dp))
            }
        }

        // 校准面板
        AnimatedVisibility(calibrating, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) {
            Box(Modifier.fillMaxSize().background(pal.bg.copy(alpha = 0.86f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}))
        }
        AnimatedVisibility(
            calibrating,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(200)) + slideInVertically(tween(280)) { it / 6 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 6 },
        ) {
            CalibrationPanel(
                vertical = vertical,
                pxPerMm = pxPerMm,
                calib = calib,
                onCalib = { calib = it },
                onReset = { calib = 1f; haptics.click() },
                onDone = { closeCalibration() },
            )
        }
    }
}

@Composable
private fun CalibrationPanel(
    vertical: Boolean,
    pxPerMm: Float,
    calib: Float,
    onCalib: (Float) -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
) {
    val pal = LocalPalette.current
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        // 真实尺寸的银行卡轮廓（ISO/IEC 7810 ID-1：85.60 × 53.98 mm）
        Canvas(Modifier.fillMaxSize()) {
            val cw = (if (vertical) CARD_SHORT_MM else CARD_LONG_MM) * pxPerMm
            val ch = (if (vertical) CARD_LONG_MM else CARD_SHORT_MM) * pxPerMm
            val left = (size.width - cw) / 2f
            val top = (size.height - ch) / 2f - 40.dp.toPx()
            val r = 3.18f * pxPerMm
            drawRoundRect(
                color = pal.accent.copy(alpha = 0.12f),
                topLeft = Offset(left, top),
                size = Size(cw, ch),
                cornerRadius = CornerRadius(r, r),
            )
            drawRoundRect(
                color = pal.accent,
                topLeft = Offset(left, top),
                size = Size(cw, ch),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(1.5.dp.toPx()),
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 20.dp),
        ) {
            AppText("校准", style = T.heading)
            Spacer(Modifier.height(6.dp))
            AppText("把一张银行卡平放在屏幕上，拖动滑块让轮廓与卡片边缘重合。", style = T.caption, color = pal.textSecondary)
            Spacer(Modifier.height(10.dp))
            AppSlider(value = calib, onChange = { onCalib((it * 1000f).roundToInt() / 1000f) }, range = 0.9f..1.1f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val pct = (calib - 1f) * 100f
                AppText((if (pct >= 0) "+" else "") + Fmt.fixed(pct.toDouble(), 1) + "%", style = T.numberSmall, color = pal.textSecondary)
                AppText("每毫米 " + Fmt.fixed(pxPerMm.toDouble(), 2) + " 像素", style = T.numberSmall, color = pal.textSecondary)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FlatButton("重置", onReset, Modifier.weight(1f), primary = false)
                FlatButton("完成", onDone, Modifier.weight(1f))
            }
        }
    }
}

private class TickLabel(val layout: TextLayoutResult, val topLeft: Offset)

@Composable
private fun RulerTicks(vertical: Boolean, flip: Boolean, pxPerMm: Float, modifier: Modifier) {
    val pal = LocalPalette.current
    val tm = rememberTextMeasurer()
    val labelStyle = remember(pal) { TextStyle(color = pal.textSecondary, fontSize = 11.sp, fontFeatureSettings = "tnum") }
    val unitStyle = remember(pal) { TextStyle(color = pal.accent, fontSize = 11.sp) }
    Box(
        modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val len = if (vertical) h else w
            val cross = if (vertical) w else h
            val d = density
            fun pos(a: Float) = if (flip) len - a else a
            fun pt(a: Float, b: Float) = if (vertical) Offset(b, pos(a)) else Offset(pos(a), b)

            val minor = Path()
            val major = Path()
            val labels = ArrayList<TickLabel>()

            // 厘米侧：从 起始边 向内
            val mmCount = (len / pxPerMm).toInt()
            for (i in 0..mmCount) {
                val a = i * pxPerMm
                val l = when {
                    i % 10 == 0 -> 22f
                    i % 5 == 0 -> 15f
                    else -> 9f
                } * d
                val p = if (i % 5 == 0) major else minor
                val o = pt(a, 0f)
                val e = pt(a, l)
                p.moveTo(o.x, o.y)
                p.lineTo(e.x, e.y)
                if (i > 0 && i % 10 == 0) {
                    val lay = tm.measure((i / 10).toString(), labelStyle)
                    val tl = if (vertical) {
                        Offset(27f * d, pos(a) - lay.size.height / 2f)
                    } else {
                        Offset(pos(a) - lay.size.width / 2f, 27f * d)
                    }
                    if (tl.x >= 0f && tl.y >= 0f && tl.x + lay.size.width <= w && tl.y + lay.size.height <= h) labels += TickLabel(lay, tl)
                }
            }

            // 英寸侧：从 对边 向内，1/16 英寸刻度
            val sixteenth = 25.4f * pxPerMm / 16f
            val n16 = (len / sixteenth).toInt()
            for (i in 0..n16) {
                val a = i * sixteenth
                val l = when {
                    i % 16 == 0 -> 22f
                    i % 8 == 0 -> 17f
                    i % 4 == 0 -> 13f
                    i % 2 == 0 -> 10f
                    else -> 7f
                } * d
                val p = if (i % 4 == 0) major else minor
                val o = pt(a, cross)
                val e = pt(a, cross - l)
                p.moveTo(o.x, o.y)
                p.lineTo(e.x, e.y)
                if (i > 0 && i % 16 == 0) {
                    val lay = tm.measure((i / 16).toString(), labelStyle)
                    val tl = if (vertical) {
                        Offset(cross - 27f * d - lay.size.width, pos(a) - lay.size.height / 2f)
                    } else {
                        Offset(pos(a) - lay.size.width / 2f, cross - 27f * d - lay.size.height)
                    }
                    if (tl.x >= 0f && tl.y >= 0f && tl.x + lay.size.width <= w && tl.y + lay.size.height <= h) labels += TickLabel(lay, tl)
                }
            }

            // 单位标注
            val cmLay = tm.measure("cm", unitStyle)
            val inLay = tm.measure("in", unitStyle)
            val unitOffset = 6f * d
            val cmTl = if (vertical) {
                Offset(27f * d, if (flip) len - cmLay.size.height - unitOffset else unitOffset + 10f * d)
            } else {
                Offset(if (flip) w - cmLay.size.width - unitOffset - 10f * d else unitOffset + 10f * d, 27f * d)
            }
            val inTl = if (vertical) {
                Offset(cross - 27f * d - inLay.size.width, if (flip) len - inLay.size.height - unitOffset else unitOffset + 10f * d)
            } else {
                Offset(if (flip) w - inLay.size.width - unitOffset - 10f * d else unitOffset + 10f * d, cross - 27f * d - inLay.size.height)
            }

            val minorColor = pal.textTertiary
            val majorColor = pal.text
            onDrawBehind {
                drawPath(minor, minorColor, style = Stroke(width = 1.dp.toPx()))
                drawPath(major, majorColor, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Butt))
                for (lb in labels) drawText(lb.layout, topLeft = lb.topLeft)
                drawText(cmLay, topLeft = cmTl)
                drawText(inLay, topLeft = inTl)
            }
        },
    )
}

@Composable
private fun RulerMarkers(
    vertical: Boolean,
    flip: Boolean,
    pxPerMm: Float,
    getA: () -> Float,
    getB: () -> Float,
    accent: Color,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val len = if (vertical) size.height else size.width
        fun scr(mm: Float) = if (flip) len - mm * pxPerMm else mm * pxPerMm
        val a = scr(getA())
        val b = scr(getB())
        val lo = min(a, b)
        val hi = max(a, b)
        if (vertical) {
            drawRect(accent.copy(alpha = 0.10f), Offset(0f, lo), Size(size.width, hi - lo))
        } else {
            drawRect(accent.copy(alpha = 0.10f), Offset(lo, 0f), Size(hi - lo, size.height))
        }
        val sw = 2.dp.toPx()
        val hr = 11.dp.toPx()
        fun marker(p: Float) {
            // 抓手外圈的一层淡光晕，让两条标线在刻度里更容易找到
            drawCircle(accent.copy(alpha = 0.16f), hr + 7.dp.toPx(), if (vertical) Offset(size.width / 2f, p) else Offset(p, size.height / 2f))
            if (vertical) {
                drawLine(accent, Offset(0f, p), Offset(size.width, p), sw)
                drawCircle(Color.White, hr, Offset(size.width / 2f, p))
                drawCircle(accent, hr, Offset(size.width / 2f, p), style = Stroke(sw))
            } else {
                drawLine(accent, Offset(p, 0f), Offset(p, size.height), sw)
                drawCircle(Color.White, hr, Offset(p, size.height / 2f))
                drawCircle(accent, hr, Offset(p, size.height / 2f), style = Stroke(sw))
            }
        }
        marker(a)
        marker(b)
    }
}

@Composable
private fun RulerReadout(
    vertical: Boolean,
    flip: Boolean,
    pxPerMm: Float,
    lenPx: Float,
    getA: () -> Float,
    getB: () -> Float,
    segs: List<Float>,
    fresh: Boolean,
) {
    val pal = LocalPalette.current
    val seg = if (fresh && segs.isNotEmpty()) 0f else abs(getB() - getA())
    val acc = segs.sum()
    val total = acc + seg
    var card by remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .offset {
                    val a = if (flip) lenPx - getA() * pxPerMm else getA() * pxPerMm
                    val b = if (flip) lenPx - getB() * pxPerMm else getB() * pxPerMm
                    // 读数卡跟着两条标线的中点走，但不能跑出屏幕，也不能压住底部操作条
                    val half = (if (vertical) card.height else card.width) / 2f
                    val first = half + 8.dp.toPx()
                    val last = lenPx - half - (if (vertical) 100.dp.toPx() else 8.dp.toPx())
                    val centre = if (first <= last) ((a + b) / 2f).coerceIn(first, last) else lenPx / 2f
                    val shift = (centre - lenPx / 2f).roundToInt()
                    if (vertical) IntOffset(0, shift) else IntOffset(shift, 0)
                }
                .onSizeChanged { card = it }
                .panel(24.dp)
                .padding(horizontal = 22.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (segs.isNotEmpty()) {
                AppText("累计 · ${segs.size} 段已记", style = T.caption, color = pal.accent)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                AppText(Fmt.fixed(total.toDouble(), 1), style = T.bigNumber.copy(fontSize = 40.sp, lineHeight = 46.sp))
                Spacer(Modifier.width(4.dp))
                AppText("mm", Modifier.padding(bottom = 8.dp), T.label, pal.textSecondary)
            }
            AppText(
                Fmt.fixed((total / 10f).toDouble(), 2) + " cm  ·  " + Fmt.fixed((total / 25.4f).toDouble(), 3) + " in",
                style = T.numberSmall,
                color = pal.textSecondary,
            )
            if (segs.isNotEmpty()) {
                AppText(
                    if (fresh) "移到下一处，拖动标线继续量"
                    else "已记 " + Fmt.fixed(acc.toDouble(), 1) + " + 当前 " + Fmt.fixed(seg.toDouble(), 1),
                    style = T.caption,
                    color = pal.textTertiary,
                )
            }
        }
    }
}
