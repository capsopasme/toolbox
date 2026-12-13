package com.capsopasme.toolbox.tools

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.capsopasme.toolbox.audio.SpeakerCleaner
import com.capsopasme.toolbox.core.CleanMode
import com.capsopasme.toolbox.core.SpeakerClean
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.KeepScreenOn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberResumed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SpeakerTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val resumed = rememberResumed()
    val stillResumed by rememberUpdatedState(resumed)

    var modeIndex by rememberIntPref("speaker_mode", 0)
    val mode = CleanMode.entries[modeIndex.coerceIn(0, CleanMode.entries.lastIndex)]

    var running by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var total by remember { mutableStateOf(0L) }
    var secondsLeft by remember { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(0f) }
    var external by remember { mutableStateOf(false) }
    var quiet by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val cleanerHolder = remember { arrayOfNulls<SpeakerCleaner>(1) }
    // 正在后台生成清理音的任务：停止、换模式、切后台时必须一起取消，否则生成完照样开播
    val pending = remember { arrayOfNulls<Job>(1) }
    fun stop() {
        pending[0]?.cancel()
        pending[0] = null
        starting = false
        cleanerHolder[0]?.stop()
        running = false
        progress = 0f
    }
    val cleaner = remember {
        SpeakerCleaner(ctx) {
            stop()
            message = "已停止：音频输出发生了变化"
        }.also { cleanerHolder[0] = it }
    }
    DisposableEffect(Unit) { onDispose { cleaner.stop() } }
    // 切到后台或熄屏就停，清理音没必要在看不见的时候继续响
    LifecycleResumeEffect(Unit) { onPauseOrDispose { stop() } }

    LaunchedEffect(resumed) {
        while (resumed) {
            external = cleaner.externalOutput()
            quiet = cleaner.volumeFraction() < 0.7f
            delay(1000)
        }
    }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val begin = SystemClock.elapsedRealtime()
        while (running) {
            val elapsed = SystemClock.elapsedRealtime() - begin
            if (elapsed >= total) {
                stop()
                message = "完成。轻甩几下、擦干，再播放一段音乐听听是否恢复"
                haptics.confirm()
                break
            }
            progress = elapsed.toFloat() / total
            secondsLeft = ((total - elapsed + 999) / 1000).toInt()
            delay(50)
        }
    }

    fun start() {
        if (running || starting) return
        message = null
        external = cleaner.externalOutput()
        if (external) {
            haptics.reject()
            return
        }
        starting = true
        pending[0] = scope.launch {
            val tone = withContext(Dispatchers.Default) { SpeakerClean.tone(mode) }
            starting = false
            // 生成期间接上了耳机，或已经切走：都不再出声
            if (cleaner.externalOutput() || !stillResumed) return@launch
            if (cleaner.start(tone)) {
                total = tone.totalMillis
                secondsLeft = ((total + 999) / 1000).toInt()
                running = true
                haptics.thud()
            } else {
                message = "现在无法播放清理音（可能正在通话）"
                haptics.reject()
            }
        }
    }

    KeepScreenOn(running)

    ToolScaffold("扬声器清理", onBack) {
        Segmented(
            CleanMode.entries.map { it.label },
            mode.ordinal,
            {
                if (it != modeIndex) {
                    stop()
                    message = null
                    modeIndex = it
                    haptics.tick()
                }
            },
        )
        Spacer(Modifier.height(24.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(208.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = 12.dp.toPx()
                    val tl = Offset(w / 2, w / 2)
                    val sz = Size(size.width - w, size.height - w)
                    val stroke = Stroke(w, cap = StrokeCap.Round)
                    drawArc(pal.surfaceAlt, -90f, 360f, false, tl, sz, style = stroke)
                    if (progress > 0f) drawArc(pal.accent, -90f, 360f * progress.coerceIn(0f, 1f), false, tl, sz, style = stroke)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AppText("${if (running) secondsLeft else mode.seconds}", style = T.bigNumber)
                    AppText(if (running) "秒后结束" else "秒", style = T.title, color = pal.textSecondary)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        FlatButton(
            if (running) "停止" else "开始${mode.label}",
            { if (running) { stop(); haptics.click() } else start() },
            Modifier.fillMaxWidth(),
            icon = if (running) Ic.Stop else Ic.Play,
            enabled = running || (!starting && !external),
        )

        AnimatedVisibility(external) {
            Warning("检测到耳机或蓝牙音频。请先断开：清理音很响，只应从机身扬声器播放。")
        }
        AnimatedVisibility(!external && quiet) {
            Warning("媒体音量偏低。按音量键调到最大附近，效果才明显。")
        }
        message?.let {
            Spacer(Modifier.height(14.dp))
            AppText(it, style = T.body, color = pal.accent)
        }

        Spacer(Modifier.height(18.dp))
        AppCard {
            AppText("怎么做", style = T.section, color = pal.textSecondary)
            Spacer(Modifier.height(8.dp))
            AppText(
                if (mode == CleanMode.Water) {
                    "1. 擦干外部水分，让出音孔朝下\n2. 把媒体音量调高\n3. 开始后手机拿远一点，别贴着耳朵\n4. 结束后轻甩、擦干，需要时再来一次"
                } else {
                    "1. 让出音孔朝下\n2. 把媒体音量调高\n3. 开始后手机拿远一点，别贴着耳朵\n4. 配合软毛刷轻扫出音孔"
                },
                style = T.body,
            )
        }
        Spacer(Modifier.height(12.dp))
        AppText(
            "靠声波振动帮助出音孔里的水和浮灰脱落，作用有限：对已经渗进机身的水、粘住的污垢无效。进水严重请关机送修，别急着充电。听筒小喇叭不在清理范围内。",
            style = T.caption,
            color = pal.textTertiary,
        )
    }
}

@Composable
private fun Warning(text: String) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        AppIcon(Ic.Warning, pal.danger, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        AppText(text, Modifier.weight(1f), T.label, pal.danger)
    }
}
