package com.byang.bidmart

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

class ApiException(message: String, val status: Int = 0) : Exception(message)
class UnauthorizedException(message: String = "登录已失效，请重新登录") : Exception(message)

/**
 * Thin native HTTP client for the existing BidMart Flask API.
 * It keeps the Flask session cookie in SharedPreferences so the Android app
 * reads and writes the records on the configured self-hosted server.
 */
class ApiClient(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("bidmart_native_session", Context.MODE_PRIVATE)
    private val resolver = appContext.contentResolver
    var cookie: String? = prefs.getString("cookie", null)
        private set

    companion object {
        val BASE_URL: String = BuildConfig.API_BASE_URL
        const val USER_AGENT = "BidMart-Community-Android/0.1 (native)"
    }

    fun hasStoredSession(): Boolean = !cookie.isNullOrBlank()
    fun clearSession() {
        cookie = null
        prefs.edit().remove("cookie").apply()
    }
    private fun storeCookie(value: String) {
        cookie = value
        prefs.edit().putString("cookie", value).apply()
    }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun urlFor(path: String, query: Map<String, String?> = emptyMap()): String {
        val base = if (path.startsWith("http")) path else BASE_URL + (if (path.startsWith("/")) path else "/$path")
        val q = query.entries.filter { it.value != null && it.value!!.isNotBlank() }
            .joinToString("&") { encode(it.key) + "=" + encode(it.value!!) }
        return if (q.isBlank()) base else base + (if (base.contains("?")) "&" else "?") + q
    }

    private fun open(method: String, path: String, query: Map<String, String?> = emptyMap()): HttpURLConnection {
        val c = URL(urlFor(path, query)).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20_000
        c.readTimeout = 90_000
        c.useCaches = false
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", USER_AGENT)
        c.setRequestProperty("Accept", "application/json, */*")
        cookie?.takeIf { it.isNotBlank() }?.let { c.setRequestProperty("Cookie", it) }
        return c
    }

    private fun captureCookie(c: HttpURLConnection) {
        try {
            for ((name, values) in c.headerFields) {
                if (name != null && name.equals("Set-Cookie", ignoreCase = true) && values != null) {
                    for (v in values) {
                        val first = v.substringBefore(';').trim()
                        if (first.startsWith("session=")) {
                            if (first.length > 8) storeCookie(first) else clearSession()
                        }
                    }
                }
            }
        } catch (_: Exception) {}
    }

    private fun errorMessage(raw: String, fallback: String): String {
        if (raw.isBlank()) return fallback
        return try { JSONObject(raw).optString("error").ifBlank { fallback } } catch (_: Exception) { fallback }
    }

    private fun readAll(stream: InputStream?): String {
        if (stream == null) return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private suspend fun executeText(
        method: String, path: String, body: JSONObject? = null,
        query: Map<String, String?> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val c = open(method, path, query)
        try {
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            } else if (method == "POST" || method == "PATCH") {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            captureCookie(c)
            val text = readAll(if (code in 200..299) c.inputStream else c.errorStream)
            if (code == 401) throw UnauthorizedException(errorMessage(text, "登录已失效，请重新登录"))
            if (code !in 200..299) throw ApiException(errorMessage(text, "请求失败（$code）"), code)
            text
        } finally { c.disconnect() }
    }

    suspend fun requestJson(
        method: String, path: String, body: JSONObject? = null,
        query: Map<String, String?> = emptyMap(),
    ): JSONObject {
        val text = executeText(method, path, body, query)
        if (text.isBlank()) return JSONObject()
        return try { JSONObject(text) } catch (_: Exception) { throw ApiException("服务器返回格式异常") }
    }
    suspend fun getJson(path: String, query: Map<String, String?> = emptyMap()): JSONObject =
        requestJson("GET", path, null, query)
    suspend fun postJson(path: String, body: JSONObject = JSONObject()): JSONObject =
        requestJson("POST", path, body)
    suspend fun patchJson(path: String, body: JSONObject): JSONObject =
        requestJson("PATCH", path, body)
    suspend fun deleteJson(path: String): JSONObject = requestJson("DELETE", path)

    suspend fun getBytes(path: String, query: Map<String, String?> = emptyMap()): ByteArray =
        requestBytes("GET", path, null, query)

    /**
     * Downloads a binary response into memory while reporting *measured* byte
     * progress. PDF exports use this instead of getBytes so the UI can show a
     * real percentage while the 1.2–1.3 MB document is transferred. The first
     * callback also fires before the body is read, after response headers arrive.
     */
    suspend fun getBytesWithProgress(
        path: String,
        query: Map<String, String?> = emptyMap(),
        onProgress: suspend (downloaded: Long, total: Long, bytesPerSecond: Long) -> Unit,
    ): ByteArray = withContext(Dispatchers.IO) {
        val c = open("GET", path, query)
        try {
            val code = c.responseCode
            captureCookie(c)
            if (code == 401) throw UnauthorizedException()
            if (code !in 200..299) throw ApiException(errorMessage(readAll(c.errorStream), "导出失败（$code）"), code)
            val total = c.contentLengthLong.takeIf { it > 0 } ?: 0L
            val out = ByteArrayOutputStream(if (total in 1..16_777_216L) total.toInt() else 64 * 1024)
            val started = System.nanoTime()
            var lastReported = started
            var downloaded = 0L
            withContext(Dispatchers.Main.immediate) { onProgress(0L, total, 0L) }
            c.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    downloaded += n
                    val now = System.nanoTime()
                    if (now - lastReported >= 150_000_000L || (total > 0L && downloaded >= total)) {
                        val seconds = (now - started) / 1_000_000_000.0
                        val speed = if (seconds > 0.0) (downloaded / seconds).toLong() else 0L
                        withContext(Dispatchers.Main.immediate) { onProgress(downloaded, total, speed) }
                        lastReported = now
                    }
                }
            }
            val seconds = (System.nanoTime() - started) / 1_000_000_000.0
            val finalSpeed = if (seconds > 0.0) (downloaded / seconds).toLong() else 0L
            withContext(Dispatchers.Main.immediate) { onProgress(downloaded, total, finalSpeed) }
            out.toByteArray()
        } finally { c.disconnect() }
    }

    /**
     * Stream a response to disk while reporting *measured* progress on the main
     * dispatcher. The callback receives (downloaded bytes, expected total, bytes/s);
     * no timer-driven fake percentages are used. Speed is bytes written divided by
     * monotonic elapsed time, so it reflects the actual network throughput.
     */
    suspend fun downloadFileWithProgress(
        path: String,
        target: File,
        expectedSize: Long = 0L,
        onProgress: suspend (downloaded: Long, total: Long, bytesPerSecond: Long) -> Unit,
    ): Long = withContext(Dispatchers.IO) {
        val c = open("GET", path)
        try {
            val code = c.responseCode
            captureCookie(c)
            if (code == 401) throw UnauthorizedException()
            if (code !in 200..299) throw ApiException(errorMessage(readAll(c.errorStream), "下载失败（$code）"), code)
            val headerSize = c.contentLengthLong.takeIf { it > 0 } ?: 0L
            val total = if (expectedSize > 0L) expectedSize else headerSize
            target.parentFile?.mkdirs()
            var downloaded = 0L
            val started = System.nanoTime()
            var lastReported = started
            withContext(Dispatchers.Main.immediate) { onProgress(0L, total, 0L) }
            c.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        val now = System.nanoTime()
                        if (now - lastReported >= 150_000_000L || (total > 0L && downloaded >= total)) {
                            val seconds = (now - started) / 1_000_000_000.0
                            val speed = if (seconds > 0.0) (downloaded / seconds).toLong() else 0L
                            withContext(Dispatchers.Main.immediate) { onProgress(downloaded, total, speed) }
                            lastReported = now
                        }
                    }
                }
            }
            if (expectedSize > 0L && downloaded != expectedSize) throw ApiException("更新包大小校验失败")
            val seconds = (System.nanoTime() - started) / 1_000_000_000.0
            val finalSpeed = if (seconds > 0.0) (downloaded / seconds).toLong() else 0L
            withContext(Dispatchers.Main.immediate) { onProgress(downloaded, total, finalSpeed) }
            downloaded
        } finally {
            c.disconnect()
        }
    }

    suspend fun postBytes(path: String, body: JSONObject): ByteArray =
        requestBytes("POST", path, body)

    private suspend fun requestBytes(
        method: String, path: String, body: JSONObject?,
        query: Map<String, String?> = emptyMap(),
    ): ByteArray = withContext(Dispatchers.IO) {
        val c = open(method, path, query)
        try {
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val code = c.responseCode
            captureCookie(c)
            if (code == 401) throw UnauthorizedException()
            if (code !in 200..299) throw ApiException(errorMessage(readAll(c.errorStream), "下载失败（$code）"), code)
            c.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally { c.disconnect() }
    }

    /** Stream an authenticated GET resource directly into a caller-owned output stream. */
    suspend fun copyResponseTo(path: String, output: OutputStream, query: Map<String, String?> = emptyMap()) = withContext(Dispatchers.IO) {
        val c = open("GET", path, query)
        try {
            val code = c.responseCode
            captureCookie(c)
            if (code == 401) throw UnauthorizedException()
            if (code !in 200..299) throw ApiException(errorMessage(readAll(c.errorStream), "下载失败（$code）"), code)
            c.inputStream.use { it.copyTo(output, 64 * 1024) }
            output.flush()
        } finally { c.disconnect() }
    }

    private fun fileNameOf(uri: Uri): String {
        try {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) {
                    val idx = cur.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cur.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
        } catch (_: Exception) {}
        return uri.lastPathSegment?.substringAfterLast('/') ?: "attachment"
    }

    suspend fun uploadAttachments(listingId: Int, files: List<Uri>) = withContext(Dispatchers.IO) {
        if (files.isEmpty()) return@withContext
        val boundary = "----BidMartAndroid" + UUID.randomUUID().toString().replace("-", "")
        val c = open("POST", "/api/listings/$listingId/attachments")
        c.connectTimeout = 20_000
        c.readTimeout = 300_000
        c.doOutput = true
        c.setChunkedStreamingMode(64 * 1024)
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        try {
            c.outputStream.use { out ->
                for (uri in files) {
                    val name = fileNameOf(uri).replace("\"", "_").replace("\r", " ").replace("\n", " ")
                    val mime = resolver.getType(uri) ?: "application/octet-stream"
                    val head = "--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"$name\"\r\nContent-Type: $mime\r\n\r\n"
                    out.write(head.toByteArray(Charsets.UTF_8))
                    val input = resolver.openInputStream(uri) ?: throw ApiException("无法读取所选文件：$name")
                    input.use { it.copyTo(out, 64 * 1024) }
                    out.write("\r\n".toByteArray(Charsets.UTF_8))
                }
                out.write("--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            }
            val code = c.responseCode
            captureCookie(c)
            val text = readAll(if (code in 200..299) c.inputStream else c.errorStream)
            if (code == 401) throw UnauthorizedException()
            if (code !in 200..299) throw ApiException(errorMessage(text, "上传失败（$code）"), code)
        } finally { c.disconnect() }
    }

    /** Upload one configuration screenshot for local OCR; returns config_sheet draft JSON. */
    suspend fun recognizeConfigSheet(uri: Uri): JSONObject = withContext(Dispatchers.IO) {
        val boundary = "----BidMartConfig" + UUID.randomUUID().toString().replace("-", "")
        val c = open("POST", "/api/config-sheet/recognize")
        c.connectTimeout = 20_000
        c.readTimeout = 120_000
        c.doOutput = true
        c.setChunkedStreamingMode(64 * 1024)
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        try {
            c.outputStream.use { out ->
                val name = fileNameOf(uri).replace("\"", "_").replace("\r", " ").replace("\n", " ")
                val mime = resolver.getType(uri) ?: "image/jpeg"
                val head = "--$boundary\r\nContent-Disposition: form-data; name=\"image\"; filename=\"$name\"\r\nContent-Type: $mime\r\n\r\n"
                out.write(head.toByteArray(Charsets.UTF_8))
                val input = resolver.openInputStream(uri) ?: throw ApiException("无法读取所选配置单图片")
                input.use { it.copyTo(out, 64 * 1024) }
                out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
            }
            val code = c.responseCode
            captureCookie(c)
            val text = readAll(if (code in 200..299) c.inputStream else c.errorStream)
            if (code == 401) throw UnauthorizedException(errorMessage(text, "登录已失效，请重新登录"))
            if (code !in 200..299) throw ApiException(errorMessage(text, "配置单识别失败（$code）"), code)
            JSONObject(text)
        } finally { c.disconnect() }
    }
}
