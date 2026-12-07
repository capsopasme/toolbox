package com.capsopasme.toolbox.ui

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
)

val LightPalette = Palette(
    dark = false,
    bg = Color(0xFFF5F6F8),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFECEEF2),
    text = Color(0xFF14161A),
    textSecondary = Color(0xFF6A7080),
    textTertiary = Color(0xFFA3A8B5),
    hairline = Color(0x14000000),
    accent = Color(0xFF2F6BFF),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF1FA463),
    danger = Color(0xFFE5484D),
    scrim = Color(0x66000000),
)

// 深色用接近纯黑的底色：小米 13 是 AMOLED 屏，更省电。
val DarkPalette = Palette(
    dark = true,
    bg = Color(0xFF0B0C0F),
    surface = Color(0xFF16181D),
    surfaceAlt = Color(0xFF21242B),
    text = Color(0xFFECEEF2),
    textSecondary = Color(0xFF8D93A1),
    textTertiary = Color(0xFF575C69),
    hairline = Color(0x1AFFFFFF),
    accent = Color(0xFF6C9BFF),
    onAccent = Color(0xFF0B0C0F),
    success = Color(0xFF3DD68C),
    danger = Color(0xFFFF6369),
    scrim = Color(0x99000000),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

@Composable
fun ToolboxTheme(content: @Composable () -> Unit) {
    val pal = if (isSystemInDarkTheme()) DarkPalette else LightPalette
    CompositionLocalProvider(LocalPalette provides pal, content = content)
}

/** 字体样式。不指定字体，沿用系统字体（你的字体模块会直接生效）。 */
object T {
    val display = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
    val heading = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val title = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 22.sp)
    val label = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    val section = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.2.sp)
    val mono = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontFamily = FontFamily.Monospace)
    val bigNumber = TextStyle(fontSize = 52.sp, lineHeight = 58.sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum", letterSpacing = (-1).sp)
    val midNumber = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Light, fontFeatureSettings = "tnum")
    val numberSmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
}
