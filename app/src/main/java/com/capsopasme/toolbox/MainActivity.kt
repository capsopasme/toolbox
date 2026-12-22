package com.capsopasme.toolbox

import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.capsopasme.toolbox.core.Ndef
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.ToolboxTheme

/** 由快捷标签发起的打开请求。 */
class OpenRequest(val tool: Tool, val play: Boolean)

class MainActivity : ComponentActivity() {
    private var request by mutableStateOf<OpenRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // 音量键直接调媒体音量（雨声、扬声器清理、探测提示音）
        volumeControlStream = AudioManager.STREAM_MUSIC
        super.onCreate(savedInstanceState)
        // 重建或从最近任务回来时，不要把旧标签再执行一遍
        if (savedInstanceState == null) request = parse(intent)
        setContent {
            ToolboxTheme {
                // 本 Activity 自行处理 uiMode 变化（不重建），所以系统栏图标颜色要随主题手动更新。
                val dark = LocalPalette.current.dark
                SideEffect {
                    val style = if (dark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                ToolboxApp(request) { request = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        parse(intent)?.let { request = it }
    }

    private fun parse(intent: Intent?): OpenRequest? {
        if (intent?.action != NfcAdapter.ACTION_NDEF_DISCOVERED) return null
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        val s = Ndef.parseShortcut(intent.dataString) ?: return null
        return Tool.fromName(s.tool)?.let { OpenRequest(it, s.play) }
    }
}
