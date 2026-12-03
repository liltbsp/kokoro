package com.themerchdept.kokoro

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.provider.Settings
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Taps / long-presses / scrolls wherever the trackpad cursor points (any display). */
class KokoPointerService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
    override fun onUnbind(intent: Intent?): Boolean { if (instance === this) instance = null; return super.onUnbind(intent) }

    private fun gesture(display: Int, path: Path, ms: Long) {
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms))
            .setDisplayId(display)
            .build()
        dispatchGesture(g, null, null)
    }

    fun tap(display: Int, x: Float, y: Float, long: Boolean = false) =
        gesture(display, Path().apply { moveTo(x, y) }, if (long) 650 else 40)

    fun scroll(display: Int, x: Float, y: Float, dy: Float) =
        gesture(display, Path().apply { moveTo(x, y); lineTo(x, (y - dy).coerceAtLeast(1f)) }, 180)

    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)

    companion object {
        @Volatile var instance: KokoPointerService? = null
        fun enabled() = instance != null
        fun openSettings() {
            val ctx = AppState.activityRef?.get() ?: App.instance
            runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            AppState.toast("TURN ON 'KOKOBOARD TRACKPAD' UNDER INSTALLED APPS / SERVICES")
        }
    }
}

/** The on-screen cursor the trackpad drives. */
object Pointer {
    private val cursor = Overlay(touchable = false)
    var display: Display? = null
        private set
    var x = 0f
        private set
    var y = 0f
        private set
    private var w = 1000f
    private var h = 600f

    /** Puts the cursor on [d] (centred the first time). */
    fun showOn(d: Display) {
        if (display?.displayId != d.displayId) {
            display = d
            val b = Screens.windowContext(d).getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            w = b.width().toFloat(); h = b.height().toFloat()
            x = w / 2; y = h / 2
        }
        cursor.show(d, 0, floating = true) { CursorArrow() }
        cursor.moveTo(x.toInt(), y.toInt())
    }

    fun hide() { cursor.hide(); display = null }

    fun move(dx: Float, dy: Float) {
        val k = 0.8f + Store.settings.trackSpeed * 0.45f
        // a little acceleration: quick flicks travel further
        val acc = 1f + (abs(dx) + abs(dy)) / 40f
        x = (x + dx * k * acc).coerceIn(0f, w - 2)
        y = (y + dy * k * acc).coerceIn(0f, h - 2)
        cursor.moveTo(x.toInt(), y.toInt())
    }

    private fun svc(): KokoPointerService? = KokoPointerService.instance ?: run { KokoPointerService.openSettings(); null }

    fun click(long: Boolean = false) {
        val d = display ?: return
        svc()?.tap(d.displayId, x, y, long)
        Haptics.click()
    }

    fun scroll(dy: Float) {
        val d = display ?: return
        svc()?.scroll(d.displayId, x, y, dy * 2.2f)
    }

    fun back() { svc()?.back() }
}

@Composable
private fun CursorArrow() {
    val pal = AppState.palette
    Canvas(Modifier.size(30.dp)) {
        val s = size.width / 30f
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(1f * s, 1f * s); lineTo(1f * s, 24f * s); lineTo(7f * s, 18f * s); lineTo(11f * s, 28f * s)
            lineTo(15f * s, 26f * s); lineTo(11f * s, 17f * s); lineTo(19f * s, 17f * s); close()
        }
        drawPath(p, pal.acc)
        drawPath(p, pal.ink, style = Stroke(2.2f * s, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

/**
 * The trackpad surface. One finger moves the cursor and a quick tap clicks; two fingers scroll.
 * Side buttons: CLICK, HOLD (long-press) and BACK.
 */
@Composable
fun TrackpadPanel(modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    Row(modifier.fillMaxSize().padding(6.u), horizontalArrangement = Arrangement.spacedBy(8.u)) {
        Box(
            Modifier.weight(1f).fillMaxHeight()
                .flat(pal.surf, pal.ink, SoftChamfer(14.u, 13.u), 2.2.u, 4.u)
                .dotGrid(pal.ink, 16.u, 1.1f.u)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val t0 = down.uptimeMillis
                        var travel = 0f
                        var multi = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) multi = true
                            val d = pressed.fold(Offset.Zero) { a, c -> a + c.positionChange() } / pressed.size.toFloat()
                            travel += abs(d.x) + abs(d.y)
                            if (multi) Pointer.scroll(-d.y) else Pointer.move(d.x, d.y)
                            ev.changes.forEach { it.consume() }
                        }
                        if (!multi && travel < 14.dp.toPx() && ev0Duration(t0) < 260) Pointer.click()
                    }
                },
        ) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Glyph(G.PAD, pal.soft, Modifier.size(40.u), shadow = false)
                Tx("TRACKPAD", 14f, pal.ink2, head = true)
                Tx("TAP = CLICK · 2 FINGERS = SCROLL", 8f, pal.ink2, spacing = 1f)
            }
            if (!KokoPointerService.enabled()) {
                Box(Modifier.align(Alignment.TopCenter).padding(8.u).tap("enablepad") { KokoPointerService.openSettings() }) {
                    Chip("TAP TO TURN ON CLICKS", pal.acc, 9f)
                }
            }
        }
        Column(Modifier.width(92.u).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.u)) {
            PadButton("CLICK", pal.acc, Modifier.weight(1.4f)) { Pointer.click() }
            PadButton("HOLD", pal.soft, Modifier.weight(1f)) { Pointer.click(long = true) }
            PadButton("BACK", pal.surf, Modifier.weight(1f)) { Pointer.back() }
        }
    }
}

private fun ev0Duration(t0: Long): Long = android.os.SystemClock.uptimeMillis() - t0

@Composable
private fun PadButton(label: String, fill: androidx.compose.ui.graphics.Color, modifier: Modifier, onTap: () -> Unit) {
    val pal = LocalPal.current
    Box(modifier.fillMaxWidth().flat(fill, pal.ink, SoftChamfer(10.u, 9.u), 2.u, 3.u).tap(label) { onTap() }, contentAlignment = Alignment.Center) {
        Tx(label, 12f, pal.on(fill), head = true)
    }
}
