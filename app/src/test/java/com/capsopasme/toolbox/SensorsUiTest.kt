package com.capsopasme.toolbox

import android.view.View
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import com.capsopasme.toolbox.ui.ChangeCounter
import com.capsopasme.toolbox.ui.KeepScreenOnWhileActive
import com.capsopasme.toolbox.ui.rememberSmooth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SensorsUiTest {
    @get:Rule
    val rule = createComposeRule()

    /** 时钟由测试手动拨时，状态写入要自己发出通知。 */
    private fun change(block: () -> Unit) = rule.runOnUiThread {
        block()
        Snapshot.sendApplyNotifications()
    }

    /** 传感器 30Hz、屏幕 60Hz：目标每两帧变一次，动画不能每次都白等一帧。 */
    @Test
    fun smoothingMovesOnEveryFrameWhileTheTargetKeepsChanging() {
        var target by mutableFloatStateOf(0f)
        lateinit var smooth: State<Float>
        rule.setContent { smooth = rememberSmooth(tauMs = 80f, eps = 0.001f) { target } }
        rule.mainClock.autoAdvance = false
        var previous = 0f
        var stalled = 0
        for (frame in 0 until 30) {
            if (frame % 2 == 0) change { target = 10f * (frame + 2) }
            rule.mainClock.advanceTimeByFrame()
            val now = rule.runOnUiThread { smooth.value }
            if (frame >= 2 && now <= previous) stalled++
            previous = now
        }
        assertEquals(0, stalled)
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(target, rule.runOnUiThread { smooth.value }, 0.01f)
    }

    @Test
    fun screenIsReleasedWhenNothingChangesAndHeldAgainOnActivity() {
        var activity by mutableIntStateOf(0)
        lateinit var view: View
        rule.setContent {
            view = LocalView.current
            KeepScreenOnWhileActive(activity, timeoutMs = 1_000)
        }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(100)
        assertTrue(rule.runOnUiThread { view.keepScreenOn })
        rule.mainClock.advanceTimeBy(1_500)
        assertFalse(rule.runOnUiThread { view.keepScreenOn })
        change { activity++ }
        rule.mainClock.advanceTimeBy(100)
        assertTrue(rule.runOnUiThread { view.keepScreenOn })
    }

    @Test
    fun changeCounterIgnoresJitterAroundTheAnchor() {
        val c = ChangeCounter(1f)
        c.feed(10f)
        val first = c.count
        repeat(100) { c.feed(if (it % 2 == 0) 10.6f else 9.4f) }
        assertEquals(first, c.count)
        c.feed(11.5f)
        assertEquals(first + 1, c.count)
    }
}
