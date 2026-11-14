package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Quantum Obsidian & Deep Holographic Glass Surfaces
val JarvisObsidian = Color(0xFF030712)
val JarvisSurface = Color(0xFF081124)
val JarvisSurfaceVariant = Color(0xFF0F1D3A)
val JarvisCardElevated = Color(0xFF16294F)

// Stark Hyper-Cyan & Quantum Plasma Accents
val JarvisCyan = Color(0xFF00F0FF)
val JarvisCyanContainer = Color(0xFF003B4A)
val JarvisOnCyanContainer = Color(0xFFC4FAFF)

// Stark Quantum Plasma Gold / Amber
val JarvisAmber = Color(0xFFFFB800)
val JarvisAmberContainer = Color(0xFF4A3000)
val JarvisOnAmberContainer = Color(0xFFFFE599)

// Bio-Reactor Emerald, Neural Violet & Crimson Alert
val JarvisEmerald = Color(0xFF00E699)
val JarvisPurple = Color(0xFFA855F7)
val JarvisRose = Color(0xFFFF2E63)
val JarvisPlasmaGold = Color(0xFFFFD166)
val JarvisElectricBlue = Color(0xFF38BDF8)

val JarvisTextPrimary = Color(0xFFF8FAFC)
val JarvisTextSecondary = Color(0xFF94A3B8)
val JarvisOutline = Color(0xFF233B6E)

// Reusable Futuristic HUD Gradient Brushes
object JarvisGradients {
    val backgroundMeshGradient: Brush
        get() = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF050D22),
                Color(0xFF030712),
                Color(0xFF070F26)
            )
        )

    val cardGlassGradient: Brush
        get() = Brush.linearGradient(
            colors = listOf(
                Color(0xFF101F3F).copy(alpha = 0.88f),
                Color(0xFF081124).copy(alpha = 0.94f)
            )
        )

    val cyanPlasmaBorderGradient: Brush
        get() = Brush.linearGradient(
            colors = listOf(
                JarvisCyan.copy(alpha = 0.78f),
                JarvisPurple.copy(alpha = 0.55f),
                JarvisAmber.copy(alpha = 0.72f)
            )
        )

    val goldEmeraldBorderGradient: Brush
        get() = Brush.linearGradient(
            colors = listOf(
                JarvisAmber.copy(alpha = 0.82f),
                JarvisEmerald.copy(alpha = 0.65f),
                JarvisCyan.copy(alpha = 0.70f)
            )
        )
}
