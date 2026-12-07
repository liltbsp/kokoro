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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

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
    )

    private fun cycle(list: List<Int>, cur: Int, d: Int): Int {
        val i = list.indexOf(cur).let { if (it < 0) 0 else it }
        return list[(i + d).mod(list.size)]
    }

    private val tabs = listOf("POWER", "SCREEN", "QUICK", "APPS")

    /** Rows first (things you adjust), then the tall quick buttons (on/off and one-press actions). */
    private fun items(t: Int): List<Item> = when (t) {
        0 -> buildList {
            add(Item("PERFORMANCE", { Thor.perfNames[Thor.perf] }, change = { d -> Thor.changePerf((Thor.perf + d).mod(3)) }, press = { Thor.changePerf((Thor.perf + 1) % 3) }))
            add(Item("FAN", { Thor.fanNames.getOrElse(Thor.fanModes.indexOf(Thor.fan)) { "SMART" } },
                change = { d -> Thor.changeFan(cycle(Thor.fanModes, Thor.fan, d)) }, press = { Thor.changeFan(cycle(Thor.fanModes, Thor.fan, 1)) }))
            add(Item("FAN SPEED", { if (Thor.fan == 6) "${Thor.fanPct}%" else "${Thor.fanPct}% · SETS CUSTOM" },
                change = { d -> Thor.changeFanPct(Thor.fanPct + d * 5) }, level = { (Thor.fanPct - 35) / 65f }))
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
        1 -> listOf(
            Item("BRIGHTNESS", { "${Thor.brightness * 100 / 255}%" }, change = { d -> Thor.changeBrightness(Thor.brightness + d * 13) }, level = { Thor.brightness / 255f }),
            Item("VOLUME", { "${Thor.volume} / ${Thor.volumeMax}" }, change = { d -> Thor.changeVolume(Thor.volume + d) }, level = { Thor.volume / Thor.volumeMax.coerceAtLeast(1).toFloat() }, needsHelper = false),
            if (Bifrost.installed) Item("STICK LIGHTS", {
                Bifrost.status.takeIf { it.isNotEmpty() && Bifrost.presets.isEmpty() } ?: Bifrost.active.ifEmpty { "BIFROST DECIDES" }.uppercase()
            }, change = { d -> Bifrost.step(d) }, press = { Bifrost.step(1) }, needsHelper = false)
            else Item("STICK LIGHTS", { if (Thor.led == 0) "OFF" else "${Thor.led}%" }, change = { d -> Thor.changeLed(Thor.led + d * 10) }, press = { Thor.changeLed(if (Thor.led > 0) 0 else 60) }, level = { Thor.led / 100f }),
            Item("CONTROLLER", { Thor.padNames.getOrElse(Thor.padModes.indexOf(Thor.pad)) { "XBOX" } },
                change = { d -> Thor.changePad(cycle(Thor.padModes, Thor.pad, d)) }, press = { Thor.changePad(cycle(Thor.padModes, Thor.pad, 1)) }),
            Item("BOTTOM\nSCREEN OFF", { "" }, press = { Thor.changeBottomOff(true) }, on = { Thor.bottomOff }, button = true),
        )
        2 -> listOf(
            Item("AYN BUTTON", { if (Store.settings.kokoManager) "KOKOMANAGER" else "AYN MENU" }, change = { Thor.setManager(!Store.settings.kokoManager) }, press = { Thor.setManager(!Store.settings.kokoManager) }, needsHelper = false),
            Item("WI-FI", { "" }, press = { Thor.toggleWifi() }, on = { Thor.wifi }, button = true),
            Item("BLUETOOTH", { "" }, press = { Thor.toggleBluetooth() }, on = { Thor.bluetooth }, button = true),
            Item("AIRPLANE", { "" }, press = { Thor.toggleAirplane() }, on = { Thor.airplane }, button = true),
            Item("DO NOT\nDISTURB", { "" }, press = { Thor.toggleDnd() }, on = { Thor.dnd }, button = true),
            Item("SHOT\nTOP", { "" }, press = { Thor.screenshot(0) }, button = true),
            Item("SHOT\nBOTTOM", { "" }, press = { Thor.screenshot(1) }, button = true),
            Item("SHOT\nBOTH", { "" }, press = { Thor.screenshot(2) }, button = true),
        )
        else -> listOf(
            Item("CLUSTERTUNE", { ClusterTune.status.ifEmpty { (ClusterTune.current ?: "◀ ▶ PROFILE").uppercase() } },
                change = { d -> ClusterTune.step(d) }, press = { ClusterTune.step(1) }, needsHelper = false),
            Item("PROTON\nVPN", { if (ProtonVpn.connected) "CONNECTED" else "NOT CONNECTED" }, press = { ProtonVpn.press() }, needsHelper = false, on = { ProtonVpn.connected }, button = true),
            Item("BLIP OPENS", { if (Store.settings.blipBackground) "BEHIND KOKOMANAGER" else "ON ITS OWN" },
                change = { Store.update { it.copy(blipBackground = !it.blipBackground) } },
                press = { Store.update { it.copy(blipBackground = !it.blipBackground) } }, needsHelper = false),
            Item("BLIP", { if (Store.settings.blipBackground) "STAYS OPEN" else "" }, press = {
                if (Store.settings.blipBackground) { Shortcuts.open("net.blip.android", "BLIP"); AppState.toast("BLIP OPENED IN BACKGROUND") }
                else { hide(); Shortcuts.open("net.blip.android", "BLIP") }
            }, needsHelper = false, button = true),
            Item("BIFROST", { "" }, press = { hide(); Shortcuts.open(Bifrost.PKG, "BIFROST") }, needsHelper = false, on = { Bifrost.active.isNotEmpty() }, button = true),
            Item("CLUSTER\nTUNE", { "" }, press = { hide(); ClusterTune.open() }, needsHelper = false, button = true),
            Item("SYSTEM\nSETTINGS", { "" }, press = { hide(); Shortcuts.systemSettings() }, needsHelper = false, button = true),
            Item("KOKORO\nSETTINGS", { "" }, press = { hide(); openKokoroSettings() }, needsHelper = false, button = true),
        )
    }

    private const val COLS = 4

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

    fun show() {
        if (open) return
        if (!Screens.canOverlay()) { Screens.requestOverlay(); return }
        val d = (if (Thor.bottomOff) null else Screens.bottom()) ?: Screens.top() ?: return
        runCatching {
            val c = Screens.windowContext(d)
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
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START; title = "KOKOMANAGER" }
            w.addView(frame, p)
            frame.requestFocus()
            view = frame; wm = w
            open = true
            idx = 0
            Sfx.play(Sfx.S.SELECT)
            AppState.scope.launch { Thor.refresh(); ClusterTune.refresh() }
            Bifrost.refresh(); ProtonVpn.refresh()
            if (Store.settings.kokoManager) Thor.takeOver(true)
        }.onFailure { hide() }
    }

    fun hide() {
        view?.let { v -> runCatching { wm?.removeView(v) } }
        if (open) Sfx.play(Sfx.S.BACK)
        view = null; wm = null; open = false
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

    private fun flip(d: Int) {
        tab = (tab + d).mod(tabs.size)
        idx = 0
        Sfx.play(Sfx.S.TOGGLE)
    }

    // ------------------------------------------------------------------ ui
    @Composable
    private fun Body() {
        val pal = LocalPal.current
        LaunchedEffect(Unit) {
            while (true) { clock = System.currentTimeMillis(); Thor.refresh(); ProtonVpn.refresh(); delay(2000) }
        }
        val enter by animateFloatAsState(if (open) 1f else 0f, tween(220), label = "kmIn")
        Box(Modifier.fillMaxSize().background(pal.field).graphicsLayer { alpha = enter; translationY = (1f - enter) * 40f }) {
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
                // stats
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.u)) {
                    Stat("BATTERY", "${Thor.battery}%", if (Thor.charging) "CHARGING" else "%.0f°C".format(Thor.batTemp), Thor.battery / 100f, Modifier.weight(1f))
                    Stat("CPU", if (Thor.cpuTemp > 0) "%.0f°".format(Thor.cpuTemp) else "--", "TEMP", (Thor.cpuTemp / 100f).coerceIn(0f, 1f), Modifier.weight(1f))
                    Stat("GPU", "%.0f%%".format(Thor.gpuLoad), (if (Thor.gpuMhz > 0) "${Thor.gpuMhz}MHZ" else "") + if (Thor.gpuTemp > 0) " %.0f°".format(Thor.gpuTemp) else "", Thor.gpuLoad / 100f, Modifier.weight(1f))
                    Stat("POWER", "%.1fW".format(Thor.watts), if (Thor.charging) "IN" else "DRAW", (Thor.watts / 20f).coerceIn(0f, 1f), Modifier.weight(1f))
                    Stat("RAM", "%.1fG".format(Thor.ramUsed), "OF %.0fG".format(Thor.ramTotal), if (Thor.ramTotal > 0) Thor.ramUsed / Thor.ramTotal else 0f, Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.u))
                // tabs
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.u)) {
                    KeyBadge("L", 14f)
                    tabs.forEachIndexed { i, t ->
                        Chip(t, if (i == tab) pal.acc else pal.surf, 11f, head = true, modifier = Modifier.tap("kmtab$i") { tab = i; idx = 0; Sfx.play(Sfx.S.TOGGLE) })
                    }
                    KeyBadge("R", 14f)
                }
                Spacer(Modifier.height(10.u))
                if (!Thor.helper) {
                    Panel(Modifier.fillMaxWidth(), fill = pal.soft, cut = 8f, stroke = 1.6f, shadow = 3f) {
                        Tx("THE THOR'S BUILT-IN HELPER ISN'T ANSWERING · HARDWARE CONTROLS ARE OFF", 9f, pal.on(pal.soft), maxLines = 2, spacing = 0.8f, modifier = Modifier.padding(8.u))
                    }
                    Spacer(Modifier.height(8.u))
                }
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
                // footer
                val msg = AppState.toastText
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (msg != null) Tx(msg, 10f, pal.ink, spacing = 1f, modifier = Modifier.weight(1f))
                    else Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                        Hint("A", "PRESS"); Hint("◀▶", "CHANGE"); Hint("B", "CLOSE")
                    }
                    Chip("CLOSE", pal.ink, 10f, modifier = Modifier.tap("kmclose") { hide() })
                }
            }
        }
    }

    @Composable
    private fun Stat(label: String, big: String, small: String, level: Float, modifier: Modifier) {
        val pal = LocalPal.current
        Panel(modifier.height(78.u), fill = pal.surf, cut = 10f, stroke = 2f, shadow = 4f) {
            Column(Modifier.padding(horizontal = 7.u, vertical = 8.u)) {
                Tx(label, 7.5f, pal.ink2, spacing = 1.2f)
                Tx(big, 16f, head = true)
                Tx(small, 7f, pal.ink2, spacing = 0.6f)
                Spacer(Modifier.weight(1f))
                Box(Modifier.fillMaxWidth().height(5.u).clip(Pill).background(pal.soft)) {
                    Box(Modifier.fillMaxWidth(level.coerceIn(0f, 1f)).fillMaxHeight().background(pal.acc))
                }
            }
        }
    }

    @Composable
    private fun RowView(it: Item, sel: Boolean, onTap: () -> Unit) {
        val pal = LocalPal.current
        val off = it.needsHelper && !Thor.helper
        val fill = if (sel) pal.acc else pal.surf
        val fg = pal.on(fill)
        Panel(Modifier.fillMaxWidth().height(38.u).tap("km:" + it.label) { onTap() }.graphicsLayer { alpha = if (off) 0.45f else 1f },
            fill = fill, cut = 8f, stroke = if (sel) 2.4f else 1.6f, shadow = if (sel) 4f else 2f) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.u), verticalAlignment = Alignment.CenterVertically) {
                it.on?.let { on -> Box(Modifier.size(9.u).clip(Pill).background(if (on()) (if (sel) pal.surf else pal.acc) else pal.soft)); Spacer(Modifier.width(8.u)) }
                Tx(it.label, 12f, fg, head = true, modifier = Modifier.weight(1f))
                if (it.level != null) {
                    Box(Modifier.width(90.u).height(8.u).clip(Pill).background(if (sel) pal.surf else pal.soft)) {
                        Box(Modifier.fillMaxWidth(it.level.invoke().coerceIn(0f, 1f)).fillMaxHeight().background(if (sel) pal.ink else pal.acc))
                    }
                    Spacer(Modifier.width(10.u))
                }
                if (it.change != null && sel) { Arrow(true, 8f, fg); Spacer(Modifier.width(6.u)) }
                Tx(it.value(), 11f, fg, spacing = 0.8f)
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
