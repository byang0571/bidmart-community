package com.byang.bidmart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal const val BUNDLED_HOT_VERSION = 1
internal const val UPDATE_KIND_NATIVE = "native"
internal const val UPDATE_KIND_HOT = "hot"
internal const val UPDATE_KIND_LATEST = "latest"

/** Allow-listed, data-only copy. A hot update can never introduce code or arbitrary UI. */
data class HotContent(
    val loginKicker: String = "GPU SUPPLY & DEMAND",
    val loginTitle1: String = "算力供需",
    val loginTitle2: String = "清清楚楚",
    val loginLede: String = "把一条消息，做成一张有据可依的供需单。",
    val loginButton: String = "进入工作台",
    val loginFootNote: String = "同一账号 · 同一份云端数据",
    val noticeId: String = "",
    val noticeTitle: String = "",
    val noticeBody: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("login_kicker", loginKicker)
        .put("login_title_1", loginTitle1)
        .put("login_title_2", loginTitle2)
        .put("login_lede", loginLede)
        .put("login_button", loginButton)
        .put("login_foot_note", loginFootNote)
        .put("notice_id", noticeId)
        .put("notice_title", noticeTitle)
        .put("notice_body", noticeBody)

    companion object {
        fun fromJson(o: JSONObject?): HotContent {
            if (o == null) return HotContent()
            fun str(key: String, fallback: String, max: Int): String =
                o.text(key, "").trim().take(max).ifBlank { fallback }
            return HotContent(
                loginKicker = str("login_kicker", "GPU SUPPLY & DEMAND", 48),
                loginTitle1 = str("login_title_1", "算力供需", 24),
                loginTitle2 = str("login_title_2", "清清楚楚", 24),
                loginLede = str("login_lede", "把一条消息，做成一张有据可依的供需单。", 80),
                loginButton = str("login_button", "进入工作台", 20),
                loginFootNote = str("login_foot_note", "同一账号 · 同一份云端数据", 64),
                noticeId = o.text("notice_id", "").trim().take(64),
                noticeTitle = o.text("notice_title", "").trim().take(24),
                noticeBody = o.text("notice_body", "").trim().take(240),
            )
        }
    }
}

data class HotUpdate(
    val version: Int,
    val notes: List<String>,
    val content: HotContent,
    val publishedAt: String = "",
)

data class NativeUpdate(
    val versionCode: Int,
    val versionName: String,
    val url: String,
    val sha256: String,
    val size: Long,
    val notes: List<String>,
    val publishedAt: String = "",
    val mandatory: Boolean = false,
)

data class UpdatePrompt(
    val kind: String,
    val title: String,
    val subtitle: String,
    val notes: List<String>,
    val native: NativeUpdate? = null,
    val hot: HotUpdate? = null,
    val mandatory: Boolean = false,
)

data class UpdateDownloadProgress(
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val bytesPerSecond: Long = 0L,
    val verifying: Boolean = false,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toDouble() / totalBytes).coerceIn(0.0, 1.0).toFloat() else 0f
    val percent: Int get() = (fraction * 100f).toInt().coerceIn(0, 100)
}

internal fun jsonStringList(a: JSONArray?, maxItems: Int = 16, maxLength: Int = 280): List<String> {
    if (a == null) return emptyList()
    val out = ArrayList<String>()
    for (i in 0 until minOf(a.length(), maxItems)) {
        val s = a.optString(i, "").trim()
        if (s.isNotEmpty()) out.add(s.take(maxLength))
    }
    return out
}

internal fun jsonStringArray(values: List<String>): JSONArray = JSONArray().apply {
    values.forEach { put(it) }
}

internal fun parseHotUpdate(o: JSONObject?): HotUpdate? {
    if (o == null) return null
    val version = o.optInt("version", 0)
    if (version <= 0) return null
    return HotUpdate(
        version = version,
        notes = jsonStringList(o.arrOrNull("notes")),
        content = HotContent.fromJson(o.objOrNull("content")),
        publishedAt = o.text("published_at", ""),
    )
}

internal fun parseNativeUpdate(o: JSONObject?): NativeUpdate? {
    if (o == null) return null
    val code = o.optInt("version_code", 0)
    if (code <= 0) return null
    return NativeUpdate(
        versionCode = code,
        versionName = o.text("version_name", ""),
        url = o.text("url", ""),
        sha256 = o.text("sha256", "").lowercase(),
        size = o.optLong("size", 0L),
        notes = jsonStringList(o.arrOrNull("notes")),
        publishedAt = o.text("published_at", ""),
        mandatory = o.optBoolean("mandatory", false),
    )
}

private fun formatUpdateSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f MB".format(java.util.Locale.ROOT, bytes / 1048576.0)
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> ""
}

internal fun nativePrompt(info: NativeUpdate, currentVersion: String): UpdatePrompt {
    val size = formatUpdateSize(info.size)
    val subtitle = buildString {
        append("当前 v").append(currentVersion)
        if (info.versionName.isNotBlank()) append(" → v").append(info.versionName)
        if (size.isNotBlank()) append(" · ").append(size)
    }
    return UpdatePrompt(
        kind = UPDATE_KIND_NATIVE, title = "发现新版本", subtitle = subtitle,
        notes = info.notes, native = info, mandatory = info.mandatory,
    )
}

internal fun hotPrompt(info: HotUpdate): UpdatePrompt = UpdatePrompt(
    kind = UPDATE_KIND_HOT, title = "有内容更新", subtitle = "无需安装，立即生效",
    notes = info.notes, hot = info,
)

/**
 * Shows the server-provided release notes before a hot content change or a native
 * package update. Hot updates are data-only; native code still goes through Android's
 * package installer after a SHA-256 verification, so nothing executable is hot-loaded.
 */
@Composable
fun AppUpdateDialog(vm: MainViewModel) {
    val prompt = vm.updatePrompt ?: return
    val busy = vm.updateDownloading
    val dismissible = !busy && !prompt.mandatory
    Dialog(
        onDismissRequest = { if (dismissible) vm.dismissUpdatePrompt() },
        properties = DialogProperties(dismissOnBackPress = dismissible, dismissOnClickOutside = dismissible),
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp), color = Color.White,
            tonalElevation = AlertDialogDefaults.TonalElevation,
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(BmNavy),
                        contentAlignment = Alignment.Center,
                    ) {
                        BmIcon(
                            if (prompt.kind == UPDATE_KIND_NATIVE) "download" else "refresh",
                            tint = BmLime, size = 21.dp,
                        )
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            prompt.title, style = MaterialTheme.typography.titleLarge,
                            color = BmText, fontWeight = FontWeight.ExtraBold,
                        )
                        Text(prompt.subtitle, color = BmMuted, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("更新说明", color = Color(0xFF64805B), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = .8.sp)
                Spacer(Modifier.height(7.dp))
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 310.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val notes = prompt.notes.ifEmpty { listOf("界面与体验细节优化。") }
                    notes.forEach { note ->
                        Row(verticalAlignment = Alignment.Top) {
                            Text("·", color = BmGreenText, fontSize = 19.sp, lineHeight = 20.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.width(6.dp))
                            Text(note, color = BmText, fontSize = 12.5.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
                if (prompt.kind == UPDATE_KIND_NATIVE) {
                    Text(
                        "下载完成后交给系统安装；安装期间可能会重启 App。",
                        color = BmSubtle, fontSize = 10.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 10.dp),
                    )
                }
                if (busy && prompt.kind == UPDATE_KIND_NATIVE) {
                    val progress = vm.updateDownloadProgress
                        ?: UpdateDownloadProgress(totalBytes = prompt.native?.size ?: 0L)
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (progress.verifying) "正在校验安装包" else "正在下载更新包",
                                color = BmText, fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "${formatDownloadBytes(progress.downloadedBytes)} / ${formatDownloadBytes(progress.totalBytes)}",
                                color = BmMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Text("${progress.percent}%", color = BmGreenText, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress.fraction },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)),
                        color = BmLime, trackColor = BmLine, strokeCap = StrokeCap.Round,
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (progress.verifying) {
                            Text("SHA-256 校验中…", color = BmMuted, fontSize = 10.5.sp)
                        } else {
                            Text("实际速度", color = BmMuted, fontSize = 10.5.sp)
                            Spacer(Modifier.width(5.dp))
                            Text("${formatDownloadSpeed(progress.bytesPerSecond)}/s", color = BmText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (progress.verifying) "下载已完成" else "剩余 ${formatDownloadBytes((progress.totalBytes - progress.downloadedBytes).coerceAtLeast(0L))}",
                            color = BmMuted, fontSize = 10.5.sp,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (prompt.kind == UPDATE_KIND_LATEST) {
                        Button(
                            onClick = { vm.dismissUpdatePrompt() }, colors = ButtonDefaults.buttonColors(containerColor = BmNavy, contentColor = Color.White),
                            shape = RoundedCornerShape(10.dp),
                        ) { Text("知道了", fontWeight = FontWeight.Bold) }
                    } else {
                        if (!prompt.mandatory) {
                            TextButton(onClick = { vm.dismissUpdatePrompt() }, enabled = !busy) {
                                Text("稍后", color = BmMuted, fontSize = 13.sp)
                            }
                        }
                        Button(
                            onClick = { vm.confirmUpdate() }, enabled = !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = BmNavy, contentColor = Color.White),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                when {
                                    busy && prompt.kind == UPDATE_KIND_NATIVE -> "正在下载…"
                                    busy -> "正在应用…"
                                    prompt.kind == UPDATE_KIND_NATIVE -> "下载并更新"
                                    else -> "立即更新"
                                },
                                fontWeight = FontWeight.Bold, fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatDownloadBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

private fun formatDownloadSpeed(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytesPerSecond / (1024.0 * 1024.0))
    bytesPerSecond >= 1024L -> String.format(Locale.US, "%.1f KB", bytesPerSecond / 1024.0)
    else -> "$bytesPerSecond B"
}
