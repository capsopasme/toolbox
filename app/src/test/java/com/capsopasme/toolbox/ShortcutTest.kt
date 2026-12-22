package com.capsopasme.toolbox

import android.content.Intent
import android.net.Uri
import android.nfc.NfcAdapter
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.tools.Job
import com.capsopasme.toolbox.tools.JobKind
import com.capsopasme.toolbox.tools.NfcState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi")
class ShortcutTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    @After
    fun reset() {
        RainPlayer.status = RainPlayer.Status.Stopped
    }

    private fun tag(uri: String) = Intent(NfcAdapter.ACTION_NDEF_DISCOVERED, Uri.parse(uri))
        .setClass(RuntimeEnvironment.getApplication(), MainActivity::class.java)

    private fun waitFor(text: String) = rule.waitUntil(20_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun manifestAcceptsOnlyToolboxTags() {
        val pm = RuntimeEnvironment.getApplication().packageManager
        assertNotNull(pm.resolveActivity(Intent(NfcAdapter.ACTION_NDEF_DISCOVERED, Uri.parse("toolbox://open/Rain")).addCategory(Intent.CATEGORY_DEFAULT), 0))
        assertNull(pm.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("toolbox://open/Rain")), 0))
    }

    @Test
    fun coldStartOpensToolThenAnotherTagSwitches() {
        ActivityScenario.launch<MainActivity>(tag("toolbox://open/Circle")).use { scenario ->
            waitFor("吸附 15°")
            assertEquals(RainPlayer.Status.Stopped, RainPlayer.status)
            scenario.onActivity { org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(it, "onNewIntent", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Intent::class.java, tag("toolbox://open/Rain?play=1"))) }
            waitFor("棕噪声")
            rule.waitForIdle()
            assertNotEquals("应当开始播放", RainPlayer.Status.Stopped, RainPlayer.status)
            // 返回首页照常可用
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor("工具箱")
        }
    }

    @Test
    fun unknownToolIsIgnored() {
        ActivityScenario.launch<MainActivity>(tag("toolbox://open/Nope")).use { waitFor("工具箱") }
    }

    @Test
    fun jobStateMachine() {
        val s = NfcState()
        val one = Job(JobKind.Erase, null)
        s.arm(one)
        assertTrue(s.pending.getAndSet(null) === one)
        assertTrue(s.finish(one, "A", null))
        assertFalse(s.armed)
        assertEquals("标签已清空", s.outcome!!.message)

        val many = Job(JobKind.Write, null, repeat = true)
        s.arm(many)
        s.pending.getAndSet(null)
        s.finish(many, "A", null)
        assertTrue("连续写入要继续等下一张", s.armed && s.pending.get() === many && s.count == 1 && s.lastUid == "A")
        s.pending.getAndSet(null)
        assertFalse(s.finish(many, "B", "出错"))
        assertEquals(1, s.count)
        // 取消后才返回的结果不能让页面重新进入等待
        s.pending.getAndSet(null)
        s.disarm()
        s.finish(many, "C", null)
        assertFalse(s.armed)
        assertNull(s.pending.get())
    }
}
