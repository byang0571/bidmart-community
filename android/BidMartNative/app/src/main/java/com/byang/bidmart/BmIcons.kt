package com.byang.bidmart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One visual language for every interface icon: Lucide, 24px grid, 1.8px rounded
 * stroke and a tint from the surrounding content color. Vector paths stay sharp
 * on all densities and inherit the same state color as their label.
 */
@Composable
fun BmIcon(
    name: String,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 18.dp,
) {
    val res = when (name) {
        "listings" -> R.drawable.ic_bm_clipboard_list
        "matches" -> R.drawable.ic_bm_git_compare_arrows
        "intake" -> R.drawable.ic_bm_notebook_pen
        "files" -> R.drawable.ic_bm_folder_open
        "more" -> R.drawable.ic_bm_ellipsis
        "models" -> R.drawable.ic_bm_cpu
        "about" -> R.drawable.ic_bm_info
        "accounts" -> R.drawable.ic_bm_users_round
        "shield" -> R.drawable.ic_bm_shield_check
        "menu" -> R.drawable.ic_bm_menu
        "back" -> R.drawable.ic_bm_arrow_left
        "search" -> R.drawable.ic_bm_search
        "x" -> R.drawable.ic_bm_x
        "chevronDown" -> R.drawable.ic_bm_chevron_down
        "chevronUp" -> R.drawable.ic_bm_chevron_up
        "chevronRight" -> R.drawable.ic_bm_chevron_right
        "check" -> R.drawable.ic_bm_check
        "plus" -> R.drawable.ic_bm_plus
        "download" -> R.drawable.ic_bm_download
        "share" -> R.drawable.ic_bm_share_2
        "edit" -> R.drawable.ic_bm_pencil_line
        "fileDown" -> R.drawable.ic_bm_file_down
        "refresh" -> R.drawable.ic_bm_refresh_cw
        "sparkles" -> R.drawable.ic_bm_sparkles
        "spreadsheet" -> R.drawable.ic_bm_file_spreadsheet
        "arrowUp" -> R.drawable.ic_bm_arrow_up
        "arrowDown" -> R.drawable.ic_bm_arrow_down
        "external" -> R.drawable.ic_bm_external_link
        "rotateCcw" -> R.drawable.ic_bm_rotate_ccw
        "arrowRight" -> R.drawable.ic_bm_arrow_right
        "fileText" -> R.drawable.ic_bm_file_text
        "image" -> R.drawable.ic_bm_image
        "circlePlus" -> R.drawable.ic_bm_circle_plus
        "logout" -> R.drawable.ic_bm_log_out
        "archive" -> R.drawable.ic_bm_file_archive
        "badgeCheck" -> R.drawable.ic_bm_badge_check
        else -> R.drawable.ic_bm_info
    }
    Icon(painterResource(res), contentDescription, modifier.size(size), tint = tint)
}

/** Legacy copy prefixes are kept in call sites; map each glyph to the new icon family. */
private val glyphIcons: Map<String, String> = mapOf(
    "⇩" to "download", "✦" to "sparkles", "⟳" to "refresh", "✎" to "edit",
    "⇪" to "share", "＋" to "plus", "◈" to "models", "↗" to "external",
    "→" to "arrowRight", "↓" to "arrowDown", "↑" to "arrowUp", "✕" to "x",
    "✓" to "check", "▾" to "chevronDown", "⇄" to "matches", "▦" to "listings",
    "↻" to "refresh", "↶" to "rotateCcw", "◉" to "accounts",
    "▧" to "files", "◎" to "about",
)

fun glyphIconName(glyph: String): String = glyphIcons[glyph] ?: "info"

@Composable
fun BmGlyph(glyph: String, size: Dp = 18.dp, tint: Color = LocalContentColor.current, contentDescription: String? = null) {
    BmIcon(glyphIconName(glyph), contentDescription = contentDescription, tint = tint, size = size)
}

/**
 * Render a button label that previously started or ended with a Unicode glyph.
 * The glyph becomes a real vector icon, never a text character. If a label is
 * only a glyph (e.g. ↑ / ↓ / ✕ step buttons) the icon fills the label.
 */
@Composable
fun BmGlyphText(
    label: String, color: Color, fontSize: TextUnit, fontWeight: FontWeight,
    modifier: Modifier = Modifier, maxLines: Int = 1,
) {
    var rest = label.trim()
    var leading: String? = null
    var trailing: String? = null
    if (rest.isNotEmpty() && glyphIcons.containsKey(rest.first().toString())) {
        leading = glyphIcons[rest.first().toString()]
        rest = rest.drop(1).trimStart()
    }
    if (rest.isNotEmpty() && glyphIcons.containsKey(rest.last().toString())) {
        trailing = glyphIcons[rest.last().toString()]
        rest = rest.dropLast(1).trimEnd()
    }
    if (leading == null && trailing == null) {
        Text(label, color = color, fontSize = fontSize, fontWeight = fontWeight, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)
        return
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        leading?.let { BmIcon(it, tint = color, size = 15.dp) }
        if (rest.isNotEmpty()) {
            Text(rest, color = color, fontSize = fontSize, fontWeight = fontWeight, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
        trailing?.let { BmIcon(it, tint = color, size = 15.dp) }
    }
}
