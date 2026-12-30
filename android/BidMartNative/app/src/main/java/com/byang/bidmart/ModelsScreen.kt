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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(vm: MainViewModel) {
    var q by remember { mutableStateOf("") }
    var newOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ModelItem?>(null) }
    val canEditModels = vm.user?.role == "superadmin"
    LaunchedEffect(Unit) { if (!vm.models.isNotEmpty() && !vm.modelsLoading) vm.loadModels() }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        item("intro") {
            ScreenIntro("GPU 型号库", if (canEditModels) "B300 / GB300 / H200 / 5090 涡轮卡 / PRO 6000 ... 可选择，超级管理员可新增与维护；停用只影响新的录入。" else "仅超级管理员可新增、编辑或停用 GPU 型号；当前账号只读选择使用。")
            Spacer(Modifier.height(9.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canEditModels) PrimaryButton("＋ 新增型号", onClick = { newOpen = true }, modifier = Modifier.weight(1f), horizontalPadding = 8.dp)
                SecondaryButton("⟳ 刷新", onClick = { vm.loadModels(showError = true) }, modifier = Modifier.weight(1f), horizontalPadding = 8.dp)
            }
            Spacer(Modifier.height(6.dp))
            SoftTag("已启用 ${vm.models.count { it.active }} / 共 ${vm.models.size} 个", lime = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("搜索型号、别名或品类", color = BmSubtle, fontSize = 12.sp) },
                leadingIcon = { BmIcon("search", contentDescription = null, tint = BmSubtle, size = 20.dp) },
                textStyle = TextStyle(fontSize = 13.sp, color = BmText), shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = BmLine, focusedContainerColor = Color.White, unfocusedContainerColor = Color.White, cursorColor = BmNavy),
            )
        }
        if (vm.models.isEmpty() && vm.modelsLoading) item("loading") { LoadingView("正在加载型号库…", Modifier.fillMaxWidth().height(220.dp)) }
        else if (vm.models.isEmpty() && vm.modelsError != null) item("err") { ErrorView(vm.modelsError ?: "加载失败") { vm.loadModels(showError = true) } }
        else {
            val filtered = vm.models.filter { m ->
                q.isBlank() || (m.name + " " + m.category + " " + m.aliases.joinToString(" ")).lowercase().contains(q.trim().lowercase())
            }
            if (filtered.isEmpty()) item("empty") { EmptyView("没有匹配的型号", if (canEditModels) "可以换个关键词，或直接新增一个型号。" else "可以换个关键词搜索；如需新增型号请联系超级管理员。", actionText = if (canEditModels) "新增型号" else null) { if (canEditModels) newOpen = true } }
            items(filtered, key = { it.id }) { m -> ModelCard(m, canEdit = canEditModels, onEdit = { editing = m }, onActive = { vm.setModelActive(m.id, it) }) }
        }
        item("foot") { Text("型号名称关联历史供需；停用后历史数据不变。", color = BmSubtle, fontSize = 9.5.sp, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = TextAlign.Center) }
    }
    if (newOpen && canEditModels) {
        ModelEditDialog(
            initial = null, loading = vm.busyAction == "model_add",
            onDismiss = { newOpen = false },
            onSave = { name, category, aliases, unit, sort ->
                vm.addModel(name, category, aliases, unit, sort) { newOpen = false }
            },
        )
    }
    editing?.let { m ->
        ModelEditDialog(
            initial = m, loading = vm.busyAction == "model_edit",
            onDismiss = { editing = null },
            onSave = { _, category, aliases, unit, sort ->
                vm.updateModel(m.id, category, aliases, unit, sort) { editing = null }
            },
        )
    }
}

@Composable
private fun ModelCard(m: ModelItem, canEdit: Boolean, onEdit: () -> Unit, onActive: (Boolean) -> Unit) {
    Surface(color = BmCard, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, if (m.active) BmLine else Color(0xFFE4E8E4)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.name, style = MaterialTheme.typography.titleLarge, color = if (m.active) BmText else BmMuted)
                Spacer(Modifier.width(7.dp))
                BmPill(m.category, if (m.category.contains("显卡")) BmAmberBg else if (m.category.contains("整柜")) BmLimeSoft else BmBlueBg, if (m.category.contains("显卡")) BmAmber else if (m.category.contains("整柜")) BmGreenText else BmBlue)
                if (!m.active) { Spacer(Modifier.width(5.dp)); BmPill("已停用", Color(0xFFEDF1F4), BmMuted) }
                Spacer(Modifier.weight(1f))
                if (canEdit) {
                    Switch(
                        checked = m.active, onCheckedChange = onActive,
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF7FA03A), uncheckedThumbColor = Color.White, uncheckedTrackColor = Color(0xFFCBD5CF), uncheckedBorderColor = Color.Transparent),
                    )
                } else {
                    BmPill("只读", Color(0xFFEDF1F4), BmMuted)
                }
            }
            Text("可识别别名：${m.aliases.joinToString(" · ").ifBlank { "—" }}", color = BmMuted, fontSize = 11.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Text("默认单位 ${m.unit}　·　关联 ${m.usageCount} 条供需　·　排序 ${m.sortOrder}", color = BmSubtle, fontSize = 10.sp, modifier = Modifier.weight(1f))
                if (canEdit) TextButton(onClick = onEdit, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("编辑", color = BmGreenText, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelEditDialog(
    initial: ModelItem?, loading: Boolean, onDismiss: () -> Unit,
    onSave: (name: String, category: String, aliases: List<String>, unit: String, sort: Int) -> Unit,
) {
    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var category by remember(initial?.id) { mutableStateOf(initial?.category ?: "GPU 服务器") }
    var unit by remember(initial?.id) { mutableStateOf(initial?.unit ?: "台") }
    var aliasesText by remember(initial?.id) { mutableStateOf(initial?.aliases?.joinToString("、") ?: "") }
    var sortText by remember(initial?.id) { mutableStateOf((initial?.sortOrder ?: 100).toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    val categories = (listOf("GPU 服务器", "GPU 整柜 / 服务器", "GPU 显卡", "其他") + listOfNotNull(initial?.category)).distinct()
    val units = (listOf("台", "张", "套") + listOfNotNull(initial?.unit)).distinct()
    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() }, containerColor = BmCard,
        modifier = Modifier.imePadding(),
        title = { Text(if (initial == null) "新增 GPU 型号" else "编辑型号 · ${initial.name}", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    if (initial == null) "保存后立刻在录入、筛选、匹配中可选，全部终端同步。" else "修改品类、别名、单位或排序；名称保持不变以关联历史供需单。",
                    color = BmMuted, fontSize = 11.sp, lineHeight = 17.sp,
                )
                if (initial == null) {
                    Spacer(Modifier.height(8.dp))
                    ModelDialogField("型号名称 *", name, { name = it }, "例：PRO 6000")
                } else {
                    Spacer(Modifier.height(8.dp))
                    Text("型号名称", color = BmMuted, fontSize = 10.5.sp)
                    Surface(color = Color(0xFFF4F7F4), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 3.dp)) { Text(initial.name, color = BmText, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(11.dp)) }
                }
                Spacer(Modifier.height(9.dp))
                Text("品类", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    categories.forEach { cat -> ChoicePill(cat, category == cat) { category = cat } }
                }
                Spacer(Modifier.height(8.dp))
                Text("默认单位", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    units.forEach { u -> ChoicePill(u, unit == u) { unit = u } }
                }
                Spacer(Modifier.height(8.dp))
                ModelDialogField("可识别别名（逗号 / 顿号分隔）", aliasesText, { aliasesText = it }, "pro6000、RTX PRO 6000、Pro 6000")
                Spacer(Modifier.height(8.dp))
                ModelDialogField("排序（小的在前）", sortText, { v -> if (v.matches(Regex("^\\d*$"))) sortText = v }, "100", number = true)
                if (error != null) Text(error ?: "", color = BmRed, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
            }
        },
        confirmButton = {
            TextButton(
                enabled = !loading,
                onClick = {
                    val nm = name.trim()
                    if (nm.isBlank()) { error = "请输入型号名称"; return@TextButton }
                    val aliases = aliasesText.split(Regex("[,，、\\n]+")).map { it.trim() }.filter { it.isNotBlank() && it != nm }.distinct()
                    onSave(nm, category, aliases, unit, sortText.toIntOrNull() ?: 100)
                },
            ) { Text(if (loading) "保存中…" else "保存", color = BmGreenText, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !loading) { Text("取消") } },
    )
}

@Composable
private fun ModelDialogField(label: String, value: String, onChange: (String) -> Unit, placeholder: String, number: Boolean = false) {
    Column {
        Text(label, color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 3.dp))
        OutlinedTextField(
            value = value, onValueChange = onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, color = BmSubtle, fontSize = 11.5.sp) },
            textStyle = TextStyle(fontSize = 13.sp, color = BmText), shape = RoundedCornerShape(8.dp),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = Color(0xFFDCE4DE), focusedContainerColor = Color.White, unfocusedContainerColor = Color(0xFFFCFDFC), cursorColor = BmNavy),
        )
    }
}
