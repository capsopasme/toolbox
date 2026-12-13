package com.capsopasme.toolbox.tools

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.capsopasme.toolbox.core.Links
import com.capsopasme.toolbox.core.Ndef
import com.capsopasme.toolbox.core.NdefData
import com.capsopasme.toolbox.core.NfcContent
import com.capsopasme.toolbox.core.UrlInfo
import com.capsopasme.toolbox.data.TagInfo
import com.capsopasme.toolbox.data.TagIo
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.data.emptyNdefMessage
import com.capsopasme.toolbox.data.findActivity
import com.capsopasme.toolbox.data.openInBrowser
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.data.toRecord
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppField
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.BottomSheet
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.KeepScreenOn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.SectionLabel
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.Toggle
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicReference

private const val READER_FLAGS =
    NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
        NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V

private const val WRITE_TIMEOUT_MS = 30_000L

/** 写入的几种内容。 */
private enum class Payload(val label: String) { Text("文本"), Link("网址"), Wifi("Wi‑Fi"), Erase("清空") }

/** 最近一次写入的结果。 */
internal data class Outcome(val ok: Boolean, val message: String)

/** 页面状态：读卡线程只从 [pending] 取要写的内容，其余字段都在主线程改。 */
internal class NfcState {
    val pending = AtomicReference<NdefMessage?>(null)
    var armed by mutableStateOf(false)
    var info by mutableStateOf<TagInfo?>(null)
    var outcome by mutableStateOf<Outcome?>(null)
    var erasing by mutableStateOf(false)

    fun arm(message: NdefMessage, erase: Boolean) {
        erasing = erase
        outcome = null
        pending.set(message)
        armed = true
    }

    fun disarm() {
        pending.set(null)
        armed = false
    }
}

@Composable
fun NfcTool(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    val toast = LocalToast.current
    val adapter = remember { NfcAdapter.getDefaultAdapter(ctx) }
    val state = remember { NfcState() }
    var enabled by remember { mutableStateOf(adapter?.isEnabled == true) }
    var tab by rememberSaveable { mutableStateOf(0) }

    if (adapter != null) {
        // 在页面上下拉快捷开关切换 NFC 时不会走 pause/resume，要听广播
        LifecycleResumeEffect(adapter) {
            enabled = adapter.isEnabled
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    enabled = adapter.isEnabled
                }
            }
            // 发广播的是 NFC 进程（uid 1027，不是 system），Android 14 起“不导出”的接收器收不到它。
            // 这是受保护广播，第三方应用伪造不了，导出没有风险。
            ContextCompat.registerReceiver(
                ctx, receiver, IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
            )
            onPauseOrDispose { ctx.unregisterReceiver(receiver) }
        }
        // 只在本页处于前台时开读卡模式
        LifecycleResumeEffect(adapter, enabled) {
            val activity = ctx.findActivity()
            val main = Handler(Looper.getMainLooper())
            var alive = true
            if (activity != null && enabled) {
                val options = Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 500) }
                try {
                    adapter.enableReaderMode(
                        activity,
                        { tag ->
                            val message = state.pending.getAndSet(null)
                            if (message != null) {
                                val error = TagIo.write(tag, message)
                                main.post {
                                    if (alive) {
                                        state.armed = false
                                        state.outcome = Outcome(error == null, error ?: if (state.erasing) "标签已清空" else "写入成功")
                                        if (error == null) haptics.confirm() else haptics.reject()
                                    }
                                }
                            } else {
                                // 个别标签会让系统接口抛异常，不能因此闪退
                                val info = try {
                                    TagIo.read(tag)
                                } catch (_: RuntimeException) {
                                    null
                                }
                                main.post {
                                    if (!alive) return@post
                                    if (info != null) {
                                        state.info = info
                                        haptics.confirm()
                                    } else {
                                        haptics.reject()
                                        toast("读取失败，请拿开后再贴一次")
                                    }
                                }
                            }
                        },
                        READER_FLAGS,
                        options,
                    )
                } catch (_: RuntimeException) {
                    enabled = false
                }
            }
            onPauseOrDispose {
                alive = false
                if (activity != null) {
                    try {
                        adapter.disableReaderMode(activity)
                    } catch (_: RuntimeException) {
                    }
                }
                // 离开页面就取消待写入，避免下次靠近别的卡时被写
                state.disarm()
            }
        }
    }

    NfcScreen(
        onBack = onBack,
        state = state,
        available = adapter != null,
        enabled = enabled,
        tab = tab,
        onTab = { tab = it; state.disarm(); state.outcome = null },
    )
}

@Composable
internal fun NfcScreen(
    onBack: () -> Unit,
    state: NfcState,
    available: Boolean,
    enabled: Boolean,
    tab: Int,
    onTab: (Int) -> Unit,
) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val haptics = rememberHaptics()

    // 等了半分钟还没有标签靠近：取消
    LaunchedEffect(state.armed) {
        if (state.armed) {
            delay(WRITE_TIMEOUT_MS)
            state.disarm()
            state.outcome = Outcome(false, "超时，已取消写入")
        }
    }
    KeepScreenOn(state.armed)

    Box(Modifier.fillMaxSize()) {
        ToolScaffold("NFC 工具", onBack) {
            if (!available) {
                NoticePanel(Ic.Nfc, "此设备没有 NFC", "读写标签需要 NFC 硬件。", Modifier.fillMaxWidth().padding(top = 60.dp))
                return@ToolScaffold
            }
            Segmented(listOf("读取", "写入"), tab, { onTab(it); haptics.tick() })
            Spacer(Modifier.height(16.dp))
            if (!enabled) {
                NoticePanel(
                    Ic.Nfc,
                    "NFC 已关闭",
                    "打开系统的 NFC 开关后返回本页。",
                    Modifier.fillMaxWidth().padding(top = 40.dp),
                    action = "打开 NFC 设置",
                    onAction = { openSettings(ctx, Settings.ACTION_NFC_SETTINGS) },
                )
                return@ToolScaffold
            }
            if (tab == 0) ReadPanel(state) else WritePanel(state)
        }
        BottomSheet(visible = state.armed, onDismiss = { state.disarm() }) {
            AppText(if (state.erasing) "清空标签" else "写入标签", style = T.heading)
            Spacer(Modifier.height(8.dp))
            AppText(
                "把标签贴到手机背面并保持一两秒。如果标签已经贴着，先拿开再贴上。",
                style = T.body,
                color = pal.textSecondary,
            )
            Spacer(Modifier.height(6.dp))
            AppText(
                if (state.erasing) "标签里原有内容会被删除。" else "标签里原有内容会被覆盖。",
                style = T.caption,
                color = pal.danger,
            )
            Spacer(Modifier.height(20.dp))
            FlatButton("取消", { state.disarm() }, Modifier.fillMaxWidth(), primary = false)
        }
    }
}

// ───────────────────────── 读取 ─────────────────────────

@Composable
private fun ReadPanel(state: NfcState) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()
    val info = state.info

    fun copy(text: String, sensitive: Boolean = false) {
        haptics.click()
        toast(if (copyToClipboard(ctx, text, sensitive)) "已复制" else "内容过长，复制失败")
    }

    if (info == null) {
        NoticePanel(
            Ic.Nfc,
            "把标签贴近手机背面",
            "感应区一般在背面靠上的位置，贴稳一两秒。只读取，不会改动标签。",
            Modifier.fillMaxWidth().padding(vertical = 56.dp),
        )
        return
    }

    SectionLabel("内容")
    if (info.records.isEmpty() || info.records.all { it == NfcContent.Empty }) {
        AppCard {
            AppText(
                when {
                    info.hasNdef -> "空标签，还没有写内容"
                    info.formatable -> "空白标签，写入时会先格式化"
                    else -> "没有可读的 NDEF 内容"
                },
                style = T.body,
                color = pal.textSecondary,
            )
        }
    } else {
        info.records.forEachIndexed { i, record ->
            if (i > 0) Spacer(Modifier.height(10.dp))
            AppCard { RecordView(record, ::copy) }
        }
    }

    Spacer(Modifier.height(20.dp))
    SectionLabel("标签信息")
    AppCard {
        InfoRow("类型", info.type)
        InfoRow("序列号", info.uid.ifEmpty { "无" })
        if (info.capacity != null) InfoRow("容量", "已用 ${info.used ?: 0} / ${info.capacity} 字节")
        if (info.writable != null) InfoRow("可写", if (info.writable) "是" else "否（只读）")
        for ((k, v) in info.details) InfoRow(k, v)
        InfoRow("技术", info.techs.joinToString("\n"))
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FlatButton("复制序列号", { copy(info.uid) }, Modifier.weight(1f), icon = Ic.Copy, enabled = info.uid.isNotEmpty())
        FlatButton("清除显示", { state.info = null; haptics.click() }, Modifier.weight(1f), primary = false, icon = Ic.Reset)
    }
}

@Composable
private fun RecordView(record: NfcContent, copy: (String, Boolean) -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current

    @Composable
    fun head(kind: String, value: String) {
        AppText(kind, style = T.caption, color = pal.accent)
        Spacer(Modifier.height(4.dp))
        AppText(value, style = T.body, maxLines = 12, overflow = TextOverflow.Ellipsis)
    }

    @Composable
    fun actions(content: @Composable () -> Unit) {
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }

    when (record) {
        is NfcContent.Text -> {
            head("文本", record.text)
            actions { Pill("复制", { copy(record.text, false) }, icon = Ic.Copy) }
        }
        is NfcContent.Link -> {
            head("网址 / 链接", record.uri)
            val link = remember(record.uri) { Links.parse(record.uri) }
            if (link != null) {
                for (w in link.warnings) {
                    Spacer(Modifier.height(4.dp))
                    AppText(
                        when (w) {
                            UrlInfo.Warning.UserInfo -> "网址里带账号信息，是常见的钓鱼手法"
                            UrlInfo.Warning.Idn -> "域名含非英文字符，可能是仿冒域名"
                            UrlInfo.Warning.Insecure -> "未加密的 HTTP 链接"
                        },
                        style = T.caption,
                        color = pal.danger,
                    )
                }
            }
            actions {
                Pill("复制", { copy(record.uri, false) }, icon = Ic.Copy)
                // 只给网页链接提供打开按钮，其他协议不自动唤起应用
                if (link != null) Pill("打开", { if (!openInBrowser(ctx, link.url)) toast("没有可用的浏览器") }, icon = Ic.Link)
            }
        }
        is NfcContent.Wifi -> {
            var show by remember(record) { mutableStateOf(false) }
            head("Wi‑Fi 网络", record.ssid)
            Spacer(Modifier.height(4.dp))
            AppText(
                when {
                    record.open -> "开放网络，无密码"
                    show -> "密码：${record.password}"
                    else -> "密码：••••••••"
                },
                style = T.body,
                color = pal.textSecondary,
            )
            actions {
                Pill("复制名称", { copy(record.ssid, false) }, icon = Ic.Copy)
                if (!record.open) {
                    Pill("复制密码", { copy(record.password, true) }, icon = Ic.Key)
                    Pill(if (show) "隐藏" else "显示", { show = !show })
                }
            }
        }
        is NfcContent.App -> {
            head("打开应用", record.packageName)
            actions { Pill("复制包名", { copy(record.packageName, false) }, icon = Ic.Copy) }
        }
        is NfcContent.Mime -> {
            head("数据 · ${record.type}", record.preview ?: "${record.size} 字节（二进制）")
            if (record.preview != null) actions { Pill("复制", { copy(record.preview, false) }, icon = Ic.Copy) }
        }
        NfcContent.Empty -> head("空记录", "无内容")
        is NfcContent.Unknown -> head("其他记录", "${record.type.ifEmpty { "未命名类型" }} · ${record.size} 字节")
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        AppText(label, Modifier.width(76.dp), T.caption, LocalPalette.current.textSecondary)
        AppText(value, Modifier.weight(1f), T.mono)
    }
}

// ───────────────────────── 写入 ─────────────────────────

@Composable
private fun WritePanel(state: NfcState) {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    var kindIndex by rememberIntPref("nfc_payload", 0)
    var text by rememberSaveable { mutableStateOf("") }
    var link by rememberSaveable { mutableStateOf("") }
    var ssid by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }          // 密码不落任何存储
    var showPassword by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf(false) }
    val kind = Payload.entries.getOrElse(kindIndex) { Payload.Text }

    Segmented(Payload.entries.map { it.label }, kindIndex, { kindIndex = it; state.outcome = null; haptics.tick() })
    Spacer(Modifier.height(16.dp))

    var problem: String? = null
    var record: NdefData? = null
    when (kind) {
        Payload.Text -> {
            AppField(text, { text = it.take(4000); state.outcome = null }, label = "文本内容", placeholder = "要写进标签的文字", minLines = 3, maxLines = 8)
            if (text.isEmpty()) problem = "请输入内容" else record = Ndef.textRecord(text)
        }
        Payload.Link -> {
            AppField(
                link,
                { link = it.take(2000); state.outcome = null },
                label = "网址",
                placeholder = "example.com",
                singleLine = true,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            )
            val uri = Ndef.normalizeUri(link)
            if (uri == null) {
                problem = if (link.isBlank()) "请输入网址" else "这不像一个网址"
            } else {
                record = Ndef.uriRecord(uri)
                if (uri != link.trim()) {
                    AppText("将写入 $uri", Modifier.padding(start = 4.dp, top = 6.dp), T.caption, pal.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Payload.Wifi -> {
            AppField(ssid, { ssid = it.take(32); state.outcome = null }, label = "网络名称（SSID）", placeholder = "路由器上的名称", singleLine = true)
            Spacer(Modifier.height(12.dp))
            if (!open) {
                AppField(
                    password,
                    { password = it.take(64); state.outcome = null },
                    label = "密码",
                    placeholder = "至少 8 位",
                    singleLine = true,
                    password = !showPassword,
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                    trailing = {
                        IconBtn(if (showPassword) Ic.EyeOff else Ic.Eye, { showPassword = !showPassword }, size = 32.dp, iconSize = 20.dp)
                    },
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                AppText("开放网络（无密码）", Modifier.weight(1f), T.body)
                Toggle(open, { open = it; state.outcome = null; haptics.tick() })
            }
            problem = Ndef.wifiProblem(ssid, password, open)
            if (problem == null) record = Ndef.wifiRecord(ssid, password, open)
            AppText(
                "支持 WPA/WPA2 和开放网络。\n标签里的密码是明文，拿到标签的人都能读出来。",
                Modifier.padding(start = 4.dp, top = 8.dp),
                T.caption,
                pal.textTertiary,
            )
        }
        Payload.Erase -> {
            AppCard {
                AppText("把标签里的内容换成一条空记录，之后还能继续写入。不会锁定标签。", style = T.body, color = pal.textSecondary)
            }
        }
    }

    val erase = kind == Payload.Erase
    val message = if (erase) emptyNdefMessage() else record?.let { NdefMessage(it.toRecord()) }
    Spacer(Modifier.height(16.dp))
    AppText(
        when {
            erase -> " "
            message != null -> "占用 ${message.byteArrayLength} 字节（常见的 NTAG213 约能放 137 字节）"
            else -> problem ?: " "
        },
        Modifier.fillMaxWidth(),
        T.numberSmall,
        pal.textSecondary,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(10.dp))
    FlatButton(
        if (erase) "清空标签" else "写入标签",
        { if (message != null) { haptics.click(); state.arm(message, erase) } },
        Modifier.fillMaxWidth(),
        icon = if (erase) Ic.Trash else Ic.Nfc,
        enabled = message != null,
    )
    val outcome = state.outcome
    if (outcome != null) {
        Spacer(Modifier.height(14.dp))
        AppText(
            outcome.message,
            Modifier.fillMaxWidth(),
            T.label,
            if (outcome.ok) pal.success else pal.danger,
            textAlign = TextAlign.Center,
        )
    }
}
