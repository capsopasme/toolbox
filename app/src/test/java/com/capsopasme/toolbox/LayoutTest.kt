package com.capsopasme.toolbox

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.audio.MicSource
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.core.NfcContent
import com.capsopasme.toolbox.core.TransitCard
import com.capsopasme.toolbox.core.TransitTrip
import com.capsopasme.toolbox.data.TagInfo
import com.capsopasme.toolbox.core.HashAlgo
import com.capsopasme.toolbox.core.Links
import com.capsopasme.toolbox.core.Units
import com.capsopasme.toolbox.data.LocalPrefs
import com.capsopasme.toolbox.data.Prefs
import com.capsopasme.toolbox.tools.CircleTool
import com.capsopasme.toolbox.tools.CompassTool
import com.capsopasme.toolbox.tools.CryptoTool
import com.capsopasme.toolbox.tools.DiceTool
import com.capsopasme.toolbox.tools.HashTool
import com.capsopasme.toolbox.tools.LevelTool
import com.capsopasme.toolbox.tools.LightTool
import com.capsopasme.toolbox.tools.MetalTool
import com.capsopasme.toolbox.tools.MeterScreen
import com.capsopasme.toolbox.tools.NfcScreen
import com.capsopasme.toolbox.tools.NfcState
import com.capsopasme.toolbox.tools.Outcome
import com.capsopasme.toolbox.tools.PasswordTool
import com.capsopasme.toolbox.tools.PermissionPanel
import com.capsopasme.toolbox.tools.ProtractorTool
import com.capsopasme.toolbox.tools.QrGenTool
import com.capsopasme.toolbox.tools.RainTool
import com.capsopasme.toolbox.tools.RandomTool
import com.capsopasme.toolbox.tools.ResultSheet
import com.capsopasme.toolbox.tools.RulerTool
import com.capsopasme.toolbox.tools.SpeakerTool
import com.capsopasme.toolbox.tools.SpeedTool
import com.capsopasme.toolbox.tools.TripStore
import com.capsopasme.toolbox.tools.TunerScreen
import com.capsopasme.toolbox.tools.TimeTool
import com.capsopasme.toolbox.tools.UnitTool
import com.capsopasme.toolbox.tools.ZhTool
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.LocalToast
import com.capsopasme.toolbox.ui.ToolboxTheme
import org.junit.Assert.assertTrue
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
import kotlin.math.PI
import kotlin.math.sin

/**
 * 在小米 13 的屏幕参数（1080×2400，约 411×914 dp，420 dpi）上逐屏渲染，检查所有文字：
 * 是否被裁切、是否越出屏幕宽度、短词是否被意外折行、是否出现孤字末行。
 * 任何一项出问题，测试失败信息里会列出是哪一屏的哪一段文字。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi")
class LayoutTest {
    @get:Rule
    val rule = createComposeRule()

    private val problems = ArrayList<String>()
    private val wraps = LinkedHashSet<String>()
    private lateinit var prefs: Prefs

    private fun host(setup: (Prefs) -> Unit = {}, content: @Composable () -> Unit) {
        prefs = Prefs(RuntimeEnvironment.getApplication())
        setup(prefs)
        rule.setContent {
            val p = remember { Prefs(RuntimeEnvironment.getApplication()) }
            CompositionLocalProvider(LocalPrefs provides p, LocalToast provides { }) {
                ToolboxTheme { Box(Modifier.fillMaxSize()) { content() } }
            }
        }
        rule.waitForIdle()
    }

    private fun audit(screen: String, allowOutside: Set<String> = emptySet()) {
        rule.waitForIdle()
        val rootW = rule.onRoot().fetchSemanticsNode().size.width
        val nodes = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)).fetchSemanticsNodes()
        for (n in nodes) {
            val out = ArrayList<TextLayoutResult>()
            n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
            val l = out.firstOrNull() ?: continue
            val text = l.layoutInput.text.text
            if (text.isBlank()) continue
            val b = n.boundsInRoot
            if (b.width <= 0f) continue
            fun fail(msg: String) {
                problems += "[$screen] 「${text.replace("\n", "⏎").take(36)}」$msg"
            }
            val nw = n.size.width
            val nh = n.size.height
            val lw = l.size.width
            val lh = l.size.height
            val ellipsized = (0 until l.lineCount).any { l.isLineEllipsized(it) }
            val editable = SemanticsActions.SetText in n.config
            val longToken = text.none { it.isWhitespace() } && text.all { it.code < 128 } && text.length > 14
            if (l.lineCount > 1 && !longToken) wraps += "[$screen] ${l.lineCount}行：「${text.replace("\n", "⏎").take(40)}」"
            if (!editable && (lw > nw + 1 || lh > nh + 1 || ellipsized)) fail("被裁切（节点 ${nw}×${nh}，文字 ${lw}×${lh}，省略=$ellipsized）")
            if (text !in allowOutside && (b.left < -1f || b.right > rootW + 1f)) {
                fail("超出屏幕宽度（left=${b.left.toInt()} right=${b.right.toInt()} 屏宽=$rootW）")
            }
            if (text.none { it.isWhitespace() } && text.length <= 14 && l.lineCount > 1) fail("被意外折成 ${l.lineCount} 行")
            if (l.lineCount > 1 && !longToken) {
                val last = l.lineCount - 1
                if (l.getLineEnd(last) - l.getLineStart(last) <= 1) fail("末行只剩一个字")
            }
        }
    }

    private fun finish() {
        assertTrue("\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    private fun addSensors(vararg types: Int) {
        val sm = RuntimeEnvironment.getApplication().getSystemService(SensorManager::class.java)
        val shadow = shadowOf(sm)
        for (t in types) shadow.addSensor(ShadowSensor.newInstance(t))
    }

    private fun waitForText(sub: String, ms: Long = 30_000) {
        rule.waitUntil(ms) { rule.onAllNodes(hasText(sub, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun typeInto(index: Int, s: String) {
        rule.onAllNodes(hasSetTextAction())[index].performTextInput(s)
        rule.waitForIdle()
    }

    // ───────── 字体是否可信：中日韩字符应当是 1em 宽 ─────────

    @Test
    fun fontSanity() {
        lateinit var layout: TextLayoutResult
        host {
            AppText("汉汉汉汉汉汉汉汉", style = TextStyle(fontSize = 16.sp))
        }
        val node = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)).fetchSemanticsNodes().first()
        val out = ArrayList<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
        layout = out.first()
        val w = layout.getLineRight(0) - layout.getLineLeft(0)
        val expected = 8 * 16f * 2.625f
        assertTrue("字体测量不可信：8 个汉字宽 $w px，期望约 $expected px", w > expected * 0.85f && w < expected * 1.15f)
    }

    // ───────── 首页 ─────────

    @Test
    fun home() {
        host { HomeScreen(scroll = rememberScrollState(), playIntro = false, onIntroDone = {}, onOpen = {}) }
        audit("首页")
        finish()
    }

    // ───────── 测量类 ─────────

    @Test
    fun ruler() {
        host { RulerTool {} }
        audit("直尺")
        rule.onNodeWithText("接力").performClick()
        rule.waitForIdle()
        audit("直尺·已接力一段")
        finish()
    }

    @Test
    fun protractor() {
        host { ProtractorTool {} }
        audit("量角器")
        finish()
    }

    @Test
    fun levelAndCompass() {
        host { LevelTool {} }
        audit("水平仪（无传感器）")
        finish()
    }

    @Test
    fun levelWithSensor() {
        addSensors(Sensor.TYPE_ACCELEROMETER)
        host { LevelTool {} }
        audit("水平仪")
        finish()
    }

    @Test
    fun compassWithSensor() {
        addSensors(Sensor.TYPE_ROTATION_VECTOR)
        host { CompassTool {} }
        audit("指南针")
        finish()
    }

    // ───────── 二维码 ─────────

    @Test
    fun qrGenerate() {
        host { QrGenTool {} }
        audit("二维码生成·空")
        typeInto(0, "https://example.com/a/very/long/path?with=query&and=more")
        audit("二维码生成·文本")
        rule.onAllNodes(hasText("Wi", substring = true))[0].performClick()
        rule.waitForIdle()
        audit("二维码生成·Wi‑Fi")
        typeInto(0, "MyHomeNetwork")
        typeInto(1, "password123")
        audit("二维码生成·Wi‑Fi 已填")
        finish()
    }

    @Test
    fun scanPanels() {
        host {
            Column(Modifier.padding(horizontal = 20.dp)) {
                PermissionPanel(hasCamera = true, asked = false, onRequest = {}, onSettings = {})
            }
        }
        audit("扫码·授权")
        finish()
    }

    @Test
    fun scanPanelDenied() {
        host { PermissionPanel(hasCamera = true, asked = true, onRequest = {}, onSettings = {}) }
        audit("扫码·被拒绝")
        finish()
    }

    @Test
    fun scanPanelNoCamera() {
        host { PermissionPanel(hasCamera = false, asked = false, onRequest = {}, onSettings = {}) }
        audit("扫码·无相机")
        finish()
    }

    @Test
    fun scanResultSheets() {
        val cases = listOf(
            "链接" to "https://www.example.com/path?a=1",
            "可疑链接" to "http://www.bank.com@evil.example/login",
            "文本" to "WIFI:T:WPA;S:Home;P:12345678;;",
        )
        var idx by mutableStateOf(0)
        rule.setContent {
            val p = remember { Prefs(RuntimeEnvironment.getApplication()) }
            CompositionLocalProvider(LocalPrefs provides p, LocalToast provides { }) {
                ToolboxTheme {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        val text = cases[idx].second
                        ResultSheet(text = text, opened = Links.parse(text) != null, onCopy = {}, onOpen = {}, onContinue = {})
                    }
                }
            }
        }
        for (i in cases.indices) {
            idx = i
            rule.waitForIdle()
            audit("扫码结果·${cases[i].first}")
        }
        finish()
    }

    // ───────── 文本类 ─────────

    @Test
    fun zh() {
        host { ZhTool {} }
        audit("简繁转换·空")
        typeInto(0, "我的头发很干净，后面还有软件。")
        waitForText("頭髮")
        audit("简繁转换·结果")
        finish()
    }

    @Test
    fun crypto() {
        host { CryptoTool {} }
        audit("加解密·空")
        typeInto(0, "abc")
        typeInto(1, "这是一段需要加密的文字，包含中文 and English 123.")
        audit("加解密·已输入")
        rule.onAllNodes(hasText("加密"))[1].performClick()
        waitForText("TBX1.")
        audit("加解密·结果")
        finish()
    }

    @Test
    fun cryptoError() {
        host({ it.putInt("crypto_mode", 1) }) { CryptoTool {} }
        typeInto(0, "password")
        typeInto(1, "TBX1.AAAA")
        rule.onAllNodes(hasText("解密"))[1].performClick()
        waitForText("太短")
        audit("加解密·错误")
        finish()
    }

    // ───────── 实用类 ─────────

    @Test
    fun hash() {
        host({
            it.putInt("hash_mode", 1)
            it.putInt("hash_mask", (1 shl HashAlgo.entries.size) - 1)
        }) { HashTool {} }
        audit("文件校验·文本空·全部算法")
        typeInto(0, "abc")
        waitForText("结果")
        audit("文件校验·全部算法结果")
        typeInto(1, "0".repeat(64))
        waitForText("不一致")
        audit("文件校验·不一致")
        finish()
    }

    @Test
    fun hashFileMode() {
        host { HashTool {} }
        audit("文件校验·文件模式")
        finish()
    }

    @Test
    fun coin() {
        host { DiceTool {} }
        audit("硬币")
        finish()
    }

    @Test
    fun dice() {
        host({
            it.putInt("dice_mode", 1)
            it.putInt("dice_count", 6)
            it.putInt("dice_sides", 20)
        }) { DiceTool {} }
        audit("骰子·未掷")
        rule.onNodeWithText("掷骰子").performClick()
        waitForText("合计")
        audit("骰子·已掷")
        finish()
    }

    @Test
    fun randomDefault() {
        host { RandomTool {} }
        audit("随机数")
        finish()
    }

    @Test
    fun randomMany() {
        host({
            it.putString("rnd_count", "1000")
            it.putString("rnd_max", "1000000000")
        }) { RandomTool {} }
        rule.onNodeWithText("生成").performClick()
        waitForText("共 1000 个")
        audit("随机数·1000 个")
        finish()
    }

    @Test
    fun randomError() {
        host({
            it.putInt("rnd_mode", 1)
            it.putString("rnd_min", "9")
            it.putString("rnd_max", "1")
        }) { RandomTool {} }
        rule.onNodeWithText("生成").performClick()
        waitForText("最小值不能大于最大值")
        audit("随机数·错误")
        finish()
    }

    @Test
    fun units() {
        val names = Units.categories.map { it.name }.toSet()
        host { UnitTool {} }
        for (c in Units.categories) {
            rule.onAllNodes(hasText(c.name))[0].performScrollTo().performClick()
            rule.waitForIdle()
            audit("单位换算·${c.name}", allowOutside = names)
        }
        finish()
    }

    // ───────── 新增：金属 / 光照 ─────────

    private fun sense(type: Int, times: Int, vararg values: Float) {
        rule.runOnIdle {
            val sm = RuntimeEnvironment.getApplication().getSystemService(SensorManager::class.java)
            val event = SensorEventBuilder.newBuilder().setSensor(sm.getDefaultSensor(type)!!).setValues(values).build()
            repeat(times) { shadowOf(sm).sendSensorEventToListeners(event) }
        }
        rule.waitForIdle()
    }

    @Test
    fun metalNoSensor() {
        host { MetalTool {} }
        audit("金属探测（无传感器）")
        finish()
    }

    @Test
    fun metalDetects() {
        addSensors(Sensor.TYPE_MAGNETIC_FIELD)
        host { MetalTool {} }
        audit("金属探测·取基线")
        sense(Sensor.TYPE_MAGNETIC_FIELD, 20, 0f, 0f, 48f)
        waitForText("移动手机开始探测")
        audit("金属探测·待机")
        sense(Sensor.TYPE_MAGNETIC_FIELD, 30, 300f, 200f, 900f)
        waitForText("发现磁性金属")
        audit("金属探测·探到")
        rule.onNodeWithText("归零（", substring = true).performClick()
        waitForText("取基线中")
        finish()
    }

    @Test
    fun lightReads() {
        addSensors(Sensor.TYPE_LIGHT)
        host { LightTool {} }
        audit("光照·无读数")
        sense(Sensor.TYPE_LIGHT, 1, 320f)
        waitForText("适合阅读书写")
        audit("光照·读数")
        sense(Sensor.TYPE_LIGHT, 1, 120000f)
        waitForText("阳光直射")
        audit("光照·强光")
        finish()
    }

    @Test
    fun lightNoSensor() {
        host { LightTool {} }
        audit("光照（无传感器）")
        finish()
    }

    // ───────── 新增：声音 ─────────

    @Test
    fun rain() {
        host { RainTool {} }
        audit("雨声·停止")
        try {
            rule.runOnIdle {
                RainPlayer.status = RainPlayer.Status.Playing
                RainPlayer.endAt = SystemClock.elapsedRealtime() + 90 * 60_000L
            }
            waitForText("后停止")
            audit("雨声·定时播放中")
            rule.runOnIdle { RainPlayer.status = RainPlayer.Status.Paused }
            waitForText("已暂停")
            audit("雨声·暂停")
        } finally {
            RainPlayer.status = RainPlayer.Status.Stopped
            RainPlayer.endAt = 0L
        }
        finish()
    }

    @Test
    fun speaker() {
        host { SpeakerTool {} }
        audit("扬声器清理·排水")
        rule.onAllNodes(hasText("除尘"))[0].performClick()
        rule.waitForIdle()
        audit("扬声器清理·除尘")
        finish()
    }

    // ───────── 新增：密码 / 时间戳 ─────────

    @Test
    fun password() {
        host { PasswordTool {} }
        audit("密码生成")
        finish()
    }

    @Test
    fun passwordLongest() {
        host({ it.putInt("pwd_length", 64) }) { PasswordTool {} }
        audit("密码生成·64 位")
        finish()
    }

    @Test
    fun time() {
        host { TimeTool {} }
        audit("时间戳·空")
        typeInto(0, "1700000000")
        waitForText("ISO 8601")
        audit("时间戳·转时间")
        typeInto(1, "2026-01-02 15:04:05")
        waitForText("毫秒")
        audit("时间戳·两个结果")
        finish()
    }

    @Test
    fun timeErrors() {
        host { TimeTool {} }
        typeInto(0, "abc")
        typeInto(1, "2026-02-30")
        waitForText("认不出这个时间")
        audit("时间戳·错误")
        finish()
    }

    // ───────── 调音器 / 分贝仪 ─────────

    /** 合成信号代替麦克风：start 时一次性送出若干块。 */
    private class FakeMic(
        private val frequency: Double,
        private val amplitude: Double,
        private val block: Int,
        private val blocks: Int = 24,
        override val mutedBySystem: Boolean = false,
    ) : MicSource {
        override val sampleRate = 48_000
        override val unprocessed = true

        override fun start(onBlock: (FloatArray, Int) -> Unit, onError: () -> Unit): Boolean {
            val buf = FloatArray(block)
            var n = 0
            repeat(blocks) {
                for (i in 0 until block) buf[i] = (amplitude * sin(2 * PI * frequency * n++ / sampleRate)).toFloat()
                onBlock(buf, block)
            }
            return true
        }

        override fun stop() = Unit
    }

    private fun grant(vararg permissions: String) {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(*permissions)
    }

    private fun checkTuner() {
        grant(Manifest.permission.RECORD_AUDIO)
        host({ it.putInt("tuner_instrument", 1) }) { TunerScreen({}, FakeMic(110.0, 0.2, 4096)) }
        waitForText("音准")
        waitForText("110.0 Hz")
        audit("调音器·吉他 A2")
        rule.onNodeWithText("E2").performClick()
        waitForText("偏高")
        audit("调音器·锁定 E 弦")
        finish()
    }

    @Test
    fun tuner() = checkTuner()

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-440dpi")
    fun tunerNarrow() = checkTuner()

    @Test
    fun tunerChromaticSilent() {
        grant(Manifest.permission.RECORD_AUDIO)
        host { TunerScreen({}, FakeMic(0.0, 0.0, 4096, blocks = 48)) }
        waitForText("收不到声音")
        audit("调音器·无声")
        finish()
    }

    @Test
    fun meterSilent() {
        grant(Manifest.permission.RECORD_AUDIO)
        host { MeterScreen({}, FakeMic(0.0, 0.0, 4800, blocks = 40)) }
        waitForText("麦克风送来的全是静音")
        audit("分贝仪·收不到声音")
        finish()
    }

    @Test
    fun meterMutedBySystem() {
        grant(Manifest.permission.RECORD_AUDIO)
        host { MeterScreen({}, FakeMic(0.0, 0.0, 4800, blocks = 40, mutedBySystem = true)) }
        waitForText("系统暂时把本应用静音了")
        audit("分贝仪·被系统静音")
        finish()
    }

    @Test
    fun tunerNeedsPermission() {
        host { TunerScreen({}, FakeMic(440.0, 0.2, 4096)) }
        waitForText("需要麦克风权限")
        audit("调音器·未授权")
        finish()
    }

    private fun checkMeter(amplitude: Double, expect: String, screen: String) {
        grant(Manifest.permission.RECORD_AUDIO)
        host { MeterScreen({}, FakeMic(1000.0, amplitude, 4800)) }
        waitForText(expect)
        audit(screen)
        finish()
    }

    // CDD：未处理录音源上 1 kHz、94 dB SPL 对应 -36 dBFS
    @Test
    fun meter() = checkMeter(0.022413, "94.0", "分贝仪")

    @Test
    fun meterLoud() = checkMeter(0.5, "戴耳塞", "分贝仪·超过 85")

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-440dpi")
    fun meterLoudNarrow() = checkMeter(0.5, "戴耳塞", "分贝仪·超过 85（窄屏）")

    // ───────── 速度表 ─────────

    private fun gpsFeature() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION_GPS, true)
        shadowOf(app.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
    }

    private fun gps(second: Int, lat: Double, speedMs: Float) {
        rule.runOnIdle {
            val lm = RuntimeEnvironment.getApplication().getSystemService(LocationManager::class.java)
            val loc = Location(LocationManager.GPS_PROVIDER).apply {
                latitude = lat
                longitude = 120.0
                accuracy = 4f
                speed = speedMs
                bearing = 45f
                time = 1_000L * second
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() + 1_000_000_000L * second   // 太旧的点会被丢掉
            }
            shadowOf(lm).simulateLocation(loc)
        }
        rule.waitForIdle()
    }

    private fun checkSpeed() {
        gpsFeature()
        grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        TripStore.trip.reset()
        TripStore.trip.pause()
        try {
            host { SpeedTool {} }
            waitForText("正在定位")
            audit("速度表·定位中")
            for (s in 1..5) gps(s, 30.0 + s * 0.0003, 33.4f)
            waitForText("朝东北")
            waitForText("120.2")
            audit("速度表·行驶中")
            finish()
        } finally {
            TripStore.trip.reset()
            TripStore.trip.pause()
        }
    }

    @Test
    fun speed() = checkSpeed()

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-440dpi")
    fun speedNarrow() = checkSpeed()

    @Test
    fun speedNeedsPreciseLocation() {
        gpsFeature()
        grant(Manifest.permission.ACCESS_COARSE_LOCATION)
        host { SpeedTool {} }
        waitForText("精确位置")
        audit("速度表·只给了大致位置")
        finish()
    }

    // ───────── 单位圆 ─────────

    private fun checkCircle() {
        host { CircleTool {} }
        audit("单位圆·30°")
        fun plus(by: String) = rule.onNodeWithContentDescription("增加 $by").performClick()
        plus("15 度")
        waitForText("45°")
        plus("15 度")
        plus("15 度")
        waitForText("(√6+√2)/4")
        audit("单位圆·75°")
        plus("15 度")
        waitForText("无定义")
        audit("单位圆·90°")
        rule.onNodeWithText("吸附 15°").performClick()
        plus("1 度")
        waitForText("第二象限")
        audit("单位圆·91°")
        rule.onNodeWithText("tan").performClick()
        rule.waitForIdle()
        audit("单位圆·正切")
        repeat(14) { plus("1 度") }
        waitForText("−(2+√3)")
        audit("单位圆·105°")
        rule.onNodeWithText("吸附 15°").performClick()
        repeat(17) { rule.onNodeWithContentDescription("减少 15 度").performClick() }
        waitForText("210°")
        audit("单位圆·210°")
        finish()
    }

    @Test
    fun circle() = checkCircle()

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-440dpi")
    fun circleNarrow() = checkCircle()

    // ───────── NFC ─────────

    private val sampleTag = TagInfo(
        uid = "04:A2:3B:9C:11:5E:80",
        type = "NFC Forum Type 2（如 NTAG）",
        records = listOf(
            NfcContent.Text("你好，这是一张写了文字的标签。", "zh"),
            NfcContent.Link("http://www.bank.com@evil.example/login"),
            NfcContent.Wifi("客厅的无线网络", "password123", false),
            NfcContent.App("com.example.a.very.long.package.name"),
            NfcContent.Mime("text/plain", 20, "hello"),
            NfcContent.Contact("欧阳修文", "+86 138 0013 8000", "someone@example.com", "某某科技有限公司"),
            NfcContent.Shortcut("Rain", true),
            NfcContent.Link("geo:39.908722,116.397499?q=39.908722,116.397499(%E5%A4%A9%E5%AE%89%E9%97%A8)"),
            NfcContent.Link("tel:+8613800138000"),
            NfcContent.Unknown("example.com:custom", 12),
        ),
        hasNdef = true,
        formatable = false,
        capacity = 492,
        used = 210,
        writable = true,
        techs = listOf("NFC-A（ISO 14443-3A）", "MIFARE Ultralight", "NDEF"),
        details = listOf("芯片" to "NTAG215 · 504 字节", "密码保护" to "已启用（写入要密码）", "被读次数" to "128", "ATQA" to "00 44", "SAK" to "00"),
    )

    private fun checkNfc() {
        val state = NfcState()
        var tab by mutableStateOf(0)
        var enabled by mutableStateOf(true)
        host { NfcScreen({}, state, available = true, enabled = enabled, tab = tab, onTab = { tab = it }) }
        audit("NFC·等待标签")
        rule.runOnIdle { state.info = sampleTag }
        waitForText("标签信息")
        audit("NFC·读取结果")
        rule.onNodeWithText("写入").performClick()
        waitForText("文本内容")
        audit("NFC·写文本")
        typeInto(0, "hello")
        waitForText("占用")
        rule.onNodeWithText("写入标签").performScrollTo().performClick()
        waitForText("取消")
        audit("NFC·等待写入")
        rule.onNodeWithText("取消").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("网址").performClick()
        typeInto(0, "example.com")
        waitForText("将写入")
        audit("NFC·写网址")
        rule.onAllNodes(hasText("Wi", substring = true))[0].performClick()
        typeInto(0, "MyHomeNetwork")
        typeInto(1, "password123")
        waitForText("占用")
        audit("NFC·写 Wi‑Fi")
        for (kind in listOf("名片", "电话", "位置", "应用", "快捷")) {
            rule.onAllNodesWithText(kind)[0].performScrollTo().performClick()
            rule.waitForIdle()
            audit("NFC·写$kind")
        }
        waitForText("占用")
        rule.onNodeWithText("管理").performScrollTo().performClick()
        waitForText("清空标签")
        audit("NFC·管理")
        rule.onNodeWithText("锁定…").performScrollTo().performClick()
        audit("NFC·确认锁定")
        rule.onNodeWithText("确定永久锁定").performScrollTo().performClick()
        waitForText("永远无法")
        audit("NFC·等待锁定")
        rule.onNodeWithText("取消").performClick()
        rule.runOnIdle { state.outcome = Outcome(false, "这是未格式化的 MIFARE Classic（常见于门禁卡、饭卡），为避免改坏卡片，不做写入") }
        audit("NFC·清空与错误提示")
        rule.runOnIdle { enabled = false }
        waitForText("NFC 已关闭")
        audit("NFC·已关闭")
        finish()
    }

    @Test
    fun nfcTransitCard() {
        val state = NfcState()
        host { NfcScreen({}, state, available = true, enabled = true, tab = 0, onTab = {}) }
        rule.runOnIdle {
            state.info = sampleTag.copy(
                type = "交通联合卡", records = emptyList(), hasNdef = false, capacity = null, used = null, writable = null,
                transit = TransitCard("交通联合卡", 1_234_56, "5678", "2030-12-31", List(10) { TransitTrip(if (it == 3) 100_00 else -3_60, "2026-12-0${it % 9 + 1} 08:31") }),
            )
        }
        waitForText("最近交易")
        audit("NFC·公交卡")
        finish()
    }

    @Test
    fun nfc() = checkNfc()

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-440dpi")
    fun nfcNarrow() = checkNfc()

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h873dp-440dpi")
    fun homeNarrow() {
        host { HomeScreen(scroll = rememberScrollState(), playIntro = false, onIntroDone = {}, onOpen = {}) }
        audit("首页（窄屏）")
        finish()
    }
}

