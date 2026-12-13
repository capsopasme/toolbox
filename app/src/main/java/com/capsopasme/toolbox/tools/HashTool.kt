package com.capsopasme.toolbox.tools

import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.data.rememberBoolPref
import com.capsopasme.toolbox.core.HashAlgo
import com.capsopasme.toolbox.core.Hashing
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.data.readClipboard
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppField
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.KeepScreenOn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.Pill
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.pressable
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import kotlin.coroutines.coroutineContext

private fun fmtSize(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024L * 1024 -> String.format(java.util.Locale.US, "%.1f KB", b / 1024.0)
    b < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)
    else -> String.format(java.util.Locale.US, "%.2f GB", b / 1073741824.0)
}

private class FileInfo(val uri: Uri, val name: String, val size: Long)

private fun queryInfo(ctx: android.content.Context, uri: Uri): FileInfo {
    var name = uri.lastPathSegment ?: "文件"
    var size = -1L
    try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
    } catch (_: Exception) { }
    return FileInfo(uri, name, size)
}

@Composable
fun HashTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()

    var mode by rememberIntPref("hash_mode", 0)                    // 0 文件，1 文本
    var file by remember { mutableStateOf<FileInfo?>(null) }
    var text by remember { mutableStateOf("") }
    // 默认勾选 SHA-256 与 MD5。位掩码表示选中的算法，保证状态是不可变值。
    var mask by rememberIntPref("hash_mask", (1 shl HashAlgo.SHA256.ordinal) or (1 shl HashAlgo.MD5.ordinal))
    var upper by rememberBoolPref("hash_upper", false)
    var expected by remember { mutableStateOf("") }

    var results by remember { mutableStateOf<Map<HashAlgo, String>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableLongStateOf(0L) }
    // results 是针对哪份输入算出来的
    val computedFor = remember { arrayOfNulls<Any>(1) }

    val algos = HashAlgo.entries.filter { mask and (1 shl it.ordinal) != 0 }

    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // 查文件名和大小要问对方的 ContentProvider，网盘类的可能很慢，别堵界面线程
            scope.launch {
                file = withContext(Dispatchers.IO) { queryInfo(ctx, uri) }
                haptics.click()
            }
        }
    }

    // 任何输入变化都会取消上一次计算并重新开始（LaunchedEffect 的协程取消）。
    LaunchedEffect(mode, file, text, mask) {
        val list = HashAlgo.entries.filter { mask and (1 shl it.ordinal) != 0 }
        val f = file
        val input: Any = if (mode == 0) listOf(0, f) else listOf(1, text)
        // 只是少勾了算法：已有的结果够用，不必把大文件再读一遍
        if (computedFor[0] == input && results.keys.containsAll(list)) {
            busy = false
            return@LaunchedEffect
        }
        computedFor[0] = null
        results = emptyMap()
        error = null
        done = 0L
        if (list.isEmpty() || (mode == 0 && f == null) || (mode == 1 && text.isEmpty())) {
            busy = false
            return@LaunchedEffect
        }
        busy = true
        if (mode == 1) delay(150)
        val r = withContext(Dispatchers.IO) {
            val job = coroutineContext[Job]
            runCatching {
                var lastUi = 0L
                val stream = if (mode == 0) {
                    ctx.contentResolver.openInputStream(f!!.uri) ?: error("无法读取该文件")
                } else {
                    ByteArrayInputStream(text.toByteArray(Charsets.UTF_8))
                }
                stream.use {
                    Hashing.digest(it, list) { total ->
                        job?.ensureActive()
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastUi > 80) { lastUi = now; done = total }
                    }
                }
            }
        }
        busy = false
        r.onSuccess { results = it; computedFor[0] = input; haptics.confirm() }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                error = when (it) {
                    is SecurityException -> "没有读取该文件的权限，请重新选择"
                    is java.io.FileNotFoundException -> "文件不存在或已被移动"
                    else -> it.message ?: "读取失败"
                }
                haptics.reject()
            }
    }

    KeepScreenOn(busy && mode == 0)

    ToolScaffold("文件校验", onBack) {
        Spacer(Modifier.height(4.dp))
        Segmented(listOf("文件", "文本"), mode, { mode = it; haptics.tick() })
        Spacer(Modifier.height(14.dp))

        if (mode == 0) {
            val f = file
            AppCard(Modifier.pressable { picker.launch(arrayOf("*/*")) }, padding = 18.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.clip(RoundedCornerShape(14.dp)).background(pal.accent).padding(12.dp),
                    ) { AppIcon(if (f == null) Ic.File else Ic.FileCheck, pal.onAccent, size = 26.dp) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        AppText(f?.name ?: "选择文件", style = T.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        AppText(
                            if (f == null) "任意类型，大文件也可以" else if (f.size >= 0) fmtSize(f.size) else "大小未知",
                            style = T.caption,
                            color = pal.textSecondary,
                        )
                    }
                    if (f != null) AppText("更换", style = T.label, color = pal.accent)
                }
                // 进度条：只在计算中出现，宽度按已读字节比例伸缩（graphicsLayer，不触发重新布局）
                val total = f?.size ?: -1L
                val frac by animateFloatAsState(
                    if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f,
                    tween(120),
                    label = "hashProgress",
                )
                AnimatedVisibility(busy) {
                    Column {
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(pal.surfaceAlt)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .graphicsLayer {
                                        scaleX = if (total > 0) frac else 0.04f
                                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                                    }
                                    .background(pal.accent),
                            )
                        }
                    }
                }
            }
        } else {
            AppField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = "输入要计算摘要的文字（UTF-8）", minLines = 4, maxLines = 8)
        }

        Spacer(Modifier.height(18.dp))
        AppText("算法", Modifier.padding(start = 4.dp, bottom = 8.dp), T.section, pal.textSecondary)
        val rows = HashAlgo.entries.chunked(3)
        for ((ri, row) in rows.withIndex()) {
            if (ri > 0) Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in row) {
                    val on = mask and (1 shl a.ordinal) != 0
                    Pill(a.label, {
                        val next = mask xor (1 shl a.ordinal)
                        if (next == 0) { haptics.reject(); toast("至少保留一种算法") } else { mask = next; haptics.tick() }
                    }, selected = on)
                }
            }
        }

        Column(Modifier.animateContentSize(tween(220))) {
            if (error != null) {
                Spacer(Modifier.height(16.dp))
                AppText(error!!, style = T.body, color = pal.danger)
            }
            if (results.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppText("结果", Modifier.weight(1f), T.section, pal.textSecondary)
                    Pill(if (upper) "大写" else "小写", { upper = !upper; haptics.tick() })
                }
                AppCard(padding = 4.dp) {
                    for ((i, a) in algos.withIndex()) {
                        val v = results[a] ?: continue
                        val shown = if (upper) v.uppercase() else v
                        Row(Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                AppText(a.label, style = T.caption, color = pal.textSecondary)
                                Spacer(Modifier.height(2.dp))
                                AppText(shown, style = T.mono)
                            }
                            IconBtn(Ic.Copy, {
                                val ok = copyToClipboard(ctx, shown)
                                haptics.click()
                                toast(if (ok) "已复制 ${a.label}" else "复制失败")
                            }, tint = pal.textSecondary, size = 40.dp, iconSize = 20.dp)
                        }
                        if (i < algos.size - 1) Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(pal.hairline))
                    }
                }

                // 对比
                Spacer(Modifier.height(20.dp))
                AppText("对比", Modifier.padding(start = 4.dp, bottom = 8.dp), T.section, pal.textSecondary)
                AppField(
                    expected,
                    { expected = it.take(600) },
                    Modifier.fillMaxWidth(),
                    placeholder = "粘贴官方给出的校验值",
                    minLines = 1,
                    maxLines = 4,
                    mono = true,
                    trailing = {
                        IconBtn(Ic.Paste, {
                            val t = readClipboard(ctx)
                            if (t.isNullOrEmpty()) toast("剪贴板里没有文字") else { expected = t.take(600); haptics.click() }
                        }, tint = pal.textSecondary, size = 32.dp, iconSize = 20.dp)
                    },
                )
                val m = Hashing.compare(expected, results.filterKeys { it in algos })
                Spacer(Modifier.height(10.dp))
                when (m) {
                    is Hashing.Match.Equal -> Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(Ic.Check, pal.success, size = 20.dp)
                        Spacer(Modifier.width(8.dp))
                        AppText("一致（${m.algo.label}）", style = T.label, color = pal.success)
                    }
                    is Hashing.Match.Different -> Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(Ic.Warning, pal.danger, size = 20.dp)
                        Spacer(Modifier.width(8.dp))
                        AppText("不一致（按 ${m.algo.label} 比对）", style = T.label, color = pal.danger)
                    }
                    Hashing.Match.Unknown -> AppText("无法识别该校验值：长度与已选算法都对不上", style = T.caption, color = pal.textSecondary)
                    Hashing.Match.None -> Unit
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
