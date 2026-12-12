package com.capsopasme.toolbox

import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextInput
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.data.LocalPrefs
import com.capsopasme.toolbox.data.Prefs
import com.capsopasme.toolbox.tools.LightTool
import com.capsopasme.toolbox.tools.MetalTool
import com.capsopasme.toolbox.tools.PasswordTool
import com.capsopasme.toolbox.tools.RainTool
import com.capsopasme.toolbox.tools.SpeakerTool
import com.capsopasme.toolbox.tools.TimeTool
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.LocalToolInfo
import com.capsopasme.toolbox.ui.ToolboxTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor
import java.io.File

/** 临时：导出截图用于人工核对。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi")
class ShotTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    companion object {
        init {
            System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        }
    }

    private fun host(tool: Tool?, content: @Composable () -> Unit) {
        rule.setContent {
            val p = remember { Prefs(RuntimeEnvironment.getApplication()) }
            CompositionLocalProvider(LocalPrefs provides p, LocalToast provides { }) {
                ToolboxTheme {
                    val base = LocalPalette.current
                    val pal = if (tool != null) base.withHue(tool.group.hue) else base
                    CompositionLocalProvider(LocalPalette provides pal, LocalToolInfo provides tool) {
                        Box(Modifier.fillMaxSize().background(pal.bg)) { content() }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        try {
            val bmp = rule.runOnUiThread {
                val view = rule.activity.window.decorView
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(android.graphics.Canvas(it)) }
            }
            val dir = File("build/shots").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Throwable) {
            File("build/shots").apply { mkdirs() }.resolve("$name.txt").writeText(e.stackTraceToString())
        }
    }

    private fun addSensor(type: Int) {
        val sm = RuntimeEnvironment.getApplication().getSystemService(SensorManager::class.java)
        shadowOf(sm).addSensor(ShadowSensor.newInstance(type))
    }

    private fun sense(type: Int, times: Int, vararg values: Float) {
        rule.runOnIdle {
            val sm = RuntimeEnvironment.getApplication().getSystemService(SensorManager::class.java)
            val event = SensorEventBuilder.newBuilder().setSensor(sm.getDefaultSensor(type)!!).setValues(values).build()
            repeat(times) { shadowOf(sm).sendSensorEventToListeners(event) }
        }
        rule.waitForIdle()
    }

    private fun home(scrollTo: Int, name: String) {
        val scroll = ScrollState(0)
        host(null) { HomeScreen(scroll = scroll, playIntro = false, onIntroDone = {}, onOpen = {}) }
        rule.mainClock.advanceTimeBy(1500)
        if (scrollTo > 0) rule.runOnIdle { runBlocking { scroll.scrollTo(scrollTo) } }
        shot(name)
    }

    @Test
    fun homeTop() = home(0, "01-home")

    @Test
    fun homeBottom() = home(100_000, "02-home-bottom")

    @Test
    @Config(qualifiers = "+night")
    fun homeNight() = home(900, "03-home-night")

    @Test
    fun metal() {
        addSensor(Sensor.TYPE_MAGNETIC_FIELD)
        host(Tool.Metal) { MetalTool {} }
        sense(Sensor.TYPE_MAGNETIC_FIELD, 20, 0f, 0f, 48f)
        sense(Sensor.TYPE_MAGNETIC_FIELD, 30, 40f, 30f, 90f)
        rule.mainClock.advanceTimeBy(1500)
        shot("04-metal")
    }

    @Test
    fun light() {
        addSensor(Sensor.TYPE_LIGHT)
        host(Tool.Light) { LightTool {} }
        sense(Sensor.TYPE_LIGHT, 1, 320f)
        rule.mainClock.advanceTimeBy(1500)
        shot("05-light")
    }

    @Test
    fun rain() {
        host(Tool.Rain) { RainTool {} }
        try {
            rule.runOnIdle {
                RainPlayer.status = RainPlayer.Status.Playing
                RainPlayer.endAt = SystemClock.elapsedRealtime() + 30 * 60_000L
            }
            rule.mainClock.advanceTimeBy(1500)
            shot("06-rain")
        } finally {
            RainPlayer.status = RainPlayer.Status.Stopped
            RainPlayer.endAt = 0L
        }
    }

    @Test
    @Config(qualifiers = "+night")
    fun rainNight() {
        host(Tool.Rain) { RainTool {} }
        rule.mainClock.advanceTimeBy(1500)
        shot("07-rain-night")
    }

    @Test
    fun speaker() {
        host(Tool.Speaker) { SpeakerTool {} }
        rule.mainClock.advanceTimeBy(1500)
        shot("08-speaker")
    }

    @Test
    fun password() {
        host(Tool.Password) { PasswordTool {} }
        rule.mainClock.advanceTimeBy(1500)
        shot("09-password")
    }

    @Test
    fun time() {
        host(Tool.Time) { TimeTool {} }
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("1700000000")
        rule.mainClock.advanceTimeBy(1500)
        shot("10-time")
    }
}
