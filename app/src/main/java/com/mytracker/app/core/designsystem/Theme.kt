package com.mytracker.app.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val TrackerColors = lightColorScheme(
    primary = Color(0xFF166534),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCFCE7),
    onPrimaryContainer = Color(0xFF12351F),
    secondary = Color(0xFF496451),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1EEE3),
    onSecondaryContainer = Color(0xFF17251B),
    background = Color(0xFFF4F7F5),
    onBackground = Color(0xFF17251B),
    surface = Color.White,
    surfaceTint = Color(0xFF166534),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAF8),
    surfaceContainer = Color(0xFFEDF3EE),
    surfaceContainerHigh = Color(0xFFE7EEE9),
    surfaceContainerHighest = Color(0xFFE0E8E2),
    onSurface = Color(0xFF17251B),
    surfaceVariant = Color(0xFFEDF3EE),
    onSurfaceVariant = Color(0xFF4C5D51),
    outline = Color(0xFF718376),
    outlineVariant = Color(0xFFD7E3D9),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val TrackerDarkColors = darkColorScheme(
    primary = Color(0xFF9ED8B3), onPrimary = Color(0xFF103822),
    primaryContainer = Color(0xFF244C35), onPrimaryContainer = Color(0xFFD6F5DF),
    secondary = Color(0xFFB7D0BD), onSecondary = Color(0xFF203528),
    secondaryContainer = Color(0xFF344C3D), onSecondaryContainer = Color(0xFFDAEDDF),
    background = Color(0xFF101A14), onBackground = Color(0xFFE4EDE6),
    surface = Color(0xFF19271E), onSurface = Color(0xFFE4EDE6),
    surfaceTint = Color(0xFF9ED8B3),
    surfaceContainerLowest = Color(0xFF0C150F), surfaceContainerLow = Color(0xFF152219),
    surfaceContainer = Color(0xFF19271E), surfaceContainerHigh = Color(0xFF223027),
    surfaceContainerHighest = Color(0xFF2C3B31),
    surfaceVariant = Color(0xFF26372C), onSurfaceVariant = Color(0xFFB9CBBE),
    outline = Color(0xFF8B9F91), outlineVariant = Color(0xFF405347),
)

private val TrackerTypography = Typography(
    displaySmall = TextStyle(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp),
    headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

object TrackerSpacing {
    val small = 8.dp
    val medium = 16.dp
    val large = 24.dp
    val extraLarge = 32.dp
}

@Composable
fun MyTrackerTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // Keep the chosen green/white palette, independent of the device wallpaper.
    MaterialTheme(
        colorScheme = if (darkTheme) TrackerDarkColors else TrackerColors,
        typography = TrackerTypography,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}
