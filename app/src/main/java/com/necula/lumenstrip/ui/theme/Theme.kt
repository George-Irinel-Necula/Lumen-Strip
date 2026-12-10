package com.necula.lumenstrip.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.necula.lumenstrip.R
import androidx.compose.ui.unit.sp

// Violet Night: near-black surfaces in small fill steps, one violet accent, red only for destructive.
val Bg = Color(0xFF0A0A0B)          // bg
val Surface1 = Color(0xFF19191B)    // surface: cards, sheets, dialogs
val Surface2 = Color(0xFF262629)    // control: chips, tracks, secondary buttons
val Surface3 = Color(0xFF3C3C41)    // control-active: selected segment, off switch track
val Field = Color(0xFF252529)       // text fields
val Line = Color(0xFF2A2A2E)        // hairlines
val LineStrong = Color(0xFF3A3A3F)  // outline buttons
val Violet = Color(0xFF9263E8)      // the one accent
val VioletSoft = Color(0xFF2A2140)  // tinted circle behind an accent icon
val VioletInk = Color(0xFFB99AF7)   // violet as text/icon
val Cyan = Color(0xFF9263E8)        // (no second accent in Violet Night)
val Pink = Color(0xFFB99AF7)        // (no second accent in Violet Night)
val TextHi = Color(0xFFFAFAFA)      // ink
val TextLo = Color(0xFFA1A1A6)      // ink-muted
val TextSubtle = Color(0xFF8E8E93)  // ink-subtle
val Danger = Color(0xFFE5484D)
val Ok = Color(0xFF3DD68C)
val Warning = Color(0xFFE2A336)

/** Was a violet→pink gradient; Violet Night uses the single violet accent. */
val AccentBrush = Brush.linearGradient(listOf(Violet, Violet))

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private val scheme = darkColorScheme(
    primary = Violet,
    onPrimary = Color.White,
    primaryContainer = VioletSoft,
    onPrimaryContainer = VioletInk,
    secondary = Violet,
    onSecondary = Color.White,
    secondaryContainer = VioletSoft,
    onSecondaryContainer = VioletInk,
    tertiary = VioletInk,
    background = Bg,
    onBackground = TextHi,
    surface = Surface1,
    onSurface = TextHi,
    surfaceVariant = Surface2,
    onSurfaceVariant = TextLo,
    surfaceContainer = Surface1,
    surfaceContainerLow = Surface1,
    surfaceContainerHigh = Surface2,
    surfaceContainerHighest = Surface3,
    outline = LineStrong,
    outlineVariant = Line,
    error = Danger,
)

private val base = Typography()
/** headings: Inter 600 with tight tracking (−0.025em); UI text 14sp */
private fun TextStyle.inter(weight: FontWeight? = null, tight: Boolean = false) = copy(
    fontFamily = Inter,
    fontWeight = weight ?: fontWeight,
    letterSpacing = if (tight) (fontSize.value * -0.025f).sp else letterSpacing,
)
private val typography = Typography(
    displayLarge = base.displayLarge.inter(FontWeight.SemiBold, true),
    displayMedium = base.displayMedium.inter(FontWeight.SemiBold, true),
    displaySmall = base.displaySmall.inter(FontWeight.SemiBold, true),
    headlineLarge = base.headlineLarge.inter(FontWeight.SemiBold, true),
    headlineMedium = base.headlineMedium.inter(FontWeight.SemiBold, true),
    headlineSmall = base.headlineSmall.inter(FontWeight.SemiBold, true),
    titleLarge = base.titleLarge.inter(FontWeight.SemiBold, true),
    titleMedium = base.titleMedium.inter(FontWeight.SemiBold, true),
    titleSmall = base.titleSmall.inter(FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.inter(),
    bodyMedium = base.bodyMedium.inter(),
    bodySmall = base.bodySmall.inter(),
    labelLarge = base.labelLarge.inter(FontWeight.SemiBold),
    labelMedium = base.labelMedium.inter(FontWeight.Medium),
    labelSmall = base.labelSmall.inter(FontWeight.Medium),
)

/** section labels: sentence case, 13sp semibold, ink-muted (no all-caps tracking) */
val SectionLabel = TextStyle(fontFamily = Inter, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextLo)

@Composable
fun LumenTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography) {
        // screens drawn outside a Scaffold/Surface would otherwise get black text
        CompositionLocalProvider(LocalContentColor provides TextHi, content = content)
    }
}
