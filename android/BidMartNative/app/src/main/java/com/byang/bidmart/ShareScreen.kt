package com.byang.bidmart

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun compactNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString().trimEnd('0').trimEnd('.')

private fun quoteModeLabel(q: ShareInfo): String = when (q.priceMode) {
    "buy_split" -> "买返 · 居间合同分别列明"
    "sell_merged" -> if (q.baseCommissionMoney.isNotEmpty()) "卖返 · 合并为一份居间合同" else "卖返 · 并入主合同"
    "sell_capped" -> if (q.pricingAllBuyerRebate) "卖价可返 · 全部买家返" else if (q.extraCommissionMoney.size > 1) "卖价可返 · 多份居间分摊" else "卖价可返 · 上限分摊"
    else -> "历史通用分享"
}

private fun quoteStatusText(q: ShareInfo): String = when {
    q.revoked || q.status == "revoked" -> "已撤销"
    q.status == "expired" -> "已过期"
    else -> "有效"
}

private fun quoteExtraText(q: ShareInfo): String =
    if (q.extraCommissionMoney.isNotEmpty()) moneyText(q.extraCommissionMoney) + if (q.priceMode == "sell_capped") "/套" else "" else "无额外居间"

private data class QuoteExtraDraft(val currency: String = "USDT", val amountText: String = "", val mergeTarget: String = "auto")

private data class QuotePreviewResult(
    val mainMoney: List<Money>, val lines: List<Pair<String, List<Money>>>, val extraMoney: List<Money>,
    val absorbedMoney: List<Money>, val excessMoney: List<Money>, val totalMoney: List<Money>,
    val allBuyer: Boolean, val capExceeded: Boolean, val mainMerged: Boolean, val mainMergedExtra: Boolean, val mainAbsorbed: Boolean,
)

private fun quoteBaseComm(l: Listing): List<Money> = if (l.direction == "buy") emptyList() else l.commissionMoney.filter { it.amount > 0.0 }
private fun quoteMainHas(l: Listing, cur: String): Boolean = l.mainMoney.any { it.currency.equals(cur, true) && it.amount > 0.0 }
private fun quoteBaseHas(base: List<Money>, cur: String): Boolean = base.any { it.currency.equals(cur, true) && it.amount > 0.0 }

private fun quoteDefaultMergeTarget(l: Listing, base: List<Money>, cur: String, rebateCap: Money?): String {
    if (l.rebateSide == "buy") return "none"
    if (rebateCap != null) return if (quoteMainHas(l, cur)) "main" else "none"
    if (quoteBaseHas(base, cur)) return "original"
    if (quoteMainHas(l, cur)) return "main"
    return "none"
}

private fun quoteAllowedTargets(l: Listing, base: List<Money>, cur: String): List<String> {
    val out = mutableListOf("none")
    if (quoteMainHas(l, cur)) out.add("main")
    if (quoteBaseHas(base, cur)) out.add("original")
    return out
}

private fun quoteTargetLabel(value: String): String = when (value) {
    "main" -> "并入主合同"
    "original" -> "并入原单居间"
    else -> "独立列示"
}

private fun buildQuotePreview(l: Listing, basePositive: List<Money>, rebateCap: Money?, drafts: List<QuoteExtraDraft>, capMode: String): QuotePreviewResult {
    val extraItems = drafts.mapNotNull { d ->
        val amt = (d.amountText.trim().toDoubleOrNull() ?: 0.0) * 10000.0
        if (amt <= 0.0) return@mapNotNull null
        val cur = (if (rebateCap != null) rebateCap.currency else d.currency).uppercase()
        var target = d.mergeTarget.ifBlank { "auto" }
        if (target == "auto") target = quoteDefaultMergeTarget(l, basePositive, cur, rebateCap)
        if (!quoteAllowedTargets(l, basePositive, cur).contains(target)) target = "none"
        Triple(cur, amt, target)
    }
    val extraN = extraItems.size
    val extraMoney = extraItems.map { Money(currency = it.first, amount = it.second) }
    val main = l.mainMoney.map { it.copy() }.toMutableList()
    val base = basePositive.map { it.copy() }.toMutableList()
    val lines = mutableListOf<Pair<String, List<Money>>>()
    val absorbed = mutableListOf<Money>()
    val excess = mutableListOf<Money>()
    val baseMerged = mutableListOf<Money>()
    var mainMerged = false
    var mainExtraMerged = false
    var mainAbsorbed = false

    fun addAmount(group: MutableList<Money>, cur: String, amt: Double) {
        if (amt <= 0.0) return
        val idx = group.indexOfFirst { it.currency.equals(cur, true) }
        if (idx >= 0) group[idx] = group[idx].copy(amount = group[idx].amount + amt)
        else group.add(Money(currency = cur, amount = amt))
    }
    fun extraLabel(i: Int): String = "本次居间服务合同" + if (extraN > 1) " $i" else ""

    val totalExtra = extraItems.sumOf { it.second }
    val capExceeded = rebateCap != null && totalExtra > rebateCap.amount + 1e-9
    val allBuyer = capExceeded && capMode == "all_buyer"
    if (rebateCap != null) {
        if (allBuyer) {
            extraItems.forEachIndexed { idx, e ->
                addAmount(excess, e.first, e.second)
                lines.add(extraLabel(idx + 1) to listOf(Money(currency = e.first, amount = e.second)))
            }
        } else {
            var remaining = rebateCap.amount
            extraItems.forEachIndexed { idx, e ->
                val got = minOf(e.second, maxOf(0.0, remaining))
                remaining = maxOf(0.0, remaining - got)
                val over = maxOf(0.0, e.second - got)
                if (got > 0.0) {
                    addAmount(absorbed, e.first, got)
                    when (e.third) {
                        "main" -> { addAmount(main, e.first, got); mainMerged = true }
                        "original" -> { addAmount(base, e.first, got); addAmount(baseMerged, e.first, got) }
                        else -> lines.add((if (extraN == 1) "卖价可返 · 额外居间" else extraLabel(idx + 1)) to listOf(Money(currency = e.first, amount = got)))
                    }
                }
                if (over > 0.0) {
                    addAmount(excess, e.first, over)
                    lines.add((if (extraN == 1) "超出返点上限 · 买家返" else "超出返点上限 · 买家返 ${idx + 1}") to listOf(Money(currency = e.first, amount = over)))
                }
            }
        }
    } else if (l.rebateSide == "sell") {
        var mainTargets = 0
        extraItems.forEachIndexed { idx, e ->
            when (e.third) {
                "main" -> { addAmount(main, e.first, e.second); mainTargets++; mainExtraMerged = true }
                "original" -> { addAmount(base, e.first, e.second); addAmount(baseMerged, e.first, e.second) }
                else -> lines.add(extraLabel(idx + 1) to listOf(Money(currency = e.first, amount = e.second)))
            }
        }
        mainAbsorbed = basePositive.isEmpty() && extraN > 0 && mainTargets == extraN && lines.isEmpty()
    } else if (l.rebateSide == "buy") {
        var mainTargets = 0
        extraItems.forEachIndexed { idx, e ->
            when (e.third) {
                "main" -> { addAmount(main, e.first, e.second); mainTargets++; mainExtraMerged = true }
                "original" -> { addAmount(base, e.first, e.second); addAmount(baseMerged, e.first, e.second) }
                else -> lines.add(extraLabel(idx + 1) to listOf(Money(currency = e.first, amount = e.second)))
            }
        }
        mainAbsorbed = basePositive.isEmpty() && extraN > 0 && mainTargets == extraN && lines.isEmpty()
    }
    if (base.isNotEmpty()) {
        val label = when {
            l.rebateSide == "sell" && rebateCap == null -> "居间合同金额"
            else -> "原单居间合同"
        } + if (baseMerged.isNotEmpty()) "（已并入额外居间）" else ""
        lines.add(0, label to base)
    }
    val groups = mutableListOf<List<Money>>(main)
    lines.forEach { groups.add(it.second) }
    val totalMoney = sumMoneyParts(*groups.toTypedArray())
    return QuotePreviewResult(main.toList(), lines.toList(), extraMoney, absorbed.toList(), excess.toList(), totalMoney, allBuyer, capExceeded, mainMerged, mainExtraMerged, mainAbsorbed)
}

@Composable
private fun QuoteField(
    label: String, value: String, onChange: (String) -> Unit,
    placeholder: String = "", numeric: Boolean = false, modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(label, color = BmMuted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 1.dp, bottom = 4.dp))
        OutlinedTextField(
            value = value, onValueChange = onChange, modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = if (placeholder.isNotBlank()) ({ Text(placeholder, color = BmSubtle, fontSize = 12.5.sp) }) else null,
            textStyle = TextStyle(fontSize = 14.sp, color = BmText),
            keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
            shape = RoundedCornerShape(9.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = Color(0xFFDCE4DE),
                focusedContainerColor = Color(0xFFFCFDF7), unfocusedContainerColor = Color(0xFFFCFDFC), cursorColor = BmNavy,
            ),
        )
    }
}

@Composable
private fun QuoteChoicePill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier, shape = RoundedCornerShape(9.dp),
        color = if (selected) BmNavy else Color(0xFFF2F6F2),
        border = BorderStroke(1.dp, if (selected) BmNavy else Color(0xFFD9E3DA)),
    ) {
        Text(
            text, color = if (selected) Color.White else Color(0xFF536B7B),
            fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), maxLines = 1,
        )
    }
}

@Composable
private fun QuoteAction(
    text: String, iconName: String, modifier: Modifier = Modifier, primary: Boolean = false,
    fg: Color? = null, bg: Color? = null, border: Color? = null, onClick: () -> Unit,
) {
    val background = bg ?: if (primary) Color(0xFF12283B) else Color.White
    val foreground = fg ?: if (primary) Color(0xFFD3F36D) else Color(0xFF29475A)
    val stroke = border ?: if (primary) Color(0xFF12283B) else Color(0xFFCFDCD4)
    Surface(onClick = onClick, modifier = modifier.height(43.dp), shape = RoundedCornerShape(9.dp), color = background, border = BorderStroke(1.dp, stroke)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            BmIcon(iconName, size = 15.dp, tint = foreground)
            Spacer(Modifier.width(4.dp))
            Text(text, color = foreground, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun QuoteMenuItem(iconName: String, iconBg: Color, iconFg: Color, title: String, subtitle: String, danger: Boolean = false, onClick: () -> Unit) {
    Surface(onClick = onClick, color = if (danger) Color(0xFFFEFBF9) else BmCard, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(color = iconBg, shape = RoundedCornerShape(9.dp), modifier = Modifier.width(31.dp).height(31.dp)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { BmIcon(iconName, size = 17.dp, tint = iconFg) }
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = if (danger) Color(0xFFA34C42) else Color(0xFF1F3A4C), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = Color(0xFF708691), fontSize = 11.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun QuoteStatusBadge(q: ShareInfo, active: Boolean) {
    Surface(color = if (active) Color(0xFFE6F6CE) else Color(0xFFE5ECEF), shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, if (active) Color(0xFFC8E2A3) else Color(0xFFD2DCE0))) {
        Text(quoteStatusText(q), color = if (active) Color(0xFF456C12) else Color(0xFF5F7685), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuoteCard(
    vm: MainViewModel, l: Listing, q: ShareInfo, menuOpen: Boolean, onToggleMenu: () -> Unit,
    onUseConfig: (ShareInfo) -> Unit, onSettings: (ShareInfo) -> Unit, onRevoke: (ShareInfo) -> Unit,
    highlight: Boolean = false,
) {
    val ctx = LocalContext.current
    val active = quoteStatusText(q) == "有效"
    val extra = quoteExtraText(q)
    val quoteTotal = if (q.priceMode != "legacy" && q.pricingTotalMoney.isNotEmpty()) q.pricingTotalMoney else emptyList()
    val creator = q.sharerName.ifBlank { "未知账号" }
    val mine = q.createdById == vm.user?.id
    val role = vm.user?.role.orEmpty()
    val canManage = mine || role == "superadmin"
    val canRevoke = mine || role == "admin" || role == "superadmin"
    val creatorTime = q.createdAt.take(16)
    Surface(
        color = when { highlight -> Color(0xFFFCFFF7); active -> Color(0xFFFBFDF9); else -> Color(0xFFF0F4F2) },
        shape = RoundedCornerShape(15.dp),
        border = BorderStroke(if (highlight) 1.5.dp else 1.dp, when { highlight -> Color(0xFFA9CF72); active -> Color(0xFFBFD598); else -> Color(0xFFD7E1DA) }),
        shadowElevation = if (highlight) 3.dp else if (active) 2.dp else 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 11.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(q.buyerLabel.ifBlank { "未填写报价对象" }, color = Color(0xFF172D3D), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    if (highlight) {
                        Spacer(Modifier.width(5.dp))
                        Surface(color = Color(0xFFE9F7CE), shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, Color(0xFFB9DB86))) {
                            Text("新生成", color = Color(0xFF456B19), fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                        }
                    }
                }
                QuoteStatusBadge(q, active)
            }
            Text("${quoteModeLabel(q)} · 追溯码 ${q.traceCode}", color = Color(0xFF637B89), fontSize = 11.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 3.dp))
            if (quoteTotal.isNotEmpty()) {
                Text(
                    "对外总金额" + if (q.pricingUnit.isNotBlank()) "（每${q.pricingUnit}）" else "",
                    color = BmMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.height(2.dp))
                MoneyDisplay(
                    quoteTotal, fontSize = if (quoteTotal.size > 1) 20.sp else 22.sp,
                    color = if (active) Color(0xFF173246) else Color(0xFF3D586C), currencyColor = BmMuted,
                )
                if (q.formulaText.isNotBlank()) Text(
                    "金额构成：${q.formulaText}", color = BmMuted, fontSize = 11.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 3.dp),
                )
            } else {
                Text(q.formulaText.ifBlank { "—" }, color = if (active) Color(0xFF173246) else Color(0xFF3D586C), fontSize = if (active) 20.sp else 18.5.sp, lineHeight = 27.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp))
            }
            FlowRow(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("额外居间 $extra", color = Color(0xFF587381), fontSize = 12.5.sp, lineHeight = 19.sp)
                Text("附件预览/下载${if (q.allowDownload) "已开启" else "关闭"}", color = if (q.allowDownload) Color(0xFF8B5A4D) else Color(0xFF496C58), fontSize = 12.5.sp, lineHeight = 19.sp)
            }
            Text(q.expiresAt?.let { "到期 $it" } ?: "不自动过期", color = Color(0xFF738993), fontSize = 11.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 3.dp))
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(color = if (mine) Color(0xFFCDF56F) else Color(0xFFE1ECF6), shape = CircleShape, modifier = Modifier.width(21.dp).height(21.dp)) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(creator.take(1).uppercase(), color = if (mine) Color(0xFF112A3B) else Color(0xFF2F5873), fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Text("生成人", color = Color(0xFF587381), fontSize = 11.5.sp)
                Text(creator, color = Color(0xFF2D4B5D), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (mine) {
                    Surface(color = Color(0xFFEEF6E3), shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, Color(0xFFD6E6C3))) {
                        Text("我", color = Color(0xFF4A6D25), fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(creatorTime, color = Color(0xFF899C9E), fontSize = 10.sp, maxLines = 1)
            }
            Spacer(Modifier.height(9.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(if (active) Color(0xFFDDE7DD) else Color(0xFFD5E0D8)))
            Spacer(Modifier.height(10.dp))
            if (active) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuoteAction("复制链接", "share", Modifier.weight(1f), primary = true) {
                        if (copyToClipboard(ctx, vm.shareUrl(q))) vm.notify("客户 H5 链接已复制") else vm.notify("复制失败，请手动选择链接")
                    }
                    QuoteAction("预览 H5", "external", Modifier.weight(1f)) { vm.openQuoteH5(q) }
                    QuoteAction("下载 PDF", "download", Modifier.weight(1f)) { vm.downloadQuotePdf(l.id, q) }
                }
                Surface(onClick = onToggleMenu, color = Color.Transparent, modifier = Modifier.fillMaxWidth().height(38.dp)) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Text(if (menuOpen) "收起操作" else "更多操作", color = Color(0xFF536E80), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
                        BmIcon(if (menuOpen) "chevronUp" else "chevronDown", size = 14.dp, tint = Color(0xFF536E80))
                    }
                }
                if (menuOpen) {
                    Surface(color = BmCard, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, Color(0xFFD5E1D8)), shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                        Column {
                            QuoteMenuItem("plus", Color(0xFFEDF7DE), Color(0xFF50731C), "用此配置新建报价", "带入买家、额外居间与附件设置；按当前供需单价格生成新链接，旧报价不变") { onToggleMenu(); onUseConfig(q) }
                            if (canManage || canRevoke) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFEDF2ED)))
                            if (canManage) {
                                QuoteMenuItem("edit", Color(0xFFEDF3F7), Color(0xFF46657A), "报价设置", "买家备注、附件预览 / 下载、有效期") { onToggleMenu(); onSettings(q) }
                            }
                            if (canRevoke) {
                                if (canManage) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFE9E1DA)))
                                QuoteMenuItem("x", Color(0xFFFFF0ED), Color(0xFFB25044), "撤销报价", "H5 立即失效；已下载 PDF 无法收回，追溯记录保留", danger = true) { onToggleMenu(); onRevoke(q) }
                            }
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuoteAction("下载 PDF", "download", Modifier.weight(1f)) { vm.downloadQuotePdf(l.id, q) }
                    QuoteAction("用此配置新建报价", "plus", Modifier.weight(1.3f), fg = Color(0xFF405F16), bg = Color(0xFFF8FDF1), border = Color(0xFFC4DBA2)) { onUseConfig(q) }
                }
            }
        }
    }
}

@Composable
private fun QuotePager(vm: MainViewModel, lid: Int, state: QuoteListState, onPage: (Int) -> Unit) {
    if (state.total <= 0) return
    val start = (state.page - 1) * state.pageSize + 1
    val end = minOf(state.total, state.page * state.pageSize)
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("第 $start–$end 条 / 共 ${state.total} 条", color = BmMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        QuoteSmallButton("上一页", enabled = state.page > 1) { onPage((state.page - 1).coerceAtLeast(1)) }
        Text("${state.page} / ${state.pages}", color = BmText, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        QuoteSmallButton("下一页", enabled = state.page < state.pages) { onPage((state.page + 1).coerceAtMost(state.pages)) }
    }
}

@Composable
private fun QuoteSmallButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(8.dp), color = BmCard, border = BorderStroke(1.dp, BmLineStrong), modifier = modifier.height(37.dp)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(37.dp), contentAlignment = Alignment.Center) {
            Text(text, color = if (enabled) BmText else BmSubtle, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun QuoteModuleHeader(vm: MainViewModel, state: QuoteListState, title: String = "分享与客户报价") {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(title, color = BmText, fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        Text("一人一价 · 一客一链", color = BmMuted, fontSize = 11.5.sp, modifier = Modifier.padding(top = 4.dp))
    }
    Text("每份报价独立保存买家备注、额外居间与价格快照；H5 / PDF 带生成人姓名与追溯码水印，不带手机号。", color = BmMuted, fontSize = 12.5.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 7.dp))
}

@Composable
private fun QuotePanelStat(label: String, count: Int, emphasized: Boolean, modifier: Modifier = Modifier) {
    Surface(
        color = if (emphasized) Color(0xFF152E2F) else Color(0xFF0F263A),
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, if (emphasized) Color(0xFF6B9254) else Color(0xFF29465D)),
        modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 8.dp)) {
            Text(label, color = Color(0xFF9EB7C9), fontSize = 10.8.sp, lineHeight = 15.sp, maxLines = 1)
            Text("$count", color = if (emphasized) Color(0xFFD5F482) else Color(0xFFE8F1F6), fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShareScreen(vm: MainViewModel, id: Int) {
    val ctx = LocalContext.current
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var managerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        if (vm.detail?.id != id && !vm.detailLoading) vm.loadDetail(id)
        vm.startQuotePanel(id)
    }
    val l = vm.detail?.takeIf { it.id == id }
    if (l == null) {
        if (vm.detailError != null) ErrorView(vm.detailError ?: "加载失败") { vm.loadDetail(id) }
        else LoadingView("正在加载分享与报价…")
        return
    }
    val basePositive = quoteBaseComm(l)
    val baseCurs = basePositive.map { it.currency }.distinct()
    val rebateCap = if (l.direction == "sell") l.mainRebateCap() else null
    val allowedCurrencies = if (rebateCap != null) listOf(rebateCap.currency) else (baseCurs + listOf("USDT", "USD", "HKD", "CNY")).distinct()
    var buyer by remember(l.id) { mutableStateOf("") }
    val extraRows = remember(l.id, rebateCap?.currency) { mutableStateListOf(QuoteExtraDraft(currency = rebateCap?.currency ?: baseCurs.firstOrNull() ?: "USDT")) }
    var capMode by remember(l.id) { mutableStateOf("split") }
    var allowDownload by remember(l.id) { mutableStateOf(false) }
    var expiresDays by remember(l.id) { mutableStateOf(7) }
    LaunchedEffect(vm.quoteManagerOpenSignal) {
        if (vm.quoteManagerOpenSignal > 0) {
            managerOpen = true
            vm.consumeQuoteManagerOpenSignal()
        }
    }

    val useConfig: (ShareInfo) -> Unit = { q ->
        buyer = q.buyerLabel
        extraRows.clear()
        q.extraCommissionMoney.filter { it.amount > 0.0 }.forEach { m ->
            extraRows.add(QuoteExtraDraft(
                currency = rebateCap?.currency ?: m.currency,
                amountText = compactNumber(m.amount / 10000.0),
                mergeTarget = m.mergeTarget.ifBlank { "auto" },
            ))
        }
        if (extraRows.isEmpty()) extraRows.add(QuoteExtraDraft(currency = rebateCap?.currency ?: baseCurs.firstOrNull() ?: "USDT"))
        capMode = if (q.pricingCapOverMode == "all_buyer") "all_buyer" else "split"
        allowDownload = q.allowDownload
        vm.notify("已带入原报价配置，可在下方表单修改后生成新报价")
    }

    BackHandler(enabled = managerOpen) { managerOpen = false; vm.clearQuoteNotice() }
    if (managerOpen) {
        QuoteManagerScreen(vm, l, onClose = { managerOpen = false; vm.clearQuoteNotice() }, onUseConfig = useConfig)
        return
    }

    val extraTotal = extraRows.sumOf { (it.amountText.trim().toDoubleOrNull() ?: 0.0) * 10000.0 }
    val capExceeded = rebateCap != null && extraTotal > rebateCap.amount + 1e-9
    val effectiveCapMode = if (capExceeded && capMode == "all_buyer") "all_buyer" else "split"
    val preview = buildQuotePreview(l, basePositive, rebateCap, extraRows, effectiveCapMode)
    val previewMainMoney = preview.mainMoney
    val previewLines = preview.lines
    val previewExpression = (listOf(moneyText(previewMainMoney)) + previewLines.map { moneyText(it.second) }).filter { it != "—" }.joinToString(" + ")
    val st = vm.quotePanel

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            PanelCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DirectionBadge(l.direction)
                    Spacer(Modifier.width(6.dp))
                    Text(l.code, color = BmMuted, fontSize = 11.5.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    Spacer(Modifier.weight(1f))
                    BmPill("${st.counts.active} 份有效", Color(0xFFE5F7C6), BmGreenText)
                }
                Text(l.displayTitle(), style = MaterialTheme.typography.titleLarge, color = BmText, modifier = Modifier.padding(top = 7.dp))
                Text("${l.quantityText()} · ${moneyText(l.mainMoney)} · ${l.locationText()}", color = BmMuted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 3.dp))
            }

            PanelCard(background = BmNavy, border = BmNavy) {
                QuoteModuleHeader(vm, st)
                Spacer(Modifier.height(12.dp))
                val creator = vm.user?.displayName.orEmpty().ifBlank { "当前账号" }
                Surface(color = Color(0xFF122A3E), shape = RoundedCornerShape(11.dp), border = BorderStroke(1.dp, Color(0xFF2B4A61)), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Surface(color = BmLime, shape = CircleShape, modifier = Modifier.width(34.dp).height(34.dp)) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(creator.take(1).uppercase(), color = Color(0xFF112A3B), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text("当前生成人", color = Color(0xFF96AFC1), fontSize = 10.5.sp, lineHeight = 14.sp)
                            Text(creator, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        Surface(color = Color(0x1ACDF56F), shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, Color(0x38CDF56F))) {
                            Text("生成后自动署名", color = Color(0xFFD0E6A0), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    QuotePanelStat("有效报价", st.counts.active, true, Modifier.weight(1f))
                    QuotePanelStat("全部报价", st.counts.all, false, Modifier.weight(1f))
                    QuotePanelStat("已撤销", st.counts.revoked, false, Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                PrimaryButton(
                    "＋ 生成客户报价",
                    onClick = {
                        scope.launch { scroll.animateScrollTo(scroll.maxValue) }
                        vm.notify("请在下方填写买家备注与额外居间")
                    },
                    modifier = Modifier.fillMaxWidth(), height = 50.dp, horizontalPadding = 12.dp,
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Surface(color = Color(0xFF122B40), shape = RoundedCornerShape(5.dp), border = BorderStroke(1.dp, Color(0xFF456274))) {
                        Text("生成后自动打开", color = Color(0xFFD7EBAA), fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                    }
                    Text("进入「客户报价管理」，新报价置顶并标注生成人，可直接复制链接或下载 PDF。", color = Color(0xFFB9CFD8), fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Surface(
                    onClick = { vm.clearQuoteNotice(); managerOpen = true },
                    color = Color(0xFFF4FBFE), shape = RoundedCornerShape(11.dp),
                    border = BorderStroke(1.dp, Color(0xFFD7E7EE)),
                    shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth().height(49.dp),
                ) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("打开完整报价管理", color = Color(0xFF112B3E), fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        Spacer(Modifier.width(6.dp))
                        Surface(color = Color(0xFFE4F7BD), shape = RoundedCornerShape(5.dp), border = BorderStroke(1.dp, Color(0xFFBFE18A))) {
                            Text("全部 ${st.counts.all} 条", color = Color(0xFF325317), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        Text("→", color = Color(0xFF112B3E), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("全部报价、搜索买家 / 追溯码 / 生成人、状态筛选、排序、分页、撤销与下载都在完整管理页完成。", color = Color(0xFF9EB5C6), fontSize = 11.5.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }

            PanelCard {
                Text("生成新客户报价", color = BmText, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                Text("内部操作区 · 默认不带附件操作", color = BmMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                Spacer(Modifier.height(9.dp))
                if (l.rebateSide != "buy" && l.rebateSide != "sell") {
                    Surface(color = Color(0xFFFFF3DE), shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, Color(0xFFE8C57B)), modifier = Modifier.fillMaxWidth()) {
                        Text("当前供需单的居间费承担方是「${rebateLabel(l.rebateSide)}」。请先在编辑页确认买返或卖返，才能生成客户报价。", color = Color(0xFF75490B), fontSize = 12.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(11.dp))
                    }
                } else {
                    Text(
                        if (l.direction == "buy") "目标采购价 ${moneyText(l.mainMoney)} · ${rebateLabel(l.rebateSide)}"
                        else if (rebateCap != null) "主合同 ${moneyText(l.mainMoney)} · 卖价可返上限 ${moneyText(listOf(rebateCap))}/${l.quantityUnit.ifBlank { "套" }} · ${rebateLabel(l.rebateSide)}"
                        else "主合同 ${moneyText(l.mainMoney)} · 原单居间 ${if (l.commissionMoney.isEmpty()) "无" else moneyText(l.commissionMoney)} · ${rebateLabel(l.rebateSide)}",
                        color = BmMuted, fontSize = 12.5.sp, lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(9.dp))
                    QuoteField("报价对象 / 买家备注（仅内部可见）", buyer, { buyer = it.take(80) }, placeholder = "如：客户A · 张总")
                    Spacer(Modifier.height(8.dp))
                    Text("额外居间（可多份，最多 20 份）", color = BmMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("每份独立填写金额并选择去向；只有同币种可合并，不做折算。", color = BmSubtle, fontSize = 11.5.sp, lineHeight = 18.sp)
                    Spacer(Modifier.height(6.dp))
                    extraRows.forEachIndexed { idx, row ->
                        Surface(color = Color(0xFFFBFDF9), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0xFFDCE7DC)), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("第${idx + 1}份额外居间", color = Color(0xFF405768), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.weight(1f))
                                    Text("删除", color = BmRed, fontSize = 12.sp, modifier = Modifier.clickable { extraRows.removeAt(idx) })
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    allowedCurrencies.forEach { c -> QuoteChoicePill(c, row.currency == c) { extraRows[idx] = row.copy(currency = c, mergeTarget = "auto") } }
                                }
                                QuoteField(
                                    if (rebateCap != null) "金额（万/${l.quantityUnit.ifBlank { "套" }} · ${row.currency.uppercase()}）" else "金额（万 · ${row.currency.uppercase()}）",
                                    row.amountText, { extraRows[idx] = row.copy(amountText = it.take(18)) }, placeholder = "如 5；留空或 0 表示不增加", numeric = true,
                                )
                                if (capExceeded && capMode == "all_buyer") {
                                    Text("全部买家返：本份由买方承担，不并入主合同或原单居间。", color = Color(0xFF806C4C), fontSize = 11.5.sp, lineHeight = 18.sp)
                                } else {
                                    val targets = quoteAllowedTargets(l, basePositive, row.currency)
                                    val defaultTarget = quoteDefaultMergeTarget(l, basePositive, row.currency, rebateCap)
                                    val chosenTarget = if (row.mergeTarget != "auto" && targets.contains(row.mergeTarget)) row.mergeTarget else defaultTarget
                                    Text("本份去向（仅同币种可合并）", color = BmMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        targets.forEach { target -> QuoteChoicePill(quoteTargetLabel(target), chosenTarget == target) { extraRows[idx] = row.copy(mergeTarget = target) } }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (extraRows.size < 20) {
                        SecondaryButton("＋ 添加一份居间", onClick = {
                            val c = rebateCap?.currency ?: extraRows.lastOrNull()?.currency ?: baseCurs.firstOrNull() ?: "USDT"
                            extraRows.add(QuoteExtraDraft(currency = c))
                        }, height = 38.dp, horizontalPadding = 10.dp)
                    }
                    if (capExceeded) {
                        Spacer(Modifier.height(7.dp))
                        Surface(color = Color(0xFFFFF8E8), shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, Color(0xFFE8CF9B)), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("本次额外居间已超过卖价可返上限，请选择处理方式", color = Color(0xFF70460F), fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 18.sp)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    QuoteChoicePill("按上限分摊", capMode != "all_buyer") { capMode = "split" }
                                    QuoteChoicePill("全部买家返", capMode == "all_buyer") { capMode = "all_buyer" }
                                }
                                Text(if (capMode == "all_buyer") "本次添加的全部额外居间由买家承担，不能并入主合同或原单居间。" else "上限内按每份去向处理（卖方承担），超出部分买家返。", color = Color(0xFF806C4C), fontSize = 11.5.sp, lineHeight = 18.sp)
                            }
                        }
                    }
                    if (rebateCap != null) {
                        Text(
                            "卖价可返上限 ${moneyText(listOf(rebateCap))}/${l.quantityUnit.ifBlank { "套" }}：按每${l.quantityUnit.ifBlank { "套" }}合计所有额外居间，超过上限时请选择按上限分摊或全部买家返；不同币种不折算。",
                            color = BmSubtle, fontSize = 11.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 5.dp),
                        )
                    } else if (l.rebateSide == "sell") {
                        Text("卖返：每份额外居间可选独立列示、并入主合同或并入原单居间；仅同币种可合并，不做折算。客户看到合并后的金额。", color = BmSubtle, fontSize = 11.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 5.dp))
                    } else {
                        Text("买返：每份额外居间可选独立列示、并入主合同（仅同币种）或并入原单居间（仅原单有同币种居间）。", color = BmSubtle, fontSize = 11.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                    Spacer(Modifier.height(9.dp))
                    Surface(color = Color(0xFFF7FBF1), shape = RoundedCornerShape(11.dp), border = BorderStroke(1.dp, Color(0xFFD5E3C8)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("客户将看到的对外总金额", color = Color(0xFF4B6637), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            Text("对外总金额：${moneyText(preview.totalMoney)}", color = Color(0xFF294256), fontSize = 14.sp, fontWeight = FontWeight.Bold, lineHeight = 21.sp)
                            if (previewLines.isNotEmpty()) {
                                Text("金额构成 ${previewLines.size} 项", color = Color(0xFF4B6637), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                previewLines.forEach { (label, money) ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(label, color = Color(0xFF405768), fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                                        Text(moneyText(money), color = Color(0xFF1F3A4C), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            when {
                                rebateCap != null -> {
                                    val unit = l.quantityUnit.ifBlank { "套" }
                                    val capText = moneyText(listOf(rebateCap))
                                    Text(
                                        when {
                                            preview.extraMoney.isEmpty() -> "本单卖价可返上限 $capText/$unit；本次未填额外居间，按原主合同金额生成。"
                                            preview.allBuyer -> "本次额外居间 ${moneyText(preview.extraMoney)}/$unit 已选择全部买家返，全部由买家承担，不并入主合同或原单居间。"
                                            preview.excessMoney.isNotEmpty() -> "本次额外居间 ${moneyText(preview.extraMoney)}/$unit 超过上限：上限内 ${moneyText(preview.absorbedMoney)}/$unit 按每份去向处理（卖方承担），超出 ${moneyText(preview.excessMoney)}/$unit 由买家承担（买家返）。"
                                            else -> "本次额外居间 ${moneyText(preview.extraMoney)}/$unit 在上限内，按每份所选去向处理（卖方承担），无买家返。"
                                        },
                                        color = Color(0xFF806C4C), fontSize = 12.sp, lineHeight = 18.sp,
                                    )
                                }
                                extraTotal <= 0.0 -> Text("本次没有填写额外居间，将按原单金额生成。", color = Color(0xFF7D8F84), fontSize = 12.sp)
                                l.rebateSide == "buy" -> Text("买返：多份额外居间按每份所选去向处理（独立/并入主合同/并入原单居间），仅同币种可合并，总金额不变、不折算。", color = Color(0xFF4F6E86), fontSize = 12.sp, lineHeight = 18.sp)
                                else -> Text("卖返：每份额外居间按所选去向处理；仅同币种可合并，客户看到合并后的金额。", color = Color(0xFF806C4C), fontSize = 12.sp, lineHeight = 18.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(9.dp))
                    QuoteSwitchRow("允许访客预览 / 下载附件", "默认关闭；开启后客户 H5 才能预览、下载附件，PDF 也会显示下载入口", allowDownload) { allowDownload = it }
                    Spacer(Modifier.height(7.dp))
                    Text("链接有效期", color = BmMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 5.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(7 to "7 天", 1 to "1 天", 30 to "30 天", 0 to "不自动过期").forEach { (days, label) -> QuoteChoicePill(label, expiresDays == days) { expiresDays = days } }
                    }
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton(
                        "生成客户 H5 + PDF",
                        onClick = {
                            val badIdx = extraRows.indexOfFirst { row ->
                                if (row.amountText.isBlank()) false
                                else {
                                    val n = row.amountText.toDoubleOrNull()
                                    n == null || n < 0.0
                                }
                            }
                            val smallIdx = extraRows.indexOfFirst { row ->
                                val n = row.amountText.toDoubleOrNull()
                                row.amountText.isNotBlank() && n != null && n >= 0.0 && n * 10000.0 > 0.0 && n * 10000.0 < 0.01
                            }
                            when {
                                badIdx >= 0 -> vm.notify("第${badIdx + 1}份额外居间金额格式不正确")
                                smallIdx >= 0 -> vm.notify("第${smallIdx + 1}份额外居间金额过小")
                                else -> {
                                    val payloadExtras = extraRows.mapNotNull { row ->
                                        val amt = (row.amountText.trim().toDoubleOrNull() ?: 0.0) * 10000.0
                                        if (amt <= 0.0) null else {
                                            val cur = (rebateCap?.currency ?: row.currency).uppercase()
                                            var target = row.mergeTarget.ifBlank { "auto" }
                                            if (target == "auto") target = quoteDefaultMergeTarget(l, basePositive, cur, rebateCap)
                                            if (!quoteAllowedTargets(l, basePositive, cur).contains(target)) target = "none"
                                            if (capExceeded && capMode == "all_buyer") target = "none"
                                            Money(currency = cur, amount = amt, mergeTarget = target)
                                        }
                                    }
                                    val capPayload = if (capExceeded && capMode == "all_buyer") "all_buyer" else "split"
                                    vm.createQuote(l.id, buyer, payloadExtras, capPayload, allowDownload, expiresDays)
                                }
                            }
                        },
                        loading = vm.busyAction == "quote_create", modifier = Modifier.fillMaxWidth(), height = 46.dp,
                    )
                    Text("每份报价保存独立价格快照；改价请用“用此配置新建报价”，旧链接不会串价。", color = BmSubtle, fontSize = 11.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }

            val legacy = l.share
            if (legacy != null) {
                PanelCard {
                    Text("历史分享链接", color = BmText, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    Text("升级前通用链接 · 旧设置保留；不参与新报价台账。", color = BmMuted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(8.dp))
                    Surface(color = Color(0xFF102638), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(vm.shareUrl(legacy), color = Color(0xFFCEDEEA), fontSize = 11.5.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 2, modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        SecondaryButton("复制历史链接", onClick = { if (copyToClipboard(ctx, vm.shareUrl(legacy))) vm.notify("历史链接已复制") }, height = 38.dp, horizontalPadding = 10.dp)
                        if (legacy.active) SecondaryButton("打开历史 H5 ↗", onClick = { vm.openH5(l.id) }, height = 38.dp, horizontalPadding = 10.dp)
                        if (legacy.active) SecondaryButton("撤销历史链接", onClick = { vm.setShareRevoked(l.id, true) }, tint = BmRed, height = 38.dp, horizontalPadding = 10.dp)
                    }
                }
            }
            Text("GPU Computing Server-BidMart · 客户 H5 / PDF 由云端服务提供", color = BmSubtle, fontSize = 11.5.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 5.dp))
        }
        if (st.loading || vm.busyAction == "quote_create" || vm.busyAction == "quote_update") {
            LinearProgressIndicator(color = BmLime, trackColor = BmNavy2, modifier = Modifier.fillMaxWidth().height(3.dp).align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun QuoteFilterTab(text: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(9.dp), color = if (selected) Color(0xFFD0F47A) else Color(0xFF0F263A), border = BorderStroke(1.dp, if (selected) Color(0xFFD0F47A) else Color(0xFF29475E)), modifier = Modifier.height(36.dp)) {
        Row(Modifier.padding(horizontal = 11.dp).height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = if (selected) Color(0xFF122838) else Color(0xFFA9C0CF), fontSize = 12.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
            Spacer(Modifier.width(4.dp))
            Text("$count", color = if (selected) Color(0xFF122838) else Color(0xFFA9C0CF), fontSize = 12.sp)
        }
    }
}

@Composable
private fun QuoteDarkSmallButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(8.dp), color = Color(0xFF10283A), border = BorderStroke(1.dp, Color(0xFF36546A)), modifier = Modifier.height(37.dp)) {
        Box(Modifier.padding(horizontal = 11.dp).height(37.dp), contentAlignment = Alignment.Center) {
            Text(text, color = if (enabled) Color(0xFFD1E1EB) else Color(0xFF6D8596), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun QuoteSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = Color(0xFF3F5668), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp)
            Text(subtitle, color = BmMuted, fontSize = 11.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF93BC50), uncheckedThumbColor = Color.White, uncheckedTrackColor = Color(0xFFD3DED5)))
    }
}

@Composable
private fun QuoteManagerStat(label: String, count: Int, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(11.dp), color = if (selected) Color(0xFFF5FBE9) else Color(0xFFFAFCF9), border = BorderStroke(1.dp, if (selected) Color(0xFFA9CB78) else Color(0xFFDCE7DE))) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
            Text(label, color = Color(0xFF738892), fontSize = 12.sp)
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 3.dp)) {
                Text("$count", color = Color(0xFF203B4D), fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 29.sp)
                Spacer(Modifier.width(4.dp))
                Text("条", color = Color(0xFF80939D), fontSize = 12.sp, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
    }
}

@Composable
private fun QuoteQuickFilter(text: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(9.dp), color = if (selected) BmNavy else Color(0xFFF7FAF6), border = BorderStroke(1.dp, if (selected) BmNavy else Color(0xFFD5E0D7)), modifier = Modifier.height(36.dp)) {
        Row(Modifier.padding(horizontal = 11.dp).height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = if (selected) Color(0xFFD3F36D) else Color(0xFF587367), fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Text("$count", color = if (selected) Color(0xFFD3F36D) else Color(0xFF587367), fontSize = 11.sp, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuoteManagerScreen(
    vm: MainViewModel, l: Listing, onClose: () -> Unit, onUseConfig: (ShareInfo) -> Unit,
) {
    LaunchedEffect(l.id) { vm.startQuoteManager(l.id) }
    val st = vm.quoteManager
    var searchText by remember(l.id) { mutableStateOf(st.query) }
    var sort by remember { mutableStateOf(st.sort) }
    var menuOpenId by remember { mutableStateOf<Int?>(null) }
    var settingsTarget by remember { mutableStateOf<ShareInfo?>(null) }
    var revokeTarget by remember { mutableStateOf<ShareInfo?>(null) }
    LaunchedEffect(st.query) { if (st.query != searchText.trim()) searchText = st.query }
    LaunchedEffect(searchText) {
        delay(280)
        if (searchText.trim().take(80) != st.query) vm.setQuoteManager(l.id, query = searchText.trim().take(80))
    }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("客户报价管理", color = BmText, fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold)
                    Text("${l.code} · ${l.displayTitle()} · 当前账号 ${vm.user?.displayName.orEmpty()} · 每份报价均标注生成人", color = BmMuted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
                }
                SecondaryButton("返回供需详情", onClick = onClose, height = 38.dp, horizontalPadding = 10.dp)
            }
            vm.quoteNotice?.let { notice ->
                Surface(color = Color(0xFFF2FAE6), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, Color(0xFFC5DF99)), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
                        Surface(color = Color(0xFF9DCC58), shape = CircleShape, modifier = Modifier.width(24.dp).height(24.dp)) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("✓", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold) }
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("客户报价已生成 · 已自动打开完整管理", color = Color(0xFF2A471A), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Text("生成人 ${notice.creator} · 买家 ${notice.buyer}；新报价已置顶并高亮，可立即复制链接、预览或下载 PDF。", color = Color(0xFF60804D), fontSize = 10.8.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        IconButton(onClick = { vm.clearQuoteNotice() }, modifier = Modifier.width(28.dp).height(28.dp)) { Text("×", color = Color(0xFF86A071), fontSize = 16.sp) }
                    }
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                QuoteQuickFilter("全部", st.counts.all, st.status == "all") { vm.setQuoteManager(l.id, status = "all") }
                QuoteQuickFilter("有效", st.counts.active, st.status == "active") { vm.setQuoteManager(l.id, status = "active") }
                QuoteQuickFilter("已撤销", st.counts.revoked, st.status == "revoked") { vm.setQuoteManager(l.id, status = "revoked") }
                QuoteQuickFilter("已过期", st.counts.expired, st.status == "expired") { vm.setQuoteManager(l.id, status = "expired") }
            }
            OutlinedTextField(
                value = searchText, onValueChange = { if (it.length <= 80) searchText = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("搜索买家备注 / 追溯码 / 生成人", color = BmSubtle, fontSize = 13.sp) },
                leadingIcon = { BmIcon("search", size = 17.dp, tint = Color(0xFF6F8795)) },
                trailingIcon = if (searchText.isNotEmpty()) {
                    { IconButton(onClick = { searchText = "" }) { BmIcon("x", size = 17.dp, tint = BmMuted) } }
                } else null,
                textStyle = TextStyle(fontSize = 14.sp, color = BmText),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = Color(0xFFD5E0D7),
                    focusedContainerColor = Color(0xFFFBFDFB), unfocusedContainerColor = Color(0xFFFBFDFB), cursorColor = BmNavy,
                ),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("排序", color = BmMuted, fontSize = 12.5.sp)
                QuoteChoicePill("最新创建", sort == "newest") { sort = "newest"; vm.setQuoteManager(l.id, sort = "newest") }
                QuoteChoicePill("最早创建", sort == "oldest") { sort = "oldest"; vm.setQuoteManager(l.id, sort = "oldest") }
                Spacer(Modifier.weight(1f))
                PrimaryButton("＋ 生成客户报价", onClick = { onClose(); vm.notify("请在下方表单填写新客户报价") }, height = 40.dp, horizontalPadding = 10.dp)
            }
            if (st.loading) LinearProgressIndicator(color = Color(0xFF9FC65A), trackColor = Color(0xFFE8EEEA), modifier = Modifier.fillMaxWidth().height(2.dp))
            if (st.items.isEmpty()) {
                Surface(color = BmCard, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, BmLine), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(if (st.query.isNotBlank()) "没有匹配的客户报价" else "暂无客户报价", color = BmText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("可清空搜索、切换状态筛选，或返回供需详情重新生成。", color = BmMuted, fontSize = 12.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    st.items.forEach { q ->
                        QuoteCard(vm, l, q, menuOpenId == q.id, onToggleMenu = { menuOpenId = if (menuOpenId == q.id) null else q.id }, onUseConfig = { menuOpenId = null; onUseConfig(it) }, onSettings = { menuOpenId = null; settingsTarget = it }, onRevoke = { menuOpenId = null; revokeTarget = it }, highlight = vm.quoteNotice?.id == q.id)
                    }
                }
            }
            PanelCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val start = if (st.total > 0) (st.page - 1) * st.pageSize + 1 else 0
                    val end = minOf(st.total, st.page * st.pageSize)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("共 ${st.total} 条 · 当前第 $start–$end 条", color = BmMuted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        Text("每页最多 5 条", color = Color(0xFF809590), fontSize = 11.sp, maxLines = 1)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuoteSmallButton("上一页", enabled = st.page > 1, modifier = Modifier.weight(1f)) { vm.setQuoteManager(l.id, page = (st.page - 1).coerceAtLeast(1)) }
                        Text("${st.page} / ${st.pages}", color = BmText, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.width(56.dp))
                        QuoteSmallButton("下一页", enabled = st.page < st.pages, modifier = Modifier.weight(1f)) { vm.setQuoteManager(l.id, page = (st.page + 1).coerceAtMost(st.pages)) }
                    }
                }
            }
        }
    }
    revokeTarget?.let { q -> QuoteRevokeDialog(vm, l, q) { revokeTarget = null } }
    settingsTarget?.let { q -> QuoteSettingsDialog(vm, l, q) { settingsTarget = null } }
}

@Composable
private fun QuoteRevokeDialog(vm: MainViewModel, l: Listing, q: ShareInfo, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = BmCard,
        title = { Text("撤销这份客户报价？", fontSize = 18.sp) },
        text = { Text("${q.buyerLabel.ifBlank { "未填写报价对象" }} · ${q.formulaText}\n\n撤销后 H5 链接和二维码立即失效且不能恢复；已下载的 PDF 无法远程收回。需要重新发送时，用“用此配置新建报价”。", color = BmMuted, fontSize = 13.sp, lineHeight = 21.sp) },
        confirmButton = { TextButton(onClick = { onDismiss(); vm.updateQuote(l.id, q.id, revoked = true) }) { Text("确认撤销", color = BmRed) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuoteSettingsDialog(vm: MainViewModel, l: Listing, q: ShareInfo, onDismiss: () -> Unit) {
    var buyer by remember(q.id) { mutableStateOf(q.buyerLabel) }
    var allow by remember(q.id) { mutableStateOf(q.allowDownload) }
    var expiryChoice by remember(q.id) { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = BmCard,
        title = { Text("报价设置", fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Surface(color = Color(0xFFF7FBF2), shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, Color(0xFFD8E4D2)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text(q.formulaText.ifBlank { "—" }, color = Color(0xFF3F5A46), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("价格、额外居间与合同拆分已锁定；改价请用“用此配置新建报价”。", color = Color(0xFF7A8D80), fontSize = 11.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                }
                Spacer(Modifier.height(9.dp))
                OutlinedTextField(
                    value = buyer, onValueChange = { buyer = it.take(80) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("报价对象 / 买家备注（仅内部可见）", fontSize = 12.sp) }, textStyle = TextStyle(fontSize = 14.sp, color = BmText),
                    shape = RoundedCornerShape(9.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = BmLineStrong, focusedContainerColor = Color.White, unfocusedContainerColor = Color.White, cursorColor = BmNavy),
                )
                Spacer(Modifier.height(6.dp))
                QuoteSwitchRow("允许访客预览 / 下载附件", "默认关闭；开启后当前报价的 H5 才显示预览、下载入口", allow) { allow = it }
                Text("重新设置有效期", color = BmMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 5.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    QuoteChoicePill("保持当前", expiryChoice == null) { expiryChoice = null }
                    QuoteChoicePill("7 天", expiryChoice == 7) { expiryChoice = 7 }
                    QuoteChoicePill("30 天", expiryChoice == 30) { expiryChoice = 30 }
                    QuoteChoicePill("1 天", expiryChoice == 1) { expiryChoice = 1 }
                    QuoteChoicePill("不自动过期", expiryChoice == 0) { expiryChoice = 0 }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); vm.updateQuote(l.id, q.id, allowDownload = allow, expiresDays = expiryChoice, buyerLabel = buyer) }) { Text("保存设置", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
