package com.capsopasme.toolbox.tools

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import androidx.annotation.RequiresApi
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.capsopasme.toolbox.Tool
import com.capsopasme.toolbox.core.Links
import com.capsopasme.toolbox.core.Ndef
import com.capsopasme.toolbox.core.NdefData
import com.capsopasme.toolbox.core.NfcContent
import com.capsopasme.toolbox.core.TagNames
import com.capsopasme.toolbox.core.Transit
import com.capsopasme.toolbox.core.TransitCard
import com.capsopasme.toolbox.core.UrlInfo
import com.capsopasme.toolbox.data.TagInfo
import com.capsopasme.toolbox.data.TagIo
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.data.emptyNdefMessage
import com.capsopasme.toolbox.data.findActivity
import com.capsopasme.toolbox.data.openInBrowser
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.data.rememberStringPref
import com.capsopasme.toolbox.data.toRecord
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppField
import com.capsopasme.toolbox.ui.AppIcon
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
import com.capsopasme.toolbox.ui.pressable
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

private const val READER_FLAGS =
    NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
        NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V

private const val WRITE_TIMEOUT_MS = 30_000L

/** 写入的几种内容。 */
private enum class Payload(val label: String) {
    Text("文本"), Link("网址"), Wifi("Wi‑Fi"), Contact("名片"), Phone("电话"), Place("位置"), App("应用"), Shortcut("快捷")
}

internal enum class JobKind(val title: String, val warning: String, val done: String) {
    Write("写入标签", "标签里原有内容会被覆盖。", "写入成功"),
    Copy("写到另一张标签", "那张标签里原有内容会被覆盖。", "复制成功"),
    Erase("清空标签", "标签里原有内容会被删除。", "标签已清空"),
    Lock("锁定为只读", "锁定后永远无法再改写，也无法解锁。", "已锁定为只读"),
}

/** 等标签贴上来时要做的事。[repeat] 表示一张接一张地写。 */
internal class Job(val kind: JobKind, val message: NdefMessage?, val repeat: Boolean = false)

/** 最近一次操作的结果。 */
internal data class Outcome(val ok: Boolean, val message: String)

/** 页面状态：读卡线程只从 [pending] 取要做的事，其余字段都在主线程改。 */
internal class NfcState {
    val pending = AtomicReference<Job?>(null)
    var job by mutableStateOf<Job?>(null)
        private set
    /** 连续写入时已经写好的张数和刚写好的那张。 */
    var count by mutableIntStateOf(0)
    @Volatile
    var lastUid: String? = null
    var info by mutableStateOf<TagInfo?>(null)
    var outcome by mutableStateOf<Outcome?>(null)
    val armed: Boolean get() = job != null

    fun arm(next: Job) {
        outcome = null
        count = 0
        lastUid = null
        job = next
        pending.set(next)
    }

    fun disarm() {
        pending.set(null)
        job = null
    }

    /** 一张处理完（主线程）。返回是否成功。 */
    fun finish(done: Job, uid: String, error: String?): Boolean {
        if (job !== done) return error == null                // 期间已经取消
        if (done.repeat) {
            if (error == null) {
                count++
                lastUid = uid
            }
            outcome = Outcome(error == null, error ?: "第 $count 张写好了，换下一张")
            pending.set(done)
        } else {
            disarm()
            outcome = Outcome(error == null, error ?: done.kind.done)
        }
        return error == null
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
                            val job = state.pending.getAndSet(null)
                            if (job != null) {
                                val uid = TagNames.hex(tag.id ?: ByteArray(0))
                                val error = when {
                                    job.repeat && uid.isNotEmpty() && uid == state.lastUid -> "这张刚写过，换一张"
                                    job.kind == JobKind.Lock -> TagIo.lock(tag)
                                    else -> job.message?.let { TagIo.write(tag, it) }
                                }
                                main.post {
                                    if (alive) {
                                        if (state.finish(job, uid, error)) haptics.confirm() else haptics.reject()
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
    LaunchedEffect(state.job, state.count) {
        if (state.armed) {
            delay(WRITE_TIMEOUT_MS)
            val written = state.count
            state.disarm()
            state.outcome = if (written > 0) Outcome(true, "共写好 $written 张") else Outcome(false, "等了半分钟没有标签，已取消")
        }
    }
    KeepScreenOn(state.armed)

    Box(Modifier.fillMaxSize()) {
        ToolScaffold("NFC 工具", onBack) {
            if (!available) {
                NoticePanel(Ic.Nfc, "此设备没有 NFC", "读写标签需要 NFC 硬件。", Modifier.fillMaxWidth().padding(top = 60.dp))
                return@ToolScaffold
            }
            Segmented(listOf("读取", "写入", "管理"), tab, { onTab(it); haptics.tick() })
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
            when (tab) {
                0 -> ReadPanel(state)
                1 -> WritePanel(state)
                else -> ManagePanel(state)
            }
        }
        // 收起的动画期间仍显示刚才那件事
        var shown by remember { mutableStateOf(JobKind.Write) }
        SideEffect { state.job?.let { shown = it.kind } }
        BottomSheet(visible = state.armed, onDismiss = { state.disarm() }) {
            val kind = state.job?.kind ?: shown
            AppText(kind.title, style = T.heading)
            Spacer(Modifier.height(8.dp))
            AppText(
                "把标签贴到手机背面并保持一两秒。如果标签已经贴着，先拿开再贴上。",
                style = T.body,
                color = pal.textSecondary,
            )
            Spacer(Modifier.height(6.dp))
            AppText(kind.warning, style = T.caption, color = pal.danger)
            val progress = state.outcome
            if (state.job?.repeat == true && progress != null) {
                Spacer(Modifier.height(14.dp))
                AppText(progress.message, style = T.label, color = if (progress.ok) pal.success else pal.danger)
            }
            Spacer(Modifier.height(20.dp))
            FlatButton(if (state.count > 0) "完成" else "取消", {
                val written = state.count
                state.disarm()
                state.outcome = if (written > 0) Outcome(true, "共写好 $written 张") else null
            }, Modifier.fillMaxWidth(), primary = false)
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
            "感应区一般在背面靠上的位置，贴稳一两秒。\n公交卡会显示余额和最近的交易。只读取，不会改动卡片。",
            Modifier.fillMaxWidth().padding(vertical = 56.dp),
        )
        return
    }

    val transit = info.transit
    if (transit != null) TransitView(transit) else Contents(info, ::copy)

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
            val scheme = record.uri.substringBefore(':').lowercase()
            head(
                when (scheme) {
                    "tel" -> "电话"
                    "mailto" -> "邮箱"
                    "geo" -> "位置"
                    "sms", "smsto" -> "短信"
                    else -> "网址 / 链接"
                },
                if (scheme == "geo" || scheme == "tel" || scheme == "mailto") Uri.decode(record.uri.substringAfter(':')) else record.uri,
            )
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
                // 网页之外只认这几种常见协议，而且都只是打开对应界面，不会直接拨出或发送
                when (scheme) {
                    "tel" -> Pill("拨号", { if (!start(ctx, Intent(Intent.ACTION_DIAL, Uri.parse(record.uri)))) toast("没有可用的拨号应用") }, icon = Ic.Link)
                    "geo" -> Pill("打开地图", { if (!start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(record.uri)))) toast("没有可用的地图应用") }, icon = Ic.Pin)
                    "mailto", "sms", "smsto" -> Pill("撰写", { if (!start(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse(record.uri)))) toast("没有可用的应用") }, icon = Ic.Link)
                }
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
                if (Build.VERSION.SDK_INT >= 30) {
                    Pill("连接", { if (!joinWifi(ctx, record)) toast("系统不支持从这里添加网络") }, icon = Ic.Wifi)
                }
                if (record.open) {
                    Pill("复制名称", { copy(record.ssid, false) }, icon = Ic.Copy)
                } else {
                    Pill("复制密码", { copy(record.password, true) }, icon = Ic.Key)
                    Pill(if (show) "隐藏" else "显示", { show = !show })
                }
            }
        }
        is NfcContent.App -> {
            head("打开应用", record.packageName)
            actions {
                Pill("复制包名", { copy(record.packageName, false) }, icon = Ic.Copy)
                Pill("打开", {
                    val launch = ctx.packageManager.getLaunchIntentForPackage(record.packageName)
                    if (launch == null || !start(ctx, launch)) toast("手机上没有装这个应用")
                }, icon = Ic.Link)
            }
        }
        is NfcContent.Contact -> {
            head("名片", listOf(record.name, record.org, record.phone, record.email).filter { it.isNotEmpty() }.joinToString("\n"))
            actions {
                Pill("存为联系人", { if (!start(ctx, contactIntent(record))) toast("没有可用的通讯录应用") }, icon = Ic.Save)
                if (record.phone.isNotEmpty()) Pill("复制电话", { copy(record.phone, false) }, icon = Ic.Copy)
            }
        }
        is NfcContent.Shortcut -> head(
            "工具箱快捷标签",
            (Tool.fromName(record.tool)?.let { "打开「${it.title}」" } ?: "未知的工具") + if (record.play) "并直接播放" else "",
        )
        is NfcContent.Mime -> {
            head("数据 · ${record.type}", record.preview ?: "${record.size} 字节（二进制）")
            if (record.preview != null) actions { Pill("复制", { copy(record.preview, false) }, icon = Ic.Copy) }
        }
        NfcContent.Empty -> head("空记录", "无内容")
        is NfcContent.Unknown -> head("其他记录", "${record.type.ifEmpty { "未命名类型" }} · ${record.size} 字节")
    }
}

@Composable
private fun Contents(info: TagInfo, copy: (String, Boolean) -> Unit) {
    val pal = LocalPalette.current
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
            AppCard { RecordView(record, copy) }
        }
    }
}

/** 交通联合 / 城市一卡通：余额与最近的交易。 */
@Composable
private fun TransitView(card: TransitCard) {
    val pal = LocalPalette.current
    SectionLabel(card.name)
    AppCard {
        AppText("余额", style = T.caption, color = pal.accent)
        AppText("¥ " + Transit.yuan(card.cents), style = T.bigNumber, maxLines = 1)
        val notes = listOfNotNull(card.tail?.let { "尾号 $it" }, card.validUntil?.let { "有效期至 $it" })
        if (notes.isNotEmpty()) AppText(notes.joinToString(" · "), style = T.numberSmall, color = pal.textSecondary)
    }
    if (card.trips.isEmpty()) return
    Spacer(Modifier.height(20.dp))
    SectionLabel("最近交易")
    AppCard {
        for (t in card.trips) {
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                AppText(t.time, Modifier.weight(1f), T.numberSmall, pal.textSecondary, maxLines = 1)
                AppText(
                    (if (t.cents > 0) "+" else "") + Transit.yuan(t.cents),
                    style = T.title.copy(fontFeatureSettings = "tnum"),
                    color = if (t.cents > 0) pal.success else pal.text,
                    maxLines = 1,
                )
            }
        }
    }
    AppText("数据直接从卡里读出，不联网、不保存，仅供参考。", Modifier.padding(start = 4.dp, top = 8.dp), T.caption, pal.textTertiary)
}

private fun start(ctx: Context, intent: Intent): Boolean = try {
    ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: RuntimeException) {
    false
}

/** 交给系统的“添加网络”界面，由用户在那里确认。 */
@RequiresApi(30)
private fun joinWifi(ctx: Context, wifi: NfcContent.Wifi): Boolean {
    val network = try {
        WifiNetworkSuggestion.Builder().setSsid(wifi.ssid).apply { if (!wifi.open) setWpa2Passphrase(wifi.password) }.build()
    } catch (_: IllegalArgumentException) {
        return false
    }
    return start(ctx, Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(network)))
}

private fun contactIntent(c: NfcContent.Contact) = Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
    .putExtra(ContactsContract.Intents.Insert.NAME, c.name)
    .putExtra(ContactsContract.Intents.Insert.PHONE, c.phone)
    .putExtra(ContactsContract.Intents.Insert.EMAIL, c.email)
    .putExtra(ContactsContract.Intents.Insert.COMPANY, c.org)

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
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    var kindIndex by rememberIntPref("nfc_payload", 0)
    var text by rememberSaveable { mutableStateOf("") }
    var link by rememberSaveable { mutableStateOf("") }
    var ssid by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }          // 密码不落任何存储
    var showPassword by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var org by rememberSaveable { mutableStateOf("") }
    var coordinates by rememberSaveable { mutableStateOf("") }
    var placeName by rememberSaveable { mutableStateOf("") }
    var app by rememberSaveable { mutableStateOf("") }
    var shortcut by rememberStringPref("nfc_shortcut", Tool.Rain.name)
    var play by rememberBoolPref("nfc_shortcut_play", true)
    var repeat by rememberBoolPref("nfc_repeat", false)
    val kind = Payload.entries.getOrElse(kindIndex) { Payload.Text }

    for (row in Payload.entries.chunked(4)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in row) Pill(p.label, { kindIndex = p.ordinal; state.outcome = null; haptics.tick() }, Modifier.weight(1f), selected = p == kind)
        }
    }
    Spacer(Modifier.height(10.dp))

    var problem: String? = null
    var record: NdefData? = null
    var extra: NdefData? = null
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
        Payload.Contact -> {
            AppField(name, { name = it.take(60); state.outcome = null }, label = "姓名", placeholder = "必填", singleLine = true)
            Spacer(Modifier.height(12.dp))
            AppField(phone, { phone = it.take(30); state.outcome = null }, label = "电话", singleLine = true, keyboardType = KeyboardType.Phone)
            Spacer(Modifier.height(12.dp))
            AppField(email, { email = it.take(80); state.outcome = null }, label = "邮箱（可选）", singleLine = true, keyboardType = KeyboardType.Email)
            Spacer(Modifier.height(12.dp))
            AppField(org, { org = it.take(60); state.outcome = null }, label = "单位（可选）", singleLine = true, imeAction = ImeAction.Done)
            if (name.isBlank()) problem = "请填写姓名" else if (phone.isBlank() && email.isBlank()) problem = "电话和邮箱至少填一个"
            else record = Ndef.contactRecord(NfcContent.Contact(name.trim(), phone.trim(), email.trim(), org.trim()))
        }
        Payload.Phone -> {
            AppField(phone, { phone = it.take(30); state.outcome = null }, label = "电话号码", placeholder = "贴一下就打开拨号界面", singleLine = true, keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done)
            val uri = Ndef.phoneUri(phone)
            if (uri == null) problem = if (phone.isBlank()) "请输入电话号码" else "这不像一个电话号码" else record = Ndef.uriRecord(uri)
        }
        Payload.Place -> {
            AppField(coordinates, { coordinates = it.take(60); state.outcome = null }, label = "纬度, 经度", placeholder = "39.908722, 116.397499", singleLine = true)
            Spacer(Modifier.height(12.dp))
            AppField(placeName, { placeName = it.take(40); state.outcome = null }, label = "地名（可选）", singleLine = true, imeAction = ImeAction.Done)
            val uri = Ndef.geoUri(coordinates, placeName)
            if (uri == null) problem = if (coordinates.isBlank()) "请粘贴地图里复制的坐标" else "坐标应是“纬度, 经度”" else record = Ndef.uriRecord(uri)
            AppText("国内地图复制出的多是 GCJ‑02 坐标，换别家地图打开会偏几百米。", Modifier.padding(start = 4.dp, top = 8.dp), T.caption, pal.textTertiary)
        }
        Payload.App -> {
            AppPicker(app) { app = it; state.outcome = null }
            if (app.isEmpty()) problem = "请选择应用" else record = Ndef.appRecord(app)
        }
        Payload.Shortcut -> {
            val tool = Tool.fromName(shortcut) ?: Tool.Rain
            AppText("贴一下标签，直接打开工具箱里的某个工具。", Modifier.padding(start = 4.dp, bottom = 10.dp), T.caption, pal.textSecondary)
            for (row in Tool.entries.chunked(3)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in row) Pill(t.title, { shortcut = t.name; state.outcome = null; haptics.tick() }, Modifier.weight(1f), selected = t == tool)
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (tool == Tool.Rain) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        AppText("并直接播放", style = T.body)
                        AppText("用上次选的声音、定时和音量，适合贴在床头", style = T.caption, color = pal.textSecondary)
                    }
                    Toggle(play, { play = it; state.outcome = null; haptics.tick() })
                }
            }
            record = Ndef.uriRecord(Ndef.shortcutUri(tool.name, tool == Tool.Rain && play))
            extra = Ndef.appRecord(ctx.packageName)              // 保证由本应用接收，不会弹出选择框
        }
    }

    val message = record?.let { NdefMessage(listOfNotNull(it, extra).map { r -> r.toRecord() }.toTypedArray()) }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        AppText("连续写入多张", Modifier.weight(1f), T.body)
        Toggle(repeat, { repeat = it; haptics.tick() })
    }
    Spacer(Modifier.height(12.dp))
    AppText(
        if (message != null) "占用 ${message.byteArrayLength} 字节（常见的 NTAG213 约能放 137 字节）" else problem ?: " ",
        Modifier.fillMaxWidth(),
        T.numberSmall,
        pal.textSecondary,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(10.dp))
    FlatButton(
        "写入标签",
        { if (message != null) { haptics.click(); state.arm(Job(JobKind.Write, message, repeat)) } },
        Modifier.fillMaxWidth(),
        icon = Ic.Nfc,
        enabled = message != null,
    )
    OutcomeText(state)
}

/** 选一个能从桌面打开的应用。只列前几个匹配项，不加载图标。 */
@Composable
private fun AppPicker(selected: String, onSelect: (String) -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    var query by rememberSaveable { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            runCatching {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .map { it.loadLabel(pm).toString().trim() to it.activityInfo.packageName }
                    .distinctBy { it.second }
                    .sortedWith(compareBy(Collator.getInstance(Locale.CHINA)) { it.first })
            }.getOrDefault(emptyList())
        }
    }
    AppField(query, { query = it.take(40) }, label = "搜索应用", placeholder = "名称或包名", singleLine = true, imeAction = ImeAction.Done)
    Spacer(Modifier.height(10.dp))
    val list = apps
    if (list == null) {
        AppText("正在读取应用列表…", Modifier.padding(start = 4.dp), T.caption, pal.textSecondary)
        return
    }
    val q = query.trim()
    val hits = list.filter { q.isEmpty() || it.first.contains(q, ignoreCase = true) || it.second.contains(q, ignoreCase = true) }
    // 选中的那个始终留在最上面
    val shown = (list.filter { it.second == selected } + hits.filter { it.second != selected }).take(8)
    AppCard(padding = 6.dp) {
        if (shown.isEmpty()) AppText("没有匹配的应用", Modifier.padding(10.dp), T.body, pal.textSecondary)
        for ((label, pkg) in shown) {
            Row(
                Modifier.fillMaxWidth().pressable(pressedScale = 0.98f) { haptics.tick(); onSelect(pkg) }.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    AppText(label, style = T.title, color = if (pkg == selected) pal.accent else pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    AppText(pkg, style = T.caption, color = pal.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (pkg == selected) AppIcon(Ic.Check, pal.accent, size = 20.dp)
            }
        }
    }
    if (hits.size > 8) AppText("共 ${hits.size} 个，输入几个字缩小范围", Modifier.padding(start = 4.dp, top = 8.dp), T.caption, pal.textTertiary)
}

// ───────────────────────── 管理 ─────────────────────────

@Composable
private fun ManagePanel(state: NfcState) {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    var confirmLock by remember { mutableStateOf(false) }
    val source = state.info?.message

    AppCard {
        AppText("复制内容", style = T.title)
        Spacer(Modifier.height(4.dp))
        AppText(
            if (source != null) "已读到 ${source.byteArrayLength} 字节，可以写到其他标签上。只复制内容，不复制序列号。"
            else "先到“读取”页贴一下原标签，再回来写到新标签上。",
            style = T.caption,
            color = pal.textSecondary,
        )
        Spacer(Modifier.height(12.dp))
        FlatButton(
            "写到新标签",
            { source?.let { haptics.click(); state.arm(Job(JobKind.Copy, it, repeat = true)) } },
            Modifier.fillMaxWidth(), icon = Ic.Copy, enabled = source != null, height = 48.dp,
        )
    }
    Spacer(Modifier.height(12.dp))
    AppCard {
        AppText("清空标签", style = T.title)
        Spacer(Modifier.height(4.dp))
        AppText("把内容换成一条空记录，之后还能继续写入。", style = T.caption, color = pal.textSecondary)
        Spacer(Modifier.height(12.dp))
        FlatButton("清空", { haptics.click(); state.arm(Job(JobKind.Erase, emptyNdefMessage())) }, Modifier.fillMaxWidth(), primary = false, icon = Ic.Trash, height = 48.dp)
    }
    Spacer(Modifier.height(12.dp))
    AppCard {
        AppText("锁定为只读", style = T.title)
        Spacer(Modifier.height(4.dp))
        AppText("适合贴在公共场所的标签，防止别人改写。", style = T.caption, color = pal.textSecondary)
        AppText("这一步不可逆：锁定后谁都无法再改写或解锁。", style = T.caption, color = pal.danger)
        Spacer(Modifier.height(12.dp))
        if (!confirmLock) {
            FlatButton("锁定…", { haptics.click(); confirmLock = true }, Modifier.fillMaxWidth(), primary = false, icon = Ic.Lock, height = 48.dp)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FlatButton("算了", { confirmLock = false; haptics.tick() }, Modifier.weight(1f), primary = false, height = 48.dp)
                FlatButton("确定永久锁定", { confirmLock = false; haptics.click(); state.arm(Job(JobKind.Lock, null)) }, Modifier.weight(1.6f), height = 48.dp)
            }
        }
    }
    OutcomeText(state)
}

@Composable
private fun OutcomeText(state: NfcState) {
    val pal = LocalPalette.current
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
