package com.themerchdept.kokoro

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Loading screens. One is picked at random for every launch (Settings can pin one).
 * Each runs on both screens; [big] is the showcase-sized version.
 */
object Loaders {
    const val DURATION_MS = 1500L
    /** Launch length from settings: quick 0.6s, normal 1.0s, full 1.5s. */
    val durationMs: Long get() = when (Store.settings.launchSpeed) { 0 -> 600L; 2 -> 1500L; else -> 1000L }

    val names = listOf(
        "STRIPES", "ARROW RUSH", "PIPE DREAM", "ORBIT", "FATAL ERROR",
        "INCOMING CALL", "HEARTBEAT", "BOARDING PASS", "STICKER SLAP",
        "KOI POND", "MECH", "NINJA", "NIGHT BLOOM", "PLAYER 2", "LAST STAND",
    )

    @Composable
    fun Overlay(big: Boolean) {
        Box(Modifier.fillMaxSize().tap(null) {}) {
            when (AppState.loaderKind) {
                1 -> ArrowRush(big)
                2 -> PipeDream(big)
                3 -> Orbit(big)
                4 -> FatalError(big)
                5 -> IncomingCall(big)
                6 -> Heartbeat(big)
                7 -> BoardingPass(big)
                8 -> StickerSlap(big)
                9 -> KoiPond(big)
                10 -> Mech(big)
                11 -> Ninja(big)
                12 -> NightBloom(big)
                13 -> Player2(big)
                14 -> LastStand(big)
                else -> LaunchOverlay(big)
            }
        }
    }
}

// ======================================================================
// helpers
// ======================================================================
internal fun win(p: Float, a: Float, b: Float) = ((p - a) / (b - a)).coerceIn(0f, 1f)
internal fun easeOut(t: Float): Float { val x = 1f - t; return 1f - x * x * x }
internal fun easeBack(t: Float): Float { val c1 = 1.70158f; val c3 = c1 + 1f; val x = t - 1f; return 1f + c3 * x * x * x + c1 * x * x }
internal fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

/** 0→1 across the launch, restarted for every launch. */
@Composable
internal fun launchProgress(): Float {
    val a = remember(AppState.launchSerial) { Animatable(0f) }
    LaunchedEffect(AppState.launchSerial) {
        a.animateTo(1f, tween(Loaders.durationMs.toInt(), easing = LinearEasing))
    }
    return a.value
}

@Composable
internal fun loopT(ms: Int, label: String): Float {
    val tr = rememberInfiniteTransition(label = label)
    val v by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(ms, easing = LinearEasing)), label = label)
    return v
}

@Composable
internal fun unitPx(): Float = with(LocalDensity.current) { 1.u.toPx() }

internal fun title(): String = (AppState.launching ?: "").uppercase()

private fun DrawScope.arrow(headX: Float, y: Float, length: Float, thick: Float, dir: Float, color: Color) {
    val headLen = thick * 1.2f
    val headH = thick * 1.1f
    val neckX = headX - dir * headLen
    drawLine(color, Offset(headX - dir * length, y), Offset(neckX + dir * thick * 0.3f, y), thick, StrokeCap.Round)
    val p = Path().apply { moveTo(headX, y); lineTo(neckX, y - headH); lineTo(neckX, y + headH); close() }
    drawPath(p, color)
    drawPath(p, color, style = Stroke(thick * 0.45f, join = StrokeJoin.Round))
}

private fun DrawScope.dotField(x0: Float, y0: Float, x1: Float, y1: Float, step: Float, rmax: Float, color: Color, fadeRight: Boolean) {
    var y = y0
    while (y < y1) {
        var x = x0
        while (x < x1) {
            val t = (x - x0) / (x1 - x0)
            val r = rmax * (if (fadeRight) 1f - t else t)
            if (r > 0.6f) drawCircle(color, r, Offset(x, y))
            x += step
        }
        y += step
    }
}

@Composable
private fun Blink3(color: Color, size: Float) {
    val t = loopT(900, "blink3")
    Row(horizontalArrangement = Arrangement.spacedBy((size * 0.6f).u)) {
        repeat(3) { i ->
            Box(Modifier.size(size.u).graphicsLayer { alpha = if ((t * 3).toInt() == i) 1f else 0.3f }
                .flat(color, color, CircleShape, 0.dp, 0.dp))
        }
    }
}

// ======================================================================
// 1 · ARROW RUSH — giant rounded arrows slam in from both sides (club-flyer energy)
// ======================================================================
@Composable
private fun ArrowRush(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val march = loopT(600, "arrowMarch")
    val U = unitPx()
    Box(Modifier.fillMaxSize().background(pal.ink)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            dotField(w * 0.55f, 0f, w, h * 0.45f, 16f * U, 6f * U, pal.surf.copy(alpha = 0.35f), fadeRight = false)
            dotField(0f, h * 0.55f, w * 0.45f, h, 16f * U, 6f * U, pal.surf.copy(alpha = 0.35f), fadeRight = true)
            val t1 = easeOut(win(p, 0f, 0.42f))
            val t2 = easeOut(win(p, 0.12f, 0.55f))
            val thick = 64f * U
            val y1 = h * 0.27f
            val y2 = h * 0.76f
            val hx1 = lerpF(-w * 0.1f, w * 0.9f, t1)
            val hx2 = lerpF(w * 1.1f, w * 0.1f, t2)
            arrow(hx1 + 10f * U, y1 + 10f * U, w * 1.2f, thick, 1f, pal.surf)
            arrow(hx1, y1, w * 1.2f, thick + 10f * U, 1f, pal.ink)
            arrow(hx1, y1, w * 1.2f, thick, 1f, pal.acc)
            arrow(hx2 + 10f * U, y2 + 10f * U, w * 1.2f, thick, -1f, pal.surf)
            arrow(hx2, y2, w * 1.2f, thick + 10f * U, -1f, pal.ink)
            arrow(hx2, y2, w * 1.2f, thick, -1f, pal.soft)
            // marching mini chevrons through the middle
            val cy = h * 0.515f
            val step = 34f * U
            var x = -step + march * step
            while (x < w + step) {
                val c = Path().apply { moveTo(x - 8f * U, cy - 10f * U); lineTo(x + 4f * U, cy); lineTo(x - 8f * U, cy + 10f * U) }
                drawPath(c, pal.surf.copy(alpha = 0.5f), style = Stroke(6f * U, cap = StrokeCap.Round, join = StrokeJoin.Round))
                x += step
            }
        }
        val s = easeBack(win(p, 0.3f, 0.62f))
        Column(
            Modifier.align(Alignment.Center).graphicsLayer { scaleX = s; scaleY = s; alpha = if (p > 0.3f) 1f else 0f },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            OutlinedTx(title(), if (big) 60f else 40f, pal.surf, pal.ink, maxLines = 2, align = TextAlign.Center)
            Spacer(Modifier.height(8.u))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip(AppState.launchSys, pal.acc, if (big) 14f else 11f, head = true)
                Spacer(Modifier.width(10.u))
                Blink3(pal.surf, 8f)
                Spacer(Modifier.width(10.u))
                Tx("CLUB LEVEL LOADING", if (big) 14f else 11f, pal.surf, head = true)
            }
        }
    }
}

// ======================================================================
// 2 · PIPE DREAM — fat rounded pipes build themselves, a data packet runs through
// ======================================================================
@Composable
private fun PipeDream(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val run = loopT(1400, "pipeRun")
    val blink = loopT(700, "pipeBlink")
    val U = unitPx()
    val fg = pal.on(pal.acc)
    val n = AppState.launchNumber
    Box(Modifier.fillMaxSize().background(pal.acc)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val main = Path().apply {
                moveTo(w * 0.12f, -40f * U)
                lineTo(w * 0.12f, h * 0.34f)
                lineTo(w * 0.46f, h * 0.34f)
                lineTo(w * 0.46f, h * 0.74f)
                lineTo(w * 0.78f, h * 0.74f)
                lineTo(w * 0.78f, h + 40f * U)
            }
            val thin = Path().apply {
                moveTo(w * 0.92f, -20f * U)
                lineTo(w * 0.92f, h * 0.52f)
                lineTo(w * 0.62f, h * 0.52f)
                lineTo(w * 0.62f, h * 0.16f)
                lineTo(w * 0.30f, h * 0.16f)
            }
            val pm = PathMeasure()
            pm.setPath(main, false)
            val len = pm.length
            val grow = easeOut(win(p, 0f, 0.55f))
            val seg = Path()
            pm.getSegment(0f, len * grow, seg, true)
            val fat = 46f * U
            val shadowSeg = Path()
            pm.getSegment(0f, len * grow, shadowSeg, true)
            drawPath(shadowSeg.apply { translate(Offset(14f * U, 14f * U)) }, pal.ink, style = Stroke(fat, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(seg, pal.ink, style = Stroke(fat + 7f * U, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(seg, pal.soft, style = Stroke(fat, cap = StrokeCap.Round, join = StrokeJoin.Round))
            // highlight stripes on the pipe
            drawPath(seg, pal.surf.copy(alpha = 0.55f), style = Stroke(6f * U, cap = StrokeCap.Round, join = StrokeJoin.Round))

            val pm2 = PathMeasure()
            pm2.setPath(thin, false)
            val seg2 = Path()
            pm2.getSegment(0f, pm2.length * easeOut(win(p, 0.15f, 0.7f)), seg2, true)
            drawPath(seg2, pal.surf, style = Stroke(12f * U, cap = StrokeCap.Round, join = StrokeJoin.Round))

            // packet
            if (grow > 0.2f) {
                val pos = pm.getPosition(len * grow * run)
                drawCircle(pal.surf, 15f * U, pos)
                drawCircle(pal.ink, 15f * U, pos, style = Stroke(4f * U))
                drawCircle(pal.ink, 5f * U, pos)
            }
            // grate of holes
            for (r in 0 until 3) for (c in 0 until 5 - r) {
                drawCircle(pal.ink, 7f * U, Offset(w * 0.30f + c * 22f * U + r * 11f * U, h * 0.86f + r * 20f * U))
            }
            // blinking down arrows on the right edge
            for (i in 0 until 3) {
                val a = if ((blink * 3).toInt() == i) 1f else 0.25f
                val x = w * 0.965f
                val y = h * 0.62f + i * 28f * U
                val ar = Path().apply { moveTo(x - 9f * U, y - 5f * U); lineTo(x, y + 5f * U); lineTo(x + 9f * U, y - 5f * U) }
                drawPath(ar, fg.copy(alpha = a), style = Stroke(5f * U, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        // badge
        Box(Modifier.align(Alignment.TopStart).padding(18.u).size(if (big) 74.u else 54.u).flat(pal.ink, pal.ink, CircleShape, 0.dp, 0.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Tx("K", if (big) 26f else 18f, pal.soft, head = true)
                Tx("KOKORO", if (big) 8f else 6f, pal.surf, head = true)
            }
        }
        Tx("EVO $n", if (big) 22f else 15f, fg, head = true,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = (if (big) 70 else 40).u).rotate(90f))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 20.u, bottom = 18.u)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTx(title(), if (big) 30f else 20f, pal.surf, pal.ink, shadow = 0f)
                Spacer(Modifier.width(8.u))
                repeat(6) { Box(Modifier.width(5.u).height(12.u).rotate(20f).background(pal.surf)); Spacer(Modifier.width(3.u)) }
            }
            Tx("${n}TH GAME IN THE KOKORO LINE · ${AppState.launchSys}", if (big) 11f else 8.5f, fg, spacing = 1f)
        }
        Panel(Modifier.align(Alignment.BottomEnd).padding(end = 20.u, bottom = 18.u), fill = pal.acc, stroke = 2f, shadow = 0f, ink = fg, shape = RoundedCornerShape(10.u)) {
            Tx("EXHIBIT #$n", if (big) 16f else 11f, fg, head = true, modifier = Modifier.padding(horizontal = 12.u, vertical = 5.u))
        }
    }
}

// ======================================================================
// 3 · ORBIT — planet, rotating rings, shooting stars
// ======================================================================
@Composable
private fun Orbit(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val spin = loopT(2600, "orbitSpin")
    val streak = loopT(1100, "orbitStreak")
    val U = unitPx()
    val stars = remember { List(40) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat()) } }
    Box(Modifier.fillMaxSize().background(pal.ink)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            stars.forEach { (x, y, ph) ->
                val a = 0.25f + 0.75f * abs(sin((spin + ph) * 2f * PI.toFloat()))
                drawCircle(pal.surf.copy(alpha = a), (1.2f + ph * 1.8f) * U, Offset(x * w, y * h))
            }
            val cx = w * 0.5f
            val cy = h * 0.42f
            val scale = easeBack(win(p, 0f, 0.35f))
            val r = 62f * U * scale
            // back halves of rings
            val rings = listOf(Triple(150f, 40f, -14f), Triple(200f, 58f, 22f))
            rings.forEachIndexed { i, (rx0, ry0, tilt) ->
                val rx = rx0 * U * scale
                val ry = ry0 * U * scale
                rotate(tilt, Offset(cx, cy)) {
                    drawOval(pal.surf.copy(alpha = 0.7f), Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2), style = Stroke(3f * U))
                }
                val a = (spin + i * 0.5f) * 2f * PI.toFloat() * (if (i == 0) 1f else -0.7f)
                val ox = rx * cos(a)
                val oy = ry * sin(a)
                val rad = tilt * PI.toFloat() / 180f
                val px = cx + ox * cos(rad) - oy * sin(rad)
                val py = cy + ox * sin(rad) + oy * cos(rad)
                if (sin(a) < 0) {
                    drawPath(starPath(px, py, 11f * U), if (i == 0) pal.soft else pal.surf)
                }
            }
            // planet
            drawCircle(pal.ink, r + 4f * U, Offset(cx + 6f * U, cy + 6f * U))
            drawCircle(pal.acc, r, Offset(cx, cy))
            drawCircle(pal.surf, r, Offset(cx, cy), style = Stroke(4f * U))
            clipRect(cx - r, cy - r * 0.15f, cx + r, cy + r * 0.12f) { drawCircle(pal.soft, r - 2f * U, Offset(cx, cy)) }
            drawArc(pal.surf, 200f, 50f, false, Offset(cx - r * 0.7f, cy - r * 0.7f), Size(r * 1.4f, r * 1.4f), style = Stroke(5f * U, cap = StrokeCap.Round))
            // front orbiters
            rings.forEachIndexed { i, (rx0, ry0, tilt) ->
                val rx = rx0 * U * scale
                val ry = ry0 * U * scale
                val a = (spin + i * 0.5f) * 2f * PI.toFloat() * (if (i == 0) 1f else -0.7f)
                if (sin(a) >= 0) {
                    val ox = rx * cos(a)
                    val oy = ry * sin(a)
                    val rad = tilt * PI.toFloat() / 180f
                    val px = cx + ox * cos(rad) - oy * sin(rad)
                    val py = cy + ox * sin(rad) + oy * cos(rad)
                    drawPath(starPath(px, py, 12f * U), if (i == 0) pal.soft else pal.surf)
                    drawPath(starPath(px, py, 12f * U), pal.ink, style = Stroke(2f * U, join = StrokeJoin.Round))
                }
            }
            // two shooting stars with swoosh tails
            for (k in 0 until 2) {
                val t = (streak + k * 0.5f) % 1f
                val sx = lerpF(-0.1f, 1.1f, t) * w
                val sy = h * (0.12f + k * 0.62f) + t * 40f * U
                drawLine(pal.soft.copy(alpha = 0.8f), Offset(sx - 90f * U, sy - 22f * U), Offset(sx, sy), 7f * U, StrokeCap.Round)
                drawLine(pal.surf, Offset(sx - 40f * U, sy - 10f * U), Offset(sx, sy), 4f * U, StrokeCap.Round)
                drawPath(starPath(sx, sy, 9f * U), pal.surf)
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = (if (big) 36 else 26).u), horizontalAlignment = Alignment.CenterHorizontally) {
            OutlinedTx(title(), if (big) 40f else 28f, pal.surf, pal.acc, shadow = 0f, maxLines = 1, align = TextAlign.Center)
            Spacer(Modifier.height(6.u))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip("ENTERING ORBIT · ${AppState.launchSys}", pal.surf, if (big) 12f else 9f)
                Spacer(Modifier.width(10.u))
                Tx("${(p * 100).toInt()}%", if (big) 22f else 15f, pal.soft, head = true)
            }
        }
    }
}

// ======================================================================
// 4 · FATAL ERROR — a cascade of fake error windows, then "PLAY ANYWAY"
// ======================================================================
@Composable
private fun FatalError(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val n = AppState.launchNumber
    Box(Modifier.fillMaxSize().background(pal.acc).dotGrid(pal.ink, 18.u, 1.1f.u, 0.18f)) {
        // trail of error windows
        val count = (win(p, 0f, 0.6f) * 12).toInt()
        for (i in 0 until count) {
            Panel(
                Modifier.offset((18 + i * 26).u, (18 + i * 16).u).width(170.u).height(70.u),
                fill = pal.surf, stroke = 2f, shadow = 4f, shape = RoundedCornerShape(10.u),
            ) {
                Box(Modifier.fillMaxWidth().height(18.u).flat(pal.ink, pal.ink, RoundedCornerShape(topStart = 10.u, topEnd = 10.u), 0.dp, 0.dp)) {
                    Tx("error.exe", 8f, pal.surf, modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.u))
                }
                Tx("NOT RESPONDING", 9f, pal.ink, head = true, modifier = Modifier.align(Alignment.Center).padding(top = 14.u))
            }
        }
        // the main dialog
        val pop = easeBack(win(p, 0.2f, 0.45f))
        val press = p > 0.82f
        Panel(
            Modifier.align(Alignment.Center).width(if (big) 560.u else 420.u).graphicsLayer { scaleX = pop; scaleY = pop; alpha = if (p > 0.2f) 1f else 0f },
            fill = pal.surf, stroke = 2.6f, shadow = 9f, shape = RoundedCornerShape(18.u),
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth().height(34.u).flat(pal.ink, pal.ink, RoundedCornerShape(topStart = 18.u, topEnd = 18.u), 0.dp, 0.dp)
                        .padding(horizontal = 14.u),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tx("kokoro.exe", 13f, pal.surf)
                    Spacer(Modifier.weight(1f))
                    repeat(3) { Box(Modifier.padding(start = 6.u).size(14.u).flat(pal.surf, pal.surf, CircleShape, 0.dp, 0.dp)) }
                }
                Row(Modifier.padding(18.u), verticalAlignment = Alignment.Top) {
                    Canvas(Modifier.size(56.u)) {
                        val s = size.width
                        val tri = Path().apply { moveTo(s / 2, s * 0.08f); lineTo(s * 0.95f, s * 0.9f); lineTo(s * 0.05f, s * 0.9f); close() }
                        drawPath(tri, pal.acc)
                        drawPath(tri, pal.ink, style = Stroke(s * 0.06f, join = StrokeJoin.Round))
                        drawLine(pal.surf, Offset(s / 2, s * 0.36f), Offset(s / 2, s * 0.62f), s * 0.09f, StrokeCap.Round)
                        drawCircle(pal.surf, s * 0.05f, Offset(s / 2, s * 0.76f))
                    }
                    Spacer(Modifier.width(14.u))
                    Column(Modifier.weight(1f)) {
                        Tx("A FATAL EXCEPTION 0E HAS OCCURRED AT 0028:C0FFEE$n.", if (big) 14f else 11f, maxLines = 2)
                        Spacer(Modifier.height(4.u))
                        Tx("TOO MUCH FUN DETECTED IN ${title()}.", if (big) 14f else 11f, pal.acc, maxLines = 2)
                        Spacer(Modifier.height(10.u))
                        Tx("DUMPING SAVE DATA... ${(win(p, 0.25f, 0.8f) * 100).toInt()}%", if (big) 10f else 8.5f, pal.ink2, spacing = 1f)
                        Spacer(Modifier.height(4.u))
                        SegMeter(16, (win(p, 0.25f, 0.8f) * 16).toInt(), segW = if (big) 14f else 10f, segH = 10f, gap = 3f, rising = false)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 18.u, end = 18.u, bottom = 16.u), horizontalArrangement = Arrangement.End) {
                    Chip("IGNORE", pal.surf, if (big) 12f else 10f)
                    Spacer(Modifier.width(10.u))
                    Box {
                        Chip(if (press) "OK!" else "PLAY ANYWAY", pal.acc, if (big) 12f else 10f, head = true, shadow = if (press) 0f else 3.4f,
                            modifier = Modifier.offset(if (press) 2.u else 0.u, if (press) 2.u else 0.u))
                        // fake cursor flies in and clicks
                        val c = easeOut(win(p, 0.5f, 0.8f))
                        Canvas(Modifier.align(Alignment.Center).offset(lerpF(150f, 6f, c).u, lerpF(90f, 8f, c).u).size(26.u)) {
                            val s = size.width / 46f
                            val cur = Path().apply {
                                moveTo(0f, 0f); lineTo(0f, 64f * s); lineTo(15f * s, 50f * s); lineTo(26f * s, 74f * s)
                                lineTo(37f * s, 69f * s); lineTo(26f * s, 45f * s); lineTo(46f * s, 45f * s); close()
                            }
                            drawPath(cur, pal.surf)
                            drawPath(cur, pal.ink, style = Stroke(4f * s, join = StrokeJoin.Round))
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// 5 · INCOMING CALL — the game is calling. Pick up.
// ======================================================================
@Composable
private fun IncomingCall(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val ring = loopT(1100, "ring")
    val buzz = loopT(120, "buzz")
    val U = unitPx()
    val connected = p > 0.72f
    val n = AppState.launchNumber
    Box(Modifier.fillMaxSize().background(pal.field).dotGrid(pal.ink, 18.u, 1.1f.u)) {
        Canvas(Modifier.fillMaxSize()) {
            if (!connected) {
                val c = Offset(size.width / 2, size.height / 2)
                for (k in 0 until 3) {
                    val t = (ring + k / 3f) % 1f
                    drawCircle(pal.ink.copy(alpha = 0.5f * (1f - t)), (130f + t * 260f) * U, c, style = Stroke(4f * U))
                }
            }
        }
        OutlinedTx("RING", if (big) 54f else 34f, pal.acc, pal.ink,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 30.u).rotate(-10f).graphicsLayer { alpha = if (connected) 0f else 1f })
        OutlinedTx(if (connected) "HELLO?" else "RING", if (big) 54f else 34f, pal.surf, pal.ink,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 30.u).rotate(9f))
        val shake = if (connected) 0f else sin(buzz * 2f * PI.toFloat()) * 4f
        Panel(
            Modifier.align(Alignment.Center).offset(shake.u, 0.u).width(if (big) 230.u else 170.u).height(if (big) 420.u else 330.u),
            fill = pal.surf, stroke = 3f, shadow = 10f, shape = RoundedCornerShape(40.u),
        ) {
            Column(Modifier.fillMaxSize().padding(14.u), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(50.u).height(8.u).flat(pal.ink, pal.ink, Pill, 0.dp, 0.dp))
                Spacer(Modifier.height(12.u))
                Box(Modifier.weight(1f).fillMaxWidth().flat(pal.ink, pal.ink, RoundedCornerShape(24.u), 0.dp, 0.dp).padding(14.u)) {
                    Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                        Tx(if (connected) "CONNECTED" else "INCOMING CALL", if (big) 12f else 9f, pal.soft, spacing = 2f)
                        Spacer(Modifier.height(10.u))
                        Glyph(G.HEART, pal.acc, Modifier.size(if (big) 70.u else 50.u))
                        Spacer(Modifier.height(10.u))
                        Tx(title(), if (big) 20f else 14f, pal.surf, head = true, maxLines = 3, align = TextAlign.Center)
                        Spacer(Modifier.height(6.u))
                        Tx("+${AppState.launchSys} $n-${(n * 7) % 9000 + 1000}", if (big) 11f else 8.5f, pal.ink2, spacing = 1f)
                    }
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Box(Modifier.size(if (big) 46.u else 36.u).flat(pal.soft, pal.surf, CircleShape, 2.u, 0.dp), contentAlignment = Alignment.Center) {
                            Tx("X", if (big) 16f else 12f, pal.ink, head = true)
                        }
                        val pulse = if (connected) 1f else 1f + 0.12f * sin(ring * 2f * PI.toFloat() * 2f)
                        Box(
                            Modifier.size(if (big) 46.u else 36.u).graphicsLayer { scaleX = pulse; scaleY = pulse }
                                .flat(if (connected) pal.surf else pal.acc, pal.surf, CircleShape, 2.u, 0.dp),
                            contentAlignment = Alignment.Center,
                        ) { Glyph(G.HEART, if (connected) pal.acc else pal.surf, Modifier.size(if (big) 22.u else 17.u), shadow = false) }
                    }
                }
            }
        }
    }
}

// ======================================================================
// 6 · HEARTBEAT — kokoro means heart. Patient monitor.
// ======================================================================
@Composable
private fun Heartbeat(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val beat = loopT(800, "beat")
    val U = unitPx()
    val bpm = 72 + (p * 66).toInt()
    Box(Modifier.fillMaxSize().background(pal.ink)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val g = 20f * U
            var x = 0f
            while (x < w) { drawLine(pal.acc.copy(alpha = if ((x / g).toInt() % 5 == 0) 0.3f else 0.12f), Offset(x, 0f), Offset(x, h), 1.2f * U); x += g }
            var y = 0f
            while (y < h) { drawLine(pal.acc.copy(alpha = if ((y / g).toInt() % 5 == 0) 0.3f else 0.12f), Offset(0f, y), Offset(w, y), 1.2f * U); y += g }

            val base = h * 0.58f
            val path = Path().apply {
                moveTo(0f, base)
                var bx = 0f
                val period = 170f * U
                while (bx < w) {
                    lineTo(bx + 40f * U, base)
                    quadraticTo(bx + 50f * U, base - 14f * U, bx + 60f * U, base)
                    lineTo(bx + 72f * U, base)
                    lineTo(bx + 78f * U, base + 12f * U)
                    lineTo(bx + 86f * U, base - 110f * U)
                    lineTo(bx + 94f * U, base + 40f * U)
                    lineTo(bx + 100f * U, base)
                    lineTo(bx + 116f * U, base)
                    quadraticTo(bx + 132f * U, base - 28f * U, bx + 148f * U, base)
                    lineTo(bx + period, base)
                    bx += period
                }
            }
            val reveal = w * easeOut(win(p, 0f, 0.95f))
            clipRect(0f, 0f, reveal, h) {
                drawPath(path, pal.soft.copy(alpha = 0.35f), style = Stroke(12f * U, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, pal.soft, style = Stroke(4.5f * U, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            drawLine(pal.surf.copy(alpha = 0.6f), Offset(reveal, 0f), Offset(reveal, h), 2f * U)
            drawCircle(pal.surf, 7f * U, Offset(reveal, base))
        }
        val thump = 1f + 0.18f * maxOf(0f, sin(beat * 2f * PI.toFloat() * 2f)) * (if (beat < 0.5f) 1f else 0.4f)
        Glyph(G.HEART, pal.acc, Modifier.align(Alignment.TopEnd).padding(top = 22.u, end = 30.u).size(if (big) 120.u else 80.u)
            .graphicsLayer { scaleX = thump; scaleY = thump })
        Column(Modifier.align(Alignment.TopStart).padding(start = 26.u, top = 22.u)) {
            Tx("KOKORO MEDICAL · BED ${AppState.launchSys}", if (big) 12f else 9f, pal.soft, spacing = 2f)
            Spacer(Modifier.height(6.u))
            Row(verticalAlignment = Alignment.Bottom) {
                Tx("$bpm", if (big) 80f else 52f, pal.surf, head = true)
                Spacer(Modifier.width(8.u))
                Tx("BPM", if (big) 18f else 13f, pal.soft, head = true, modifier = Modifier.padding(bottom = 10.u))
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 26.u, bottom = 24.u)) {
            Tx("PATIENT", if (big) 10f else 8f, pal.soft, spacing = 2f)
            Tx(title(), if (big) 26f else 17f, pal.surf, head = true)
        }
        Chip(if (p > 0.8f) "VITALS: HYPE" else "VITALS: STABLE", if (p > 0.8f) pal.acc else pal.surf, if (big) 12f else 9f,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 26.u, bottom = 26.u))
    }
}

// ======================================================================
// 7 · BOARDING PASS — now boarding: your game
// ======================================================================
@Composable
private fun BoardingPass(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val scan = loopT(900, "scan")
    val n = AppState.launchNumber
    val slide = easeOut(win(p, 0f, 0.35f))
    val sys = AppState.launchSys.ifEmpty { "???" }
    BoxWithConstraints(Modifier.fillMaxSize().background(pal.field).dotGrid(pal.ink, 18.u, 1.1f.u)) {
        val tw: Dp = maxWidth * 0.86f
        Panel(
            Modifier.align(Alignment.Center).offset(maxWidth * (1f - slide), 0.dp).width(tw).height(if (big) 300.u else 250.u),
            fill = pal.surf, stroke = 2.6f, shadow = 9f, shape = RoundedCornerShape(22.u),
        ) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight().padding(18.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip("BOARDING PASS", pal.acc, if (big) 12f else 9f, head = true)
                        Spacer(Modifier.width(8.u))
                        Tx("KOKORO AIR", if (big) 12f else 9f, pal.ink2, head = true)
                    }
                    Spacer(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tx("HOME", if (big) 44f else 30f, head = true)
                        Canvas(Modifier.padding(horizontal = 12.u).width(if (big) 70.u else 46.u).height(20.u)) {
                            val y = size.height / 2
                            drawLine(pal.ink, Offset(0f, y), Offset(size.width - 8f, y), size.height * 0.22f, StrokeCap.Round)
                            val hd = Path().apply { moveTo(size.width, y); lineTo(size.width - 14f, y - 9f); lineTo(size.width - 14f, y + 9f); close() }
                            drawPath(hd, pal.ink)
                            drawPath(hd, pal.ink, style = Stroke(6f, join = StrokeJoin.Round))
                        }
                        Tx(sys, if (big) 44f else 30f, pal.acc, head = true)
                    }
                    Tx(title(), if (big) 14f else 11f, maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(if (big) 26.u else 16.u)) {
                        GamesPage.StatBlock("PASSENGER", "P1")
                        GamesPage.StatBlock("FLIGHT", "KK$n")
                        GamesPage.StatBlock("GATE", "${n % 40 + 1}")
                        GamesPage.StatBlock("SEAT", "${n % 30 + 1}${"ABCDEF"[n % 6]}")
                    }
                }
                // perforation + stub
                Canvas(Modifier.width(18.u).fillMaxHeight()) {
                    var y = 10f
                    while (y < size.height - 10f) { drawLine(pal.ink.copy(alpha = 0.5f), Offset(size.width / 2, y), Offset(size.width / 2, y + 8f), 3f, StrokeCap.Round); y += 16f }
                    drawCircle(pal.field, size.width * 0.7f, Offset(size.width / 2, 0f))
                    drawCircle(pal.field, size.width * 0.7f, Offset(size.width / 2, size.height))
                }
                Box(Modifier.width(if (big) 150.u else 110.u).fillMaxHeight().padding(14.u)) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box {
                            Barcode(if (big) 110f else 80f, if (big) 110f else 80f, n)
                            Canvas(Modifier.size(if (big) 110.u else 80.u)) {
                                val y = size.height * scan
                                drawLine(pal.acc, Offset(-6f, y), Offset(size.width + 6f, y), 5f, StrokeCap.Round)
                            }
                        }
                        Spacer(Modifier.height(8.u))
                        Tx(if (p > 0.78f) "SCANNED" else "SCANNING", if (big) 11f else 8f, pal.ink2, head = true)
                    }
                }
            }
            val st = easeBack(win(p, 0.78f, 0.95f))
            if (p > 0.78f) {
                OutlinedTx("BOARDED", if (big) 48f else 34f, pal.acc, pal.ink,
                    modifier = Modifier.align(Alignment.Center).rotate(-12f).graphicsLayer { scaleX = 2f - st; scaleY = 2f - st; alpha = st.coerceIn(0f, 1f) })
            }
        }
    }
}

private data class St(val fx: Float, val fy: Float, val rot: Float, val at: Float, val size: Float, val glyph: G?, val label: String?, val fill: Color)

// ======================================================================
// 8 · STICKER SLAP — stickers slam down one after another, last one is the game
// ======================================================================
@Composable
private fun StickerSlap(big: Boolean) {
    val pal = LocalPal.current
    val p = launchProgress()
    val list = remember(AppState.launchSerial, pal) {
        listOf(
            St(0.14f, 0.22f, -14f, 0.00f, 110f, G.STAR, null, pal.acc),
            St(0.84f, 0.20f, 12f, 0.06f, 100f, G.HEART, null, pal.soft),
            St(0.22f, 0.76f, 8f, 0.12f, 96f, G.DISC, null, pal.surf),
            St(0.80f, 0.78f, -10f, 0.18f, 104f, G.PAD, null, pal.surf),
            St(0.50f, 0.16f, 6f, 0.24f, 0f, null, "PRESS START", pal.acc),
            St(0.36f, 0.42f, -8f, 0.30f, 74f, G.SPARKLE, null, pal.surf),
            St(0.68f, 0.50f, 14f, 0.34f, 0f, null, "1UP", pal.surf),
            St(0.12f, 0.50f, 10f, 0.38f, 0f, null, "GG!", pal.soft),
            St(0.90f, 0.50f, -6f, 0.42f, 70f, G.TROPHY, null, pal.soft),
            St(0.55f, 0.84f, -4f, 0.46f, 0f, null, AppState.launchSys, pal.ink),
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(pal.field).dotGrid(pal.ink, 18.u, 1.1f.u)) {
        val W = maxWidth
        val H = maxHeight
        val k = if (big) 1f else 0.75f
        list.forEach { s ->
            val t = win(p, s.at, s.at + 0.1f)
            if (t > 0f) {
                val sc = 1.9f - 0.9f * easeBack(t)
                Box(
                    Modifier.offset(W * s.fx, H * s.fy).graphicsLayer {
                        scaleX = sc; scaleY = sc; rotationZ = s.rot
                        translationX = -size.width / 2; translationY = -size.height / 2
                    }
                ) {
                    if (s.glyph != null) Glyph(s.glyph, s.fill, Modifier.size((s.size * k).u))
                    else Chip(s.label ?: "", s.fill, (if (big) 22f else 15f), head = true, shadow = 5f)
                }
            }
        }
        val t = win(p, 0.6f, 0.75f)
        if (t > 0f) {
            val sc = 2.2f - 1.2f * easeBack(t)
            Panel(
                Modifier.align(Alignment.Center).graphicsLayer { scaleX = sc; scaleY = sc; rotationZ = -3f },
                fill = pal.surf, stroke = 3f, shadow = 10f, shape = RoundedCornerShape(36.u),
            ) {
                OutlinedTx(title(), if (big) 48f else 32f, pal.acc, pal.ink, maxLines = 2, align = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 26.u, vertical = 12.u))
            }
        }
    }
}
