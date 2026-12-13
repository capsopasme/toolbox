package com.capsopasme.toolbox.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** 一次检测结果：基频（Hz）与清晰度（0–1，越接近 1 越像单一音高）。 */
data class PitchReading(val freq: Double, val clarity: Double)

/**
 * 基频检测（McLeod Pitch Method）：归一化自相关用 FFT 计算，
 * 一帧 4096 点只要几十万次运算，远低于逐点互相关，省电。
 * 实例内部复用缓冲区，不在循环里分配内存；非线程安全。
 */
class PitchDetector(private val sampleRate: Int, val size: Int = 4096) {
    private val n = size * 2
    private val re = DoubleArray(n)
    private val im = DoubleArray(n)
    private val x = DoubleArray(size)
    private val nsdf = DoubleArray(size / 2 + 1)
    private val cosT = DoubleArray(n / 2) { cos(2 * Math.PI * it / n) }
    private val sinT = DoubleArray(n / 2) { sin(2 * Math.PI * it / n) }

    init {
        require(size > 0 && size and (size - 1) == 0) { "size 必须是 2 的幂" }
    }

    /** [samples] 至少 [size] 个，取值 -1..1。没有可靠音高时返回 null。 */
    fun detect(samples: FloatArray): PitchReading? {
        if (samples.size < size) return null
        var mean = 0.0
        for (i in 0 until size) mean += samples[i]
        mean /= size
        var energy = 0.0
        for (i in 0 until size) {
            val v = samples[i] - mean
            x[i] = v
            energy += v * v
        }
        if (!energy.isFinite() || energy / size < SILENCE_POWER) return null

        // 自相关 = |FFT|² 的逆变换（补零到 2 倍长度，避免循环卷积）
        for (i in 0 until n) {
            re[i] = if (i < size) x[i] else 0.0
            im[i] = 0.0
        }
        fft(re, im, false)
        for (i in 0 until n) {
            re[i] = re[i] * re[i] + im[i] * im[i]
            im[i] = 0.0
        }
        fft(re, im, true)

        val maxLag = size / 2
        var m = 2 * energy
        for (tau in 0..maxLag) {
            if (tau > 0) {
                val a = x[tau - 1]
                val b = x[size - tau]
                m -= a * a + b * b
            }
            nsdf[tau] = if (m > 1e-12) 2 * (re[tau] / n) / m else 0.0
        }

        // 每个“正半周”取一个峰；跳过从 0 开始的第一段
        var tau = 1
        while (tau < maxLag && nsdf[tau] > 0) tau++
        var best = 0.0
        val peaks = ArrayList<Int>(16)
        var peak = -1
        while (tau < maxLag) {
            val v = nsdf[tau]
            if (v > 0) {
                if (peak < 0 || v > nsdf[peak]) peak = tau
            } else if (peak >= 0) {
                peaks.add(peak)
                if (nsdf[peak] > best) best = nsdf[peak]
                peak = -1
            }
            tau++
        }
        if (peak >= 0 && peak < maxLag - 1) {
            peaks.add(peak)
            if (nsdf[peak] > best) best = nsdf[peak]
        }
        if (best < MIN_CLARITY) return null
        val chosen = peaks.firstOrNull { nsdf[it] >= PEAK_RATIO * best } ?: return null
        if (chosen <= 0 || chosen >= maxLag) return null

        // 抛物线插值得到亚采样精度
        val a = nsdf[chosen - 1]
        val b = nsdf[chosen]
        val c = nsdf[chosen + 1]
        val d = a - 2 * b + c
        val shift = if (abs(d) > 1e-12) (0.5 * (a - c) / d).coerceIn(-0.5, 0.5) else 0.0
        val freq = sampleRate / (chosen + shift)
        if (freq < MIN_FREQ || freq > MAX_FREQ) return null
        val clarity = (b - 0.25 * (a - c) * shift).coerceIn(0.0, 1.0)
        return PitchReading(freq, clarity)
    }

    private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val half = len / 2
            val step = n / len
            var start = 0
            while (start < n) {
                for (k in 0 until half) {
                    val wr = cosT[k * step]
                    val wi = if (inverse) sinT[k * step] else -sinT[k * step]
                    val p = start + k
                    val q = p + half
                    val tr = re[q] * wr - im[q] * wi
                    val ti = re[q] * wi + im[q] * wr
                    re[q] = re[p] - tr
                    im[q] = im[p] - ti
                    re[p] += tr
                    im[p] += ti
                }
                start += len
            }
            len *= 2
        }
    }

    companion object {
        const val MIN_FREQ = 27.0
        const val MAX_FREQ = 4500.0
        private const val MIN_CLARITY = 0.8
        private const val PEAK_RATIO = 0.9

        /** 均方值低于约 -75 dBFS 视为静音。 */
        private const val SILENCE_POWER = 3.2e-8
    }
}

/** 调音用的乐器预设；弦用 MIDI 音号表示。 */
enum class Instrument(val label: String, val strings: List<Int>) {
    Chromatic("半音", emptyList()),
    Guitar("吉他", listOf(40, 45, 50, 55, 59, 64)),
    Ukulele("尤克里里", listOf(67, 60, 64, 69)),
    Violin("小提琴", listOf(55, 62, 69, 76)),
    Bass("贝斯", listOf(28, 33, 38, 43)),
}

/** 最接近的目标音，以及偏差（音分，正数为偏高）。 */
data class NoteMatch(val midi: Int, val cents: Double, val targetFreq: Double) {
    val name: String get() = Notes.name(midi)
    val octave: Int get() = Notes.octave(midi)
}

object Notes {
    private val NAMES = arrayOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")

    const val A4_MIN = 415
    const val A4_MAX = 466

    fun name(midi: Int): String = NAMES[((midi % 12) + 12) % 12]
    fun octave(midi: Int): Int = Math.floorDiv(midi, 12) - 1
    fun label(midi: Int): String = name(midi) + octave(midi)

    fun frequency(midi: Int, a4: Int = 440): Double = a4 * 2.0.pow((midi - 69) / 12.0)

    /** 带小数的 MIDI 音号。 */
    fun midiOf(freq: Double, a4: Int = 440): Double = 69 + 12 * log2(freq / a4)

    /** 半音模式取最近的半音；乐器模式取最近的那根弦。 */
    fun match(freq: Double, a4: Int = 440, instrument: Instrument = Instrument.Chromatic): NoteMatch {
        val m = midiOf(freq, a4)
        val target = if (instrument.strings.isEmpty()) {
            m.roundToInt()
        } else {
            instrument.strings.minBy { abs(m - it) }
        }
        return NoteMatch(target, (m - target) * 100, frequency(target, a4))
    }
}

/**
 * 读数平滑：取最近几次的中位数，滤掉偶发的倍频误判；
 * 连续两次跳到同一个新音高就立即切过去；声音停了保留一会儿再清掉。
 */
class PitchSmoother(private val window: Int = 5, private val holdMs: Long = 1500) {
    private val recent = ArrayDeque<Double>()
    private var candidate = 0.0
    private var lastAt = 0L

    /** 传入本帧检测结果（没有则为 null），返回应当显示的频率。 */
    fun push(freq: Double?, nowMs: Long): Double? {
        if (freq == null) {
            candidate = 0.0
            if (recent.isNotEmpty() && nowMs - lastAt > holdMs) recent.clear()
            return median()
        }
        if (nowMs - lastAt > holdMs) recent.clear()
        lastAt = nowMs
        val current = median()
        if (current != null && cents(freq, current) > JUMP_CENTS) {
            if (candidate > 0 && cents(freq, candidate) < SAME_CENTS) {
                recent.clear()
                recent.addLast(candidate)
                recent.addLast(freq)
                candidate = 0.0
            } else {
                candidate = freq
            }
        } else {
            candidate = 0.0
            recent.addLast(freq)
            while (recent.size > window) recent.removeFirst()
        }
        return median()
    }

    fun clear() {
        recent.clear()
        candidate = 0.0
    }

    private fun median(): Double? {
        if (recent.isEmpty()) return null
        val sorted = recent.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    private fun cents(a: Double, b: Double) = abs(1200 * log2(a / b))

    private companion object {
        const val JUMP_CENTS = 80.0
        const val SAME_CENTS = 50.0
    }
}
