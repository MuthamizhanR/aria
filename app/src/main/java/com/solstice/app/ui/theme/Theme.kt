package com.solstice.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.solstice.app.R

val PlusJakartaSansFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

val ManropeFontFamily = FontFamily(
    Font(R.font.manrope, FontWeight.Normal),
    Font(R.font.manrope, FontWeight.Medium),
    Font(R.font.manrope, FontWeight.SemiBold),
    Font(R.font.manrope, FontWeight.Bold)
)

@Immutable
data class SolsticeExtendedColors(
    val looksGold: Color,
    val healthMint: Color,
    val sleepViolet: Color,
    val mindSky: Color,
    val companionRose: Color,
    val painSafe: Color,
    val painCaution: Color,
    val painDanger: Color,
    val twilightGradientStart: Color,
    val twilightGradientEnd: Color,
    val ariaAuraGlow: Color,
    val glassStroke: Color
)

private val DarkExtendedColors = SolsticeExtendedColors(
    looksGold = PillarLooksGold,
    healthMint = PillarHealthMint,
    sleepViolet = PillarSleepViolet,
    mindSky = PillarMindSky,
    companionRose = CompanionRose,
    painSafe = PainSafeGreen,
    painCaution = PainCautionAmber,
    painDanger = PainDangerRed,
    twilightGradientStart = Color(0xFF2B1D39),
    twilightGradientEnd = Color(0xFF15121B),
    ariaAuraGlow = Color(0xFFF5A962),
    glassStroke = Color(0x18F7F3F8)
)

private val LightExtendedColors = SolsticeExtendedColors(
    looksGold = Color(0xFFB8651B),
    healthMint = Color(0xFF0E7A56),
    sleepViolet = Color(0xFF5B45B0),
    mindSky = Color(0xFF0B6D9A),
    companionRose = Color(0xFFB33951),
    painSafe = Color(0xFF0F7B55),
    painCaution = Color(0xFFB7791F),
    painDanger = Color(0xFFC53030),
    twilightGradientStart = Color(0xFFFFEFE0),
    twilightGradientEnd = Color(0xFFFDF7F2),
    ariaAuraGlow = Color(0xFFE0883B),
    glassStroke = Color(0x1F524439)
)

val LocalSolsticeColors = staticCompositionLocalOf { DarkExtendedColors }

private val SolsticeDarkColorScheme = darkColorScheme(
    primary = SolsticePrimary,
    onPrimary = SolsticeOnPrimary,
    primaryContainer = SolsticePrimaryContainer,
    onPrimaryContainer = SolsticeOnPrimaryContainer,
    secondary = SolsticeSecondary,
    onSecondary = SolsticeOnSecondary,
    secondaryContainer = SolsticeSecondaryContainer,
    onSecondaryContainer = SolsticeOnSecondaryContainer,
    tertiary = SolsticeTertiary,
    onTertiary = SolsticeOnTertiary,
    tertiaryContainer = SolsticeTertiaryContainer,
    onTertiaryContainer = SolsticeOnTertiaryContainer,
    background = SolsticeSurface,
    onBackground = SolsticeOnSurface,
    surface = SolsticeSurface,
    onSurface = SolsticeOnSurface,
    surfaceVariant = SolsticeSurfaceContainerHighest,
    onSurfaceVariant = SolsticeOnSurfaceVariant,
    surfaceContainerLowest = SolsticeSurfaceLowest,
    surfaceContainerLow = SolsticeSurfaceLow,
    surfaceContainer = SolsticeSurfaceContainer,
    surfaceContainerHigh = SolsticeSurfaceContainerHigh,
    surfaceContainerHighest = SolsticeSurfaceContainerHighest,
    outline = SolsticeOutline,
    outlineVariant = SolsticeOutlineVariant,
    error = SolsticeError,
    onError = SolsticeOnError,
    errorContainer = SolsticeErrorContainer,
    onErrorContainer = SolsticeOnErrorContainer
)

private val SolsticeLightColorScheme = lightColorScheme(
    primary = Color(0xFF8A500F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDCC0),
    onPrimaryContainer = Color(0xFF2D1600),
    secondary = Color(0xFF9C3D50),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFD9DD),
    onSecondaryContainer = Color(0xFF400013),
    tertiary = Color(0xFF006C4E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF80F9C8),
    onTertiaryContainer = Color(0xFF002115),
    background = Color(0xFFFDF7F2),
    onBackground = Color(0xFF1F1A24),
    surface = Color(0xFFFDF7F2),
    onSurface = Color(0xFF1F1A24),
    surfaceVariant = Color(0xFFF0E4DA),
    onSurfaceVariant = Color(0xFF524439),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F1EB),
    surfaceContainer = Color(0xFFF3EAE2),
    surfaceContainerHigh = Color(0xFFEDE2D9),
    surfaceContainerHighest = Color(0xFFE7DAD0),
    outline = Color(0xFF847468),
    outlineVariant = Color(0xFFD7C3B4),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF)
)

val SolsticeTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.1.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.15.sp
    ),
    labelLarge = TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.25.sp
    ),
    labelMedium = TextStyle(
        fontFamily = ManropeFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.35.sp
    )
)

val SolsticeShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(34.dp)
)

@Composable
fun SolsticeTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SolsticeDarkColorScheme else SolsticeLightColorScheme
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors
    CompositionLocalProvider(LocalSolsticeColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SolsticeTypography,
            shapes = SolsticeShapes,
            content = content
        )
    }
}
