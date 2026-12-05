package com.example.dosagecalculator.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Clinical Dark Slate & High-Contrast Cyan Palette (matching GearCalc Web)
val BackgroundDark = Color(0xFF0D161E)
val SurfaceDark = Color(0xFF14212B)
val SurfaceElevatedDark = Color(0xFF192935)
val SurfaceVariantDark = Color(0xFF1D2D39)
val OutlineDark = Color(0xFF2D4252)
val HairlineDark = Color(0x14FFFFFF)

val PrimaryCyanDark = Color(0xFF00E5FF)
val PrimaryCyanHiDark = Color(0xFF8CF3FF)
val OnPrimaryDark = Color(0xFF00363D)
val PrimaryContainerDark = Color(0xFF004F58)
val OnPrimaryContainerDark = Color(0xFFB3F4FF)

val TextPrimaryDark = Color(0xFFE7EEF3)
val TextSecondaryDark = Color(0xFF8D9EAB)
val ErrorDark = Color(0xFFFF8E85)
val OnErrorDark = Color(0xFF3E0806)
val WarnDark = Color(0xFFFBBF24)
val TakenDark = Color(0xFF4FD1A1)
val DueDark = Color(0xFFFF9A6B)
val OnDueDark = Color(0xFF13202A)

// Clinical Light Palette (darkened cyan & accessible semantic inks on white/slate)
val BackgroundLight = Color(0xFFEDF1F4)
val SurfaceLight = Color(0xFFFFFFFF)
val SurfaceElevatedLight = Color(0xFFFFFFFF)
val SurfaceVariantLight = Color(0xFFE2E8ED)
val OutlineLight = Color(0xFFB9C5CE)
val HairlineLight = Color(0x1713202A)

val PrimaryCyanLight = Color(0xFF00626E)
val PrimaryCyanHiLight = Color(0xFF007D8C)
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFFB3ECF5)
val OnPrimaryContainerLight = Color(0xFF001F24)

val TextPrimaryLight = Color(0xFF13202A)
val TextSecondaryLight = Color(0xFF4B5B67)
val ErrorLight = Color(0xFFB3261E)
val OnErrorLight = Color(0xFFFFFFFF)
val WarnLight = Color(0xFFB45309)
val TakenLight = Color(0xFF0B8A5E)
val DueLight = Color(0xFFC2410C)
val OnDueLight = Color(0xFFFFFFFF)

val DarkCompoundPalette = listOf(
    Color(0xFF00E5FF),
    Color(0xFFB47AFF),
    Color(0xFF34D399),
    Color(0xFFFBBF24),
    Color(0xFFF472B6)
)

val LightCompoundPalette = listOf(
    Color(0xFF00778A),
    Color(0xFF7C3AED),
    Color(0xFF047857),
    Color(0xFFB45309),
    Color(0xFFBE185D)
)

@Immutable
data class GearExtendedColors(
    val isDark: Boolean,
    val surfaceElevated: Color,
    val hairline: Color,
    val primaryHi: Color,
    val warn: Color,
    val taken: Color,
    val due: Color,
    val onDue: Color,
    val glass: Color,
    val glassEdge: Color,
    val glassTick: Color,
    val rodHi: Color,
    val rodLo: Color,
    val rubber: Color,
    val compoundPalette: List<Color>
) {
    fun compoundAt(index: Int): Color = compoundPalette[index.mod(compoundPalette.size)]
}

val DarkGearExtendedColors = GearExtendedColors(
    isDark = true,
    surfaceElevated = SurfaceElevatedDark,
    hairline = HairlineDark,
    primaryHi = PrimaryCyanHiDark,
    warn = WarnDark,
    taken = TakenDark,
    due = DueDark,
    onDue = OnDueDark,
    glass = Color(0xFF2A3E4D),
    glassEdge = Color(0xFF9FB3C2),
    glassTick = Color(0xFFC7D5DF),
    rodHi = Color(0xFF6F8494),
    rodLo = Color(0xFF3C4F5D),
    rubber = Color(0xFF232A30),
    compoundPalette = DarkCompoundPalette
)

val LightGearExtendedColors = GearExtendedColors(
    isDark = false,
    surfaceElevated = SurfaceElevatedLight,
    hairline = HairlineLight,
    primaryHi = PrimaryCyanHiLight,
    warn = WarnLight,
    taken = TakenLight,
    due = DueLight,
    onDue = OnDueLight,
    glass = Color(0xFFF4F8FB),
    glassEdge = Color(0xFF6B7F8E),
    glassTick = Color(0xFF5B6E7C),
    rodHi = Color(0xFFC9D4DC),
    rodLo = Color(0xFF93A4B1),
    rubber = Color(0xFF2A3238),
    compoundPalette = LightCompoundPalette
)

val LocalGearColors = staticCompositionLocalOf { DarkGearExtendedColors }
