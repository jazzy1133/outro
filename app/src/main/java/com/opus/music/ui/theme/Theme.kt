package com.opus.music.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Dimens { val gutter = 20.dp; val cardPad = 16.dp }
// Outro 1.5.0: classic black (true black + neutral grays) with a user-chosen
// accent, brass by default (iOS 0.5 parity). Light stays clean paper white.
val Brass = Color(0xFFE8B04B)
val BrassDim = Color(0xFFB9832F)
val Violet = Color(0xFF98989F) // legacy name: neutral gray now (no purple)
val Midnight = Color(0xFF000000)
val MidnightSurface = Color(0xFF0A0A0A)
val MidnightCard = Color(0xFF161616)
val MidnightElevated = Color(0xFF1C1C1E)
val TextPrimary = Color(0xFFFFFFFF)
val TextSecondary = Color(0xFF98989F)

// Light theme: clean white surfaces, warm ink text, same brass brand accent.
val Paper = Color(0xFFFFFFFF)
val PaperSurface = Color(0xFFFAF7F1)
val PaperCard = Color(0xFFF3EEE4)
val PaperElevated = Color(0xFFEAE3D3)
val InkPrimary = Color(0xFF1D1A15)
val InkSecondary = Color(0xFF6E6558)
val BrassDeep = Color(0xFF9A6B1E) // darker brass for text/icons on white (contrast)
val VioletDeep = Color(0xFF48484A) // legacy name: neutral gray for contrast on white

private fun opusDarkColors(accent: Color) = darkColorScheme(
    primary = accent,
    onPrimary = Color(0xFF1A1206),
    primaryContainer = Color(0xFF2C2C2E),
    onPrimaryContainer = accent,
    secondary = Violet,
    onSecondary = Color.White,
    background = Midnight,
    onBackground = TextPrimary,
    surface = MidnightSurface,
    onSurface = TextPrimary,
    surfaceVariant = MidnightCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerHigh = MidnightElevated,
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightCard,
    surfaceContainerHighest = Color(0xFF2C2C2E),
    surfaceDim = Midnight,
    surfaceBright = Color(0xFF2C2C2E),
    secondaryContainer = Color(0xFF2C2C2E),
    onSecondaryContainer = Violet,
    tertiary = Color(0xFF7FD1C0),
    onTertiary = Color(0xFF06231D),
    tertiaryContainer = Color(0xFF123A33),
    onTertiaryContainer = Color(0xFFBFEFE3),
    outline = Color(0xFF38383A),
    outlineVariant = Color(0xFF242426),
    inverseSurface = TextPrimary,
    inverseOnSurface = Midnight,
    inversePrimary = BrassDim,
    scrim = Color.Black,
    surfaceTint = MidnightCard,
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3A0A06),
    errorContainer = Color(0xFF4A1710),
    onErrorContainer = Color(0xFFFFDAD3)
)

private fun opusLightColors(accent: Color) = lightColorScheme(
    primary = if (accent == Brass) BrassDeep else accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF6E3B8),
    onPrimaryContainer = Color(0xFF4A3208),
    secondary = VioletDeep,
    onSecondary = Color.White,
    background = Paper,
    onBackground = InkPrimary,
    surface = PaperSurface,
    onSurface = InkPrimary,
    surfaceVariant = PaperCard,
    onSurfaceVariant = InkSecondary,
    surfaceContainerHigh = PaperElevated,
    surfaceContainerLowest = Paper,
    surfaceContainerLow = PaperSurface,
    surfaceContainer = PaperCard,
    surfaceContainerHighest = Color(0xFFE2D8C2),
    surfaceDim = PaperCard,
    surfaceBright = Paper,
    secondaryContainer = Color(0xFFE5E5EA),
    onSecondaryContainer = VioletDeep,
    tertiary = Color(0xFF1E6B5E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCDEEE5),
    onTertiaryContainer = Color(0xFF07332B),
    outline = Color(0xFFD9D0BD),
    outlineVariant = Color(0xFFE8E0CC),
    inverseSurface = InkPrimary,
    inverseOnSurface = Paper,
    inversePrimary = Brass,
    scrim = Color.Black,
    surfaceTint = PaperCard,
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)

// Plus Jakarta Sans (OFL 1.1, licence in docs/plus-jakarta-sans-OFL.txt).
// No Gurmukhi coverage: Punjabi script falls back to Android's built-in
// Noto Sans Gurmukhi exactly as with Roboto.
// Resolved by name: the manual build compiles Kotlin before aapt2
// generates R.java, so app code cannot reference R.font.* directly.
private fun jakartaFamily(context: android.content.Context): FontFamily {
    fun id(name: String) =
        context.resources.getIdentifier(name, "font", context.packageName)
    return FontFamily(
        Font(id("plus_jakarta_sans_regular"), FontWeight.Normal),
        Font(id("plus_jakarta_sans_medium"), FontWeight.Medium),
        Font(id("plus_jakarta_sans_semibold"), FontWeight.SemiBold),
        Font(id("plus_jakarta_sans_bold"), FontWeight.Bold),
        Font(id("plus_jakarta_sans_extrabold"), FontWeight.ExtraBold)
    )
}

private fun opusTypography(jakarta: FontFamily) = Typography(
    headlineLarge = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp),
    titleSmall = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontFamily = jakarta, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = jakarta, fontSize = 14.sp, lineHeight = 20.sp),
    // No baked colour (P1): bodySmall inherits the surface's content
    // colour, so it stays right on coloured/dynamic surfaces. Call
    // sites that want secondary text set onSurfaceVariant explicitly.
    bodySmall = TextStyle(fontFamily = jakarta, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
    labelSmall = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp)
)

@Composable
fun OpusTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    accent: Color = Brass,
    content: @Composable () -> Unit
) {
    val appContext = LocalContext.current.applicationContext
    val typography = androidx.compose.runtime.remember {
        opusTypography(jakartaFamily(appContext))
    }
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> opusDarkColors(accent)
        else -> opusLightColors(accent)
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = typography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp),
            extraLarge = RoundedCornerShape(24.dp)
        ),
        content = content
    )
}
