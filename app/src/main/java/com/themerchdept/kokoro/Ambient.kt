package com.themerchdept.kokoro

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

fun sparklePath(cx: Float, cy: Float, r: Float): Path {
    val k = r * 0.22f
    return Path().apply {
        moveTo(cx, cy - r)
        quadraticTo(cx + k, cy - k, cx + r, cy)
        quadraticTo(cx + k, cy + k, cx, cy + r)
        quadraticTo(cx - k, cy + k, cx - r, cy)
        quadraticTo(cx - k, cy - k, cx, cy - r)
        close()
    }
}

fun DrawScope.sparkle(cx: Float, cy: Float, r: Float, fill: Color, ink: Color, sw: Float) {
    val p = sparklePath(cx, cy, r)
    drawPath(p, fill)
    drawPath(p, ink, style = Stroke(sw, join = StrokeJoin.Round))
}

fun DrawScope.starPath(cx: Float, cy: Float, r: Float, inner: Float = 0.45f): Path = Path().apply {
    for (i in 0 until 10) {
        val a = -PI / 2 + i * PI / 5
        val rr = if (i % 2 == 0) r else r * inner
        val x = cx + (rr * cos(a)).toFloat()
        val y = cy + (rr * sin(a)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/**
 * Small moving things that live in the negative space between the frame line and the content:
 * a shooting star, twinkling sparkles, an orbiting star and marching chevrons.
 * Everything is drawn in one Canvas so it costs almost nothing.
 */
@Composable
fun BoxScope.Ambient(grid: Boolean) {
    if (!Store.settings.ambient || Perf.lite) return
    val pal = LocalPal.current
    val tr = rememberInfiniteTransition(label = "ambient")
    val slow by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(11000, easing = LinearEasing)), label = "slow")
    val orbit by tr.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(6400, easing = LinearEasing)), label = "orbit")
    val tw by tr.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "tw")
    val march by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "march")
    val unit = with(LocalDensity.current) { 1.u.toPx() }

    Canvas(Modifier.matchParentSize()) {
        val u = unit
        val w = size.width
        val h = size.height
        val sw = 1.4f * u

        // --- shooting star along the top band (first ~25% of every cycle) ---
        if (slow < 0.25f) {
            val t = slow / 0.25f
            val band = if (grid) 4f * u else 17f * u
            val x = -30f * u + (w + 60f * u) * t
            val y = band + sin(t * PI).toFloat() * -2f * u
            for (k in 1..7) {
                val tx = x - k * 7f * u
                drawCircle(pal.surf.copy(alpha = 0.55f * (1f - k / 8f)), (3.2f - k * 0.35f) * u, Offset(tx, y + k * 0.25f * u))
            }
            rotate(t * 220f, Offset(x, y)) { drawPath(starPath(x, y, 5f * u), pal.soft) }
            drawPath(starPath(x, y, 5f * u), pal.ink, style = Stroke(sw, join = StrokeJoin.Round))
        }

        // --- twinkles in the side bands ---
        val spots = if (grid) listOf(Offset(w - 9f * u, h * 0.42f), Offset(9f * u, h * 0.66f))
        else listOf(Offset(w - 20f * u, h * 0.48f), Offset(20f * u, h * 0.30f), Offset(w * 0.62f, h - 17f * u))
        spots.forEachIndexed { i, o ->
            val s = 0.25f + 0.75f * abs(sin(tw + i * 2.1f))
            sparkle(o.x, o.y, 5.5f * u * s, if (i % 2 == 0) pal.surf else pal.soft, pal.ink, sw)
        }

        if (!grid) {
            // --- orbit badge, top-right corner ---
            val cx = w - 34f * u
            val cy = 22f * u
            val rx = 15f * u
            val ry = 5.5f * u
            rotate(-18f, Offset(cx, cy)) {
                drawOval(pal.ink.copy(alpha = 0.6f), Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2), style = Stroke(sw))
                drawCircle(pal.acc, 3.6f * u, Offset(cx, cy))
                drawCircle(pal.ink, 3.6f * u, Offset(cx, cy), style = Stroke(sw))
                val ox = cx + rx * cos(orbit)
                val oy = cy + ry * sin(orbit)
                drawPath(starPath(ox, oy, 3.6f * u), pal.surf)
                drawPath(starPath(ox, oy, 3.6f * u), pal.ink, style = Stroke(sw * 0.8f, join = StrokeJoin.Round))
            }

            // --- marching chevrons, bottom-right band ---
            val y = h - 17f * u
            val x0 = w - 170f * u
            val x1 = w - 60f * u
            val step = 11f * u
            clipRect(x0, y - 6f * u, x1, y + 6f * u) {
                var x = x0 - step + march * step
                while (x < x1 + step) {
                    val fade = ((x - x0) / (x1 - x0)).coerceIn(0f, 1f)
                    val a = 0.15f + 0.6f * sin(fade * PI).toFloat()
                    val p = Path().apply { moveTo(x - 3f * u, y - 4f * u); lineTo(x + 1.5f * u, y); lineTo(x - 3f * u, y + 4f * u) }
                    drawPath(p, pal.ink.copy(alpha = a), style = Stroke(2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    x += step
                }
            }
        } else {
            // --- three blinking dots sitting on the bottom frame line ---
            val y = h - 6f * u
            for (i in 0 until 3) {
                val on = ((march * 3).toInt() == i)
                drawCircle(if (on) pal.acc else pal.surf, 2.6f * u, Offset(w / 2 + (i - 1) * 8f * u, y))
                drawCircle(pal.ink, 2.6f * u, Offset(w / 2 + (i - 1) * 8f * u, y), style = Stroke(sw))
            }
        }
    }
}

/**
 * Big, quiet shapes for the open space on the right of the showcase screen:
 * a giant slow-turning ring set, the current page's glyph or system code blown up at low opacity.
 */
@Composable
fun BoxScope.Backdrop() {
    if (Perf.lite) return
    val pal = LocalPal.current
    val tr = rememberInfiniteTransition(label = "backdrop")
    // Kept as State and only read inside draw/graphicsLayer lambdas, so the frame clock
    // re-draws these layers without recomposing the whole showcase 60 times a second.
    val spin = tr.animateFloat(0f, 360f, infiniteRepeatable(tween(90000, easing = LinearEasing)), label = "bdSpin")
    val sway = tr.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "bdSway")
    val unit = with(LocalDensity.current) { 1.u.toPx() }

    var glyph: G? = null
    var code: String? = null
    var sys: String? = null
    when (val p = AppState.page) {
        Page.Home -> HomePage.tiles().getOrNull(AppState.cursor("home"))?.let { t ->
            glyph = t.glyph; code = t.code
            if (t.key.startsWith("sys:")) sys = t.key.removePrefix("sys:")
        }
        is Page.Games -> {
            if (p.col.startsWith("sys:")) sys = p.col.removePrefix("sys:")
            code = Systems.byId(p.col.removePrefix("sys:"))?.code; if (code == null) glyph = G.STAR
        }
        Page.Apps -> glyph = G.GRID
        Page.Search -> glyph = G.SEARCH
        Page.Config -> glyph = G.GEAR
        Page.Emus -> glyph = G.CART
        Page.Stats -> glyph = G.TROPHY
        Page.Tunes -> glyph = G.NOTE
        is Page.Folder -> { val f = Folders.byId(p.id); glyph = if (f?.smart == true) G.SPARKLE else G.FOLDER; if (f?.rule?.system?.isNotEmpty() == true) sys = f.rule.system }
    }

    Canvas(Modifier.matchParentSize().graphicsLayer { }) {
        val u = unit
        val c = Offset(size.width + 40f * u, size.height * 0.62f)
        rotate(spin.value, c) {
            for (k in 0 until 4) {
                val r = (230f + k * 70f) * u
                val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(28f * u * (k + 1), 18f * u), 0f)
                drawCircle(pal.ink.copy(alpha = 0.07f - k * 0.012f), r, c, style = Stroke((10f - k * 2f) * u, pathEffect = dash))
            }
        }
        drawCircle(pal.surf.copy(alpha = 0.10f), 210f * u, Offset(size.width - 150f * u, size.height * 0.56f))
    }
    val g = glyph
    val cd = code
    val art = sys?.let { ConsoleArt.res(it) }
    if (art != null) {
        // Blueprint drawing of the hardware family, cross-fading as you move between systems.
        androidx.compose.animation.Crossfade(art, animationSpec = tween(320), label = "console",
            modifier = Modifier.align(androidx.compose.ui.Alignment.CenterEnd)
                .padding(end = 0.u, top = 40.u)
                .size(560.u, 448.u)
                .graphicsLayer {
                    val sw = sway.value
                    translationY = sin(sw) * 8f * unit
                    rotationZ = sin(sw) * 1.5f
                },
        ) { r -> ConsoleImage(r) }
    } else if (g != null) {
        Glyph(
            g, pal.surf,
            Modifier.align(androidx.compose.ui.Alignment.CenterEnd)
                .padding(end = 10.u, top = 60.u)
                .size(400.u)
                .graphicsLayer { alpha = 0.10f; rotationZ = sin(sway.value) * 4f },
            shadow = false,
        )
    } else if (cd != null) {
        Tx(
            cd, if (cd.length > 3) 190f else 250f, pal.ink.copy(alpha = 0.07f), head = true,
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(end = 10.u).graphicsLayer { rotationZ = -6f + sin(sway.value) * 2f },
        )
    }
}
