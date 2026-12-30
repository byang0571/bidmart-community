package com.byang.bidmart

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ListingsScreen(vm: MainViewModel) {
    var showFilters by remember { mutableStateOf(false) }
    var searchText by remember(vm.filters.q) { mutableStateOf(vm.filters.q) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (!vm.listingsLoaded && !vm.listingsLoading) vm.refreshListings() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 25.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("intro") {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text("供需盘", style = androidx.compose.material3.MaterialTheme.typography.headlineMedium, color = BmText)
                        Text(
                            "采购与出售统一管理，型号、币种、交易地与流程都结构化。原生端与 Web 共用同一份云端数据。",
                            color = BmMuted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    SecondaryButton("⇩ 导出 CSV", onClick = { vm.exportCsv() }, modifier = Modifier.weight(1f), horizontalPadding = 7.dp)
                    DarkButton("✦ 智能录入", onClick = { vm.openNewIntake() }, modifier = Modifier.weight(1f), horizontalPadding = 7.dp)
                    SecondaryButton("⟳ 刷新", onClick = { vm.refreshListings() }, modifier = Modifier.weight(1f), horizontalPadding = 7.dp)
                }
            }
            item("stats") { StatsGrid(vm) }
            item("search") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = searchText, onValueChange = { searchText = it },
                        modifier = Modifier.weight(1f), singleLine = true,
                        placeholder = { Text("搜索编号、型号、公司、联系人…", fontSize = 12.sp, color = BmSubtle, maxLines = 1) },
                        leadingIcon = { BmIcon("search", contentDescription = null, tint = BmSubtle, size = 20.dp) },
                        trailingIcon = {
                            if (searchText.isNotEmpty()) IconButton(onClick = { searchText = ""; vm.applyFilters(vm.filters.copy(q = "")) }) {
                                BmIcon("x", contentDescription = "清除搜索", tint = BmSubtle, size = 18.dp)
                            }
                        },
                        shape = RoundedCornerShape(11.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, color = BmText),
                        colors = searchColors(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            focus.clearFocus(); keyboard?.hide()
                            vm.applyFilters(vm.filters.copy(q = searchText.trim()))
                        }),
                    )
                    Spacer(Modifier.width(7.dp))
                    SecondaryButton("搜索", onClick = {
                        focus.clearFocus(); keyboard?.hide()
                        vm.applyFilters(vm.filters.copy(q = searchText.trim()))
                    }, height = 56.dp)
                }
            }
            item("quickfilters") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoicePill("全部 ${vm.facets.all}", vm.filters.direction.isEmpty()) { vm.applyFilters(vm.filters.copy(direction = "")) }
                    ChoicePill("出售 ${vm.facets.sell}", vm.filters.direction == "sell") { vm.applyFilters(vm.filters.copy(direction = "sell")) }
                    ChoicePill("采购 ${vm.facets.buy}", vm.filters.direction == "buy") { vm.applyFilters(vm.filters.copy(direction = "buy")) }
                    ChoicePill(if (vm.filters.activeCount > 0) "筛选 · ${vm.filters.activeCount}" else "筛选", false) { showFilters = true }
                    if (vm.filters.activeCount > 0 || vm.filters.q.isNotBlank()) {
                        ChoicePill("清空", false) { searchText = ""; vm.resetFilters() }
                    }
                }
            }
            item("ai") {
                Surface(
                    onClick = { vm.goRoot(AppRoute.Matches) },
                    shape = RoundedCornerShape(11.dp), color = Color(0xFFF2FAD8), border = BorderStroke(1.dp, Color(0xFFDCE9BF)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(horizontal = 11.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        BmPill("AI 匹配", Color(0xFFE6F3BF), Color(0xFF4A6A11))
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "候选 ${vm.dashboard.pendingMatches} 组 · 高匹配 ${vm.dashboard.matchesHigh} 组",
                            color = Color(0xFF43611B), fontSize = 11.5.sp, modifier = Modifier.weight(1f), maxLines = 2,
                        )
                        Text("查看 →", color = Color(0xFF4A6A11), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            item("section") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Text("当前盘面", style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = BmText)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "共 ${if (vm.listingsLoaded) vm.listings.size else vm.facets.all} 条 · " +
                            when (vm.filters.sort) { "new" -> "最新更新"; "model" -> "按型号"; "match" -> "匹配最多"; else -> "智能推荐" },
                        color = BmMuted, fontSize = 11.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    if (vm.listingsLoading) androidx.compose.material3.CircularProgressIndicator(Modifier.size(15.dp), color = BmNavy, strokeWidth = 2.dp)
                }
            }
            when {
                vm.listings.isEmpty() && vm.listingsLoading -> item("loading") { LoadingView("正在加载供需盘…", Modifier.fillMaxWidth().height(240.dp)) }
                vm.listings.isEmpty() && vm.listingsError != null -> item("error") { ErrorView(vm.listingsError ?: "加载失败") { vm.refreshListings() } }
                vm.listings.isEmpty() -> item("empty") { EmptyView("没有符合条件的供需单", "试试减少筛选条件，或新录入一条。", actionText = "清空筛选") { searchText = ""; vm.resetFilters() } }
                else -> items(vm.listings, key = { it.id }) { listing -> ListingCard(listing) { vm.openDetail(listing.id) } }
            }
            item("foot") {
                Text("GPU Computing Server-BidMart · Community Edition · Developer Byang", color = BmSubtle, fontSize = 9.5.sp, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        if (vm.listingsLoading && vm.listings.isNotEmpty()) {
            LinearProgressIndicator(color = BmLime, trackColor = BmNavy2, modifier = Modifier.fillMaxWidth().height(3.dp).align(Alignment.TopCenter))
        }
    }
    if (showFilters) FiltersSheet(vm, onDismiss = { showFilters = false })
}

@Composable
private fun searchColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Color(0xFF9FC65A), unfocusedBorderColor = BmLine, focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
    cursorColor = BmNavy, focusedTextColor = BmText, unfocusedTextColor = BmText,
)

@Composable
private fun StatsGrid(vm: MainViewModel) {
    val d = vm.dashboard
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(Modifier.weight(1f).fillMaxHeight(), "今日新增", "${d.todayNew} 条", "待确认 ${d.pendingReview} 条")
            StatCard(
                Modifier.weight(1f).fillMaxHeight(), "有效供需", "${vm.facets.all} 条",
                "出售 ${vm.facets.sell} · 采购 ${vm.facets.buy}",
            )
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(Modifier.weight(1f).fillMaxHeight(), "待匹配", "${d.pendingMatches} 组", "高匹配（≥85 分）${d.matchesHigh} 组")
        }
    }
}

@Composable
private fun StatCard(modifier: Modifier, title: String, value: String, sub: String) {
    Surface(
        modifier = modifier, shape = RoundedCornerShape(13.dp),
        color = Color.White, border = BorderStroke(1.dp, BmLine),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
            Text(title, color = BmMuted, fontSize = 10.5.sp)
            Spacer(Modifier.height(2.dp))
            Text(value, color = BmText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 28.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(sub, color = BmSubtle, fontSize = 9.5.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListingCard(l: Listing, onClick: () -> Unit) {
    val featured = l.isFeatured
    Surface(
        onClick = onClick, shape = RoundedCornerShape(16.dp),
        color = if (featured) Color(0xFFFFFDF7) else BmCard,
        border = BorderStroke(1.dp, if (featured) Color(0xFFDCBD76) else if (l.matchCount > 0) Color(0xFFCFE3A6) else BmLine),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 15.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DirectionBadge(l.direction)
                Text(l.code, color = Color(0xFF7D8C9A), fontSize = 10.6.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                StatusBadge(l.status)
                Spacer(Modifier.weight(1f))
                if (featured) CardFeaturedBadge()
            }
            Spacer(Modifier.height(11.dp))
            Text(l.displayTitle(), color = Color(0xFF132636), fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 27.sp, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(7.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (l.direction == "sell") SupplyBadge(l, includeCycle = false)
                Text(l.gpuModel.ifBlank { "待确认型号" } + if (l.spec.isNotBlank() && l.spec != l.gpuModel) " ${l.spec}" else "", color = Color(0xFF405569), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp)
                if (l.cxVersion.isNotBlank()) BmPill(
                    l.cxLabel(),
                    if (l.cxVersion == "N/A") Color(0xFFF0F4F4) else Color(0xFFF4FAE8),
                    if (l.cxVersion == "N/A") Color(0xFF5E6F7E) else Color(0xFF4A671C),
                )
                l.goodsTags.forEach { g -> BmPill(g, Color(0xFFE8F7E6), Color(0xFF286336)) }
            }
            if (l.isFuturesSupply() && l.supplyCycleText().isNotBlank()) {
                Spacer(Modifier.height(7.dp))
                Surface(
                    color = Color(0xFFFFF9EB), shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, Color(0xFFECD39D)), modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(Color(0xFFD99A2D)))
                        Row(Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.Top) {
                            Text("供货周期", color = Color(0xFF8D5E17), fontSize = 11.2.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(7.dp))
                            Text(l.supplyCycleText(), color = Color(0xFF785019), fontSize = 11.2.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(l.quantityText() + if (l.gpuCategory.isNotBlank()) "　·　${l.gpuCategory}" else "", color = BmMuted, fontSize = 11.5.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(11.dp))
            val metaParts = ArrayList<String>()
            val cardTotal = if (l.direction == "sell") l.totalMoney().ifEmpty { l.mainMoney } else l.mainMoney
            val totalLabel = if (l.direction == "sell") {
                "对外总金额" + if (l.priceBasis == "unit") "（每${l.quantityUnit.ifBlank { "台" }}）" else ""
            } else "目标采购价"
            if (l.direction != "sell" && l.mainMoney.size > 1) metaParts.add("组合付款")
            when (l.priceBasis) {
                "total" -> metaParts.add("总价")
                "unit" -> metaParts.add(if (l.isModule() || l.quantityUnit == "套") "单套价" else "单台价")
            }
            if (l.direction == "sell") {
                val totalParts = ArrayList<String>()
                if (l.mainMoney.isNotEmpty()) totalParts.add("主合同 ${moneyText(l.mainMoney)}")
                val commission = l.commissionMoney.filter { it.amount != 0.0 }
                if (commission.isNotEmpty()) totalParts.add("原单居间 ${moneyText(commission)}")
                if (totalParts.isNotEmpty()) metaParts.add(totalParts.joinToString(" + "))
            }
            val rebateCap = l.mainRebateCap()
            if (l.direction == "sell" && rebateCap != null) metaParts.add("卖价可返上限 ${moneyText(listOf(rebateCap))}/${l.quantityUnit.ifBlank { "套" }}")
            if (l.capMoney.isNotEmpty()) metaParts.add("上限 ${moneyText(l.capMoney)}")
            val priceMeta = metaParts.joinToString("　·　").ifBlank { "报价口径${priceBasisLabel(l.priceBasis)}" }
            Surface(
                color = if (featured) Color(0xFFFFFCF4) else Color(0xFFF7FAF5),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (featured) Color(0xFFEBDFBE) else Color(0xFFE1EADF)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(totalLabel, color = Color(0xFF7A8D99), fontSize = 10.2.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(2.dp))
                        MoneyDisplay(cardTotal, fontSize = if (cardTotal.size > 1) 23.sp else 27.sp, color = BmText, currencyColor = BmMuted)
                        Text(priceMeta, color = Color(0xFF788B99), fontSize = 10.2.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (l.rebateSide == "buy" || l.rebateSide == "sell" || l.rebateSide == "none") {
                        Spacer(Modifier.width(8.dp))
                        CardRebateFlag(l.rebateSide)
                    }
                }
            }
            Spacer(Modifier.height(11.dp))
            val dateText = l.tradeDateSummary().ifBlank { "待确认" }
            val splitLabel = if (l.direction == "buy") "握手单" else if (l.isModule()) "形态" else "可拆"
            val splitText = if (l.isModule()) l.productForm else if (l.direction == "buy") {
                when {
                    !l.canSplit -> "不同意"
                    l.splitMin != null -> "同意 ${formatNumber(l.splitMin)} ${l.quantityUnit.ifBlank { "台" }}"
                    else -> "同意·待填"
                }
            } else if (l.canSplit) {
                if (l.splitMin != null) "${formatNumber(l.splitMin)} ${l.quantityUnit.ifBlank { "台" }}起" else "可拆"
            } else "不可拆"
            Surface(
                color = Color(0xFFF8FAF7), shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, Color(0xFFE7EEE6)), modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    CardFact("交易地", l.locationText(), Modifier.weight(1.3f))
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0xFFE7EEE6)))
                    CardFact("可交易", dateText, Modifier.weight(1.05f))
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0xFFE7EEE6)))
                    CardFact(splitLabel, splitText, Modifier.weight(.72f))
                }
            }
            val showNotes = l.direction == "sell" && l.saleNotes.isNotEmpty()
            val showFlow = l.flowSteps.isNotEmpty()
            if (showNotes || showFlow) {
                Spacer(Modifier.height(9.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showNotes) Text("卖方备注 ${l.saleNotes.size} 条", color = Color(0xFF9A6B24), fontSize = 10.7.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                    if (showNotes && showFlow) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.size(3.dp).clip(CircleShape).background(Color(0xFFBAC5CB)))
                        Spacer(Modifier.width(8.dp))
                    }
                    if (showFlow) Text("交易流程 ${l.flowSteps.size} 步", color = Color(0xFF476D87), fontSize = 10.7.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = Color(0xFFEDF1ED))
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(Color(0xFF88A654)))
                Spacer(Modifier.width(5.dp))
                Text(l.creatorName(), color = Color(0xFF7E8D9A), fontSize = 10.sp, lineHeight = 14.sp, modifier = Modifier.weight(1f))
                if (l.matchCount > 0) {
                    BmPill("匹配 ${l.matchCount} 条", Color(0xFFE4F6C4), Color(0xFF456C08))
                    Spacer(Modifier.width(6.dp))
                }
                if (l.updatedAt.isNotBlank()) Text(shortTime(l.updatedAt), color = Color(0xFF8D9BA7), fontSize = 9.5.sp)
            }
        }
    }
}

@Composable
private fun CardFeaturedBadge() {
    Surface(color = BmNavy, shape = RoundedCornerShape(8.dp)) {
        Text(
            "★ 重点推荐", color = Color(0xFFDFF692), fontSize = 11.sp, lineHeight = 15.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun CardFact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
        Text(label, color = Color(0xFF8A9AA7), fontSize = 9.1.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(2.dp))
        Text(value, color = Color(0xFF334C61), fontSize = 11.35.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/*
 * Legacy tag row retained nowhere on the card: location/date/split now live in
 * the aligned CardFact grid above; rebate moved into the price panel; featured
 * moved to the fixed top-right slot; creator/time stay in the footer.
 */

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FiltersSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var f by remember { mutableStateOf(vm.filters) }
    val activeModels = (vm.models.filter { it.active }.map { it.name } + f.models.toList()).distinct()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = BmCard, dragHandle = { androidx.compose.material3.BottomSheetDefaults.DragHandle(color = BmLineStrong) }) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("筛选与排序", style = androidx.compose.material3.MaterialTheme.typography.titleLarge, color = BmText)
                Spacer(Modifier.weight(1f))
                Text("已选 ${f.activeCount} 项", color = BmMuted, fontSize = 11.sp)
            }
            Spacer(Modifier.height(10.dp))
            FilterGroup("方向") {
                ChoicePill("全部", f.direction.isEmpty()) { f = f.copy(direction = "") }
                ChoicePill("出售", f.direction == "sell") { f = f.copy(direction = "sell") }
                ChoicePill("采购", f.direction == "buy") { f = f.copy(direction = "buy") }
            }
            FilterGroup("GPU 型号（可多选）") {
                activeModels.forEach { name ->
                    ChoicePill(name, name in f.models) { f = f.copy(models = toggleValue(f.models, name)) }
                }
                TextButton(onClick = { onDismiss(); vm.goRoot(AppRoute.Models) }) { Text("＋ 管理型号库", fontSize = 11.sp) }
            }
            FilterGroup("结算币种（可多选）") {
                listOf("CNY", "HKD", "USD", "USDT").forEach { cur ->
                    ChoicePill(cur, cur in f.currencies) { f = f.copy(currencies = toggleValue(f.currencies, cur)) }
                }
                ChoicePill("组合付款", f.comboOnly) { f = f.copy(comboOnly = !f.comboOnly) }
            }
            FilterGroup("交易地") {
                ChoicePill("不限", f.location.isBlank()) { f = f.copy(location = "") }
                ChoicePill("国内", f.location == "domestic") { f = f.copy(location = "domestic") }
                ChoicePill("海外", f.location == "overseas") { f = f.copy(location = "overseas") }
            }
            FilterGroup("居间费承担方") {
                ChoicePill("不限", f.rebate.isBlank()) { f = f.copy(rebate = "") }
                ChoicePill("买返", f.rebate == "buy") { f = f.copy(rebate = "buy") }
                ChoicePill("卖返", f.rebate == "sell") { f = f.copy(rebate = "sell") }
            }
            FilterGroup("状态") {
                ChoicePill("不限", f.status.isBlank()) { f = f.copy(status = "") }
                listOf("pending", "active", "matching", "locked").forEach { st ->
                    ChoicePill(statusLabel(st), f.status == st) { f = f.copy(status = if (f.status == st) "" else st) }
                }
            }
            FilterGroup("排序") {
                listOf("smart" to "智能推荐", "new" to "最新更新", "match" to "匹配最多", "model" to "按型号").forEach { (k, label) ->
                    ChoicePill(label, f.sort == k) { f = f.copy(sort = k) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton("重置全部", onClick = { f = ListingFilters() })
                Spacer(Modifier.weight(1f))
                DarkButton("应用筛选", onClick = { onDismiss(); vm.applyFilters(f) })
            }
            Spacer(Modifier.height(5.dp))
            Text("币种与交易地相互独立；跨币种不自动比价。", color = BmSubtle, fontSize = 10.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroup(title: String, content: @Composable () -> Unit) {
    Text(title, color = BmMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}
private fun <T> toggleValue(set: Set<T>, value: T): Set<T> = if (value in set) set - value else set + value
