package com.capsopasme.toolbox.tools

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.data.rememberStringPref
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.Rng
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppField
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.Toggle
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import java.math.BigDecimal
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MAX_SHOWN_CHARS = 3000

@Composable
fun RandomTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    var mode by rememberIntPref("rnd_mode", 0)            // 0 整数，1 小数
    var minText by rememberStringPref("rnd_min", "1")
    var maxText by rememberStringPref("rnd_max", "100")
    var countText by rememberStringPref("rnd_count", "1")
    var digitsText by rememberStringPref("rnd_digits", "2")
    var unique by rememberBoolPref("rnd_unique", false)
    var sorted by rememberBoolPref("rnd_sorted", false)

    var shownList by remember { mutableStateOf<List<String>>(emptyList()) }
    var spinning by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    /** 校验输入并生成“生成器”；有问题返回错误文字。 */
    fun plan(): Pair<(() -> List<String>)?, String?> {
        val count = countText.trim().toIntOrNull()
        if (count == null || count !in 1..Rng.MAX_COUNT) return null to "数量需要在 1 到 ${Rng.MAX_COUNT} 之间"
        if (mode == 0) {
            val lo = minText.trim().toLongOrNull()
            val hi = maxText.trim().toLongOrNull()
            if (lo == null || hi == null) return null to "最小值和最大值都要填整数"
            if (kotlin.math.abs(lo) > Rng.LIMIT || kotlin.math.abs(hi) > Rng.LIMIT) return null to "数值范围限制在 ±10¹⁵ 以内"
            if (lo > hi) return null to "最小值不能大于最大值"
            if (unique && count.toLong() > hi - lo + 1) return null to "范围内只有 ${hi - lo + 1} 个整数，不够取 $count 个不重复的"
            val gen: () -> List<String> = { Rng.integers(lo, hi, count, unique, sorted).map { it.toString() } }
            return gen to null
        } else {
            // 用十进制精确值算：0.1 就是 0.1，边界不会因二进制误差多出或少掉一个格点
            val lo = Fmt.normalize(minText)?.toBigDecimalOrNull()
            val hi = Fmt.normalize(maxText)?.toBigDecimalOrNull()
            val digits = digitsText.trim().toIntOrNull()
            if (lo == null || hi == null) return null to "最小值和最大值都要填数字"
            val limit = BigDecimal.valueOf(Rng.LIMIT)
            if (lo.abs() > limit || hi.abs() > limit) return null to "数值范围限制在 ±10¹⁵ 以内"
            if (lo > hi) return null to "最小值不能大于最大值"
            if (digits == null || digits !in 0..10) return null to "小数位数需要在 0 到 10 之间"
            val grid = Rng.grid(lo, hi, digits)
            if (grid.first > grid.second) return null to "范围内没有 $digits 位小数的数，增加小数位数再试"
            val gen: () -> List<String> = { Rng.decimals(lo, hi, digits, count, sorted).map { it.toPlainString() } }
            return gen to null
        }
    }

    fun generate() {
        if (spinning) return
        val (p, err) = plan()
        error = err
        if (p == null) { haptics.reject(); return }
        val single = countText.trim().toIntOrNull() == 1
        spinning = true
        job = scope.launch {
            if (single) {
                // 单个数字：快速滚动几帧再落定，增加仪式感；批量结果直接给出
                haptics.tick()
                repeat(7) { i ->
                    shownList = p()
                    if (i == 3) haptics.tick()
                    delay(55)
                }
            }
            shownList = p()
            haptics.confirm()
            spinning = false
        }
    }

    ToolScaffold("随机数生成", onBack) {
        Spacer(Modifier.height(4.dp))
        Segmented(listOf("整数", "小数"), mode, {
            // 滚动动画还没放完就切换：先停掉，免得旧模式的结果又冒出来
            job?.cancel()
            spinning = false
            mode = it
            error = null
            shownList = emptyList()
            haptics.tick()
        })
        Spacer(Modifier.height(16.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppField(
                minText, { minText = it.take(24); error = null }, Modifier.weight(1f),
                label = "最小值", singleLine = true,
                keyboardType = if (mode == 0) KeyboardType.Number else KeyboardType.Decimal,
            )
            AppField(
                maxText, { maxText = it.take(24); error = null }, Modifier.weight(1f),
                label = "最大值", singleLine = true,
                keyboardType = if (mode == 0) KeyboardType.Number else KeyboardType.Decimal,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppField(
                countText, { countText = it.filter(Char::isDigit).take(4); error = null }, Modifier.weight(1f),
                label = "数量（1–${Rng.MAX_COUNT}）", singleLine = true, keyboardType = KeyboardType.Number,
            )
            AnimatedVisibility(mode == 1, Modifier.weight(1f)) {
                AppField(
                    digitsText, { digitsText = it.filter(Char::isDigit).take(2); error = null }, Modifier.fillMaxWidth(),
                    label = "小数位数", singleLine = true, keyboardType = KeyboardType.Number,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        AnimatedVisibility(mode == 0) {
            Column {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppText("不重复", Modifier.weight(1f), T.body)
                    Toggle(unique, { unique = it; error = null; haptics.tick() })
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AppText("从小到大排序", Modifier.weight(1f), T.body)
            Toggle(sorted, { sorted = it; haptics.tick() })
        }

        Spacer(Modifier.height(12.dp))
        FlatButton("生成", { generate() }, Modifier.fillMaxWidth(), icon = Ic.Shuffle, enabled = !spinning)

        Column(Modifier.animateContentSize(tween(220))) {
            if (error != null) {
                Spacer(Modifier.height(14.dp))
                AppText(error!!, style = T.body, color = pal.danger)
            }
            if (shownList.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                if (shownList.size == 1) {
                    // 滚动时数字略微收紧，落定瞬间弹回来，像骰子落桌
                    val pop by androidx.compose.animation.core.animateFloatAsState(
                        if (spinning) 0.94f else 1f,
                        androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 380f),
                        label = "randomPop",
                    )
                    AppText(
                        shownList[0],
                        Modifier.fillMaxWidth().graphicsLayer { scaleX = pop; scaleY = pop },
                        T.bigNumber,
                        if (spinning) pal.textSecondary else pal.text,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    val joined = shownList.joinToString("  ")
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp)) {
                        AppText("结果", Modifier.weight(1f), T.section, pal.textSecondary)
                        AppText("共 ${shownList.size} 个", style = T.caption, color = pal.textTertiary)
                    }
                    AppCard(padding = 16.dp) {
                        AppText(
                            // 太长时在完整的数字处截断（半个数字会被当成结果），“…”用不换行空格黏在后面
                            if (joined.length <= MAX_SHOWN_CHARS) {
                                joined
                            } else {
                                joined.take(MAX_SHOWN_CHARS + 1).substringBeforeLast("  ") + "\u00A0…"
                            },
                            style = T.mono,
                        )
                    }
                }
                if (!spinning) {
                    Spacer(Modifier.height(14.dp))
                    FlatButton("复制", {
                        val ok = copyToClipboard(ctx, shownList.joinToString("\n"))
                        haptics.click()
                        toast(if (ok) "已复制" else "复制失败")
                    }, Modifier.fillMaxWidth(), primary = false, icon = Ic.Copy)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        AppText("使用系统安全随机源（SecureRandom），整数采用拒绝采样，范围内每个值概率严格相等。", style = T.caption, color = pal.textTertiary)
        Spacer(Modifier.height(12.dp))
    }
}
