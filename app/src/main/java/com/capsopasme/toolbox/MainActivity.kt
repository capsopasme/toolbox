package com.capsopasme.toolbox

import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.ToolboxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        // 音量键直接调媒体音量（雨声、扬声器清理、探测提示音）
        volumeControlStream = AudioManager.STREAM_MUSIC
        super.onCreate(savedInstanceState)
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
                ToolboxApp()
            }
        }
    }
}
