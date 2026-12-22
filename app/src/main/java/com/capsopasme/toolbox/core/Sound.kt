package com.capsopasme.toolbox.core

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** 交错立体声（L R L R …）的 16 位 PCM。 */
class StereoPcm(val samples: ShortArray, val sampleRate: Int) {
    val frames: Int get() = samples.size / 2
}

enum class SoundFamily { Rain, Sea, Noise }

/** 顺序会存进设置，只能往后加；界面上的排列见 [shelf]。 */
enum class RainKind(val label: String, val hint: String, val family: SoundFamily = SoundFamily.Rain) {
    Drizzle("细雨", "稀疏轻柔"),
    Rain("中雨", "均匀的雨幕"),
    Storm("大雨", "密集厚重"),
    Eaves("屋檐", "雨幕远、水滴近"),
    Pink("粉红噪声", "像远处的瀑布", SoundFamily.Noise),
    Brown("棕噪声", "像机舱里的低鸣", SoundFamily.Noise),
    Surf("海浪", "涌起、拍岸、退去", SoundFamily.Sea),
    OpenSea("远海", "绵长低缓的涌动", SoundFamily.Sea);

    /** 通知栏、锁屏上的名字。 */
    val title: String get() = if (family == SoundFamily.Rain) "雨声 · $label" else label

    companion object {
        val shelf: List<RainKind> = SoundFamily.entries.flatMap { f -> entries.filter { it.family == f } }
    }
}

/**
 * 实时合成的雨声，不带任何音频文件。生成的是一段首尾严丝合缝的循环：
 * 噪声按周期重复并让滤波器先“热身”到稳态，水滴跨过末尾时绕回开头，起伏的周期数取整数。
 */
object RainSynth {
    private class Recipe(
        val wash: Float,        // 宽带雨幕
        val washLowPass: Double,
        val washHighPass: Double,
        val rumble: Float,      // 低沉的底噪
        val dropsPerSecond: Int,
        val dropGain: Float,
        val dripsPerSecond: Double, // 近处的大水滴
        val dripGain: Float,
        val swell: Float,       // 整体缓慢起伏的深度
        val level: Float,       // 目标有效值
    )

    private fun recipe(kind: RainKind) = when (kind) {
        RainKind.Drizzle -> Recipe(0.35f, 6500.0, 900.0, 0.10f, 70, 0.55f, 1.2, 0.35f, 0.16f, 0.085f)
        RainKind.Rain -> Recipe(1.00f, 7000.0, 450.0, 0.35f, 320, 0.45f, 2.0, 0.30f, 0.12f, 0.14f)
        RainKind.Storm -> Recipe(1.35f, 8500.0, 220.0, 0.90f, 850, 0.50f, 3.0, 0.30f, 0.18f, 0.19f)
        RainKind.Eaves -> Recipe(0.45f, 3200.0, 350.0, 0.30f, 90, 0.35f, 7.0, 0.80f, 0.08f, 0.11f)
        else -> error("$kind 不走雨声配方")
    }

    /** 合成一段 [seconds] 秒的立体声循环。结果只由参数决定。 */
    fun loop(kind: RainKind, seconds: Int = 20, sampleRate: Int = 48_000, seed: Long = 1): StereoPcm {
        require(seconds in 1..60 && sampleRate in 8_000..96_000)
        when (kind.family) {
            SoundFamily.Noise -> return NoiseSynth.loop(kind, seconds, sampleRate, seed)
            SoundFamily.Sea -> return SeaSynth.loop(kind, seconds, sampleRate, seed)
            SoundFamily.Rain -> Unit
        }
        val n = seconds * sampleRate
        val rc = recipe(kind)
        val rnd = Random(seed * 31 + kind.ordinal)
        val left = FloatArray(n)
        val right = FloatArray(n)

        for (ch in 0..1) {
            val out = if (ch == 0) left else right
            bed(out, rc, sampleRate, rnd)
        }
        drops(left, right, rc, sampleRate, seconds, rnd)
        drips(left, right, rc, sampleRate, seconds, rnd)
        swell(left, right, rc.swell, rnd)
        return master(left, right, rc.level, sampleRate)
    }

    private fun lowPassCoef(hz: Double, sr: Int) = (1 - exp(-2 * PI * hz / sr)).toFloat()

    private fun bed(out: FloatArray, rc: Recipe, sr: Int, rnd: Random) {
        val n = out.size
        val noise = FloatArray(n) { rnd.nextFloat() * 2 - 1 }
        val warm = minOf(n, sr / 2)
        val lp = lowPassCoef(rc.washLowPass, sr)
        val hp = lowPassCoef(rc.washHighPass, sr)
        val rumbleLp = lowPassCoef(160.0, sr)
        val dc = lowPassCoef(30.0, sr)
        var b0 = 0f
        var b1 = 0f
        var b2 = 0f
        var smooth = 0f
        var slow = 0f
        var r1 = 0f
        var r2 = 0f
        var rdc = 0f
        for (i in -warm until n) {
            val x = noise[if (i < 0) i + n else i]
            // 粉红化（Paul Kellet 的三极点近似），比白噪声柔和
            b0 = 0.99765f * b0 + x * 0.0990460f
            b1 = 0.96300f * b1 + x * 0.2965164f
            b2 = 0.57000f * b2 + x * 1.0526913f
            val pink = (b0 + b1 + b2 + x * 0.1848f) * 0.22f
            smooth += lp * (pink - smooth)
            slow += hp * (smooth - slow)
            r1 += rumbleLp * (x - r1)
            r2 += rumbleLp * (r1 - r2)
            rdc += dc * (r2 - rdc)
            if (i >= 0) out[i] = (smooth - slow) * rc.wash + (r2 - rdc) * rc.rumble * 2.2f
        }
    }

    /** 细密的雨点：几毫秒长的衰减正弦，音高、响度、左右位置都随机。 */
    private fun drops(l: FloatArray, r: FloatArray, rc: Recipe, sr: Int, seconds: Int, rnd: Random) {
        val n = l.size
        repeat(rc.dropsPerSecond * seconds) {
            val start = rnd.nextInt(n)
            val freq = 1400.0 * 4.0.pow(rnd.nextDouble())
            val tau = (0.0006 + 0.0022 * rnd.nextDouble()) * sr
            val loudness = rnd.nextFloat()
            val amp = rc.dropGain * (0.05f + 0.95f * loudness * loudness * loudness)
            val pan = rnd.nextFloat()
            tone(l, r, start, (tau * 5).toInt(), freq, freq, tau, amp * (1 - pan), amp * pan, sr)
        }
    }

    /** 屋檐滴水：更长、更低，音高上扬，听起来是“嗒 / 咚”。 */
    private fun drips(l: FloatArray, r: FloatArray, rc: Recipe, sr: Int, seconds: Int, rnd: Random) {
        val n = l.size
        repeat((rc.dripsPerSecond * seconds).toInt()) {
            val start = rnd.nextInt(n)
            val freq = 500.0 * 2.6.pow(rnd.nextDouble())
            val tau = (0.008 + 0.018 * rnd.nextDouble()) * sr
            val amp = rc.dripGain * (0.25f + 0.75f * rnd.nextFloat()) * 0.5f
            val pan = 0.15f + 0.7f * rnd.nextFloat()
            tone(l, r, start, (tau * 5).toInt(), freq, freq * 1.6, tau, amp * (1 - pan), amp * pan, sr)
        }
    }

    /** 用复数旋转递推正弦，避免逐样本算三角函数；超出末尾的部分绕回开头。 */
    internal fun tone(
        l: FloatArray,
        r: FloatArray,
        start: Int,
        length: Int,
        fromHz: Double,
        toHz: Double,
        tau: Double,
        gainL: Float,
        gainR: Float,
        sr: Int,
    ) {
        val n = l.size
        val w = 2 * PI * fromHz / sr
        val chirp = 2 * PI * (toHz - fromHz) / sr / length
        var re = 1.0
        var im = 0.0
        var stepRe = cos(w)
        var stepIm = sin(w)
        val chirpRe = cos(chirp)
        val chirpIm = sin(chirp)
        var env = 1.0
        val decay = exp(-1.0 / tau)
        val attack = maxOf(1, sr / 4000)
        var idx = start
        for (k in 0 until length) {
            val rise = if (k < attack) k.toDouble() / attack else 1.0
            val v = (im * env * rise).toFloat()
            l[idx] += v * gainL
            r[idx] += v * gainR
            val nre = re * stepRe - im * stepIm
            im = re * stepIm + im * stepRe
            re = nre
            val nsr = stepRe * chirpRe - stepIm * chirpIm
            stepIm = stepRe * chirpIm + stepIm * chirpRe
            stepRe = nsr
            env *= decay
            if (++idx == n) idx = 0
        }
    }

    private fun swell(l: FloatArray, r: FloatArray, depth: Float, rnd: Random) {
        val n = l.size
        val p1 = rnd.nextDouble() * 2 * PI
        val p2 = rnd.nextDouble() * 2 * PI
        var i = 0
        while (i < n) {
            // 起伏很慢，每 64 个样本更新一次增益
            val t = i.toDouble() / n
            val g = (1 + depth * (0.6 * sin(2 * PI * 2 * t + p1) + 0.4 * sin(2 * PI * 5 * t + p2))).toFloat()
            val end = minOf(n, i + 64)
            while (i < end) {
                l[i] *= g
                r[i] *= g
                i++
            }
        }
    }

    /** 归一到目标响度，峰值处软限幅，绝不削顶。 */
    internal fun master(l: FloatArray, r: FloatArray, rmsTarget: Float, sr: Int): StereoPcm {
        var energy = 0.0
        for (i in l.indices) energy += (l[i] * l[i] + r[i] * r[i]).toDouble()
        val rms = kotlin.math.sqrt(energy / (2 * l.size)).toFloat()
        val gain = if (rms > 1e-9f) rmsTarget / rms else 0f
        val out = ShortArray(l.size * 2)
        for (i in l.indices) {
            out[2 * i] = softClip(l[i] * gain)
            out[2 * i + 1] = softClip(r[i] * gain)
        }
        return StereoPcm(out, sr)
    }

    private fun softClip(x: Float): Short {
        val a = abs(x)
        val y = if (a <= 0.6f) x else {
            val over = a - 0.6f
            val v = 0.6f + 0.35f * (over / (over + 0.35f))
            if (x < 0) -v else v
        }
        return (y * 32767f).toInt().toShort()
    }
}

/**
 * 粉红噪声与棕噪声：直接在频域按定义写出功率谱（粉红 1/f，每倍频程 −3 dB；棕 1/f²，每倍频程 −6 dB），
 * 相位随机，再做一次逆 FFT。FFT 的结果天然是周期的，所以循环没有接缝，频谱也没有滤波器近似带来的起伏。
 */
object NoiseSynth {
    /** 棕噪声的能量集中在最低频；这以下人耳听不见、喇叭也放不出，只会白占振幅，所以滚降掉。 */
    private const val LOW_CUT_HZ = 22.0

    fun loop(kind: RainKind, seconds: Int, sampleRate: Int, seed: Long): StereoPcm {
        // 长度取 2 的幂，最多比要求的长一成
        val n = length(seconds, sampleRate)
        val rnd = Random(seed * 31 + kind.ordinal)
        val re = FloatArray(n)
        val im = FloatArray(n)
        fill(re, im, sampleRate, rnd) { f -> (if (kind == RainKind.Pink) 1.0 / kotlin.math.sqrt(f) else 1.0 / f) * highPass(f) }
        // 棕噪声的低频听着更“轻”，给高一点的有效值
        return RainSynth.master(re, im, if (kind == RainKind.Pink) 0.12f else 0.15f, sampleRate)
    }

    fun length(seconds: Int, sampleRate: Int): Int = Integer.highestOneBit((seconds.toLong() * sampleRate * 11 / 10).toInt())

    /** 按给定的振幅谱填满左右两个声道：各自独立、首尾相接的噪声。 */
    fun fill(re: FloatArray, im: FloatArray, sampleRate: Int, rnd: Random, amplitude: (hz: Double) -> Double) {
        val n = re.size
        val hz = sampleRate.toDouble() / n
        re[0] = 0f
        im[0] = 0f
        re[n / 2] = 0f
        im[n / 2] = 0f
        // 左右声道各用一套独立相位，合进同一次复数变换：实部是左，虚部是右
        for (k in 1 until n / 2) {
            val f = k * hz
            val amp = amplitude(f)
            val a = 2 * PI * rnd.nextDouble()
            val b = 2 * PI * rnd.nextDouble()
            val lr = amp * cos(a)
            val li = amp * sin(a)
            val rr = amp * cos(b)
            val ri = amp * sin(b)
            re[k] = (lr - ri).toFloat()
            im[k] = (li + rr).toFloat()
            re[n - k] = (lr + ri).toFloat()
            im[n - k] = (rr - li).toFloat()
        }
        inverseFft(re, im)
    }

    private fun highPass(f: Double): Double {
        val r = (f / LOW_CUT_HZ).pow(4)
        return r / (1 + r)
    }

    /** 原地基 2 逆变换，不做 1/n 缩放（后面会统一归一响度）。 */
    private fun inverseFft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        // 旋转因子查表：逐级递推会在百万点长度上累积误差
        val cosT = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
        val sinT = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
        var len = 2
        while (len <= n) {
            val half = len / 2
            val stride = n / len
            var i = 0
            while (i < n) {
                var t = 0
                for (k in i until i + half) {
                    val wr = cosT[t]
                    val wi = sinT[t]
                    val m = k + half
                    val xr = re[m] * wr - im[m] * wi
                    val xi = re[m] * wi + im[m] * wr
                    re[m] = re[k] - xr
                    im[m] = im[k] - xi
                    re[k] += xr
                    im[k] += xi
                    t += stride
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/**
 * 海浪。和噪声的区别全在“变化”：先是低沉的涌动慢慢逼近，拍碎的一瞬从低到高依次铺开，
 * 然后水沫沿着沙滩嘶嘶退去。做法是把噪声拆成四个频带，各自跟着浪的不同阶段起落；
 * 每个浪的大小、间隔、破碎方向都不一样，左右声道有先后，听得出浪从一侧卷向另一侧。
 */
object SeaSynth {
    private class Band(val lo: Double, val hi: Double)

    private val BANDS = arrayOf(Band(45.0, 200.0), Band(200.0, 1100.0), Band(1100.0, 4200.0), Band(4200.0, 9500.0))

    /** [at] 拍碎的时刻（秒）；[lag] 右声道比左声道晚多少秒；[size] 浪的大小。 */
    private class Wave(val at: Double, val lag: Double, val size: Double)

    private const val STEP = 64         // 包络每 64 个样本算一次，中间线性过渡

    fun loop(kind: RainKind, seconds: Int, sampleRate: Int, seed: Long): StereoPcm {
        // 用一半的采样率换两倍的时长：海浪在 12 kHz 以上几乎没有内容，而循环越长越不容易听出重复
        val sr = sampleRate / 2
        val n = NoiseSynth.length(seconds, sampleRate)
        val total = n.toDouble() / sr
        val rnd = Random(seed * 31 + kind.ordinal)
        val surf = kind == RainKind.Surf
        val spacing = if (surf) 8.7 else 7.3
        val count = maxOf(1, Math.round(total / spacing).toInt())
        val waves = List(count) { i ->
            val jitter = (rnd.nextDouble() - 0.5) * 0.42
            val side = if (rnd.nextBoolean()) 1 else -1
            Wave((i + 0.5 + jitter) * total / count, side * (0.15 + 0.35 * rnd.nextDouble()), 0.62 + 0.38 * rnd.nextDouble())
        }

        val left = FloatArray(n)
        val right = FloatArray(n)
        val re = FloatArray(n)
        val im = FloatArray(n)
        for ((b, band) in BANDS.withIndex()) {
            if (!surf && b == 3) continue
            NoiseSynth.fill(re, im, sr, rnd) { f ->
                1.0 / kotlin.math.sqrt(f) / kotlin.math.sqrt((1 + (band.lo / f).pow(6)) * (1 + (f / band.hi).pow(6)))
            }
            normalize(re)
            normalize(im)
            // 拍碎时水花的颗粒感：十几赫兹的随机抖动
            val grain = grain(n, sr, rnd, 14.0)
            val rough = if (surf) floatArrayOf(0.10f, 0.28f, 0.34f, 0.30f)[b] else 0.06f
            mix(re, left, sr, rough, grain) { t -> level(surf, b, waves, t, 0.0, total) }
            mix(im, right, sr, rough, grain) { t -> level(surf, b, waves, t, 1.0, total) }
        }
        if (surf) foam(left, right, sr, waves, total, rnd)
        return RainSynth.master(left, right, if (surf) 0.085f else 0.11f, sr)
    }

    private fun normalize(x: FloatArray) {
        var e = 0.0
        for (v in x) e += (v * v).toDouble()
        val g = (1 / kotlin.math.sqrt(e / x.size).coerceAtLeast(1e-12)).toFloat()
        for (i in x.indices) x[i] *= g
    }

    private inline fun mix(from: FloatArray, to: FloatArray, sr: Int, rough: Float, grain: FloatArray, level: (Double) -> Double) {
        var g0 = level(0.0).toFloat()
        var i = 0
        var k = 0
        while (i < from.size) {
            val end = minOf(from.size, i + STEP)
            val next = if (end == from.size) level(0.0) else level(end.toDouble() / sr)
            val a = g0 * (1 + rough * grain[k])
            val b = next.toFloat() * (1 + rough * grain[(k + 1) % grain.size])
            val slope = (b - a) / (end - i)
            for (j in i until end) to[j] += from[j] * (a + slope * (j - i))
            g0 = next.toFloat()
            i = end
            k++
        }
    }

    /** 周期性的平滑随机曲线，取值大致在 −1..1。 */
    private fun grain(n: Int, sr: Int, rnd: Random, hz: Double): FloatArray {
        val points = maxOf(4, (n.toDouble() / sr * hz).toInt())
        val p = FloatArray(points) { rnd.nextFloat() * 2 - 1 }
        val size = (n + STEP - 1) / STEP
        return FloatArray(size) {
            val x = it.toDouble() / size * points
            val i = x.toInt()
            val f = (0.5 - 0.5 * cos(PI * (x - i))).toFloat()
            p[i % points] * (1 - f) + p[(i + 1) % points] * f
        }
    }

    /** 第 [band] 个频带在 [t] 秒的响度。浪跨过循环末尾时绕回开头。 */
    private fun level(surf: Boolean, band: Int, waves: List<Wave>, t: Double, right: Double, total: Double): Double {
        var v = if (surf) SURF_FLOOR[band] else SEA_FLOOR[band]
        for (w in waves) {
            var d = t - w.at - w.lag * right
            d -= total * Math.floor((d + total * 0.4) / total)          // 落到 [−0.4, 0.6) 个周期里
            v += w.size * if (surf) crash(band, d) else SEA_SWELL[band] * hump(d, 3.4, 4.2)
        }
        return v
    }

    private val SURF_FLOOR = doubleArrayOf(0.12, 0.13, 0.075, 0.028)
    private val SEA_FLOOR = doubleArrayOf(0.26, 0.28, 0.095, 0.0)
    private val SEA_SWELL = doubleArrayOf(0.38, 0.46, 0.19, 0.0)

    /** 从 −[rise] 秒平滑升到 0 时刻的 1，再在约 [fall] 秒里平滑落下。 */
    private fun hump(d: Double, rise: Double, fall: Double): Double = when {
        d <= -rise || d >= fall * 2 -> 0.0
        d < 0 -> (0.5 + 0.5 * cos(PI * d / rise)).pow(1.6)
        else -> (0.5 + 0.5 * cos(PI * d / (fall * 2))).pow(2.2)
    }

    /** 一个浪在四个频带里的起落：低频先到，越高的频率来得越晚；水沫（最高频）拖得最长。 */
    private fun crash(band: Int, d: Double): Double = when (band) {
        0 -> 0.46 * hump(d - 0.1, 4.2, 1.5)
        1 -> 0.30 * hump(d, 2.6, 1.6) + 0.80 * burst(d, 0.28, 1.25)
        2 -> 0.80 * burst(d - 0.12, 0.34, 1.15) + 0.32 * burst(d - 0.9, 0.9, 2.3)
        else -> 0.36 * burst(d - 0.22, 0.38, 0.95) + 0.23 * burst(d - 1.2, 1.1, 2.7)
    }

    /** 在 [attack] 秒里冲到 1，之后按 [decay] 指数衰减。 */
    private fun burst(d: Double, attack: Double, decay: Double): Double = when {
        d <= -attack -> 0.0
        d < 0 -> {
            val x = 1 + d / attack
            x * x * (3 - 2 * x)
        }
        else -> exp(-d / decay)
    }

    /** 退潮时细碎的气泡声：越靠近水沫最盛的时候越密。 */
    private fun foam(l: FloatArray, r: FloatArray, sr: Int, waves: List<Wave>, total: Double, rnd: Random) {
        repeat((total * 420).toInt()) {
            val start = rnd.nextInt(l.size)
            var density = 0.0
            for (w in waves) {
                var d = start.toDouble() / sr - w.at
                d -= total * Math.floor((d + total * 0.4) / total)
                density += w.size * burst(d - 1.7, 1.3, 1.9)
            }
            if (rnd.nextDouble() < density) {
                val freq = 1500.0 * 3.6.pow(rnd.nextDouble())
                val tau = (0.0008 + 0.0022 * rnd.nextDouble()) * sr
                val loud = rnd.nextFloat()
                val amp = 0.05f + 0.55f * loud * loud * loud
                val pan = rnd.nextFloat()
                RainSynth.tone(l, r, start, (tau * 5).toInt(), freq, freq * 1.15, tau, amp * (1 - pan), amp * pan, sr)
            }
        }
    }
}

/** 扬声器清理用的测试音。 */
enum class CleanMode(val label: String, val seconds: Int) {
    Water("排水", 30),
    Dust("除尘", 30),
}

/** 一个完整周期的单声道波形，以及要播放的遍数（有限次，播完自动停）。 */
class CleanTone(val samples: ShortArray, val sampleRate: Int, val loops: Int) {
    val totalMillis: Long get() = samples.size.toLong() * loops * 1000 / sampleRate
}

object SpeakerClean {
    /** 留出余量，不顶满量程。 */
    const val PEAK = 0.85

    fun tone(mode: CleanMode, sampleRate: Int = 48_000): CleanTone {
        val samples = when (mode) {
            // 165 Hz 左右的低频一阵一阵地推，把水从出音孔震出来
            CleanMode.Water -> pulses(sampleRate, 165.0, onSeconds = 0.9, offSeconds = 0.15)
            // 从低到高扫频，松动浮灰
            CleanMode.Dust -> sweep(sampleRate, 150.0, 1600.0, seconds = 2.0)
        }
        val period = samples.size.toDouble() / sampleRate
        val loops = maxOf(1, Math.round(mode.seconds / period).toInt())
        return CleanTone(samples, sampleRate, loops)
    }

    private fun envelope(i: Int, n: Int, fade: Int): Double = when {
        i < fade -> i.toDouble() / fade
        i > n - 1 - fade -> (n - 1 - i).toDouble() / fade
        else -> 1.0
    }

    private fun pulses(sr: Int, hz: Double, onSeconds: Double, offSeconds: Double): ShortArray {
        val on = (onSeconds * sr).toInt()
        val out = ShortArray(on + (offSeconds * sr).toInt())
        val fade = sr / 100
        for (i in 0 until on) {
            out[i] = (sin(2 * PI * hz * i / sr) * envelope(i, on, fade) * PEAK * 32767).toInt().toShort()
        }
        return out
    }

    private fun sweep(sr: Int, from: Double, to: Double, seconds: Double): ShortArray {
        val n = (seconds * sr).toInt()
        val out = ShortArray(n)
        val fade = sr / 100
        var phase = 0.0
        for (i in 0 until n) {
            val hz = from * (to / from).pow(i.toDouble() / n)
            phase += 2 * PI * hz / sr
            out[i] = (sin(phase) * envelope(i, n, fade) * PEAK * 32767).toInt().toShort()
        }
        return out
    }
}
