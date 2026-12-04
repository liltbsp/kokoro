package com.themerchdept.kokoro

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import java.io.File

/**
 * Trackpad cursors, all drawn on a 32×32 grid in the current theme.
 * Each one points at its hotspot (where the click lands), mostly the top-left tip.
 */
object Cursors {
    val names = listOf("ARROW", "HEART", "KUNAI", "KATANA", "SPADE", "SHURIKEN", "CUSTOM")
    const val CUSTOM = 6

    fun customFile(): File? = Backup.dir().listFiles()?.firstOrNull { it.isFile && it.nameWithoutExtension == "cursor" }

    /** Click point in grid units (0..32). */
    fun hotspot(kind: Int): Offset = when (kind) {
        1 -> Offset(6.6f, 6.6f)   // heart tip
        2 -> Offset(2f, 2f)       // kunai point
        3 -> Offset(2f, 2f)       // katana point
        4 -> Offset(6.4f, 6.4f)   // spade tip
        5 -> Offset(4f, 4f)       // shuriken point
        else -> Offset(1.5f, 1.5f)
    }
}

/** Draws cursor [kind] filling the composable (square). */
@Composable
fun CursorIcon(kind: Int, modifier: Modifier) {
    val pal = AppState.palette
    if (kind == Cursors.CUSTOM) {
        val f = Cursors.customFile()
        val img = f?.let { rememberFileImage(it.absolutePath, 128) }
        if (img != null) { Image(img, null, contentScale = ContentScale.Fit, modifier = modifier); return }
    }
    Canvas(modifier) {
        val s = size.minDimension / 32f
        withTransform({ scale(s, s, Offset.Zero) }) {
            when (kind) {
                1 -> heart(pal.acc, pal.soft, pal.ink)
                2 -> kunai(pal.surf, pal.acc, pal.ink)
                3 -> katana(pal.surf, pal.acc, pal.soft, pal.ink)
                4 -> spade(pal.ink, pal.acc, pal.surf)
                5 -> shuriken(pal.surf, pal.acc, pal.ink)
                else -> arrow(pal.acc, pal.ink)
            }
        }
    }
}

private const val SW = 1.6f

private fun DrawScope.fillStroke(p: Path, fill: Color, ink: Color, sw: Float = SW) {
    drawPath(p, fill)
    drawPath(p, ink, style = Stroke(sw, join = StrokeJoin.Round))
}

private fun DrawScope.arrow(fill: Color, ink: Color) {
    val p = Path().apply {
        moveTo(1.5f, 1.5f); lineTo(1.5f, 25f); lineTo(7.5f, 19f); lineTo(11.5f, 28.5f)
        lineTo(15.5f, 26.5f); lineTo(11.5f, 17.5f); lineTo(19.5f, 17.5f); close()
    }
    drawPath(p, ink, style = Stroke(SW * 2.2f, join = StrokeJoin.Round))
    fillStroke(p, fill, ink)
}

/** Heart, turned so its point is the hotspot at the top-left. */
private fun DrawScope.heart(fill: Color, shine: Color, ink: Color) {
    rotate(135f, Offset(16f, 16f)) {
        val p = Path().apply {
            moveTo(16f, 29f)
            cubicTo(2f, 19f, 3.5f, 6f, 10.5f, 5.5f)
            cubicTo(13.5f, 5.3f, 15.3f, 7.3f, 16f, 9.5f)
            cubicTo(16.7f, 7.3f, 18.5f, 5.3f, 21.5f, 5.5f)
            cubicTo(28.5f, 6f, 30f, 19f, 16f, 29f)
            close()
        }
        fillStroke(p, fill, ink, 1.8f)
        drawArc(shine, 200f, 70f, false, Offset(7.5f, 8.5f), Size(7f, 7f), style = Stroke(1.8f, cap = StrokeCap.Round))
    }
}

/** Spade (♠ shape, drawn), point at the hotspot. */
private fun DrawScope.spade(fill: Color, stem: Color, shine: Color) {
    rotate(-45f, Offset(16f, 16f)) {
        val body = Path().apply {
            moveTo(16f, 3f)
            cubicTo(22f, 9f, 29f, 13f, 27.5f, 19.5f)
            cubicTo(26.5f, 24f, 20f, 24.5f, 16.8f, 20.5f)
            lineTo(15.2f, 20.5f)
            cubicTo(12f, 24.5f, 5.5f, 24f, 4.5f, 19.5f)
            cubicTo(3f, 13f, 10f, 9f, 16f, 3f)
            close()
        }
        val foot = Path().apply { moveTo(16f, 18.5f); lineTo(20.5f, 29f); lineTo(11.5f, 29f); close() }
        fillStroke(foot, stem, fill, 1.6f)
        drawPath(body, fill)
        drawPath(body, fill, style = Stroke(1.6f, join = StrokeJoin.Round))
        drawArc(shine, 200f, 60f, false, Offset(7.5f, 12f), Size(7f, 7f), style = Stroke(1.6f, cap = StrokeCap.Round))
    }
}

/** Draws along a diagonal: x runs from the tip at (2,2) toward the bottom-right, y is across the blade. */
private inline fun DrawScope.diagonal(crossinline block: DrawScope.() -> Unit) {
    withTransform({ translate(2f, 2f); rotate(45f, Offset.Zero) }) { block() }
}

private fun DrawScope.kunai(steel: Color, wrap: Color, ink: Color) = diagonal {
    // leaf blade
    val blade = Path().apply {
        moveTo(0f, 0f); cubicTo(5f, -4.2f, 11f, -4.2f, 14f, -1.4f); lineTo(14f, 1.4f); cubicTo(11f, 4.2f, 5f, 4.2f, 0f, 0f); close()
    }
    fillStroke(blade, steel, ink)
    drawLine(ink.copy(alpha = 0.55f), Offset(2f, 0f), Offset(13f, 0f), 0.9f)
    // wrapped handle
    val grip = Path().apply { moveTo(14f, -1.3f); lineTo(27f, -1.3f); lineTo(27f, 1.3f); lineTo(14f, 1.3f); close() }
    fillStroke(grip, wrap, ink, 1.3f)
    for (k in 0 until 5) {
        val x = 15.5f + k * 2.4f
        drawLine(ink, Offset(x, -1.3f), Offset(x + 1.4f, 1.3f), 0.9f)
    }
    // ring pommel
    drawCircle(steel, 3.2f, Offset(30.6f, 0f))
    drawCircle(ink, 3.2f, Offset(30.6f, 0f), style = Stroke(1.4f))
    drawCircle(ink, 1.2f, Offset(30.6f, 0f), style = Stroke(1f))
}

private fun DrawScope.katana(steel: Color, wrap: Color, guard: Color, ink: Color) = diagonal {
    // long, slightly curved blade with an angled point
    val blade = Path().apply {
        moveTo(0f, 0.2f); lineTo(3f, -1.6f)
        quadraticTo(15f, -2.6f, 26f, -1.9f)
        lineTo(26f, 1.1f)
        quadraticTo(15f, 1.3f, 3f, 1.2f)
        close()
    }
    fillStroke(blade, steel, ink, 1.3f)
    drawLine(ink.copy(alpha = 0.5f), Offset(4f, -0.3f), Offset(25f, -0.6f), 0.7f)
    // tsuba (guard)
    drawOval(guard, Offset(25.6f, -3.4f), Size(2.6f, 6.6f))
    drawOval(ink, Offset(25.6f, -3.4f), Size(2.6f, 6.6f), style = Stroke(1.1f))
    // tsuka (handle) with diamond wrap
    val grip = Path().apply { moveTo(28.2f, -1.5f); lineTo(40f, -1.5f); lineTo(40.8f, 0f); lineTo(40f, 1.5f); lineTo(28.2f, 1.5f); close() }
    fillStroke(grip, wrap, ink, 1.2f)
    for (k in 0 until 4) {
        val x = 29.4f + k * 2.8f
        val d = Path().apply { moveTo(x, 0f); lineTo(x + 1.2f, -1f); lineTo(x + 2.4f, 0f); lineTo(x + 1.2f, 1f); close() }
        drawPath(d, steel)
        drawPath(d, ink, style = Stroke(0.6f))
    }
}

private fun DrawScope.shuriken(steel: Color, center: Color, ink: Color) {
    rotate(45f, Offset(16f, 16f)) {
        val p = Path()
        for (i in 0 until 8) {
            val a = Math.toRadians(-90.0 + i * 45.0)
            val r = if (i % 2 == 0) 13.2f else 4.2f
            val x = 16f + (r * kotlin.math.cos(a)).toFloat()
            val y = 16f + (r * kotlin.math.sin(a)).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        fillStroke(p, steel, ink)
        drawCircle(center, 2.6f, Offset(16f, 16f))
        drawCircle(ink, 2.6f, Offset(16f, 16f), style = Stroke(1.2f))
    }
}
