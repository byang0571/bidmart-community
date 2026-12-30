package com.byang.bidmart

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun BmPill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Surface(color = bg, shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Text(
            text, color = fg, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.5.dp),
        )
    }
}

@Composable
fun DirectionBadge(direction: String) {
    if (direction == "sell") BmPill("出售", BmOrangeBg, BmOrange) else BmPill("采购", BmTealBg, BmTeal)
}
@Composable
fun SupplyBadge(l: Listing, detail: Boolean = false, includeCycle: Boolean = true) {
    if (l.direction != "sell") return
    val futures = l.isFuturesSupply()
    val bg = if (futures) Color(0xFFFFF3DA) else Color(0xFFECF7EE)
    val fg = if (futures) Color(0xFF8A520A) else Color(0xFF22643D)
    val border = if (futures) Color(0xFFE8C57B) else Color(0xFFB7DDBB)
    val dot = if (futures) Color(0xFFD98B1C) else Color(0xFF35A85B)
    Surface(color = bg, shape = RoundedCornerShape(7.dp), border = BorderStroke(1.dp, border)) {
        Row(
            modifier = Modifier.padding(horizontal = if (detail) 9.dp else 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("●", color = dot, fontSize = 7.sp, lineHeight = 9.sp)
            Spacer(Modifier.width(4.dp))
            Text(l.supplyTypeLabel(), color = fg, fontSize = if (detail) 11.sp else 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            val cycle = l.supplyCycleText()
            if (futures && cycle.isNotBlank() && includeCycle) {
                Spacer(Modifier.width(6.dp))
                Box(Modifier.width(1.dp).height(11.dp).background(Color(0x338A520A)))
                Spacer(Modifier.width(6.dp))
                Text(cycle, color = fg, fontSize = if (detail) 10.5.sp else 10.sp, lineHeight = if (detail) 16.sp else 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
@Composable
fun StatusBadge(status: String) {
    val (bg, fg) = statusBadgeColors(status)
    BmPill(statusLabel(status), bg, fg)
}

fun statusBadgeColors(status: String): Pair<Color, Color> =
    when (status) {
        "active" -> BmLimeSoft to BmGreenText
        "pending" -> BmAmberBg to BmAmber
        "matching" -> BmBlueBg to BmBlue
        "locked" -> BmAmberBg to BmAmber
        else -> Color(0xFFEDF1F4) to BmMuted
    }
@Composable
fun RebateBadge(side: String) {
    if (side == "pending" || side.isBlank()) return
    val (bg, fg) = when (side) {
        "buy" -> BmBlueBg to BmBlue
        "sell" -> BmAmberBg to BmAmber
        else -> Color(0xFFEDF1F4) to BmMuted
    }
    BmPill(rebateLabel(side), bg, fg)
}

@Composable
fun CardRebateFlag(side: String, modifier: Modifier = Modifier.width(78.dp).height(48.dp)) {
    if (side.isBlank() || side == "pending") return
    val bg: Color
    val fg: Color
    val border: Color
    when (side) {
        "buy" -> { bg = Color(0xFFE3F2FF); fg = Color(0xFF0B579B); border = Color(0xFF8BBEEA) }
        "sell" -> { bg = Color(0xFFFFE9BD); fg = Color(0xFF844700); border = Color(0xFFE2AD52) }
        else -> { bg = Color(0xFFEDF2F5); fg = Color(0xFF506779); border = Color(0xFFC8D8E2) }
    }
    Surface(color = bg, shape = RoundedCornerShape(11.dp), border = BorderStroke(1.5.dp, border), modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(rebateLabel(side), color = fg, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold)
            if (side == "buy" || side == "sell") {
                Text(if (side == "buy") "买方承担" else "卖方承担", color = fg, fontSize = 9.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
@Composable
fun SoftTag(text: String, lime: Boolean = false) {
    Surface(
        color = if (lime) BmLimeSoft else Color(0xFFFAFCFB),
        shape = RoundedCornerShape(5.dp),
        border = BorderStroke(1.dp, if (lime) Color(0xFFDBEAB2) else BmLine),
    ) {
        Text(
            text, color = if (lime) Color(0xFF456512) else BmMuted, fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp), lineHeight = 15.sp,
        )
    }
}

@Composable
fun ChoicePill(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier, shape = RoundedCornerShape(8.dp),
        color = if (selected) BmNavy else Color(0xFFF1F5F1),
        border = BorderStroke(1.dp, if (selected) BmNavy else Color.Transparent),
    ) {
        Text(
            text, color = if (selected) Color.White else Color(0xFF586A7B),
            fontSize = 11.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp), maxLines = 1,
        )
    }
}

@Composable
fun PanelCard(
    modifier: Modifier = Modifier, background: Color = BmCard, border: Color = BmLine,
    padding: Dp = 15.dp, content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(), color = background, shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, border), shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

@Composable
fun PanelHeading(title: String, meta: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = BmText)
        if (meta != null) {
            Spacer(Modifier.width(7.dp))
            Text(meta, style = MaterialTheme.typography.labelSmall, color = BmSubtle, modifier = Modifier.weight(1f))
        } else Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun BmDivider(color: Color = BmLine) { Box(Modifier.fillMaxWidth().height(1.dp).background(color)) }

@Composable
fun LoadingView(text: String = "加载中…", modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(30.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = BmNavy, strokeWidth = 3.dp)
            Spacer(Modifier.height(12.dp))
            Text(text, color = BmMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun EmptyView(title: String, desc: String = "", modifier: Modifier = Modifier, actionText: String? = null, onAction: (() -> Unit)? = null) {
    Surface(
        modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = Color(0xFFFBFCFA),
        border = BorderStroke(1.dp, BmLineStrong),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color(0xFF33485B), textAlign = TextAlign.Center)
            if (desc.isNotBlank()) { Spacer(Modifier.height(5.dp)); Text(desc, style = MaterialTheme.typography.bodySmall, color = BmMuted, textAlign = TextAlign.Center) }
            if (actionText != null && onAction != null) {
                Spacer(Modifier.height(12.dp))
                SecondaryButton(actionText, onClick = onAction)
            }
        }
    }
}

@Composable
fun ErrorView(message: String, onRetry: (() -> Unit)? = null) {
    EmptyView("暂时无法加载", message, actionText = if (onRetry != null) "重试" else null, onAction = onRetry)
}

@Composable
fun Notice(text: String, warning: Boolean = false, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(9.dp),
        color = if (warning) Color(0xFFFFFAF0) else Color(0xFFF2FAD8),
        border = BorderStroke(1.dp, if (warning) Color(0xFFECD7A4) else Color(0xFFDCE9BF)),
    ) {
        Text(
            text, color = if (warning) Color(0xFF7E620E) else Color(0xFF43611B),
            fontSize = 11.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
        )
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, height: Dp = 48.dp, horizontalPadding: Dp = 14.dp) {
    Button(
        onClick = onClick, enabled = enabled && !loading, modifier = modifier.height(height),
        colors = ButtonDefaults.buttonColors(containerColor = BmLime, contentColor = Color(0xFF1D3206), disabledContainerColor = BmLime.copy(alpha = 0.45f), disabledContentColor = Color(0xFF1D3206).copy(alpha = 0.6f)),
        shape = RoundedCornerShape(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = horizontalPadding, vertical = 11.dp),
    ) {
        if (loading) { CircularProgressIndicator(Modifier.width(16.dp).height(16.dp), color = BmNavy, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
        BmGlyphText(text, color = androidx.compose.material3.LocalContentColor.current, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}
@Composable
fun DarkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, height: Dp = 48.dp, horizontalPadding: Dp = 14.dp) {
    Button(
        onClick = onClick, enabled = enabled && !loading, modifier = modifier.height(height),
        colors = ButtonDefaults.buttonColors(containerColor = BmNavy, contentColor = BmLime, disabledContainerColor = BmNavy.copy(alpha = 0.45f), disabledContentColor = BmLime.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = horizontalPadding, vertical = 11.dp),
    ) {
        if (loading) { CircularProgressIndicator(Modifier.width(16.dp).height(16.dp), color = BmLime, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
        BmGlyphText(text, color = androidx.compose.material3.LocalContentColor.current, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = BmText, height: Dp = 48.dp, horizontalPadding: Dp = 11.dp) {
    Surface(
        onClick = onClick, enabled = enabled, modifier = modifier.height(height), shape = RoundedCornerShape(10.dp),
        color = BmCard, border = BorderStroke(1.dp, BmLineStrong),
    ) {
        Box(Modifier.height(height).padding(horizontal = horizontalPadding), contentAlignment = Alignment.Center) {
            BmGlyphText(text, color = tint, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
        }
    }
}
@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
        BmGlyphText(text, color = Color(0xFF4A6A11), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoneyDisplay(
    parts: List<Money>, fontSize: TextUnit = 25.sp, color: Color = BmText,
    currencyColor: Color = BmMuted, modifier: Modifier = Modifier, emptyText: String = "待确认",
) {
    if (parts.isEmpty()) {
        Text(emptyText, color = currencyColor, fontSize = (fontSize.value * 0.68f).sp, fontWeight = FontWeight.Medium, modifier = modifier)
        return
    }
    FlowRow(
        modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        parts.forEachIndexed { index, m ->
            // Wrap a leading "+" together with the amount that follows it. Before
            // this, a narrow card could wrap after the plus leaving "USD 150万 +"
            // on the first line and "USDT 20万" on the second, with no symmetry.
            Row(verticalAlignment = Alignment.Bottom) {
                if (index > 0) Text(
                    "+", color = BmSubtle, fontSize = (fontSize.value * 0.62f).sp,
                    fontWeight = FontWeight.Normal, modifier = Modifier.padding(end = 6.dp, bottom = 2.dp),
                )
                Text(m.currency, color = if (m.currency == "USDT" && color == BmText) BmTeal else currencyColor, fontSize = (fontSize.value * 0.43f).coerceAtLeast(10f).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 3.dp, bottom = 2.dp))
                val (num, unit) = formatAmountParts(m.amount)
                Text(num, color = color, fontSize = fontSize, fontWeight = FontWeight.ExtraBold, lineHeight = fontSize * 1.12f)
                if (unit.isNotBlank()) Text(unit, color = if (color == Color.White) Color(0xFFBECCD8) else BmMuted, fontSize = (fontSize.value * 0.46f).coerceAtLeast(11f).sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 1.dp, bottom = 2.dp))
            }
        }
    }
}

@Composable
fun InfoCell(label: String, value: String, pending: Boolean = false, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(vertical = 4.dp)) {
        Text(label, color = BmSubtle, fontSize = 10.5.sp)
        Spacer(Modifier.height(1.dp))
        Text(
            value, color = if (pending) BmAmber else Color(0xFF324759), fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold, lineHeight = 18.sp,
        )
    }
}

@Composable
fun FormSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = BmText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) Text(subtitle, color = BmSubtle, fontSize = 10.sp, lineHeight = 15.sp)
        }
        Switch(
            checked = checked, onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF7FA03A), uncheckedThumbColor = Color.White, uncheckedTrackColor = Color(0xFFCBD5CF), uncheckedBorderColor = Color.Transparent),
        )
    }
}

fun copyToClipboard(context: Context, text: String): Boolean {
    return try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("BidMart", text))
        true
    } catch (_: Exception) { false }
}

@Composable
fun ScreenIntro(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = BmText)
        Spacer(Modifier.height(3.dp))
        Text(subtitle, color = BmMuted, style = MaterialTheme.typography.bodySmall)
    }
}
