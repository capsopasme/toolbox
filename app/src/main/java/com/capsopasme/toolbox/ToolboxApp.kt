package com.capsopasme.toolbox

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.data.LocalPrefs
import com.capsopasme.toolbox.data.Prefs
import com.capsopasme.toolbox.tools.CircleTool
import com.capsopasme.toolbox.tools.CompassTool
import com.capsopasme.toolbox.tools.CryptoTool
import com.capsopasme.toolbox.tools.DiceTool
import com.capsopasme.toolbox.tools.HashTool
import com.capsopasme.toolbox.tools.LevelTool
import com.capsopasme.toolbox.tools.LightTool
import com.capsopasme.toolbox.tools.MetalTool
import com.capsopasme.toolbox.tools.MeterTool
import com.capsopasme.toolbox.tools.NfcTool
import com.capsopasme.toolbox.tools.PasswordTool
import com.capsopasme.toolbox.tools.ProtractorTool
import com.capsopasme.toolbox.tools.QrGenTool
import com.capsopasme.toolbox.tools.RainTool
import com.capsopasme.toolbox.tools.RandomTool
import com.capsopasme.toolbox.tools.RulerTool
import com.capsopasme.toolbox.tools.ScanTool
import com.capsopasme.toolbox.tools.SpeakerTool
import com.capsopasme.toolbox.tools.SpeedTool
import com.capsopasme.toolbox.tools.TimeTool
import com.capsopasme.toolbox.tools.TunerTool
import com.capsopasme.toolbox.tools.UnitTool
import com.capsopasme.toolbox.tools.ZhTool
import com.capsopasme.toolbox.tools.playLastSound
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.EaseEmphasized
import com.capsopasme.toolbox.ui.EaseEmphasizedIn
import com.capsopasme.toolbox.ui.Eyebrow
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.LocalToolInfo
import com.capsopasme.toolbox.ui.Palette
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToastHost
import com.capsopasme.toolbox.ui.ToastState
import com.capsopasme.toolbox.ui.rememberHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Composable
fun ToolboxApp(request: OpenRequest? = null, onRequestHandled: () -> Unit = {}) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    val prefs = remember { Prefs(ctx) }
    val toast = remember { ToastState() }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = Tool.fromName(selectedName)
    val homeScroll = rememberScrollState()
    var introDone by rememberSaveable { mutableStateOf(false) }
    val origins = remember { HashMap<Tool, Rect>() }
    var origin by remember { mutableStateOf<Rect?>(null) }
    // reveal：0 = 收在首页的色块里，1 = 铺满整个屏幕。
    val reveal = remember { Animatable(if (selected != null) 1f else 0f) }
    val backProgress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun open(tool: Tool) {
        if (selectedName != null) return
        haptics.click()
        origin = origins[tool]
        closing = false
        selectedName = tool.name
        scope.launch {
            backProgress.snapTo(0f)
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(460, easing = EaseEmphasized))
        }
    }

    fun close() {
        if (selectedName == null || closing) return
        closing = true
        scope.launch {
            launch { backProgress.animateTo(0f, tween(320)) }
            reveal.animateTo(0f, tween(380, easing = EaseEmphasizedIn))
            selectedName = null
            backProgress.snapTo(0f)
            closing = false
        }
    }

    // 快捷标签：直接切到那个工具，不播放展开动画；已经在这个工具里就只执行播放
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        if (selectedName != r.tool.name || closing) {
            origin = null
            closing = false
            introDone = true
            selectedName = r.tool.name
            backProgress.snapTo(0f)
            reveal.snapTo(1f)
        }
        if (r.play && r.tool == Tool.Rain && RainPlayer.status != RainPlayer.Status.Playing) playLastSound(ctx, prefs)
        onRequestHandled()
    }

    // 预测性返回：手势过程中整页跟手缩小，松手提交后收回到原来的色块里。
    PredictiveBackHandler(enabled = selected != null && !closing) { progress: Flow<BackEventCompat> ->
        try {
            progress.collect { ev -> backProgress.snapTo(ev.progress) }
            close()
        } catch (e: CancellationException) {
            scope.launch { backProgress.animateTo(0f, tween(220)) }
        }
    }

    CompositionLocalProvider(LocalPrefs provides prefs, LocalToast provides toast::show) {
        Box(Modifier.fillMaxSize().background(pal.bg)) {
            // 首页常驻在下面：工具页展开时它轻轻退后，收回时再回来。
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = reveal.value
                        val s = 1f - 0.06f * p
                        scaleX = s
                        scaleY = s
                        // 被工具页完全盖住后设为全透明，省掉整页首页的绘制
                        alpha = if (p >= 1f && backProgress.value == 0f) 0f else 1f - 0.5f * p
                    }
                    // 盖住时对无障碍服务也隐藏
                    .then(if (selected != null) Modifier.clearAndSetSemantics {} else Modifier),
            ) {
                HomeScreen(
                    scroll = homeScroll,
                    playIntro = !introDone,
                    onIntroDone = { introDone = true },
                    onOpen = { open(it) },
                    origins = origins,
                )
            }
            if (selected != null) {
                ToolLayer(
                    tool = selected,
                    origin = origin,
                    reveal = { reveal.value },
                    back = { backProgress.value },
                    onBack = { close() },
                )
            }
            ToastHost(toast)
        }
    }
}

/** 工具页：从首页色块的位置和圆角展开到全屏（先是色块的颜色，随后内容淡入）。 */
@Composable
private fun ToolLayer(
    tool: Tool,
    origin: Rect?,
    reveal: () -> Float,
    back: () -> Float,
    onBack: () -> Unit,
) {
    val base = LocalPalette.current
    val pal = remember(base, tool) { base.withHue(tool.group.hue) }
    CompositionLocalProvider(LocalPalette provides pal, LocalToolInfo provides tool) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = reveal()
                    val b = back()
                    val s = 1f - 0.10f * b
                    scaleX = s
                    scaleY = s
                    clip = p < 1f || b > 0f
                    shape = RevealShape(origin, p, 26.dp.toPx() + 22.dp.toPx() * b)
                }
                // 工具页盖在首页上面：吃掉触摸，免得点空白处穿透到下面的色块
                .pointerInput(Unit) {},
        ) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (reveal() >= 1f) 0f else 1f }.background(pal.tint))
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = ((reveal() - 0.18f) / 0.42f).coerceIn(0f, 1f) }
                    .background(pal.bg),
            ) {
                ToolHost(tool, onBack)
            }
        }
    }
}

/** 从 [from]（首页色块）按 [p] 的进度扩张到铺满整个图层，圆角同步收到 0。 */
private class RevealShape(private val from: Rect?, private val p: Float, private val cornerPx: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val f = from ?: Rect(size.width / 2f - 60f, size.height / 2f - 60f, size.width / 2f + 60f, size.height / 2f + 60f)
        val t = p.coerceIn(0f, 1f)
        val l = f.left * (1f - t)
        val tp = f.top * (1f - t)
        val r = f.right + (size.width - f.right) * t
        val b = f.bottom + (size.height - f.bottom) * t
        val rad = cornerPx * (1f - t)
        return Outline.Rounded(RoundRect(l, tp, r, b, rad, rad))
    }
}

@Composable
private fun ToolHost(tool: Tool, onBack: () -> Unit) {
    when (tool) {
        Tool.Ruler -> RulerTool(onBack)
        Tool.Protractor -> ProtractorTool(onBack)
        Tool.Level -> LevelTool(onBack)
        Tool.Compass -> CompassTool(onBack)
        Tool.Metal -> MetalTool(onBack)
        Tool.Light -> LightTool(onBack)
        Tool.QrGen -> QrGenTool(onBack)
        Tool.Scan -> ScanTool(onBack)
        Tool.Rain -> RainTool(onBack)
        Tool.Speaker -> SpeakerTool(onBack)
        Tool.Zh -> ZhTool(onBack)
        Tool.Crypto -> CryptoTool(onBack)
        Tool.Password -> PasswordTool(onBack)
        Tool.Time -> TimeTool(onBack)
        Tool.Hash -> HashTool(onBack)
        Tool.Dice -> DiceTool(onBack)
        Tool.Random -> RandomTool(onBack)
        Tool.Unit -> UnitTool(onBack)
        Tool.Speed -> SpeedTool(onBack)
        Tool.Nfc -> NfcTool(onBack)
        Tool.Tuner -> TunerTool(onBack)
        Tool.Meter -> MeterTool(onBack)
        Tool.Circle -> CircleTool(onBack)
    }
}

// ───────────────────────── 首页 ─────────────────────────

/** 错落的版面：4 个一组时「通栏 / 双列 / 通栏」，其余两两并排。 */
private fun bento(tools: List<Tool>): List<List<Tool>> =
    if (tools.size == 4) listOf(listOf(tools[0]), listOf(tools[1], tools[2]), listOf(tools[3])) else tools.chunked(2)

@Composable
internal fun HomeScreen(
    scroll: ScrollState,
    playIntro: Boolean,
    onIntroDone: () -> Unit,
    onOpen: (Tool) -> Unit,
    origins: MutableMap<Tool, Rect>? = null,
) {
    val pal = LocalPalette.current
    LaunchedEffect(playIntro) {
        if (playIntro) {
            delay(1000)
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
            .padding(bottom = 32.dp),
    ) {
        HomeHeader(scroll, playIntro)
        Spacer(Modifier.height(32.dp))

        var index = 0
        for ((gi, group) in ToolGroup.entries.withIndex()) {
            val tools = Tool.entries.filter { it.group == group }
            val accent = remember(pal, group) { pal.withHue(group.hue).accent }
            GroupHeader(gi, group.title, tools.size, accent)
            for (rowTools in bento(tools)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (tool in rowTools) {
                        Box(Modifier.weight(1f)) {
                            ToolTile(tool, index, rowTools.size == 1, playIntro, origins, onOpen)
                        }
                        index++
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun HomeHeader(scroll: ScrollState, playIntro: Boolean) {
    val pal = LocalPalette.current
    val appear = remember { Animatable(if (playIntro) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (appear.value < 1f) appear.animateTo(1f, tween(760, easing = EaseEmphasized))
    }
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = scroll.value.toFloat()
                val a = appear.value
                // 向上滚动时标题比内容慢一点离开，同时渐隐
                translationY = s * 0.38f + (1f - a) * 20.dp.toPx()
                alpha = (1f - s / 420f).coerceIn(0f, 1f) * a.coerceIn(0f, 1f)
            },
    ) {
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("TOOLBOX")
            Eyebrow(Tool.entries.size.toString().padStart(2, '0') + " TOOLS")
        }
        Spacer(Modifier.height(18.dp))
        AppText("工具箱", style = T.hero)
        Spacer(Modifier.height(6.dp))
        AppText("二十三件小工具，随手可用", style = T.body, color = pal.textSecondary)
        Spacer(Modifier.height(24.dp))
        TickStrip(scroll)
    }
}

/** 一条刻度尺：墨色刻度 + 一根珊瑚色游标，游标位置就是首页的滚动进度。 */
@Composable
private fun TickStrip(scroll: ScrollState) {
    val pal = LocalPalette.current
    Canvas(Modifier.fillMaxWidth().height(28.dp)) {
        val step = 7.dp.toPx()
        val n = (size.width / step).toInt()
        val major = pal.text
        val minor = pal.textTertiary
        for (i in 0..n) {
            val x = i * step
            val isMajor = i % 5 == 0
            drawLine(
                if (isMajor) major else minor,
                Offset(x, 0f),
                Offset(x, if (isMajor) 14.dp.toPx() else 8.dp.toPx()),
                1.dp.toPx(),
            )
        }
        val mx = scroll.maxValue
        val frac = if (mx <= 0 || mx == Int.MAX_VALUE) 0f else (scroll.value.toFloat() / mx).coerceIn(0f, 1f)
        val cx = frac * size.width
        drawLine(pal.accent, Offset(cx, 0f), Offset(cx, 24.dp.toPx()), 2.dp.toPx(), cap = StrokeCap.Round)
    }
}

@Composable
private fun GroupHeader(index: Int, title: String, count: Int, accent: Color) {
    val pal = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 2.dp).padding(bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Eyebrow((index + 1).toString().padStart(2, '0'), color = accent)
        Spacer(Modifier.width(10.dp))
        AppText(title, style = T.label, maxLines = 1)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(pal.hairline))
        Spacer(Modifier.width(12.dp))
        Eyebrow(count.toString().padStart(2, '0'))
    }
}

@Composable
private fun IconBadge(tool: Tool, pal: Palette) {
    Box(
        Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(pal.accent),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(tool.icon, pal.onAccent, size = 26.dp)
    }
}

@Composable
private fun ToolTile(
    tool: Tool,
    index: Int,
    wide: Boolean,
    playIntro: Boolean,
    origins: MutableMap<Tool, Rect>?,
    onOpen: (Tool) -> Unit,
) {
    val base = LocalPalette.current
    val pal = remember(base, tool) { base.withHue(tool.group.hue) }
    // 入场：逐个浮起并淡入，只在首次启动播放。
    val appear = remember { Animatable(if (playIntro) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (appear.value < 1f) {
            delay(index * 55L)
            appear.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 240f))
        }
    }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.6f, stiffness = 520f), label = "tilePress")
    val bg by animateColorAsState(if (pressed) lerp(pal.tint, pal.accent, 0.12f) else pal.tint, tween(120), label = "tileBg")
    // 只记下布局坐标的引用，点击时才取当时的位置（滚动中位置会变，不能提前存）。
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val num = (tool.ordinal + 1).toString().padStart(2, '0')

    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val a = appear.value.coerceIn(0f, 1f)
                alpha = a
                translationY = (1f - a) * 28.dp.toPx()
                val s = press * (0.92f + 0.08f * a)
                scaleX = s
                scaleY = s
            }
            .onGloballyPositioned { holder[0] = it }
            .clip(RoundedCornerShape(26.dp))
            .background(bg)
            .clickable(interactionSource = src, indication = null) {
                val c = holder[0]
                if (origins != null && c != null && c.isAttached) origins[tool] = c.boundsInRoot()
                onOpen(tool)
            },
    ) {
        // 水印：放大的线条图标从角落探出来，只是淡淡的一层底纹
        Box(Modifier.matchParentSize()) {
            AppIcon(
                tool.icon,
                pal.accent.copy(alpha = 0.10f),
                Modifier
                    .align(if (wide) Alignment.CenterEnd else Alignment.BottomEnd)
                    .requiredSize(116.dp)
                    .offset(x = 34.dp, y = if (wide) 0.dp else 34.dp),
                size = 116.dp,
            )
        }
        if (wide) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(tool, pal)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    AppText(tool.title, style = T.tileTitle, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    AppText(tool.subtitle, style = T.caption, color = pal.textSecondary, maxLines = 1)
                }
                Spacer(Modifier.width(10.dp))
                Eyebrow(num, color = pal.textSecondary)
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    IconBadge(tool, pal)
                    Spacer(Modifier.weight(1f))
                    Eyebrow(num, color = pal.textSecondary)
                }
                Spacer(Modifier.height(22.dp))
                AppText(tool.title, style = T.tileTitle, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                // 中西文字体行高不同：给副标题一个下限，并排两张卡片才一样高
                val subtitleMin = with(LocalDensity.current) { 18.sp.toDp() }
                AppText(tool.subtitle, Modifier.heightIn(min = subtitleMin), T.caption, pal.textSecondary, maxLines = 1)
            }
        }
    }
}
