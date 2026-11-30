package com.mytracker.app.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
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
    background = Color(0xFFF8FAF8),
    onBackground = Color(0xFF17251B),
    surface = Color.White,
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

object TrackerSpacing {
    val small = 8.dp
    val medium = 16.dp
    val large = 24.dp
    val extraLarge = 32.dp
}

@Composable
fun MyTrackerTheme(content: @Composable () -> Unit) {
    // Keep the chosen green/white palette, independent of the device wallpaper.
    MaterialTheme(
        colorScheme = TrackerColors,
        typography = Typography(),
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}
