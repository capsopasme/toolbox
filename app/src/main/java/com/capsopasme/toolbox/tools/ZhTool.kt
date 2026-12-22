package com.capsopasme.toolbox.tools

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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.core.ZhRegion
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.data.ZhEngine
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.data.readClipboard
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppField
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.Toggle
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val MAX_INPUT = 50_000
private const val MAX_SHOWN = 5_000

@Composable
fun ZhTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()

    var mode by rememberIntPref("zh_mode", 0)       // 0 简→繁，1 繁→简
    var regionIndex by rememberIntPref("zh_region", 0)
    var vocab by rememberBoolPref("zh_vocab", false)
    val region = ZhRegion.entries.getOrElse(regionIndex) { ZhRegion.Taiwan }
    val hasVocab = region != ZhRegion.OpenCc
    var input by rememberSaveable { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }

    // 输入停顿 120ms 后在后台线程转换；新的输入会取消上一次未完成的转换。
    LaunchedEffect(input, mode, region, vocab) {
        if (input.isEmpty()) {
            output = ""
            failed = false
            return@LaunchedEffect
        }
        delay(120)
        val r = withContext(Dispatchers.Default) {
            runCatching {
                val z = ZhEngine.get(ctx)
                if (mode == 0) z.toTraditional(input, region, vocab) else z.toSimplified(input, region, vocab)
            }
        }
        failed = r.isFailure
        output = r.getOrDefault("")
    }

    // 词典约 1 MB，离开页面就不留在内存里
    DisposableEffect(Unit) { onDispose { ZhEngine.release() } }

    ToolScaffold("简繁转换", onBack) {
        Spacer(Modifier.height(4.dp))
        Segmented(listOf("简体 → 繁体", "繁体 → 简体"), mode, { mode = it; haptics.tick() })
        Spacer(Modifier.height(10.dp))
        Segmented(ZhRegion.entries.map { it.label }, region.ordinal, { regionIndex = it; haptics.tick() })
        Spacer(Modifier.height(14.dp))
        if (hasVocab) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    AppText("转换地区用词", style = T.body)
                    AppText(
                        when (region) {
                            ZhRegion.HongKong -> if (mode == 0) "如 鼠标→滑鼠、摩托车→電單車" else "如 滑鼠→鼠标、電單車→摩托车"
                            else -> if (mode == 0) "如 软件→軟體、内存→記憶體" else "如 軟體→软件、記憶體→内存"
                        },
                        style = T.caption,
                        color = pal.textSecondary,
                    )
                }
                Toggle(vocab, { vocab = it; haptics.tick() })
            }
        } else {
            AppText("OpenCC 自己的字形标准，会用“爲、裏、牀”等字，适合学术整理。", style = T.caption, color = pal.textSecondary)
        }

        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("粘贴", {
                val t = readClipboard(ctx)
                if (t.isNullOrEmpty()) toast("剪贴板里没有文字") else { input = t.take(MAX_INPUT); haptics.click() }
            }, icon = Ic.Paste)
            Pill("清空", { input = ""; haptics.click() }, icon = Ic.Trash, enabled = input.isNotEmpty())
        }
        Spacer(Modifier.height(10.dp))
        AppField(
            input,
            { input = it.take(MAX_INPUT) },
            Modifier.fillMaxWidth(),
            placeholder = "输入或粘贴要转换的文字",
            minLines = 5,
            maxLines = 12,
        )

        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp)) {
            AppText(if (mode == 0) "繁体结果" else "简体结果", Modifier.weight(1f), T.section, pal.textSecondary)
            // 按码点数：扩展区汉字和表情在 Java 里占两个 char，不能直接用 length
            if (output.isNotEmpty()) AppText("${output.codePointCount(0, output.length)} 字", style = T.caption, color = pal.textTertiary)
        }
        AppCard(Modifier.animateContentSize(tween(200)), padding = 16.dp) {
            when {
                failed -> AppText("转换引擎初始化失败", style = T.body, color = pal.danger)
                output.isEmpty() -> AppText("结果会显示在这里", style = T.body, color = pal.textTertiary)
                else -> AppText(output.take(MAX_SHOWN) + if (output.length > MAX_SHOWN) "\n…（仅显示前 $MAX_SHOWN 字，复制可得到完整内容）" else "", style = T.body)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FlatButton("互换", {
                if (output.isNotEmpty()) {
                    input = output.take(MAX_INPUT)
                    mode = 1 - mode
                    haptics.click()
                }
            }, Modifier.weight(1f), primary = false, icon = Ic.Swap, enabled = output.isNotEmpty())
            FlatButton("复制结果", {
                if (copyToClipboard(ctx, output)) {
                    haptics.confirm()
                    toast("已复制")
                } else {
                    haptics.reject()
                    toast("内容过长，复制失败")
                }
            }, Modifier.weight(1f), icon = Ic.Copy, enabled = output.isNotEmpty())
        }
    }
}
