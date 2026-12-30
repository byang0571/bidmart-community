package com.byang.bidmart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import java.util.Locale

/** Post-export prompt: lets the user open the PDF or send it to a WeChat chat. */
@Composable
fun ExportedPdfDialog(exported: ExportedPdf, vm: MainViewModel) {
    AlertDialog(
        onDismissRequest = { vm.dismissExportedPdf() },
        containerColor = BmCard,
        icon = {
            Surface(color = BmNavy, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(52.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    BmIcon("fileText", contentDescription = null, tint = BmLime, size = 27.dp)
                }
            }
        },
        title = { Text("PDF 已导出", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(exported.filename, color = BmText, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, lineHeight = 19.sp)
                Spacer(Modifier.height(3.dp))
                Text("已保存到：${exported.savedLocation.substringBeforeLast('/')}", color = BmMuted, fontSize = 11.sp, lineHeight = 16.sp)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("打开查看", onClick = { vm.openExportedPdf() }, modifier = Modifier.weight(1f), horizontalPadding = 8.dp)
                    DarkButton("微信发送", onClick = { vm.shareExportedPdfToWeChat() }, modifier = Modifier.weight(1f), horizontalPadding = 8.dp)
                }
                Spacer(Modifier.height(7.dp))
                Text("微信发送会进入微信的「发送给朋友」界面，选择聊天后即可发送这份 PDF。", color = BmSubtle, fontSize = 10.5.sp, lineHeight = 15.sp)
            }
        },
        confirmButton = { TextButton(onClick = { vm.dismissExportedPdf() }) { Text("关闭") } },
    )
}

private fun pdfExportSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

/**
 * Blocking, measured progress for both PDF variants. While the server is
 * generating the reportlab document we show an indeterminate bar; when headers
 * arrive this switches to the real downloaded/total percentage, then to the
 * final save-to-device step before the success dialog appears.
 */
@Composable
fun PdfExportProgressDialog(progress: PdfExportProgress) {
    val knownTotal = progress.totalBytes > 0L
    val stageTitle = when (progress.stage) {
        PdfExportStage.GENERATING -> "正在生成 PDF…"
        PdfExportStage.DOWNLOADING -> if (knownTotal) "正在下载 PDF…" else "正在接收 PDF…"
        PdfExportStage.SAVING -> "正在保存 PDF…"
    }
    val hint = when (progress.stage) {
        PdfExportStage.GENERATING -> "服务器正在排版并准备文件，请稍候。"
        PdfExportStage.DOWNLOADING -> "导出完成后可直接打开查看或通过微信发送。"
        PdfExportStage.SAVING -> "正在写入「下载/BidMart」，马上就好。"
    }
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        containerColor = BmCard,
        icon = {
            Surface(color = BmNavy, shape = RoundedCornerShape(14.dp), modifier = Modifier.size(52.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    BmIcon("fileText", contentDescription = null, tint = BmLime, size = 27.dp)
                }
            }
        },
        title = { Text("正在导出 PDF", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(progress.filename, color = BmText, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, lineHeight = 19.sp)
                Spacer(Modifier.height(3.dp))
                Text(
    if (progress.internal) "内部完整版 · 含原始消息与原单居间费信息" else "对外脱敏版 · 隐藏敏感信息",
                    color = BmMuted, fontSize = 11.sp, lineHeight = 16.sp,
                )
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(stageTitle, color = BmText, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        if (knownTotal && progress.stage != PdfExportStage.SAVING && progress.bytesPerSecond > 0L) {
                            Text(
                                "实际速度 " + pdfExportSize(progress.bytesPerSecond) + "/s",
                                color = BmMuted, fontSize = 10.5.sp, lineHeight = 15.sp,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    if (knownTotal) {
                        Text("${progress.percent}%", color = BmGreenText, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (knownTotal) {
                    LinearProgressIndicator(
                        progress = { progress.fraction },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)),
                        color = BmLime, trackColor = BmLine, strokeCap = StrokeCap.Round,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            "${pdfExportSize(progress.downloadedBytes)} / ${pdfExportSize(progress.totalBytes)}",
                            color = BmMuted, fontSize = 10.5.sp,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (progress.stage == PdfExportStage.SAVING) "下载完成" else "剩余 ${pdfExportSize((progress.totalBytes - progress.downloadedBytes).coerceAtLeast(0L))}",
                            color = BmMuted, fontSize = 10.5.sp,
                        )
                    }
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)),
                        color = BmLime, trackColor = BmLine, strokeCap = StrokeCap.Round,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("正在等待服务器返回 PDF…", color = BmMuted, fontSize = 10.5.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text(hint, color = BmSubtle, fontSize = 10.5.sp, lineHeight = 15.sp)
            }
        },
        confirmButton = {},
    )
}
