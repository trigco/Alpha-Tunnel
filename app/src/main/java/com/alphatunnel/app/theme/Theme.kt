package com.alphatunnel.app.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val AlphaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

private fun amoledScheme(seed: Color) = darkColorScheme(
    primary = seed,
    onPrimary = Color.Black,
    secondary = seed,
    background = AlphaColors.AmoledBackground,
    onBackground = AlphaColors.OnDark,
    surface = AlphaColors.AmoledSurface,
    onSurface = AlphaColors.OnDark,
    surfaceVariant = AlphaColors.AmoledSurfaceVariant,
    onSurfaceVariant = AlphaColors.MutedDark,
    error = AlphaColors.Error
)

private fun lightScheme(seed: Color) = lightColorScheme(
    primary = seed,
    onPrimary = Color.White,
    secondary = seed,
    error = AlphaColors.Error
)

/**
 * Material 3 theme: AMOLED pure-black matte by default, seed presets,
 * optional wallpaper dynamic colour (Android 12+). No gloss/glass effects.
 */
@Composable
fun AlphaTunnelTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoled: Boolean = true,
    seed: SeedColor = SeedColor.Emerald,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme && amoled -> amoledScheme(seed.seed)
        darkTheme -> darkColorScheme(primary = seed.seed, secondary = seed.seed, error = AlphaColors.Error)
        else -> lightScheme(seed.seed)
    }
    MaterialTheme(colorScheme = colorScheme, shapes = AlphaShapes, content = content)
}
