package com.example.dosagecalculator.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// AppsbyAdam brand tokens (same values as web/src/brand/tokens.css)
val AbaBg = Color(0xFF060709)
val AbaTile = Color(0xFF050608)
val AbaSurface = Color(0xFF0C0E12)
val AbaBorder = Color(0xFF23252A)
val AbaChalk = Color(0xFFEAEAE6)
val AbaSteel = Color(0xFF7A7D82)
val AbaMuted = Color(0xFF52555C)

// Black / graphite / chalk-white palette (matching GearCalc Web).
// Base surfaces and ink come from the brand tokens, as on the web.
val BackgroundDark = AbaBg
val SurfaceDark = AbaSurface
val SurfaceElevatedDark = Color(0xFF1A1A1A)
val SurfaceVariantDark = Color(0xFF202020)
val OutlineDark = AbaBorder
val HairlineDark = Color(0x14FFFFFF)

val PrimaryCyanDark = AbaChalk
val PrimaryCyanHiDark = Color(0xFFFFFFFF)
val OnPrimaryDark = Color(0xFF111111)
val PrimaryContainerDark = Color(0xFF2C2B29)
val OnPrimaryContainerDark = Color(0xFFF4F1EA)

val TextPrimaryDark = AbaChalk
val TextSecondaryDark = Color(0xFF9A978F)
val ErrorDark = Color(0xFFF2958C)
val OnErrorDark = Color(0xFF3E0806)
val WarnDark = Color(0xFFE3C07A)
val TakenDark = Color(0xFF9FCFAE)
val DueDark = Color(0xFFE9A587)
val OnDueDark = Color(0xFF111111)

// Chalk light palette (ink-black primary on warm off-white)
val BackgroundLight = Color(0xFFEBE9E4)
val SurfaceLight = Color(0xFFF7F6F2)
val SurfaceElevatedLight = Color(0xFFFBFAF7)
val SurfaceVariantLight = Color(0xFFE1DFD9)
val OutlineLight = Color(0xFFC4C1B9)
val HairlineLight = Color(0x17111111)

val PrimaryCyanLight = Color(0xFF1A1A1A)
val PrimaryCyanHiLight = Color(0xFF3A3A3A)
val OnPrimaryLight = Color(0xFFF4F1EA)
val PrimaryContainerLight = Color(0xFFDCD9D2)
val OnPrimaryContainerLight = Color(0xFF111111)

val TextPrimaryLight = Color(0xFF161616)
val TextSecondaryLight = Color(0xFF55534E)
val ErrorLight = Color(0xFFB3261E)
val OnErrorLight = Color(0xFFFFFFFF)
val WarnLight = Color(0xFFB45309)
val TakenLight = Color(0xFF0B8A5E)
val DueLight = Color(0xFFC2410C)
val OnDueLight = Color(0xFFFFFFFF)

val DarkCompoundPalette = listOf(
    Color(0xFFECE9E2),
    Color(0xFFB9A9D9),
    Color(0xFFA8C4A0),
    Color(0xFFD9B872),
    Color(0xFFD79AAE)
)

val LightCompoundPalette = listOf(
    Color(0xFF2A2A2A),
    Color(0xFF6B4FA0),
    Color(0xFF3F6B45),
    Color(0xFF8A6420),
    Color(0xFF9A3F5E)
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
    glass = Color(0xFF2A2A2A),
    glassEdge = Color(0xFFB5B2AB),
    glassTick = Color(0xFFD6D3CC),
    rodHi = Color(0xFF8A8A8A),
    rodLo = Color(0xFF474747),
    rubber = Color(0xFF1E1E1E),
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
    glass = Color(0xFFF4F2EE),
    glassEdge = Color(0xFF77746D),
    glassTick = Color(0xFF5F5C56),
    rodHi = Color(0xFFD0CDC6),
    rodLo = Color(0xFF9C9890),
    rubber = Color(0xFF2A2A2A),
    compoundPalette = LightCompoundPalette
)

val LocalGearColors = staticCompositionLocalOf { DarkGearExtendedColors }
