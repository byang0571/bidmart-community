package com.byang.bidmart

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MatchesScreen(vm: MainViewModel) {
    LaunchedEffect(Unit) { if (!vm.matchesLoaded && !vm.matchesLoading) vm.loadMatches() }
    Column(Modifier.fillMaxSize()) {
        if (vm.matchesLoading && vm.matches.isNotEmpty()) LinearProgressIndicator(color = BmLime, trackColor = BmNavy2, modifier = Modifier.fillMaxWidth().height(3.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            item("intro") {
                ScreenIntro("智能匹配", "采购需求 ↔ 出售供给的候选匹配，按匹配度排序；匹配只是建议，需要人工确认。")
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BmPill("AI 匹配", Color(0xFFE6F3BF), Color(0xFF4A6A11))
                    Spacer(Modifier.width(7.dp))
                    Text("共 ${vm.matches.size} 组候选 · 高匹配 ${vm.dashboard.matchesHigh} 组", color = BmMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    SecondaryButton("⟳ 重新计算", onClick = { vm.loadMatches() }, enabled = !vm.matchesLoading)
                }
                Spacer(Modifier.height(7.dp))
    Notice("规则：同型号（30）＋ 数量区间交集（25）＋ 价格同币种及上限可行性（最多 18）＋ 居间费承担方一致（10）＋ 交易地（5）＋ 共同交易强制条件（5）。跨币种不自动比价，会提示人工确认。")
                Spacer(Modifier.height(4.dp))
            }
            when {
                vm.matches.isEmpty() && vm.matchesLoading -> item("loading") { LoadingView("正在计算候选匹配…", Modifier.fillMaxWidth().height(240.dp)) }
                vm.matches.isEmpty() && vm.matchesError != null -> item("error") { ErrorView(vm.matchesError ?: "加载失败") { vm.loadMatches() } }
                vm.matches.isEmpty() -> item("empty") { EmptyView("暂未发现候选匹配", "录入更多采购 / 出售供需后，系统会自动计算候选。", actionText = "去智能录入") { vm.openNewIntake() } }
                else -> items(vm.matches, key = { it.key }) { m -> MatchCard(m) { id -> vm.openDetail(id) } }
            }
            item("foot") {
                Text("匹配度仅供业务参考，不构成交易建议；资料、价格、主体与资金请自行核验。", color = BmSubtle, fontSize = 9.5.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 7.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchCard(m: MatchItem, onOpen: (Int) -> Unit) {
    Surface(color = BmCard, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BmLine), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Surface(color = Color(0xFFF5FAE7), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0xFFDCE9BF)), modifier = Modifier.width(54.dp)) {
                Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${m.score}", color = Color(0xFF517A08), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 29.sp)
                    Text("匹配度", color = Color(0xFF86A05C), fontSize = 8.5.sp)
                }
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                MatchListingBlock(m.supply, "出售供给", onOpen)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                BmIcon("arrowDown", tint = Color(0xFF86A05C), size = 16.dp)
                    Spacer(Modifier.width(4.dp))
                    Text("对应采购需求", color = BmSubtle, fontSize = 9.5.sp)
                    Spacer(Modifier.width(5.dp))
                    HorizontalDivider(color = BmLine, modifier = Modifier.weight(1f))
                }
                MatchListingBlock(m.demand, "采购需求", onOpen)
                if (m.reasons.isNotEmpty() || m.watchouts.isNotEmpty()) {
                    Spacer(Modifier.height(5.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        m.reasons.forEach { r -> ReasonChip(r, false) }
                        m.watchouts.forEach { r -> ReasonChip(r, true) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchListingBlock(l: Listing, text: String, onOpen: (Int) -> Unit) {
    Surface(onClick = { onOpen(l.id) }, color = Color.Transparent, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DirectionBadge(l.direction)
                Spacer(Modifier.width(5.dp))
                Text(l.code, color = BmMuted, fontSize = 10.sp)
                Spacer(Modifier.weight(1f))
                Text("查看 →", color = BmMuted, fontSize = 10.sp)
            }
            Text("${l.displayTitle()} · ${l.quantityText()}", color = Color(0xFF263D50), fontSize = 13.sp, fontWeight = FontWeight.Bold, lineHeight = 18.sp, modifier = Modifier.padding(top = 3.dp))
        val sched = l.tradeDateSummary()
        Text("${moneyText(l.mainMoney)} · ${l.locationText()}${if (sched.isNotBlank()) " · $sched" else ""}", color = BmMuted, fontSize = 10.5.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 1.dp))
        }
    }
}

@Composable
private fun ReasonChip(text: String, warning: Boolean) {
    Surface(color = if (warning) BmAmberBg else Color(0xFFF0F7E0), shape = RoundedCornerShape(5.dp)) {
        Text(text, color = if (warning) BmAmber else Color(0xFF506C27), fontSize = 9.5.sp, lineHeight = 14.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
    }
}
