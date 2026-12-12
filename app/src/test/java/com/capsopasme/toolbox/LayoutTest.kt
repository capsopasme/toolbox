package com.capsopasme.toolbox

import android.hardware.Sensor
import android.hardware.SensorManager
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.core.HashAlgo
import com.capsopasme.toolbox.core.Links
import com.capsopasme.toolbox.core.Units
import com.capsopasme.toolbox.data.LocalPrefs
import com.capsopasme.toolbox.data.Prefs
import com.capsopasme.toolbox.tools.CompassTool
import com.capsopasme.toolbox.tools.CryptoTool
import com.capsopasme.toolbox.tools.DiceTool
import com.capsopasme.toolbox.tools.HashTool
import com.capsopasme.toolbox.tools.LevelTool
import com.capsopasme.toolbox.tools.LightTool
import com.capsopasme.toolbox.tools.MetalTool
import com.capsopasme.toolbox.tools.PasswordTool
import com.capsopasme.toolbox.tools.PermissionPanel
import com.capsopasme.toolbox.tools.ProtractorTool
import com.capsopasme.toolbox.tools.QrGenTool
import com.capsopasme.toolbox.tools.RainTool
import com.capsopasme.toolbox.tools.RandomTool
import com.capsopasme.toolbox.tools.ResultSheet
import com.capsopasme.toolbox.tools.RulerTool
import com.capsopasme.toolbox.tools.SpeakerTool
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
}

