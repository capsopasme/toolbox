package com.capsopasme.toolbox.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.capsopasme.toolbox.data.findActivity
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.exp

/**
 * 只在界面可见（RESUMED）时注册传感器，离开立刻注销——不会在后台耗电。
 * 返回该传感器是否存在。
 */
@Composable
fun SensorEffect(
    sensorType: Int,
    periodUs: Int = 33_000,
    onAccuracy: ((Int) -> Unit)? = null,
    onEvent: (FloatArray) -> Unit,
): Boolean {
    val context = LocalContext.current
    val sm = remember { context.getSystemService(SensorManager::class.java) }
    val sensor = remember(sensorType) { sm?.getDefaultSensor(sensorType) }
    val currentOnEvent by rememberUpdatedState(onEvent)
    val currentOnAccuracy by rememberUpdatedState(onAccuracy)
    LifecycleResumeEffect(sensor) {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                currentOnEvent(event.values)
                currentOnAccuracy?.invoke(event.accuracy)
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {
                currentOnAccuracy?.invoke(accuracy)
            }
        }
        if (sm != null && sensor != null) sm.registerListener(listener, sensor, periodUs)
        onPauseOrDispose { sm?.unregisterListener(listener) }
    }
    return sensor != null
}

/** 界面当前是否处于 RESUMED（可见且在前台）；后台时用它停掉节拍、计时之类的循环。 */
@Composable
fun rememberResumed(): Boolean {
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    return resumed
}

/**
 * 指数平滑到目标值，逐帧推进；到位后协程挂起，不再占用帧回调（静止时零开销）。
 * 返回值只应在绘制/布局阶段读取，避免触发重组。
 */
@Composable
fun rememberSmooth(tauMs: Float = 90f, eps: Float = 0.01f, target: () -> Float): State<Float> {
    val state: MutableFloatState = remember { mutableFloatStateOf(target()) }
    val t by rememberUpdatedState(target)
    LaunchedEffect(Unit) {
        snapshotFlow { t() }.collectLatest { goal ->
            var last = androidx.compose.runtime.withFrameNanos { it }
            while (abs(goal - state.floatValue) > eps) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                val dt = (now - last) / 1_000_000f
                last = now
                val k = 1f - exp(-dt / tauMs)
                state.floatValue += (goal - state.floatValue) * k
            }
            state.floatValue = goal
        }
    }
    return state
}

/**
 * 同一个窗口上的开关按引用计数：页面切换时，退场页面的 onDispose 可能晚于新页面的设置，
 * 直接置 false 会把新页面的常亮 / 全屏撤掉。
 */
private class Holds {
    private val counts = java.util.WeakHashMap<android.view.View, Int>()

    fun acquire(view: android.view.View): Boolean {
        val n = (counts[view] ?: 0) + 1
        counts[view] = n
        return n == 1
    }

    fun release(view: android.view.View): Boolean {
        val n = (counts[view] ?: 0) - 1
        if (n > 0) counts[view] = n else counts.remove(view)
        return n <= 0
    }
}

private val immersiveHolds = Holds()
private val screenOnHolds = Holds()

/** 沉浸式：隐藏状态栏/导航栏（从边缘滑动可临时呼出），离开时恢复。 */
@Composable
fun ImmersiveEffect(hide: Boolean = true) {
    val view = LocalView.current
    DisposableEffect(hide, view) {
        val window = view.context.findActivity()?.window
        val ctrl: WindowInsetsControllerCompat? = window?.let { WindowCompat.getInsetsController(it, view) }
        if (hide) {
            immersiveHolds.acquire(view)
            ctrl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctrl?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (hide && immersiveHolds.release(view)) ctrl?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** 界面可见期间保持屏幕常亮（水平仪 / 指南针 / 扫码 / 探测）。 */
@Composable
fun KeepScreenOn(on: Boolean = true) {
    val view = LocalView.current
    DisposableEffect(on, view) {
        if (on && screenOnHolds.acquire(view)) view.keepScreenOn = true
        onDispose {
            if (on && screenOnHolds.release(view)) view.keepScreenOn = false
        }
    }
}
