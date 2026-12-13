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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.capsopasme.toolbox.data.findActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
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
 * 目标在推进途中改变时不重启动画，下一帧直接朝新目标走（传感器更新比屏幕帧率慢，重启会丢帧）。
 * 返回值只应在绘制/布局阶段读取，避免触发重组。
 */
@Composable
fun rememberSmooth(tauMs: Float = 90f, eps: Float = 0.01f, target: () -> Float): State<Float> {
    val state: MutableFloatState = remember { mutableFloatStateOf(target()) }
    val t by rememberUpdatedState(target)
    LaunchedEffect(Unit) {
        snapshotFlow { t() }.conflate().collect {
            var last = 0L
            while (true) {
                val goal = t()
                if (!goal.isFinite() || abs(goal - state.floatValue) <= eps) {
                    if (goal.isFinite()) state.floatValue = goal
                    break
                }
                withFrameNanos { now ->
                    // 从静止醒来的第一帧没有上一帧时间，按一帧 16ms 算
                    val dt = if (last == 0L) 16f else (now - last) / 1_000_000f
                    last = now
                    state.floatValue += (goal - state.floatValue) * (1f - exp(-dt / tauMs))
                }
            }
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

/** 界面可见期间保持屏幕常亮。长时间盯着看的测量类页面用 [KeepScreenOnWhileActive]。 */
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

private const val IDLE_SCREEN_MS = 180_000L

/**
 * 同 [KeepScreenOn]，但 [activity] 长时间没变（手机被放下忘了）就放手，交还给系统的熄屏时间。
 * [activity] 一变就重新计时；[busy] 为 true 时不计时。
 */
@Composable
fun KeepScreenOnWhileActive(activity: Any, on: Boolean = true, busy: Boolean = false, timeoutMs: Long = IDLE_SCREEN_MS) {
    var idle by remember { mutableStateOf(false) }
    val resumed = rememberResumed()
    LaunchedEffect(activity, busy, resumed) {
        idle = false
        if (!busy) {
            delay(timeoutMs)
            idle = true
        }
    }
    KeepScreenOn(on && !idle)
}

/** 读数离上次的基准超过 [threshold] 就记一次“动了”；[count] 用来给 [KeepScreenOnWhileActive] 续时。 */
class ChangeCounter(private val threshold: Float) {
    private var x0 = 0f
    private var y0 = 0f
    private var z0 = 0f

    var count by mutableIntStateOf(0)
        private set

    fun feed(x: Float, y: Float = 0f, z: Float = 0f) {
        if (count == 0 || abs(x - x0) > threshold || abs(y - y0) > threshold || abs(z - z0) > threshold) {
            x0 = x
            y0 = y
            z0 = z
            count++
        }
    }
}
