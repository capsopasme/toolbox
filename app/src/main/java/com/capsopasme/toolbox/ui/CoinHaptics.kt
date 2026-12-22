package com.capsopasme.toolbox.ui

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.capsopasme.toolbox.core.CoinBeat

/**
 * 抛硬币的触感。优先用线性马达的原生触感元件（可以逐个控制强弱）；
 * 系统没开放元件时，用几毫秒到十几毫秒、振幅可控的短脉冲；都不支持才退回系统预设的几种触感。
 * 一律按“触摸反馈”播放：系统里关掉触感反馈后，这里也不会震。
 */
class CoinHaptics(context: Context, private val fallback: Haptics) {
    private enum class Level { Primitives, Amplitude, Preset }

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    private val level: Level = when {
        vibrator == null || !vibrator.hasVibrator() || Build.VERSION.SDK_INT < 33 -> Level.Preset
        vibrator.areAllPrimitivesSupported(
            VibrationEffect.Composition.PRIMITIVE_CLICK,
            VibrationEffect.Composition.PRIMITIVE_TICK,
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
        ) -> Level.Primitives
        vibrator.hasAmplitudeControl() -> Level.Amplitude
        else -> Level.Preset
    }

    fun play(beat: CoinBeat) {
        val v = vibrator
        if (v == null || Build.VERSION.SDK_INT < 33 || level == Level.Preset) {
            preset(beat.kind)
            return
        }
        try {
            val effect = if (level == Level.Primitives) primitives(beat) else pulse(beat)
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } catch (_: RuntimeException) {
            // 触感只是点缀，个别系统拒绝时安静略过
        }
    }

    private fun primitives(beat: CoinBeat): VibrationEffect {
        val s = beat.strength.coerceIn(0.01f, 1f)
        val c = VibrationEffect.startComposition()
        when (beat.kind) {
            // 拇指蓄力，然后弹开
            CoinBeat.Kind.Flick -> c
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.30f * s)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, s)
            CoinBeat.Kind.Air, CoinBeat.Kind.Rest -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, s)
            // 金属落桌：一记清脆的主击，紧跟一丝余震
            CoinBeat.Kind.Land -> c
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, s)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.45f * s, 18)
            CoinBeat.Kind.Bounce -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, s)
            CoinBeat.Kind.Rattle -> c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, s)
        }
        return c.compose()
    }

    private fun pulse(beat: CoinBeat): VibrationEffect {
        fun amp(x: Float) = (x * 255).toInt().coerceIn(1, 255)
        val s = beat.strength
        return when (beat.kind) {
            CoinBeat.Kind.Flick -> VibrationEffect.createWaveform(longArrayOf(10, 8, 12), intArrayOf(amp(0.18f * s), amp(0.40f * s), amp(s)), -1)
            CoinBeat.Kind.Land -> VibrationEffect.createWaveform(longArrayOf(14, 12, 7), intArrayOf(amp(s), 0, amp(0.35f * s)), -1)
            CoinBeat.Kind.Bounce -> VibrationEffect.createOneShot(11, amp(s))
            CoinBeat.Kind.Rattle -> VibrationEffect.createOneShot(8, amp(s))
            CoinBeat.Kind.Air, CoinBeat.Kind.Rest -> VibrationEffect.createOneShot(7, amp(s))
        }
    }

    private fun preset(kind: CoinBeat.Kind) = when (kind) {
        CoinBeat.Kind.Flick, CoinBeat.Kind.Bounce -> fallback.detent()
        CoinBeat.Kind.Land -> fallback.thud()
        CoinBeat.Kind.Rattle -> fallback.tick()
        CoinBeat.Kind.Air, CoinBeat.Kind.Rest -> Unit
    }
}
