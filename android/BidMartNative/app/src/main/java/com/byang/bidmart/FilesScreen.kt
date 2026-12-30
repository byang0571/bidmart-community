package com.byang.bidmart

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun FilesScreen(vm: MainViewModel) {
    LaunchedEffect(Unit) { if (!vm.filesLoaded && !vm.filesLoading) vm.loadFiles() }
    Column(Modifier.fillMaxSize()) {
        if (vm.filesLoading && vm.files.isNotEmpty()) LinearProgressIndicator(color = BmLime, trackColor = BmNavy2, modifier = Modifier.fillMaxWidth().height(3.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            item("intro") {
                ScreenIntro("文件库", "图片、视频、配置表、合同模板按供需单归档；支持预览与下载原件，下载保留原文件名。")
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BmPill("${vm.files.size} 个文件", BmLimeSoft, BmGreenText)
                    Spacer(Modifier.width(7.dp))
                    Text("云端共享 · 与 Web 端文件库一致", color = BmMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    SecondaryButton("⟳ 刷新", onClick = { vm.loadFiles() }, enabled = !vm.filesLoading)
                }
            }
            when {
                vm.files.isEmpty() && vm.filesLoading -> item("loading") { LoadingView("正在加载文件库…", Modifier.fillMaxWidth().height(240.dp)) }
                vm.files.isEmpty() && vm.filesError != null -> item("err") { ErrorView(vm.filesError ?: "加载失败") { vm.loadFiles() } }
                vm.files.isEmpty() -> item("empty") { EmptyView("还没有附件", "在供需详情页添加照片、视频、合同模板后，会出现在这里。", actionText = "去供需盘") { vm.goRoot(AppRoute.Listings) } }
                else -> items(vm.files, key = { it.id }) { f -> FileCard(vm, f) }
            }
            item("foot") { Text("图片≤10MB · 视频≤200MB · 文档≤30MB\n支持 JPG / PNG / WebP、MP4 / MOV、PDF / DOCX / XLSX", color = BmSubtle, fontSize = 9.5.sp, lineHeight = 15.sp, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
    }
}

@Composable
private fun FileCard(vm: MainViewModel, f: FileItem) {
    val a = f.toAttachment()
    val localKinds = when { f.kind == "image" -> "图片"; f.kind == "video" -> "视频"; else -> "文档" }
    Surface(color = BmCard, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, if (Regex("合同|协议|contract", RegexOption.IGNORE_CASE).containsMatchIn(f.filename)) Color(0xFFC4DC96) else BmLine), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)).background(when (f.kind) { "video" -> Color(0xFF293C4D); "image" -> Color(0xFFE7EFF0); else -> Color(0xFFE6F0FB) }),
                    contentAlignment = Alignment.Center,
                ) { Text(f.ext, color = if (f.kind == "video") Color.White else Color(0xFF456A9C), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold) }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.filename, color = Color(0xFF34495C), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("$localKinds · ${formatSize(f.size)} · ${shortTime(f.createdAt)}", color = BmSubtle, fontSize = 10.sp, modifier = Modifier.padding(top = 1.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("${f.directionLabel()} ${f.listingCode} · ${f.gpuModel} ${f.listingTitle}", color = BmMuted, fontSize = 10.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(7.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SecondaryButton("预览", onClick = { vm.previewAttachment(a) }, modifier = Modifier.weight(1f), horizontalPadding = 4.dp)
                SecondaryButton("下载 ↓", onClick = { vm.downloadAttachment(a) }, tint = Color(0xFF44650E), enabled = vm.downloadingLabel == null && f.canDownload, modifier = Modifier.weight(1f), horizontalPadding = 4.dp)
                SecondaryButton("关联供需 →", onClick = { vm.openDetail(f.listingId) }, modifier = Modifier.weight(1f), horizontalPadding = 4.dp)
            }
        }
    }
}

private fun FileItem.directionLabel(): String = if (direction == "buy") "采购" else "出售"
