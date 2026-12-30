package com.byang.bidmart

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Native file operations: previews, MediaStore downloads, share intents. */
object FileStore {
    private fun sharedDir(context: Context): File = File(context.cacheDir, "shared").apply { mkdirs() }
    private fun downloadsDir(context: Context): File =
        File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "BidMart").apply { mkdirs() }

    fun displayName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) {
                    val idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cur.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment?.substringAfterLast('/') ?: "attachment"
    }

    fun displaySize(context: Context, uri: Uri): Long {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) {
                    val idx = cur.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cur.isNull(idx)) return cur.getLong(idx)
                }
            }
        } catch (_: Exception) {}
        return 0L
    }

    fun decodeBitmap(bytes: ByteArray, maxSide: Int = 1600): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /** Render up to five pages of an in-memory PDF with android.graphics.pdf.PdfRenderer. */
    suspend fun renderPdfPages(context: Context, bytes: ByteArray, maxPages: Int = 5): List<Bitmap> = withContext(Dispatchers.IO) {
        val tmp = File.createTempFile("bidmart-preview-", ".pdf", sharedDir(context))
        try {
            FileOutputStream(tmp).use { it.write(bytes) }
            val pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                val renderer = PdfRenderer(pfd)
                try {
                    val count = minOf(renderer.pageCount, maxPages)
                    val pages = ArrayList<Bitmap>(count)
                    for (i in 0 until count) {
                        val page = renderer.openPage(i)
                        try {
                            val width = 900
                            val height = (width.toFloat() * page.height / page.width).toInt().coerceIn(200, 5000)
                            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, Matrix(), PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            pages.add(bmp)
                        } finally { page.close() }
                    }
                    pages
                } finally { renderer.close() }
            } finally { pfd.close() }
        } finally { tmp.delete() }
    }

    /** Stream an authenticated API path to the public Downloads/BidMart (API 29+) or app downloads folder. */
    suspend fun downloadToDevice(api: ApiClient, context: Context, path: String, filename: String, mime: String): String =
        withContext(Dispatchers.IO) {
            val safe = safeFileName(filename)
            val type = mime.ifBlank { "application/octet-stream" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safe)
                    put(MediaStore.MediaColumns.MIME_TYPE, type)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BidMart")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                    ?: throw ApiException("无法在下载目录创建文件")
                try {
                    val out = resolver.openOutputStream(uri) ?: throw ApiException("无法写入下载目录")
                    out.use { api.copyResponseTo(path, it) }
                    val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                    return@withContext "下载/BidMart/$safe"
                } catch (e: Exception) {
                    try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                    throw e
                }
            } else {
                val target = File(downloadsDir(context), safe)
                FileOutputStream(target).use { api.copyResponseTo(path, it) }
                return@withContext target.absolutePath
            }
        }

    suspend fun saveBytesToDevice(context: Context, bytes: ByteArray, filename: String, mime: String): String =
        withContext(Dispatchers.IO) {
            val safe = safeFileName(filename)
            val type = mime.ifBlank { "application/octet-stream" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safe)
                    put(MediaStore.MediaColumns.MIME_TYPE, type)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BidMart")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                    ?: throw ApiException("无法在下载目录创建文件")
                try {
                    resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw ApiException("无法写入下载目录")
                    val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                    "下载/BidMart/$safe"
                } catch (e: Exception) {
                    try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                    throw e
                }
            } else {
                val target = File(downloadsDir(context), safe)
                FileOutputStream(target).use { it.write(bytes) }
                target.absolutePath
            }
        }

    fun prepareSharedImage(context: Context, filename: String, bytes: ByteArray): File =
        saveToSharedCache(context, filename, bytes)

    fun saveToSharedCache(context: Context, filename: String, bytes: ByteArray): File {
        val file = File(sharedDir(context), safeFileName(filename))
        FileOutputStream(file).use { it.write(bytes) }
        return file
    }

    /** Destination for streaming a large update into the same FileProvider directory. */
    fun sharedCacheFile(context: Context, filename: String): File =
        File(sharedDir(context), safeFileName(filename))

    /** Stream a possibly large attachment (e.g. video) to cache without holding the whole file in RAM. */
    suspend fun streamToSharedCache(api: ApiClient, context: Context, filename: String, path: String): File =
        withContext(Dispatchers.IO) {
            val file = File(sharedDir(context), safeFileName(filename))
            FileOutputStream(file).use { api.copyResponseTo(path, it) }
            file
        }

    fun uriForShared(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".files", file)

    fun openExternally(context: Context, file: File, mime: String) {
        val uri = uriForShared(context, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(Intent.createChooser(intent, "选择打开方式").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            throw ApiException("未安装可打开此文件的查看器，可直接下载原件")
        } catch (_: Exception) {
            throw ApiException("无法打开此文件，可直接下载原件")
        }
    }

    /** Preview a document by opening a local authenticated copy with the system viewer. */
    suspend fun openAttachmentExternally(api: ApiClient, context: Context, attachment: Attachment) {
        val path = attachment.url ?: attachment.downloadUrl ?: throw ApiException("附件没有下载地址")
        val file = streamToSharedCache(api, context, attachment.filename, path)
        openExternally(context, file, attachment.mime)
    }

    fun shareText(context: Context, text: String, title: String = "分享 BidMart") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareImage(context: Context, file: File, text: String) {
        val uri = uriForShared(context, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "分享二维码").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private const val WECHAT_PACKAGE = "com.tencent.mm"

    private fun queryWeChatShareActivities(context: Context, probe: Intent): List<WeChatShareActivity> {
        val pm = context.packageManager
        val infos: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(probe, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return infos
            .filter { it.activityInfo.packageName == WECHAT_PACKAGE }
            .map { WeChatShareActivity(it.activityInfo.packageName, it.activityInfo.name, it.loadLabel(pm).toString()) }
    }

    /**
     * Hand the exported PDF to WeChat through the standard Android ACTION_SEND
     * contract. No OpenSDK AppID/signature registration is needed: we resolve
     * the installed WeChat package's own "send to friend/chat" activity and
     * pass a scoped FileProvider content URI with a one-way read grant.
     */
    fun sharePdfToWeChat(context: Context, file: File, displayName: String) {
        if (!file.isFile) throw ApiException("PDF 已不存在，请重新导出")
        val uri = uriForShared(context, file)
        val probe = Intent(Intent.ACTION_SEND).apply {
            setPackage(WECHAT_PACKAGE)
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, displayName)
            putExtra(Intent.EXTRA_TITLE, displayName)
            clipData = ClipData.newUri(context.contentResolver, displayName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val candidates = queryWeChatShareActivities(context, probe)
        if (candidates.isEmpty()) {
            val installed = try {
                context.packageManager.getPackageInfo(WECHAT_PACKAGE, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
            throw ApiException(if (installed) "当前微信版本不支持文件分享，请更新微信后再试" else "未安装微信，无法通过微信发送 PDF")
        }
        val target = WeChatSharePolicy.choose(candidates)
            ?: throw ApiException("当前微信版本没有可用的「发送给朋友」入口，请更新微信后再试")
        val intent = Intent(probe).apply { setClassName(target.packageName, target.className) }
        try {
            context.grantUriPermission(target.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            throw ApiException("未找到微信「发送给朋友」的入口，请更新微信后再试")
        } catch (_: SecurityException) {
            throw ApiException("无法调用微信分享，请重试")
        }
    }
}

/** Preview content held by the ViewModel and shown in a native Compose dialog. */
sealed interface PreviewContent {
    data class Image(val bitmap: Bitmap) : PreviewContent
    data class Pdf(val pages: List<Bitmap>) : PreviewContent
    data class Video(val path: String) : PreviewContent
}
data class PreviewState(
    val title: String, val content: PreviewContent? = null,
    val loading: Boolean = false, val error: String? = null,
)
