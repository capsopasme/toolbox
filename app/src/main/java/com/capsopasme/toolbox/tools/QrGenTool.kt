package com.capsopasme.toolbox.tools

import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.core.QrBits
import com.capsopasme.toolbox.core.QrEncoder
import com.capsopasme.toolbox.core.WifiPayload
import com.capsopasme.toolbox.data.renderQrBitmap
import com.capsopasme.toolbox.data.saveBitmapToGallery
import com.capsopasme.toolbox.data.shareBitmap
import com.capsopasme.toolbox.ui.AppField
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.Toggle
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_CHARS = 2000

@Composable
fun QrGenTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    var mode by rememberIntPref("qr_mode", 0)
    var text by rememberSaveable { mutableStateOf("") }
    var link by rememberSaveable { mutableStateOf("") }
    var ssid by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }        // 密码不进 saved instance state
    var security by rememberIntPref("qr_security", 0)
    var hidden by rememberBoolPref("qr_hidden", false)
    var level by rememberIntPref("qr_level", 1)

    val payload: String = when (mode) {
        0 -> text
        1 -> link.trim().let { if (it.isEmpty() || it.contains("://")) it else "https://$it" }
        else -> if (ssid.isEmpty()) "" else WifiPayload.build(ssid, pass, security, hidden)
    }

    // 编码很快（毫秒级），直接在组合里算并缓存；过长内容给出提示而不是崩溃。
    val result: Result<QrBits>? = remember(payload, level) {
        when {
            payload.isEmpty() -> null
            payload.length > MAX_CHARS -> Result.failure(IllegalArgumentException("too long"))
            else -> runCatching { QrEncoder.encode(payload, level) }
        }
    }
    val bits = result?.getOrNull()

    ToolScaffold("二维码生成", onBack) {
        Spacer(Modifier.height(4.dp))
        // 二维码卡片：始终白底黑码（深色模式下也保证可被扫描）
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = 320.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(bits, animationSpec = tween(220), label = "qr") { b ->
                if (b != null) {
                    QrCanvas(b, Modifier.fillMaxWidth().aspectRatio(1f))
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AppIcon(Ic.Qr, Color(0xFFC3C7D1), size = 56.dp)
                        Spacer(Modifier.height(10.dp))
                        AppText(
                            if (result != null) "内容太长，请缩短" else "输入内容后自动生成",
                            style = T.caption,
                            color = if (result != null) pal.danger else Color(0xFF9AA0AE),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Segmented(listOf("文本", "链接", "Wi‑Fi"), mode, { mode = it; haptics.tick() })
        Spacer(Modifier.height(12.dp))

        Column(Modifier.animateContentSize(tween(220))) {
            when (mode) {
                0 -> AppField(text, { text = it.take(MAX_CHARS + 200) }, Modifier.fillMaxWidth(), placeholder = "任意文字", minLines = 3, maxLines = 8)
                1 -> AppField(link, { link = it }, Modifier.fillMaxWidth(), placeholder = "example.com", singleLine = true, keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, imeAction = ImeAction.Done)
                else -> {
                    AppField(ssid, { ssid = it }, Modifier.fillMaxWidth(), label = "网络名称", placeholder = "SSID", singleLine = true)
                    Spacer(Modifier.height(10.dp))
                    Segmented(listOf("WPA/WPA2/WPA3", "WEP", "无密码"), security, { security = it; haptics.tick() })
                    AnimatedVisibility(security != 2) {
                        Column {
                            Spacer(Modifier.height(10.dp))
                            AppField(pass, { pass = it }, Modifier.fillMaxWidth(), label = "密码", placeholder = "Wi‑Fi 密码", singleLine = true)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        AppText("隐藏网络", Modifier.weight(1f), T.body)
                        Toggle(hidden, { hidden = it; haptics.tick() })
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        AppText("容错等级", Modifier.padding(start = 4.dp, bottom = 8.dp), T.section, pal.textSecondary)
        Segmented(listOf("L 7%", "M 15%", "Q 25%", "H 30%"), level, { level = it; haptics.tick() })

        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FlatButton("保存到相册", {
                val b = bits ?: return@FlatButton
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        val bmp = renderQrBitmap(b, moduleSize = (1024 / (b.size + 8)).coerceAtLeast(4))
                        try {
                            saveBitmapToGallery(ctx, bmp, "QR_" + System.currentTimeMillis())
                        } finally {
                            bmp.recycle()
                        }
                    }
                    if (ok) { haptics.confirm(); toast("已保存到 图片/Toolbox") } else { haptics.reject(); toast("保存失败") }
                }
            }, Modifier.weight(1f), primary = false, icon = Ic.Save, enabled = bits != null)
            FlatButton("分享", {
                val b = bits ?: return@FlatButton
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        val bmp = renderQrBitmap(b, moduleSize = (1024 / (b.size + 8)).coerceAtLeast(4))
                        try {
                            // 文件写入在 IO 线程完成；启动分享界面只是发一个 Intent
                            shareBitmap(ctx, bmp, "QR_share")
                        } finally {
                            bmp.recycle()
                        }
                    }
                    if (!ok) { haptics.reject(); toast("无法分享") }
                }
            }, Modifier.weight(1f), icon = Ic.Share, enabled = bits != null)
        }
    }
}

@Composable
private fun QrCanvas(bits: QrBits, modifier: Modifier) {
    Box(
        modifier.drawWithCache {
            val n = bits.size
            // 静区至少 4 个模块（扫码规范），深色模式下卡片外面是黑的，不能只靠固定边距
            val quiet = maxOf(size.minDimension * 4f / (n + 8), 12.dp.toPx())
            val cell = (size.minDimension - 2 * quiet) / n
            val path = Path()
            for (y in 0 until n) {
                var x = 0
                while (x < n) {
                    if (bits[x, y]) {
                        // 横向合并连续的深色模块，减少路径段数
                        var e = x
                        while (e + 1 < n && bits[e + 1, y]) e++
                        path.addRect(
                            Rect(
                                Offset(quiet + x * cell, quiet + y * cell),
                                Offset(quiet + (e + 1) * cell, quiet + (y + 1) * cell),
                            ),
                        )
                        x = e + 1
                    } else {
                        x++
                    }
                }
            }
            onDrawBehind { drawPath(path, Color.Black) }
        },
    )
}
