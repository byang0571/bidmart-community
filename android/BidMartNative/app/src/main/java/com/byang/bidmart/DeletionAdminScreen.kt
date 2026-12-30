package com.byang.bidmart

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeletionAdminScreen(vm: MainViewModel) {
    LaunchedEffect(Unit) { if (vm.deletions.isEmpty() && !vm.deletionsLoading) vm.loadDeletions() }
    var step1 by remember { mutableStateOf<DeletionItem?>(null) }
    var step2 by remember { mutableStateOf<DeletionItem?>(null) }
    var restoreItem by remember { mutableStateOf<DeletionItem?>(null) }
    var confirmText by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScreenIntro("删除管理", "用户点击删除后，供需单只从前台隐藏；只有管理员在此核对影响范围并二次确认后，系统才会物理删除供需单、全部附件与文件、分享和关联数据。不可恢复。")
        Surface(color = Color(0xFFF4F9FD), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Color(0xFFC9DDEB)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("两阶段删除规则", color = Color(0xFF20547A), fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("① 用户删除：仅隐藏并进入本页；② 管理员处理：可恢复显示，或点击「彻底删除 → 下一步 → 输入完整供需单编号」完成二次确认后才真正清除。", color = Color(0xFF45667F), fontSize = 11.5.sp, lineHeight = 18.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("待处理 ${vm.deletions.size} 条", color = BmText, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            SecondaryButton("⟳ 刷新", onClick = { vm.loadDeletions() }, horizontalPadding = 8.dp)
        }
        if (vm.deletionsLoading && vm.deletions.isEmpty()) LoadingView("正在加载待删除供需单…")
        else if (vm.deletionsError != null && vm.deletions.isEmpty()) ErrorView(vm.deletionsError ?: "加载失败") { vm.loadDeletions() }
        else if (vm.deletions.isEmpty()) EmptyView("暂无待处理的删除申请", "用户删除自己发布的供需单后会出现在这里，等待管理员恢复显示或二次确认彻底清除。")
        else {
            vm.deletions.forEach { d ->
                Surface(color = BmCard, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BmLine), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d.code, color = Color(0xFF355775), fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            BmPill("待管理员处理", BmAmberBg, BmAmber)
                        }
                        Text(d.title.ifBlank { "未命名供需单" }, style = MaterialTheme.typography.titleLarge, color = BmText, modifier = Modifier.padding(top = 5.dp))
                        Text("发布人：${d.ownerName.ifBlank { "未知" }} · 移除人：${d.deletedByName.ifBlank { "未知" }}", color = BmMuted, fontSize = 11.5.sp, modifier = Modifier.padding(top = 4.dp))
                        Text("移除时间：${d.deletedAt.ifBlank { "—" }} · 创建于 ${d.createdAt.take(10)}", color = BmSubtle, fontSize = 10.5.sp, modifier = Modifier.padding(top = 2.dp))
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            SoftTag("附件 ${d.attachments}")
                            SoftTag("磁盘文件 ${d.files}")
                            SoftTag("分享 ${d.shares}")
                            SoftTag("关联审计 ${d.auditLogs}")
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            SecondaryButton("恢复显示", onClick = { restoreItem = d }, enabled = vm.busyAction == null, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
                            SecondaryButton("彻底删除", onClick = { step1 = d }, enabled = vm.busyAction == null, tint = BmRed, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
                        }
                    }
                }
            }
        }
        Text("只有管理员可访问本页；非管理员调用接口会被服务器拒绝。最终清除接口还要求提交准确编号。", color = BmSubtle, fontSize = 10.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 3.dp))
    }
    step1?.let { d ->
        AlertDialog(
            onDismissRequest = { step1 = null }, containerColor = BmCard,
            title = { Text("彻底删除 · 第一步确认") },
            text = {
                Column {
                    Text("${d.code} · ${d.title.ifBlank { "未命名供需单" }}", color = BmText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("这将永久删除且无法恢复：\n· 供需单整行记录\n· 全部附件记录与服务器磁盘文件（${d.attachments} 条 / ${d.files} 个文件）\n· 全部用户的分享链接与二维码（${d.shares} 条）\n· 该供需单关联的创建/编辑/附件/分享/审计记录（${d.auditLogs} 条）", color = BmMuted, fontSize = 12.sp, lineHeight = 19.sp)
                    Spacer(Modifier.height(9.dp))
                    Text("下一步需要输入完整供需单编号再次确认，未匹配不会执行删除。", color = BmAmber, fontSize = 11.5.sp, lineHeight = 18.sp)
                }
            },
            confirmButton = { TextButton(onClick = { confirmText = ""; step2 = d; step1 = null }) { Text("下一步：输入编号二次确认 →", color = BmRed, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { step1 = null }) { Text("取消", color = BmMuted) } },
        )
    }
    step2?.let { d ->
        val ok = confirmText.trim().equals(d.code, ignoreCase = true)
        val loading = vm.busyAction == "deletion_purge_${d.id}"
        AlertDialog(
            onDismissRequest = { if (!loading) step2 = null }, containerColor = BmCard,
            title = { Text("二次确认 · 最终彻底删除") },
            text = {
                Column {
                    Text("这是最后一步。将永久清除 ${d.code} 的全部数据与附件文件，无法撤销。", color = BmRed, fontSize = 12.5.sp, lineHeight = 19.sp)
                    Spacer(Modifier.height(9.dp))
                    Text("请输入完整供需单编号以确认：", color = BmMuted, fontSize = 11.5.sp)
                    Text(d.code, color = Color(0xFF9A382D), fontSize = 15.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp, bottom = 5.dp))
                    OutlinedTextField(
                        value = confirmText, onValueChange = { confirmText = it }, singleLine = true,
                        placeholder = { Text("请输入上方完整编号", color = BmSubtle, fontSize = 12.sp) },
                        textStyle = TextStyle(fontSize = 14.sp, fontFamily = FontFamily.Monospace, color = BmText),
                        shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = BmLine, focusedContainerColor = Color.White, unfocusedContainerColor = Color.White, cursorColor = BmNavy),
                    )
                    Text("只有编号完全匹配时「最终彻底删除」按钮才可用。", color = BmSubtle, fontSize = 10.5.sp, modifier = Modifier.padding(top = 5.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = ok && !loading, onClick = {
                    val code = confirmText.trim()
                    vm.purgeDeletedListing(d.id, code)
                    step2 = null
                }) { Text(if (loading) "正在彻底清除…" else "最终彻底删除（不可恢复）", color = if (ok && !loading) BmRed else BmSubtle, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(enabled = !loading, onClick = { step2 = null; step1 = d }) { Text("← 返回上一步", color = BmMuted) } },
        )
    }
    restoreItem?.let { d ->
        AlertDialog(
            onDismissRequest = { restoreItem = null }, containerColor = BmCard,
            title = { Text("恢复显示？") },
            text = { Text("${d.code} 将重新出现在供需盘，附件、分享和历史数据保持不变。") },
            confirmButton = { TextButton(onClick = { vm.restoreDeletedListing(d.id); restoreItem = null }) { Text("确认恢复", color = Color(0xFF486811), fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { restoreItem = null }) { Text("取消", color = BmMuted) } },
        )
    }
}
