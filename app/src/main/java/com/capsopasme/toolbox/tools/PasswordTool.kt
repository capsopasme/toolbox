package com.capsopasme.toolbox.tools

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.core.Password
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppSlider
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.Toggle
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlin.math.roundToInt

@Composable
fun PasswordTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()

    // 只记住“选项”，生成出来的密码只在内存里，离开页面就丢掉
    var length by rememberIntPref("pwd_length", 16)
    var lower by rememberBoolPref("pwd_lower", true)
    var upper by rememberBoolPref("pwd_upper", true)
    var digits by rememberBoolPref("pwd_digits", true)
    var symbols by rememberBoolPref("pwd_symbols", true)
    var clear by rememberBoolPref("pwd_clear", false)

    val options = Password.Options(
        length.coerceIn(Password.MIN_LENGTH, Password.MAX_LENGTH), lower, upper, digits, symbols, clear,
    )
    var round by remember { mutableStateOf(0) }
    val password = remember(options, round) { if (Password.isValid(options)) Password.generate(options) else "" }
    val bits = remember(options) { Password.entropyBits(options) }

    val meterColor by animateColorAsState(
        if (bits < 60) pal.danger else if (bits < 80) pal.accent else pal.success,
        tween(200),
        label = "pwdColor",
    )
    val meter by animateFloatAsState((bits / 128.0).toFloat().coerceIn(0f, 1f), tween(200), label = "pwdMeter")

    /** 至少保留一类字符。 */
    fun flip(current: Boolean, set: (Boolean) -> Unit) {
        if (current && listOf(lower, upper, digits, symbols).count { it } <= 1) {
            haptics.reject()
            toast("至少保留一类字符")
        } else {
            set(!current)
            haptics.tick()
        }
    }

    ToolScaffold("密码生成", onBack) {
        AppCard(padding = 18.dp) {
            AppText(
                password,
                Modifier.fillMaxWidth(),
                T.heading.copy(fontFamily = FontFamily.Monospace, fontSize = 22.sp, lineHeight = 32.sp),
            )
            Spacer(Modifier.height(14.dp))
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val y = size.height / 2
                drawLine(pal.surfaceAlt, Offset(0f, y), Offset(size.width, y), size.height, cap = StrokeCap.Round)
                drawLine(meterColor, Offset(0f, y), Offset(size.width * meter, y), size.height, cap = StrokeCap.Round)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppText("强度：${Password.strengthLabel(bits)}", Modifier.weight(1f), T.label, meterColor)
                AppText("约 ${bits.roundToInt()} 位熵", style = T.numberSmall, color = pal.textSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FlatButton("换一个", { round++; haptics.tick() }, Modifier.weight(1f), primary = false, icon = Ic.Shuffle)
            FlatButton(
                "复制",
                {
                    if (copyToClipboard(ctx, password, sensitive = true)) {
                        haptics.confirm()
                        toast("已复制")
                    } else {
                        haptics.reject()
                        toast("复制失败")
                    }
                },
                Modifier.weight(1f),
                icon = Ic.Copy,
            )
        }

        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AppText("长度", Modifier.weight(1f), T.section, pal.textSecondary)
            IconBtn(Ic.Minus, { if (length > Password.MIN_LENGTH) { length--; haptics.tick() } }, size = 40.dp, iconSize = 20.dp)
            AppText("${options.length}", Modifier.padding(horizontal = 8.dp), T.heading.copy(fontFeatureSettings = "tnum"))
            IconBtn(Ic.Plus, { if (length < Password.MAX_LENGTH) { length++; haptics.tick() } }, size = 40.dp, iconSize = 20.dp)
        }
        AppSlider(
            options.length.toFloat(),
            { length = it.roundToInt() },
            Password.MIN_LENGTH.toFloat()..Password.MAX_LENGTH.toFloat(),
        )

        Spacer(Modifier.height(8.dp))
        Option("小写字母 a–z", lower) { flip(lower) { lower = it } }
        Option("大写字母 A–Z", upper) { flip(upper) { upper = it } }
        Option("数字 0–9", digits) { flip(digits) { digits = it } }
        Option("符号 !@#$…", symbols) { flip(symbols) { symbols = it } }
        Option("排除易混字符 I l 1 O 0 o", clear) { clear = !clear; haptics.tick() }

        Spacer(Modifier.height(12.dp))
        AppText(
            "在本机用系统安全随机源生成，每类勾选的字符至少出现一次。不保存、不联网；复制时标记为敏感内容。",
            style = T.caption,
            color = pal.textTertiary,
        )
    }
}

@Composable
private fun Option(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        AppText(label, Modifier.weight(1f), T.body)
        Toggle(checked, { onToggle() })
    }
}
