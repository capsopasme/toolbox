package com.capsopasme.toolbox.data

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

    // 通用读写：各工具的“选项”（算法、模式、单位等）都存这里，下次进入自动沿用。
    fun getInt(key: String, def: Int): Int = sp.getInt(key, def)
    fun putInt(key: String, v: Int) { sp.edit().putInt(key, v).apply() }
    fun getBool(key: String, def: Boolean): Boolean = sp.getBoolean(key, def)
    fun putBool(key: String, v: Boolean) { sp.edit().putBoolean(key, v).apply() }
    fun getString(key: String, def: String): String = sp.getString(key, def) ?: def
    fun putString(key: String, v: String) { sp.edit().putString(key, v).apply() }

    var scanAutoOpen: Boolean
        get() = sp.getBoolean("scan_auto_open", true)
        set(v) { sp.edit().putBoolean("scan_auto_open", v).apply() }
}

val LocalPrefs = staticCompositionLocalOf<Prefs> { error("Prefs not provided") }

/** 写入时同步落盘的 MutableState：读起来和普通状态一样，改一次存一次。 */
private class PrefState<T>(initial: T, private val save: (T) -> Unit) : MutableState<T> {
    private val inner = mutableStateOf(initial)
    override var value: T
        get() = inner.value
        set(v) {
            if (v != inner.value) {
                inner.value = v
                save(v)
            }
        }

    override fun component1(): T = value
    override fun component2(): (T) -> Unit = { value = it }
}

@Composable
fun rememberIntPref(key: String, default: Int): MutableState<Int> {
    val prefs = LocalPrefs.current
    return remember(key) { PrefState(prefs.getInt(key, default)) { prefs.putInt(key, it) } }
}

@Composable
fun rememberBoolPref(key: String, default: Boolean): MutableState<Boolean> {
    val prefs = LocalPrefs.current
    return remember(key) { PrefState(prefs.getBool(key, default)) { prefs.putBool(key, it) } }
}

@Composable
fun rememberStringPref(key: String, default: String): MutableState<String> {
    val prefs = LocalPrefs.current
    return remember(key) { PrefState(prefs.getString(key, default)) { prefs.putString(key, it) } }
}
