package io.github.deskezz_exe.reanyphone.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BrandOrange = Color(0xFFFD6E0C)

private val Colors = darkColorScheme(
    primary = BrandOrange,
    onPrimary = Color(0xFF1A0B00),
    primaryContainer = Color(0xFF4A2408),
    onPrimaryContainer = Color(0xFFFFDBC8),
    secondary = Color(0xFFE5BFA8),
    background = Color(0xFF121212),
    onBackground = Color(0xFFECE6E1),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFECE6E1),
    surfaceContainer = Color(0xFF1D1B1A),
    surfaceContainerHigh = Color(0xFF262321),
    onSurfaceVariant = Color(0xFFB5ACA6),
    outline = Color(0xFF5A524D),
    outlineVariant = Color(0xFF3A3431),
    error = Color(0xFFFF8A80),
)

@Composable
fun ReAnyPhoneTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors, content = content)
