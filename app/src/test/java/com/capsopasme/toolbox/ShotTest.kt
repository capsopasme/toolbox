package com.capsopasme.toolbox

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationManager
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.capsopasme.toolbox.audio.MicSource
import com.capsopasme.toolbox.core.NfcContent
import com.capsopasme.toolbox.data.LocalPrefs
import com.capsopasme.toolbox.data.Prefs
import com.capsopasme.toolbox.data.TagInfo
import com.capsopasme.toolbox.tools.CircleTool
import com.capsopasme.toolbox.tools.MeterScreen
import com.capsopasme.toolbox.tools.NfcScreen
import com.capsopasme.toolbox.tools.NfcState
import com.capsopasme.toolbox.tools.SpeedTool
import com.capsopasme.toolbox.tools.TripStore
import com.capsopasme.toolbox.tools.TunerScreen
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
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** 临时：导出截图用于人工核对。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-440dpi")
class ShotTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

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
        rule.mainClock.advanceTimeBy(1500)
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

    private class FakeMic(private val frequency: Double, private val block: Int, private val blocks: Int, private val wobble: Boolean) : MicSource {
        override val sampleRate = 48_000
        override val unprocessed = true
        override fun start(onBlock: (FloatArray, Int) -> Unit, onError: () -> Unit): Boolean {
            val buf = FloatArray(block)
            var n = 0
            repeat(blocks) { k ->
                val amp = if (wobble) 0.01 + 0.012 * sin(k / 9.0) + (if (k % 47 < 6) 0.05 else 0.0) else 0.2
                for (i in 0 until block) buf[i] = (amp * sin(2 * PI * frequency * n++ / sampleRate)).toFloat()
                onBlock(buf, block)
            }
            return true
        }
        override fun stop() = Unit
    }

    private fun grant(vararg p: String) = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(*p)

    private fun home(scrollTo: Int, name: String) {
        val scroll = ScrollState(0)
        host(null) { HomeScreen(scroll = scroll, playIntro = false, onIntroDone = {}, onOpen = {}) }
        rule.mainClock.advanceTimeBy(1500)
        if (scrollTo > 0) rule.runOnIdle { runBlocking { scroll.scrollTo(scrollTo) } }
        shot(name)
    }

    @Test
    fun homeMiddle() = home(900, "01-home-middle")

    @Test
    fun homeLower() = home(2100, "02-home-lower")

    @Test
    fun homeBottom() = home(100_000, "03-home-bottom")

    @Test
    fun tuner() {
        grant(Manifest.permission.RECORD_AUDIO)
        Prefs(RuntimeEnvironment.getApplication()).putInt("tuner_instrument", 1)
        host(Tool.Tuner) { TunerScreen({}, FakeMic(111.1, 4096, 12, false)) }
        shot("04-tuner")
    }

    @Test
    @Config(qualifiers = "+night")
    fun meterNight() {
        grant(Manifest.permission.RECORD_AUDIO)
        host(Tool.Meter) { MeterScreen({}, FakeMic(1000.0, 4800, 420, true)) }
        shot("05-meter-night")
    }

    @Test
    fun speed() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_GPS, true)
        val lm = app.getSystemService(LocationManager::class.java)
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        TripStore.trip.reset()
        TripStore.trip.pause()
        host(Tool.Speed) { SpeedTool {} }
        for (s in 1..40) {
            rule.runOnIdle {
                shadowOf(lm).simulateLocation(
                    Location(LocationManager.GPS_PROVIDER).apply {
                        latitude = 30.0 + s * 0.0002
                        longitude = 120.0
                        accuracy = 4f
                        speed = 8f + s * 0.4f
                        bearing = 45f
                        time = 1_000L * s
                        elapsedRealtimeNanos = 1_000_000_000L * s
                    },
                )
            }
            rule.waitForIdle()
        }
        shot("06-speed")
        TripStore.trip.reset()
        TripStore.trip.pause()
    }

    private fun circle(clicks: Int, name: String) {
        host(Tool.Circle) { CircleTool {} }
        repeat(clicks) { rule.onNodeWithText("+15°").performClick(); rule.waitForIdle() }
        shot(name)
    }

    @Test
    fun circle45() = circle(1, "07-circle-45")

    @Test
    @Config(qualifiers = "+night")
    fun circle135Night() = circle(7, "08-circle-135-night")

    private val tag = TagInfo(
        uid = "04:A2:3B:9C:11:5E:80",
        type = "NFC Forum Type 2（如 NTAG）",
        records = listOf(
            NfcContent.Link("https://www.example.com/menu"),
            NfcContent.Wifi("客厅的无线网络", "password123", false),
        ),
        hasNdef = true,
        formatable = false,
        capacity = 492,
        used = 110,
        writable = true,
        techs = listOf("NFC-A（ISO 14443-3A）", "MIFARE Ultralight", "NDEF"),
        details = listOf("ATQA" to "00 44", "SAK" to "00"),
    )

    @Test
    fun nfcRead() {
        val state = NfcState()
        state.info = tag
        host(Tool.Nfc) { NfcScreen({}, state, available = true, enabled = true, tab = 0, onTab = {}) }
        shot("09-nfc-read")
    }

    @Test
    fun nfcWrite() {
        val state = NfcState()
        Prefs(RuntimeEnvironment.getApplication()).putInt("nfc_payload", 2)
        host(Tool.Nfc) { NfcScreen({}, state, available = true, enabled = true, tab = 1, onTab = {}) }
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("MyHomeNetwork")
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("password123")
        shot("10-nfc-write")
        rule.onNodeWithText("写入标签").performScrollTo().performClick()
        shot("11-nfc-armed")
    }
}
