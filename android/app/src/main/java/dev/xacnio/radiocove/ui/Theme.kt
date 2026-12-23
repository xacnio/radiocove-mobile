package dev.xacnio.radiocove.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.Radio

/** The desktop's theme.css tokens (`muted` = --text-secondary, `subtle` = --text-muted). */
@Immutable
data class Palette(
    val primary: Color,
    val secondary: Color,
    val surface: Color,
    val hover: Color,
    val active: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val subtle: Color,
    val accent: Color,
    val danger: Color,
    val dark: Boolean,
)

/** Accent presets: id, dark value, light value, picker swatch. Order is the picker's. */
val accentPresets = listOf(
    Triple("green", Color(0xFF1DB954), Color(0xFF199C47)) to Color(0xFF1DB954),
    Triple("blue", Color(0xFF3B82F6), Color(0xFF2563EB)) to Color(0xFF3B82F6),
    Triple("purple", Color(0xFFA855F7), Color(0xFF9333EA)) to Color(0xFFA855F7),
    Triple("yellow", Color(0xFFEAB308), Color(0xFFCA8A04)) to Color(0xFFEAB308),
    Triple("orange", Color(0xFFF97316), Color(0xFFEA580C)) to Color(0xFFF97316),
    Triple("red", Color(0xFFEF4444), Color(0xFFDC2626)) to Color(0xFFEF4444),
    Triple("pink", Color(0xFFEC4899), Color(0xFFDB2777)) to Color(0xFFEC4899),
    Triple("sky", Color(0xFF0EA5E9), Color(0xFF0284C7)) to Color(0xFF0EA5E9),
    Triple("indigo", Color(0xFF6366F1), Color(0xFF4F46E5)) to Color(0xFF6366F1),
    Triple("teal", Color(0xFF14B8A6), Color(0xFF0D9488)) to Color(0xFF14B8A6),
    Triple("slate", Color(0xFF94A3B8), Color(0xFF475569)) to Color(0xFF64748B),
)

fun palette(dark: Boolean, accentId: String, mix: Boolean): Palette {
    val preset = accentPresets.firstOrNull { it.first.first == accentId }?.first ?: accentPresets[0].first
    val accent = if (dark) preset.second else preset.third
    fun tint(base: Color, f: Float) = if (mix) lerp(base, accent, f) else base
    val f = if (dark) 0.08f else 0.05f
    return if (dark) {
        Palette(
            primary = tint(Color(0xFF111111), f),
            secondary = tint(Color(0xFF1A1A1A), f),
            surface = tint(Color(0xFF222222), f),
            hover = tint(Color(0xFF2A2A2A), 0.14f),
            active = Color(0xFF333333),
            border = Color(0xFF262626),
            text = Color(0xFFF5F5F5),
            muted = Color(0xFF999999),
            subtle = Color(0xFF666666),
            accent = accent,
            danger = Color(0xFFEF4444),
            dark = true,
        )
    } else {
        Palette(
            primary = tint(Color(0xFFF5F5F5), f),
            secondary = tint(Color(0xFFFFFFFF), f),
            surface = tint(Color(0xFFE6E6E6), f),
            hover = tint(Color(0xFFD9D9D9), 0.14f),
            active = Color(0xFFCCCCCC),
            border = Color(0xFFCCCCCC),
            text = Color(0xFF111111),
            muted = Color(0xFF555555),
            subtle = Color(0xFF777777),
            accent = accent,
            danger = Color(0xFFDC2626),
            dark = false,
        )
    }
}

val LocalPalette = staticCompositionLocalOf { palette(true, "green", false) }

val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
    Font(R.font.manrope_extrabold, FontWeight.ExtraBold),
    // Manrope stops at 800; the desktop's 900 renders as 800 there too.
    Font(R.font.manrope_extrabold, FontWeight.Black),
)

val Amber = Color(0xFFF59E0B)
val ImportBlue = Color(0xFF60A5FA)
val Green = Color(0xFF22C55E)

@Composable
fun RadiocoveTheme(content: @Composable () -> Unit) {
    val settings = Radio.settings
    val dark = when (settings.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val p = remember(dark, settings.accentColor, settings.mixAccent) { palette(dark, settings.accentColor, settings.mixAccent) }
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val scheme = if (dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = p.primary, background = p.primary, onBackground = p.text,
            surface = p.secondary, onSurface = p.text, surfaceVariant = p.surface, onSurfaceVariant = p.muted,
            outline = p.border, error = p.danger, surfaceContainer = p.secondary,
            surfaceContainerHigh = p.surface, surfaceContainerLow = p.secondary,
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = p.primary, background = p.primary, onBackground = p.text,
            surface = p.secondary, onSurface = p.text, surfaceVariant = p.surface, onSurfaceVariant = p.muted,
            outline = p.border, error = p.danger, surfaceContainer = p.secondary,
            surfaceContainerHigh = p.surface, surfaceContainerLow = p.secondary,
        )
    }
    val base = TextStyle(fontFamily = Manrope, fontSize = 14.sp, color = p.text)
    val typography = MaterialTheme.typography.let { t ->
        t.copy(
            bodyLarge = t.bodyLarge.merge(base), bodyMedium = t.bodyMedium.merge(base),
            bodySmall = t.bodySmall.merge(base), labelLarge = t.labelLarge.merge(base),
            labelMedium = t.labelMedium.merge(base), labelSmall = t.labelSmall.merge(base),
            titleLarge = t.titleLarge.merge(base), titleMedium = t.titleMedium.merge(base),
            titleSmall = t.titleSmall.merge(base), headlineSmall = t.headlineSmall.merge(base),
        )
    }
    // No stretch overscroll: while the stretch settles, a touch-down starts a drag and taps are lost.
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    CompositionLocalProvider(LocalPalette provides p, androidx.compose.foundation.LocalOverscrollConfiguration provides null) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
