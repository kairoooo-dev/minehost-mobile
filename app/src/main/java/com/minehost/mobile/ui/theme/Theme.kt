package com.minehost.mobile.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

val MineGreen = Color(0xFF66E39A)
val MineGreenDark = Color(0xFF0F7A45)
val MineLime = Color(0xFFCDF56F)
val MineGold = Color(0xFFF3C969)
val MineCyan = Color(0xFF7AD7F0)
val MineRed = Color(0xFFFF7B72)
val MineAmber = Color(0xFFFFC857)

enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

private val DarkColors = darkColorScheme(
    primary = MineGreen,
    onPrimary = Color(0xFF04210F),
    primaryContainer = Color(0xFF123D24),
    onPrimaryContainer = Color(0xFFB6F7CD),
    secondary = MineLime,
    onSecondary = Color(0xFF1B2400),
    secondaryContainer = Color(0xFF2C3A0A),
    onSecondaryContainer = Color(0xFFE6FFA6),
    tertiary = MineCyan,
    onTertiary = Color(0xFF00272F),
    tertiaryContainer = Color(0xFF0E3A44),
    onTertiaryContainer = Color(0xFFC4F0FA),
    error = MineRed,
    onError = Color(0xFF3A0906),
    errorContainer = Color(0xFF5C1A15),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF070C09),
    onBackground = Color(0xFFE6EFE9),
    surface = Color(0xFF0C1310),
    onSurface = Color(0xFFE6EFE9),
    surfaceVariant = Color(0xFF15201A),
    onSurfaceVariant = Color(0xFFA9B8AE),
    surfaceContainerLowest = Color(0xFF080E0B),
    surfaceContainerLow = Color(0xFF0E1612),
    surfaceContainer = Color(0xFF111A15),
    surfaceContainerHigh = Color(0xFF16211B),
    surfaceContainerHighest = Color(0xFF1B2720),
    surfaceDim = Color(0xFF070C09),
    surfaceBright = Color(0xFF27352D),
    outline = Color(0xFF3A4A40),
    outlineVariant = Color(0xFF1F2C25),
    scrim = Color(0xCC000000),
    inverseSurface = Color(0xFFE6EFE9),
    inverseOnSurface = Color(0xFF0C1310),
    inversePrimary = MineGreenDark,
    surfaceTint = MineGreen,
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0E7442),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA9F5C6),
    onPrimaryContainer = Color(0xFF00210F),
    secondary = Color(0xFF526800),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2F6A6),
    onSecondaryContainer = Color(0xFF182000),
    tertiary = Color(0xFF006780),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFBDE9F6),
    onTertiaryContainer = Color(0xFF00202A),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF4FAF5),
    onBackground = Color(0xFF101A13),
    surface = Color(0xFFFCFEFB),
    onSurface = Color(0xFF101A13),
    surfaceVariant = Color(0xFFE3EDE5),
    onSurfaceVariant = Color(0xFF414D45),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7FBF7),
    surfaceContainer = Color(0xFFF0F6F1),
    surfaceContainerHigh = Color(0xFFEAF1EB),
    surfaceContainerHighest = Color(0xFFE4ECE6),
    surfaceDim = Color(0xFFE0E8E1),
    surfaceBright = Color(0xFFFFFFFF),
    outline = Color(0xFF6C7A71),
    outlineVariant = Color(0xFFD0DBD3),
    inverseSurface = Color(0xFF1B2720),
    inverseOnSurface = Color(0xFFE6EFE9),
    inversePrimary = MineGreen,
    surfaceTint = Color(0xFF0E7442),
)

private val MineTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 38.sp,
        lineHeight = 44.sp,
        letterSpacing = (-1).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.6).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 23.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        letterSpacing = 0.2.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        letterSpacing = 0.3.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp,
    ),
)

private val MineShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun MineHostTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colors = when {
        useDynamic && darkTheme -> dynamicDarkColorScheme(context)
        useDynamic -> dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme && !useDynamic
                isAppearanceLightNavigationBars = !darkTheme && !useDynamic
            }
        }
    }
    MaterialTheme(
        colorScheme = colors,
        typography = MineTypography,
        shapes = MineShapes,
        content = content,
    )
}
