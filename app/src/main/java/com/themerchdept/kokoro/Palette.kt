package com.themerchdept.kokoro

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/**
 * One Flat Y2K colour theme. Same five roles as the THOR-404 kit:
 * field (background), surf (off-white panels), acc (accent), soft (second accent), ink (keylines, text, hard shadows).
 */
data class Palette(
    val id: String,
    /** Colour name from the kit. */
    val name: String,
    /** Kokoro theme name shown in the UI. */
    val theme: String,
    val field: Color,
    val surf: Color,
    val acc: Color,
    val soft: Color,
    val ink: Color,
) {
    /** Secondary text: ink pulled toward the surface colour. */
    val ink2: Color = lerp(ink, surf, 0.30f)

    /** Colours tiles cycle through. */
    val tiles: List<Color> = listOf(acc, surf, soft, ink, field)

    /** Picks ink or surf, whichever reads better on [bg]. */
    fun on(bg: Color): Color = if (contrast(ink, bg) >= contrast(surf, bg)) ink else surf

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }
}

object Palettes {
    val all = listOf(
        Palette("pink", "PINK", "HEARTBOLT", Color(0xFFF4A6C4), Color(0xFFFFE9F1), Color(0xFFD6337A), Color(0xFFFF7FB0), Color(0xFF3A1A2A)),
        Palette("amber", "AMBER", "AFTERGLOW", Color(0xFFDADADA), Color(0xFFF5F5F3), Color(0xFFF26A33), Color(0xFFFF9A5C), Color(0xFF2E2E33)),
        Palette("lavender", "LAVENDER", "STORMHEART", Color(0xFFD9D3F5), Color(0xFFFAF8FF), Color(0xFF7B5CE0), Color(0xFFA88CFF), Color(0xFF2D2552)),
        Palette("white", "WHITE", "HEART.EXE", Color(0xFFD4D4D4), Color(0xFFF7F7F7), Color(0xFF262626), Color(0xFF6A6A6A), Color(0xFF222222)),
        Palette("aqua", "AQUA", "FROSTBYTE", Color(0xFF36CBF0), Color(0xFFFFFFFF), Color(0xFF0E8FB5), Color(0xFF6FD8F4), Color(0xFF2E2E2E)),
        Palette("cobalt", "COBALT", "BLUESCREEN", Color(0xFFD3EAFA), Color(0xFFF7FCFF), Color(0xFF3E8FD0), Color(0xFF7CC0F2), Color(0xFF1F4466)),
        Palette("red", "RED", "HOTWIRE", Color(0xFFEE5A5A), Color(0xFFFFFFFF), Color(0xFF7A2A2A), Color(0xFFF08A85), Color(0xFF1E0E0E)),
        Palette("green", "GREEN", "GREENSCREEN", Color(0xFF8EE07A), Color(0xFFF4FFEF), Color(0xFF1E9E4A), Color(0xFF63D27F), Color(0xFF12301C)),
        // dark theme: black field, pumpkin accent, bone-white ink for text and keylines
        Palette("halloween", "BLACK / ORANGE", "WITCHING HOUR", Color(0xFF121212), Color(0xFF242424), Color(0xFFFF7518), Color(0xFFFFA24A), Color(0xFFFFE8CF)),
        // HEART.EXE flipped: black field, white accent, white ink
        Palette("void", "BLACK / WHITE", "VOID.EXE", Color(0xFF0E0E0E), Color(0xFF1E1E1E), Color(0xFFF2F2F2), Color(0xFF8A8A8A), Color(0xFFF5F5F5)),
        Palette("creme", "CREME", "SOFTSERVE", Color(0xFFEFE3CC), Color(0xFFFFF9EE), Color(0xFFC97B4A), Color(0xFFE8B98A), Color(0xFF3B2A1E)),
    )

    fun byId(id: String): Palette = all.firstOrNull { it.id == id } ?: all[0]
}

val LocalPal = staticCompositionLocalOf { Palettes.all[0] }
