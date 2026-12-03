package com.themerchdept.kokoro

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Flat Y2K pictograms, drawn on a 100×100 grid with a keyline and an optional hard shadow. */
enum class G { STAR, CLOCK, METER, SPARKLE, PLUS, PAD, CART, NOTE, GEAR, SEARCH, GRID, TROPHY, HEART, DISC, FOLDER, BELL }

@Composable
fun Glyph(kind: G, fill: Color, modifier: Modifier = Modifier, shadow: Boolean = true) {
    val pal = LocalPal.current
    Canvas(modifier) {
        val m = size.minDimension
        val s = m / 100f
        val ox = (size.width - m) / 2f
        val oy = (size.height - m) / 2f
        if (shadow) {
            withTransform({ translate(ox + 6f * s, oy + 6f * s); scale(s, s, Offset.Zero) }) {
                drawGlyph(kind, pal.ink, pal.ink, pal, silhouette = true)
            }
        }
        withTransform({ translate(ox, oy); scale(s, s, Offset.Zero) }) {
            drawGlyph(kind, fill, pal.ink, pal, silhouette = false)
        }
    }
}

private fun poly(vararg p: Float): Path = Path().apply {
    moveTo(p[0], p[1])
    var i = 2
    while (i < p.size) { lineTo(p[i], p[i + 1]); i += 2 }
    close()
}

private fun chamfer(x: Float, y: Float, w: Float, h: Float, c: Float): Path =
    poly(x + c, y, x + w, y, x + w, y + h - c, x + w - c, y + h, x, y + h, x, y + c)

private const val SW = 5f

private fun DrawScope.shape(p: Path, fill: Color, ink: Color, sw: Float = SW) {
    drawPath(p, fill)
    drawPath(p, ink, style = Stroke(width = sw, join = StrokeJoin.Round))
}

private fun DrawScope.ring(c: Offset, r: Float, fill: Color, ink: Color, sw: Float = SW) {
    drawCircle(fill, r, c)
    drawCircle(ink, r, c, style = Stroke(sw))
}

private fun DrawScope.drawGlyph(kind: G, fill: Color, ink: Color, pal: Palette, silhouette: Boolean) {
    val detail = !silhouette
    val two = if (silhouette) ink else pal.acc
    val light = if (silhouette) ink else pal.surf
    when (kind) {
        G.STAR -> {
            val pts = FloatArray(20)
            for (i in 0 until 10) {
                val a = -PI / 2 + i * PI / 5
                val r = if (i % 2 == 0) 48.0 else 21.0
                pts[i * 2] = (50 + r * cos(a)).toFloat()
                pts[i * 2 + 1] = (54 + r * sin(a)).toFloat()
            }
            shape(poly(*pts), fill, ink)
        }
        G.CLOCK -> {
            ring(Offset(50f, 50f), 44f, fill, ink)
            if (detail) {
                for (i in 0 until 12) {
                    val a = i * PI / 6
                    val r1 = if (i % 3 == 0) 29f else 33f
                    drawLine(ink, Offset(50 + r1 * cos(a).toFloat(), 50 + r1 * sin(a).toFloat()), Offset(50 + 38 * cos(a).toFloat(), 50 + 38 * sin(a).toFloat()), 3f)
                }
                drawLine(ink, Offset(50f, 50f), Offset(50f, 22f), 6f, StrokeCap.Square)
                drawLine(two, Offset(50f, 50f), Offset(70f, 60f), 6f, StrokeCap.Square)
                drawRect(ink, Offset(45f, 45f), Size(10f, 10f))
            }
        }
        G.METER -> {
            val hs = floatArrayOf(34f, 52f, 70f, 92f)
            hs.forEachIndexed { i, h ->
                val col = if (silhouette) ink else if (i == 3) pal.acc else fill
                shape(chamfer(6f + i * 23f, 96f - h, 19f, h, 5f), col, ink)
            }
        }
        G.SPARKLE -> {
            val big = Path().apply {
                moveTo(44f, 4f); quadraticTo(50f, 40f, 86f, 46f); quadraticTo(50f, 52f, 44f, 92f)
                quadraticTo(38f, 52f, 4f, 46f); quadraticTo(38f, 40f, 44f, 4f); close()
            }
            val small = Path().apply {
                moveTo(82f, 62f); quadraticTo(84f, 74f, 96f, 77f); quadraticTo(84f, 80f, 82f, 96f)
                quadraticTo(80f, 80f, 68f, 77f); quadraticTo(80f, 74f, 82f, 62f); close()
            }
            shape(big, fill, ink); shape(small, fill, ink)
        }
        G.PLUS -> shape(poly(36f, 6f, 64f, 6f, 64f, 36f, 94f, 36f, 94f, 64f, 64f, 64f, 64f, 94f, 36f, 94f, 36f, 64f, 6f, 64f, 6f, 36f, 36f, 36f), fill, ink)
        G.PAD -> {
            shape(poly(18f, 24f, 82f, 24f, 96f, 38f, 96f, 70f, 84f, 82f, 66f, 82f, 58f, 72f, 42f, 72f, 34f, 82f, 16f, 82f, 4f, 70f, 4f, 38f), fill, ink)
            if (detail) {
                drawPath(poly(20f, 46f, 28f, 46f, 28f, 38f, 36f, 38f, 36f, 46f, 44f, 46f, 44f, 54f, 36f, 54f, 36f, 62f, 28f, 62f, 28f, 54f, 20f, 54f), ink)
                ring(Offset(70f, 44f), 6f, pal.acc, ink, 3f)
                ring(Offset(80f, 56f), 6f, pal.soft, ink, 3f)
            }
        }
        G.CART -> {
            shape(poly(22f, 4f, 86f, 4f, 86f, 96f, 14f, 96f, 14f, 26f, 22f, 26f), fill, ink)
            if (detail) {
                shape(chamfer(26f, 30f, 48f, 40f, 8f), pal.acc, ink, 4f)
                drawRect(light, Offset(34f, 40f), Size(20f, 5f))
                drawRect(light, Offset(34f, 50f), Size(30f, 5f))
                for (i in 0 until 6) drawRect(ink, Offset(28f + i * 8f, 80f), Size(4f, 12f))
            }
        }
        G.NOTE -> {
            shape(poly(34f, 22f, 88f, 10f, 88f, 26f, 40f, 37f), fill, ink)
            drawRect(ink, Offset(34f, 22f), Size(6f, 54f))
            drawRect(ink, Offset(82f, 10f), Size(6f, 56f))
            ring(Offset(26f, 78f), 14f, fill, ink)
            ring(Offset(74f, 68f), 14f, fill, ink)
        }
        G.GEAR -> {
            val pts = ArrayList<Float>()
            for (i in 0 until 8) {
                val base = i * PI / 4
                listOf(-0.30 to 34.0, -0.17 to 47.0, 0.17 to 47.0, 0.30 to 34.0).forEach { (da, r) ->
                    pts += (50 + r * cos(base + da)).toFloat(); pts += (50 + r * sin(base + da)).toFloat()
                }
            }
            shape(poly(*pts.toFloatArray()), fill, ink)
            ring(Offset(50f, 50f), 14f, if (silhouette) ink else pal.field, ink)
        }
        G.SEARCH -> {
            shape(poly(58f, 66f, 66f, 58f, 94f, 86f, 86f, 94f), ink, ink)
            ring(Offset(42f, 42f), 30f, fill, ink, 7f)
            if (detail) drawArc(light, 200f, 70f, false, Offset(22f, 22f), Size(40f, 40f), style = Stroke(5f, cap = StrokeCap.Round))
        }
        G.GRID -> {
            shape(chamfer(6f, 6f, 40f, 40f, 8f), fill, ink)
            shape(chamfer(54f, 6f, 40f, 40f, 8f), if (silhouette) ink else pal.acc, ink)
            shape(chamfer(6f, 54f, 40f, 40f, 8f), if (silhouette) ink else pal.soft, ink)
            shape(chamfer(54f, 54f, 40f, 40f, 8f), fill, ink)
        }
        G.TROPHY -> {
            shape(poly(8f, 14f, 24f, 14f, 24f, 22f, 16f, 22f, 16f, 34f, 26f, 44f, 20f, 50f, 8f, 38f), fill, ink, 4f)
            shape(poly(92f, 14f, 76f, 14f, 76f, 22f, 84f, 22f, 84f, 34f, 74f, 44f, 80f, 50f, 92f, 38f), fill, ink, 4f)
            shape(poly(22f, 6f, 78f, 6f, 78f, 36f, 62f, 58f, 38f, 58f, 22f, 36f), fill, ink)
            shape(poly(42f, 58f, 58f, 58f, 58f, 76f, 42f, 76f), fill, ink)
            shape(chamfer(26f, 76f, 48f, 18f, 5f), if (silhouette) ink else pal.acc, ink)
            if (detail) drawRect(light, Offset(32f, 14f), Size(8f, 26f))
        }
        G.HEART -> {
            val p = Path().apply {
                moveTo(50f, 92f)
                cubicTo(-14f, 46f, 18f, -4f, 50f, 28f)
                cubicTo(82f, -4f, 114f, 46f, 50f, 92f)
                close()
            }
            shape(p, fill, ink)
            if (detail) drawArc(light, 200f, 60f, false, Offset(20f, 22f), Size(30f, 30f), style = Stroke(6f, cap = StrokeCap.Round))
        }
        G.DISC -> {
            ring(Offset(50f, 50f), 46f, fill, ink)
            if (detail) {
                drawArc(pal.soft, 200f, 50f, true, Offset(4f, 4f), Size(92f, 92f))
                drawArc(pal.soft, 20f, 50f, true, Offset(4f, 4f), Size(92f, 92f))
                drawArc(pal.acc, 260f, 25f, true, Offset(4f, 4f), Size(92f, 92f))
                drawArc(pal.acc, 80f, 25f, true, Offset(4f, 4f), Size(92f, 92f))
                drawCircle(ink, 46f, Offset(50f, 50f), style = Stroke(SW))
            }
            ring(Offset(50f, 50f), 16f, light, ink, 4f)
            drawCircle(if (silhouette) ink else pal.field, 6f, Offset(50f, 50f))
        }
        G.FOLDER -> {
            shape(poly(6f, 22f, 6f, 10f, 40f, 10f, 50f, 22f, 94f, 22f, 94f, 82f, 84f, 92f, 6f, 92f), fill, ink)
            if (detail) drawLine(ink, Offset(6f, 32f), Offset(94f, 32f), 4f)
        }
        G.BELL -> {
            val p = Path().apply {
                moveTo(50f, 8f)
                cubicTo(76f, 8f, 80f, 30f, 80f, 48f)
                lineTo(80f, 62f)
                lineTo(92f, 76f)
                lineTo(8f, 76f)
                lineTo(20f, 62f)
                lineTo(20f, 48f)
                cubicTo(20f, 30f, 24f, 8f, 50f, 8f)
                close()
            }
            ring(Offset(50f, 84f), 11f, fill, ink)
            shape(p, fill, ink)
            if (detail) drawArc(light, 200f, 50f, false, Offset(28f, 20f), Size(26f, 40f), style = Stroke(6f, cap = StrokeCap.Round))
        }
    }
}
