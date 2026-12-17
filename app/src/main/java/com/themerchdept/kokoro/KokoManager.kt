package com.themerchdept.kokoro

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged

/**
 * KOKOMANAGER: KOKORO's take on the AYN menu. Opens over whatever is on the bottom screen when you
 * press the AYN button; d-pad/stick to move, left/right to change a row, A to press a button, L1/R1 for tabs, B to close.
 */
object KokoManager {
    var open by mutableStateOf(false)
        private set
    private var tab by mutableIntStateOf(0)
    private var idx by mutableIntStateOf(0)
    private var clock by mutableLongStateOf(System.currentTimeMillis())
    /** Which monitor card the d-pad is on (-1 = down in the tab), and which one is opened up (-1 = none). */
    private var statSel by mutableIntStateOf(-1)
    private var detail by mutableIntStateOf(-1)
    private val statNames = listOf("BATTERY", "CPU", "GPU", "POWER", "RAM")
    /** The last few minutes of each monitor (one sample every 2 s), for the graph in the opened card. */
    private val hist = List(5) { ArrayDeque<Float>() }
    private const val HIST = 90

    private fun sample() {
        val v = listOf(Thor.battery.toFloat(), Thor.cpuTemp, Thor.gpuLoad, Thor.watts, if (Thor.ramTotal > 0) Thor.ramUsed / Thor.ramTotal * 100f else 0f)
        v.forEachIndexed { i, x -> hist[i].addLast(x); while (hist[i].size > HIST) hist[i].removeFirst() }
    }

    private var view: FrameLayout? = null
    private var wm: WindowManager? = null
    private val owner = ServiceOwner()

    // ------------------------------------------------------------------ rows
    private class Item(
        val label: String,
        val value: () -> String,
        val change: ((Int) -> Unit)? = null,
        val press: (() -> Unit)? = null,
        /** 0..1 for a slider bar, null for none. */
        val level: (() -> Float)? = null,
        val needsHelper: Boolean = true,
        val on: (() -> Boolean)? = null,
        /** Shown as a tall quick button instead of a row. */
        val button: Boolean = false,
        /** Colour for the value and bar when it needs your attention (null = theme colours). */
        val tint: (() -> Color?)? = null,
        /** A row of small choices (like TOP / BOTTOM / BOTH); left/right picks. */
        val options: List<String>? = null,
        val selected: (() -> Int)? = null,
        /** Set straight from a finger on the slider: level 0..1, and whether the finger has let go. */
        val set: ((Float, Boolean) -> Unit)? = null,
    )

    /** Hot (CPU at 70°C and up) and cool (fan at 60% and up). */
    private val HOT = Color(0xFFE5484D)
    private val COOL = Color(0xFF3B82F6)

    private fun cycle(list: List<Int>, cur: Int, d: Int): Int {
        val i = list.indexOf(cur).let { if (it < 0) 0 else it }
        return list[(i + d).mod(list.size)]
    }

    /** The pages, switched with the small buttons along the bottom, L1 / R1, or a swipe. */
    private val tabs = listOf("SCREENS", "MONITOR", "APPS", "POWER", "QUICK")


    /** Rows first (things you adjust), then the tall quick buttons (on/off and one-press actions). */
    private fun items(t: Int): List<Item> = when (t) {
        // SCREENS: screen modes along the top, brightness on the left, volume on the right (laid out by Screens())
        0 -> listOf(
            Item("DUAL\nSCREEN", { "" }, press = { Thor.changeBottomOff(false) }, on = { !Thor.bottomOff }, button = true),
            Item("TOP\nONLY", { "" }, press = { Thor.changeBottomOff(true) }, on = { Thor.bottomOff }, button = true),
            Item("SWAP\nSCREENS", { "" }, press = { Siblings.swapKokoro() }, needsHelper = false, button = true),
            Item("DUAL\nSCREEN", { "${Thor.brightness * 100 / 255}%" }, level = { Thor.brightness / 255f },
                change = { d -> Thor.screenBright(2, (Thor.brightness + d * 13) / 255f, true) }, set = { f, fin -> Thor.screenBright(2, f, fin) }),
            Item("TOP\nSCREEN", { "${Thor.brightness * 100 / 255}%" }, level = { Thor.brightness / 255f },
                change = { d -> Thor.screenBright(0, (Thor.brightness + d * 13) / 255f, true) }, set = { f, fin -> Thor.screenBright(0, f, fin) }),
            Item("BOTTOM\nSCREEN", { "${Thor.subBrightness * 100 / 255}%" }, level = { Thor.subBrightness / 255f },
                change = { d -> Thor.screenBright(1, (Thor.subBrightness + d * 13) / 255f, true) }, set = { f, fin -> Thor.screenBright(1, f, fin) }),
            if (Bifrost.installed) Item("STICK\nLED", { Bifrost.active.ifEmpty { "BIFROST" }.uppercase() },
                change = { d -> Bifrost.step(d) }, press = { Bifrost.step(1) }, needsHelper = false)
            else Item("STICK\nLED", { if (Thor.led == 0) "OFF" else "${Thor.led}%" }, level = { Thor.led / 100f },
                change = { d -> Thor.changeLed(Thor.led + d * 10) }, set = { f, fin -> if (fin) Thor.changeLed((f * 20).roundToInt() * 5) }),
            Item("DUAL\nSCREEN", { "${Thor.volume}" }, level = { Thor.volume / Thor.volumeMax.coerceAtLeast(1).toFloat() },
                change = { d -> Thor.screenVolume(2, (Thor.volume + d) / Thor.volumeMax.coerceAtLeast(1).toFloat(), true) }, set = { f, fin -> Thor.screenVolume(2, f, fin) }),
            Item("TOP\nSCREEN", { "${Thor.volume}" }, level = { Thor.volume / Thor.volumeMax.coerceAtLeast(1).toFloat() }, needsHelper = false,
                change = { d -> Thor.screenVolume(0, (Thor.volume + d) / Thor.volumeMax.coerceAtLeast(1).toFloat(), true) }, set = { f, fin -> Thor.screenVolume(0, f, fin) }),
            Item("BOTTOM\nSCREEN", { "${Thor.subVolume}" }, level = { Thor.subVolume / 15f },
                change = { d -> Thor.screenVolume(1, (Thor.subVolume + d) / 15f, true) }, set = { f, fin -> Thor.screenVolume(1, f, fin) }),
        )
        // MONITOR: just the cards (laid out by Monitors())
        1 -> emptyList()
        3 -> buildList {
            add(Item("PERFORMANCE", { Thor.perfNames[Thor.perf] }, change = { d -> Thor.changePerf((Thor.perf + d).mod(3)) }, press = { Thor.changePerf((Thor.perf + 1) % 3) }))
            add(Item("FAN", { Thor.fanNames.getOrElse(Thor.fanModes.indexOf(Thor.fan)) { "SMART" } },
                change = { d -> Thor.changeFan(cycle(Thor.fanModes, Thor.fan, d)) }, press = { Thor.changeFan(cycle(Thor.fanModes, Thor.fan, 1)) }))
            add(Item("FAN SPEED", { if (Thor.fan == 6) "${Thor.fanPct}%" else "${Thor.fanPct}% · SETS CUSTOM" },
                change = { d -> Thor.changeFanPct(Thor.fanPct + d * 5) }, level = { (Thor.fanPct - 35) / 65f },
                tint = { if (Thor.fanPct >= 60) COOL else null }))
            add(Item("PULSE", { if (Pulse.installed) "A · NEXT POWER TIER" else "NOT INSTALLED" }, press = { Pulse.nextTier() }, needsHelper = false))
            add(Item("POWER\nSEPARATION", { "" }, press = { Thor.changeDirect(!Thor.direct) }, on = { Thor.direct }, button = true))
            add(Item("CLEAN\nMEMORY", { "" }, press = { Thor.cleanMemory() }, needsHelper = false, button = true))
            val g = AppState.nowPlaying ?: Library.recent().maxByOrNull { Store.stat(it.id).last }
            if (g != null) {
                val saved = Thor.profiles[g.id]
                add(Item(if (saved != null) "FORGET\nPROFILE" else "SAVE\nPROFILE", { g.title.uppercase() },
                    press = { if (saved != null) { Thor.forgetProfile(g.id); AppState.toast("PROFILE FORGOTTEN") } else { Thor.saveProfile(g.id); AppState.toast("SAVED FOR ${g.title.uppercase()}") } },
                    on = { saved != null }, button = true))
            }
            add(Item("AUTO\nPROFILES", { "" }, press = { Store.update { it.copy(gameProfiles = !it.gameProfiles) } },
                needsHelper = false, on = { Store.settings.gameProfiles }, button = true))
        }
        4 -> listOf(
            // Turn-on only: left/right do nothing here and A can't switch it off (that lives in KOKORO's Settings),
            // so moving through this tab can never hand the AYN button back to AYN by accident.
            Item("AYN BUTTON", { if (!Store.settings.kokoManager) "AYN MENU · A TO USE KOKOMANAGER" else if (onTop) "KOKOMANAGER · ON TOP" else "KOKOMANAGER · A TO FIX" },
                press = {
                    if (!Store.settings.kokoManager) Thor.setManager(true)
                    else if (!onTop && !KokoPointerService.enabled()) { hide(); KokoPointerService.openSettings() }
                }, needsHelper = false),
            Item("THEME", { AppState.palette.theme }, change = { d -> setTheme(d) }, press = { setTheme(1) }, needsHelper = false),
            Item("AYN MENU APP", { Thor.stockState }, needsHelper = false),
            Item("AYN SIGNAL", {
                val n = Thor.aynSignals
                (if (n == 0) "NOT HEARD YET" else "HEARD ${(System.currentTimeMillis() - Thor.aynSignalAt) / 1000}S AGO ($n) · ${Thor.aynLastExtras.uppercase()}") + " · KEY ${Thor.lastKey}"
            }, needsHelper = false),
            Item("CONTROLLER", { Thor.padNames.getOrElse(Thor.padModes.indexOf(Thor.pad)) { "XBOX" } },
                change = { d -> Thor.changePad(cycle(Thor.padModes, Thor.pad, d)) }, press = { Thor.changePad(cycle(Thor.padModes, Thor.pad, 1)) }),
            Item("WI-FI", { "" }, press = { Thor.toggleWifi() }, on = { Thor.wifi }, button = true),
            Item("BLUETOOTH", { "" }, press = { Thor.toggleBluetooth() }, on = { Thor.bluetooth }, button = true),
            Item("AIRPLANE", { "" }, press = { Thor.toggleAirplane() }, on = { Thor.airplane }, button = true),
            Item("DO NOT\nDISTURB", { "" }, press = { Thor.toggleDnd() }, on = { Thor.dnd }, button = true),
            Item("SHOT\nTOP", { "" }, press = { Thor.screenshot(0) }, button = true),
            Item("SHOT\nBOTTOM", { "" }, press = { Thor.screenshot(1) }, button = true),
            Item("SHOT\nBOTH", { "" }, press = { Thor.screenshot(2) }, button = true),
            Item("BOTTOM\nSCREEN OFF", { "" }, press = { Thor.changeBottomOff(true) }, on = { Thor.bottomOff }, button = true),
        )
        else -> listOf(
            Item("PULSE", { if (Pulse.installed) "A · NEXT POWER TIER" else "NOT INSTALLED" }, press = { Pulse.nextTier() }, needsHelper = false),
            Item("PROTON\nVPN", { if (ProtonVpn.connected) "CONNECTED" else "NOT CONNECTED" }, press = { ProtonVpn.press() }, needsHelper = false, on = { ProtonVpn.connected }, button = true),
            Item("BLIP", { "OPENS BEHIND" }, press = { Shortcuts.openBehind("net.blip.android", "BLIP"); AppState.toast("BLIP IS OPEN BEHIND KOKORO") }, needsHelper = false, button = true),
            Item("BIFROST", { "" }, press = { hide(); Shortcuts.open(Bifrost.PKG, "BIFROST") }, needsHelper = false, on = { Bifrost.active.isNotEmpty() }, button = true),
            Item("PULSE", { "" }, press = { hide(); Pulse.open() }, needsHelper = false, button = true),
            Item("SYSTEM\nSETTINGS", { "" }, press = { hide(); Shortcuts.systemSettings() }, needsHelper = false, button = true),
            Item("KOKORO", { "" }, press = { hide(); Siblings.openKokoro() }, needsHelper = false, button = true),
        )
    }
    private const val COLS = 4

    fun setTheme(d: Int) {
        val all = Palettes.all
        val p = all[(all.indexOf(AppState.palette).coerceAtLeast(0) + d).mod(all.size)]
        AppState.palette = p
        Store.update { it.copy(palette = p.id) }
    }

    private fun openKokoroSettings() {
        val c = App.instance
        runCatching {
            c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        if (AppState.page != Page.Config) AppState.push(Page.Config)
    }

    // ------------------------------------------------------------------ window
    private class KeyFrame(c: Context) : FrameLayout(c) {
        private var hatX = 0
        private var hatY = 0
        override fun dispatchKeyEvent(e: KeyEvent): Boolean = onKey(e) || super.dispatchKeyEvent(e)
        override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
            if ((e.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && e.action == MotionEvent.ACTION_MOVE) {
                val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X).let { if (abs(it) > 0.5f) it else e.getAxisValue(MotionEvent.AXIS_X) }
                val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y).let { if (abs(it) > 0.5f) it else e.getAxisValue(MotionEvent.AXIS_Y) }
                val nx = if (hx > 0.6f) 1 else if (hx < -0.6f) -1 else 0
                val ny = if (hy > 0.6f) 1 else if (hy < -0.6f) -1 else 0
                if (nx != hatX) { hatX = nx; if (nx != 0) act(if (nx > 0) Act.RIGHT else Act.LEFT) }
                if (ny != hatY) { hatY = ny; if (ny != 0) act(if (ny > 0) Act.DOWN else Act.UP) }
                return true
            }
            return super.dispatchGenericMotionEvent(e)
        }
    }

    fun toggle() = if (open) hide() else show()

    /** Opened by the AYN button: AYN's own menu opened with it (underneath KOKOMANAGER). */
    private var withStockMenu = false

    /** The AYN button: opens KOKOMANAGER, or closes it (AYN's menu closes itself on the same press). */
    fun aynPress() {
        if (open) { withStockMenu = false; hide() } else { show(); withStockMenu = open }
    }

    /** Really on screen (not just "open" on paper while Android quietly took the window away). */
    val showing: Boolean get() = open && view?.isAttachedToWindow == true && view?.windowVisibility == android.view.View.VISIBLE

    /**
     * The AYN button: make KOKOMANAGER be on screen, whatever state it thinks it's in.
     * Returns what happened, for the on-screen note.
     */
    fun aynOpen(): String {
        if (showing) return "ALREADY OPEN"
        if (open) { withStockMenu = false; view?.let { v -> runCatching { wm?.removeView(v) } }; view = null; wm = null; open = false }
        show()
        withStockMenu = open
        return when {
            !open -> "COULDN'T OPEN · NO WINDOW"
            onTop -> "OPENED (ON TOP)"
            else -> "OPENED (UNDER AYN'S MENU)"
        }
    }

    /** True when KOKOMANAGER is in an accessibility window (above AYN's menu); false in an ordinary overlay. */
    var onTop by mutableStateOf(false)
        private set
    private var warnedTop = false

    /**
     * The window KOKOMANAGER lives in. With KOKORO's accessibility service on (the KOKOBOARD TRACKPAD switch in
     * Android's accessibility settings) it's an accessibility overlay, which Android draws above every app
     * overlay, AYN's menu included. Without it, an ordinary overlay (which AYN's menu can cover).
     */
    private fun accessibilityContext(d: android.view.Display): Context? {
        val svc = KokoPointerService.instance ?: return null
        return runCatching {
            if (d.displayId == android.view.Display.DEFAULT_DISPLAY) svc
            else if (android.os.Build.VERSION.SDK_INT >= 31) svc.createWindowContext(d, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
            else null
        }.getOrNull()
    }

    fun show() {
        if (open) return
        val d = (if (Thor.bottomOff) null else Screens.bottom()) ?: Screens.top() ?: return
        if (!attach(d, accessibility = true) && !attach(d, accessibility = false)) { hide(); return }
        open = true
        idx = 0; statSel = if (tab == 1) 0 else -1; detail = -1
        Sfx.play(Sfx.S.SELECT)
        AppState.scope.launch { Thor.refresh() }
        Bifrost.refresh(); ProtonVpn.refresh()
        if (!onTop && !warnedTop && Store.settings.kokoManager) {
            warnedTop = true
            AppState.toast("TURN ON KOKOBOARD TRACKPAD IN ACCESSIBILITY SO KOKOMANAGER STAYS ABOVE AYN'S MENU")
        }
    }

    /** Puts the KOKOMANAGER window up on [d]; false if Android refused that kind of window. */
    private fun attach(d: android.view.Display, accessibility: Boolean): Boolean {
        val c: Context
        val type: Int
        if (accessibility) {
            c = accessibilityContext(d) ?: return false
            type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            if (!Screens.canOverlay()) { Screens.requestOverlay(); return false }
            c = Screens.windowContext(d)
            type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        return runCatching {
            val w = c.getSystemService(WindowManager::class.java)
            val frame = KeyFrame(c)
            val cv = ComposeView(c)
            owner.attach(cv); owner.attach(frame)
            cv.setContent { CompositionLocalProvider(LocalPal provides AppState.palette) { Scaled(470f) { Body() } } }
            frame.addView(cv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            frame.isFocusable = true
            frame.isFocusableInTouchMode = true
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START; title = "KOKOMANAGER" }
            w.addView(frame, p)
            frame.requestFocus()
            view = frame; wm = w
            onTop = accessibility
            true
        }.getOrDefault(false)
    }

    fun hide() {
        view?.let { v -> runCatching { wm?.removeView(v) } }
        if (open) Sfx.play(Sfx.S.BACK)
        view = null; wm = null; open = false
        withStockMenu = false
        // closing KOKOMANAGER any way (B, HOME, CLOSE) also clears AYN's menu if it got through
        if (Siblings.isManager) Thor.suppressStock()
    }

    // ------------------------------------------------------------------ input
    fun onKey(e: KeyEvent): Boolean {
        val a = Input.map(e.keyCode) ?: return false
        if (e.action == KeyEvent.ACTION_DOWN && (e.repeatCount == 0 || a in setOf(Act.UP, Act.DOWN, Act.LEFT, Act.RIGHT))) act(a)
        return true
    }

    private fun act(a: Act) {
        val list = items(tab)
        val rows = list.count { !it.button }
        val cur = list.getOrNull(idx)
        fun go(to: Int) { if (to in list.indices && to != idx) { idx = to; Sfx.play(Sfx.S.NAV) } }
        // an opened monitor card: left/right to flip between them, B or A to fold it back
        if (detail >= 0) {
            when (a) {
                Act.LEFT, Act.RIGHT -> { detail = (detail + if (a == Act.RIGHT) 1 else -1).mod(statNames.size); statSel = detail; Sfx.play(Sfx.S.NAV) }
                Act.A -> if (!detailAction(detail, 1)) { detail = -1; Sfx.play(Sfx.S.BACK) }
                Act.X -> detailAction(detail, -1)
                Act.B, Act.DOWN -> { detail = -1; Sfx.play(Sfx.S.BACK) }
                Act.START -> hide()
                else -> {}
            }
            return
        }
        // MONITOR page: the cards, three on top and two below
        if (tab == 1) {
            fun pick(to: Int) { if (to in statNames.indices && to != statSel) { statSel = to; Sfx.play(Sfx.S.NAV) } }
            if (statSel < 0) statSel = 0
            when (a) {
                Act.LEFT -> pick(statSel - 1)
                Act.RIGHT -> pick(statSel + 1)
                Act.DOWN -> if (statSel < 3) pick(minOf(statSel + 3, statNames.lastIndex))
                Act.UP -> if (statSel >= 3) pick(statSel - 3)
                Act.A -> { detail = statSel; Sfx.play(Sfx.S.SELECT) }
                Act.L1, Act.L2 -> flip(-1)
                Act.R1, Act.R2 -> flip(1)
                Act.B, Act.START -> hide()
                else -> {}
            }
            return
        }
        // SCREENS page: modes 0..2 along the top, brightness 3..6 on the left, volume 7..9 on the right
        if (tab == 0) {
            when (a) {
                Act.UP -> when (idx) { 3 -> go(0); 7 -> go(2); in 4..6, in 8..9 -> go(idx - 1); else -> {} }
                Act.DOWN -> when (idx) { 0, 1 -> go(3); 2 -> go(7); in 3..5, in 7..8 -> go(idx + 1); else -> {} }
                Act.LEFT, Act.RIGHT -> if (cur != null && !cur.button) use(cur, if (a == Act.RIGHT) 1 else -1)
                    else go((idx + if (a == Act.RIGHT) 1 else -1).coerceIn(0, 2))
                Act.A -> cur?.let { use(it, 0) }
                Act.L1, Act.L2 -> flip(-1)
                Act.R1, Act.R2 -> flip(1)
                Act.B, Act.START -> hide()
                else -> {}
            }
            return
        }
        when (a) {
            Act.UP -> when {
                idx < rows -> go(idx - 1)
                idx - COLS >= rows -> go(idx - COLS)
                else -> go(rows - 1)
            }
            Act.DOWN -> when {
                idx < rows - 1 -> go(idx + 1)
                idx == rows - 1 -> go(rows)
                else -> go(minOf(idx + COLS, list.lastIndex).takeIf { (it - rows) / COLS > (idx - rows) / COLS } ?: idx)
            }
            Act.LEFT, Act.RIGHT -> if (cur != null && !cur.button) use(cur, if (a == Act.RIGHT) 1 else -1)
                else go(idx + if (a == Act.RIGHT) 1 else -1)
            Act.A -> cur?.let { use(it, 0) }
            Act.L1, Act.L2 -> flip(-1)
            Act.R1, Act.R2 -> flip(1)
            Act.B, Act.START -> hide()
            else -> {}
        }
    }

    private fun use(it: Item, d: Int) {
        if (it.needsHelper && !Thor.helper) { AppState.error("NEEDS THE THOR'S BUILT-IN HELPER"); return }
        if (d == 0) (it.press ?: it.change?.let { c -> { c(1) } })?.invoke()
        else it.change?.invoke(d)
        Sfx.play(Sfx.S.TOGGLE)
        Haptics.tick()
    }

    private fun flip(d: Int) = goPage((tab + d).mod(tabs.size))

    private fun goPage(i: Int) {
        tab = i; idx = 0; statSel = if (i == 1) 0 else -1; detail = -1
        Sfx.play(Sfx.S.TOGGLE)
    }

    // ------------------------------------------------------------------ ui
    @Composable
    private fun Body() {
        val pal = LocalPal.current
        LaunchedEffect(Unit) {
            while (true) { Thor.refresh(); ProtonVpn.refresh(); sample(); clock = System.currentTimeMillis(); delay(2000) }
        }
        val enter by animateFloatAsState(if (open) 1f else 0f, tween(220), label = "kmIn")
        val swipe = 60.u
        Box(Modifier.fillMaxSize().background(pal.field).graphicsLayer { alpha = enter; translationY = (1f - enter) * 40f }
            // swipe left / right anywhere (except on a slider) to change page
            .pointerInput(Unit) {
                var acc = 0f
                detectHorizontalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = { if (abs(acc) > swipe.toPx()) flip(if (acc < 0) 1 else -1) },
                ) { _, dx -> acc += dx }
            }) {
            Halftone(14, 6, 14f, 4f, Modifier.align(Alignment.BottomEnd).padding(10.u), alpha = 0.25f)
            Column(Modifier.fillMaxSize().padding(horizontal = 18.u, vertical = 14.u)) {
                // header
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Tx("KOKOMANAGER", 26f, head = true)
                        val g = AppState.nowPlaying
                        Tx(g?.let { "NOW PLAYING · " + it.title.uppercase() } ?: "AYN THOR", 10f, pal.ink2, spacing = 1.4f)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Tx(SimpleDateFormat("h:mm", Locale.US).format(Date(clock)), 26f, head = true)
                        Tx(SimpleDateFormat("EEE d MMM", Locale.US).format(Date(clock)).uppercase(), 9f, pal.ink2, spacing = 1.2f)
                    }
                }
                Spacer(Modifier.height(10.u))
                if (detail >= 0) Detail(detail, Modifier.weight(1f).fillMaxWidth())
                else Column(Modifier.weight(1f)) {
                    if (!Thor.helper) {
                        Panel(Modifier.fillMaxWidth(), fill = pal.soft, cut = 8f, stroke = 1.6f, shadow = 3f) {
                            Tx("THE THOR'S BUILT-IN HELPER ISN'T ANSWERING · HARDWARE CONTROLS ARE OFF", 9f, pal.on(pal.soft), maxLines = 2, spacing = 0.8f, modifier = Modifier.padding(8.u))
                        }
                        Spacer(Modifier.height(8.u))
                    }
                    when (tab) {
                        0 -> Screens(items(0), Modifier.weight(1f))
                        1 -> Monitors(Modifier.weight(1f))
                        else -> {
                            // rows, then tall quick buttons
                            val list = items(tab)
                            val rows = list.filter { !it.button }
                            val buttons = list.filter { it.button }
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.u)) {
                                rows.forEachIndexed { i, it -> RowView(it, i == idx) { idx = i; use(it, 0) } }
                                if (buttons.isNotEmpty()) {
                                    Tx("QUICK BUTTONS", 8f, pal.ink2, spacing = 1.6f, modifier = Modifier.padding(top = 4.u))
                                    buttons.chunked(COLS).forEachIndexed { r, line ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.u)) {
                                            for (c in 0 until COLS) {
                                                val b = line.getOrNull(c)
                                                Box(Modifier.weight(1f)) {
                                                    if (b != null) {
                                                        val i = rows.size + r * COLS + c
                                                        QuickButton(b, i == idx) { idx = i; use(b, 0) }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                // the page buttons
                Spacer(Modifier.height(8.u))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.u)) {
                    KeyBadge("L", 13f)
                    tabs.forEachIndexed { i, t ->
                        val on = i == tab && detail < 0
                        Panel(Modifier.weight(1f).height(26.u).tap("kmtab$i") { goPage(i) }, fill = if (on) pal.acc else pal.surf,
                            cut = 6f, stroke = if (on) 2.2f else 1.5f, shadow = if (on) 3f else 2f, contentAlignment = Alignment.Center) {
                            Tx(t, 9f, pal.on(if (on) pal.acc else pal.surf), head = true, spacing = 1f)
                        }
                    }
                    KeyBadge("R", 13f)
                }
                Spacer(Modifier.height(6.u))
                // footer
                val msg = AppState.toastText
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (msg != null) Tx(msg, 10f, pal.ink, spacing = 1f, modifier = Modifier.weight(1f))
                    else Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                        if (detail >= 0) { Hint("◀▶", "NEXT CARD"); Hint("B", "BACK") }
                        else if (tab == 1) { Hint("A", "OPEN"); Hint("✥", "MOVE"); Hint("B", "CLOSE") }
                        else { Hint("A", "PRESS"); Hint("◀▶", "CHANGE"); Hint("L R", "PAGE"); Hint("B", "CLOSE") }
                    }
                    Chip("CLOSE", pal.ink, 10f, modifier = Modifier.tap("kmclose") { hide() })
                }
            }
        }
    }

    /** MONITOR page: the five cards, three on top and two below. */
    @Composable
    private fun Monitors(modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.u)) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.u)) {
                Stat(0, "${Thor.battery}%", if (Thor.charging) "CHARGING" else "%.0f°C".format(Thor.batTemp), Thor.battery / 100f, Modifier.weight(1f))
                Stat(1, if (Thor.cpuTemp > 0) "%.0f°".format(Thor.cpuTemp) else "--", "TEMP", (Thor.cpuTemp / 100f).coerceIn(0f, 1f), Modifier.weight(1f),
                    alert = if (Thor.cpuTemp >= 70f) HOT else null)
                Stat(2, "%.0f%%".format(Thor.gpuLoad), (if (Thor.gpuMhz > 0) "${Thor.gpuMhz}MHZ" else "") + if (Thor.gpuTemp > 0) " %.0f°".format(Thor.gpuTemp) else "", Thor.gpuLoad / 100f, Modifier.weight(1f))
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.u)) {
                Stat(3, "%.1fW".format(Thor.watts), if (Thor.charging) "IN" else "DRAW", (Thor.watts / 20f).coerceIn(0f, 1f), Modifier.weight(1f))
                Stat(4, "%.1fG".format(Thor.ramUsed), "OF %.0fG".format(Thor.ramTotal), if (Thor.ramTotal > 0) Thor.ramUsed / Thor.ramTotal else 0f, Modifier.weight(1f))
            }
        }
    }

    /** SCREENS page: screen modes along the top, brightness on the left, volume on the right. */
    @Composable
    private fun Screens(list: List<Item>, modifier: Modifier) {
        val pal = LocalPal.current
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.u)) {
            Panel(Modifier.fillMaxWidth(), fill = pal.surf, cut = 12f, stroke = 2f, shadow = 4f) {
                Row(Modifier.fillMaxWidth().padding(8.u), horizontalArrangement = Arrangement.spacedBy(8.u)) {
                    for (i in 0..2) ModeButton(list[i], i, idx == i, Modifier.weight(1f)) { idx = i; use(list[i], 0) }
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.u)) {
                SliderGroup("BRIGHTNESS", list, 3..6, Modifier.weight(1f).fillMaxHeight())
                SliderGroup("VOLUME", list, 7..9, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }

    /** A screen-mode button: a little two-screen picture over its name; filled when it's the mode you're in. */
    @Composable
    private fun ModeButton(it: Item, kind: Int, sel: Boolean, modifier: Modifier, onTap: () -> Unit) {
        val pal = LocalPal.current
        val off = it.needsHelper && !Thor.helper
        val on = it.on?.invoke() == true
        val fill = if (on) pal.acc else pal.soft
        val fg = pal.on(fill)
        Panel(modifier.height(70.u).tap("kmmode$kind") { onTap() }.graphicsLayer { alpha = if (off) 0.45f else 1f },
            fill = fill, cut = 9f, stroke = if (sel) 3.4f else 1.6f, shadow = if (sel) 4f else 2f, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.u)) {
                        val sh = androidx.compose.foundation.shape.RoundedCornerShape(3.u)
                        for (top in listOf(true, false)) {
                            val lit = kind == 0 || (kind == 1 && top)
                            Box(Modifier.width(28.u).height(13.u).clip(sh).background(if (lit) fg else Color.Transparent)
                                .border(1.8f.u, fg.copy(alpha = if (lit || kind == 2) 1f else 0.35f), sh))
                        }
                    }
                    if (kind == 2) Tx("⇅", 13f, fg, head = false)
                }
                Spacer(Modifier.height(6.u))
                Tx(it.label.replace('\n', ' '), 9f, fg, head = true, spacing = 0.6f, maxLines = 1)
            }
        }
    }

    /** A panel of sliders (BRIGHTNESS or VOLUME). */
    @Composable
    private fun SliderGroup(title: String, list: List<Item>, range: IntRange, modifier: Modifier) {
        val pal = LocalPal.current
        Panel(modifier, fill = pal.surf, cut = 12f, stroke = 2f, shadow = 4f) {
            Column(Modifier.fillMaxSize().padding(horizontal = 10.u, vertical = 8.u)) {
                Tx(title, 8f, pal.ink2, spacing = 1.6f)
                Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.SpaceEvenly) {
                    for (i in range) SliderRow(list[i], i, idx == i)
                }
            }
        }
    }

    /** One slider: name on the left, a thick bar you can tap or drag (or move with left / right). It follows the finger exactly. */
    @Composable
    private fun SliderRow(item: Item, i: Int, sel: Boolean) {
        val pal = LocalPal.current
        val off = item.needsHelper && !Thor.helper
        val cur by rememberUpdatedState(item)
        // where the finger is while dragging (drawn straight away, whatever the Thor is still catching up on)
        var live by remember { mutableStateOf<Float?>(null) }
        var sent by remember { mutableIntStateOf(-1) }
        fun allowed(): Boolean {
            idx = i
            if (cur.needsHelper && !Thor.helper) { AppState.error("NEEDS THE THOR'S BUILT-IN HELPER"); return false }
            return true
        }
        fun drag(f: Float) {
            val x = f.coerceIn(0f, 1f)
            live = x
            val q = (x * 200).roundToInt()
            if (q != sent) { sent = q; cur.set?.invoke(x, false) }
        }
        fun release(f: Float) {
            val x = f.coerceIn(0f, 1f)
            val s = cur.set
            if (s == null) use(cur, 0) else { s(x, true); Sfx.play(Sfx.S.TOGGLE); Haptics.tick() }
            live = null; sent = -1
        }
        val lvl = live ?: item.level?.invoke()?.coerceIn(0f, 1f)
        Row(Modifier.fillMaxWidth().graphicsLayer { alpha = if (off) 0.45f else 1f }, verticalAlignment = Alignment.CenterVertically) {
            Tx(item.label, 9f, if (sel) pal.acc else pal.ink, head = true, maxLines = 2,
                align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(54.u))
            Spacer(Modifier.width(6.u))
            Box(Modifier.weight(1f).height(26.u).clip(Pill).background(pal.soft)
                .then(if (sel) Modifier.border(2.2f.u, pal.ink, Pill) else Modifier)
                .pointerInput(i) { detectTapGestures { o -> if (allowed()) release(o.x / size.width) } }
                .pointerInput(i) {
                    var ok = false
                    detectHorizontalDragGestures(
                        onDragStart = { o -> ok = allowed(); if (ok) drag(o.x / size.width) },
                        onDragEnd = { if (ok) live?.let { release(it) } },
                        onDragCancel = { if (ok) live?.let { release(it) } },
                    ) { ch, _ -> ch.consume(); if (ok) drag(ch.position.x / size.width) }
                }) {
                if (lvl != null) Box(Modifier.fillMaxWidth(lvl).fillMaxHeight().background(item.tint?.invoke() ?: pal.acc))
                val shown = live?.let { if (cur.set != null) "${(it * 100).roundToInt()}%" else null } ?: item.value()
                Tx(shown, 9f, if (lvl != null && lvl > 0.25f) pal.on(pal.acc) else pal.ink, head = true,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.u))
            }
        }
    }

    @Composable
    private fun Stat(i: Int, big: String, small: String, level: Float, modifier: Modifier, alert: Color? = null) {
        val pal = LocalPal.current
        val sel = statSel == i || detail == i
        Panel(modifier.fillMaxHeight().tap("kmstat$i") { statSel = i; detail = if (detail == i) -1 else i; Sfx.play(Sfx.S.SELECT) },
            fill = pal.surf, cut = 10f, stroke = if (sel) 3.4f else 2f, shadow = if (sel) 5f else 4f) {
            Column(Modifier.padding(horizontal = 7.u, vertical = 8.u)) {
                Tx(statNames[i], 9f, pal.ink2, spacing = 1.2f)
                Spacer(Modifier.weight(1f))
                Tx(big, 30f, alert ?: pal.ink, head = true, maxLines = 1)
                Tx(small, 10f, pal.ink2, spacing = 0.6f, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Box(Modifier.fillMaxWidth().height(5.u).clip(Pill).background(pal.soft)) {
                    Box(Modifier.fillMaxWidth(level.coerceIn(0f, 1f)).fillMaxHeight().background(alert ?: pal.acc))
                }
            }
        }
    }

    /** The opened card's button: ClusterTune profile on BATTERY and CPU, free up RAM on RAM. False if it has none. */
    private fun detailAction(i: Int, d: Int): Boolean = when (i) {
        0, 1 -> { if (d > 0) { Pulse.nextTier(); Sfx.play(Sfx.S.TOGGLE) }; true }
        4 -> { if (d > 0) { Thor.cleanMemory(); Sfx.play(Sfx.S.TOGGLE) }; true }
        else -> false
    }

    /** An opened monitor card: big reading, a graph of the last few minutes, and the details behind it. */
    @Composable
    private fun Detail(i: Int, modifier: Modifier) {
        val pal = LocalPal.current
        clock // re-read every refresh
        fun f1(x: Float) = "%.1f".format(x)
        val card: Triple<String, Color?, List<Pair<String, String>>> = when (i) {
            0 -> Triple("${Thor.battery}%", null, listOf(
                "STATUS" to (if (Thor.charging) "CHARGING" else "ON BATTERY"),
                "SOURCE" to Thor.plugged,
                "TEMP" to "${f1(Thor.batTemp)}°C",
                "VOLTAGE" to "${"%.2f".format(Thor.volts)} V",
                "CURRENT" to "${Thor.milliamps} mA",
                "HEALTH" to Thor.batHealth,
                "FULL IN" to (if (Thor.toFullMin > 0) "${Thor.toFullMin / 60}H ${Thor.toFullMin % 60}M" else "--"),
            ))
            1 -> Triple(if (Thor.cpuTemp > 0) "${f1(Thor.cpuTemp)}°C" else "--", if (Thor.cpuTemp >= 70f) HOT else null, buildList {
                add("MODE" to Thor.perfNames[Thor.perf])
                add("FAN" to Thor.fanNames.getOrElse(Thor.fanModes.indexOf(Thor.fan)) { "SMART" } + if (Thor.fan == 6) " ${Thor.fanPct}%" else "")
                Thor.coreMhz.forEachIndexed { c, m -> add("CORE $c" to "$m MHZ") }
            })
            2 -> Triple("${Thor.gpuLoad.toInt()}%", null, listOf(
                "CLOCK" to (if (Thor.gpuMhz > 0) "${Thor.gpuMhz} MHZ" else "--"),
                "MAX CLOCK" to (if (Thor.gpuMaxMhz > 0) "${Thor.gpuMaxMhz} MHZ" else "--"),
                "TEMP" to (if (Thor.gpuTemp > 0) "${f1(Thor.gpuTemp)}°C" else "--"),
                "MODE" to Thor.perfNames[Thor.perf],
            ))
            3 -> Triple("${f1(Thor.watts)} W", null, listOf(
                "DIRECTION" to (if (Thor.charging) "CHARGING IN" else "DRAWING"),
                "VOLTAGE" to "${"%.2f".format(Thor.volts)} V",
                "CURRENT" to "${Thor.milliamps} mA",
                "POWER SEPARATION" to (if (Thor.direct) "ON" else "OFF"),
                "MODE" to Thor.perfNames[Thor.perf],
            ))
            else -> Triple("${f1(Thor.ramUsed)} GB", if (Thor.lowMem) HOT else null, listOf(
                "USED" to "${f1(Thor.ramUsed)} GB",
                "FREE" to "${f1(Thor.ramAvail)} GB",
                "TOTAL" to "${f1(Thor.ramTotal)} GB",
                "IN USE" to (if (Thor.ramTotal > 0) "${(Thor.ramUsed / Thor.ramTotal * 100).toInt()}%" else "--"),
                "LOW MEMORY" to (if (Thor.lowMem) "YES" else "NO"),
            ))
        }
        val (big, alert, facts) = card
        Panel(modifier, fill = pal.surf, cut = 12f, stroke = 2.4f, shadow = 5f) {
            Column(Modifier.fillMaxSize().padding(14.u)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tx(statNames[i], 15f, pal.ink2, spacing = 1.6f, modifier = Modifier.weight(1f))
                    Tx(big, 44f, alert ?: pal.ink, head = true)
                }
                Spacer(Modifier.height(8.u))
                Graph(hist[i].toList(), alert ?: pal.acc, Modifier.fillMaxWidth().height(56.u))
                Tx("LAST ${hist[i].size * 2 / 60}:${"%02d".format(hist[i].size * 2 % 60)}", 9f, pal.ink2, spacing = 1f)
                Spacer(Modifier.height(8.u))
                // the card's own button
                val action = when (i) {
                    0, 1 -> if (Pulse.installed) "PULSE · NEXT POWER TIER" else "PULSE ISN'T INSTALLED"
                    4 -> "FREE UP RAM"
                    else -> null
                }
                if (action != null) {
                    Panel(Modifier.fillMaxWidth().height(44.u).tap("kmact$i") { detailAction(i, 1) }, fill = pal.acc, cut = 9f, stroke = 2.2f, shadow = 4f) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 12.u), verticalAlignment = Alignment.CenterVertically) {
                            KeyBadge("A", 18f)
                            Spacer(Modifier.width(10.u))
                            Tx(action, 15f, pal.on(pal.acc), head = true, maxLines = 1, modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(8.u))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    facts.chunked(2).forEach { line ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.u), horizontalArrangement = Arrangement.spacedBy(16.u)) {
                            line.forEach { (k, v) ->
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    Tx(k, 11f, pal.ink2, spacing = 1f, modifier = Modifier.weight(1f))
                                    Tx(v, 18f, head = true)
                                }
                            }
                            if (line.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Graph(v: List<Float>, color: Color, modifier: Modifier) {
        val pal = LocalPal.current
        androidx.compose.foundation.Canvas(modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(6.u)).background(pal.soft.copy(alpha = 0.5f))) {
            if (v.size < 2) return@Canvas
            val lo = v.min(); val hi = v.max().let { if (it - lo < 1f) lo + 1f else it }
            val step = size.width / (HIST - 1)
            val x0 = size.width - step * (v.size - 1)
            val p = androidx.compose.ui.graphics.Path()
            v.forEachIndexed { k, x ->
                val px = x0 + step * k
                val py = size.height - (x - lo) / (hi - lo) * size.height * 0.85f - size.height * 0.075f
                if (k == 0) p.moveTo(px, py) else p.lineTo(px, py)
            }
            drawPath(p, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5f * density))
        }
    }

    @Composable
    private fun RowView(it: Item, sel: Boolean, onTap: () -> Unit) {
        val pal = LocalPal.current
        val off = it.needsHelper && !Thor.helper
        val fill = if (sel) pal.acc else pal.surf
        val fg = pal.on(fill)
        val value = it.value()
        // a row of small choices: TOP / BOTTOM / BOTH
        if (it.options != null) {
            val chosen = it.selected?.invoke() ?: 0
            Panel(Modifier.fillMaxWidth().height(38.u).tap("km:" + it.label) { onTap() }, fill = fill, cut = 8f, stroke = if (sel) 2.4f else 1.6f, shadow = if (sel) 4f else 2f) {
                Row(Modifier.fillMaxSize().padding(horizontal = 12.u), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.u)) {
                    Tx(it.label, 12f, fg, head = true, modifier = Modifier.weight(1f))
                    it.options.forEachIndexed { k, o ->
                        val pick = k == chosen
                        val chipFill = if (pick) (if (sel) pal.surf else pal.acc) else (if (sel) pal.acc else pal.soft)
                        Panel(Modifier.height(24.u).tap("km:${it.label}:$k") { it.change?.invoke(k - chosen) }, fill = chipFill, cut = 5f,
                            stroke = if (pick) 2f else 1.2f, shadow = if (pick) 2f else 0f, contentAlignment = Alignment.Center) {
                            Tx(o, 9f, pal.on(chipFill), head = true, spacing = 0.8f, modifier = Modifier.padding(horizontal = 10.u))
                        }
                    }
                }
            }
            return
        }
        // long read-outs (like AYN SIGNAL) get their own line under the name instead of being cut off
        if (value.length > 30) {
            Panel(Modifier.fillMaxWidth().tap("km:" + it.label) { onTap() }, fill = fill, cut = 8f, stroke = if (sel) 2.4f else 1.6f, shadow = if (sel) 4f else 2f) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.u, vertical = 8.u)) {
                    Tx(it.label, 12f, fg, head = true)
                    Tx(value, 9f, fg, spacing = 0.6f, maxLines = 4)
                }
            }
            return
        }
        Panel(Modifier.fillMaxWidth().height(38.u).tap("km:" + it.label) { onTap() }.graphicsLayer { alpha = if (off) 0.45f else 1f },
            fill = fill, cut = 8f, stroke = if (sel) 2.4f else 1.6f, shadow = if (sel) 4f else 2f) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.u), verticalAlignment = Alignment.CenterVertically) {
                it.on?.let { on -> Box(Modifier.size(9.u).clip(Pill).background(if (on()) (if (sel) pal.surf else pal.acc) else pal.soft)); Spacer(Modifier.width(8.u)) }
                Tx(it.label, 12f, fg, head = true, modifier = Modifier.weight(1f))
                if (it.level != null) {
                    Box(Modifier.width(90.u).height(8.u).clip(Pill).background(if (sel) pal.surf else pal.soft)) {
                        Box(Modifier.fillMaxWidth(it.level.invoke().coerceIn(0f, 1f)).fillMaxHeight().background(it.tint?.invoke() ?: if (sel) pal.ink else pal.acc))
                    }
                    Spacer(Modifier.width(10.u))
                }
                if (it.change != null && sel) { Arrow(true, 8f, fg); Spacer(Modifier.width(6.u)) }
                Tx(value, 11f, it.tint?.invoke() ?: fg, spacing = 0.8f)
                if (it.change != null && sel) { Spacer(Modifier.width(6.u)); Arrow(false, 8f, fg) }
            }
        }
    }

    /** Tall chamfer button: status dot centred at the top, name centred at the bottom; filled when on. */
    @Composable
    private fun QuickButton(it: Item, sel: Boolean, onTap: () -> Unit) {
        val pal = LocalPal.current
        val off = it.needsHelper && !Thor.helper
        val on = it.on?.invoke() == true
        val fill = if (on) pal.acc else pal.surf
        val fg = pal.on(fill)
        Panel(Modifier.fillMaxWidth().height(96.u).tap("kmb:" + it.label) { onTap() }.graphicsLayer { alpha = if (off) 0.45f else 1f },
            fill = fill, cut = 10f, stroke = if (sel) 3.6f else 2f, shadow = if (sel) 5f else 4f) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.u).size(14.u).clip(Pill)
                .background(if (on) pal.surf else pal.soft))
            Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 6.u, vertical = 10.u), horizontalAlignment = Alignment.CenterHorizontally) {
                Tx(it.label, 10f, fg, head = true, maxLines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
                val v = it.value()
                if (v.isNotEmpty()) Tx(v, 7.5f, fg, spacing = 0.6f, align = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}
