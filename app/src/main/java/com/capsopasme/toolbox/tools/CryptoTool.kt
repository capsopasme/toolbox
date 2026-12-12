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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.core.TextCrypto
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.data.readClipboard
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppField
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_SHOWN = 4_000

// 长度上限：再长，输入框会卡、复制会超出系统限制。密文比明文长（中文约 4 倍），单独给上限。
private const val MAX_PLAIN = 60_000
private const val MAX_TOKEN = 260_000

@Composable
fun CryptoTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    // 密码与明文只放在内存里（不用 rememberSaveable），不会被写进系统保存的实例状态。
    var mode by rememberIntPref("crypto_mode", 0)          // 0 加密，1 解密
    var password by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // 输入一变就加一：计算途中改了内容，旧结果回来时直接丢弃
    val generation = remember { intArrayOf(0) }

    fun reset() { generation[0]++; output = ""; error = null }
    val limit = if (mode == 0) MAX_PLAIN else MAX_TOKEN

    fun run() {
        if (busy) return
        val pwd = password
        val src = input
        val m = mode
        busy = true
        error = null
        val wanted = generation[0]
        scope.launch {
            val r = withContext(Dispatchers.Default) {
                runCatching {
                    val chars = pwd.toCharArray()
                    try {
                        if (m == 0) TextCrypto.encrypt(src, chars) else TextCrypto.decrypt(src, chars)
                    } finally {
                        java.util.Arrays.fill(chars, '\u0000')
                    }
                }
            }
            busy = false
            if (wanted != generation[0]) return@launch
            r.onSuccess { output = it; haptics.confirm() }
                .onFailure {
                    output = ""
                    error = (it as? TextCrypto.CryptoException)?.message ?: "操作失败，请检查输入"
                    haptics.reject()
                }
        }
    }

    ToolScaffold("字符串加解密", onBack) {
        Spacer(Modifier.height(4.dp))
        Segmented(listOf("加密", "解密"), mode, { mode = it; reset(); haptics.tick() })
        Spacer(Modifier.height(16.dp))

        AppField(
            password,
            { password = it; reset() },
            Modifier.fillMaxWidth(),
            label = "密码",
            placeholder = "自定义密码",
            singleLine = true,
            password = !showPwd,
            keyboardType = KeyboardType.Password,
            trailing = {
                IconBtn(if (showPwd) Ic.EyeOff else Ic.Eye, { showPwd = !showPwd }, tint = pal.textSecondary, size = 32.dp, iconSize = 20.dp)
            },
        )
        AnimatedVisibility(mode == 0 && password.isNotEmpty() && password.length < 8) {
            AppText("密码较短，建议 12 位以上", Modifier.padding(start = 4.dp, top = 6.dp), T.caption, pal.danger)
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("粘贴", {
                val t = readClipboard(ctx)
                when {
                    t.isNullOrEmpty() -> toast("剪贴板里没有文字")
                    // 整段拒绝而不是截断：截掉一截的密文一定解不开
                    t.length > limit -> { haptics.reject(); toast("内容过长，最多 ${limit / 10_000} 万字符") }
                    else -> { input = t; reset(); haptics.click() }
                }
            }, icon = Ic.Paste)
            Pill("清空", { input = ""; reset(); haptics.click() }, icon = Ic.Trash, enabled = input.isNotEmpty())
            if (mode == 0 && TextCrypto.looksEncrypted(input)) {
                Pill("看起来已是密文，去解密", { mode = 1; reset(); haptics.tick() }, selected = true)
            }
        }
        Spacer(Modifier.height(10.dp))
        AppField(
            input,
            { input = it.take(limit); reset() },
            Modifier.fillMaxWidth(),
            placeholder = if (mode == 0) "要加密的文字" else "粘贴以 TBX1. 开头的密文",
            minLines = 4,
            maxLines = 10,
            mono = mode == 1,
        )

        Spacer(Modifier.height(16.dp))
        FlatButton(
            if (busy) "处理中…" else if (mode == 0) "加密" else "解密",
            { run() },
            Modifier.fillMaxWidth(),
            icon = Ic.Lock,
            enabled = !busy && password.isNotEmpty() && input.isNotEmpty(),
        )

        Column(Modifier.animateContentSize(tween(220))) {
            if (error != null) {
                Spacer(Modifier.height(16.dp))
                AppText(error!!, style = T.body, color = pal.danger)
            }
            if (output.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                AppText(if (mode == 0) "密文" else "明文", Modifier.padding(start = 4.dp, bottom = 8.dp), T.section, pal.textSecondary)
                AppCard(padding = 16.dp) {
                    AppText(
                        output.take(MAX_SHOWN) + if (output.length > MAX_SHOWN) "…" else "",
                        style = if (mode == 0) T.mono else T.body,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlatButton("用作输入", {
                        input = output
                        mode = 1 - mode
                        reset()
                        haptics.click()
                    }, Modifier.weight(1f), primary = false, icon = Ic.Swap)
                    FlatButton("复制", {
                        // 标记为敏感内容，部分系统不会在剪贴板预览中显示
                        if (copyToClipboard(ctx, output, sensitive = true)) {
                            haptics.confirm()
                            toast("已复制")
                        } else {
                            haptics.reject()
                            toast("内容过长，复制失败")
                        }
                    }, Modifier.weight(1f), icon = Ic.Copy)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        AppText(
            "AES-256-GCM 加密，密钥由密码经 PBKDF2-HMAC-SHA256（60 万次迭代）派生。每次加密使用随机盐与随机数，同一段文字每次的密文都不同。密码丢失无法找回。",
            style = T.caption,
            color = pal.textTertiary,
        )
    }
}
