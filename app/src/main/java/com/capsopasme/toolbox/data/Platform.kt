package com.capsopasme.toolbox.data

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PersistableBundle
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.capsopasme.toolbox.core.QrBits
import java.io.File

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 复制到剪贴板。内容太大时系统会拒绝（TransactionTooLarge），返回 false 而不是崩溃。 */
fun copyToClipboard(ctx: Context, text: String, sensitive: Boolean = false): Boolean {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = ClipData.newPlainText("toolbox", text)
    if (sensitive && Build.VERSION.SDK_INT >= 33) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    return try {
        cm.setPrimaryClip(clip)
        true
    } catch (e: RuntimeException) {
        false
    }
}

fun readClipboard(ctx: Context): String? = try {
    val clip = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip
    if (clip == null || clip.itemCount == 0) null else clip.getItemAt(0).coerceToText(ctx)?.toString()
} catch (e: RuntimeException) {
    null
}

/**
 * 在默认浏览器中打开链接。用“浏览器”选择器限定接收方，避免链接被其他 App 的深链接抢走；
 * 要打开的网址放在主 Intent 里（放进 ACTION_MAIN 里浏览器只会打开首页、不会加载它）。
 */
fun openInBrowser(ctx: Context, url: String): Boolean {
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(url).normalizeScheme())
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val browsersOnly = Intent(Intent.ACTION_VIEW, Uri.fromParts("http", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
    return try {
        ctx.startActivity(Intent(view).apply { selector = browsersOnly })
        true
    } catch (e: Exception) {
        try {
            ctx.startActivity(view)
            true
        } catch (e2: Exception) {
            false
        }
    }
}

/** 把二维码渲染为带白色静区的位图。 */
fun renderQrBitmap(bits: QrBits, moduleSize: Int, quiet: Int = 4): Bitmap {
    val n = bits.size + quiet * 2
    val side = n * moduleSize
    val px = IntArray(side * side) { -1 }
    for (y in 0 until bits.size) {
        for (x in 0 until bits.size) {
            if (!bits[x, y]) continue
            val x0 = (x + quiet) * moduleSize
            val y0 = (y + quiet) * moduleSize
            for (dy in 0 until moduleSize) {
                val base = (y0 + dy) * side + x0
                for (dx in 0 until moduleSize) px[base + dx] = 0xFF000000.toInt()
            }
        }
    }
    return Bitmap.createBitmap(px, side, side, Bitmap.Config.ARGB_8888)
}

fun saveBitmapToGallery(ctx: Context, bmp: Bitmap, name: String): Boolean {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Toolbox")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = ctx.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    return try {
        resolver.openOutputStream(uri)?.use { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) { "compress" } }
            ?: error("no stream")
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        false
    }
}

fun shareBitmap(ctx: Context, bmp: Bitmap, name: String): Boolean = try {
    val dir = File(ctx.cacheDir, "qr").apply { mkdirs() }
    val file = File(dir, "$name.png")
    file.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) { "compress" } }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (e: Exception) {
    false
}
