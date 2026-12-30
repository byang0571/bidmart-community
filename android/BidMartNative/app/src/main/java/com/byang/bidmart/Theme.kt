package com.byang.bidmart

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val BmNavy = Color(0xFF0D1726)
val BmNavy2 = Color(0xFF14263A)
val BmNavy3 = Color(0xFF0B1422)
val BmLime = Color(0xFFC8F45A)
val BmLimeSoft = Color(0xFFEEFBC9)
val BmBg = Color(0xFFF2F4F1)
val BmCard = Color(0xFFFFFFFF)
val BmLine = Color(0xFFE1E7E2)
val BmLineStrong = Color(0xFFD2DAD3)
val BmText = Color(0xFF162432)
val BmMuted = Color(0xFF68788A)
val BmSubtle = Color(0xFF96A3AD)
val BmOrange = Color(0xFFD75E24)
val BmOrangeBg = Color(0xFFFFF0E7)
val BmTeal = Color(0xFF0D8C7D)
val BmTealBg = Color(0xFFE6F7F2)
val BmAmber = Color(0xFF946100)
val BmAmberBg = Color(0xFFFFF2CF)
val BmBlue = Color(0xFF2458C4)
val BmBlueBg = Color(0xFFEAF1FF)
val BmRed = Color(0xFFB93E35)
val BmRedBg = Color(0xFFFEECEA)
val BmGreenText = Color(0xFF4A7410)

private val BidMartColors = lightColorScheme(
    primary = BmNavy, onPrimary = Color.White,
    primaryContainer = BmNavy2, onPrimaryContainer = Color.White,
    secondary = BmLime, onSecondary = Color(0xFF1D3206),
    secondaryContainer = BmLimeSoft, onSecondaryContainer = Color(0xFF29430A),
    tertiary = BmTeal, onTertiary = Color.White,
    background = BmBg, onBackground = BmText,
    surface = BmCard, onSurface = BmText,
    surfaceVariant = Color(0xFFEEF2EF), onSurfaceVariant = BmMuted,
    outline = BmLineStrong, outlineVariant = BmLine,
    error = BmRed, onError = Color.White, errorContainer = BmRedBg, onErrorContainer = BmRed,
)

private val BidMartShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(9.dp),
    medium = RoundedCornerShape(13.dp),
    large = RoundedCornerShape(17.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

private val BidMartTypography = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 27.sp, lineHeight = 33.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 23.sp, lineHeight = 29.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 14.sp),
)

@Composable
fun BidMartTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BidMartColors,
        typography = BidMartTypography,
        shapes = BidMartShapes,
        content = content,
    )
}
