package com.capsopasme.toolbox.data

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

/** 轻量偏好存储（SharedPreferences）。只存校准值等少量设置。 */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("toolbox", Context.MODE_PRIVATE)

    var rulerScale: Float
        get() = sp.getFloat("ruler_scale", 1f).coerceIn(0.8f, 1.2f)
        set(v) { sp.edit().putFloat("ruler_scale", v).apply() }

    var rulerFlip: Boolean
        get() = sp.getBoolean("ruler_flip", false)
        set(v) { sp.edit().putBoolean("ruler_flip", v).apply() }

    var levelRollOffset: Float
        get() = sp.getFloat("level_roll", 0f)
        set(v) { sp.edit().putFloat("level_roll", v).apply() }

    var levelPitchOffset: Float
        get() = sp.getFloat("level_pitch", 0f)
        set(v) { sp.edit().putFloat("level_pitch", v).apply() }

    var scanAutoOpen: Boolean
        get() = sp.getBoolean("scan_auto_open", true)
        set(v) { sp.edit().putBoolean("scan_auto_open", v).apply() }
}

val LocalPrefs = staticCompositionLocalOf<Prefs> { error("Prefs not provided") }
