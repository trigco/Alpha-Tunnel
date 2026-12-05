package com.alphatunnel.app.theme

import androidx.compose.ui.graphics.Color

/** Seed presets — one seed recolours the whole app via Material 3 roles. */
enum class SeedColor(val label: String, val seed: Color) {
    Emerald("Emerald", Color(0xFF10B981)),
    Cyan("Cyan", Color(0xFF06B6D4)),
    Purple("Purple", Color(0xFF8B5CF6)),
    Blue("Blue", Color(0xFF3B82F6)),
    Green("Green", Color(0xFF22C55E))
}

object AlphaColors {
    // AMOLED matte anchors (design doc §10)
    val AmoledBackground = Color(0xFF000000)
    val AmoledSurface = Color(0xFF0D0D10)
    val AmoledSurfaceVariant = Color(0xFF17171C)
    val OnDark = Color(0xFFF2F2F5)
    val MutedDark = Color(0xFF9C9CA6)

    val Connected = Color(0xFF10B981)
    val Connecting = Color(0xFFF59E0B)
    val Error = Color(0xFFEF4444)
}
