package com.capsopasme.toolbox.tools

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.capsopasme.toolbox.ui.AppIcon
import com.capsopasme.toolbox.ui.AppText
import com.capsopasme.toolbox.ui.FlatButton
import com.capsopasme.toolbox.ui.Ic
import com.capsopasme.toolbox.ui.LocalPalette
import com.capsopasme.toolbox.ui.T

/** 一组运行时权限的当前状态。 */
internal class Access(
    val granted: Set<String>,
    /** 本次进入页面后是否已经弹过授权框。 */
    val asked: Boolean,
    val request: () -> Unit,
)

private fun grantedOf(ctx: Context, permissions: Array<out String>): Set<String> =
    permissions.filter { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }.toSet()

/** 进入页面时请求一次权限；从系统设置返回后重新检查。 */
@Composable
internal fun rememberAccess(vararg permissions: String): Access {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(grantedOf(ctx, permissions)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = grantedOf(ctx, permissions)
        asked = true
    }
    LifecycleResumeEffect(Unit) {
        granted = grantedOf(ctx, permissions)
        onPauseOrDispose { }
    }
    val list = remember { arrayOf(*permissions) }
    LaunchedEffect(Unit) {
        // 已经给了一部分（比如只给大致位置）就不再自动弹框，由页面上的按钮发起
        if (!asked && granted.isEmpty()) launcher.launch(list)
    }
    return Access(granted, asked) { launcher.launch(list) }
}

internal fun openSettings(ctx: Context, action: String, data: Uri? = null) {
    try {
        ctx.startActivity(Intent(action, data).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
}

internal fun openAppSettings(ctx: Context) =
    openSettings(ctx, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))

/** 占满内容区的提示：图标、标题、说明和最多两个按钮。 */
@Composable
internal fun NoticePanel(
    icon: Ic,
    title: String,
    message: String,
    modifier: Modifier = Modifier.fillMaxSize(),
    action: String? = null,
    onAction: () -> Unit = {},
    secondary: String? = null,
    onSecondary: () -> Unit = {},
) {
    val pal = LocalPalette.current
    Column(
        modifier.padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AppIcon(icon, pal.accent, size = 44.dp)
        Spacer(Modifier.height(16.dp))
        AppText(title, style = T.heading, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        AppText(message, Modifier.fillMaxWidth(), T.caption, pal.textSecondary, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            FlatButton(action, onAction, Modifier.fillMaxWidth())
        }
        if (secondary != null) {
            Spacer(Modifier.height(10.dp))
            FlatButton(secondary, onSecondary, Modifier.fillMaxWidth(), primary = false)
        }
    }
}

/** 权限没给时的整页提示。系统不再弹框时按钮改为打开应用设置。 */
@Composable
internal fun AccessPanel(access: Access, icon: Ic, title: String, message: String) {
    val ctx = LocalContext.current
    NoticePanel(
        icon, title, message,
        action = if (access.asked) "打开系统设置" else "授权",
        onAction = if (access.asked) ({ openAppSettings(ctx) }) else access.request,
        secondary = if (access.asked) "重新请求" else null,
        onSecondary = access.request,
    )
}

/** 麦克风只给静音时的说明（调音器、分贝仪共用）。 */
@Composable
internal fun DeafHint(mutedBySystem: Boolean) {
    AppText(
        if (mutedBySystem) {
            "系统暂时把本应用静音了，\n可能有别的应用正占着麦克风。"
        } else {
            "麦克风送来的全是静音。\n请检查系统麦克风开关和麦克风切断工具。"
        },
        Modifier.fillMaxWidth().padding(top = 8.dp),
        T.caption,
        LocalPalette.current.textSecondary,
        textAlign = TextAlign.Center,
    )
}
