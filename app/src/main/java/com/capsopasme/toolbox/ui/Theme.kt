package com.capsopasme.toolbox.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 设计语言「仪器」：暖纸色底 + 墨色文字 + 每个分类一支饱和的主色。
 * 全部扁平，没有阴影和渐变；层次靠色块、发丝线和留白。深色模式是 AMOLED 近纯黑。
 */
enum class Hue { Coral, Cobalt, Amber, Violet, Teal }

@Immutable
class Palette(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val hairline: Color,
    val accent: Color,
    val onAccent: Color,
    val success: Color,
    val danger: Color,
    val scrim: Color,
    /** 主色的底色：首页色块、进入工具页时展开的那一层颜色。 */
    val tint: Color = surfaceAlt,
) {
    /** 换一支分类主色；其余颜色保持不变。 */
    fun withHue(h: Hue): Palette {
        val (a, on, t) = hueColors(h, dark)
        return Palette(
            dark = dark,
            bg = bg,
            surface = surface,
            surfaceAlt = surfaceAlt,
            text = text,
            textSecondary = textSecondary,
            textTertiary = textTertiary,
            hairline = hairline,
            accent = a,
            onAccent = on,
            success = success,
            danger = danger,
            scrim = scrim,
            tint = t,
        )
    }
}

private fun hueColors(h: Hue, dark: Boolean): Triple<Color, Color, Color> = if (dark) {
    when (h) {
        Hue.Coral -> Triple(Color(0xFFFF7E5F), Color(0xFF1A0A05), Color(0xFF1D110D))
        Hue.Cobalt -> Triple(Color(0xFF8CA2FF), Color(0xFF060A1F), Color(0xFF0F1427))
        Hue.Amber -> Triple(Color(0xFFFFBE55), Color(0xFF1A1002), Color(0xFF1C1508))
        Hue.Violet -> Triple(Color(0xFFB79BFF), Color(0xFF120722), Color(0xFF171027))
        Hue.Teal -> Triple(Color(0xFF4FDCCF), Color(0xFF02120F), Color(0xFF0A1A19))
    }
} else {
    when (h) {
        Hue.Coral -> Triple(Color(0xFFE2492B), Color(0xFFFFFFFF), Color(0xFFFBE3DB))
        Hue.Cobalt -> Triple(Color(0xFF2F5BFF), Color(0xFFFFFFFF), Color(0xFFE1E7FF))
        Hue.Amber -> Triple(Color(0xFFA56200), Color(0xFFFFFFFF), Color(0xFFFBEBCB))
        Hue.Violet -> Triple(Color(0xFF7A47F5), Color(0xFFFFFFFF), Color(0xFFEAE2FF))
        Hue.Teal -> Triple(Color(0xFF0B8A82), Color(0xFFFFFFFF), Color(0xFFD5EFEC))
    }
}

val LightPalette = Palette(
    dark = false,
    bg = Color(0xFFF3F1EC),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFE9E6DF),
    text = Color(0xFF16150F),
    textSecondary = Color(0xFF6B675D),
    textTertiary = Color(0xFFA39E92),
    hairline = Color(0x14000000),
    accent = Color(0xFFE2492B),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF1FA463),
    danger = Color(0xFFE5484D),
    scrim = Color(0x66000000),
    tint = Color(0xFFFBE3DB),
)

// 深色用接近纯黑的底色：小米 13 是 AMOLED 屏，更省电。
val DarkPalette = Palette(
    dark = true,
    bg = Color(0xFF050506),
    surface = Color(0xFF101114),
    surfaceAlt = Color(0xFF1A1C20),
    text = Color(0xFFF1F0EC),
    textSecondary = Color(0xFF8E8B84),
    textTertiary = Color(0xFF55534E),
    hairline = Color(0x1AFFFFFF),
    accent = Color(0xFFFF7E5F),
    onAccent = Color(0xFF1A0A05),
    success = Color(0xFF3DD68C),
    danger = Color(0xFFFF6369),
    scrim = Color(0x99000000),
    tint = Color(0xFF1D110D),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

@Composable
fun ToolboxTheme(content: @Composable () -> Unit) {
    val pal = if (isSystemInDarkTheme()) DarkPalette else LightPalette
    CompositionLocalProvider(LocalPalette provides pal, content = content)
}

/** 强调减速：进入。起步快、落点柔，像被轻轻托住。 */
val EaseEmphasized = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

/** 强调加速：退出。先蓄力再离开。 */
val EaseEmphasizedIn = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

/** 字体样式。不指定字体，沿用系统字体（你的字体模块会直接生效）。 */
object T {
    val hero = TextStyle(fontSize = 48.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.2).sp)
    val pageTitle = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
    val display = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
    val heading = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val tileTitle = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val title = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 22.sp)
    val label = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    val section = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.2.sp)
    /** 仪器铭牌式的小标签：等宽、字距拉开。 */
    val eyebrow = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Monospace, letterSpacing = 1.4.sp)
    val mono = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontFamily = FontFamily.Monospace)
    val bigNumber = TextStyle(fontSize = 52.sp, lineHeight = 58.sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum", letterSpacing = (-1).sp)
    val midNumber = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum")
    val numberSmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
}
