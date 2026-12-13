package com.capsopasme.toolbox.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 一次定位。[timeMs] 用开机时钟；缺失的量为 null。 */
data class Fix(
    val timeMs: Long,
    val lat: Double,
    val lon: Double,
    val accuracy: Float?,
    val speed: Float? = null,
    val speedAccuracy: Float? = null,
)

enum class SpeedUnit(val label: String, val perMs: Double, val distanceLabel: String, val distanceMeters: Double) {
    Kmh("km/h", 3.6, "km", 1000.0),
    Mph("mph", 2.2369362920544, "mi", 1609.344),
    Knot("节", 1.9438444924406, "海里", 1852.0),
    Ms("m/s", 1.0, "km", 1000.0),
    ;

    fun speed(ms: Double): Double = ms * perMs
    fun distance(meters: Double): Double = meters / distanceMeters
}

/**
 * 行程统计：当前速度、最高速度、里程与行进时间。只放在内存里。
 * 信号差的定位点丢弃；静止时的漂移记为 0；暂停（离开页面）期间的位移不计入。
 */
class Trip {
    /** 当前速度（米/秒）；null 表示还没有可靠读数。 */
    var speed: Double? = null
        private set
    var maxSpeed = 0.0
        private set
    var distance = 0.0
        private set
    var movingMs = 0L
        private set

    private var last: Fix? = null
    private var lastSpeed = 0.0

    val averageSpeed: Double get() = if (movingMs > 0) distance / (movingMs / 1000.0) else 0.0

    fun add(fix: Fix) {
        val acc = fix.accuracy
        if (!fix.lat.isFinite() || !fix.lon.isFinite() || acc == null || !(acc <= MAX_ACCURACY)) {
            speed = null
            return
        }
        val prev = last
        if (prev != null && fix.timeMs <= prev.timeMs) return

        val dt = if (prev == null) 0L else fix.timeMs - prev.timeMs
        var v: Double? = fix.speed?.toDouble()?.takeIf { it.isFinite() && it >= 0 }
        // 芯片没给速度时，用两点间位移估算（只在两点都准时）
        if (v == null && prev != null && dt in 500..5000 && acc <= 15f && (prev.accuracy ?: 99f) <= 15f) {
            v = haversine(prev.lat, prev.lon, fix.lat, fix.lon) / (dt / 1000.0)
        }
        // 低速且不超过芯片自报的速度误差：和“站着没动”分不开（室内、楼间的漂移常见）
        val noise = fix.speedAccuracy?.toDouble() ?: 0.0
        if (v != null && (v < STILL || (v <= noise && v < DRIFT_MAX))) v = 0.0
        speed = v

        if (v != null) {
            val spdAcc = fix.speedAccuracy
            if (v > maxSpeed && acc <= 25f && (spdAcc == null || spdAcc <= 2f)) maxSpeed = v
        }

        if (prev != null && v != null) {
            if (dt <= CONTINUOUS_MS) {
                if (v > 0 || lastSpeed > 0) {
                    distance += (v + lastSpeed) / 2 * (dt / 1000.0)
                    movingMs += dt
                }
            } else if (dt <= GAP_MS && (v > 0 || lastSpeed > 0)) {
                // 进隧道之类的短暂丢星：按直线距离补上
                val d = haversine(prev.lat, prev.lon, fix.lat, fix.lon)
                if (d / (dt / 1000.0) < 100) {
                    distance += d
                    // 两端都在动才把整段算作行进；一端是停着的，只按这段路需要的时间算，免得把停车算进去
                    movingMs += if (v > 0 && lastSpeed > 0) dt else min(dt, (d / maxOf(v, lastSpeed) * 1000).toLong())
                }
            }
        }
        last = fix
        lastSpeed = v ?: 0.0
    }

    /** 停止接收定位时调用：下一个点重新起算。 */
    fun pause() {
        last = null
        lastSpeed = 0.0
        speed = null
    }

    fun reset() {
        maxSpeed = 0.0
        distance = 0.0
        movingMs = 0
    }

    companion object {
        const val MAX_ACCURACY = 50f
        /** 低于约 2 km/h 当作静止。 */
        const val STILL = 0.6
        /** 按误差判静止只在低于这个速度时用：高速下误差再大也不会是没动。 */
        private const val DRIFT_MAX = 3.0
        private const val CONTINUOUS_MS = 4_000L
        private const val GAP_MS = 180_000L

        fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_008.8
            val p1 = Math.toRadians(lat1)
            val p2 = Math.toRadians(lat2)
            val dp = p2 - p1
            val dl = Math.toRadians(lon2 - lon1)
            val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
            return 2 * r * asin(min(1.0, sqrt(h)))
        }

        private val DIRECTIONS = arrayOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")

        fun direction(bearing: Float): String {
            val b = ((bearing % 360f) + 360f) % 360f
            return DIRECTIONS[(b / 45f).roundToInt() % 8]
        }

        /** 1:02:03 或 02:03。 */
        fun duration(ms: Long): String {
            val s = ms.coerceAtLeast(0) / 1000
            val h = s / 3600
            val m = (s % 3600) / 60
            val sec = s % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
        }
    }
}
