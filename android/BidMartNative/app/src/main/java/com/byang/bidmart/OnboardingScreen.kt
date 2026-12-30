package com.byang.bidmart

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val GuideOlive = Color(0xFF747C56)
private val GuideBubble = Color(0xFFD9E3C0)
private val GuideTicket = Color(0xFFFFFAF1)
private val GuideRule = Color(0xFFD7D0BE)

@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val done = { vm.completeOnboarding() }
    BackHandler(onBack = done)
    QuietPaperBackdrop(R.drawable.guide_paper) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 25.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "BidMart", color = Color(0xFF333327), fontFamily = QpSerif,
                    fontSize = 15.6.sp, lineHeight = 22.sp, fontWeight = FontWeight.Black, letterSpacing = .18.sp,
                )
                Text(
                    "●  录入引导   01 / 01", color = QpMuted, fontSize = 7.6.sp, lineHeight = 11.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = .42.sp, fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "FROM MESSAGE TO LEDGER", color = QpOlive, fontSize = 8.3.sp, lineHeight = 9.5.sp,
                fontWeight = FontWeight.SemiBold, letterSpacing = .8.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "从一条微信消息，\n到一张供需单。", color = QpInk, fontFamily = QpSerif,
                fontSize = 32.sp, lineHeight = 34.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "识别字段、标出歧义，\n人工确认之后，才真正入库。", color = QpInkSoft,
                fontSize = 12.3.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal, letterSpacing = .1.sp,
            )
            Spacer(Modifier.height(33.dp))
            Box(
                Modifier.padding(start = 8.dp, end = 32.dp).fillMaxWidth()
                    .graphicsLayer { rotationZ = -1.0f }
                    .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomEnd = 14.dp, bottomStart = 4.dp))
                    .background(GuideBubble).padding(start = 13.dp, end = 13.dp, top = 9.dp, bottom = 11.dp),
            ) {
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("微信原文", color = Color(0xFF627A53), fontSize = 8.7.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("09:41", color = Color(0xFF627A53), fontSize = 8.7.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
                    }
                    Text(
                        "【出售3】超微 4T 32台\n可拆16台 2370+30=2400万\n买返 今天可以交易",
                        color = Color(0xFF24342A), fontSize = 13.8.sp, lineHeight = 20.4.sp,
                        fontWeight = FontWeight.Medium, letterSpacing = .1.sp,
                    )
                }
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(1.dp).height(4.dp).background(GuideOlive.copy(alpha = .7f)))
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(GuideOlive)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        "智能识别 · 只生成草稿", color = Color(0xFFF6F0DF), fontSize = 8.4.sp, lineHeight = 10.sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = .45.sp,
                    )
                }
                Text("∨", color = GuideOlive, fontSize = 10.sp, lineHeight = 10.sp)
            }
            Spacer(Modifier.height(1.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)).background(GuideTicket)
                    .border(.75.dp, Color(0xFF2E2F24), RoundedCornerShape(2.dp))
                    .padding(start = 15.dp, end = 15.dp, top = 11.dp, bottom = 11.5.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("供需单 · 草稿", color = Color(0xFF586149), fontSize = 8.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = .2.sp)
                    Text("未入库 · 待人工确认", color = Color(0xFFA54D2B), fontSize = 8.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = .2.sp)
                }
                Spacer(Modifier.height(1.5.dp))
                HorizontalDivider(color = Color(0xFFA8AD8F), thickness = .55.dp)
                Spacer(Modifier.height(.6.dp))
                Text(
                    "超微 B300 4T", color = Color(0xFF1C1F16), fontSize = 21.sp, lineHeight = 25.4.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.45).sp,
                )
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = GuideRule, thickness = .65.dp)
                Spacer(Modifier.height(5.8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.5.dp)) {
                        GuideFact("品牌", "超微")
                        GuideFact("数量", "32 台")
                        GuideFact("主合同", "CNY 2370万")
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.5.dp)) {
                        GuideFact("规格", "4T")
                        GuideFact("可拆", "最低 16 台")
                        GuideFact("原单居间合同", "CNY 30万")
                    }
                }
                Spacer(Modifier.height(7.dp))
                HorizontalDivider(color = GuideRule, thickness = .65.dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "金额与交易强制条件未自动补全 · 交易地与报价口径仍需你确认", color = Color(0xFF9B522F),
                    fontSize = 9.8.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, letterSpacing = .1.sp,
                )
            }
            Spacer(Modifier.height(26.5.dp))
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(color = Color(0xFF929879), thickness = .55.dp)
                Row(Modifier.fillMaxWidth()) {
                    GuideValue("原文永久保留", "随时可以回看核对", Modifier.weight(1f), first = true)
                    GuideValue("歧义明确标出", "不替你做决定", Modifier.weight(1f))
                    GuideValue("确认前不入库", "系统只负责识别与建议", Modifier.weight(1f))
                }
                HorizontalDivider(color = Color(0xFF929879), thickness = .55.dp)
            }
            Spacer(Modifier.height(29.5.dp))
            Text(
                "先看清，再确认。", color = Color(0xFF484D37), fontFamily = QpSerif,
                fontSize = 16.7.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .7.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = done, shape = RectangleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = QpButton, contentColor = QpButtonText),
                contentPadding = PaddingValues(0.dp), modifier = Modifier.fillMaxWidth().height(43.5.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("开始使用", color = QpButtonText, fontFamily = QpSerif, fontSize = 15.8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.08.sp)
                    Text("→", color = QpArrow, fontSize = 19.sp, fontWeight = FontWeight.Light)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("之后可在「录入」重新查看引导", color = QpFooter, fontSize = 9.1.sp, lineHeight = 13.sp)
                Text("BidMart v${BuildConfig.VERSION_NAME}", color = QpFooter, fontSize = 9.1.sp, lineHeight = 13.sp)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun GuideFact(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color(0xFF7E806D), fontSize = 8.3.sp, lineHeight = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(41.dp))
        Text(value, color = Color(0xFF282B20), fontSize = 10.3.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun GuideValue(title: String, subtitle: String, modifier: Modifier = Modifier, first: Boolean = false) {
    Column(modifier.padding(start = if (first) 1.dp else 9.dp, top = 6.9.dp, bottom = 7.2.dp, end = 3.dp)) {
        Text(title, color = Color(0xFF2E3225), fontSize = 10.7.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = .1.sp)
        Spacer(Modifier.height(1.dp))
        Text(subtitle, color = Color(0xFF777864), fontSize = 8.5.sp, lineHeight = 13.sp, letterSpacing = .05.sp)
    }
}
