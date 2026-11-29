package org.softether.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.compose.foundation.shape.RoundedCornerShape

// One visual system for the whole client. Screens consume roles from AppColors
// and the typography scale below; they never hardcode a hex value of their own.
// Light and dark are the same set of roles, not two designs.

data class AppColors(
    val background: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val surfaceSunken: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val border: Color,
    val borderStrong: Color,
    val accent: Color,
    val accentFill: Color,
    val onAccent: Color,
    val accentSubtle: Color,
    val success: Color,
    val successSubtle: Color,
    val warning: Color,
    val warningSubtle: Color,
    val danger: Color,
    val dangerSubtle: Color,
    val focus: Color,
)

private val LightColors = AppColors(
    background = Color(0xFFF4F6F8),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFEDF0F3),
    surfaceSunken = Color(0xFFE7EBEF),
    ink = Color(0xFF101418),
    inkSecondary = Color(0xFF4E5862),
    inkMuted = Color(0xFF7A858F),
    border = Color(0xFFD8DEE4),
    borderStrong = Color(0xFFBFC8D1),
    accent = Color(0xFF125B84),
    accentFill = Color(0xFF125B84),
    onAccent = Color(0xFFFFFFFF),
    accentSubtle = Color(0xFFE3EEF5),
    success = Color(0xFF1B7A4B),
    successSubtle = Color(0xFFE3F2E9),
    warning = Color(0xFF8A5A00),
    warningSubtle = Color(0xFFFBF0DA),
    danger = Color(0xFFB02A20),
    dangerSubtle = Color(0xFFFBE7E4),
    focus = Color(0xFF2E7DB2),
)

private val DarkColors = AppColors(
    background = Color(0xFF0D1013),
    surface = Color(0xFF14181C),
    surfaceAlt = Color(0xFF1B2026),
    surfaceSunken = Color(0xFF090C0E),
    ink = Color(0xFFE8ECEF),
    inkSecondary = Color(0xFFA7B0B9),
    inkMuted = Color(0xFF7E8892),
    border = Color(0xFF293037),
    borderStrong = Color(0xFF3A434C),
    accent = Color(0xFF7CC0E4),
    accentFill = Color(0xFF2A7BA1),
    onAccent = Color(0xFFFFFFFF),
    accentSubtle = Color(0xFF14242E),
    success = Color(0xFF5BC98F),
    successSubtle = Color(0xFF12281C),
    warning = Color(0xFFE3B04B),
    warningSubtle = Color(0xFF2A2313),
    danger = Color(0xFFF08A7E),
    dangerSubtle = Color(0xFF2C1715),
    focus = Color(0xFF8CC7E6),
)

val LocalAppColors = staticCompositionLocalOf { LightColors }

private fun appColorScheme(c: AppColors, dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = c.accentFill,
        onPrimary = c.onAccent,
        primaryContainer = c.accentSubtle,
        onPrimaryContainer = c.accent,
        secondary = c.accent,
        onSecondary = c.onAccent,
        secondaryContainer = c.accentSubtle,
        onSecondaryContainer = c.accent,
        tertiary = c.accent,
        onTertiary = c.onAccent,
        background = c.background,
        onBackground = c.ink,
        surface = c.surface,
        onSurface = c.ink,
        surfaceVariant = c.surfaceAlt,
        onSurfaceVariant = c.inkSecondary,
        outline = c.borderStrong,
        outlineVariant = c.border,
        error = c.danger,
        onError = Color(0xFF2C1715),
        errorContainer = c.dangerSubtle,
        onErrorContainer = c.danger,
        scrim = Color(0xFF000000),
        inverseSurface = c.ink,
        inverseOnSurface = c.background,
    )
} else {
    lightColorScheme(
        primary = c.accentFill,
        onPrimary = c.onAccent,
        primaryContainer = c.accentSubtle,
        onPrimaryContainer = c.accent,
        secondary = c.accent,
        onSecondary = c.onAccent,
        secondaryContainer = c.accentSubtle,
        onSecondaryContainer = c.accent,
        tertiary = c.accent,
        onTertiary = c.onAccent,
        background = c.background,
        onBackground = c.ink,
        surface = c.surface,
        onSurface = c.ink,
        surfaceVariant = c.surfaceAlt,
        onSurfaceVariant = c.inkSecondary,
        outline = c.borderStrong,
        outlineVariant = c.border,
        error = c.danger,
        onError = Color(0xFFFFFFFF),
        errorContainer = c.dangerSubtle,
        onErrorContainer = c.danger,
        scrim = Color(0xFF000000),
        inverseSurface = c.ink,
        inverseOnSurface = c.surface,
    )
}

// Technical values are read as numbers, not as prose: monospace with tabular
// figures keeps columns of addresses, CIDRs and counters aligned.
object AppType {
    val mono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum",
    )
    val monoSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontFeatureSettings = "tnum",
    )
    val monoMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum",
    )
    val numeric = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontFeatureSettings = "tnum",
    )
    val overline = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.9.sp,
    )
}

private val AppTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 42.sp),
    displayMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 38.sp),
    displaySmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 34.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.2).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 30.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 24.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 17.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.4.sp),
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

// The 4 dp grid, named by intent. Screens use these instead of raw numbers.
object AppSpace {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val screenH = 16.dp
    val contentMax = 720.dp
    val topBar = 56.dp
    val button = 52.dp
    val field = 56.dp
    val touch = 48.dp
}

@Composable
fun AppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    CompositionLocalProvider(LocalAppColors provides colors) {
        MaterialTheme(
            colorScheme = appColorScheme(colors, darkTheme),
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
