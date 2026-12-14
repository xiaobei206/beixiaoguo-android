package com.beixiaoguo.mobile.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = Color(0xFF4A8C2A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC3E58F),
    onPrimaryContainer = Color(0xFF0F2400),
    secondary = Color(0xFF56624B),
    onSecondary = Color.White,
    background = Color(0xFFFDFDF8),
    onBackground = Color(0xFF1A1C18),
    surface = Color(0xFFFDFDF8),
    onSurface = Color(0xFF1A1C18),
    surfaceVariant = Color(0xFFE0E4D6),
    onSurfaceVariant = Color(0xFF5B6052),
    surfaceContainerHigh = Color(0xFFEBECE5),
    outlineVariant = Color(0xFFC4C8BA),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7CC24A),
    onPrimary = Color(0xFF0F2A00),
    primaryContainer = Color(0xFF2F5E1C),
    onPrimaryContainer = Color(0xFFC3E58F),
    secondary = Color(0xFFBECBAE),
    onSecondary = Color(0xFF29341F),
    background = Color(0xFF121410),
    onBackground = Color(0xFFE2E3DC),
    surface = Color(0xFF121410),
    onSurface = Color(0xFFE2E3DC),
    surfaceVariant = Color(0xFF44483E),
    onSurfaceVariant = Color(0xFFA9AD9F),
    surfaceContainerHigh = Color(0xFF282B26),
    outlineVariant = Color(0xFF44483E),
)

private val PlayerColors = DarkColors.copy(
    background = Color.Black,
    surface = Color(0xFF121212),
    surfaceContainerLow = Color(0xFF171717),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

@Composable
fun BeixiaoguoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = AppShapes,
        content = content
    )
}

@Composable
fun PlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PlayerColors, shapes = AppShapes, content = content)
}
