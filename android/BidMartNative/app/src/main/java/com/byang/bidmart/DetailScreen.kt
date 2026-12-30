package com.byang.bidmart

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(vm: MainViewModel, id: Int) {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.uploadAttachments(id, uris)
    }
    var showPdf by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteAtt by remember { mutableStateOf<Attachment?>(null) }
    var editAtt by remember { mutableStateOf<Attachment?>(null) }
    var editDesc by remember { mutableStateOf("") }
    LaunchedEffect(id) { if (vm.detail?.id != id && !vm.detailLoading) vm.loadDetail(id) }
    val l = vm.detail?.takeIf { it.id == id }
    Box(Modifier.fillMaxSize()) {
        when {
            l == null && vm.detailError != null -> Column(Modifier.padding(14.dp)) { ErrorView(vm.detailError ?: "加载失败") { vm.loadDetail(id) } }
            l == null -> LoadingView("正在加载供需单…")
            else -> DetailBody(vm, l, onEdit = { vm.openEditIntake(id) }, onShare = { vm.openShare(id) },
                onPdf = { showPdf = true }, onPickFiles = { picker.launch("*/*") }, onDelete = { confirmDelete = true },
                onDeleteAttachment = { deleteAtt = it },
                onEditAttachmentDescription = { a -> editAtt = a; editDesc = a.description })
        }
        if (vm.detailRefreshing) LinearProgressIndicator(color = BmLime, trackColor = BmNavy2, modifier = Modifier.fillMaxWidth().height(3.dp).align(Alignment.TopCenter))
    }
    if (showPdf) {
        AlertDialog(
            onDismissRequest = { showPdf = false }, containerColor = BmCard,
            title = { Text("导出 PDF", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    Text("对外客户 PDF 请在「分享与报价」中生成，这样才会带本次额外居间、买家独立链接与价格快照；这里仅导出内部留档版。", color = BmMuted, fontSize = 11.5.sp, lineHeight = 18.sp)
                    Spacer(Modifier.height(12.dp))
                    DarkButton("⇩ 去分享与报价生成客户 PDF", onClick = { showPdf = false; vm.openShare(id) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text("每个客户独立 H5/PDF，按买返分列或卖返合并展示居间合同，默认关闭附件预览/下载。", color = BmMuted, fontSize = 10.5.sp, lineHeight = 16.sp)
                    Spacer(Modifier.height(11.dp))
                    SecondaryButton("⇩ 内部完整版", onClick = { showPdf = false; vm.downloadPdf(id, true) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (l?.direction == "buy") "内部留档：含原始消息、完整附件清单、发票与交易字段；采购单不含原单居间合同。"
                        else "内部留档：含原单居间合同金额、原始消息、完整附件清单；不包含任何人的客户额外居间。",
                        color = BmMuted, fontSize = 10.5.sp, lineHeight = 16.sp,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showPdf = false }) { Text("关闭") } },
        )
    }
    if (confirmDelete && l != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false }, containerColor = BmCard,
            title = { Text("删除供需单（仅隐藏）？") },
            text = { Text("${l.code} · ${l.displayTitle()}\n删除后仅从盘面隐藏，不再向用户显示。管理员可在「删除管理」页核对后二次确认彻底清除；在此之前也可以恢复显示。") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteListing(id) }) { Text("确认删除", color = BmRed) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
    if (deleteAtt != null) {
        AlertDialog(
            onDismissRequest = { deleteAtt = null }, containerColor = BmCard,
            title = { Text("移除附件？") },
            text = { Text("${deleteAtt?.filename.orEmpty()}\n移除后该附件不再出现在此供需单和文件库中。") },
            confirmButton = { TextButton(onClick = { val a = deleteAtt; deleteAtt = null; if (a != null) vm.deleteAttachment(a.id, id) }) { Text("确认移除", color = BmRed) } },
            dismissButton = { TextButton(onClick = { deleteAtt = null }) { Text("取消") } },
        )
    }
    if (editAtt != null) {
        AlertDialog(
            onDismissRequest = { editAtt = null }, containerColor = BmCard,
            title = { Text(if (editAtt?.description.isNullOrBlank()) "添加附件说明" else "编辑附件说明") },
            text = {
                Column {
                    Text(editAtt?.filename.orEmpty(), color = Color(0xFF34495C), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editDesc,
                        onValueChange = { if (it.length <= 300) editDesc = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("附件说明") },
                        placeholder = { Text("说明用途、版本或注意事项，例如：双方签署版合同模板", color = BmSubtle, fontSize = 11.sp) },
                        minLines = 2, maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = BmLineStrong,
                            focusedContainerColor = Color.White, unfocusedContainerColor = Color.White, cursorColor = BmNavy,
                        ),
                    )
                    Text("${editDesc.length} / 300 · 说明会显示在详情与对外分享页", color = BmSubtle, fontSize = 9.5.sp, modifier = Modifier.padding(top = 4.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = { val a = editAtt; editAtt = null; if (a != null) vm.updateAttachmentDescription(a.id, id, editDesc.trim()) }) { Text("保存说明") }
            },
            dismissButton = { TextButton(onClick = { editAtt = null }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailBody(
    vm: MainViewModel, l: Listing, onEdit: () -> Unit, onShare: () -> Unit,
    onPdf: () -> Unit, onPickFiles: () -> Unit, onDelete: () -> Unit,
    onDeleteAttachment: (Attachment) -> Unit, onEditAttachmentDescription: (Attachment) -> Unit,
) {
    var statusMenu by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            DirectionBadge(l.direction)
            if (l.direction == "sell") SupplyBadge(l, detail = true, includeCycle = false)
            BmPill(l.code, Color(0xFFEDF2F4), Color(0xFF5C7184))
            l.goodsTags.forEach { g -> BmPill(g, Color(0xFFE8F7E6), Color(0xFF286336)) }
        }
        // Keep the important tags left and a compact, quiet status control on
        // the same line at the far right. It is smaller than primary actions.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            DetailTagPills(l)
            Spacer(Modifier.weight(1f))
            if (l.canManage) DetailStatusPicker(vm, l, statusMenu) { statusMenu = it } else StatusBadge(l.status)
        }
        Column {
            Text(l.displayTitle(), style = MaterialTheme.typography.headlineMedium, color = BmText, lineHeight = 32.sp)
            Spacer(Modifier.height(2.dp))
            Text(l.quantityText(), color = BmMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("供需单建立人：${l.creatorName()} · 更新于 ${l.updatedAt.ifBlank { l.createdAt }}", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(top = 3.dp))
        }
        if (l.isFuturesSupply() && l.supplyCycleText().isNotBlank()) {
            Surface(
                color = Color(0xFFFFF8E9), shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, Color(0xFFE8C57B)), modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                    Text("期货供货周期", color = Color(0xFF75490B), fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text(l.supplyCycleText(), color = Color(0xFF75490B), fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                }
            }
        }
        if (l.infoSource.isNotBlank()) {
            Surface(
                color = Color(0xFFF6FAEF), shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, Color(0xFFD7E4C7)), modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("供需信息来源", color = Color(0xFF4B6A34), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        BmPill(if (l.infoSourceUserId != null) "内部账号 · 可协同编辑" else "仅登录用户可见", Color(0xFFEAF2DF), Color(0xFF7B8D72))
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(l.infoSource, color = Color(0xFF3D5A3C), fontSize = 12.sp, lineHeight = 18.sp)
                }
            }
        }
        if (l.canManage) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("✎ 编辑", onClick = onEdit, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
                SecondaryButton("⇪ 分享", onClick = onShare, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
                DarkButton("⇩ 导出 PDF", onClick = onPdf, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BmPill("只读查看", Color(0xFFF1F5F3), Color(0xFF758492))
                SecondaryButton("⇪ 分享", onClick = onShare, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
                DarkButton("⇩ 导出 PDF", onClick = onPdf, modifier = Modifier.weight(1f), horizontalPadding = 6.dp)
            }
        }
        DealBand(l)
        if (l.direction == "sell" && l.saleNotes.any { it.isNotBlank() }) SaleNotesPanel(l)
        if (l.direction == "buy" && !l.buyerProfile.isEmpty()) BuyerProfilePanel(l)
        TradePanel(l)
        FlowPanel(l)
        EquipmentPanel(l)
        if (l.configSheet.items.isNotEmpty() && !l.isModule()) ConfigSheetPanel(l)
        if (l.rawText.isNotBlank()) RawPanel(l)
        AttachmentsPanel(vm, l, l.canManage, onPickFiles, onDeleteAttachment, onEditAttachmentDescription)
        MatchesPanel(vm, l)
        ShareSummary(vm, l, onShare)
        if (l.canDelete) SecondaryButton("删除供需单（仅隐藏）", onClick = onDelete, tint = BmRed, modifier = Modifier.fillMaxWidth())
            Text("GPU Computing Server-BidMart · Community Edition · 安卓 App", color = BmSubtle, fontSize = 9.5.sp, modifier = Modifier.fillMaxWidth().padding(top = 5.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun DetailTagPills(l: Listing) {
    if (l.isFeatured) BmPill("★ 重点推荐", BmNavy, BmLime)
    BmPill(l.locationText(), BmBlueBg, BmBlue)
    if (l.mainMoney.size > 1) BmPill("组合付款", BmAmberBg, BmAmber)
    RebateBadge(l.rebateSide)
}

@Composable
private fun DetailStatusPicker(vm: MainViewModel, l: Listing, statusMenu: Boolean, onStatusMenu: (Boolean) -> Unit) {
    val (_, statusFg) = statusBadgeColors(l.status)
    Box {
        Surface(
            onClick = { onStatusMenu(true) }, shape = RoundedCornerShape(8.dp),
            color = BmCard, border = BorderStroke(1.dp, BmLineStrong),
        ) {
            Row(
                Modifier.height(32.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("状态", color = BmMuted, fontSize = 10.5.sp, maxLines = 1)
                Spacer(Modifier.width(4.dp))
                Text(statusLabel(l.status), color = statusFg, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.width(3.dp))
                BmIcon("chevronDown", tint = BmMuted, size = 14.dp)
            }
        }
        DropdownMenu(expanded = statusMenu, onDismissRequest = { onStatusMenu(false) }, containerColor = BmCard) {
            listOf("pending", "active", "matching", "locked", "closed", "expired").forEach { st ->
                DropdownMenuItem(
                    text = { Text(statusLabel(st), color = if (st == l.status) BmGreenText else BmText, fontWeight = if (st == l.status) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { onStatusMenu(false); if (st != l.status) vm.setStatus(l.id, st) },
                )
            }
        }
    }
}

@Composable
private fun DealCell(modifier: Modifier, label: String, content: @Composable () -> Unit) {
    Column(modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
        Text(label, color = Color(0xFF9DB0C5), fontSize = 10.sp, fontWeight = FontWeight.Normal)
        Spacer(Modifier.height(3.dp))
        content()
    }
}
@Composable
private fun VLine() { Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0x17FFFFFF))) }

@Composable
private fun DealBand(l: Listing) {
    Surface(color = BmNavy, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        if (l.direction == "buy") {
            val bp = l.buyerProfile
            val basis = when (l.priceBasis) { "total" -> "总价"; "unit" -> "单台价"; else -> "待确认" }
            val preferSell = bp.rebatePreferSell || (bp.tradeStructure.isBlank() && l.rebateSide == "sell")
            val acceptBuy = bp.rebateAcceptBuy || (bp.tradeStructure.isBlank() && l.rebateSide == "buy")
            val mainPref = if (preferSell) "卖方返优先" else if (acceptBuy) "买方返可接受" else "待确认"
            val prefSub = listOfNotNull(
                if (preferSell) "卖方返优先" else null,
                if (acceptBuy) "买方返可接受 / 兜底" else null,
            ).joinToString(" · ").ifBlank { "原文未提及 / 待确认" }
            Column {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 12.dp, vertical = 11.dp)) {
                        Text("目标采购价", color = Color(0xFF9DB0C5), fontSize = 12.sp)
                        Spacer(Modifier.height(3.dp))
                        MoneyDisplay(l.mainMoney, fontSize = if (l.mainMoney.size > 1) 20.sp else 25.sp, color = Color.White, currencyColor = Color(0xFFA9BACE))
                        Spacer(Modifier.height(2.dp))
                        Text("采购目标价 · ${l.quantityText()}", color = Color(0xFF7E92A8), fontSize = 10.5.sp)
                    }
                    VLine()
                    Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 12.dp, vertical = 11.dp)) {
                        Text("价格口径", color = Color(0xFF9DB0C5), fontSize = 12.sp)
                        Spacer(Modifier.height(3.dp))
                        Text(basis, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(2.dp))
                        Text("总价 / 单台价 · 可修改", color = Color(0xFF7E92A8), fontSize = 10.5.sp)
                    }
                }
                HorizontalDivider(color = Color(0x17FFFFFF))
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp)) {
                    Text("返点偏好", color = Color(0xFF9DB0C5), fontSize = 12.sp)
                    Spacer(Modifier.height(3.dp))
                    Text(mainPref, color = if (!preferSell && !acceptBuy) Color(0xFF7D94A9) else Color(0xFFFFD675), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(2.dp))
                    Text(prefSub, color = Color(0xFF7E92A8), fontSize = 10.5.sp)
                }
            }
        } else {
            Column {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    DealCell(Modifier.weight(1f).fillMaxHeight(), "主合同金额" + if (l.mainMoney.size > 1) " · 组合付款" else "") {
                        MoneyDisplay(l.mainMoney, fontSize = if (l.mainMoney.size > 1) 20.sp else 25.sp, color = Color.White, currencyColor = Color(0xFFA9BACE))
                        Spacer(Modifier.height(2.dp))
                        Text(if (l.mainMoney.size > 1) "原币并列 · 不自动折算合计" else "原币金额", color = Color(0xFF7E92A8), fontSize = 9.sp)
                    }
                    VLine()
                    DealCell(Modifier.weight(1f).fillMaxHeight(), "原单居间合同金额") {
                        MoneyDisplay(l.commissionMoney, fontSize = if (l.commissionMoney.size > 1) 20.sp else 25.sp, color = Color.White, currencyColor = Color(0xFFA9BACE), emptyText = "待确认")
                        Spacer(Modifier.height(2.dp))
                        Text(if (l.commissionMoney.isNotEmpty()) "原单中间方 · 买家另签居间合同" else "原文未提及 / 待确认", color = Color(0xFF7E92A8), fontSize = 9.sp)
                    }
                }
                HorizontalDivider(color = Color(0x17FFFFFF))
                DealCell(Modifier.fillMaxWidth(), "居间费承担方") {
                    Text(rebatePayerLabel(l.rebateSide), color = if (l.rebateSide == "pending") Color(0xFF7D94A9) else Color(0xFFFFD675), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(2.dp))
                    val cap = l.mainRebateCap()
                    val rebateSub = when (l.rebateSide) { "buy" -> "买返 · 居间费由买方出"; "sell" -> (if (cap != null) "卖价可返 · 上限 ${moneyText(listOf(cap))}/${l.quantityUnit.ifBlank { "套" }}" else "卖返 · 居间费由卖方出"); "none" -> "无居间费"; else -> "原文未提及 / 待确认" }
                    Text(rebateSub, color = Color(0xFF7E92A8), fontSize = 9.sp)
                }
            }
        }
    }
}

@Composable
private fun SaleNotesPanel(l: Listing) {
    val notes = l.saleNotes.map { it.trim() }.filter { it.isNotBlank() }
    Surface(
        color = Color(0xFFFFFAF0), shape = RoundedCornerShape(13.dp),
        border = BorderStroke(1.dp, Color(0xFFEAD9B8)), modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BmPill("卖方特别备注", Color(0xFFF8E8C3), Color(0xFF7B5410))
                Spacer(Modifier.weight(1f))
                Text("${notes.size} 条", color = Color(0xFF8A6D3B), fontSize = 9.sp)
            }
            Spacer(Modifier.height(6.dp))
            notes.forEach { note ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                    Text("•", color = Color(0xFFD29A39), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text(note, color = Color(0xFF5F4A24), fontSize = 12.5.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuyerProfilePanel(l: Listing) {
    val p = l.buyerProfile
    val levelLabel = { x: String -> if (x == "hard") "硬性" else if (x == "negotiable") "可谈" else "优先" }
    PanelCard {
        PanelHeading("采购方与交易结构", if (p.tradeStructure == "a_sign_b_pay") "A签B付 · 代采" else if (p.tradeStructure == "direct") "直接采购" else "待确认")
        if (p.tradeStructure == "a_sign_b_pay") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                BmPill("最终买家 B · 实际付款", Color(0xFFF2F9FF), Color(0xFF28628F))
                BmPill("出具代采协议 →", Color(0xFFF7F5EE), Color(0xFF7B6A47))
                BmPill("签约公司 A · 签合同", Color(0xFFF4FBE8), Color(0xFF4C6B29))
                BmPill("→ 卖方", Color(0xFFFFFAF0), Color(0xFF7A571D))
            }
            Spacer(Modifier.height(7.dp))
            Row {
                InfoCell("最终买家（仅内部）", p.finalBuyerInternal.ifBlank { "待补充" }, false, Modifier.weight(1f))
                InfoCell("签约公司（A方）", p.signingCompany.ifBlank { "由最终买家安排，待补充" }, p.signingCompany.isBlank(), Modifier.weight(1f))
            }
            Row {
                InfoCell("付款主体（B方）", if (p.paymentParty == "signing_company") "签约公司" else "最终买家 · 固定", false, Modifier.weight(1f))
                Spacer(Modifier.weight(1f))
            }
            val checks = buildList {
                if (p.agentAgreementConfirm) add("✓ 接受《代采协议》安排")
                if (p.finalBuyerNotSign) add("✓ 最终买家不直接签合同")
                if (p.licenseNotOnline) add("✓ 不线上提供营业执照")
                if (p.onsiteVerification) add("✓ 可现场配合验资")
            }
            if (checks.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    checks.forEach { BmPill(it, Color(0xFFF4FBE8), Color(0xFF4C6B29)) }
                }
            }
        } else if (p.tradeStructure == "direct") {
            Text("直接采购：采购方自己签约、自己付款。", color = BmMuted, fontSize = 13.5.sp, lineHeight = 21.sp)
        }
        if (p.rebatePreferSell || p.rebateAcceptBuy) {
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (p.rebatePreferSell) BmPill("卖方返 · 优先", Color(0xFFEFF7E2), Color(0xFF4F721E))
                if (p.rebateAcceptBuy) BmPill("买方返 · 可接受 / 兜底", Color(0xFFFFF2DB), Color(0xFF805E1D))
            }
        }
        if (p.expectedDelivery.isNotBlank() || p.paymentTerms.isNotBlank() || l.invoiceMode.isNotBlank()) {
            Spacer(Modifier.height(7.dp))
            if (p.expectedDelivery.isNotBlank()) InfoCell("期望交付", p.expectedDelivery, false, Modifier.fillMaxWidth())
            if (p.paymentTerms.isNotBlank()) InfoCell("付款方式", p.paymentTerms, false, Modifier.fillMaxWidth())
            if (l.invoiceMode.isNotBlank()) InfoCell("发票 / 税务要求", l.invoiceMode, false, Modifier.fillMaxWidth())
        }
        if (p.requirements.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("买方特殊 / 强制要求", color = BmMuted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(5.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                p.requirements.forEach { item ->
                    Surface(color = Color(0xFFFFFEFB), shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, Color(0xFFE5D8BE)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = 9.dp, vertical = 8.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                BmPill(levelLabel(item.level), if (item.level == "hard") Color(0xFFFFE9BD) else if (item.level == "negotiable") Color(0xFFF1F3F4) else Color(0xFFEDF6FF), if (item.level == "hard") Color(0xFF724B0D) else if (item.level == "negotiable") Color(0xFF667B86) else Color(0xFF326A98))
                                BmPill(item.category.ifBlank { "其他" }, Color(0xFFF0F4EF), Color(0xFF5F756A))
                                BmPill(if (item.visibility == "public") "对外可见" else "仅内部", if (item.visibility == "public") Color(0xFFE9F4FF) else Color(0xFFEDF2EC), if (item.visibility == "public") Color(0xFF28628F) else Color(0xFF5D7465))
                            }
                            Text(item.text, color = Color(0xFF3F564C), fontSize = 13.5.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 5.dp))
                        }
                    }
                }
            }
        }
        if (p.externalRequirements.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Surface(color = Color(0xFFF7FBF1), shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, Color(0xFFD5E3C8)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text("对外要求说明 · 对外可见", color = Color(0xFF4B6637), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(p.externalRequirements, color = Color(0xFF4C6655), fontSize = 13.5.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
        if (p.internalNote.isNotBlank()) {
            Spacer(Modifier.height(7.dp))
            Surface(color = Color(0xFFF5F8F4), shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, Color(0xFFD7E1D8)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text("内部备注 · 仅内部可见", color = Color(0xFF52695C), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(p.internalNote, color = Color(0xFF587063), fontSize = 13.5.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    }
}

@Composable
private fun ScheduleBlock(l: Listing) {
    val dates = l.tradeDates
    val note = l.tradeTime.trim()
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (dates.isNotEmpty()) "到货 / 可交易日期" else "可交易时间", color = BmMuted, fontSize = 10.5.sp)
            if (dates.size > 1) {
                Spacer(Modifier.weight(1f))
                BmPill("共 ${dates.size} 个日期", Color(0xFFEEF7D8), Color(0xFF506D1B))
            }
        }
        Spacer(Modifier.height(5.dp))
        if (dates.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                dates.forEach { iso ->
                    Surface(color = Color(0xFFF7FBF1), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, Color(0xFFDBE7D0))) {
                        Column(Modifier.width(110.dp).padding(horizontal = 9.dp, vertical = 6.dp)) {
                            Text(tradeDateYear(iso), color = BmSubtle, fontSize = 8.5.sp)
                            Text(tradeDateShort(iso), color = Color(0xFF2F4355), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(tradeDateWeekday(iso), color = BmMuted, fontSize = 9.sp)
                        }
                    }
                }
            }
            if (note.isNotBlank()) Text("其他时间说明：$note", color = BmMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
        } else if (note.isBlank()) {
            Text("未提及", color = BmSubtle, fontSize = 11.sp)
        } else {
            Surface(color = Color(0xFFF7FBF1), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, Color(0xFFDBE7D0))) {
                Text(note, color = Color(0xFF2F4355), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TradePanel(l: Listing) {
    PanelCard {
        PanelHeading("交易条件", "币种与交易地独立")
        if (l.direction == "sell") {
            Row {
                InfoCell("供货类型", l.supplyTypeLabel(), false, Modifier.weight(1f))
                if (l.isFuturesSupply()) InfoCell("供货周期", l.supplyCycleText().ifBlank { "未填写" }, l.supplyCycleText().isBlank(), Modifier.weight(1f))
                else Spacer(Modifier.weight(1f))
            }
        }
        ScheduleBlock(l)
        Row { InfoCell("交易地", l.locationText(), l.locationText().isBlank() || l.locationText() == "交易地待确认", Modifier.weight(1f)); InfoCell("结算币种", l.currencies().joinToString(" / ").ifBlank { "未提及" }, false, Modifier.weight(1f)) }
        if (l.direction == "buy") {
            Row {
                InfoCell("价格口径", priceBasisLabel(l.priceBasis), l.priceBasis == "pending", Modifier.weight(1f))
                InfoCell("上限价", if (l.capMoney.isEmpty()) "未提及" else moneyText(l.capMoney), l.capMoney.isEmpty(), Modifier.weight(1f))
            }
            Row {
                InfoCell("是否同意握手单", if (l.canSplit) "同意" else "不同意", false, Modifier.weight(1f))
                if (l.canSplit) {
                    InfoCell("握手单数量", if (l.splitMin != null) "${formatNumber(l.splitMin)} ${l.quantityUnit.ifBlank { "台" }}" else "待补充", l.splitMin == null, Modifier.weight(1f))
                } else Spacer(Modifier.weight(1f))
            }
            Row {
                InfoCell("发票 / 税务要求", l.invoiceMode.ifBlank { "未填写" }, l.invoiceMode.isBlank(), Modifier.weight(1f))
                Spacer(Modifier.weight(1f))
            }
        } else {
            val cap = l.mainRebateCap()
            Row { InfoCell("报价口径", priceBasisLabel(l.priceBasis), l.priceBasis == "pending", Modifier.weight(1f)); if (l.isModule()) InfoCell("商品形态", l.productForm, false, Modifier.weight(1f)) else InfoCell("拆包", if (l.canSplit) "可拆，最低 ${l.splitMin?.let { formatNumber(it) } ?: "—"} ${l.quantityUnit}" else "未提及", !l.canSplit, Modifier.weight(1f)) }
            Row { InfoCell("上限价", if (l.capMoney.isEmpty()) "未提及" else moneyText(l.capMoney), l.capMoney.isEmpty(), Modifier.weight(1f)); if (cap != null) InfoCell("卖价可返上限（每${l.quantityUnit.ifBlank { "套" }}）", moneyText(listOf(cap)), false, Modifier.weight(1f)) else Spacer(Modifier.weight(1f)) }
            Row {
                InfoCell("发票 / 税务要求", l.invoiceMode.ifBlank { "未填写" }, l.invoiceMode.isBlank(), Modifier.weight(1f))
                if (l.goodsTags.isNotEmpty()) InfoCell("货物属性 / 通道", l.goodsTags.joinToString(" / "), false, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        if (l.direction == "buy" && l.buyerProfile.requirements.isNotEmpty()) {
            Text("公开要求已按条目展示在上方「采购方与交易结构」。", color = BmSubtle, fontSize = 11.sp)
        } else {
            Text("交易强制条件", color = BmMuted, fontSize = 10.5.sp)
            Spacer(Modifier.height(4.dp))
            if (l.requirements.isEmpty()) {
                Text("未填写交易强制条件", color = BmSubtle, fontSize = 11.sp)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    l.requirements.forEach { req ->
                        Surface(color = Color(0xFFF5FAED), shape = RoundedCornerShape(5.dp), border = BorderStroke(1.dp, Color(0xFFDBE7D0))) {
                            Text(req, color = Color(0xFF49682C), fontSize = 10.5.sp, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlowPanel(l: Listing) {
    PanelCard {
        PanelHeading("交易流程", "原文拆分 ${l.flowSteps.size} 步")
        if (l.flowSteps.isEmpty()) Text("尚未填写交易流程", color = BmMuted, fontSize = 12.sp)
        l.flowSteps.forEachIndexed { i, s ->
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(BmLime), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", color = Color(0xFF385610), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(10.dp))
                Text(s.title.ifBlank { "—" }, color = Color(0xFF2F4355), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp, modifier = Modifier.weight(1f).padding(top = 1.dp))
            }
            if (i < l.flowSteps.lastIndex) HorizontalDivider(color = Color(0xFFF0F3F0), modifier = Modifier.padding(start = 34.dp))
        }
    }
}

@Composable
private fun EquipmentPanel(l: Listing) {
    PanelCard {
        PanelHeading("设备与数量", "GPU 型号库可搜索、可新增")
        Row { InfoCell("品牌", l.brand.ifBlank { "未提及" }, l.brand.isBlank(), Modifier.weight(1f)); InfoCell("GPU 型号", l.gpuModel.ifBlank { "未确认" }, l.gpuModel.isBlank(), Modifier.weight(1f)) }
        Row { InfoCell("品类", l.gpuCategory.ifBlank { "未提及" }, l.gpuCategory.isBlank(), Modifier.weight(1f)); InfoCell("规格", l.spec.ifBlank { "未提及" }, l.spec.isBlank(), Modifier.weight(1f)) }
        Row {
            if (l.isModule() || l.productForm.isNotBlank()) InfoCell("商品形态", l.productForm.ifBlank { "未指定" }, false, Modifier.weight(1f)) else InfoCell("CX 硬件", l.cxLabel(), l.cxVersion.isBlank(), Modifier.weight(1f))
            InfoCell("数量", l.quantityText(), false, Modifier.weight(1f))
        }
        if (!l.isModule() && l.productForm.isNotBlank()) Row { InfoCell("CX 硬件", l.cxLabel(), l.cxVersion.isBlank(), Modifier.weight(1f)); Spacer(Modifier.weight(1f)) }
        if (l.goodsTags.isNotEmpty()) Row { InfoCell("货物属性 / 通道", l.goodsTags.joinToString(" / "), false, Modifier.weight(1f)); Spacer(Modifier.weight(1f)) }
        if (l.validUntil.isNotBlank()) Row { InfoCell("有效期至", l.validUntil, false, Modifier.weight(1f)); Spacer(Modifier.weight(1f)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfigSheetPanel(l: Listing) {
    val cfg = l.configSheet
    PanelCard {
        PanelHeading("服务器配置单", "${cfg.scope.ifBlank { "单台 BOM" }} · ${cfg.items.size} 项")
        Text(cfg.title.ifBlank { "服务器配置单" }, color = BmText, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 19.sp)
        if (cfg.subtitle.isNotBlank()) Text(cfg.subtitle, color = BmMuted, fontSize = 10.5.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp))
        if (cfg.highlights.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                cfg.highlights.forEach { h ->
                    Surface(color = Color(0xFFF4F9EA), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, Color(0xFFDDE8C8))) {
                        Text(h, color = Color(0xFF4B6031), fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp), maxLines = 2)
                    }
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        cfg.items.forEachIndexed { idx, x ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                Text((if (x.seq > 0) x.seq else idx + 1).toString().padStart(2, '0'), color = BmSubtle, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(24.dp).padding(top = 1.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(x.category.ifBlank { "配置" }, color = Color(0xFF607A91), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text("×${formatNumber(x.qty)}", color = BmText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(x.partNo, color = BmNavy, fontFamily = FontFamily.Monospace, fontSize = 10.2.sp, fontWeight = FontWeight.SemiBold, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp))
                    if (x.description.isNotBlank()) Text(x.description, color = BmMuted, fontSize = 10.5.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
            if (idx < cfg.items.lastIndex) HorizontalDivider(color = BmLine)
        }
        if (cfg.notes.isNotEmpty()) {
            HorizontalDivider(color = BmLine)
            cfg.notes.forEach { n -> Text("· $n", color = BmSubtle, fontSize = 9.5.sp, lineHeight = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
        }
        if (cfg.source.isNotBlank()) Text("配置来源：${cfg.source}", color = BmSubtle, fontSize = 9.sp, modifier = Modifier.padding(top = 7.dp))
    }
}

@Composable
private fun RawPanel(l: Listing) {
    PanelCard {
        PanelHeading("原始消息", "原文快照 · 永久保留")
        Surface(color = Color(0xFFF8FBF4), shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, Color(0xFFE3E9E3)), modifier = Modifier.fillMaxWidth()) {
            SelectionContainer {
                Text(l.rawText, color = Color(0xFF3B4E61), fontSize = 12.5.sp, lineHeight = 21.sp, modifier = Modifier.padding(11.dp))
            }
        }
        Text("供需单建立人：${l.creatorName()}　·　创建：${l.createdAt.ifBlank { "—" }}", color = BmSubtle, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttachmentsPanel(vm: MainViewModel, l: Listing, canManage: Boolean, onPickFiles: () -> Unit, onDelete: (Attachment) -> Unit, onEditDescription: (Attachment) -> Unit) {
    PanelCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("附件", style = MaterialTheme.typography.titleSmall, color = BmText)
            Spacer(Modifier.width(7.dp))
            Text("${l.attachments.size} 个 · ${if (canManage) "支持预览与下载原件" else "只读查看"}", color = BmSubtle, fontSize = 10.sp, modifier = Modifier.weight(1f))
            if (l.attachments.isNotEmpty()) SecondaryButton("打包 ZIP ↓", onClick = { vm.downloadZip(l.id) })
        }
        Spacer(Modifier.height(6.dp))
        if (l.attachments.isEmpty()) Text(if (canManage) "暂无附件。可添加图片、视频、PDF / Word / Excel 合同模板。" else "暂无附件。", color = BmMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
        l.attachments.forEachIndexed { idx, a ->
            if (idx > 0) Spacer(Modifier.height(7.dp))
            AttachmentBlock(a, canManage, onPreview = { vm.previewAttachment(a) }, onDownload = { vm.downloadAttachment(a) }, onDelete = { onDelete(a) }, onEditDescription = { onEditDescription(a) })
        }
        if (canManage) {
            Spacer(Modifier.height(9.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SecondaryButton(if (vm.uploading) "上传中…" else "＋ 添加附件", onClick = onPickFiles, enabled = !vm.uploading)
                if (vm.uploading) { CircularProgressIndicator(Modifier.padding(top = 6.dp).size(16.dp), color = BmNavy, strokeWidth = 2.dp) }
            }
            Text("支持 JPG / PNG / WebP、MP4 / MOV、PDF / DOCX / XLSX。图片≤10MB、视频≤200MB、文档≤30MB。", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 4.dp))
        } else {
            Text("只读查看 · 仅发布人或超级管理员可添加或移除附件", color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 7.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttachmentBlock(a: Attachment, canManage: Boolean, onPreview: () -> Unit, onDownload: () -> Unit, onDelete: () -> Unit, onEditDescription: () -> Unit) {
    val contract = Regex("合同|协议|contract", RegexOption.IGNORE_CASE).containsMatchIn(a.filename)
    Surface(
        color = Color(0xFFFAFCFB), shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (contract) Color(0xFFC4DC96) else BmLine), modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(7.dp)).background(
                        when { a.isVideo -> Color(0xFF293C4D); a.isImage -> Color(0xFFE7EFF0); else -> Color(0xFFE6F0FB) },
                    ), contentAlignment = Alignment.Center,
                ) {
                    Text(a.ext, color = if (a.isVideo) Color.White else Color(0xFF456A9C), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.filename, color = Color(0xFF34495C), fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${formatSize(a.size)} · ${when { a.isImage -> "图片"; a.isVideo -> "视频"; else -> "文档" }}", color = BmSubtle, fontSize = 10.sp)
                        if (contract) { Spacer(Modifier.width(5.dp)); BmPill("合同模板", Color(0xFFEFF9D8), Color(0xFF45670D)) }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Surface(color = if (a.description.isBlank()) Color(0xFFF6F8F6) else Color(0xFFF4F8F1), shape = RoundedCornerShape(7.dp), border = BorderStroke(1.dp, if (a.description.isBlank()) Color(0xFFE5ECE7) else Color(0xFFE1EADD)), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 9.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
                    Text("说明", color = if (a.description.isBlank()) Color(0xFF6F7F88) else Color(0xFF4F6A34), fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(7.dp))
                    Text(a.description.ifBlank { if (canManage) "尚未填写，可点击下方「添加附件说明」补充用途或版本" else "尚未填写说明" }, color = if (a.description.isBlank()) BmSubtle else Color(0xFF405B6F), fontSize = 11.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(7.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SecondaryButton("预览", onClick = onPreview, modifier = Modifier.weight(1f), horizontalPadding = 4.dp)
                if (a.canDownload) SecondaryButton("下载 ↓", onClick = onDownload, tint = Color(0xFF44650E), modifier = Modifier.weight(1f), horizontalPadding = 4.dp)
                if (canManage) SecondaryButton("移除", onClick = onDelete, tint = BmSubtle, modifier = Modifier.weight(1f), horizontalPadding = 4.dp)
            }
            if (canManage) {
                Spacer(Modifier.height(5.dp))
                SecondaryButton(if (a.description.isBlank()) "＋ 添加附件说明" else "编辑附件说明", onClick = onEditDescription, modifier = Modifier.fillMaxWidth(), tint = Color(0xFF35678B))
            }
        }
    }
}

@Composable
private fun MatchesPanel(vm: MainViewModel, l: Listing) {
    PanelCard {
        PanelHeading("匹配的${if (l.direction == "sell") "采购需求" else "出售供给"}", "${l.matches.size} 条 · 人工确认")
        if (l.matches.isEmpty()) Text("暂无匹配。补齐型号、数量和价格条件后，匹配引擎会自动重新计算。", color = BmMuted, fontSize = 12.sp, lineHeight = 18.sp)
        l.matches.take(5).forEachIndexed { idx, m ->
            if (idx > 0) HorizontalDivider(color = Color(0xFFEEF2EE), modifier = Modifier.padding(vertical = 6.dp))
            val other = if (l.direction == "sell") m.demand else m.supply
            Surface(onClick = { vm.openDetail(other.id) }, color = Color.Transparent) {
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(44.dp)) {
                        Text("${m.score}", color = Color(0xFF50780A), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        Text("匹配度", color = BmSubtle, fontSize = 8.5.sp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("${directionLabel(other.direction)} · ${other.code}", color = BmMuted, fontSize = 10.sp)
                        Text("${other.displayTitle()} · ${other.quantityText()}", color = Color(0xFF33485B), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 1.dp))
                        Text("${moneyText(other.mainMoney)} · ${other.locationText()}", color = BmMuted, fontSize = 10.5.sp, modifier = Modifier.padding(top = 1.dp))
                        if (m.reasons.isNotEmpty()) Text(m.reasons.first(), color = Color(0xFF607B3A), fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        if (l.matches.isNotEmpty()) {
            Text("匹配度仅供业务参考 · 点击查看对方供需单", color = BmSubtle, fontSize = 9.5.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }
}

@Composable
private fun ShareSummary(vm: MainViewModel, l: Listing, onManage: () -> Unit) {
    val s = l.share
    val active = s != null && !s.revoked
    val activeQuotes = l.quotes.filter { it.active }
    Surface(color = BmNavy, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(15.dp)) {
            Text("分享与客户报价", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                if (activeQuotes.isNotEmpty()) "已有 ${activeQuotes.size} 份有效客户报价 · 一人一价 · 一客一链 · 附件默认关闭"
                else if (l.quotes.isNotEmpty()) "客户报价已撤销或过期，可重新生成新报价"
                else if (active) "仍保留升级前的历史分享链接 · 建议生成新的客户报价管理不同买家价格"
                else "尚未生成客户报价，填写买家备注与额外居间后生成 H5 + 客户 PDF",
                color = Color(0xFF9FB2C5), fontSize = 11.sp, lineHeight = 17.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PrimaryButton(
                    if (l.quotes.isNotEmpty()) "报价管理 / 新增报价" else "生成客户报价",
                    onClick = onManage, modifier = Modifier.weight(1f), horizontalPadding = 8.dp,
                )
                if (activeQuotes.isNotEmpty()) SecondaryButton("打开最近报价 ↗", onClick = { vm.openQuoteH5(activeQuotes.first()) }, modifier = Modifier.weight(1f), horizontalPadding = 8.dp)
                else if (active) SecondaryButton("打开历史 H5 ↗", onClick = { vm.openH5(l.id) }, modifier = Modifier.weight(1f), horizontalPadding = 8.dp)
            }
        }
    }
}
