package com.capsopasme.toolbox.tools

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.capsopasme.toolbox.core.Links
import com.capsopasme.toolbox.core.QrDecoder
import com.capsopasme.toolbox.core.UrlInfo
import com.capsopasme.toolbox.data.LocalPrefs
import com.capsopasme.toolbox.data.copyToClipboard
import com.capsopasme.toolbox.data.openInBrowser
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.BottomSheet
import com.capsopasme.toolbox.ui.panel
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.IconBtn
import com.capsopasme.toolbox.ui.KeepScreenOn
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.Toggle
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberResumed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min

/** 逐帧解码：只取亮度平面，裁中间 80%，约 9 帧/秒，其余帧直接丢弃。 */
private class QrAnalyzer(private val onFound: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val live = QrDecoder.Live()
    private var last = 0L
    private var buf = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - last < 110L) return
            last = now
            val plane = image.planes[0]
            val rowStride = plane.rowStride
            val w = image.width
            val h = image.height
            val bb = plane.buffer
            val n = bb.remaining()
            if (buf.size < n) buf = ByteArray(n)
            bb.get(buf, 0, n)
            val cw = (w * 0.8f).toInt()
            val ch = (h * 0.8f).toInt()
            val sideways = image.imageInfo.rotationDegrees % 180 != 0
            live.decodeFrame(buf, rowStride, h, (w - cw) / 2, (h - ch) / 2, cw, ch, sideways)
                ?.let { if (it.isNotEmpty()) onFound(it) }
        } catch (_: Throwable) {
            // 单帧失败不影响后续帧
        } finally {
            image.close()
        }
    }
}

private fun decodeUri(ctx: Context, uri: Uri): String? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val opts = BitmapFactory.Options().apply { inSampleSize = QrDecoder.sampleSize(bounds.outWidth, bounds.outHeight) }
    val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    if (bmp == null) {
        null
    } else {
        val width = bmp.width
        val height = bmp.height
        val px = IntArray(width * height)
        try {
            bmp.getPixels(px, 0, width, 0, 0, width, height)
        } finally {
            bmp.recycle()      // 解码要花一阵子，位图先还掉
        }
        QrDecoder.decodeImage(px, width, height)
    }
} catch (_: Throwable) {
    null
}

@Composable
fun ScanTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val prefs = LocalPrefs.current
    val toast = LocalToast.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val resumed = rememberResumed()

    val hasCamera = remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        asked = true
    }
    // 从系统设置回来后重新检查权限
    LifecycleResumeEffect(Unit) {
        granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) { if (!granted && hasCamera) permLauncher.launch(Manifest.permission.CAMERA) }

    var result by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf("") }
    var opened by remember { mutableStateOf(false) }
    var autoOpen by remember { mutableStateOf(prefs.scanAutoOpen) }
    var torch by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var idle by remember { mutableStateOf(false) }
    // 离开页面后，已经排进主线程队列的识别结果要丢掉，不能再弹浏览器
    val alive = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) {
        alive[0] = true
        onDispose { alive[0] = false }
    }
    // 切到后台相机会关、手电随之熄灭，按钮状态一并复位
    LifecycleResumeEffect(Unit) { onPauseOrDispose { torch = false } }
    // 只在还在找码时常亮；两分钟扫不到就交还给系统的熄屏时间
    LaunchedEffect(result, resumed) {
        idle = false
        delay(120_000)
        idle = true
    }

    val onFound by rememberUpdatedState { text: String ->
        if (alive[0] && result == null) {
            result = text
            shown = text
            opened = false
            haptics.confirm()
            val info = Links.parse(text)
            if (info != null && autoOpen && !info.suspicious) {
                opened = openInBrowser(ctx, info.url)
                if (!opened) toast("没有可用的浏览器")
            }
        }
    }

    val camActive = granted && hasCamera
    val scanning = result == null && !picking
    KeepScreenOn(camActive && result == null && !idle)
    val main = remember { Handler(Looper.getMainLooper()) }
    val executor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember { QrAnalyzer { t -> main.post { onFound(t) } } }
    val camController = remember {
        LifecycleCameraController(ctx).apply {
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
        }
    }
    // 声明在前 → 释放在后：等分析器摘掉、相机解绑后再关线程池
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }
    DisposableEffect(camActive) {
        if (camActive) camController.bindToLifecycle(owner)
        onDispose {
            camController.clearImageAnalysisAnalyzer()
            camController.unbind()
        }
    }
    DisposableEffect(camActive, scanning) {
        if (camActive && scanning) camController.setImageAnalysisAnalyzer(executor, analyzer) else camController.clearImageAnalysisAnalyzer()
        onDispose { }
    }
    DisposableEffect(camActive, torch) {
        if (camActive) try { camController.enableTorch(torch) } catch (_: Throwable) { }
        onDispose { }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.Default) { decodeUri(ctx, uri) }
                if (text != null) onFound(text) else { haptics.reject(); toast("未识别到二维码") }
                picking = false
            }
        } else {
            picking = false
        }
    }

    Box(Modifier.fillMaxSize().background(if (camActive) Color.Black else pal.bg)) {
        if (camActive) {
            AndroidView(
                factory = { c ->
                    PreviewView(c).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        this.controller = camController
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            Viewfinder(found = result != null)
        } else {
            PermissionPanel(
                hasCamera = hasCamera,
                asked = asked,
                onRequest = { permLauncher.launch(Manifest.permission.CAMERA) },
                onSettings = {
                    try {
                        ctx.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (_: Exception) { }
                },
            )
        }

        // 顶部操作
        val btnBg = if (camActive) Color.Black.copy(alpha = 0.38f) else Color.Transparent
        val btnTint = if (camActive) Color.White else pal.text
        Row(
            Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(Ic.Back, onBack, tint = btnTint, background = btnBg)
            Spacer(Modifier.weight(1f))
            if (camActive) {
                IconBtn(Ic.Torch, { torch = !torch; haptics.click() }, tint = if (torch) pal.accent else btnTint, background = btnBg)
                Spacer(Modifier.width(8.dp))
            }
            IconBtn(Ic.Image, {
                picking = true
                try {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } catch (_: ActivityNotFoundException) {
                    picking = false
                    toast("系统里没有能选图片的应用")
                }
            }, tint = btnTint, background = btnBg)
        }

        // 底部：自动跳转开关
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 24.dp), contentAlignment = Alignment.BottomCenter) {
            Row(
                Modifier
                    .panel(26.dp)
                    .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppText("扫到链接自动打开浏览器", style = T.label)
                Spacer(Modifier.width(14.dp))
                Toggle(autoOpen, { autoOpen = it; prefs.scanAutoOpen = it; haptics.tick() })
            }
        }

        BottomSheet(visible = result != null, onDismiss = { result = null; opened = false }) {
            ResultSheet(
                text = shown,
                opened = opened,
                onCopy = { haptics.click(); toast(if (copyToClipboard(ctx, shown)) "已复制" else "内容过长，复制失败") },
                onOpen = { url ->
                    if (openInBrowser(ctx, url)) opened = true else toast("没有可用的浏览器")
                },
                onContinue = { result = null; opened = false },
            )
        }
    }
}

@Composable
private fun Viewfinder(found: Boolean) {
    val pal = LocalPalette.current
    val color by animateColorAsState(if (found) pal.success else Color.White, tween(200), label = "vf")
    // 识别到时取景框向内“咬合”一下
    val lock by androidx.compose.animation.core.animateFloatAsState(
        if (found) 1f else 0f,
        androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 300f),
        label = "vfLock",
    )
    Canvas(Modifier.fillMaxSize()) {
        val side = min(size.width, size.height) * (0.64f - 0.04f * lock)
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f - 24.dp.toPx()
        val r = 28.dp.toPx()
        // 四周压暗，中间留出取景框
        val scrim = Color.Black.copy(alpha = 0.45f)
        drawRect(scrim, Offset.Zero, GSize(size.width, top))
        drawRect(scrim, Offset(0f, top + side), GSize(size.width, size.height - top - side))
        drawRect(scrim, Offset(0f, top), GSize(left, side))
        drawRect(scrim, Offset(left + side, top), GSize(size.width - left - side, side))
        // 四个圆角折线
        val arm = 34.dp.toPx()
        val sw = 4.dp.toPx()
        val p = Path()
        fun corner(cx: Float, cy: Float, dx: Float, dy: Float) {
            p.moveTo(cx + dx * (r + arm), cy)
            p.lineTo(cx + dx * r, cy)
            p.quadraticTo(cx, cy, cx, cy + dy * r)
            p.lineTo(cx, cy + dy * (r + arm))
        }
        corner(left, top, 1f, 1f)
        corner(left + side, top, -1f, 1f)
        corner(left, top + side, 1f, -1f)
        corner(left + side, top + side, -1f, -1f)
        drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun PermissionPanel(hasCamera: Boolean, asked: Boolean, onRequest: () -> Unit, onSettings: () -> Unit) {
    val pal = LocalPalette.current
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AppText(
            if (!hasCamera) "此设备没有相机" else "需要相机权限才能扫码",
            style = T.heading,
        )
        Spacer(Modifier.height(8.dp))
        AppText(
            if (!hasCamera) "仍可点击右上角从相册选择二维码图片。"
            else "画面只在本机识别，不会保存或上传。也可点击右上角从相册选图。",
            style = T.caption,
            color = pal.textSecondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (hasCamera) {
            Spacer(Modifier.height(20.dp))
            if (asked) FlatButton("打开系统设置", onSettings, Modifier.fillMaxWidth()) else FlatButton("授权相机", onRequest, Modifier.fillMaxWidth())
            if (asked) {
                Spacer(Modifier.height(10.dp))
                FlatButton("重新请求", onRequest, Modifier.fillMaxWidth(), primary = false)
            }
        }
    }
}

@Composable
internal fun ResultSheet(
    text: String,
    opened: Boolean,
    onCopy: () -> Unit,
    onOpen: (String) -> Unit,
    onContinue: () -> Unit,
) {
    val pal = LocalPalette.current
    val info: UrlInfo? = remember(text) { Links.parse(text) }
    AppText("扫描结果", style = T.section, color = pal.textSecondary)
    Spacer(Modifier.height(10.dp))
    if (info != null) {
        AppText(info.host, style = T.heading, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        AppText(info.url, style = T.caption, color = pal.textSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis)
        for (w in info.warnings) {
            Spacer(Modifier.height(6.dp))
            AppText(
                when (w) {
                    UrlInfo.Warning.UserInfo -> "网址里带有账号信息，是常见的钓鱼手法，已阻止自动打开"
                    UrlInfo.Warning.Idn -> "域名含非英文字符，可能是仿冒域名，已阻止自动打开"
                    UrlInfo.Warning.Insecure -> "未加密的 HTTP 链接"
                },
                style = T.caption,
                color = pal.danger,
            )
        }
        if (opened) {
            Spacer(Modifier.height(6.dp))
            AppText("已在浏览器中打开", style = T.caption, color = pal.success)
        }
    } else {
        AppCard(padding = 14.dp) {
            Column(Modifier.height(140.dp).verticalScroll(rememberScrollState())) {
                AppText(text, style = T.mono)
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FlatButton("复制", onCopy, Modifier.weight(1f), primary = false, icon = Ic.Copy)
        if (info != null) {
            FlatButton("打开浏览器", { onOpen(info.url) }, Modifier.weight(1f), icon = Ic.Link)
        } else {
            FlatButton("继续扫描", onContinue, Modifier.weight(1f), icon = Ic.Scan)
        }
    }
    if (info != null) {
        Spacer(Modifier.height(10.dp))
        FlatButton("继续扫描", onContinue, Modifier.fillMaxWidth(), primary = false, icon = Ic.Scan)
    }
    Spacer(Modifier.height(4.dp))
}
