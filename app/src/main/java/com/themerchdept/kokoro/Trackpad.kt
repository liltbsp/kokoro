package com.themerchdept.kokoro

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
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
    private var watch: kotlinx.coroutines.Job? = null

    override fun onServiceConnected() {
        instance = this
        // Only sit in the middle of controller input when the KOKOBOARD shortcut is on and no game is
        // running. Key filtering makes Android wait on KOKORO for every button press, so during play it
        // stays out of the way entirely.
        watch?.cancel()
        watch = AppState.scope.launch {
            androidx.compose.runtime.snapshotFlow {
                // KOKOMANAGER's app: only while its panel is open. KOKOBOARD's app: while the trackpad shortcut is on.
                if (Siblings.isManager) KokoManager.open else Store.settings.kbShortcut != 0 && AppState.nowPlaying == null
            }
                .distinctUntilChanged()
                .collect { filter -> setKeyFilter(filter) }
        }
    }

    private fun setKeyFilter(on: Boolean, force: Boolean = false) {
        runCatching {
            val info = serviceInfo ?: return
            val f = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            val want = if (on) info.flags or f else info.flags and f.inv()
            if (force || want != info.flags) { info.flags = want; serviceInfo = info }
            if (!on) { down.clear(); swallowed.clear() }
        }
    }

    /** KOKOMANAGER: let go of the controller completely unless the panel is really on screen. */
    fun releaseKeys() = setKeyFilter(Siblings.isManager && KokoManager.open, force = true)
    /** Remembers which app is in front, so "open behind" can hand the screen back to it. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        Shortcuts.noteForeground(e.packageName?.toString() ?: return, e.className?.toString() ?: "")
    }

    private val down = HashSet<Int>()
    private val swallowed = HashSet<Int>()

    /** Watches the controller for the KOKOBOARD shortcut (e.g. L3 + R3). Everything else passes straight through. */
    override fun onKeyEvent(e: android.view.KeyEvent): Boolean {
        // KOKOMANAGER's window may not get key focus as an accessibility overlay: hand it the controller directly
        if (e.action == android.view.KeyEvent.ACTION_DOWN) Thor.lastKey = e.keyCode
        // only while KOKOMANAGER is really on screen; otherwise the controller goes to whatever you're playing
        if (Siblings.isManager) return KokoManager.showing && KokoManager.onKey(e)
        val combo = when (Store.settings.kbShortcut) {
            1 -> setOf(android.view.KeyEvent.KEYCODE_BUTTON_THUMBL, android.view.KeyEvent.KEYCODE_BUTTON_THUMBR)
            2 -> setOf(android.view.KeyEvent.KEYCODE_BUTTON_SELECT, android.view.KeyEvent.KEYCODE_BUTTON_THUMBL)
            3 -> setOf(android.view.KeyEvent.KEYCODE_BUTTON_SELECT, android.view.KeyEvent.KEYCODE_BUTTON_THUMBR)
            else -> return false
        }
        val k = e.keyCode
        if (k !in combo) return false
        when (e.action) {
            android.view.KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount > 0) return k in swallowed
                down += k
                if (down.containsAll(combo)) {
                    swallowed += k
                    android.os.Handler(android.os.Looper.getMainLooper()).post { KB.shortcut() }
                    return true
                }
            }
            android.view.KeyEvent.ACTION_UP -> {
                down -= k
                if (swallowed.remove(k)) return true
            }
        }
        return false
    }
    override fun onInterrupt() {}
    override fun onDestroy() { watch?.cancel(); if (instance === this) instance = null; super.onDestroy() }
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
            AppState.toast(if (Siblings.isManager) "TURN ON 'KOKOMANAGER' UNDER INSTALLED APPS / SERVICES" else "TURN ON 'KOKOBOARD TRACKPAD' UNDER INSTALLED APPS / SERVICES")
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
    private var dens = 2f
    private var w = 1000f
    private var h = 600f

    /** Puts the cursor on [d] (centred the first time). */
    fun showOn(d: Display) {
        if (display?.displayId != d.displayId) {
            display = d
            val b = Screens.windowContext(d).getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            w = b.width().toFloat(); h = b.height().toFloat()
            dens = Screens.windowContext(d).resources.displayMetrics.density
            x = w / 2; y = h / 2
        }
        cursor.show(d, 0, floating = true) { CursorIcon(Store.settings.cursor, Modifier.size(CURSOR_DP.dp)) }
        place()
    }

    fun hide() { cursor.hide(); display = null }

    fun move(dx: Float, dy: Float) {
        val k = 0.8f + Store.settings.trackSpeed * 0.45f
        // a little acceleration: quick flicks travel further
        val acc = 1f + (abs(dx) + abs(dy)) / 40f
        x = (x + dx * k * acc).coerceIn(0f, w - 2)
        y = (y + dy * k * acc).coerceIn(0f, h - 2)
        place()
    }

    /** Positions the cursor window so its hotspot (not its corner) sits on x/y. */
    private fun place() {
        if (display == null) return
        val hs = Cursors.hotspot(Store.settings.cursor).let { if (Store.settings.cursor == Cursors.CUSTOM) androidx.compose.ui.geometry.Offset.Zero else it }
        val k = CURSOR_DP * dens / 32f
        cursor.moveTo((x - hs.x * k).toInt(), (y - hs.y * k).toInt())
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

private const val CURSOR_DP = 34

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
                CursorIcon(Store.settings.cursor, Modifier.size(44.u))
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
