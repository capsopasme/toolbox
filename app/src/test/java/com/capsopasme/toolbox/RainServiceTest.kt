package com.capsopasme.toolbox

import android.app.AlarmManager
import android.content.Intent
import android.media.AudioTrack
import android.os.Looper
import com.capsopasme.toolbox.audio.RainPlayer
import com.capsopasme.toolbox.audio.RainService
import com.capsopasme.toolbox.core.RainKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAudioTrack
import java.time.Duration

/** 前台服务的生命周期：进入前台 → 开始播放或报错 → 停止后彻底收干净。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [StaticTrackShadow::class])
class RainServiceTest {
    @After
    fun reset() {
        RainPlayer.status = RainPlayer.Status.Stopped
        RainPlayer.endAt = 0L
        RainPlayer.error = null
        RainPlayer.fading = false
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
        assertEquals(RainPlayer.Status.Playing, RainPlayer.status)
        assertTrue(RainPlayer.endAt > 0L)
        service.onStartCommand(Intent(RainService.ACTION_PAUSE), 0, 2)
        assertEquals(RainPlayer.Status.Paused, RainPlayer.status)
        service.onStartCommand(Intent(RainService.ACTION_STOP), 0, 3)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))     // 淡出完毕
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

    /** 启动服务并等到开始播放。 */
    private fun playing(minutes: Int): RainService {
        val service = Robolectric.buildService(RainService::class.java).create().get()
        RainPlayer.status = RainPlayer.Status.Preparing
        service.onStartCommand(play(minutes), 0, 1)
        val deadline = System.currentTimeMillis() + 30_000
        while (RainPlayer.status == RainPlayer.Status.Preparing && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(RainPlayer.Status.Playing, RainPlayer.status)
        return service
    }

    private fun RainService.send(action: String, minutes: Int? = null) {
        val intent = Intent(action)
        if (minutes != null) intent.putExtra(RainService.EXTRA_MINUTES, minutes)
        onStartCommand(intent, 0, 2)
    }

    private fun alarms() = shadowOf(RuntimeEnvironment.getApplication().getSystemService(AlarmManager::class.java))

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Test
    fun longPauseIsReclaimedBySystemAlarm() {
        val service = playing(0)
        service.send(RainService.ACTION_PAUSE)
        val alarm = alarms().peekNextScheduledAlarm()
        assertNotNull("暂停后要挂一个系统闹钟，休眠时 Handler 是不走表的", alarm)
        alarms().fireAlarm(alarm!!)
        pass(1)
        assertEquals(RainPlayer.Status.Stopped, RainPlayer.status)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun resumeCancelsTheIdleAlarm() {
        val service = playing(0)
        service.send(RainService.ACTION_PAUSE)
        service.send(RainService.ACTION_RESUME)
        assertEquals(RainPlayer.Status.Playing, RainPlayer.status)
        assertNull(alarms().peekNextScheduledAlarm())
    }

    @Test
    fun sleepFadeCanStillBeStopped() {
        val service = playing(1)
        pass(61)
        assertTrue(RainPlayer.fading)
        assertEquals("淡出时还在出声，界面要能停它", RainPlayer.Status.Playing, RainPlayer.status)
        service.send(RainService.ACTION_STOP)
        assertEquals(RainPlayer.Status.Stopped, RainPlayer.status)
        pass(1)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun sleepFadeEndsByItself() {
        val service = playing(1)
        pass(70)
        assertEquals(RainPlayer.Status.Stopped, RainPlayer.status)
        assertFalse(RainPlayer.fading)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun newTimerDuringSleepFadeKeepsPlaying() {
        val service = playing(1)
        pass(61)
        service.send(RainService.ACTION_TIMER, 30)
        assertFalse(RainPlayer.fading)
        pass(20)
        assertEquals(RainPlayer.Status.Playing, RainPlayer.status)
        assertFalse(shadowOf(service).isStoppedBySelf)
        assertTrue(RainPlayer.endAt > 0L)
    }

    @Test
    fun pauseDuringSleepFadeStopsForGood() {
        val service = playing(1)
        pass(61)
        service.send(RainService.ACTION_PAUSE)
        assertEquals(RainPlayer.Status.Stopped, RainPlayer.status)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }
}

/** Robolectric 没实现 short 数组的写入（恒返回 0），补上后静态音轨才建得起来。 */
@Implements(AudioTrack::class)
class StaticTrackShadow : ShadowAudioTrack() {
    @Implementation
    protected fun native_write_short(data: ShortArray, offset: Int, size: Int, format: Int, blocking: Boolean): Int = size
}
