package com.capsopasme.toolbox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.Tool
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun AppText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = T.body,
    color: Color = LocalPalette.current.text,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign? = null,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = if (textAlign != null) style.copy(color = color, textAlign = textAlign) else style.copy(color = color),
        maxLines = maxLines,
        overflow = overflow,
    )
}

/** 仪器铭牌式的小标签（等宽、字距拉开）。 */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.textSecondary) {
    AppText(text, modifier, T.eyebrow, color, maxLines = 1)
}

/**
 * 统一的按压反馈：整块元素一起缩小再弹回，无涟漪。
 * 注意要放在 clip / background 之前，这样背景也会跟着缩放。
 */
fun Modifier.pressable(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    onClick: () -> Unit,
): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 560f),
        label = "press",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (enabled) 1f else 0.4f
        }
        .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick)
}

/** 入场：从下方轻轻浮起并淡入（只在首次出现时播放一次）。 */
fun Modifier.riseIn(delayMs: Long = 0L, distance: Dp = 18.dp): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMs > 0L) delay(delayMs)
        a.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 300f))
    }
    graphicsLayer {
        val v = a.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * distance.toPx()
    }
}

/** 悬浮面板的底：半透明的 surface + 发丝描边。 */
@Composable
fun Modifier.panel(radius: Dp = 22.dp, alpha: Float = 0.94f): Modifier {
    val pal = LocalPalette.current
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(pal.surface.copy(alpha = alpha))
        .border(1.dp, pal.hairline, shape)
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = LocalPalette.current
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(pal.surface)
            .border(1.dp, pal.hairline, shape)
            .padding(padding),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    AppText(text, modifier.padding(start = 4.dp, bottom = 8.dp), T.section, LocalPalette.current.textSecondary)
}

@Composable
fun IconBtn(
    icon: Ic,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalPalette.current.text,
    background: Color = Color.Transparent,
    size: Dp = 44.dp,
    iconSize: Dp = 24.dp,
    enabled: Boolean = true,
    outlined: Boolean = false,
) {
    val pal = LocalPalette.current
    Box(
        modifier
            .size(size)
            .pressable(enabled = enabled, pressedScale = 0.88f, onClick = onClick)
            .clip(CircleShape)
            .background(background)
            .then(if (outlined) Modifier.border(1.dp, pal.hairline, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, tint, size = iconSize)
    }
}

@Composable
fun FlatButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    icon: Ic? = null,
    enabled: Boolean = true,
    height: Dp = 54.dp,
) {
    val pal = LocalPalette.current
    val bg = if (primary) pal.accent else pal.surfaceAlt
    val fg = if (primary) pal.onAccent else pal.text
    Row(
        modifier
            .height(height)
            .pressable(enabled = enabled, pressedScale = 0.97f, onClick = onClick)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            AppIcon(icon, fg, size = 20.dp)
            Spacer(Modifier.width(8.dp))
        }
        AppText(text, style = T.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = fg)
    }
}

/** 小号胶囊按钮（次要操作）。 */
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Ic? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val pal = LocalPalette.current
    val bg by animateColorAsState(if (selected) pal.accent else pal.surfaceAlt, tween(180), label = "pillbg")
    val fg by animateColorAsState(if (selected) pal.onAccent else pal.text, tween(180), label = "pillfg")
    Row(
        modifier
            .height(36.dp)
            .pressable(enabled = enabled, pressedScale = 0.92f, onClick = onClick)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            AppIcon(icon, fg, size = 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        AppText(text, style = T.caption.copy(fontSize = 13.sp), color = fg)
    }
}

/** 分段选择：墨色滑块带弹性地滑到选中项，文字颜色同步渐变。 */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pal = LocalPalette.current
    val n = options.size
    val pos by animateFloatAsState(selected.toFloat(), spring(dampingRatio = 0.78f, stiffness = 420f), label = "seg")
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(pal.surfaceAlt)
            .padding(4.dp),
    ) {
        val segW = maxWidth / n
        Box(
            Modifier
                .offset { IntOffset((pos * segW.toPx()).roundToInt(), 0) }
                .width(segW)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(pal.text),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, label ->
                val textColor by animateColorAsState(if (i == selected) pal.bg else pal.textSecondary, tween(180), label = "segText")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    AppText(label, style = T.label, color = textColor)
                }
            }
        }
    }
}

/** 开关：按住时滑块被拉长，松手后带弹性落位。 */
@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val t by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 520f), label = "toggle")
    val grow by animateFloatAsState(if (pressed) 6f else 0f, spring(dampingRatio = 0.7f, stiffness = 700f), label = "toggleGrow")
    Box(
        modifier
            .size(width = 54.dp, height = 32.dp)
            .clip(CircleShape)
            .background(lerp(pal.textTertiary.copy(alpha = 0.35f), pal.accent, t))
            .clickable(interactionSource = src, indication = null) { onChange(!checked) },
    ) {
        Box(
            Modifier
                .offset {
                    val w = 26.dp.toPx() + grow.dp.toPx()
                    IntOffset((3.dp.toPx() + t * (54.dp.toPx() - 6.dp.toPx() - w)).roundToInt(), 3.dp.toPx().roundToInt())
                }
                .size(width = (26f + grow).dp, height = 26.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
fun AppField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Default,
    mono: Boolean = false,
    password: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val pal = LocalPalette.current
    var focused by remember { mutableStateOf(false) }
    val border by animateColorAsState(if (focused) pal.accent else pal.hairline, tween(180), label = "fieldborder")
    val borderW by animateFloatAsState(if (focused) 1.5f else 1f, tween(180), label = "fieldborderW")
    val style = (if (mono) T.mono else T.body).copy(color = pal.text)
    val shape = RoundedCornerShape(18.dp)
    Column(modifier) {
        if (label != null) {
            AppText(label, Modifier.padding(start = 4.dp, bottom = 6.dp), T.caption, if (focused) pal.accent else pal.textSecondary)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(pal.surface)
                .border(borderW.dp, border, shape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused },
                textStyle = style,
                singleLine = singleLine,
                minLines = minLines,
                maxLines = if (singleLine) 1 else maxLines,
                cursorBrush = SolidColor(pal.accent),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) AppText(placeholder, style = style, color = pal.textTertiary)
                        inner()
                    }
                },
            )
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
    }
}

/** 滑块：拖动时滑块放大并出现光晕，每走过 5% 给一下轻刻度。 */
@Composable
fun AppSlider(
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
) {
    val pal = LocalPalette.current
    val haptics = rememberHaptics()
    val latest by rememberUpdatedState(onChange)
    var dragging by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (dragging) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "sliderGrow")
    val frac = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerInput(range) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val r = 12.dp.toPx()
                    var lastStep = -1
                    fun upd(x: Float) {
                        val f = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                        val step = (f * 20f).toInt()
                        if (step != lastStep) {
                            if (lastStep != -1) haptics.tick()
                            lastStep = step
                        }
                        latest(range.start + f * (range.endInclusive - range.start))
                    }
                    dragging = true
                    upd(down.position.x)
                    drag(down.id) {
                        upd(it.position.x)
                        it.consume()
                    }
                    dragging = false
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = 12.dp.toPx()
            val cy = size.height / 2
            val x = r + frac * (size.width - 2 * r)
            val g = grow
            drawLine(pal.textTertiary.copy(alpha = 0.35f), Offset(r, cy), Offset(size.width - r, cy), 4.dp.toPx(), cap = StrokeCap.Round)
            drawLine(pal.accent, Offset(r, cy), Offset(x, cy), 4.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(pal.accent.copy(alpha = 0.16f * g), r + 10.dp.toPx() * g, Offset(x, cy))
            drawCircle(Color.White, r * (1f + 0.12f * g), Offset(x, cy))
            drawCircle(pal.hairline, r * (1f + 0.12f * g), Offset(x, cy), style = Stroke(1.dp.toPx()))
            drawCircle(pal.accent, 5.dp.toPx(), Offset(x, cy))
        }
    }
}

/** 当前正在显示的工具：页头据此显示分类与编号，并取该分类的主色。 */
val LocalToolInfo = staticCompositionLocalOf<Tool?> { null }

/**
 * 标准工具页：顶栏（返回 + 标题 + 自定义操作）+ 内容区。
 * 可滚动时，大标题在内容里，滚过之后顶栏上才淡入小标题，并出现一条发丝线。
 */
@Composable
fun ToolScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = LocalPalette.current
    val tool = LocalToolInfo.current
    val scrollState = rememberScrollState()
    val tag = if (tool != null) tool.group.title + " · " + (tool.ordinal + 1).toString().padStart(2, '0') else null
    Column(
        modifier
            .fillMaxSize()
            .background(pal.bg)
            .statusBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBtn(Ic.Back, onBack, background = pal.surface, outlined = true)
                Spacer(Modifier.width(12.dp))
                if (scroll) {
                    AppText(
                        title,
                        Modifier
                            .weight(1f)
                            .graphicsLayer { alpha = ((scrollState.value - 40.dp.toPx()) / 24.dp.toPx()).coerceIn(0f, 1f) },
                        T.title,
                        maxLines = 1,
                    )
                } else {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                        if (tag != null) Eyebrow(tag, color = pal.accent)
                        AppText(title, style = T.heading, maxLines = 1)
                    }
                }
                actions()
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .graphicsLayer { alpha = (scrollState.value / 8.dp.toPx()).coerceIn(0f, 1f) }
                    .background(pal.hairline),
            )
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .then(if (scroll) Modifier.verticalScroll(scrollState) else Modifier)
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            if (scroll) {
                Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 22.dp)) {
                    if (tag != null) {
                        Eyebrow(tag, color = pal.accent)
                        Spacer(Modifier.height(8.dp))
                    }
                    AppText(title, style = T.pageTitle)
                }
            }
            content()
        }
    }
}

/** 悬浮底栏：墨色底，图标请用 pal.bg 着色（深色模式下自动反相）。 */
@Composable
fun DockBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val pal = LocalPalette.current
    Row(
        modifier
            .riseIn(delayMs = 120L, distance = 28.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(pal.text)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 数字或短语变化时上下“滚动”换字；只适合偶尔变化的内容，不要用在逐帧刷新的读数上。 */
@Composable
fun RollingText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = T.body,
    color: Color = LocalPalette.current.text,
    maxLines: Int = 1,
) {
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        transitionSpec = {
            (slideInVertically(spring(dampingRatio = 0.8f, stiffness = 500f)) { it / 2 } + fadeIn(tween(140))) togetherWith
                (slideOutVertically(tween(160)) { -it / 2 } + fadeOut(tween(100)))
        },
        label = "roll",
    ) { s ->
        AppText(s, style = style, color = color, maxLines = maxLines)
    }
}

/** 自绘底部弹层：遮罩 + 弹性上滑进入；顶部的把手可以向下拖动关闭，返回键同样可关闭。 */
@Composable
fun BottomSheet(visible: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val pal = LocalPalette.current
    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(visible, enter = fadeIn(tween(220)), exit = fadeOut(tween(200))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(pal.scrim)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible,
        modifier = Modifier.fillMaxSize(),
        enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 380f)) { it } + fadeIn(tween(120)),
        exit = slideOutVertically(tween(240, easing = FastOutLinearInEasing)) { it } + fadeOut(tween(200)),
    ) {
        SheetBody(onDismiss, content)
    }
}

@Composable
private fun SheetBody(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val pal = LocalPalette.current
    var dragY by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { d -> dragY = (dragY + d).coerceAtLeast(0f) }
    val threshold = with(LocalDensity.current) { 110.dp.toPx() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = dragY }
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(pal.surface)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Vertical,
                        onDragStopped = { velocity ->
                            if (dragY > threshold || velocity > 1600f) {
                                onDismiss()
                            } else {
                                animate(dragY, 0f, animationSpec = spring(dampingRatio = 0.75f, stiffness = 500f)) { v, _ -> dragY = v }
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(pal.textTertiary.copy(alpha = 0.5f)),
                )
            }
            content()
        }
    }
}

// ---- 轻提示 ----

@Stable
class ToastState {
    var text by mutableStateOf<String?>(null)
        private set
    var token by mutableIntStateOf(0)
        private set

    fun show(message: String) {
        text = message
        token++
    }

    fun clear() {
        text = null
    }
}

val LocalToast = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
fun ToastHost(state: ToastState, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    LaunchedEffect(state.token) {
        if (state.text != null) {
            delay(1700)
            state.clear()
        }
    }
    var last by remember { mutableStateOf("") }
    val current = state.text
    SideEffect { if (current != null) last = current }
    Box(modifier.fillMaxSize().statusBarsPadding().padding(top = 12.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = state.text != null,
            enter = slideInVertically(spring(dampingRatio = 0.7f, stiffness = 420f)) { -it } + fadeIn(tween(160)),
            exit = slideOutVertically(tween(200)) { -it } + fadeOut(tween(160)),
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(pal.text)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(pal.accent))
                Spacer(Modifier.width(10.dp))
                AppText(current ?: last, style = T.label, color = pal.bg)
            }
        }
    }
}
