package com.capsopasme.toolbox.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import com.capsopasme.toolbox.R
import com.capsopasme.toolbox.core.CoinPose
import com.capsopasme.toolbox.core.CoinToss
import com.capsopasme.toolbox.ui.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** 用着色器画硬币。只有画面需要变化时才执行；静止时没有任何开销。 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class CoinRenderer(source: String, relief: Bitmap) {
    private val shader = RuntimeShader(source)
    private val paint = Paint()

    init {
        // setInputBuffer 而不是 setInputShader：贴图里是法线，不能被当成颜色做色彩空间转换
        shader.setInputBuffer(
            "uRelief",
            BitmapShader(relief, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR },
        )
        shader.setFloatUniform("uTile", relief.height.toFloat())
        val cp = cos(PITCH)
        val sp = sin(PITCH)
        shader.setFloatUniform("uEye", 0f, -DISTANCE * cp, LOOK_Z + DISTANCE * sp)
        shader.setFloatUniform("uRight", 1f, 0f, 0f)
        shader.setFloatUniform("uUp", 0f, sp, cp)
        shader.setFloatUniform("uForward", 0f, cp, -sp)
    }

    fun draw(canvas: android.graphics.Canvas, width: Float, height: Float, pose: CoinPose, dark: Boolean) {
        shader.setFloatUniform("uSize", width, height)
        shader.setFloatUniform("uZoom", min(width, height * 1.3f) * 2.45f)
        shader.setFloatUniform("uDark", if (dark) 1f else 0f)
        shader.setFloatUniform("uPos", pose.x, pose.y, pose.z)
        shader.setFloatUniform("uU", pose.u[0], pose.u[1], pose.u[2])
        shader.setFloatUniform("uV", pose.v[0], pose.v[1], pose.v[2])
        shader.setFloatUniform("uN", pose.n[0], pose.n[1], pose.n[2])
        paint.shader = shader
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    companion object {
        private const val PITCH = 0.977f        // 俯角 56°
        private const val DISTANCE = 9.6f
        private const val LOOK_Z = 0.60f

        fun create(ctx: Context): CoinRenderer {
            val source = ctx.resources.openRawResource(R.raw.coin).use { it.readBytes() }.toString(Charsets.UTF_8)
            val options = BitmapFactory.Options().apply { inScaled = false }
            return CoinRenderer(source, BitmapFactory.decodeResource(ctx.resources, R.drawable.coin_relief, options))
        }
    }
}

/**
 * 立体硬币。[toss] 为 null 时静静躺着；否则按 [seconds] 画出抛掷中的那一刻。
 * 这台设备跑不了着色器时调用 [onUnsupported]。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun Coin3D(
    toss: CoinToss?,
    heads: Boolean,
    seconds: () -> Float,
    onUnsupported: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val dark = LocalPalette.current.dark
    var renderer by remember { mutableStateOf<CoinRenderer?>(null) }
    val pose = remember { CoinPose() }
    LaunchedEffect(Unit) {
        // 解码贴图、编译着色器都不占主线程
        val made = withContext(Dispatchers.Default) { runCatching { CoinRenderer.create(ctx) } }
        renderer = made.getOrNull()
        if (made.isFailure) onUnsupported()
    }
    Canvas(modifier) {
        val r = renderer ?: return@Canvas
        if (toss != null) toss.pose(seconds(), pose) else CoinToss.rest(heads, pose)
        drawIntoCanvas { r.draw(it.nativeCanvas, size.width, size.height, pose, dark) }
    }
}
