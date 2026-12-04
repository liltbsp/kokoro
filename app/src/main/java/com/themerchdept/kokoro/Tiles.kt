package com.themerchdept.kokoro

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

// ======================================================================
// Tile shapes (no triangles): soft chamfer, rounded, circle, squircle, hexagon, or random per tile
// ======================================================================
/** Superellipse (n = 4): the iOS-ish "squircle". */
object SquircleShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val a = size.width / 2f
        val b = size.height / 2f
        val p = Path()
        val steps = 72
        for (i in 0..steps) {
            val t = (i.toDouble() / steps) * 2 * Math.PI
            val c = cos(t); val s = sin(t)
            val x = a + a * sign(c) * abs(c).pow(0.5)
            val y = b + b * sign(s) * abs(s).pow(0.5)
            if (i == 0) p.moveTo(x.toFloat(), y.toFloat()) else p.lineTo(x.toFloat(), y.toFloat())
        }
        p.close()
        return Outline.Generic(p)
    }
}

/** Pointy-top hexagon with slightly softened proportions. */
object HexShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val q = h * 0.25f
        val p = Path().apply {
            moveTo(w / 2f, 0f)
            lineTo(w, q)
            lineTo(w, h - q)
            lineTo(w / 2f, h)
            lineTo(0f, h - q)
            lineTo(0f, q)
            close()
        }
        return Outline.Generic(p)
    }
}

object TileShapes {
    val names = listOf("SOFT CHAMFER", "ROUNDED", "CIRCLE", "SQUIRCLE", "HEXAGON", "RANDOM")
    const val COUNT = 6

    /** Resolves RANDOM to a stable shape per tile so the grid doesn't reshuffle every frame. */
    fun kind(key: String): Int {
        val s = Store.settings.shape
        return if (s >= 5) Math.floorMod(key.hashCode() * 31 + 7, 5) else s.coerceIn(0, 4)
    }

    /** Circle/squircle/hexagon want a square box and centered content. */
    fun isRound(kind: Int) = kind >= 2

    @Composable
    fun shape(kind: Int, cut: Float): Shape = when (kind) {
        1 -> RoundedCornerShape((cut * 1.5f).u)
        2 -> CircleShape
        3 -> SquircleShape
        4 -> HexShape
        else -> SoftChamfer(cut.u, (cut * 0.9f).u)
    }
}

/**
 * A grid tile with the chosen shape, a springy lift/press when selected, eased colour
 * changes and the cursor outline. [content] gets `round = true` when it should centre its labels.
 */
@Composable
fun ShapedTile(
    key: String,
    sel: Boolean,
    fill: Color,
    modifier: Modifier = Modifier,
    cut: Float = 14f,
    stroke: Float = 2f,
    shadow: Float = 4f,
    dim: Boolean = false,
    content: @Composable BoxScope.(round: Boolean) -> Unit,
) {
    val pal = LocalPal.current
    val kind = TileShapes.kind(key)
    val round = TileShapes.isRound(kind)
    val shape = TileShapes.shape(kind, cut)
    val lift by animateFloatAsState(if (sel) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "lift")
    val col by animateColorAsState(fill, tween(160), label = "fill")
    val liftU = 3.u
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val box = if (round) Modifier.size(minOf(maxWidth, maxHeight)) else Modifier.fillMaxSize()
        Box(box.graphicsLayer { val s = 1f + 0.035f * lift; scaleX = s; scaleY = s }) {
            Panel(
                Modifier.fillMaxSize().offset(liftU * -lift, liftU * -lift),
                fill = col, cut = cut, shape = shape,
                stroke = stroke + 0.6f * lift,
                shadow = if (dim) 0f else shadow + 4f * lift,
            ) { content(round) }
            if (sel) Box(Modifier.matchParentSize().offset(-liftU, -liftU)) { CursorFrame(shape) }
        }
    }
}

// ======================================================================
// Page turns slide instead of snapping
// ======================================================================
@Composable
fun PageSlide(page: Int, modifier: Modifier = Modifier, content: @Composable (Int) -> Unit) {
    AnimatedContent(
        targetState = page,
        modifier = modifier,
        transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInHorizontally(tween(170, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { w -> dir * w / 3 } + fadeIn(tween(120))) togetherWith
                (slideOutHorizontally(tween(150)) { w -> -dir * w / 3 } + fadeOut(tween(100)))
        },
        label = "pageSlide",
    ) { p -> content(p) }
}

// ======================================================================
// Console line art behind system folders
// ======================================================================
object ConsoleArt {
    private val kindFor = mapOf(
        "gb" to "tall", "gbc" to "tall",
        "gba" to "wide", "gamegear" to "wide", "lynx" to "wide", "wonderswan" to "wide", "wswan" to "wide",
        "ngp" to "wide", "ngpc" to "wide", "psp" to "wide", "psvita" to "wide",
        "nds" to "clamshell", "n3ds" to "clamshell", "3ds" to "clamshell",
        "nes" to "cart", "snes" to "cart", "n64" to "cart", "genesis" to "cart", "megadrive" to "cart",
        "sega32x" to "cart", "mastersystem" to "cart", "pcengine" to "cart", "tg16" to "cart",
        "neogeo" to "cart", "atari2600" to "cart", "atari7800" to "cart", "fds" to "cart", "sg1000" to "cart",
        "psx" to "disc", "segacd" to "disc", "saturn" to "disc", "dreamcast" to "disc", "gc" to "disc",
        "pcenginecd" to "disc", "3do" to "disc",
        "ps2" to "tower", "wii" to "tower", "ps3" to "tower", "xbox" to "tower",
        "switch" to "hybrid", "wiiu" to "hybrid",
        "arcade" to "arcade", "mame" to "arcade", "fbneo" to "arcade", "cps" to "arcade", "naomi" to "arcade",
        "virtualboy" to "headset",
    )

    fun res(systemId: String): Int? = when (kindFor[systemId] ?: guess(systemId)) {
        "tall" -> R.drawable.console_tall
        "wide" -> R.drawable.console_wide
        "clamshell" -> R.drawable.console_clamshell
        "cart" -> R.drawable.console_cart
        "disc" -> R.drawable.console_disc
        "tower" -> R.drawable.console_tower
        "hybrid" -> R.drawable.console_hybrid
        "arcade" -> R.drawable.console_arcade
        "headset" -> R.drawable.console_headset
        else -> null
    }

    private fun guess(id: String): String? {
        val s = Systems.byId(id) ?: return null
        val n = (s.name + " " + s.code).lowercase()
        return when {
            "arcade" in n -> "arcade"
            "portable" in n || "handheld" in n || "pocket" in n -> "wide"
            "cd" in n || "disc" in n -> "disc"
            else -> "cart"
        }
    }
}

/** Palette-tinted blueprint drawing: light lines on dark themes, ink lines on light ones. */
@Composable
fun ConsoleImage(res: Int, alpha: Float = 0.0f, modifier: Modifier = Modifier.fillMaxSize(), tint: Color? = null) {
    val pal = LocalPal.current
    val dark = pal.field.luminance() < 0.45f
    Image(
        painterResource(res), contentDescription = null,
        contentScale = ContentScale.Fit,
        colorFilter = ColorFilter.tint(tint ?: if (dark) (if (pal.surf.luminance() > 0.5f) pal.surf else pal.ink) else pal.ink),
        alpha = if (alpha > 0f) alpha else if (dark) 0.30f else 0.16f,
        modifier = modifier,
    )
}

/** Icons-per-page presets for the Home and Apps grids (columns × rows). */
object GridSize {
    val sizes = listOf(3 to 2, 4 to 2, 4 to 3, 5 to 3, 6 to 3, 6 to 4)
    private val cur get() = sizes[Store.settings.gridSize.coerceIn(0, sizes.lastIndex)]
    val cols: Int get() = cur.first
    val rows: Int get() = cur.second
    val per: Int get() = cols * rows
    fun label(i: Int) = sizes[i].let { (c, r) -> "${c}×${r} · ${c * r} PER PAGE" }
    /** Text/icon scale for denser grids. */
    val scale: Float get() = when (per) { in 0..6 -> 1.25f; in 7..8 -> 1.1f; in 9..12 -> 1f; in 13..15 -> 0.85f; else -> 0.72f }
}

/** Full-bleed art tile: the image fills the theme's tile shape, no labels on top. */
@Composable
fun ArtTile(key: String, sel: Boolean, img: androidx.compose.ui.graphics.ImageBitmap?, fallback: String, modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    val inset = 4f
    val shape = innerTileShape(key, 12f, inset)
    ShapedTile(key, sel, if (sel) pal.acc else pal.surf, modifier, cut = 12f, stroke = 2f, shadow = 3f) { _ ->
        if (img != null) {
            Image(img, null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().padding(inset.u).clip(shape))
        } else {
            Tx(fallback.uppercase(), 9f, pal.on(if (sel) pal.acc else pal.surf), maxLines = 3,
                align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(8.u))
        }
    }
}

/** The tile's own shape, shrunk evenly by [inset] (same chamfer/corner curve, parallel to the keyline). */
@Composable
fun innerTileShape(key: String, cut: Float, inset: Float = 4f): androidx.compose.ui.graphics.Shape = when (val kind = TileShapes.kind(key)) {
    0 -> bevelShape(cut, inset)
    1 -> RoundedCornerShape(((cut * 1.5f) - inset).coerceAtLeast(0f).u)
    else -> TileShapes.shape(kind, cut)
}

/** Custom tile art (folders, systems, apps' full images) sitting inside the tile with an even bevel. */
@Composable
fun BoxScope.TileArtInset(key: String, style: TileStyle, cut: Float, inset: Float = 4f): Boolean {
    val appId = when { key.startsWith("app:") -> key.removePrefix("app:"); key.startsWith("dock:") -> key.removePrefix("dock:"); else -> null }
    if (appId != null && appId in Store.iconFull) {
        val app = AppsRepo.byId(appId)
        val img = app?.let { AppsRepo.bigIcon(it) }
        if (img != null) {
            androidx.compose.foundation.Image(img, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.matchParentSize().padding(inset.u).clip(innerTileShape(key, cut, inset)))
            return true
        }
    }
    if (style.activeArt.isEmpty() || !java.io.File(style.activeArt).isFile) return false
    Box(Modifier.matchParentSize().padding(inset.u).clip(innerTileShape(key, cut, inset))) { TileArt(style) }
    return true
}
