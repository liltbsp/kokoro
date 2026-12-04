package com.themerchdept.kokoro

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlin.random.Random

// ======================================================================
// Units: every window is laid out on a 540-unit-tall canvas, like the mockups.
// ======================================================================
val LocalU = staticCompositionLocalOf { 1.dp }

val Number.u: Dp
    @Composable @ReadOnlyComposable get() = LocalU.current * this.toFloat()

val Number.ts: TextUnit
    @Composable @ReadOnlyComposable get() = with(LocalDensity.current) { (LocalU.current * this@ts.toFloat()).toSp() }

/** Scales its content so 540 units fill the height (or [minW] units fill the width, whichever is smaller). */
@Composable
fun Scaled(minW: Float, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val unit = minOf(maxHeight / 540f, maxWidth / minW)
        CompositionLocalProvider(LocalU provides unit) { content() }
    }
}

// ======================================================================
// Type
// ======================================================================
val Audiowide = FontFamily(Font(R.font.audiowide, FontWeight.Normal))
val Grotesk = FontFamily(
    Font(R.font.space_grotesk_regular, FontWeight.Normal),
    Font(R.font.space_grotesk_medium, FontWeight.Medium),
    Font(R.font.space_grotesk_bold, FontWeight.Bold),
)

@Composable
fun Tx(
    text: String,
    size: Float,
    color: Color = LocalPal.current.ink,
    modifier: Modifier = Modifier,
    head: Boolean = false,
    weight: FontWeight = FontWeight.Bold,
    spacing: Float = 0f,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Unspecified,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size.ts,
            fontFamily = if (head) Audiowide else Grotesk,
            fontWeight = if (head) FontWeight.Normal else weight,
            letterSpacing = spacing.ts,
            textAlign = align,
            lineHeight = (size * 1.18f).ts,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        softWrap = maxLines > 1,
    )
}

// ======================================================================
// Chamfer: top-left and bottom-right corners clipped (the kit's signature)
// ======================================================================
class ChamferShape(private val cut: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val c = with(density) { cut.toPx() }.coerceAtMost(minOf(size.width, size.height) / 2f)
        val p = Path().apply {
            moveTo(c, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height - c)
            lineTo(size.width - c, size.height)
            lineTo(0f, size.height)
            lineTo(0f, c)
            close()
        }
        return Outline.Generic(p)
    }
}

/**
 * KOKORO's softer signature: top-left and bottom-right chamfered, the other two corners rounded.
 */
class SoftChamfer(private val cut: Dp, private val round: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val half = minOf(size.width, size.height) / 2f
        val c = with(density) { cut.toPx() }.coerceAtMost(half)
        val r = with(density) { round.toPx() }.coerceAtMost(half)
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(c, 0f)
            lineTo(w - r, 0f)
            arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
            lineTo(w, h - c)
            lineTo(w - c, h)
            lineTo(r, h)
            arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
            lineTo(0f, c)
            close()
        }
        return Outline.Generic(p)
    }
}

val Pill = RoundedCornerShape(percent = 50)

/** Gap between a panel's keyline and the picture inside it. */
const val BEVEL = 5f

/**
 * The exact inner outline of a Panel(cut = [cut]) shrunk by [inset] units: the same chamfer and the same
 * corner curve, just parallel to the border, so the bevel is an even band all the way round.
 */
@Composable
fun bevelShape(cut: Float, inset: Float = BEVEL): Shape =
    SoftChamfer((cut - inset * 0.83f).coerceAtLeast(0f).u, (cut * 0.9f - inset).coerceAtLeast(0f).u)

/** Padding + clip for a picture sitting inside a Panel(cut = [cut]). */
@Composable
fun Modifier.bevelled(cut: Float, inset: Float = BEVEL): Modifier = this.padding(inset.u).clip(bevelShape(cut, inset))

/** Flat fill + keyline + hard offset shadow. */
fun Modifier.flat(fill: Color, ink: Color, shape: Shape, stroke: Dp, shadow: Dp): Modifier = this.drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    val s = shadow.toPx()
    if (s > 0f) translate(s, s) { drawOutline(outline, ink) }
    drawOutline(outline, fill)
    if (stroke.toPx() > 0f) drawOutline(outline, ink, style = Stroke(width = stroke.toPx(), join = StrokeJoin.Round))
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    fill: Color = LocalPal.current.surf,
    cut: Float = 10f,
    stroke: Float = 2f,
    shadow: Float = 4f,
    ink: Color = LocalPal.current.ink,
    contentAlignment: Alignment = Alignment.TopStart,
    shape: Shape? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val s = shape ?: SoftChamfer(cut.u, (cut * 0.9f).u)
    Box(
        modifier.flat(fill, ink, s, stroke.u, shadow.u),
        contentAlignment = contentAlignment,
        content = content,
    )
}

@Composable
fun Chip(
    label: String,
    fill: Color = LocalPal.current.surf,
    size: Float = 10f,
    head: Boolean = false,
    modifier: Modifier = Modifier,
    shadow: Float = size * 0.28f,
) {
    val pal = LocalPal.current
    Panel(modifier, fill = fill, stroke = 1.6f, shadow = shadow, shape = Pill) {
        Tx(
            label, size, pal.on(fill), head = head, spacing = if (head) 0.4f else size * 0.08f,
            modifier = Modifier.padding(horizontal = (size * 1.0f).u, vertical = (size * 0.38f).u),
        )
    }
}

/** Little button badge used in hint bars: ink square with a letter. */
@Composable
fun KeyBadge(letter: String, size: Float = 14f) {
    val pal = LocalPal.current
    Box(
        Modifier.size(size.u).flat(pal.ink, pal.ink, CircleShape, 0.u, 0.u),
        contentAlignment = Alignment.Center,
    ) { Tx(letter, size * 0.62f, pal.surf, head = true) }
}

@Composable
fun Hint(letter: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        KeyBadge(letter)
        Spacer(Modifier.width(4.u))
        Tx(label, 9f, LocalPal.current.ink, spacing = 0.8f)
    }
}

@Composable
fun SegMeter(
    n: Int,
    filled: Int,
    segW: Float = 7f,
    segH: Float = 16f,
    gap: Float = 3f,
    rising: Boolean = true,
    fill: Color = LocalPal.current.acc,
    empty: Color = LocalPal.current.surf,
) {
    val pal = LocalPal.current
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(gap.u)) {
        repeat(n) { i ->
            val h = if (rising) segH * (0.35f + 0.65f * (i + 1) / n) else segH
            Box(
                Modifier.width(segW.u).height(h.u)
                    .flat(if (i < filled) fill else empty, pal.ink, Pill, 1.2f.u, 0.u)
            )
        }
    }
}

/** Triangle halftone fade, like the sticker in the kit. */
@Composable
fun Halftone(cols: Int, rows: Int, step: Float, rmax: Float, modifier: Modifier = Modifier, color: Color = LocalPal.current.ink, alpha: Float = 0.45f) {
    val stepDp = step.u
    val rDp = rmax.u
    Canvas(modifier.size((step * cols).u, (step * rows).u)) {
        val st = stepDp.toPx()
        val rm = rDp.toPx()
        for (j in 0 until rows) for (i in 0 until (cols - j)) {
            val r = rm * (1f - (i.toFloat() / cols) * 0.8f) * (1f - (j.toFloat() / rows) * 0.7f)
            if (r > 0.6f) drawCircle(color.copy(alpha = alpha), r, Offset(st / 2 + i * st, st / 2 + j * st))
        }
    }
}

@Composable
fun Sparkle(size: Float, fill: Color, modifier: Modifier = Modifier) {
    val ink = LocalPal.current.ink
    val sw = 1.6f.u
    Canvas(modifier.size(size.u)) {
        val c = this.size.width / 2f
        val r = c * 0.92f
        val k = r * 0.22f
        val p = Path().apply {
            moveTo(c, c - r)
            quadraticTo(c + k, c - k, c + r, c)
            quadraticTo(c + k, c + k, c, c + r)
            quadraticTo(c - k, c + k, c - r, c)
            quadraticTo(c - k, c - k, c, c - r)
            close()
        }
        drawPath(p, fill)
        drawPath(p, ink, style = Stroke(sw.toPx(), join = StrokeJoin.Round))
    }
}

@Composable
fun Target(size: Float, modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    val sw = 2f.u
    Canvas(modifier.size(size.u)) {
        val r = this.size.width / 2f
        val ctr = Offset(r, r)
        drawCircle(pal.acc, r, ctr)
        drawCircle(pal.ink, r - sw.toPx() / 2, ctr, style = Stroke(sw.toPx()))
        drawCircle(pal.surf, r * 0.74f, ctr)
        drawCircle(pal.acc, r * 0.5f, ctr)
        drawCircle(pal.surf, r * 0.27f, ctr)
        drawCircle(pal.ink, r * 0.11f, ctr)
    }
}

@Composable
fun Barcode(width: Float, height: Float, seed: Int, modifier: Modifier = Modifier) {
    val ink = LocalPal.current.ink
    Canvas(modifier.size(width.u, height.u)) {
        val rnd = Random(seed)
        val unit = this.size.width / 120f
        var x = 0f
        while (x < this.size.width) {
            val w = unit * listOf(1, 1, 2, 3)[rnd.nextInt(4)]
            if (x + w > this.size.width) break
            drawRect(ink, Offset(x, 0f), Size(w, this.size.height))
            x += w + unit * listOf(1, 1, 2)[rnd.nextInt(3)]
        }
    }
}

/** Dotted grid background. */
fun Modifier.dotGrid(color: Color, step: Dp, r: Dp, alpha: Float = 0.13f): Modifier = this.drawBehind {
    val st = step.toPx()
    val rr = r.toPx()
    val c = color.copy(alpha = alpha)
    var y = st / 2
    while (y < size.height) {
        var x = st / 2
        while (x < size.width) {
            drawCircle(c, rr, Offset(x, y))
            x += st
        }
        y += st
    }
}

/** Tiny left/right arrow for value pickers. */
@Composable
fun Arrow(left: Boolean, size: Float = 10f, color: Color = LocalPal.current.ink) {
    Canvas(Modifier.size(size.u)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            if (left) { moveTo(w * 0.8f, 0f); lineTo(w * 0.1f, h / 2); lineTo(w * 0.8f, h) } else { moveTo(w * 0.2f, 0f); lineTo(w * 0.9f, h / 2); lineTo(w * 0.2f, h) }
            close()
        }
        drawPath(p, color)
    }
}

/** Tap handler with no ripple (it's a flat UI). */
fun Modifier.tap(key: Any?, onTap: () -> Unit): Modifier = this.composed {
    val cb = rememberUpdatedState(onTap)
    Modifier.pointerInput(key) { detectTapGestures(onTap = { cb.value() }) }
}

/** Inset device frame line, like the wallpapers. */
@Composable
fun FrameLine(modifier: Modifier = Modifier, inset: Float = 10f, cut: Float = 18f, alpha: Float = 0.55f) {
    val ink = LocalPal.current.ink
    val shape = SoftChamfer(cut.u, cut.u)
    val sw = 1.6f.u
    Box(
        modifier.fillMaxSize().padding(inset.u).drawBehind {
            drawOutline(shape.createOutline(size, layoutDirection, this), ink.copy(alpha = alpha), style = Stroke(sw.toPx()))
        }
    )
}

/** Background field + dots, shared by both windows. */
@Composable
fun Field(content: @Composable BoxScope.() -> Unit) {
    val pal = LocalPal.current
    Box(
        Modifier.fillMaxSize().background(pal.field).dotGrid(pal.ink, 18.u, 1.1f.u),
        content = content,
    )
}

/**
 * Chunky display type with a thick round outline and optional hard shadow
 * (the flyer / sticker logotype look).
 */
@OptIn(ExperimentalTextApi::class)
@Composable
fun OutlinedTx(
    text: String,
    size: Float,
    fill: Color,
    outline: Color,
    modifier: Modifier = Modifier,
    stroke: Float = size * 0.14f,
    shadow: Float = size * 0.08f,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Unspecified,
    spacing: Float = 0f,
) {
    val strokePx = with(LocalDensity.current) { stroke.u.toPx() }
    val base = TextStyle(
        fontSize = size.ts, fontFamily = Audiowide, letterSpacing = spacing.ts,
        textAlign = align, lineHeight = (size * 1.08f).ts,
    )
    val outlineStyle = base.copy(color = outline, drawStyle = Stroke(width = strokePx * 2f, join = StrokeJoin.Round, cap = StrokeCap.Round))
    val wrap = maxLines > 1
    Box(modifier.padding(stroke.u)) {
        if (shadow > 0f) {
            BasicText(text, Modifier.offset(shadow.u, shadow.u), style = outlineStyle, maxLines = maxLines, overflow = TextOverflow.Clip, softWrap = wrap)
            BasicText(text, Modifier.offset(shadow.u, shadow.u), style = base.copy(color = outline), maxLines = maxLines, overflow = TextOverflow.Clip, softWrap = wrap)
        }
        BasicText(text, style = outlineStyle, maxLines = maxLines, overflow = TextOverflow.Clip, softWrap = wrap)
        BasicText(text, style = base.copy(color = fill), maxLines = maxLines, overflow = TextOverflow.Clip, softWrap = wrap)
    }
}
