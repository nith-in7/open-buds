// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.ui.theme

import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.sp
import org.openbuds.app.R

val DotoFont = FontFamily(Font(R.font.doto, FontWeight.Normal))
val MonoFont = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
)
val SansFont = FontFamily(Font(R.font.ibm_plex_sans, FontWeight.Normal))

@Immutable
data class OpenBudsPalette(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val dotInactive: Color,
)

val NothingDarkPalette = OpenBudsPalette(
    dark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF101012),
    surfaceElevated = Color(0xFF18181C),
    hairline = Color(0xFF2A2A2E),
    textPrimary = Color(0xFFF4F4F6),
    textSecondary = Color(0xFF8E8E93),
    accent = Color(0xFFFF453A), // Brightened Signal Red (>= 4.5:1 WCAG AA on #101012)
    onAccent = Color(0xFFFFFFFF),
    dotInactive = Color(0xFF2C2C30),
)

val NothingLightPalette = OpenBudsPalette(
    dark = false,
    background = Color(0xFFF4F4F6),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFE4E3E9),
    hairline = Color(0xFFD5D4DA),
    textPrimary = Color(0xFF111113),
    textSecondary = Color(0xFF56555A),
    accent = Color(0xFFD71920),
    onAccent = Color(0xFFFFFFFF),
    dotInactive = Color(0xFFD5D4DA),
)

@Immutable
data class OpenBudsTypography(
    val dotHero: TextStyle = TextStyle(fontFamily = DotoFont, fontSize = 28.sp, letterSpacing = 1.sp),
    val dotTitle: TextStyle = TextStyle(fontFamily = DotoFont, fontSize = 20.sp, letterSpacing = 0.8.sp),
    val monoLabel: TextStyle = TextStyle(fontFamily = MonoFont, fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Medium),
    val monoValue: TextStyle = TextStyle(fontFamily = MonoFont, fontSize = 14.sp),
    val body: TextStyle = TextStyle(fontFamily = SansFont, fontSize = 15.sp),
    val bodySmall: TextStyle = TextStyle(fontFamily = SansFont, fontSize = 13.sp),
)

val LocalPalette = staticCompositionLocalOf { NothingDarkPalette }
val LocalType = staticCompositionLocalOf { OpenBudsTypography() }

@Composable
fun OpenBudsTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) NothingDarkPalette else NothingLightPalette
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairline,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairline,
        )
    }
    MaterialTheme(colorScheme = colorScheme) {
        CompositionLocalProvider(
            LocalPalette provides palette,
            LocalType provides OpenBudsTypography(),
            content = content,
        )
    }
}
