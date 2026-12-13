package com.capsopasme.toolbox.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.location.GnssStatusCompat
import androidx.core.location.LocationManagerCompat
import com.capsopasme.toolbox.core.Fix
import com.capsopasme.toolbox.core.Fmt
import com.capsopasme.toolbox.core.SpeedUnit
import com.capsopasme.toolbox.core.Trip
import com.capsopasme.toolbox.data.rememberIntPref
import com.capsopasme.toolbox.ui.AppCard
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.KeepScreenOnWhileActive
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.Segmented
import com.capsopasme.toolbox.ui.T
import com.capsopasme.toolbox.ui.ToolScaffold
import com.capsopasme.toolbox.ui.rememberHaptics
import com.capsopasme.toolbox.ui.rememberResumed
import com.capsopasme.toolbox.ui.rememberSmooth
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val STALE_FIX_NANOS = 10_000_000_000L

/** 行程统计只放在进程内存里：离开速度页再回来还在，应用进程结束即清掉。 */
internal object TripStore {
    val trip = Trip()
}

private data class Reading(
    val speed: Double?,
    val max: Double,
    val average: Double,
    val distance: Double,
    val movingMs: Long,
    val accuracy: Float?,
    val bearing: Float?,
)

private fun read(trip: Trip, accuracy: Float?, bearing: Float?) =
    Reading(trip.speed, trip.maxSpeed, trip.averageSpeed, trip.distance, trip.movingMs, accuracy, bearing)

/** 表盘满量程：按单位取一组整数档，超过就换下一档。 */
private fun dialMax(unit: SpeedUnit, top: Double): Int {
    val steps = when (unit) {
        SpeedUnit.Kmh -> intArrayOf(60, 120, 240, 480, 1200)
        SpeedUnit.Mph -> intArrayOf(40, 80, 160, 320, 800)
        SpeedUnit.Knot -> intArrayOf(30, 60, 120, 260, 700)
        SpeedUnit.Ms -> intArrayOf(20, 40, 80, 160, 340)
    }
    return steps.firstOrNull { top <= it } ?: steps.last()
}

@Composable
fun SpeedTool(onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    val resumed = rememberResumed()
    val trip = TripStore.trip

    val lm = remember { ctx.getSystemService(LocationManager::class.java) }
    val hasGps = remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS) && lm != null }
    if (!hasGps) {
        ToolScaffold("速度表", onBack, scroll = false) {
            NoticePanel(Ic.Pin, "此设备没有 GPS", "速度表需要卫星定位。")
        }
        return
    }

    val access = rememberAccess(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val fine = Manifest.permission.ACCESS_FINE_LOCATION in access.granted

    var unitIndex by rememberIntPref("speed_unit", 0)
    var enabled by remember { mutableStateOf(true) }
    var reading by remember { mutableStateOf(read(trip, null, null)) }
    var lastFixAt by remember { mutableLongStateOf(0L) }
    var lost by remember { mutableStateOf(false) }
    var used by remember { mutableIntStateOf(0) }
    var visible by remember { mutableIntStateOf(0) }

    val active = fine && resumed
    DisposableEffect(active) {
        val stop = if (active && lm != null) {
            listen(
                lm = lm,
                executor = ContextCompat.getMainExecutor(ctx),
                onEnabled = {
                    enabled = it
                    if (!it) {
                        trip.pause()
                        reading = read(trip, null, null)
                        lastFixAt = 0
                    }
                },
                onFix = fix@{ loc ->
                    // 系统偶尔会先补发一个缓存点：太旧的不算
                    if (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos > STALE_FIX_NANOS) return@fix
                    val accuracy = if (loc.hasAccuracy()) loc.accuracy else null
                    trip.add(
                        Fix(
                            timeMs = loc.elapsedRealtimeNanos / 1_000_000,
                            lat = loc.latitude,
                            lon = loc.longitude,
                            accuracy = accuracy,
                            speed = if (loc.hasSpeed()) loc.speed else null,
                            speedAccuracy = if (loc.hasSpeedAccuracy()) loc.speedAccuracyMetersPerSecond else null,
                        ),
                    )
                    lastFixAt = SystemClock.elapsedRealtime()
                    lost = false
                    reading = read(trip, accuracy, if (loc.hasBearing()) loc.bearing else null)
                },
                onSatellites = { inFix, total -> used = inFix; visible = total },
            )
        } else {
            null
        }
        onDispose {
            if (stop != null) {
                stop()
                // 离开期间没在定位，回来后不能把这段位移算进去
                trip.pause()
                reading = read(trip, null, null)
                lastFixAt = 0
                lost = false
                used = 0
                visible = 0
            }
        }
    }
    // 连续几秒没有新点：当作信号丢失，不能让旧速度一直挂着
    LaunchedEffect(active, lastFixAt) {
        if (!active || lastFixAt == 0L) return@LaunchedEffect
        delay(4_000)
        lost = true
        reading = reading.copy(speed = null, bearing = null)
    }
    // 在动就一直亮；停着超过十分钟（多半是忘了关）交还给系统熄屏
    KeepScreenOnWhileActive(Unit, on = active && enabled, busy = (reading.speed ?: 0.0) > 0.8, timeoutMs = 600_000L)

    val unit = SpeedUnit.entries.getOrElse(unitIndex) { SpeedUnit.Kmh }
    val speed = reading.speed?.let { unit.speed(it) }
    val full = dialMax(unit, maxOf(speed ?: 0.0, unit.speed(reading.max)))
    val needle = rememberSmooth(tauMs = 250f, eps = 0.002f) { ((speed ?: 0.0) / full).toFloat().coerceIn(0f, 1f) }

    ToolScaffold("速度表", onBack, scroll = false) {
        if (!fine) {
            if (access.granted.isNotEmpty()) {
                NoticePanel(
                    Ic.Pin,
                    "需要“精确位置”",
                    "现在只给了大致位置，算不出速度。系统不再弹框时，请在权限设置里打开“使用确切位置”。",
                    action = "授予精确位置",
                    onAction = access.request,
                    secondary = "打开系统设置",
                    onSecondary = { openAppSettings(ctx) },
                )
            } else {
                AccessPanel(access, Ic.Pin, "需要定位权限", "只在本页打开时用 GPS 计算速度和里程，位置不保存、不上传。")
            }
            return@ToolScaffold
        }
        if (!enabled) {
            NoticePanel(
                Ic.Pin,
                "定位服务已关闭",
                "打开系统的定位开关后返回本页。",
                action = "打开定位设置",
                onAction = { openSettings(ctx, Settings.ACTION_LOCATION_SOURCE_SETTINGS) },
            )
            return@ToolScaffold
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(1f).padding(8.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = 16.dp.toPx()
                    val tl = Offset(w / 2, w / 2)
                    val sz = Size(size.width - w, size.height - w)
                    val stroke = Stroke(w, cap = StrokeCap.Round)
                    drawArc(pal.surfaceAlt, 135f, 270f, false, tl, sz, style = stroke)
                    val v = needle.value
                    if (v > 0.001f) drawArc(pal.accent, 135f, 270f * v, false, tl, sz, style = stroke)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AppText(
                        when {
                            speed == null -> "—"
                            unit == SpeedUnit.Ms -> Fmt.fixed(speed, 1)
                            else -> speed.roundToInt().toString()
                        },
                        style = T.bigNumber.copy(fontSize = 92.sp, lineHeight = 104.sp),
                        maxLines = 1,
                    )
                    AppText(unit.label, style = T.title, color = pal.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    val heading = reading.bearing?.takeIf { (reading.speed ?: 0.0) >= 1.0 }
                    AppText(
                        heading?.let { "朝${Trip.direction(it)} ${it.roundToInt() % 360}°" } ?: "满量程 $full",
                        style = T.label,
                        color = if (heading != null) pal.accent else pal.textTertiary,
                    )
                }
            }
        }
        val accuracy = reading.accuracy
        val satellites = if (visible > 0) " · 卫星 $used/$visible" else ""
        val weak = accuracy != null && accuracy > Trip.MAX_ACCURACY
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(Ic.Pin, if (lost || weak) pal.danger else pal.textSecondary, size = 16.dp)
            AppText(
                when {
                    lost -> "信号丢失$satellites"
                    accuracy == null -> "正在定位，到室外开阔处更快$satellites"
                    weak -> "信号弱，精度 ±${accuracy.roundToInt()} m$satellites"
                    else -> "精度 ±${accuracy.roundToInt()} m$satellites"
                },
                Modifier.padding(start = 6.dp),
                T.numberSmall,
                if (lost || weak) pal.danger else pal.textSecondary,
            )
        }
        AppCard(padding = 12.dp) {
            Row(Modifier.fillMaxWidth()) {
                SpeedStat("最高 ${unit.label}", Fmt.fixed(unit.speed(reading.max), 1), Modifier.weight(1f))
                SpeedStat("平均 ${unit.label}", Fmt.fixed(unit.speed(reading.average), 1), Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                SpeedStat("里程 ${unit.distanceLabel}", Fmt.fixed(unit.distance(reading.distance), 2), Modifier.weight(1f))
                SpeedStat("行进时间", Trip.duration(reading.movingMs), Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        Segmented(SpeedUnit.entries.map { it.label }, unitIndex, { unitIndex = it; haptics.tick() })
        Spacer(Modifier.height(10.dp))
        FlatButton(
            "行程清零",
            {
                trip.reset()
                reading = read(trip, reading.accuracy, reading.bearing)
                haptics.click()
            },
            Modifier.fillMaxWidth(),
            primary = false,
            icon = Ic.Reset,
        )
        Spacer(Modifier.height(8.dp))
        AppText(
            "只在本页打开时定位，离开即停，期间路程不计入。\n开车时请固定好手机，别分心看屏幕。",
            Modifier.fillMaxWidth(),
            T.caption,
            pal.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SpeedStat(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AppText(label, style = T.caption, color = LocalPalette.current.textSecondary, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        AppText(value, style = T.heading.copy(fontFeatureSettings = "tnum"), maxLines = 1)
    }
}

/** 开始接收 GPS（每秒一次）和卫星状态；返回停止函数。 */
@SuppressLint("MissingPermission") // 只在已经拿到精确定位权限时调用
private fun listen(
    lm: LocationManager,
    executor: java.util.concurrent.Executor,
    onEnabled: (Boolean) -> Unit,
    onFix: (Location) -> Unit,
    onSatellites: (used: Int, visible: Int) -> Unit,
): () -> Unit {
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onFix(location)
        override fun onProviderEnabled(provider: String) = onEnabled(true)
        override fun onProviderDisabled(provider: String) = onEnabled(false)

        // Android 10 上这个回调没有默认实现，必须写
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }
    val satellites = object : GnssStatusCompat.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatusCompat) {
            var used = 0
            for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) used++
            onSatellites(used, status.satelliteCount)
        }
    }
    try {
        onEnabled(lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        LocationManagerCompat.registerGnssStatusCallback(lm, executor, satellites)
    } catch (_: SecurityException) {
    } catch (_: IllegalArgumentException) {
        onEnabled(false)
    }
    return {
        lm.removeUpdates(listener)
        LocationManagerCompat.unregisterGnssStatusCallback(lm, satellites)
    }
}
