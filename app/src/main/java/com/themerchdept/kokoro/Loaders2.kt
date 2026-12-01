package com.themerchdept.kokoro

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// Shared drawing helpers ------------------------------------------------------

private fun DrawScope.fs(p: Path, fill: Color, ink: Color, sw: Float) {
    drawPath(p, fill)
    drawPath(p, ink, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
}

private fun DrawScope.oval(cx: Float, cy: Float, rx: Float, ry: Float, fill: Color, ink: Color? = null, sw: Float = 0f) {
    drawOval(fill, Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2))
    if (ink != null) drawOval(ink, Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2), style = Stroke(sw))
}

private fun TAU() = (2 * PI).toFloat()

// ======================================================================
// 9 · KOI POND — koi circle under ripples and drifting lily pads
// ======================================================================
private fun DrawScope.koi(x: Float, y: Float, angDeg: Float, L: Float, body: Color, spot: Color, ink: Color, wig: Float, sw: Float) {
    rotate(angDeg, Offset(x, y)) {
        translate(x, y) {
            val tail = Path().apply {
                moveTo(-L * 0.34f, 0f)
                quadraticTo(-L * 0.5f, -L * 0.05f + wig * 0.4f, -L * 0.66f, -L * 0.2f + wig)
                quadraticTo(-L * 0.54f, wig * 0.5f, -L * 0.66f, L * 0.2f + wig)
                quadraticTo(-L * 0.5f, L * 0.05f + wig * 0.4f, -L * 0.34f, 0f)
                close()
            }
            fs(tail, body, ink, sw)
            oval(L * 0.12f, -L * 0.16f, L * 0.1f, L * 0.05f, body, ink, sw)
            oval(L * 0.12f, L * 0.16f, L * 0.1f, L * 0.05f, body, ink, sw)
            val b = Path().apply {
                moveTo(L * 0.5f, 0f)
                cubicTo(L * 0.42f, -L * 0.2f, -L * 0.18f, -L * 0.18f, -L * 0.38f, wig * 0.3f)
                cubicTo(-L * 0.18f, L * 0.18f, L * 0.42f, L * 0.2f, L * 0.5f, 0f)
                close()
            }
            fs(b, body, ink, sw)
            drawCircle(spot, L * 0.08f, Offset(L * 0.2f, -L * 0.04f))
            drawCircle(spot, L * 0.06f, Offset(-L * 0.05f, L * 0.05f))
            drawCircle(spot, L * 0.045f, Offset(-L * 0.2f, -L * 0.02f))
            drawCircle(ink, L * 0.025f, Offset(L * 0.38f, -L * 0.07f))
            drawCircle(ink, L * 0.025f, Offset(L * 0.38f, L * 0.07f))
        }
    }
}

@Composable
internal fun KoiPond(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val t = loopT(5200, "koiSwim")
    val wigT = loopT(700, "koiWig")
    val rip = loopT(2200, "koiRipple")
    val U = unitPx()
    val water = lerp(pal.ink, pal.acc, 0.35f)
    val pads = remember { List(6) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat()) } }
    Box(Modifier.fillMaxSize().background(water)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // caustic dots
            for (i in 0 until 60) {
                val x = ((i * 137) % 100) / 100f * w
                val y = ((i * 71) % 100) / 100f * h
                drawCircle(pal.surf.copy(alpha = 0.05f + 0.05f * abs(sin(t * TAU() + i))), (3f + (i % 4)) * U, Offset(x, y))
            }
            // ripples
            listOf(Offset(w * 0.22f, h * 0.3f), Offset(w * 0.7f, h * 0.72f), Offset(w * 0.82f, h * 0.22f)).forEachIndexed { i, c ->
                for (k in 0 until 3) {
                    val r = ((rip + k / 3f + i * 0.21f) % 1f)
                    drawCircle(pal.surf.copy(alpha = 0.35f * (1f - r)), (10f + r * 110f) * U, c, style = Stroke(2.5f * U))
                }
            }
            // koi on ellipse orbits
            val fish = listOf(
                Triple(0f, pal.surf, pal.acc), Triple(0.33f, pal.acc, pal.surf), Triple(0.66f, pal.soft, pal.ink),
            )
            fish.forEachIndexed { i, (ph, body, spot) ->
                val dir = if (i == 1) -1f else 1f
                val a = (t + ph) * TAU() * dir
                val rx = w * (0.32f - i * 0.05f)
                val ry = h * (0.30f - i * 0.04f)
                val x = w / 2 + rx * cos(a)
                val y = h / 2 + ry * sin(a)
                val tx = -rx * sin(a) * dir
                val ty = ry * cos(a) * dir
                val ang = atan2(ty, tx) * 180f / PI.toFloat()
                val wig = sin((wigT + i * 0.3f) * TAU()) * 10f * U
                koi(x, y, ang, (if (big) 150f else 110f) * U, body, spot, pal.ink, wig, 3f * U)
            }
            // lily pads float on top
            pads.forEachIndexed { i, (fx, fy, s) ->
                val cx = fx * w
                val cy = fy * h + sin((t + s) * TAU()) * 4f * U
                val r = (22f + s * 26f) * U
                val pad = Path().apply {
                    moveTo(cx, cy)
                    arcTo(androidx.compose.ui.geometry.Rect(cx - r, cy - r, cx + r, cy + r), 20f + i * 50f, 320f, false)
                    close()
                }
                drawPath(pad, pal.soft)
                drawPath(pad, pal.ink, style = Stroke(2.5f * U, join = StrokeJoin.Round))
                if (i % 2 == 0) drawCircle(pal.surf, r * 0.25f, Offset(cx + r * 0.3f, cy - r * 0.2f))
            }
        }
        val s = easeBack(win(p, 0.25f, 0.55f))
        Column(Modifier.align(Alignment.Center).graphicsLayer { scaleX = s; scaleY = s }, horizontalAlignment = Alignment.CenterHorizontally) {
            OutlinedTx(title(), if (big) 54f else 36f, pal.surf, pal.ink, maxLines = 2, align = TextAlign.Center)
            Spacer(Modifier.height(6.u))
            Chip("KOI POND · ${AppState.launchSys} · ${(p * 100).toInt()}%", pal.soft, if (big) 12f else 9f)
        }
    }
}

// ======================================================================
// 10 · MECH — a mech boots up, HUD checks, stomp
// ======================================================================
@Composable
internal fun Mech(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val stomp = loopT(900, "mechStomp")
    val blink = loopT(500, "mechBlink")
    val U = unitPx()
    val lines = listOf("BOOT SEQUENCE", "REACTOR ......... OK", "ACTUATORS ....... OK", "WEAPONS ......... HOT", "PILOT ........... P1", "TARGET: ${title().take(18)}")
    Box(Modifier.fillMaxSize().background(pal.ink)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val g = 30f * U
            var x = 0f
            while (x < w) { drawLine(pal.acc.copy(alpha = 0.12f), Offset(x, 0f), Offset(x, h), 1.2f * U); x += g }
            var y = 0f
            while (y < h) { drawLine(pal.acc.copy(alpha = 0.12f), Offset(0f, y), Offset(w, y), 1.2f * U); y += g }
            // hazard stripes
            for (band in listOf(0f, h - 22f * U)) {
                var sx = -40f * U + stomp * 40f * U
                while (sx < w + 40f * U) {
                    val st = Path().apply { moveTo(sx, band + 22f * U); lineTo(sx + 20f * U, band + 22f * U); lineTo(sx + 40f * U, band); lineTo(sx + 20f * U, band); close() }
                    drawPath(st, pal.acc)
                    sx += 40f * U
                }
            }
            // the mech
            val k = if (big) 1f else 0.78f
            val cx = w * 0.64f
            val bob = abs(sin(stomp * PI.toFloat())) * -8f * U
            val base = h * 0.86f
            val sw = 3.5f * U
            fun part(at: Float, block: () -> Unit) { if (p > at) block() }
            translate(0f, bob) {
                part(0.05f) {
                    // legs
                    for (side in listOf(-1f, 1f)) {
                        val lx = cx + side * 52f * U * k
                        fs(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(lx - 22f * U * k, base - 150f * U * k, lx + 22f * U * k, base - 20f * U * k, 10f * U, 10f * U)) }, pal.surf, pal.acc, sw)
                        fs(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(lx - 38f * U * k, base - 26f * U * k, lx + 38f * U * k, base, 8f * U, 8f * U)) }, pal.soft, pal.acc, sw)
                    }
                }
                part(0.15f) {
                    // torso
                    val top = base - 290f * U * k
                    val torso = Path().apply {
                        moveTo(cx - 80f * U * k, top + 30f * U * k); lineTo(cx - 50f * U * k, top); lineTo(cx + 50f * U * k, top)
                        lineTo(cx + 80f * U * k, top + 30f * U * k); lineTo(cx + 60f * U * k, top + 140f * U * k); lineTo(cx - 60f * U * k, top + 140f * U * k); close()
                    }
                    fs(torso, pal.surf, pal.acc, sw)
                    drawCircle(pal.acc.copy(alpha = 0.5f + 0.5f * blink), 16f * U * k, Offset(cx, top + 60f * U * k))
                    drawCircle(pal.ink, 16f * U * k, Offset(cx, top + 60f * U * k), style = Stroke(sw))
                }
                part(0.3f) {
                    // shoulders + arms
                    val top = base - 290f * U * k
                    for (side in listOf(-1f, 1f)) {
                        val sx = cx + side * 110f * U * k
                        fs(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(sx - 40f * U * k, top - 6f * U * k, sx + 40f * U * k, top + 50f * U * k, 22f * U, 22f * U)) }, pal.soft, pal.acc, sw)
                        if (side > 0) {
                            fs(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(sx - 18f * U * k, top + 40f * U * k, sx + 18f * U * k, top + 150f * U * k, 8f * U, 8f * U)) }, pal.surf, pal.acc, sw)
                            fs(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(sx - 12f * U * k, top + 140f * U * k, sx + 12f * U * k, top + 200f * U * k, 6f * U, 6f * U)) }, pal.ink, pal.acc, sw)
                        } else {
                            fs(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(sx - 34f * U * k, top + 50f * U * k, sx + 22f * U * k, top + 170f * U * k, 14f * U, 14f * U)) }, pal.surf, pal.acc, sw)
                        }
                    }
                }
                part(0.42f) {
                    // head with visor
                    val top = base - 290f * U * k
                    fs(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(cx - 34f * U * k, top - 56f * U * k, cx + 34f * U * k, top, 14f * U, 14f * U)) }, pal.surf, pal.acc, sw)
                    drawLine(if (blink > 0.5f) pal.acc else pal.soft, Offset(cx - 22f * U * k, top - 30f * U * k), Offset(cx + 22f * U * k, top - 30f * U * k), 8f * U * k, StrokeCap.Round)
                    drawLine(pal.acc, Offset(cx + 20f * U * k, top - 56f * U * k), Offset(cx + 34f * U * k, top - 84f * U * k), 4f * U, StrokeCap.Round)
                }
            }
            // reticle
            val rc = Offset(w * 0.64f, h * 0.36f)
            rotate(stomp * 360f, rc) {
                drawCircle(pal.acc.copy(alpha = 0.7f), 90f * U * k, rc, style = Stroke(2f * U, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(18f * U, 12f * U), 0f)))
            }
        }
        Column(Modifier.align(Alignment.TopStart).padding(start = 28.u, top = 40.u)) {
            val shown = (win(p, 0f, 0.85f) * lines.size).toInt().coerceAtMost(lines.size)
            for (i in 0 until shown) {
                Tx(lines[i], if (big) 15f else 10.5f, if (i == lines.lastIndex) pal.acc else pal.surf, head = i == 0, spacing = 1.5f)
                Spacer(Modifier.height(4.u))
            }
        }
        Chip("MECH ONLINE · ${AppState.launchSys}", pal.acc, if (big) 13f else 10f, head = true,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 28.u, bottom = 40.u))
    }
}

// ======================================================================
// 11 · NINJA — moonlit leap, shuriken thunk into the title sign
// ======================================================================
private fun DrawScope.shuriken(c: Offset, r: Float, ang: Float, fill: Color, ink: Color, sw: Float) {
    rotate(ang, c) {
        val p = Path()
        for (i in 0 until 8) {
            val a = i * PI / 4 - PI / 2
            val rr = if (i % 2 == 0) r else r * 0.3f
            val x = c.x + (rr * cos(a)).toFloat()
            val y = c.y + (rr * sin(a)).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        fs(p, fill, ink, sw)
        drawCircle(ink, r * 0.14f, c)
    }
}

@Composable
internal fun Ninja(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val spin = loopT(300, "shurikenSpin")
    val wave = loopT(600, "scarf")
    val U = unitPx()
    val sky = lerp(pal.ink, pal.acc, 0.22f)
    Box(Modifier.fillMaxSize().background(sky)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val sw = 3f * U
            val moonC = Offset(w * 0.68f, h * 0.38f)
            val moonR = h * 0.3f
            drawCircle(pal.surf, moonR, moonC)
            drawCircle(pal.soft.copy(alpha = 0.35f), moonR * 0.18f, Offset(moonC.x - moonR * 0.3f, moonC.y - moonR * 0.2f))
            drawCircle(pal.soft.copy(alpha = 0.3f), moonR * 0.1f, Offset(moonC.x + moonR * 0.35f, moonC.y + moonR * 0.3f))
            // rooftops
            val roof = Path().apply {
                moveTo(0f, h); lineTo(0f, h * 0.8f); lineTo(w * 0.1f, h * 0.74f); lineTo(w * 0.22f, h * 0.8f); lineTo(w * 0.22f, h * 0.84f)
                lineTo(w * 0.4f, h * 0.84f); lineTo(w * 0.52f, h * 0.76f); lineTo(w * 0.66f, h * 0.84f); lineTo(w * 0.8f, h * 0.82f)
                lineTo(w * 0.9f, h * 0.72f); lineTo(w, h * 0.78f); lineTo(w, h); close()
            }
            drawPath(roof, pal.ink)
            // ninja silhouette leaping across the moon
            val t = easeOut(win(p, 0f, 0.7f))
            val nx = lerpF(w * 0.35f, w * 0.95f, t)
            val ny = moonC.y + moonR * 0.4f - sin(t * PI.toFloat()) * moonR * 0.9f
            val k = (if (big) 1f else 0.75f) * U
            rotate(-20f + t * 40f, Offset(nx, ny)) {
                // scarf tails
                for (s in 0 until 2) {
                    val sc = Path().apply {
                        moveTo(nx - 8f * k, ny - 44f * k)
                        quadraticTo(nx - 50f * k, ny - 52f * k + sin(wave * TAU() + s) * 10f * k, nx - 90f * k, ny - 40f * k + s * 14f * k + sin(wave * TAU() + s + 1f) * 14f * k)
                    }
                    drawPath(sc, pal.acc, style = Stroke(8f * k, cap = StrokeCap.Round))
                }
                // body
                drawLine(pal.ink, Offset(nx, ny - 30f * k), Offset(nx - 6f * k, ny + 20f * k), 26f * k, StrokeCap.Round)
                drawLine(pal.ink, Offset(nx - 6f * k, ny + 16f * k), Offset(nx - 40f * k, ny + 34f * k), 14f * k, StrokeCap.Round)
                drawLine(pal.ink, Offset(nx - 2f * k, ny + 16f * k), Offset(nx + 30f * k, ny + 40f * k), 14f * k, StrokeCap.Round)
                drawLine(pal.ink, Offset(nx, ny - 20f * k), Offset(nx + 40f * k, ny - 34f * k), 11f * k, StrokeCap.Round)
                drawLine(pal.ink, Offset(nx - 4f * k, ny - 18f * k), Offset(nx - 34f * k, ny - 4f * k), 11f * k, StrokeCap.Round)
                drawCircle(pal.ink, 17f * k, Offset(nx + 2f * k, ny - 48f * k))
                drawLine(pal.acc, Offset(nx - 14f * k, ny - 50f * k), Offset(nx + 18f * k, ny - 50f * k), 7f * k, StrokeCap.Round)
                drawCircle(pal.surf, 2.6f * k, Offset(nx + 10f * k, ny - 50f * k))
            }
            // flying shuriken (three, staggered), last one lands in the sign
            for (i in 0 until 3) {
                val s = win(p, 0.2f + i * 0.15f, 0.42f + i * 0.15f)
                if (s <= 0f) continue
                val sy = h * (0.25f + i * 0.17f)
                val endX = if (i == 2) w * 0.28f else w + 60f * U
                val x = lerpF(-60f * U, endX, easeOut(s))
                for (l in 1..4) drawLine(pal.surf.copy(alpha = 0.25f), Offset(x - (30f + l * 18f) * U, sy + (l - 2) * 5f * U), Offset(x - (10f + l * 14f) * U, sy + (l - 2) * 5f * U), 3f * U, StrokeCap.Round)
                shuriken(Offset(x, sy), 24f * U, if (s < 1f) spin * 360f else 30f, pal.surf, pal.ink, sw)
            }
        }
        // the sign
        Panel(
            Modifier.align(Alignment.BottomStart).padding(start = 30.u, bottom = 60.u).width(if (big) 420.u else 300.u),
            fill = pal.surf, stroke = 3f, shadow = 8f, shape = androidx.compose.foundation.shape.RoundedCornerShape(12.u),
        ) {
            Column(Modifier.padding(16.u)) {
                Tx("SHADOW CLAN · STEALTH LOADING", if (big) 11f else 8f, pal.ink2, spacing = 2f)
                Spacer(Modifier.height(6.u))
                OutlinedTx(title(), if (big) 32f else 22f, pal.acc, pal.ink, shadow = 0f, maxLines = 2)
            }
        }
    }
}

// ======================================================================
// 12 · NIGHT BLOOM — an original vampire lady under a red moon, bats circling
// ======================================================================
private fun DrawScope.bat(c: Offset, s: Float, flap: Float, color: Color) {
    val f = 0.4f + 0.6f * abs(sin(flap * TAU()))
    val p = Path().apply {
        moveTo(c.x, c.y)
        quadraticTo(c.x - s * 0.5f, c.y - s * 0.6f * f, c.x - s, c.y - s * 0.2f * f)
        quadraticTo(c.x - s * 0.7f, c.y + s * 0.05f, c.x - s * 0.55f, c.y + s * 0.2f)
        quadraticTo(c.x - s * 0.3f, c.y + s * 0.05f, c.x, c.y + s * 0.25f)
        quadraticTo(c.x + s * 0.3f, c.y + s * 0.05f, c.x + s * 0.55f, c.y + s * 0.2f)
        quadraticTo(c.x + s * 0.7f, c.y + s * 0.05f, c.x + s, c.y - s * 0.2f * f)
        quadraticTo(c.x + s * 0.5f, c.y - s * 0.6f * f, c.x, c.y)
        close()
    }
    drawPath(p, color)
}

@Composable
internal fun NightBloom(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val flap = loopT(420, "batFlap")
    val orbit = loopT(4200, "batOrbit")
    val sway = loopT(3000, "hairSway")
    val blink = loopT(2600, "vampBlink")
    val U = unitPx()
    val night = lerp(pal.acc, pal.ink, 0.62f)
    val crimson = lerp(pal.acc, Color(0xFFB0102A), 0.6f)
    Box(Modifier.fillMaxSize().background(night)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val sw = 3f * U
            val k = (if (big) 1f else 0.78f) * U
            val moon = Offset(w * 0.36f, h * 0.42f)
            drawCircle(crimson.copy(alpha = 0.9f), h * 0.36f, moon)
            drawCircle(pal.surf.copy(alpha = 0.12f), h * 0.36f, moon, style = Stroke(10f * U))
            // bats circling
            for (i in 0 until 7) {
                val a = (orbit + i / 7f) * TAU()
                val c = Offset(moon.x + cos(a) * h * 0.5f, moon.y + sin(a) * h * 0.22f - 20f * U)
                bat(c, (16f + (i % 3) * 8f) * U, flap + i * 0.13f, pal.ink)
            }
            // the lady (bust), centred on the moon
            val cx = moon.x
            val top = h * 0.2f
            val hs = sin(sway * TAU()) * 6f * k
            // hair back
            val hair = Path().apply {
                moveTo(cx - 70f * k, top + 60f * k)
                cubicTo(cx - 120f * k + hs, top + 220f * k, cx - 110f * k + hs, top + 330f * k, cx - 80f * k + hs, h * 0.92f)
                lineTo(cx + 80f * k + hs, h * 0.92f)
                cubicTo(cx + 110f * k + hs, top + 330f * k, cx + 120f * k + hs, top + 220f * k, cx + 70f * k, top + 60f * k)
                quadraticTo(cx, top - 20f * k, cx - 70f * k, top + 60f * k)
                close()
            }
            fs(hair, pal.ink, crimson, sw)
            // high collar cape
            val collar = Path().apply {
                moveTo(cx - 150f * k, h * 0.95f); lineTo(cx - 120f * k, top + 150f * k); lineTo(cx - 40f * k, top + 230f * k)
                lineTo(cx, top + 270f * k); lineTo(cx + 40f * k, top + 230f * k); lineTo(cx + 120f * k, top + 150f * k); lineTo(cx + 150f * k, h * 0.95f); close()
            }
            fs(collar, crimson, pal.ink, sw)
            // neck + dress
            drawRect(pal.surf, Offset(cx - 18f * k, top + 150f * k), Size(36f * k, 70f * k))
            val dress = Path().apply { moveTo(cx - 60f * k, h * 0.95f); lineTo(cx - 30f * k, top + 215f * k); lineTo(cx + 30f * k, top + 215f * k); lineTo(cx + 60f * k, h * 0.95f); close() }
            fs(dress, pal.ink, crimson, sw)
            drawCircle(crimson, 9f * k, Offset(cx, top + 232f * k))
            // face
            oval(cx, top + 105f * k, 52f * k, 64f * k, pal.surf, pal.ink, sw)
            // bangs
            val bangs = Path().apply {
                moveTo(cx - 56f * k, top + 100f * k)
                quadraticTo(cx - 50f * k, top + 30f * k, cx, top + 38f * k)
                quadraticTo(cx + 50f * k, top + 30f * k, cx + 56f * k, top + 100f * k)
                quadraticTo(cx + 30f * k, top + 62f * k, cx + 6f * k, top + 70f * k)
                quadraticTo(cx - 24f * k, top + 58f * k, cx - 56f * k, top + 100f * k)
                close()
            }
            fs(bangs, pal.ink, pal.ink, sw)
            // eyes (blink now and then)
            val closed = blink > 0.94f
            for (side in listOf(-1f, 1f)) {
                val ex = cx + side * 21f * k
                val ey = top + 104f * k
                if (closed) drawLine(pal.ink, Offset(ex - 12f * k, ey), Offset(ex + 12f * k, ey), 3f * k, StrokeCap.Round)
                else {
                    oval(ex, ey, 13f * k, 7f * k, crimson, pal.ink, 2.5f * k)
                    drawCircle(pal.ink, 3.5f * k, Offset(ex, ey))
                    drawLine(pal.ink, Offset(ex - 14f * k, ey - 9f * k), Offset(ex + 12f * k * side.coerceAtLeast(0f) + 4f * k, ey - 12f * k), 3f * k, StrokeCap.Round)
                }
            }
            // lips + tiny fangs
            drawArc(crimson, 20f, 140f, false, Offset(cx - 14f * k, top + 128f * k), Size(28f * k, 14f * k), style = Stroke(4f * k, cap = StrokeCap.Round))
            for (side in listOf(-1f, 1f)) {
                val fx = cx + side * 6f * k
                val fang = Path().apply { moveTo(fx - 3f * k, top + 140f * k); lineTo(fx + 3f * k, top + 140f * k); lineTo(fx, top + 148f * k); close() }
                drawPath(fang, pal.surf)
            }
        }
        val s = easeBack(win(p, 0.35f, 0.6f))
        Column(Modifier.align(Alignment.CenterEnd).padding(end = 36.u).graphicsLayer { scaleX = s; scaleY = s }, horizontalAlignment = Alignment.End) {
            Tx("SHE HAS RISEN", if (big) 14f else 10f, pal.soft, head = true, spacing = 2f)
            Spacer(Modifier.height(6.u))
            OutlinedTx(title(), if (big) 40f else 26f, pal.surf, crimson, maxLines = 3, align = TextAlign.End)
            Spacer(Modifier.height(8.u))
            Chip("BLOOD SUGAR: LOW · ${(p * 100).toInt()}%", crimson, if (big) 11f else 8.5f)
        }
    }
}

// ======================================================================
// 13 · PLAYER 2 — an original anime-style girl winks you into the game
// ======================================================================
@Composable
internal fun Player2(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val sway = loopT(2400, "p2Sway")
    val float = loopT(2000, "p2Hearts")
    val U = unitPx()
    val hairCol = pal.soft
    val hairDark = lerp(pal.soft, pal.acc, 0.5f)
    Box(Modifier.fillMaxSize().background(pal.field).dotGrid(pal.ink, 18.u, 1.1f.u)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val sw = 3f * U
            val k = (if (big) 1f else 0.76f) * U
            // floating hearts
            for (i in 0 until 9) {
                val tt = (float + i / 9f) % 1f
                val x = w * (0.08f + (i * 0.11f) % 0.9f)
                val y = h * (1.05f - tt * 1.1f)
                val s = (10f + (i % 3) * 6f) * U
                val hp = Path().apply {
                    moveTo(x, y + s); cubicTo(x - s * 1.6f, y, x - s * 0.6f, y - s * 1.2f, x, y - s * 0.3f)
                    cubicTo(x + s * 0.6f, y - s * 1.2f, x + s * 1.6f, y, x, y + s); close()
                }
                drawPath(hp, pal.acc.copy(alpha = 0.5f * (1f - tt) + 0.2f))
            }
            val cx = w * 0.34f
            val top = h * 0.18f
            val ts = sin(sway * TAU()) * 10f * k
            // twin tails
            for (side in listOf(-1f, 1f)) {
                val tail = Path().apply {
                    moveTo(cx + side * 60f * k, top + 40f * k)
                    cubicTo(cx + side * 150f * k + ts, top + 80f * k, cx + side * 140f * k + ts, top + 260f * k, cx + side * 110f * k + ts * 1.5f, top + 340f * k)
                    quadraticTo(cx + side * 90f * k, top + 220f * k, cx + side * 54f * k, top + 90f * k)
                    close()
                }
                fs(tail, hairCol, pal.ink, sw)
                drawCircle(pal.acc, 10f * k, Offset(cx + side * 62f * k, top + 44f * k))
                drawCircle(pal.ink, 10f * k, Offset(cx + side * 62f * k, top + 44f * k), style = Stroke(sw))
            }
            // shoulders / hoodie
            val body = Path().apply {
                moveTo(cx - 110f * k, h * 1.02f); quadraticTo(cx - 100f * k, top + 230f * k, cx - 40f * k, top + 215f * k)
                lineTo(cx + 40f * k, top + 215f * k); quadraticTo(cx + 100f * k, top + 230f * k, cx + 110f * k, h * 1.02f); close()
            }
            fs(body, pal.acc, pal.ink, sw)
            drawLine(pal.surf, Offset(cx - 14f * k, top + 230f * k), Offset(cx - 20f * k, top + 280f * k), 4f * k, StrokeCap.Round)
            drawLine(pal.surf, Offset(cx + 14f * k, top + 230f * k), Offset(cx + 20f * k, top + 280f * k), 4f * k, StrokeCap.Round)
            // face
            oval(cx, top + 130f * k, 66f * k, 72f * k, pal.surf, pal.ink, sw)
            // bangs
            val bangs = Path().apply {
                moveTo(cx - 72f * k, top + 130f * k)
                cubicTo(cx - 80f * k, top + 20f * k, cx + 80f * k, top + 20f * k, cx + 72f * k, top + 130f * k)
                lineTo(cx + 54f * k, top + 92f * k); lineTo(cx + 36f * k, top + 112f * k); lineTo(cx + 22f * k, top + 80f * k)
                lineTo(cx, top + 104f * k); lineTo(cx - 20f * k, top + 78f * k); lineTo(cx - 38f * k, top + 110f * k); lineTo(cx - 54f * k, top + 90f * k)
                close()
            }
            fs(bangs, hairCol, pal.ink, sw)
            drawArc(hairDark, 200f, 60f, false, Offset(cx - 40f * k, top + 40f * k), Size(50f * k, 40f * k), style = Stroke(5f * k, cap = StrokeCap.Round))
            // eyes: left open sparkle, right winks after 60%
            val wink = p > 0.6f
            for (side in listOf(-1f, 1f)) {
                val ex = cx + side * 26f * k
                val ey = top + 140f * k
                if (side > 0 && wink) {
                    drawArc(pal.ink, 200f, 140f, false, Offset(ex - 14f * k, ey - 6f * k), Size(28f * k, 16f * k), style = Stroke(4f * k, cap = StrokeCap.Round))
                } else {
                    oval(ex, ey, 14f * k, 19f * k, pal.ink)
                    oval(ex, ey + 4f * k, 10f * k, 13f * k, pal.acc)
                    drawCircle(pal.surf, 5f * k, Offset(ex - 4f * k, ey - 7f * k))
                    drawCircle(pal.surf, 2.5f * k, Offset(ex + 4f * k, ey + 8f * k))
                    drawLine(pal.ink, Offset(ex - 15f * k, ey - 18f * k), Offset(ex + 12f * k, ey - 21f * k), 4f * k, StrokeCap.Round)
                }
            }
            // blush + smile
            oval(cx - 42f * k, top + 165f * k, 13f * k, 6f * k, pal.acc.copy(alpha = 0.35f))
            oval(cx + 42f * k, top + 165f * k, 13f * k, 6f * k, pal.acc.copy(alpha = 0.35f))
            drawArc(pal.ink, 20f, 140f, false, Offset(cx - 10f * k, top + 166f * k), Size(20f * k, 12f * k), style = Stroke(3.5f * k, cap = StrokeCap.Round))
            // heart clip
            val hx = cx + 52f * k
            val hy = top + 62f * k
            val hc = Path().apply {
                moveTo(hx, hy + 12f * k); cubicTo(hx - 20f * k, hy, hx - 8f * k, hy - 14f * k, hx, hy - 4f * k)
                cubicTo(hx + 8f * k, hy - 14f * k, hx + 20f * k, hy, hx, hy + 12f * k); close()
            }
            fs(hc, pal.acc, pal.ink, 2.5f * k)
        }
        val s = easeBack(win(p, 0.2f, 0.45f))
        Panel(
            Modifier.align(Alignment.CenterEnd).padding(end = 34.u).width(if (big) 400.u else 280.u).graphicsLayer { scaleX = s; scaleY = s },
            fill = pal.surf, stroke = 3f, shadow = 8f, shape = androidx.compose.foundation.shape.RoundedCornerShape(26.u),
        ) {
            Column(Modifier.padding(18.u)) {
                Tx(if (p > 0.6f) "READY? LET'S GO!" else "PLAYER 2 HAS JOINED!", if (big) 13f else 10f, pal.acc, head = true)
                Spacer(Modifier.height(8.u))
                Tx("Let's play", if (big) 14f else 11f, pal.ink2)
                OutlinedTx(title(), if (big) 30f else 21f, pal.acc, pal.ink, shadow = 0f, maxLines = 3)
            }
        }
    }
}

// ======================================================================
// 14 · LAST STAND — an original knight vs a horned beast in a storm
// ======================================================================
@Composable
internal fun LastStand(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val flick = loopT(260, "storm")
    val rain = loopT(500, "rain")
    val U = unitPx()
    val sky = lerp(pal.ink, pal.acc, 0.18f)
    val bolt = remember(AppState.launchSerial) { List(9) { Random.nextFloat() } }
    Box(Modifier.fillMaxSize().background(sky)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val sw = 3f * U
            val k = (if (big) 1f else 0.76f) * U
            // lightning
            if (flick > 0.7f) {
                drawRect(pal.surf.copy(alpha = 0.08f), Offset.Zero, size)
                val lp = Path().apply {
                    var x = w * (0.3f + bolt[0] * 0.4f)
                    var y = 0f
                    moveTo(x, y)
                    for (i in 1 until bolt.size) { x += (bolt[i] - 0.5f) * 80f * U; y += h * 0.07f; lineTo(x, y) }
                }
                drawPath(lp, pal.surf.copy(alpha = 0.8f), style = Stroke(4f * U, join = StrokeJoin.Round))
            }
            // rain
            for (i in 0 until 70) {
                val x = ((i * 53) % 100) / 100f * w
                val y = (((i * 29) % 100) / 100f + rain) % 1f * h
                drawLine(pal.surf.copy(alpha = 0.18f), Offset(x, y), Offset(x - 8f * U, y + 22f * U), 2f * U)
            }
            // ground
            drawRect(pal.ink, Offset(0f, h * 0.82f), Size(w, h * 0.18f))
            val run = easeOut(win(p, 0.05f, 0.58f))
            val gy = h * 0.82f
            // knight (left), charging right
            val kx = lerpF(w * 0.05f, w * 0.38f, run)
            translate(kx, gy) {
                drawLine(pal.surf, Offset(-16f * k, -10f * k), Offset(-30f * k, 0f), 14f * k, StrokeCap.Round)
                drawLine(pal.surf, Offset(10f * k, -10f * k), Offset(26f * k, 0f), 14f * k, StrokeCap.Round)
                val torso = Path().apply { moveTo(-26f * k, -90f * k); lineTo(26f * k, -90f * k); lineTo(18f * k, -10f * k); lineTo(-18f * k, -10f * k); close() }
                fs(torso, pal.surf, pal.ink, sw)
                fs(Path().apply { addOval(androidx.compose.ui.geometry.Rect(-44f * k, -100f * k, -6f * k, -70f * k)) }, pal.soft, pal.ink, sw)
                fs(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(-18f * k, -130f * k, 18f * k, -90f * k, 10f * k, 10f * k)) }, pal.surf, pal.ink, sw)
                drawLine(pal.ink, Offset(-10f * k, -112f * k), Offset(14f * k, -112f * k), 4f * k, StrokeCap.Round)
                drawLine(pal.acc, Offset(0f, -130f * k), Offset(-26f * k, -150f * k), 7f * k, StrokeCap.Round)
                // longsword raised
                drawLine(pal.ink, Offset(20f * k, -84f * k), Offset(44f * k, -96f * k), 10f * k, StrokeCap.Round)
                drawLine(pal.surf, Offset(44f * k, -96f * k), Offset(110f * k, -170f * k), 9f * k, StrokeCap.Round)
                drawLine(pal.ink, Offset(36f * k, -106f * k), Offset(54f * k, -86f * k), 5f * k, StrokeCap.Round)
            }
            // beast (right), charging left
            val bx = lerpF(w * 0.95f, w * 0.62f, run)
            translate(bx, gy) {
                val beast = Path().apply {
                    moveTo(-70f * k, 0f); quadraticTo(-80f * k, -90f * k, -30f * k, -140f * k)
                    lineTo(30f * k, -150f * k); quadraticTo(90f * k, -110f * k, 80f * k, 0f); close()
                }
                fs(beast, pal.ink, pal.acc, sw)
                // horns
                for (side in listOf(-1f, 1f)) {
                    val horn = Path().apply {
                        moveTo(side * 14f * k, -150f * k)
                        quadraticTo(side * 60f * k, -200f * k, side * 40f * k, -240f * k)
                        quadraticTo(side * 34f * k, -196f * k, side * 2f * k, -146f * k); close()
                    }
                    fs(horn, pal.soft, pal.ink, sw)
                }
                // glowing eyes + claws
                drawCircle(pal.acc, 7f * k, Offset(-22f * k, -116f * k))
                drawCircle(pal.acc, 7f * k, Offset(4f * k, -118f * k))
                for (c in 0 until 3) drawLine(pal.surf, Offset(-70f * k, -40f * k + c * 12f * k), Offset(-96f * k, -52f * k + c * 14f * k), 4f * k, StrokeCap.Round)
            }
            // clash flash
            val clash = win(p, 0.56f, 0.7f)
            if (clash > 0f) {
                val c = Offset(w * 0.5f, gy - 150f * k)
                val r = (40f + 160f * clash) * k
                val star = Path()
                for (i in 0 until 16) {
                    val a = i * PI / 8
                    val rr = if (i % 2 == 0) r else r * 0.4f
                    val x = c.x + (rr * cos(a)).toFloat()
                    val y = c.y + (rr * sin(a)).toFloat()
                    if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                }
                star.close()
                drawPath(star, pal.surf.copy(alpha = 1f - clash * 0.4f))
                drawPath(star, pal.acc, style = Stroke(4f * U, join = StrokeJoin.Round))
            }
        }
        val s = easeBack(win(p, 0.6f, 0.8f))
        Column(Modifier.align(Alignment.TopCenter).padding(top = 30.u).graphicsLayer { scaleX = s; scaleY = s; alpha = if (p > 0.6f) 1f else 0f },
            horizontalAlignment = Alignment.CenterHorizontally) {
            OutlinedTx("VS", if (big) 70f else 46f, pal.acc, pal.ink)
            OutlinedTx(title(), if (big) 32f else 22f, pal.surf, pal.ink, shadow = 0f, maxLines = 2, align = TextAlign.Center)
        }
        Chip("LAST STAND · ${AppState.launchSys}", pal.acc, if (big) 12f else 9f, head = true,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.u))
    }
}

