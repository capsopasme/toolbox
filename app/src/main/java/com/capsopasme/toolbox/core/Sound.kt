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

enum class RainKind(val label: String, val hint: String, val noise: Boolean = false) {
    Drizzle("细雨", "稀疏轻柔"),
    Rain("中雨", "均匀的雨幕"),
    Storm("大雨", "密集厚重"),
    Eaves("屋檐", "雨幕远、水滴近"),
    Pink("粉红噪声", "柔和均衡", noise = true),
    Brown("棕噪声", "低沉厚实", noise = true);

    /** 通知栏、锁屏上的名字。 */
    val title: String get() = if (noise) label else "雨声 · $label"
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
        RainKind.Pink, RainKind.Brown -> error("噪声不走雨声配方")
    }

    /** 合成一段 [seconds] 秒的立体声循环。结果只由参数决定。 */
    fun loop(kind: RainKind, seconds: Int = 20, sampleRate: Int = 48_000, seed: Long = 1): StereoPcm {
        require(seconds in 1..60 && sampleRate in 8_000..96_000)
        if (kind.noise) return NoiseSynth.loop(kind, seconds, sampleRate, seed)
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
    private fun tone(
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
        val n = Integer.highestOneBit((seconds.toLong() * sampleRate * 11 / 10).toInt())
        val rnd = Random(seed * 31 + kind.ordinal)
        val re = FloatArray(n)
        val im = FloatArray(n)
        val hz = sampleRate.toDouble() / n
        // 左右声道各用一套独立相位，合进同一次复数变换：实部是左，虚部是右
        for (k in 1 until n / 2) {
            val f = k * hz
            val amp = (if (kind == RainKind.Pink) 1.0 / kotlin.math.sqrt(f) else 1.0 / f) * highPass(f)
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
        // 棕噪声的低频听着更“轻”，给高一点的有效值
        return RainSynth.master(re, im, if (kind == RainKind.Pink) 0.12f else 0.15f, sampleRate)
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
