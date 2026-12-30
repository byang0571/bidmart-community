package com.byang.bidmart

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun normalizeSourceName(value: String): String = value.trim().replace(Regex("\\s+"), " ").take(32)

@Composable
fun IntakeScreen(vm: MainViewModel, editId: Int?) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris -> vm.addIntakeFiles(uris) }
    val configPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.recognizeIntakeConfig(uri) }
    var showInput by remember { mutableStateOf(vm.draft == null) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showAddModel by remember { mutableStateOf(false) }
    var confirmWarnings by remember { mutableStateOf(false) }
    LaunchedEffect(vm.draftEpoch) { if (vm.draft != null) showInput = false }
    if (editId != null && vm.draft == null) {
        if (vm.draftLoading) LoadingView("正在加载供需单…") else LoadingView("正在返回…")
        return
    }
    val d = vm.draft
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (editId != null) "编辑供需单" else "智能录入", style = MaterialTheme.typography.headlineMedium, color = BmText)
                    Text("原文 → 自动识别 → 人工确认 → 生成独立编号", color = BmMuted, fontSize = 11.5.sp, modifier = Modifier.padding(top = 3.dp))
                }
                if (editId == null) {
                    TextButton(
                        onClick = { vm.openOnboarding() },
                        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp),
                        modifier = Modifier.height(30.dp),
                    ) { Text("使用引导", color = BmMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                }
                if (d != null) SecondaryButton("＋ 新建", onClick = { vm.resetIntakeForNew(); showInput = true })
            }
            if (d == null || showInput) {
                IntakeInputCard(vm, editMode = editId != null, onPick = { picker.launch("*/*") })
            }
            if (d != null) {
                key(vm.draftEpoch) {
                    IntakeDraftForm(
                        vm, d, showInput = showInput, onToggleInput = { showInput = !showInput },
                        onPickModel = { showModelPicker = true }, onPickFiles = { picker.launch("*/*") }, onPickConfig = { configPicker.launch("image/*") },
                        onSave = { if (d.warnings.isNotEmpty()) confirmWarnings = true else vm.saveIntake() },
                    )
                }
            }
            Text("GPU Computing Server-BidMart · 智能录入 · 人工确认后入库", color = BmSubtle, fontSize = 9.5.sp, modifier = Modifier.fillMaxWidth().padding(top = 5.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (vm.parsingIntake || vm.savingIntake) LinearProgressIndicator(color = BmLime, trackColor = BmNavy2, modifier = Modifier.fillMaxWidth().height(3.dp).align(Alignment.TopCenter))
    }
    if (showModelPicker && d != null) {
        ModelPickerSheet(
            vm = vm, selected = d.gpuModel,
            onDismiss = { showModelPicker = false },
            onAddNew = { showModelPicker = false; showAddModel = true },
            onSelect = { m ->
                vm.editDraft { cur ->
                    cur.copy(
                        gpuModel = m.name,
                        gpuCategory = if (cur.gpuCategory.isBlank()) m.category else cur.gpuCategory,
                        quantityUnit = if (cur.quantityUnit.isBlank() || cur.quantityUnit == "台") m.unit else cur.quantityUnit,
                    )
                }
                showModelPicker = false
            },
        )
    }
    if (showAddModel) {
        ModelEditDialog(
            initial = null, loading = vm.busyAction == "model_add",
            onDismiss = { showAddModel = false },
            onSave = { name, category, aliases, unit, sort ->
                vm.addModel(name, category, aliases, unit, sort) { m ->
                    showAddModel = false
                    vm.editDraft { cur ->
                        cur.copy(
                            gpuModel = m.name,
                            gpuCategory = if (cur.gpuCategory.isBlank()) m.category else cur.gpuCategory,
                            quantityUnit = if (cur.quantityUnit.isBlank() || cur.quantityUnit == "台") m.unit else cur.quantityUnit,
                        )
                    }
                }
            },
        )
    }
    if (confirmWarnings && d != null) {
        AlertDialog(
            onDismissRequest = { confirmWarnings = false }, containerColor = BmCard,
            title = { Text("还有 ${d.warnings.size} 项待确认") },
            text = {
                Column {
                    Text("系统对以下内容没有把握，已按保守值填入，请确认是否仍要${if (editId != null) "保存" else "生成供需单"}：", color = BmMuted, fontSize = 12.sp, lineHeight = 18.sp)
                    Spacer(Modifier.height(7.dp))
                    d.warnings.forEach { w ->
                        Text("• $w", color = Color(0xFF7E620E), fontSize = 11.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(vertical = 1.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { confirmWarnings = false; vm.saveIntake() }) { Text("仍要保存", color = BmGreenText, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { confirmWarnings = false }) { Text("返回检查") } },
        )
    }
}

@Composable
private fun IntakeInputCard(vm: MainViewModel, editMode: Boolean, onPick: () -> Unit) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    PanelCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(23.dp).clip(RoundedCornerShape(7.dp)).background(BmNavy), contentAlignment = Alignment.Center) { Text("01", color = BmLime, fontSize = 8.5.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(7.dp))
            Text("粘贴原始消息", style = MaterialTheme.typography.titleSmall, color = BmText)
            Spacer(Modifier.weight(1f))
            Text("从微信直接复制", color = BmSubtle, fontSize = 10.sp)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = vm.intakeText, onValueChange = { vm.updateIntakeText(it) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 154.dp),
            placeholder = { Text("例：【出售3】超微 4T 32台 可拆16台 2370+30=2400万 买返 交易流程：主体审核-仓前验不动帐-验货提货，今天可以交易；", color = BmSubtle, fontSize = 12.5.sp, lineHeight = 22.sp) },
            textStyle = TextStyle(fontSize = 13.5.sp, lineHeight = 24.sp, color = BmText),
            shape = RoundedCornerShape(11.dp), minLines = 5, maxLines = 12,
            colors = intakeFieldColors(accent = true),
        )
        Text("系统只负责识别和建议。金额、数量、币种、交易地有歧义时会标出；人工确认前不入库；原文永久保留。", color = BmMuted, fontSize = 10.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp, bottom = 9.dp))
        Spacer(Modifier.height(9.dp))
        StagedFiles(vm, onPick = onPick)
        Spacer(Modifier.height(9.dp))
        PrimaryButton(
            "✦ " + if (editMode) "重新识别并填入字段" else "开始智能识别",
            onClick = { focus.clearFocus(); keyboard?.hide(); vm.parseIntake() }, loading = vm.parsingIntake,
        )
        Spacer(Modifier.height(5.dp))
        Text("点击后只生成可编辑草稿，不会直接入库。", color = BmSubtle, fontSize = 10.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StagedFiles(vm: MainViewModel, onPick: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("待上传附件（可选）", color = BmMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (vm.intakeFiles.isNotEmpty()) Text("${vm.intakeFiles.size} 个", color = BmSubtle, fontSize = 10.sp)
        }
        Spacer(Modifier.height(4.dp))
        if (vm.intakeFiles.isEmpty()) {
            Text("照片、视频、配置表、PDF / Word / Excel 合同模板，保存后自动归档到这条供需单。", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp)
        } else {
            vm.intakeFiles.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xFFFAFCFB)).padding(horizontal = 8.dp, vertical = 5.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, color = Color(0xFF3A5063), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (f.size > 0) Text(formatSize(f.size), color = BmSubtle, fontSize = 9.5.sp)
                    }
                    TextButton(onClick = { vm.removeIntakeFile(f.uri) }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) { Text("移除", color = BmSubtle, fontSize = 10.sp) }
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SecondaryButton("＋ 选择附件", onClick = onPick)
            Text("图片≤10MB · 视频≤200MB · 文档≤30MB", color = BmSubtle, fontSize = 9.5.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IntakeDraftForm(
    vm: MainViewModel, d: Listing, showInput: Boolean, onToggleInput: () -> Unit,
    onPickModel: () -> Unit, onPickFiles: () -> Unit, onPickConfig: () -> Unit, onSave: () -> Unit,
) {
    val isModule = d.direction == "sell" && d.productForm == "模组"
    var goodsTagsText by remember(d.id, vm.draftEpoch) {
        mutableStateOf(d.goodsTags.joinToString("，"))
    }
    PanelCard(border = if (d.warnings.isEmpty()) Color(0xFFDCE8BC) else Color(0xFFECD7A4)) {
        // Badges wrap as whole items. The old fixed Row squeezed the trailing
        // "已保留原文" into a ~20dp column, breaking it into three vertical glyphs.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            DirectionBadge(d.direction)
            if (vm.editingIntakeId != null) BmPill(d.code, Color(0xFFEDF2F4), Color(0xFF5C7184))
            BmPill("识别草稿 · 待人工确认", BmLimeSoft, BmGreenText)
            BmPill("已保留原文", Color(0xFFF0F4F6), Color(0xFF5D7488))
        }
        Text(d.displayTitle(), style = MaterialTheme.typography.titleLarge, color = BmText, modifier = Modifier.padding(top = 7.dp))
        Text("${d.quantityText()} · ${moneyText(d.mainMoney)} · ${d.locationText()}", color = BmMuted, fontSize = 11.5.sp, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(8.dp))
        if (d.warnings.isNotEmpty()) {
            Notice("请确认以下 ${d.warnings.size} 项\n" + d.warnings.joinToString("\n") { "• $it" }, warning = true)
        } else {
            Notice("自动识别完成。请逐项确认后生成；系统不会自动补全金额或交易强制条件。")
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SecondaryButton(if (showInput) "收起原文" else "✎ 原文 / 重新识别", onClick = onToggleInput, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
            SecondaryButton("◈ 选择 GPU 型号", onClick = onPickModel, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
        }
        Text("下方分节可点击标题展开。所有字段都能修改；金额用「万」填写，保存自动换算为原币。", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 6.dp))
    }
    key(vm.draftEpoch) {
        LaunchedEffect(d.infoSource, vm.directory) {
            if (d.canEditSource) {
                val key = normalizeSourceName(d.infoSource)
                val matches = vm.directory.filter { normalizeSourceName(it.displayName) == key }
                if (key.isNotBlank() && matches.size == 1 && d.infoSourceUserId != matches[0].id) {
                    vm.editDraft { it.copy(infoSourceUserId = matches[0].id) }
                }
            }
        }
        FormSection("① 基础信息", "方向、状态、标题、品牌与 GPU 型号", initiallyExpanded = true) {
            Text("供需方向", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ChoicePill("出售 / 供给", d.direction == "sell") { vm.editDraft { it.copy(direction = "sell", supplyType = it.supplyType.ifBlank { "spot" }, buyerProfile = BuyerProfile()) } }
                ChoicePill("采购 / 需求", d.direction == "buy") { vm.editDraft { it.copy(direction = "buy", supplyType = "", supplyCycle = "", buyerProfile = if (it.buyerProfile.tradeStructure.isBlank()) BuyerProfile(tradeStructure = "direct") else it.buyerProfile) } }
            }
            if (d.direction == "sell") {
                Spacer(Modifier.height(7.dp))
                Text("卖家货源类型", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    ChoicePill("● 现货", d.supplyType != "futures") { vm.editDraft { it.copy(supplyType = "spot", supplyCycle = "") } }
                    ChoicePill("期货", d.supplyType == "futures") { vm.editDraft { it.copy(supplyType = "futures") } }
                    Text(if (d.supplyType == "futures") "需等待排产或到货" else "已有货，可安排交付", color = BmSubtle, fontSize = 9.5.sp)
                }
                if (d.supplyType == "futures") {
                    Spacer(Modifier.height(6.dp))
                    FormField("供货周期（期货必填）", d.supplyCycle, { v -> vm.editDraft { it.copy(supplyCycle = v.take(80)) } }, placeholder = "如：45天内 / 2027年3月中旬")
                    Text("写明从签约到交付的预计周期或日期，最多 80 个字符；卡片会显示「期货 · 你的供货周期」。", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 3.dp))
                }
            }
            Spacer(Modifier.height(7.dp))
            Text("状态", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
            val statuses = listOf("pending", "active", "matching", "locked", "closed", "expired")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                statuses.forEach { st -> ChoicePill(statusLabel(st), d.status == st) { vm.editDraft { it.copy(status = st) } } }
            }
            Spacer(Modifier.height(7.dp))
            FormField("标题", d.title, { v -> vm.editDraft { it.copy(title = v) } }, placeholder = "如 超微 B300 4T")
            Spacer(Modifier.height(6.dp))
            val sourceMatches = vm.directory.filter { normalizeSourceName(it.displayName) == normalizeSourceName(d.infoSource) && d.infoSource.isNotBlank() }
            FormField(
                "供需信息来源（可选 · 仅登录用户可见）", d.infoSource,
                { value ->
                    if (d.canEditSource) {
                        val matches = vm.directory.filter { normalizeSourceName(it.displayName) == normalizeSourceName(value) && value.isNotBlank() }
                        val keepOld = d.infoSourceUserId != null && matches.any { it.id == d.infoSourceUserId }
                        val uid = when {
                            matches.size == 1 -> matches[0].id
                            keepOld -> d.infoSourceUserId
                            else -> null
                        }
                        vm.editDraft { it.copy(infoSource = value.take(200), infoSourceUserId = uid) }
                    }
                },
                placeholder = "如：厂商渠道 / 内部账号名字 / 微信群",
                enabled = d.canEditSource,
            )
            if (d.canEditSource) {
                val hint = when {
                    d.infoSource.isBlank() -> "可直接填写外部渠道；若输入的名字唯一匹配启用内部账号，保存后该账号可协同编辑这张供需单。"
                    sourceMatches.size > 1 -> "找到 ${sourceMatches.size} 个同名内部账号，不会自动授权。请选择具体账号，或改成外部渠道文字："
                    d.infoSourceUserId != null -> "✓ 已关联内部账号：${sourceMatches.firstOrNull()?.displayName ?: d.infoSource} · 保存后可协同编辑（可改供需内容/附件/状态，不可删除或改来源）"
                    else -> "未匹配启用内部账号：仅作为文字来源记录，不授予任何编辑权限。"
                }
                Text(hint, color = if (d.infoSourceUserId != null && d.infoSource.isNotBlank() && sourceMatches.size <= 1) Color(0xFF4C7424) else BmMuted, fontSize = 9.5.sp, lineHeight = 14.sp, modifier = Modifier.padding(top = 4.dp, start = 1.dp))
                if (sourceMatches.size > 1) {
                    Spacer(Modifier.height(5.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        sourceMatches.forEach { acc ->
                            ChoicePill("${acc.displayName} · 内部账号", d.infoSourceUserId == acc.id) {
                                vm.editDraft { it.copy(infoSource = acc.displayName, infoSourceUserId = acc.id) }
                            }
                        }
                    }
                }
            } else {
                Text("仅建立人或管理员可更换供需信息来源及协同编辑账号；当前已关联账号仍可编辑这张供需单。", color = BmMuted, fontSize = 9.5.sp, lineHeight = 14.sp, modifier = Modifier.padding(top = 4.dp, start = 1.dp))
            }
            Spacer(Modifier.height(6.dp))
            FormSwitchRow("重点推荐（可选）", "开启后盘面卡片右侧显示深色金边「★ 重点推荐」，默认智能推荐排序中优先展示；不改变供需状态", d.isFeatured) { v -> vm.editDraft { it.copy(isFeatured = v) } }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField("品牌", d.brand, { v -> vm.editDraft { it.copy(brand = v) } }, placeholder = "超微 / 戴尔…", modifier = Modifier.weight(1f))
                FormField("规格", d.spec, { v -> vm.editDraft { it.copy(spec = v) } }, placeholder = "4T / 141G…", modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Text("GPU 型号（可搜索、可选、可新增）", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
            SecondaryButton("◈ ${d.gpuModel.ifBlank { "待确认，点击选择型号" }}　▾", onClick = onPickModel, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            FormField("GPU 品类", d.gpuCategory, { v -> vm.editDraft { it.copy(gpuCategory = v) } }, placeholder = "GPU 服务器 / GPU 显卡")
            Spacer(Modifier.height(6.dp))
            if (d.direction == "sell") {
                Text("商品形态", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("" to "未指定", "整机" to "整机（服务器）", "模组" to "模组（GPU 模组）", "显卡" to "显卡").forEach { (value, label) ->
                        ChoicePill(label, d.productForm == value) {
                            vm.editDraft { cur ->
                                val mod = value == "模组"
                                cur.copy(
                                    productForm = value,
                                    gpuCategory = if (mod) "GPU 模组" else if (cur.gpuCategory == "GPU 模组") "GPU 服务器" else cur.gpuCategory,
                                    quantityUnit = if (mod) "套" else if (cur.quantityUnit == "套") "台" else cur.quantityUnit,
                                    quantity = if (mod) null else cur.quantity,
                                    quantityMax = if (mod) null else cur.quantityMax,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            if (!isModule) {
                Text("CX 硬件（人工确认）", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("" to "待确认", "CX7" to "CX7", "CX8" to "CX8", "N/A" to "不适用").forEach { (value, label) ->
                        ChoicePill(label, (d.cxVersion.ifBlank { "" }) == value) { vm.editDraft { it.copy(cxVersion = value) } }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            if (isModule) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField("起订量", d.quantityMin, { v -> vm.editDraft { it.copy(quantityMin = v) } }, vm.draftEpoch, Modifier.weight(1f))
                    FormField("单位", d.quantityUnit, { v -> vm.editDraft { it.copy(quantityUnit = v) } }, placeholder = "套", modifier = Modifier.weight(1f))
                }
                Text("只记录起订数量，不记录总数量。", color = BmSubtle, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                Spacer(Modifier.height(6.dp))
                FormSwitchRow("可拆包", "允许拆卖时开启，并填写最低起拆数量", d.canSplit) { v -> vm.editDraft { it.copy(canSplit = v, splitMin = if (v) it.splitMin else null) } }
                if (d.canSplit) NumField("最低起拆数量", d.splitMin, { v -> vm.editDraft { it.copy(splitMin = v) } }, vm.draftEpoch)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField("数量", d.quantity, { v -> vm.editDraft { it.copy(quantity = v) } }, vm.draftEpoch, Modifier.weight(1f))
                    FormField("单位", d.quantityUnit, { v -> vm.editDraft { it.copy(quantityUnit = v) } }, placeholder = "台 / 张", modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField("最小数量", d.quantityMin, { v -> vm.editDraft { it.copy(quantityMin = v) } }, vm.draftEpoch, Modifier.weight(1f))
                    NumField("最大数量", d.quantityMax, { v -> vm.editDraft { it.copy(quantityMax = v) } }, vm.draftEpoch, Modifier.weight(1f))
                }
                if (d.direction == "buy") {
                    FormSwitchRow("是否同意握手单", if (d.canSplit) "已同意：请填写握手单数量" else "未同意握手单", d.canSplit) { v ->
                        vm.editDraft { it.copy(canSplit = v, splitMin = if (v) it.splitMin else null) }
                    }
                    if (d.canSplit) NumField("握手单数量", d.splitMin, { v -> vm.editDraft { it.copy(splitMin = v) } }, vm.draftEpoch)
                } else {
                    FormSwitchRow("可拆包", "允许拆卖时开启，并填写最低起拆数量", d.canSplit) { v -> vm.editDraft { it.copy(canSplit = v, splitMin = if (v) it.splitMin else null) } }
                    if (d.canSplit) NumField("最低起拆数量", d.splitMin, { v -> vm.editDraft { it.copy(splitMin = v) } }, vm.draftEpoch)
                }
            }
            Spacer(Modifier.height(6.dp))
            FormField("货物属性 / 通道标签（逗号分隔）", goodsTagsText, { v ->
                goodsTagsText = v.take(80)
                vm.editDraft { it.copy(goodsTags = v.split('，', ',', '、').map { s -> s.trim() }.filter { s -> s.isNotBlank() }.distinct()) }
            }, placeholder = "如 带绿通")
        }
        FormSection(if (d.direction == "buy") "② 目标采购价" else "② 金额与居间费", if (d.direction == "buy") "目标采购价与价格口径（总价 / 单台价）" else "200+5=主合同金额+原单居间合同金额，原单居间合同仅中间方另签时填写", initiallyExpanded = true) {
            val mainTitle = if (d.direction == "buy") "目标采购价" else if (isModule) "报价单价（每${d.quantityUnit.ifBlank { "套" }}）" else "主合同金额"
            val mainHint = if (d.direction == "buy") "如 CNY 2350万" else if (isModule) "如 USD 62万/套；单价口径" else "如 CNY 2800万；200+5 分签时填主合同金额 200万"
            MoneyEditor(mainTitle, mainHint, d.mainMoney, { list -> vm.editDraft { it.copy(mainMoney = list) } }, vm.draftEpoch)
            if (d.direction == "buy") {
                BmDivider(Color(0xFFEEF2EE))
                MoneyEditor("最高可接受价（上限价）", "选填。上限价与目标采购价分开", d.capMoney, { list -> vm.editDraft { it.copy(capMoney = list) } }, vm.draftEpoch)
            } else {
                BmDivider(Color(0xFFEEF2EE))
                MoneyEditor("原单居间合同金额", "原单其他中间方另签居间合同的金额，如 200+5 的 5万；无则留空", d.commissionMoney, { list -> vm.editDraft { it.copy(commissionMoney = list) } }, vm.draftEpoch)
                BmDivider(Color(0xFFEEF2EE))
                MoneyEditor("上限价", "可留空。上限价与主合同金额分开", d.capMoney, { list -> vm.editDraft { it.copy(capMoney = list) } }, vm.draftEpoch)
                BmDivider(Color(0xFFEEF2EE))
                MoneyEditor(
                    "卖价可返上限（每${d.quantityUnit.ifBlank { "套" }}）",
                    "选择币种并填每${d.quantityUnit.ifBlank { "套" }}上限。同币种上限内并入主合同；异币种额外单列；超上限部分由买家返。",
                    d.rebateCapMoney, { list -> vm.editDraft { it.copy(rebateCapMoney = list) } }, vm.draftEpoch, accent = true,
                )
                BmDivider(Color(0xFFEEF2EE))
                Text("居间费承担方", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("pending" to "待确认", "buy" to "买方承担（买返）", "sell" to "卖方承担（卖价可返）", "none" to "无居间费").forEach { (k, label) ->
                        ChoicePill(label, d.rebateSide == k) { vm.editDraft { it.copy(rebateSide = k) } }
                    }
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(if (d.direction == "buy") "价格口径" else "报价口径", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ChoicePill("待确认", d.priceBasis == "pending") { vm.editDraft { it.copy(priceBasis = "pending") } }
                ChoicePill("总价", d.priceBasis == "total") { vm.editDraft { it.copy(priceBasis = "total") } }
                ChoicePill(if (isModule || d.quantityUnit == "套") "单套价" else "单台价", d.priceBasis == "unit") { vm.editDraft { it.copy(priceBasis = "unit") } }
            }
        }
        if (d.direction == "buy") {
            FormSection("③ 买方特殊 / 强制要求", "返点偏好、A签B付交易结构、动态要求条目与内外备注", initiallyExpanded = true) {
                BuyerProfileEditor(vm, d)
            }
        }
        FormSection(if (d.direction == "buy") "④ 交易地、交付与流程" else "③ 交易地、时间与流程", "交易地直接填写；多个到货日期、交付条件与流程步骤", initiallyExpanded = false) {
            FormField("交易地", d.locationText().let { if (it == "交易地待确认") "" else it }, { v -> vm.editDraft { it.copy(tradeLocation = v) } }, placeholder = "如 深圳 / 中国香港 / 新加坡 / 香港律师楼")
            Text("不需要选择国内 / 海外分类，直接填写实际城市、地点或仓库。", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 3.dp))
            Spacer(Modifier.height(6.dp))
            Spacer(Modifier.height(6.dp))
            TradeDatesEditor(d.tradeDates, { list -> vm.editDraft { it.copy(tradeDates = list) } })
            Spacer(Modifier.height(7.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField("其他时间说明（可选）", d.tradeTime, { v -> vm.editDraft { it.copy(tradeTime = v) } }, placeholder = "今天可交易 / 需预约", modifier = Modifier.weight(1f))
                FormField("有效期至 YYYY-MM-DD", d.validUntil, { v -> vm.editDraft { it.copy(validUntil = v) } }, placeholder = "2026-12-31", modifier = Modifier.weight(1f))
            }
            if (d.direction != "buy") {
                Spacer(Modifier.height(7.dp))
                FormField("发票 / 税务要求", d.invoiceMode, { v -> vm.editDraft { it.copy(invoiceMode = v.take(200)) } }, placeholder = "如：专票 13% / 普票 / 含税 / 开票时间")
                Spacer(Modifier.height(7.dp))
                TagsEditor("交易强制条件", d.requirements, { list -> vm.editDraft { it.copy(requirements = list) } }, "添加条件，如 主体审核")
            }
            Spacer(Modifier.height(8.dp))
            FlowStepsEditor(d.flowSteps, { list -> vm.editDraft { it.copy(flowSteps = list) } })
        }
        FormSection(if (d.direction == "buy") "⑤ 服务器配置单（图片自动识别，可修改）" else "④ 服务器配置单（图片自动识别，可修改）", "上传配置截图自动识别 SMC 料号/描述/数量；发布前可逐项核对修改；原图随附件保存", initiallyExpanded = d.configSheet.items.isNotEmpty()) {
            SecondaryButton(if (vm.recognizingConfig) "正在识别配置单…" else "▣ 选择配置单图片并自动识别", onClick = onPickConfig, enabled = !vm.recognizingConfig, modifier = Modifier.fillMaxWidth(), horizontalPadding = 8.dp)
            Spacer(Modifier.height(5.dp))
            Text(if (d.configSheet.items.isEmpty()) "暂无配置单：可上传图片识别，或在下方手动添加配置行。" else "已识别 ${d.configSheet.items.size} 项核心硬件。请逐项核对料号、描述、数量，可修改或增删行后再保存。", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp)
            Spacer(Modifier.height(7.dp))
            ConfigSheetEditor(vm, d.configSheet, { updated -> vm.editDraft { it.copy(configSheet = updated) } })
        }
        if (d.direction == "sell") {
            FormSection("⑤ 卖方特别备注", "仅出售单；每条独立展示，同步详情、列表提示、分享 H5 与 PDF", initiallyExpanded = d.saleNotes.isNotEmpty()) {
                TagsEditor("特别备注（可多条）", d.saleNotes, { list -> vm.editDraft { it.copy(saleNotes = list) } }, "如 支持提前飘 U 锁货")
                Spacer(Modifier.height(4.dp))
                Text("示例：支持现场飘 U 验 U / 支持提前飘 U 锁货。只在出售方向显示；切换为采购方向保存时会清空。", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp)
            }
        }
        FormSection("⑥ 原始消息与附件", "原文快照永久保留；附件保存并生成供需单后上传", initiallyExpanded = false) {
            FormField(
                "原始消息（完整保留，可校对后重新识别）", d.rawText,
                { v -> vm.editDraft { it.copy(rawText = v) }; vm.updateIntakeText(v) },
                multiline = true, minLines = 4,
            )
            Spacer(Modifier.height(9.dp))
            StagedFiles(vm, onPick = onPickFiles)
        }
    }
    Spacer(Modifier.height(2.dp))
    PrimaryButton(
        if (vm.editingIntakeId != null) "保存修改" else "确认并生成供需单 →",
        onClick = onSave, loading = vm.savingIntake, modifier = Modifier.fillMaxWidth(),
    )
    Text(
        if (vm.editingIntakeId != null) "保留原编号 ${d.code}；修改立即同步到 Web 端与所有设备。"
        else "确认后生成独立编号 BM-S / BM-D-YYMMDD-NNN；可在详情中编辑、跟进和匹配。",
        color = BmSubtle, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp, bottom = 4.dp),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (d.warnings.isNotEmpty()) SecondaryButton("待确认 ${d.warnings.size} 项", onClick = onSave, tint = BmAmber, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
        SecondaryButton("重新识别原文", onClick = onToggleInput, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuyerProfileEditor(vm: MainViewModel, d: Listing) {
    val p = d.buyerProfile
    fun change(block: (BuyerProfile) -> BuyerProfile) { vm.editDraft { cur -> cur.copy(buyerProfile = block(cur.buyerProfile)) } }
    Text("返点偏好", color = BmMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    Text("可同时勾选：卖家能返最好；卖家不能返，买家也可以承担。", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp, bottom = 2.dp))
    FormSwitchRow("卖方返优先", "优先由卖方承担返点 / 让利", p.rebatePreferSell) { on -> change { it.copy(rebatePreferSell = on) } }
    FormSwitchRow("买方返可接受 / 兜底", "卖家不能返时，采购方也可以承担", p.rebateAcceptBuy) { on -> change { it.copy(rebateAcceptBuy = on) } }
    Spacer(Modifier.height(5.dp))
    Text("交易结构", color = BmMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(4.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ChoicePill("直接采购", p.tradeStructure != "a_sign_b_pay") { change { it.copy(tradeStructure = "direct", paymentParty = "") } }
        ChoicePill("A签B付（代采）", p.tradeStructure == "a_sign_b_pay") { change { it.copy(tradeStructure = "a_sign_b_pay", paymentParty = "final_buyer") } }
    }
    Spacer(Modifier.height(5.dp))
    Text(
        if (p.tradeStructure == "a_sign_b_pay") "A签B付：最终买家 B → 出具代采协议 → 签约公司 A → 卖方；最终买家不直接签合同，支付由最终买家完成。"
        else "直接采购：采购方自己签约、自己付款。",
        color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp,
    )
    if (p.tradeStructure == "a_sign_b_pay") {
        Spacer(Modifier.height(8.dp))
        Surface(color = Color(0xFFFFFDF7), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0xFFE6C88E)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp)) {
                Text("A签B付 · 签约与付款安排", color = Color(0xFF6E4B13), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                FormField("最终买家 / 实际付款方（仅内部可见）", p.finalBuyerInternal, { v -> change { it.copy(finalBuyerInternal = v.take(80)) } }, placeholder = "如：兵团（仅内部可见）")
                Spacer(Modifier.height(5.dp))
                FormField("签约公司（A方）", p.signingCompany, { v -> change { it.copy(signingCompany = v.take(120)) } }, placeholder = "由最终买家安排，名称待补充")
                Spacer(Modifier.height(5.dp))
                Text("付款主体（B方）：最终买家 · 固定", color = BmMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                FormSwitchRow("接受《代采协议》安排", "最终买家向签约公司出具；线上仅确认状态，不强制上传", p.agentAgreementConfirm) { on -> change { it.copy(agentAgreementConfirm = on) } }
                FormSwitchRow("最终买家不直接签合同", "合同由最终买家安排的签约公司签署", p.finalBuyerNotSign) { on -> change { it.copy(finalBuyerNotSign = on) } }
                FormSwitchRow("不线上提供营业执照", "不要求最终买家上传或在线发送证照", p.licenseNotOnline) { on -> change { it.copy(licenseNotOnline = on) } }
                FormSwitchRow("可现场配合验资", "时间、地点及方式另行确认", p.onsiteVerification) { on -> change { it.copy(onsiteVerification = on) } }
                Text("最终买家名称、签约公司、证照与内部备注默认仅内部留存；对外只展示交易结构与公开要求说明。", color = Color(0xFF587062), fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 5.dp))
            }
        }
    }
    Spacer(Modifier.height(9.dp))
    Text("交付与验收（选填，可后补）", color = BmMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(4.dp))
    FormField("期望交付", p.expectedDelivery, { v -> change { it.copy(expectedDelivery = v.take(80)) } }, placeholder = "如：45天内 / 待确认")
    Spacer(Modifier.height(5.dp))
    FormField("付款方式", p.paymentTerms, { v -> change { it.copy(paymentTerms = v.take(200)) } }, placeholder = "如：验资后付款 / 待确认")
    Spacer(Modifier.height(5.dp))
    FormField("发票 / 税务要求（写入后台 invoice_mode）", d.invoiceMode, { v -> vm.editDraft { it.copy(invoiceMode = v.take(200)) } }, placeholder = "如：专票 13% / 普票 / 含税 / 开票时间")
    Spacer(Modifier.height(9.dp))
    Text("买方特殊 / 强制要求", color = BmMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    Text("系统从原话拆成独立条目，可编辑 / 删除 / 新增，并设置级别、分类与可见范围；硬性条件建议不满足不推进。", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp, bottom = 5.dp))
    if (p.requirements.isEmpty()) {
        Surface(color = Color(0xFFFAFCF9), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, Color(0xFFD5DFD6)), modifier = Modifier.fillMaxWidth()) {
            Text("暂无特殊要求，可点击下方“添加要求”。", color = BmSubtle, fontSize = 11.sp, modifier = Modifier.padding(10.dp))
        }
    }
    p.requirements.forEachIndexed { idx, item ->
        Surface(color = Color(0xFFFFFEFB), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0xFFE5D8BE)), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Column(Modifier.padding(9.dp)) {
                FormField("要求内容", item.text, { v ->
                    change { bp -> val list = bp.requirements.toMutableList(); if (idx in list.indices) { val old = list[idx]; list[idx] = old.copy(text = v.take(500)) }; bp.copy(requirements = list) }
                }, placeholder = "描述买方的特殊或强制要求")
                Spacer(Modifier.height(4.dp))
                FormField("分类", item.category, { v ->
                    change { bp -> val list = bp.requirements.toMutableList(); if (idx in list.indices) { val old = list[idx]; list[idx] = old.copy(category = v.take(40)) }; bp.copy(requirements = list) }
                }, placeholder = "交易结构 / 付款 / 证照 / 代采协议 / 验资 / 其他")
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("hard" to "硬性", "priority" to "优先", "negotiable" to "可谈").forEach { (k, label) ->
                        ChoicePill(label, item.level == k) { change { bp -> val list = bp.requirements.toMutableList(); if (idx in list.indices) { val old = list[idx]; list[idx] = old.copy(level = k) }; bp.copy(requirements = list) } }
                    }
                    listOf("public" to "对外可见", "internal" to "仅内部").forEach { (k, label) ->
                        ChoicePill(label, item.visibility == k) { change { bp -> val list = bp.requirements.toMutableList(); if (idx in list.indices) { val old = list[idx]; list[idx] = old.copy(visibility = k) }; bp.copy(requirements = list) } }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (item.visibility == "public") "此条会进入对外要求说明" else "此条仅内部可见，不进入 H5 / PDF", color = BmSubtle, fontSize = 9.5.sp, modifier = Modifier.weight(1f))
                    LinkButton("删除该条", onClick = { change { bp -> bp.copy(requirements = bp.requirements.filterIndexed { i, _ -> i != idx }) } })
                }
            }
        }
    }
    SecondaryButton("＋ 添加一条要求", onClick = { change { bp -> bp.copy(requirements = bp.requirements + BuyerRequirementItem(text = "", level = "hard", category = "其他", visibility = "public")) } }, modifier = Modifier.fillMaxWidth(), horizontalPadding = 8.dp)
    Spacer(Modifier.height(8.dp))
    FormField("对外要求说明（卖方 / 签约方可见）", p.externalRequirements, { v -> change { it.copy(externalRequirements = v.take(2000)) } }, placeholder = "须接受 A签B付…（可继续补充其他特殊要求）", multiline = true, minLines = 3)
    Spacer(Modifier.height(6.dp))
    FormField("内部备注（仅内部可见）", p.internalNote, { v -> change { it.copy(internalNote = v.take(2000)) } }, placeholder = "最终买家、签约公司待补充、内部底线等，不对外展示", multiline = true, minLines = 3)
}

@Composable
private fun FormSection(title: String, subtitle: String, initiallyExpanded: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Surface(color = BmCard, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BmLine), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 15.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = BmText)
                    Text(subtitle, color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp))
                }
                Spacer(Modifier.width(6.dp))
                BmIcon(if (expanded) "chevronUp" else "chevronDown", tint = BmMuted, size = 18.dp)
            }
            if (expanded) {
                HorizontalDivider(color = Color(0xFFEEF2EE))
                Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 14.dp), content = content)
            }
        }
    }
}

@Composable
private fun intakeFieldColors(accent: Boolean = false) = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = Color(0xFFDCE4DE),
    focusedContainerColor = if (accent) Color(0xFFFCFDF7) else Color.White,
    unfocusedContainerColor = if (accent) Color(0xFFFCFDF7) else Color(0xFFFCFDFC),
    cursorColor = BmNavy, focusedTextColor = BmText, unfocusedTextColor = BmText,
)

@Composable
private fun FormField(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    placeholder: String = "", multiline: Boolean = false, minLines: Int = 1,
    enabled: Boolean = true,
) {
    Column(modifier) {
        Text(label, color = BmMuted, fontSize = 10.5.sp, lineHeight = 15.sp, modifier = Modifier.padding(start = 1.dp, bottom = 3.dp))
        OutlinedTextField(
            value = value, onValueChange = onChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(fontSize = 13.sp, lineHeight = if (multiline) 20.sp else 18.sp, color = BmText),
            placeholder = if (placeholder.isNotBlank()) ({ Text(placeholder, color = BmSubtle, fontSize = 12.sp) }) else null,
            singleLine = !multiline,
            minLines = if (multiline) minLines else 1,
            maxLines = if (multiline) 10 else 1,
            enabled = enabled,
            shape = RoundedCornerShape(8.dp),
            colors = intakeFieldColors(),
        )
    }
}

@Composable
private fun NumField(label: String, value: Double?, onChange: (Double?) -> Unit, resetKey: Int, modifier: Modifier = Modifier) {
    var text by remember(resetKey) { mutableStateOf(value?.let { formatEditable(it) } ?: "") }
    Column(modifier) {
        Text(label, color = BmMuted, fontSize = 10.5.sp, lineHeight = 15.sp, modifier = Modifier.padding(start = 1.dp, bottom = 3.dp))
        OutlinedTextField(
            value = text, onValueChange = { raw ->
                val candidate = raw.replace(",", "")
                if (candidate.isEmpty() || Regex("^-?\\d*\\.?\\d*$").matches(candidate)) {
                    text = raw
                    onChange(candidate.toDoubleOrNull())
                }
            },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            textStyle = TextStyle(fontSize = 13.sp, color = BmText),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            shape = RoundedCornerShape(8.dp), colors = intakeFieldColors(),
        )
    }
}

@Composable
private fun MoneyEditor(
    title: String, hint: String, parts: List<Money>, onChange: (List<Money>) -> Unit,
    resetKey: Int, accent: Boolean = false,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = if (accent) Color(0xFF466512) else BmText, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                Text(hint, color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 1.dp))
            }
            TextButton(onClick = { onChange(parts + Money(currency = parts.lastOrNull()?.currency ?: "CNY", amount = 0.0)) }) {
                BmGlyphText("＋ 添加", color = BmNavy, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (parts.isEmpty()) Text("未填写（可留空）", color = BmSubtle, fontSize = 10.5.sp, modifier = Modifier.padding(top = 4.dp, bottom = 3.dp))
        parts.forEach { part ->
            key(part.eid) {
                MoneyRow(
                    part = part, resetKey = resetKey, accent = accent,
                    onChange = { updated -> onChange(parts.map { if (it.eid == part.eid) updated else it }) },
                    onRemove = { onChange(parts.filter { it.eid != part.eid }) },
                )
            }
            Spacer(Modifier.height(5.dp))
        }
    }
}

@Composable
private fun MoneyRow(part: Money, resetKey: Int, accent: Boolean, onChange: (Money) -> Unit, onRemove: () -> Unit) {
    var currencyOpen by remember { mutableStateOf(false) }
    var showDetails by remember(part.eid) { mutableStateOf(part.method.isNotBlank() || part.note.isNotBlank()) }
    Surface(
        color = if (accent) Color(0xFFF8FCED) else Color(0xFFFAFCFB), shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (accent) Color(0xFFDDE9C1) else BmLine), modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Box {
                    Column(Modifier.width(98.dp)) {
                        Text(
                            "币种", color = BmMuted, fontSize = 10.5.sp, lineHeight = 15.sp,
                            modifier = Modifier.padding(start = 1.dp, bottom = 3.dp),
                        )
                        Surface(
                            onClick = { currencyOpen = true },
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                            color = Color.White, shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (currencyOpen) Color(0xFF9FC65A) else BmLineStrong),
                        ) {
                            Row(
                                Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(part.currency, color = BmText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                BmIcon("chevronDown", tint = BmMuted, size = 15.dp)
                            }
                        }
                    }
                    DropdownMenu(expanded = currencyOpen, onDismissRequest = { currencyOpen = false }, containerColor = BmCard) {
                        listOf("CNY", "HKD", "USD", "USDT").forEach { cur ->
                            DropdownMenuItem(
                                text = { Text(cur, color = if (cur == part.currency) BmGreenText else BmText, fontWeight = if (cur == part.currency) FontWeight.Bold else FontWeight.Normal) },
                                onClick = { currencyOpen = false; onChange(part.copy(currency = cur)) },
                            )
                        }
                    }
                }
                Spacer(Modifier.width(7.dp))
                NumField("金额（万，原币）", part.amount / 10000.0, { wan -> onChange(part.copy(amount = (wan ?: 0.0) * 10000.0)) }, resetKey, Modifier.weight(1f))
                Spacer(Modifier.width(3.dp))
                TextButton(onClick = onRemove, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(46.dp).height(56.dp)) {
                    BmIcon("x", tint = BmSubtle, size = 16.dp)
                }
            }
            val details = listOfNotNull(
                part.method.takeIf { it.isNotBlank() }?.let { "方式 $it" },
                part.note.takeIf { it.isNotBlank() }?.let { "备注 $it" },
            ).joinToString(" · ")
            if (!showDetails && details.isNotBlank()) {
                Text(details, color = BmSubtle, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp, top = 3.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showDetails = !showDetails }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp)) {
                    BmGlyphText(if (showDetails) "收起方式 / 备注" else if (details.isBlank()) "＋ 支付方式 / 备注" else "编辑方式 / 备注", color = BmMuted, fontSize = 10.5.sp, fontWeight = FontWeight.Normal)
                }
            }
            if (showDetails) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    FormField("支付方式", part.method, { onChange(part.copy(method = it)) }, Modifier.weight(1f), placeholder = "T/T / 按约")
                    FormField("备注", part.note, { onChange(part.copy(note = it)) }, Modifier.weight(1f), placeholder = "可选")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsEditor(label: String, values: List<String>, onChange: (List<String>) -> Unit, placeholder: String) {
    var input by remember { mutableStateOf("") }
    fun add() {
        val parts = input.split(Regex("[,，、;；\\n]+")).map { it.trim() }.filter { it.isNotBlank() }
        if (parts.isNotEmpty()) {
            onChange((values + parts).distinct())
            input = ""
        }
    }
    Column {
        Text(label, color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
        if (values.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                values.forEach { tag ->
                    Surface(color = Color(0xFFF5FAED), shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, Color(0xFFDBE7D0))) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 3.dp, bottom = 3.dp)) {
                            Text(tag, color = Color(0xFF49682C), fontSize = 10.5.sp)
                            Spacer(Modifier.width(4.dp))
                            Text("×", color = BmMuted, fontSize = 13.sp, modifier = Modifier.clickable { onChange(values - tag) }.padding(horizontal = 3.dp))
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), singleLine = true,
                placeholder = { Text(placeholder, color = BmSubtle, fontSize = 11.5.sp) },
                textStyle = TextStyle(fontSize = 12.5.sp, color = BmText), shape = RoundedCornerShape(8.dp), colors = intakeFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
            )
            SecondaryButton("添加", onClick = { add() }, height = 56.dp)
        }
    }
}

@Composable
private fun ConfigSheetEditor(vm: MainViewModel, cfg: ConfigSheet, onChange: (ConfigSheet) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (cfg.items.isNotEmpty()) {
            FormField("配置单标题", cfg.title, { v -> onChange(cfg.copy(title = v)) }, placeholder = "服务器配置单")
            Spacer(Modifier.height(5.dp))
            FormField("副标题 / 说明", cfg.subtitle, { v -> onChange(cfg.copy(subtitle = v)) }, placeholder = "如：8U HGX B300 8卡 · 单台配置")
        }
        cfg.items.forEachIndexed { idx, item ->
            Surface(color = Color(0xFFF7FAFC), shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, Color(0xFFD9E5ED)), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Column(Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("配置行 ${idx + 1}", color = Color(0xFF315B7A), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = { onChange(cfg.copy(items = cfg.items.filterIndexed { i, _ -> i != idx })) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 5.dp, vertical = 0.dp),
                        ) { Text("删除本行", color = BmRed, fontSize = 10.5.sp) }
                    }
                    fun update(row: ConfigItem) { val list = cfg.items.toMutableList(); list[idx] = row; onChange(cfg.copy(items = list)) }
                    FormField("类别", item.category, { v -> update(item.copy(category = v)) }, placeholder = "整机平台 / GPU 基板 / 处理器 / 内存 / 网络…")
                    Spacer(Modifier.height(4.dp))
                    FormField("SMC 料号 / Product ID", item.partNo, { v -> update(item.copy(partNo = v)) }, placeholder = "如 GPU-NVHGX-B300-NVL8")
                    Spacer(Modifier.height(4.dp))
                    FormField("物料描述", item.description, { v -> update(item.copy(description = v)) }, placeholder = "物料 / 规格描述", multiline = true, minLines = 2)
                    Spacer(Modifier.height(4.dp))
                    FormField("数量", if (item.qty % 1.0 == 0.0) item.qty.toInt().toString() else item.qty.toString(), { v -> update(item.copy(qty = v.toDoubleOrNull() ?: 0.0)) }, placeholder = "数量")
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        SecondaryButton("＋ 手动添加配置行", onClick = {
            onChange(cfg.copy(items = cfg.items + ConfigItem(seq = cfg.items.size + 1, category = "其他硬件", qty = 1.0)))
        }, modifier = Modifier.fillMaxWidth(), horizontalPadding = 8.dp)
    }
}

@Composable
private fun TradeDatesEditor(dates: List<String>, onChange: (List<String>) -> Unit) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    fun add() {
        val raw = input.trim()
        if (raw.isBlank()) return
        val iso = normalizeTradeDateInput(raw)
        if (iso == null) { error = "请输入有效日期，格式 YYYY-MM-DD，例如 2027-01-04"; return }
        onChange((dates + iso).distinct().sorted())
        input = ""; error = ""
    }
    Column {
        Text("到货 / 可交易日期（可多个，人工确认）", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
        if (dates.isEmpty()) Text("尚未填写日期。可在下方逐个添加；也可在原文中识别后人工修改。", color = BmSubtle, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 5.dp))
        dates.forEach { iso ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFF7FBF1)).padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${tradeDateShort(iso)} · ${tradeDateWeekday(iso)}", color = Color(0xFF2F4355), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("${tradeDateYear(iso)} · $iso", color = BmSubtle, fontSize = 9.5.sp)
                }
                Text("移除", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.clickable { onChange(dates - iso) }.padding(horizontal = 5.dp, vertical = 6.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it; error = "" },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("YYYY-MM-DD，例如 2027-01-04", color = BmSubtle, fontSize = 11.sp) },
                textStyle = TextStyle(fontSize = 12.5.sp, color = BmText),
                shape = RoundedCornerShape(8.dp),
                colors = intakeFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
            )
            SecondaryButton("添加日期", onClick = { add() }, height = 56.dp)
        }
        if (error.isNotBlank()) Text(error, color = BmRed, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
        Text("日期卡片按日期排序；修改后请核对有效期。", color = BmSubtle, fontSize = 9.5.sp, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
private fun FlowStepsEditor(steps: List<FlowStep>, onChange: (List<FlowStep>) -> Unit) {
    fun setAt(index: Int, title: String) {
        val list = steps.toMutableList(); list[index] = FlowStep(title); onChange(list.toList())
    }
    fun move(from: Int, to: Int) {
        if (to !in steps.indices) return
        val list = steps.toMutableList(); val item = list.removeAt(from); list.add(to, item); onChange(list.toList())
    }
    Column {
        Text("交易流程（有序步骤）", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 4.dp))
        if (steps.isEmpty()) Text("尚未填写交易流程。点击下方按钮添加步骤。", color = BmSubtle, fontSize = 10.5.sp, modifier = Modifier.padding(bottom = 5.dp))
        steps.forEachIndexed { i, step ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(BmLime), contentAlignment = Alignment.Center) { Text("${i + 1}", color = Color(0xFF385610), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold) }
                Spacer(Modifier.width(5.dp))
                OutlinedTextField(
                    value = step.title, onValueChange = { setAt(i, it) }, modifier = Modifier.weight(1f),
                    singleLine = true, textStyle = TextStyle(fontSize = 12.5.sp, color = BmText),
                    placeholder = { Text("步骤名称", color = BmSubtle, fontSize = 11.5.sp) },
                    shape = RoundedCornerShape(8.dp), colors = intakeFieldColors(),
                )
                Spacer(Modifier.width(5.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SecondaryButton(
                        "↑", onClick = { move(i, i - 1) }, enabled = i > 0,
                        tint = if (i > 0) BmMuted else BmLineStrong,
                        modifier = Modifier.width(44.dp), height = 56.dp,
                    )
                    SecondaryButton(
                        "↓", onClick = { move(i, i + 1) }, enabled = i < steps.lastIndex,
                        tint = if (i < steps.lastIndex) BmMuted else BmLineStrong,
                        modifier = Modifier.width(44.dp), height = 56.dp,
                    )
                    SecondaryButton(
                        "✕", onClick = { onChange(steps.filterIndexed { idx, _ -> idx != i }) },
                        tint = BmSubtle, modifier = Modifier.width(44.dp), height = 56.dp,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(2.dp))
        SecondaryButton("＋ 添加步骤", onClick = { onChange(steps + FlowStep("")) })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPickerSheet(vm: MainViewModel, selected: String, onDismiss: () -> Unit, onAddNew: () -> Unit, onSelect: (ModelItem) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var q by remember { mutableStateOf("") }
    val list = vm.models.filter { it.active || it.name == selected }.filter { m ->
        q.isBlank() || (m.name + " " + m.category + " " + m.aliases.joinToString(" ")).lowercase().contains(q.trim().lowercase())
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = BmCard) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 18.dp)) {
            Text("选择 GPU 型号", style = MaterialTheme.typography.titleLarge, color = BmText)
            Text("可搜索型号、品类或别名；找不到就立即新增，保存后全端可选。", color = BmMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
            OutlinedTextField(
                value = q, onValueChange = { q = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { BmIcon("search", contentDescription = null, tint = BmSubtle, size = 20.dp) },
                trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { BmIcon("x", contentDescription = "清除", tint = BmSubtle, size = 18.dp) } },
                placeholder = { Text("搜索型号 / 别名 / 品类", color = BmSubtle, fontSize = 12.sp) },
                shape = RoundedCornerShape(9.dp), colors = intakeFieldColors(), textStyle = TextStyle(fontSize = 13.sp, color = BmText),
            )
            Spacer(Modifier.height(6.dp))
            if (list.isEmpty()) Text("没有匹配的型号，点击下方「新增并选择型号」。", color = BmMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 16.dp))
            list.forEach { m ->
                Surface(
                    onClick = { onSelect(m) },
                    color = if (m.name == selected) Color(0xFFF4FADf) else Color.Transparent,
                    shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.name, color = BmText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (m.name == selected) { Spacer(Modifier.width(5.dp)); BmPill("当前", BmLimeSoft, BmGreenText) }
                            if (!m.active) { Spacer(Modifier.width(5.dp)); BmPill("已停用", BmAmberBg, BmAmber) }
                            Spacer(Modifier.weight(1f))
                            if (m.name == selected) BmIcon("check", tint = BmGreenText, size = 15.dp)
                            else Text("选择", color = BmSubtle, fontSize = 11.sp)
                        }
                        Text("${m.category} · 单位 ${m.unit} · 关联 ${m.usageCount} 条", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(top = 2.dp))
                        if (m.aliases.isNotEmpty()) Text("可识别别名：${m.aliases.joinToString(" · ")}", color = BmSubtle, fontSize = 9.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                HorizontalDivider(color = Color(0xFFF0F3F0))
            }
            Spacer(Modifier.height(9.dp))
            PrimaryButton("＋ 新增并选择型号", onClick = onAddNew, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            SecondaryButton("打开 GPU 型号库", onClick = { onDismiss(); vm.goRoot(AppRoute.Models) }, modifier = Modifier.fillMaxWidth())
        }
    }
}
