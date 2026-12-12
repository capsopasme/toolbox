package com.capsopasme.toolbox.tools

import android.content.Context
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.core.EpochUnit
import com.capsopasme.toolbox.core.Timestamps
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.data.readClipboard
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppField
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberResumed
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
fun TimeTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()
    val resumed = rememberResumed()

    var unitPref by rememberIntPref("time_unit", 0)     // 0 自动，1.. 对应 EpochUnit
    var zonePref by rememberIntPref("time_zone", 0)     // 0 本地，1 UTC
    var epochText by rememberSaveable { mutableStateOf("") }
    var dateText by rememberSaveable { mutableStateOf("") }

    // 回到前台时重新读一次系统时区
    val zone = remember(resumed) { ZoneId.systemDefault() }

    // 当前时间：只在界面可见时每秒走一次
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(resumed) {
        while (resumed) {
            now = Instant.now()
            delay(1000L - now.nano / 1_000_000L)
        }
    }

    fun copy(value: String) {
        if (copyToClipboard(ctx, value)) {
            haptics.click()
            toast("已复制")
        } else {
            haptics.reject()
            toast("复制失败")
        }
    }

    ToolScaffold("时间戳", onBack) {
        AppText("当前时间戳", Modifier.padding(start = 4.dp, bottom = 8.dp), T.section, pal.textSecondary)
        AppCard(padding = 6.dp) {
            // 毫秒值在点复制的那一刻取，屏幕上只按秒走
            CopyRow("秒", now.epochSecond.toString()) { copy(Instant.now().epochSecond.toString()) }
            CopyRow("毫秒", "${now.epochSecond}···") { copy(Instant.now().toEpochMilli().toString()) }
            CopyRow(
                "本地 ${Timestamps.offsetLabel(now, zone)}",
                Timestamps.format(Instant.ofEpochSecond(now.epochSecond), zone),
            ) { copy(Timestamps.format(Instant.ofEpochSecond(Instant.now().epochSecond), zone)) }
        }

        Spacer(Modifier.height(22.dp))
        AppText("时间戳 → 时间", Modifier.padding(start = 4.dp, bottom = 8.dp), T.section, pal.textSecondary)
        AppField(
            epochText,
            { epochText = it.take(32) },
            Modifier.fillMaxWidth(),
            placeholder = "例如 1700000000",
            singleLine = true,
            keyboardType = KeyboardType.Number,
            mono = true,
            trailing = { PasteOrClear(ctx, epochText) { epochText = it.take(32) } },
        )
        Spacer(Modifier.height(10.dp))
        Segmented(listOf("自动") + EpochUnit.entries.map { it.label }, unitPref.coerceIn(0, 4), { unitPref = it; haptics.tick() })

        Column(Modifier.animateContentSize(tween(220))) {
            if (epochText.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                val value = Timestamps.parseEpoch(epochText)
                val unit = if (unitPref == 0) value?.let { Timestamps.detect(it) } else EpochUnit.entries.getOrNull(unitPref - 1)
                val instant = if (value != null && unit != null) Timestamps.toInstant(value, unit) else null
                if (instant == null) {
                    AppText(
                        if (value == null) "请输入数字时间戳" else "超出可表示的范围（公元 1–9999 年）",
                        style = T.body,
                        color = pal.danger,
                    )
                } else {
                    AppCard(padding = 6.dp) {
                        val local = Timestamps.format(instant, zone)
                        val utc = Timestamps.format(instant, ZoneOffset.UTC)
                        val iso = Timestamps.iso8601(instant, zone)
                        CopyRow("本地 ${Timestamps.offsetLabel(instant, zone)}", local) { copy(local) }
                        CopyRow("UTC", utc) { copy(utc) }
                        CopyRow("ISO 8601", iso) { copy(iso) }
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            AppText(
                                "${Timestamps.weekday(instant, zone)} · ${Timestamps.relative(instant, now)}",
                                style = T.label,
                            )
                            AppText(Timestamps.dayInfo(instant, zone), style = T.caption, color = pal.textSecondary)
                            if (unitPref == 0) {
                                AppText("按“${unit!!.label}”识别", style = T.caption, color = pal.textSecondary)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppText("时间 → 时间戳", Modifier.weight(1f), T.section, pal.textSecondary)
            Pill("填入现在", {
                val zoneForInput = if (zonePref == 1) ZoneOffset.UTC else zone
                dateText = Timestamps.format(Instant.ofEpochSecond(Instant.now().epochSecond), zoneForInput)
                haptics.tick()
            })
        }
        AppField(
            dateText,
            { dateText = it.take(48) },
            Modifier.fillMaxWidth(),
            placeholder = "例如 2026-01-02 15:04:05",
            singleLine = true,
            mono = true,
            trailing = { PasteOrClear(ctx, dateText) { dateText = it.take(48) } },
        )
        Spacer(Modifier.height(10.dp))
        Segmented(listOf("按本地时间", "按 UTC"), zonePref.coerceIn(0, 1), { zonePref = it; haptics.tick() })

        Column(Modifier.animateContentSize(tween(220))) {
            if (dateText.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                val instant = Timestamps.parseDateTime(dateText, if (zonePref == 1) ZoneOffset.UTC else zone)
                if (instant == null) {
                    AppText("认不出这个时间。写成 年-月-日 时:分:秒，时分秒可省略", style = T.body, color = pal.danger)
                } else {
                    AppCard(padding = 6.dp) {
                        for (u in listOf(EpochUnit.Seconds, EpochUnit.Millis)) {
                            val v = Timestamps.toEpoch(instant, u)
                            CopyRow(u.label, v) { copy(v) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        AppText("文本里自带时区（如 Z、+08:00）时以它为准。", style = T.caption, color = pal.textTertiary)
    }
}

@Composable
private fun CopyRow(label: String, value: String, onCopy: () -> Unit) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            AppText(label, style = T.caption, color = pal.textSecondary)
            Spacer(Modifier.height(2.dp))
            AppText(value, style = T.mono)
        }
        IconBtn(Ic.Copy, onCopy, tint = pal.textSecondary, size = 40.dp, iconSize = 20.dp)
    }
}

@Composable
private fun PasteOrClear(ctx: Context, current: String, set: (String) -> Unit) {
    val pal = LocalPalette.current
    Row(horizontalArrangement = Arrangement.End) {
        IconBtn(
            if (current.isEmpty()) Ic.Paste else Ic.Close,
            { set(if (current.isEmpty()) readClipboard(ctx)?.trim().orEmpty() else "") },
            tint = pal.textSecondary,
            size = 28.dp,
            iconSize = 18.dp,
        )
    }
}
