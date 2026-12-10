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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF09090F)
val Surface1 = Color(0xFF13131D)
val Surface2 = Color(0xFF1C1C2A)
val Surface3 = Color(0xFF262638)
val Violet = Color(0xFF8B5CF6)
val Cyan = Color(0xFF22D3EE)
val Pink = Color(0xFFF472B6)
val TextHi = Color(0xFFF1F1F8)
val TextLo = Color(0xFF9898B0)
val Danger = Color(0xFFFF5A6E)
val Ok = Color(0xFF34D399)

val AccentBrush = Brush.linearGradient(listOf(Violet, Pink))

private val scheme = darkColorScheme(
    primary = Violet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2E2150),
    onPrimaryContainer = Color(0xFFE3D7FF),
    secondary = Cyan,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF123A44),
    onSecondaryContainer = Color(0xFFCFF7FF),
    tertiary = Pink,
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
    outline = Color(0xFF3A3A52),
    outlineVariant = Color(0xFF2A2A3C),
    error = Danger,
)

private val base = Typography()
private val typography = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

val SectionLabel = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, color = TextLo)

@Composable
fun LumenTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography) {
        // screens drawn outside a Scaffold/Surface would otherwise get black text
        CompositionLocalProvider(LocalContentColor provides TextHi, content = content)
    }
}
