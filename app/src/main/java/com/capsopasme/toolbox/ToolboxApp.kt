package com.capsopasme.toolbox

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.capsopasme.toolbox.data.LocalPrefs
import com.capsopasme.toolbox.data.Prefs
import com.capsopasme.toolbox.tools.CompassTool
import com.capsopasme.toolbox.tools.CryptoTool
import com.capsopasme.toolbox.tools.DiceTool
import com.capsopasme.toolbox.tools.HashTool
import com.capsopasme.toolbox.tools.LevelTool
import com.capsopasme.toolbox.tools.ProtractorTool
import com.capsopasme.toolbox.tools.QrGenTool
import com.capsopasme.toolbox.tools.RandomTool
import com.capsopasme.toolbox.tools.RulerTool
import com.capsopasme.toolbox.tools.ScanTool
import com.capsopasme.toolbox.tools.UnitTool
import com.capsopasme.toolbox.tools.ZhTool
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToastHost
import com.capsopasme.toolbox.ui.ToastState
import com.capsopasme.toolbox.ui.pressable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Composable
fun ToolboxApp() {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val toast = remember { ToastState() }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = Tool.fromName(selectedName)
    val homeScroll = rememberScrollState()
    var introDone by rememberSaveable { mutableStateOf(false) }
    val backAnim = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    // 预测性返回：手势过程中让当前工具页跟随缩放，松手提交后顺势退出。
    PredictiveBackHandler(enabled = selected != null) { progress: Flow<BackEventCompat> ->
        try {
            progress.collect { ev -> backAnim.snapTo(ev.progress) }
            selectedName = null
        } catch (e: CancellationException) {
            scope.launch { backAnim.animateTo(0f, tween(200)) }
        }
    }

    CompositionLocalProvider(LocalPrefs provides prefs, LocalToast provides toast::show) {
        Box(Modifier.fillMaxSize().background(pal.bg)) {
            AnimatedContent(
                targetState = selected,
                transitionSpec = {
                    val opening = targetState != null && initialState == null
                    val closing = targetState == null && initialState != null
                    val t: ContentTransform = when {
                        opening -> (fadeIn(tween(220)) + scaleIn(tween(320, easing = EaseOutCubic), initialScale = 0.9f)) togetherWith
                            (fadeOut(tween(160)) + scaleOut(tween(260, easing = EaseOutCubic), targetScale = 1.04f))
                        closing -> (fadeIn(tween(240)) + scaleIn(tween(300, easing = EaseOutCubic), initialScale = 1.04f)) togetherWith
                            (fadeOut(tween(180)) + scaleOut(tween(240, easing = EaseOutCubic), targetScale = 0.92f))
                        else -> fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                    }
                    t.targetContentZIndex = if (closing) -1f else 1f
                    t
                },
                label = "nav",
                modifier = Modifier.fillMaxSize(),
            ) { tool ->
                if (tool == null) {
                    HomeScreen(
                        scroll = homeScroll,
                        playIntro = !introDone,
                        onIntroDone = { introDone = true },
                        onOpen = {
                            scope.launch { backAnim.snapTo(0f) }
                            selectedName = it.name
                        },
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val p = backAnim.value
                                val s = 1f - 0.1f * p
                                scaleX = s
                                scaleY = s
                                alpha = 1f - 0.25f * p
                            },
                    ) {
                        ToolHost(tool, onBack = { selectedName = null })
                    }
                }
            }
            ToastHost(toast)
        }
    }
}

@Composable
private fun ToolHost(tool: Tool, onBack: () -> Unit) {
    when (tool) {
        Tool.Ruler -> RulerTool(onBack)
        Tool.Protractor -> ProtractorTool(onBack)
        Tool.Level -> LevelTool(onBack)
        Tool.Compass -> CompassTool(onBack)
        Tool.QrGen -> QrGenTool(onBack)
        Tool.Scan -> ScanTool(onBack)
        Tool.Zh -> ZhTool(onBack)
        Tool.Crypto -> CryptoTool(onBack)
        Tool.Hash -> HashTool(onBack)
        Tool.Dice -> DiceTool(onBack)
        Tool.Random -> RandomTool(onBack)
        Tool.Unit -> UnitTool(onBack)
    }
}

@Composable
internal fun HomeScreen(
    scroll: ScrollState,
    playIntro: Boolean,
    onIntroDone: () -> Unit,
    onOpen: (Tool) -> Unit,
) {
    val pal = LocalPalette.current
    LaunchedEffect(playIntro) {
        if (playIntro) {
            delay(900)
            onIntroDone()
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(pal.bg)
            .verticalScroll(scroll)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
    ) {
        Spacer(Modifier.height(28.dp))
        AppText("工具箱", style = T.display)
        Spacer(Modifier.height(4.dp))
        AppText("十二件小工具，随手可用", style = T.body, color = pal.textSecondary)
        Spacer(Modifier.height(28.dp))

        var index = 0
        for (group in ToolGroup.entries) {
            AppText(group.title, Modifier.padding(start = 4.dp, bottom = 10.dp), T.section, pal.textSecondary)
            val tools = Tool.entries.filter { it.group == group }
            for (rowTools in tools.chunked(2)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (tool in rowTools) {
                        Box(Modifier.weight(1f)) {
                            ToolTile(tool, index, playIntro, onClick = { onOpen(tool) })
                        }
                        index++
                    }
                    if (rowTools.size == 1) Box(Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun ToolTile(tool: Tool, index: Int, playIntro: Boolean, onClick: () -> Unit) {
    val pal = LocalPalette.current
    // 入场：逐个淡入并上浮，只在首次启动播放。
    val appear = remember { Animatable(if (playIntro) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (appear.value < 1f) {
            delay(index * 45L)
            appear.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 260f))
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val a = appear.value
                alpha = a.coerceIn(0f, 1f)
                translationY = (1f - a) * 24.dp.toPx()
            }
            .clip(RoundedCornerShape(22.dp))
            .background(pal.surface)
            .pressable(pressedScale = 0.96f, onClick = onClick)
            .padding(16.dp),
    ) {
        AppIcon(tool.icon, pal.accent, size = 28.dp)
        Spacer(Modifier.height(22.dp))
        AppText(tool.title, style = T.title, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        AppText(tool.subtitle, style = T.caption, color = pal.textSecondary, maxLines = 1)
    }
}
