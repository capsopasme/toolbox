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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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

/** 沉浸式：隐藏状态栏/导航栏（从边缘滑动可临时呼出），离开时恢复。 */
@Composable
fun ImmersiveEffect(hide: Boolean = true) {
    val view = LocalView.current
    DisposableEffect(hide, view) {
        val window = view.context.findActivity()?.window
        val ctrl: WindowInsetsControllerCompat? = window?.let { WindowCompat.getInsetsController(it, view) }
        if (hide) {
            ctrl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctrl?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { ctrl?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** 界面可见期间保持屏幕常亮（水平仪 / 指南针 / 扫码）。 */
@Composable
fun KeepScreenOn(on: Boolean = true) {
    val view = LocalView.current
    DisposableEffect(on, view) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}
