package it.albyrss.app

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

const val DEFAULT_ACCENT = 0xFFFF7A59.toInt()

/** I colori che Material non conosce: riquadri, pulsante scuro, colore scelto. */
class Palette(s: Shades) {
    val dark = s.dark
    val accent = Color(s.accent)
    val onAccent = Color(s.onAccent)
    val deep = Color(s.deep)
    val card = Color(s.card)
    val raised = Color(s.raised)
    val ink = Color(s.ink)
    val soft = Color(s.soft)
    val tiles = s.tiles.map { Color(it) }
}

val LocalPalette = staticCompositionLocalOf { Palette(Shades(DEFAULT_ACCENT, false)) }

val Display = FontFamily(Font(R.font.bricolage_semibold, FontWeight.SemiBold), Font(R.font.bricolage_bold, FontWeight.Bold))
val Sans = FontFamily(Font(R.font.figtree_regular, FontWeight.Normal), Font(R.font.figtree_medium, FontWeight.Medium), Font(R.font.figtree_semibold, FontWeight.SemiBold))

private val Type = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontFamily = Display, fontWeight = FontWeight.Bold),
        headlineLarge = headlineLarge.copy(fontFamily = Display, fontWeight = FontWeight.Bold),
        headlineMedium = headlineMedium.copy(fontFamily = Display, fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontFamily = Display, fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontFamily = Sans, fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontFamily = Sans, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontFamily = Sans, letterSpacing = bodyMedium.letterSpacing),
        bodyMedium = bodyMedium.copy(fontFamily = Sans), bodySmall = bodySmall.copy(fontFamily = Sans),
        labelLarge = labelLarge.copy(fontFamily = Sans, fontWeight = FontWeight.SemiBold),
        labelMedium = labelMedium.copy(fontFamily = Sans, fontWeight = FontWeight.SemiBold),
        labelSmall = labelSmall.copy(fontFamily = Sans, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun AlbyTheme(accent: Int, dark: Boolean, content: @Composable () -> Unit) {
    val s = remember(accent, dark) { Shades(accent, dark) }
    val palette = remember(s) { Palette(s) }
    val scheme = remember(s) {
        val base = if (dark) darkColorScheme() else lightColorScheme()
        val ink = Color(s.ink); val card = Color(s.card); val bg = Color(s.background)
        base.copy(
            primary = Color(s.primary), onPrimary = Color(onColor(s.primary, 0xFF120E24.toInt())), primaryContainer = Color(s.accent), onPrimaryContainer = Color(s.onAccent),
            secondary = Color(s.soft), secondaryContainer = Color(s.tiles[0]), onSecondaryContainer = ink,
            tertiaryContainer = Color(s.mark), onTertiaryContainer = ink,
            background = bg, onBackground = ink, surface = bg, onSurface = ink, surfaceVariant = Color(s.raised), onSurfaceVariant = Color(s.soft),
            outline = Color(s.soft), outlineVariant = Color(s.line), surfaceTint = Color.Transparent,
            surfaceContainerLowest = card, surfaceContainerLow = card, surfaceContainer = card, surfaceContainerHigh = card, surfaceContainerHighest = Color(s.raised),
        )
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(scheme, Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(28.dp)), Type, content)
    }
}

/** Il pulsante principale usa il colore scelto, non la sua versione scurita. */
@Composable
fun brand() = LocalPalette.current.let { ButtonDefaults.buttonColors(containerColor = it.accent, contentColor = it.onAccent) }
