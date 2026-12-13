package com.capsopasme.toolbox.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 全部图标都在 24×24 网格上用线条绘制：无位图、无图标库依赖。 */
enum class Ic {
    Ruler, Protractor, Level, Compass, Qr, Scan, Convert, Lock, FileCheck, Dice, Shuffle, Units,
    Back, Copy, Share, Swap, Eye, EyeOff, Torch, Image, Check, Close, Reset, Tune, Plus, Minus,
    Link, File, Paste, Save, Wifi, Trash, Warning, Flip, Undo,
    Magnet, Sun, Rain, Speaker, Key, Clock, Play, Pause, Stop,
    Gauge, Nfc, Fork, Bars, UnitCircle, Mic, Pin,
}

private const val SW = 1.8f

private fun DrawScope.line(c: Color, w: Float = SW, build: Path.() -> Unit) {
    drawPath(Path().apply(build), c, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun Path.circle(cx: Float, cy: Float, r: Float) = addOval(Rect(Offset(cx, cy), r))
private fun Path.rrect(l: Float, t: Float, r: Float, b: Float, rad: Float) = addRoundRect(RoundRect(l, t, r, b, rad, rad))
private fun DrawScope.dot(c: Color, x: Float, y: Float, r: Float = 1.3f) = drawCircle(c, r, Offset(x, y))

@Composable
fun AppIcon(kind: Ic, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        withTransform({ scale(s, s, pivot = Offset.Zero) }) { drawIc(kind, tint) }
    }
}

private fun DrawScope.drawIc(kind: Ic, c: Color) {
    when (kind) {
        Ic.Ruler -> {
            // 斜放的直尺：圆角尺身 + 长短相间的刻度
            withTransform({ rotate(-45f, Offset(12f, 12f)) }) {
                line(c) { rrect(1.8f, 8.2f, 22.2f, 15.8f, 2.6f) }
                line(c) {
                    moveTo(5.5f, 8.2f); lineTo(5.5f, 11.6f)
                    moveTo(8.75f, 8.2f); lineTo(8.75f, 10.4f)
                    moveTo(12f, 8.2f); lineTo(12f, 11.6f)
                    moveTo(15.25f, 8.2f); lineTo(15.25f, 10.4f)
                    moveTo(18.5f, 8.2f); lineTo(18.5f, 11.6f)
                }
            }
        }
        Ic.Protractor -> {
            // 半圆量角器：弧线 + 底边 + 内侧刻度 + 指针与顶点
            line(c) {
                moveTo(2.5f, 17.5f)
                arcTo(Rect(Offset(12f, 17.5f), 9.5f), 180f, 180f, false)
                lineTo(2.5f, 17.5f)
                close()
            }
            line(c) {
                for (deg in intArrayOf(30, 60, 90, 120, 150)) {
                    val r = Math.toRadians(deg.toDouble())
                    val cs = kotlin.math.cos(r).toFloat()
                    val sn = kotlin.math.sin(r).toFloat()
                    moveTo(12f + cs * 9.5f, 17.5f - sn * 9.5f)
                    lineTo(12f + cs * 7.3f, 17.5f - sn * 7.3f)
                }
            }
            line(c) { moveTo(12f, 17.5f); lineTo(16.6f, 11.6f) }
            dot(c, 12f, 17.5f, 1.5f)
        }
        Ic.Level -> {
            // 水准器：长条尺身 + 玻璃管 + 居中的气泡
            line(c) { rrect(2f, 8f, 22f, 16f, 4f) }
            line(c) { rrect(7f, 10.2f, 17f, 13.8f, 1.8f) }
            line(c) {
                moveTo(10.2f, 10.2f); lineTo(10.2f, 13.8f)
                moveTo(13.8f, 10.2f); lineTo(13.8f, 13.8f)
            }
            dot(c, 12f, 12f, 1.15f)
        }
        Ic.Compass -> {
            line(c) { circle(12f, 12f, 9f) }
            line(c) {
                moveTo(15.8f, 8.2f); lineTo(13.3f, 13.3f); lineTo(8.2f, 15.8f); lineTo(10.7f, 10.7f); close()
            }
        }
        Ic.Qr -> {
            line(c) {
                rrect(3.5f, 3.5f, 10f, 10f, 1.4f)
                rrect(14f, 3.5f, 20.5f, 10f, 1.4f)
                rrect(3.5f, 14f, 10f, 20.5f, 1.4f)
            }
            dot(c, 6.75f, 6.75f, 1.2f)
            dot(c, 17.25f, 6.75f, 1.2f)
            dot(c, 6.75f, 17.25f, 1.2f)
            line(c) {
                moveTo(14f, 14f); lineTo(16.5f, 14f); lineTo(16.5f, 16.5f); lineTo(14f, 16.5f); close()
                moveTo(20.5f, 14f); lineTo(20.5f, 14.01f)
                moveTo(20.5f, 20.5f); lineTo(20.5f, 20.51f)
                moveTo(14f, 20.5f); lineTo(14f, 20.51f)
                moveTo(17.5f, 19f); lineTo(17.5f, 20.5f)
            }
        }
        Ic.Scan -> {
            line(c) {
                moveTo(4f, 8f); lineTo(4f, 6.5f); quadraticTo(4f, 4f, 6.5f, 4f); lineTo(8f, 4f)
                moveTo(16f, 4f); lineTo(17.5f, 4f); quadraticTo(20f, 4f, 20f, 6.5f); lineTo(20f, 8f)
                moveTo(20f, 16f); lineTo(20f, 17.5f); quadraticTo(20f, 20f, 17.5f, 20f); lineTo(16f, 20f)
                moveTo(8f, 20f); lineTo(6.5f, 20f); quadraticTo(4f, 20f, 4f, 17.5f); lineTo(4f, 16f)
                moveTo(7.5f, 12f); lineTo(16.5f, 12f)
            }
        }
        Ic.Convert -> {
            line(c) {
                moveTo(4f, 9f); lineTo(19f, 9f)
                moveTo(15f, 5f); lineTo(19f, 9f); lineTo(15f, 13f)
                moveTo(20f, 15f); lineTo(5f, 15f)
                moveTo(9f, 11f); lineTo(5f, 15f); lineTo(9f, 19f)
            }
        }
        Ic.Lock -> {
            line(c) { rrect(5f, 11f, 19f, 21f, 3f) }
            line(c) {
                moveTo(8.2f, 11f); lineTo(8.2f, 8f)
                arcTo(Rect(Offset(12f, 8f), 3.8f), 180f, 180f, false)
                lineTo(15.8f, 11f)
            }
            line(c) { moveTo(12f, 15f); lineTo(12f, 17.2f) }
        }
        Ic.FileCheck -> {
            line(c) {
                moveTo(6f, 3.5f); lineTo(14f, 3.5f); lineTo(19f, 8.5f); lineTo(19f, 19.5f)
                quadraticTo(19f, 21f, 17.5f, 21f); lineTo(7.5f, 21f)
                quadraticTo(6f, 21f, 6f, 19.5f); close()
                moveTo(14f, 3.5f); lineTo(14f, 8.5f); lineTo(19f, 8.5f)
            }
            line(c) { moveTo(9.2f, 14.8f); lineTo(11.5f, 17.2f); lineTo(15.4f, 12.8f) }
        }
        Ic.Dice -> {
            line(c) { rrect(3.5f, 3.5f, 20.5f, 20.5f, 4.5f) }
            dot(c, 8.5f, 8.5f, 1.4f)
            dot(c, 15.5f, 8.5f, 1.4f)
            dot(c, 12f, 12f, 1.4f)
            dot(c, 8.5f, 15.5f, 1.4f)
            dot(c, 15.5f, 15.5f, 1.4f)
        }
        Ic.Shuffle -> {
            line(c) {
                moveTo(3f, 7f); relativeLineTo(3.5f, 0f); relativeCubicTo(4f, 0f, 5f, 10f, 9f, 10f); relativeLineTo(4.5f, 0f)
                moveTo(18f, 14f); relativeLineTo(3f, 3f); relativeLineTo(-3f, 3f)
                moveTo(3f, 17f); relativeLineTo(3.5f, 0f); relativeCubicTo(1.5f, 0f, 2.5f, -1f, 3.4f, -2.3f)
                moveTo(14f, 9.3f); relativeCubicTo(0.8f, -1.4f, 1.8f, -2.3f, 3.2f, -2.3f); lineTo(21f, 7f)
                moveTo(18f, 4f); relativeLineTo(3f, 3f); relativeLineTo(-3f, 3f)
            }
        }
        Ic.Undo -> {
            line(c) {
                moveTo(9f, 5f); lineTo(4.5f, 9.5f); lineTo(9f, 14f)
                moveTo(4.5f, 9.5f); lineTo(14f, 9.5f)
                cubicTo(18f, 9.5f, 19.5f, 12f, 19.5f, 14.5f)
                cubicTo(19.5f, 17.5f, 17f, 19.5f, 14f, 19.5f)
                lineTo(9f, 19.5f)
            }
        }
        Ic.Units, Ic.Swap, Ic.Flip -> {
            line(c) {
                moveTo(8f, 4.5f); lineTo(8f, 19.5f)
                moveTo(4f, 15.5f); lineTo(8f, 19.5f); lineTo(12f, 15.5f)
                moveTo(16f, 19.5f); lineTo(16f, 4.5f)
                moveTo(12f, 8.5f); lineTo(16f, 4.5f); lineTo(20f, 8.5f)
            }
        }
        Ic.Back -> line(c, 2f) { moveTo(14.5f, 5f); lineTo(7.5f, 12f); lineTo(14.5f, 19f) }
        Ic.Copy -> {
            line(c) { rrect(8.5f, 8.5f, 20f, 20f, 3f) }
            line(c) {
                moveTo(15.5f, 8.5f); lineTo(15.5f, 6.5f); quadraticTo(15.5f, 4f, 13f, 4f); lineTo(6.5f, 4f)
                quadraticTo(4f, 4f, 4f, 6.5f); lineTo(4f, 13f); quadraticTo(4f, 15.5f, 6.5f, 15.5f); lineTo(8.5f, 15.5f)
            }
        }
        Ic.Share -> {
            line(c) {
                moveTo(12f, 15f); lineTo(12f, 3.5f)
                moveTo(8f, 7.5f); lineTo(12f, 3.5f); lineTo(16f, 7.5f)
                moveTo(6f, 11.5f); lineTo(6f, 18.5f); quadraticTo(6f, 20.5f, 8f, 20.5f); lineTo(16f, 20.5f)
                quadraticTo(18f, 20.5f, 18f, 18.5f); lineTo(18f, 11.5f)
            }
        }
        Ic.Eye, Ic.EyeOff -> {
            line(c) {
                moveTo(2f, 12f); cubicTo(5f, 6.5f, 8.5f, 5f, 12f, 5f); cubicTo(15.5f, 5f, 19f, 6.5f, 22f, 12f)
                cubicTo(19f, 17.5f, 15.5f, 19f, 12f, 19f); cubicTo(8.5f, 19f, 5f, 17.5f, 2f, 12f); close()
            }
            line(c) { circle(12f, 12f, 3f) }
            if (kind == Ic.EyeOff) line(c) { moveTo(4f, 20f); lineTo(20f, 4f) }
        }
        Ic.Torch -> line(c) {
            moveTo(13f, 2.5f); lineTo(5.5f, 13.2f); lineTo(11f, 13.2f); lineTo(10f, 21.5f)
            lineTo(18.5f, 10.2f); lineTo(13f, 10.2f); close()
        }
        Ic.Image -> {
            line(c) { rrect(3.5f, 4.5f, 20.5f, 19.5f, 3f) }
            line(c) { circle(8.5f, 9.5f, 1.6f) }
            line(c) { moveTo(3.5f, 16.5f); lineTo(9f, 11.8f); lineTo(14f, 15.8f); lineTo(16.8f, 13.4f); lineTo(20.5f, 16.5f) }
        }
        Ic.Check -> line(c, 2.1f) { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
        Ic.Close -> line(c, 2f) { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
        Ic.Reset -> line(c) {
            arcTo(Rect(Offset(12f, 12f), 8f), -45f, -270f, true)
            moveTo(17.7f, 6.3f); lineTo(17.7f, 2.6f)
            moveTo(17.7f, 6.3f); lineTo(14f, 6.3f)
        }
        Ic.Tune -> line(c) {
            moveTo(4f, 7f); lineTo(6.8f, 7f); moveTo(11.2f, 7f); lineTo(20f, 7f)
            moveTo(4f, 17f); lineTo(12.8f, 17f); moveTo(17.2f, 17f); lineTo(20f, 17f)
            circle(9f, 7f, 2.2f); circle(15f, 17f, 2.2f)
        }
        Ic.Plus -> line(c, 2f) { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
        Ic.Minus -> line(c, 2f) { moveTo(5f, 12f); lineTo(19f, 12f) }
        Ic.Link -> line(c) {
            moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f)
            moveTo(20f, 4f); lineTo(11f, 13f)
            moveTo(18f, 14f); lineTo(18f, 18.5f); quadraticTo(18f, 20f, 16.5f, 20f); lineTo(5.5f, 20f)
            quadraticTo(4f, 20f, 4f, 18.5f); lineTo(4f, 7.5f); quadraticTo(4f, 6f, 5.5f, 6f); lineTo(10f, 6f)
        }
        Ic.File -> line(c) {
            moveTo(6f, 3.5f); lineTo(14f, 3.5f); lineTo(19f, 8.5f); lineTo(19f, 19.5f)
            quadraticTo(19f, 21f, 17.5f, 21f); lineTo(7.5f, 21f)
            quadraticTo(6f, 21f, 6f, 19.5f); close()
            moveTo(14f, 3.5f); lineTo(14f, 8.5f); lineTo(19f, 8.5f)
        }
        Ic.Paste -> {
            line(c) { rrect(5f, 5f, 19f, 21f, 3f) }
            line(c) { rrect(9f, 3f, 15f, 7f, 1.6f) }
        }
        Ic.Save -> line(c) {
            moveTo(12f, 4f); lineTo(12f, 15f)
            moveTo(7f, 10.5f); lineTo(12f, 15.5f); lineTo(17f, 10.5f)
            moveTo(5f, 20f); lineTo(19f, 20f)
        }
        Ic.Wifi -> {
            line(c) {
                moveTo(3f, 9.5f); cubicTo(8f, 5f, 16f, 5f, 21f, 9.5f)
                moveTo(6f, 13f); cubicTo(9.5f, 10f, 14.5f, 10f, 18f, 13f)
                moveTo(9f, 16.5f); cubicTo(11f, 15f, 13f, 15f, 15f, 16.5f)
            }
            dot(c, 12f, 19.5f, 1.2f)
        }
        Ic.Trash -> line(c) {
            moveTo(4f, 7f); lineTo(20f, 7f)
            moveTo(9f, 7f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 7f)
            moveTo(6f, 7f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 7f)
        }
        Ic.Warning -> {
            line(c) { moveTo(12f, 3.5f); lineTo(21.5f, 20f); lineTo(2.5f, 20f); close() }
            line(c) { moveTo(12f, 9.5f); lineTo(12f, 14f) }
            dot(c, 12f, 17f, 1.1f)
        }
        Ic.Magnet -> {
            // 马蹄磁铁：内外两道 U 形 + 两端的极头
            line(c) {
                moveTo(5f, 4f); lineTo(5f, 13f)
                arcTo(Rect(Offset(12f, 13f), 7f), 180f, -180f, false)
                lineTo(19f, 4f); lineTo(15f, 4f); lineTo(15f, 13f)
                arcTo(Rect(Offset(12f, 13f), 3f), 0f, 180f, false)
                lineTo(9f, 4f); close()
            }
            line(c) { moveTo(5f, 8f); lineTo(9f, 8f); moveTo(15f, 8f); lineTo(19f, 8f) }
        }
        Ic.Sun -> {
            line(c) { circle(12f, 12f, 4.2f) }
            line(c) {
                for (k in 0 until 8) {
                    val a = k * Math.PI / 4
                    val cs = kotlin.math.cos(a).toFloat()
                    val sn = kotlin.math.sin(a).toFloat()
                    moveTo(12f + cs * 7.2f, 12f + sn * 7.2f)
                    lineTo(12f + cs * 9.6f, 12f + sn * 9.6f)
                }
            }
        }
        Ic.Rain -> {
            line(c) {
                moveTo(7f, 15f)
                cubicTo(4.5f, 15f, 3f, 13.2f, 3f, 11.2f)
                cubicTo(3f, 9f, 4.8f, 7.5f, 6.9f, 7.6f)
                cubicTo(7.7f, 5f, 9.8f, 3.5f, 12.4f, 3.5f)
                cubicTo(15.6f, 3.5f, 18f, 5.9f, 18.1f, 9f)
                cubicTo(19.9f, 9.2f, 21f, 10.5f, 21f, 12.1f)
                cubicTo(21f, 13.8f, 19.7f, 15f, 17.8f, 15f)
                close()
            }
            line(c) {
                moveTo(8.8f, 17.8f); lineTo(7.8f, 20.6f)
                moveTo(12.8f, 17.8f); lineTo(11.8f, 20.6f)
                moveTo(16.8f, 17.8f); lineTo(15.8f, 20.6f)
            }
        }
        Ic.Speaker -> line(c) {
            moveTo(3.5f, 9f); lineTo(7f, 9f); lineTo(12f, 4.8f); lineTo(12f, 19.2f); lineTo(7f, 15f); lineTo(3.5f, 15f); close()
            moveTo(15.4f, 9f); quadraticTo(17.2f, 12f, 15.4f, 15f)
            moveTo(18f, 6.4f); quadraticTo(21.8f, 12f, 18f, 17.6f)
        }
        Ic.Key -> line(c) {
            circle(8f, 16f, 4.2f)
            moveTo(11f, 13f); lineTo(20f, 4f)
            moveTo(16.8f, 7.2f); lineTo(19.6f, 10f)
            moveTo(14f, 10f); lineTo(16.2f, 12.2f)
        }
        Ic.Clock -> {
            line(c) { circle(12f, 12f, 9f) }
            line(c) { moveTo(12f, 7f); lineTo(12f, 12f); lineTo(15.6f, 14.2f) }
        }
        Ic.Play -> drawPath(Path().apply { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }, c)
        Ic.Pause -> line(c, 3.2f) { moveTo(9f, 6f); lineTo(9f, 18f); moveTo(15f, 6f); lineTo(15f, 18f) }
        Ic.Stop -> drawPath(Path().apply { rrect(6.5f, 6.5f, 17.5f, 17.5f, 2.2f) }, c)
        Ic.Gauge -> {
            // 速度表盘：上半圈加两端下沿，指针指向右上
            line(c) {
                arcTo(Rect(Offset(12f, 13f), 9f), 150f, 240f, true)
                moveTo(12f, 13f); lineTo(16.2f, 8.8f)
                moveTo(12f, 6.4f); lineTo(12f, 7.4f)
                moveTo(5.4f, 13f); lineTo(6.4f, 13f)
                moveTo(17.6f, 13f); lineTo(18.6f, 13f)
            }
            dot(c, 12f, 13f, 1.7f)
        }
        Ic.Nfc -> line(c) {
            // 感应波纹
            rrect(3f, 3f, 21f, 21f, 4.5f)
            moveTo(8f, 10f); quadraticTo(9.2f, 12f, 8f, 14f)
            moveTo(11f, 8.6f); quadraticTo(13.2f, 12f, 11f, 15.4f)
            moveTo(14.2f, 7.2f); quadraticTo(17.4f, 12f, 14.2f, 16.8f)
        }
        Ic.Fork -> line(c) {
            // 音叉
            moveTo(8.5f, 3f); lineTo(8.5f, 10.5f)
            arcTo(Rect(Offset(12f, 10.5f), 3.5f), 180f, -180f, false)
            lineTo(15.5f, 3f)
            moveTo(12f, 14f); lineTo(12f, 21f)
        }
        Ic.Bars -> line(c) {
            moveTo(4f, 10f); lineTo(4f, 14f)
            moveTo(8f, 7f); lineTo(8f, 17f)
            moveTo(12f, 3.5f); lineTo(12f, 20.5f)
            moveTo(16f, 8f); lineTo(16f, 16f)
            moveTo(20f, 10.5f); lineTo(20f, 13.5f)
        }
        Ic.UnitCircle -> {
            line(c) { circle(12f, 12f, 8.2f) }
            line(c, 1.2f) {
                moveTo(2f, 12f); lineTo(22f, 12f)
                moveTo(12f, 2f); lineTo(12f, 22f)
            }
            line(c) { moveTo(12f, 12f); lineTo(17.8f, 6.2f); lineTo(17.8f, 12f) }
            dot(c, 17.8f, 6.2f, 1.7f)
        }
        Ic.Mic -> line(c) {
            rrect(9f, 3f, 15f, 14f, 3f)
            moveTo(5.8f, 11f)
            arcTo(Rect(Offset(12f, 11f), 6.2f), 180f, -180f, false)
            moveTo(12f, 17.2f); lineTo(12f, 21f)
        }
        Ic.Pin -> line(c) {
            moveTo(12f, 21f)
            cubicTo(7f, 15.8f, 5f, 12.8f, 5f, 9.8f)
            cubicTo(5f, 6f, 8.1f, 3f, 12f, 3f)
            cubicTo(15.9f, 3f, 19f, 6f, 19f, 9.8f)
            cubicTo(19f, 12.8f, 17f, 15.8f, 12f, 21f)
            close()
            circle(12f, 9.8f, 2.4f)
        }
    }
}
