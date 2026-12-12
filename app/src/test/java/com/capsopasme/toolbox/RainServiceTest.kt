package com.capsopasme.toolbox

import android.content.Intent
import android.os.Looper
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.audio.RainService
import com.capsopasme.toolbox.core.RainKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** 前台服务的生命周期：进入前台 → 开始播放或报错 → 停止后彻底收干净。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RainServiceTest {
    @After
    fun reset() {
        RainPlayer.status = RainPlayer.Status.Stopped
        RainPlayer.endAt = 0L
        RainPlayer.error = null
    }

    private fun play(minutes: Int) = Intent(RainService.ACTION_PLAY)
        .putExtra(RainService.EXTRA_KIND, RainKind.Drizzle.ordinal)
        .putExtra(RainService.EXTRA_MINUTES, minutes)
        .putExtra(RainService.EXTRA_VOLUME, 0.5f)

    @Test
    fun startsInForegroundAndStopsCleanly() {
        val controller = Robolectric.buildService(RainService::class.java).create()
        val service = controller.get()
        RainPlayer.status = RainPlayer.Status.Preparing
        service.onStartCommand(play(15), 0, 1)
        assertNotNull("必须立刻进入前台", shadowOf(service).lastForegroundNotification)

        // 雨声在后台线程合成，等它回到主线程
        val deadline = System.currentTimeMillis() + 30_000
        while (RainPlayer.status == RainPlayer.Status.Preparing && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
            shadowOf(Looper.getMainLooper()).idle()
        }
        // 模拟环境里的音频栈不一定能建出静态音轨：要么在放，要么明确报错并收工
        if (RainPlayer.status == RainPlayer.Status.Playing) {
            assertTrue(RainPlayer.endAt > 0L)
            service.onStartCommand(Intent(RainService.ACTION_PAUSE), 0, 2)
            assertEquals(RainPlayer.Status.Paused, RainPlayer.status)
            service.onStartCommand(Intent(RainService.ACTION_STOP), 0, 3)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))     // 淡出完毕
        } else {
            assertNotNull(RainPlayer.error)
        }
        assertEquals(RainPlayer.Status.Stopped, RainPlayer.status)
        assertEquals(0L, RainPlayer.endAt)
        assertTrue(shadowOf(service).isStoppedBySelf)
        controller.destroy()
    }

    @Test
    fun strayActionAfterProcessRestartStopsItself() {
        val controller = Robolectric.buildService(RainService::class.java).create()
        val service = controller.get()
        service.onStartCommand(Intent(RainService.ACTION_PAUSE), 0, 1)
        assertTrue(shadowOf(service).isStoppedBySelf)
        controller.destroy()
    }
}
