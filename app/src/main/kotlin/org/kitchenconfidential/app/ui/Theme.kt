// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.kitchenconfidential.app.R

/** Headings: a condensed face like the labels on a kitchen's shelves. Everything else is the phone's own font. */
val Condensed = FontFamily(Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold))

/** What a color says here: use it soon, it's missing or past, it can be swapped, it's here. */
@Immutable
class Marks(val soon: Color, val onSoon: Color, val bad: Color, val onBad: Color, val swap: Color, val onSwap: Color, val good: Color, val onGood: Color)

private val lightMarks = Marks(Color(0xFFFFE3B8), Color(0xFF6B3F00), Color(0xFFFADCD7), Color(0xFF8C1D12), Color(0xFFDAE6F7), Color(0xFF1F4A7C), Color(0xFFCFE8DD), Color(0xFF0B4A38))
private val darkMarks = Marks(Color(0xFF4A3306), Color(0xFFFFDDA6), Color(0xFF5A1F18), Color(0xFFFFCFC7), Color(0xFF1D3856), Color(0xFFC4DBF8), Color(0xFF12473A), Color(0xFFB9F0DA))

val LocalMarks = staticCompositionLocalOf { lightMarks }

private val light = lightColorScheme(
    primary = Color(0xFF0F5B46), onPrimary = Color.White, primaryContainer = Color(0xFFCFE8DD), onPrimaryContainer = Color(0xFF05281E),
    secondary = Color(0xFF44615A), onSecondary = Color.White, secondaryContainer = Color(0xFFD3E5DE), onSecondaryContainer = Color(0xFF0E2A22),
    tertiary = Color(0xFF8A5200), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFE3B8), onTertiaryContainer = Color(0xFF3A2300),
    error = Color(0xFFA9281B), onError = Color.White, errorContainer = Color(0xFFFADCD7), onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFEDF1F0), onBackground = Color(0xFF17211F), surface = Color(0xFFEDF1F0), onSurface = Color(0xFF17211F),
    surfaceVariant = Color(0xFFDDE5E2), onSurfaceVariant = Color(0xFF4F5E5A), outline = Color(0xFF7D8B87), outlineVariant = Color(0xFFCFD9D5),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8FAF9), surfaceContainer = Color(0xFFF8FAF9), surfaceContainerHigh = Color(0xFFFFFFFF), surfaceContainerHighest = Color(0xFFE2E9E7),
    inverseSurface = Color(0xFF26312F), inverseOnSurface = Color(0xFFEDF3F1), inversePrimary = Color(0xFF7CD0B0), surfaceTint = Color(0xFF0F5B46),
)

private val dark = darkColorScheme(
    primary = Color(0xFF7CD0B0), onPrimary = Color(0xFF00382A), primaryContainer = Color(0xFF0F5B46), onPrimaryContainer = Color(0xFFC6F5E2),
    secondary = Color(0xFFABCBC1), onSecondary = Color(0xFF16352C), secondaryContainer = Color(0xFF274239), onSecondaryContainer = Color(0xFFCFE8DE),
    tertiary = Color(0xFFF2BE6A), onTertiary = Color(0xFF432C00), tertiaryContainer = Color(0xFF4A3306), onTertiaryContainer = Color(0xFFFFE3B8),
    error = Color(0xFFFFB4A8), onError = Color(0xFF5F150B), errorContainer = Color(0xFF5A1F18), onErrorContainer = Color(0xFFFFDAD4),
    background = Color(0xFF0F1413), onBackground = Color(0xFFE4EBE8), surface = Color(0xFF0F1413), onSurface = Color(0xFFE4EBE8),
    surfaceVariant = Color(0xFF2C3633), onSurfaceVariant = Color(0xFFA9B7B2), outline = Color(0xFF73827D), outlineVariant = Color(0xFF2E3936),
    surfaceContainerLowest = Color(0xFF181F1D), surfaceContainerLow = Color(0xFF181F1D), surfaceContainer = Color(0xFF181F1D), surfaceContainerHigh = Color(0xFF222B29), surfaceContainerHighest = Color(0xFF2C3633),
    inverseSurface = Color(0xFFE4EBE8), inverseOnSurface = Color(0xFF1B2422), inversePrimary = Color(0xFF0F5B46), surfaceTint = Color(0xFF7CD0B0),
)

private val type = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontFamily = Condensed, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 38.sp),
        headlineMedium = headlineMedium.copy(fontFamily = Condensed, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 33.sp),
        headlineSmall = headlineSmall.copy(fontFamily = Condensed, fontWeight = FontWeight.SemiBold, fontSize = 25.sp, lineHeight = 29.sp),
        titleLarge = titleLarge.copy(fontFamily = Condensed, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 26.sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = 0.sp),
        bodyLarge = bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(letterSpacing = 0.sp),
    )
}

@Composable
fun KitchenTheme(night: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMarks provides if (night) darkMarks else lightMarks) {
        MaterialTheme(colorScheme = if (night) dark else light, typography = type, content = content)
    }
}
