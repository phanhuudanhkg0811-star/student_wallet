package com.example.student_wallet.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class FinanceColors(
    val income: Color,
    val expense: Color,
    val budgetOk: Color,
    val budgetWarn: Color,
    val budgetBad: Color,
    val balanceGradientStart: Color,
    val balanceGradientMid: Color,
    val balanceGradientEnd: Color,
    val piggyActionContainer: Color,
    val onPiggyActionContainer: Color,
    val cardBorder: Color = Color(0xFFE2ECE7),
    val surfaceSubtle: Color = Color(0xFFF0F6F3),
    val heroBannerStart: Color = Color(0xFF064E35),
    val heroBannerEnd: Color = Color(0xFF0E7C56),
    val heroGlow: Color = Color(0xFF4ADEA8),
    val heroPillBackground: Color = Color(0x2BFFFFFF),
    val onHeroBanner: Color = Color.White,
)

val LightFinanceColors = FinanceColors(
    income = Color(0xFF0B8A5B),
    expense = Color(0xFFD12C2C),
    budgetOk = Color(0xFF129B6A),
    budgetWarn = Color(0xFFE08A00),
    budgetBad = Color(0xFFD12C2C),
    balanceGradientStart = Color(0xFF064B34),
    balanceGradientMid = Color(0xFF0B7350),
    balanceGradientEnd = Color(0xFF0E5E4B),
    piggyActionContainer = Color(0xFFFFEDD5),
    onPiggyActionContainer = Color(0xFF9A5000),
    cardBorder = Color(0xFFE2ECE7),
    surfaceSubtle = Color(0xFFF0F6F3),
    heroBannerStart = Color(0xFF064B34),
    heroBannerEnd = Color(0xFF0E7C56),
    heroGlow = Color(0xFF5EEAD4),
    heroPillBackground = Color(0x2BFFFFFF),
    onHeroBanner = Color.White,
)

val DarkFinanceColors = FinanceColors(
    income = Color(0xFF34D399),
    expense = Color(0xFFFF8A80),
    budgetOk = Color(0xFF34D399),
    budgetWarn = Color(0xFFFFB74D),
    budgetBad = Color(0xFFFF8A80),
    balanceGradientStart = Color(0xFF083929),
    balanceGradientMid = Color(0xFF0D5940),
    balanceGradientEnd = Color(0xFF0B3D38),
    piggyActionContainer = Color(0xFF3C2B10),
    onPiggyActionContainer = Color(0xFFFFC163),
    cardBorder = Color(0xFF21352D),
    surfaceSubtle = Color(0xFF0D1713),
    heroBannerStart = Color(0xFF083929),
    heroBannerEnd = Color(0xFF0F6046),
    heroGlow = Color(0xFF34D399),
    heroPillBackground = Color(0x26FFFFFF),
    onHeroBanner = Color(0xFFE8F2ED),
)

val LocalFinanceColors = staticCompositionLocalOf { LightFinanceColors }

val MaterialTheme.financeColors: FinanceColors
    @Composable
    @ReadOnlyComposable
    get() = LocalFinanceColors.current
