package com.capsopasme.toolbox.tools

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.data.rememberStringPref
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.UnitDef
import com.capsopasme.toolbox.core.Units
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppField
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.BottomSheet
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.pressable
import com.capsopasme.toolbox.ui.rememberHaptics

@Composable
fun UnitTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()

    val cats = Units.categories
    var catIdx by rememberIntPref("unit_cat", 0)
    val cat = cats[catIdx.coerceIn(0, cats.lastIndex)]
    var fromId by rememberStringPref("unit_from_${cat.id}", cat.defaultFrom)
    var toId by rememberStringPref("unit_to_${cat.id}", cat.defaultTo)
    var input by rememberSaveable { mutableStateOf("1") }
    var open by remember { mutableStateOf(false) }
    var which by remember { mutableIntStateOf(1) }       // 1 选源单位，2 选目标单位（关闭动画期间保持不变）

    val from = cat.unit(fromId)
    val to = cat.unit(toId)
    val value = Fmt.parse(input)
    val result: Double? = value?.let { Units.convert(it, from, to) }

    Box(Modifier.fillMaxSize()) {
    ToolScaffold("单位换算", onBack) {
        // 类别：横向滚动
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for ((i, c) in cats.withIndex()) {
                Pill(c.name, {
                    if (i != catIdx) {
                        catIdx = i
                        haptics.tick()
                    }
                }, selected = i == catIdx)
            }
        }
        Spacer(Modifier.height(18.dp))

        AppCard(padding = 16.dp) {
            AppField(
                input,
                { input = it.take(40) },
                Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.Decimal,
                singleLine = true,
                placeholder = "输入数值",
                trailing = { UnitButton(from) { which = 1; open = true; haptics.click() } },
            )
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.Center) {
            IconBtn(Ic.Swap, {
                val t = fromId; fromId = toId; toId = t
                haptics.click()
            }, tint = pal.accent, background = pal.surfaceAlt)
        }
        AppCard(
            Modifier.pressable(enabled = result != null) {
                copyToClipboard(ctx, Fmt.number(result ?: 0.0))
                haptics.click()
                toast("已复制结果")
            },
            padding = 16.dp,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    AppText(
                        if (result == null) "—" else Fmt.number(result),
                        style = T.midNumber,
                        color = if (result == null) pal.textTertiary else pal.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                UnitButton(to) { which = 2; open = true; haptics.click() }
            }
            AppText("点按卡片复制结果", Modifier.padding(top = 4.dp), T.caption, pal.textTertiary)
        }

        // 全部换算
        if (result != null && value != null) {
            Spacer(Modifier.height(22.dp))
            AppText("换算为${cat.name}的全部单位", Modifier.padding(start = 4.dp, bottom = 8.dp), T.section, pal.textSecondary)
            Column(Modifier.animateContentSize(tween(200))) {
                AppCard(padding = 4.dp) {
                    val others = cat.units.filter { it.id != from.id }
                    for ((i, u) in others.withIndex()) {
                        val v = Units.convert(value, from, u)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .pressable(pressedScale = 0.985f) {
                                    toId = u.id
                                    haptics.tick()
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppText(u.name, Modifier.weight(1f), T.body, if (u.id == to.id) pal.accent else pal.text)
                            AppText(Fmt.number(v, 8), style = T.numberSmall, color = pal.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).width(150.dp))
                            AppText(u.symbol, Modifier.width(52.dp).padding(start = 8.dp), T.numberSmall, pal.textTertiary)
                        }
                        if (i < others.size - 1) Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(pal.hairline))
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    BottomSheet(visible = open, onDismiss = { open = false }) {
        val picking = if (which == 2) toId else fromId
        AppText(if (which == 2) "换算到" else "从", Modifier.padding(bottom = 8.dp), T.section, pal.textSecondary)
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            for (u in cat.units) {
                val selected = u.id == picking
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .pressable(pressedScale = 0.98f) {
                            if (which == 2) toId = u.id else fromId = u.id
                            haptics.tick()
                            open = false
                        }
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppText(u.name, Modifier.weight(1f), T.body, if (selected) pal.accent else pal.text)
                    AppText(u.symbol, style = T.numberSmall, color = pal.textSecondary)
                    if (selected) {
                        Spacer(Modifier.width(10.dp))
                        AppIcon(Ic.Check, pal.accent, size = 20.dp)
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun UnitButton(u: UnitDef, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(pal.surfaceAlt)
            .pressable(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppText(u.symbol, style = T.label, color = pal.accent)
    }
}
