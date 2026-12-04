package com.themerchdept.kokoro

import android.inputmethodservice.InputMethodService
import android.provider.Settings
import android.text.InputType
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ======================================================================
// KOKOBOARD — KOKORO's system-wide keyboard
// ======================================================================

/** The Android keyboard service. The keys themselves are drawn in an overlay on the bottom screen. */
class KokoBoardIME : InputMethodService() {
    private val owner = ServiceOwner()

    override fun onCreate() {
        super.onCreate()
        KB.ime = this
        KB.watchClipboard()
    }

    override fun onDestroy() {
        KB.close()
        if (KB.ime === this) KB.ime = null
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode() = false
    override fun onUpdateExtractingVisibility(ei: EditorInfo) { setExtractViewShown(false) }

    override fun onCreateInputView(): View {
        val v = ComposeView(this)
        owner.attach(v)
        window.window?.decorView?.let { owner.attach(it) }
        // never Android's full-screen "extract" text page
        setExtractViewShown(false)
        v.setContent {
            // Normally empty: the board lives on the bottom screen. Inline only when it can't (one screen / no permission).
            if (KB.inline) CompositionLocalProvider(LocalPal provides AppState.palette) {
                Box(Modifier.fillMaxWidth().height(290.dp).background(AppState.palette.field)) { KB.Board() }
            }
        }
        return v
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        KB.start(info, restarting)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        KB.close()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        KB.close()
        super.onWindowHidden()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        KB.onKey(keyCode, event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        KB.onKeyUp(keyCode) || super.onKeyUp(keyCode, event)

    fun hide() = requestHideSelf(0)
}

object KB {
    var ime: KokoBoardIME? = null

    /** When set, the board types into KOKORO itself (e.g. the Search page) instead of another app. */
    interface Sink { fun type(s: String); fun del(); fun clear(); fun enter(); val enterLabel: String get() = "RESULTS" }
    var local by mutableStateOf<Sink?>(null)
    /** True while Android has the keyboard open for some app's text box (that always wins over [local]). */
    private var imeOn by mutableStateOf(false)
    private val sinkNow: Sink? get() = if (imeOn) null else local

    enum class Mode { ABC, SYM, SYM2, PAD, CLIP }
    enum class Spot { TOP, BOTTOM }

    var mode by mutableStateOf(Mode.ABC)
    /** 0 lower, 1 shift (one letter), 2 caps lock. */
    var shift by mutableIntStateOf(0)
    var spot by mutableStateOf(Spot.BOTTOM)
    /** Keyboard rendered inside the IME window (single screen / no overlay permission). */
    var inline by mutableStateOf(false)
    /** Opened from KOKORO's quick menu without a text box: trackpad only. */
    var padOnly by mutableStateOf(false)
    var actionLabel by mutableStateOf("ENTER")
    private var action = EditorInfo.IME_ACTION_NONE
    private var multiline = false

    /** Controller focus inside the key grid. */
    var fr by mutableIntStateOf(1)
    var fc by mutableIntStateOf(0)
    var focusShown by mutableStateOf(false)

    private val panel = Overlay(touchable = true)
    val open get() = panel.showing || inline

    // ------------------------------------------------------------ lifecycle
    fun start(info: EditorInfo, restarting: Boolean) {
        imeOn = true
        padOnly = false
        if (!restarting) { spot = Spot.BOTTOM; mode = Mode.ABC; focusShown = false }
        val a = info.imeOptions and EditorInfo.IME_MASK_ACTION
        multiline = (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val noEnter = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        action = if (multiline || noEnter) EditorInfo.IME_ACTION_NONE else a
        actionLabel = when (action) {
            EditorInfo.IME_ACTION_GO -> "GO"; EditorInfo.IME_ACTION_SEARCH -> "SEARCH"; EditorInfo.IME_ACTION_SEND -> "SEND"
            EditorInfo.IME_ACTION_NEXT -> "NEXT"; EditorInfo.IME_ACTION_DONE -> "DONE"; else -> "ENTER"
        }
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) mode = Mode.SYM
        autoShift()
        place()
    }

    /** Puts the board on the chosen screen (bottom first, always). */
    private fun place() {
        val d: Display? = if (spot == Spot.BOTTOM) Screens.bottom() ?: Screens.top() else Screens.top()
        if (d == null || !Screens.canOverlay() || Screens.bottom() == null) {
            panel.hide(); inline = true; syncPointer(); return
        }
        inline = false
        val h = Screens.windowContext(d).getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds.height()
        panel.show(d, (h * 0.58f).toInt()) { BoardWindow() }
        syncPointer()
    }

    private fun syncPointer() {
        if (mode != Mode.PAD) { Pointer.hide(); return }
        // the cursor goes on the other screen from the keys
        val other = if (panel.displayId == Display.DEFAULT_DISPLAY || inline) Screens.bottom() ?: Screens.top() else Screens.top()
        if (inline || Screens.bottom() == null) Screens.top()?.let { Pointer.showOn(it) } else other?.let { Pointer.showOn(it) }
    }

    fun close() {
        imeOn = false
        holdJob?.cancel()
        panel.hide()
        Pointer.hide()
        inline = false
        padOnly = false
    }

    fun toggleSpot() {
        spot = if (spot == Spot.BOTTOM) Spot.TOP else Spot.BOTTOM
        panel.hide()
        place()
        Haptics.click()
    }

    fun switchMode(m: Mode) {
        mode = m
        fr = 1; fc = 0
        syncPointer()
        Haptics.tick()
    }

    /** KOKORO's quick menu: trackpad without a text box. */
    fun openTrackpad() {
        if (!Screens.canOverlay()) { Screens.requestOverlay(); return }
        val d = Screens.bottom() ?: Screens.top() ?: return
        padOnly = true
        mode = Mode.PAD
        val h = Screens.windowContext(d).getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds.height()
        panel.hide()
        panel.show(d, (h * 0.58f).toInt()) { BoardWindow() }
        syncPointer()
    }

    /** Controller shortcut: the board is up → send it to the other screen; trackpad up → close; otherwise open the trackpad. */
    fun shortcut() {
        when {
            open && !padOnly -> toggleSpot()
            padOnly -> close()
            else -> openTrackpad()
        }
        Haptics.click()
    }

    fun hideBoard() {
        if (padOnly) close() else ime?.hide()
    }

    // ------------------------------------------------------------ typing
    private fun ic() = ime?.currentInputConnection

    private fun autoShift() {
        if (shift == 2 || sinkNow != null) return
        val before = ic()?.getTextBeforeCursor(2, 0)?.toString() ?: ""
        shift = if (before.isEmpty() || before.endsWith(". ") || before.endsWith("\n")) 1 else 0
    }

    fun type(s: String) {
        val out = if (shift > 0 && s.length == 1 && s[0].isLetter()) s.uppercase() else s
        sinkNow?.let { it.type(out); if (shift == 1) shift = 0; feedback(); return }
        ic()?.commitText(out, 1)
        if (shift == 1) shift = 0
        if (s == " ") autoShift()
        feedback()
    }

    fun backspace() {
        sinkNow?.let { it.del(); feedback(); return }
        val ic = ic() ?: return
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) ic.commitText("", 1) else ime?.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        feedback()
    }

    fun enter() {
        sinkNow?.let { it.enter(); return }
        val ic = ic() ?: return
        if (action != EditorInfo.IME_ACTION_NONE) ic.performEditorAction(action) else ime?.sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        feedback()
    }

    fun arrow(left: Boolean) {
        ime?.sendDownUpKeyEvents(if (left) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
        feedback()
    }

    fun shiftTap() {
        shift = when (shift) { 0 -> 1; 1 -> 2; else -> 0 }
        feedback()
    }

    private fun feedback() {
        Haptics.tick()
        if (Store.settings.sounds) Sfx.play(Sfx.S.NAV)
    }

    // ------------------------------------------------------------ layouts
    /** One key: [label] shown, [out] typed (or a special action), [w] relative width. */
    class K(val label: String, val out: String? = null, val w: Float = 1f, val kind: Int = 0, val act: (() -> Unit)? = null)

    private fun row(s: String) = s.map { K(it.toString(), it.toString()) }

    fun rows(): List<List<K>> {
        val sink = sinkNow
        val bottom = if (sink != null) listOf(
            K(if (mode == Mode.ABC) "?123" else "ABC", w = 1.5f, kind = 1) { switchMode(if (mode == Mode.ABC) Mode.SYM else Mode.ABC) },
            K("CLEAR", w = 1.5f, kind = 1) { sink.clear(); feedback() },
            K("-", "-"),
            K("SPACE", " ", w = 4.2f),
            K("'", "'"),
            K(sink.enterLabel, w = 2.1f, kind = 2) { enter() },
        ) else listOf(
            K(if (mode == Mode.ABC) "?123" else "ABC", w = 1.5f, kind = 1) { switchMode(if (mode == Mode.ABC) Mode.SYM else Mode.ABC) },
            K("◀", w = 1f, kind = 1) { arrow(true) },
            K(",", ","),
            K("SPACE", " ", w = 4.2f),
            K(".", "."),
            K("▶", w = 1f, kind = 1) { arrow(false) },
            K(actionLabel, w = 1.9f, kind = 2) { enter() },
        )
        return when (mode) {
            Mode.ABC -> listOf(
                row("1234567890"),
                row("qwertyuiop"),
                listOf(K("", w = 0.5f, kind = 9)) + row("asdfghjkl") + listOf(K("", w = 0.5f, kind = 9)),
                listOf(K(if (shift == 2) "CAPS" else "SHIFT", w = 1.5f, kind = if (shift > 0) 2 else 1) { shiftTap() }) + row("zxcvbnm") + listOf(K("DEL", w = 1.5f, kind = 1) { backspace() }),
                bottom,
            )
            Mode.SYM, Mode.PAD, Mode.CLIP -> listOf(
                row("1234567890"),
                row("@#$%&-+()/"),
                row("*\"':;!?_=~"),
                listOf(K("=\\<", w = 1.5f, kind = 1) { switchMode(Mode.SYM2) }) + row("<>[]{}|") + listOf(K("DEL", w = 1.5f, kind = 1) { backspace() }),
                bottom,
            )
            Mode.SYM2 -> listOf(
                row("1234567890"),
                row("`^\\•°©®™€£"),
                row("¥¢§¶×÷π√∞…"),
                listOf(K("?123", w = 1.5f, kind = 1) { switchMode(Mode.SYM) }) + row("¡¿«»“”♪") + listOf(K("DEL", w = 1.5f, kind = 1) { backspace() }),
                bottom,
            )
        }
    }

    fun press(k: K) {
        when {
            k.kind == 9 -> {}
            k.act != null -> k.act.invoke()
            k.out != null -> type(k.out)
        }
    }

    // ------------------------------------------------------------ controller
    /** Hardware buttons while the board is up: d-pad picks keys, A types, B deletes, X space, Y shift... */
    fun onKey(code: Int, e: KeyEvent): Boolean {
        if (!open || padOnly) return false
        val nin = Store.settings.nintendo
        val a = if (nin) KeyEvent.KEYCODE_BUTTON_B else KeyEvent.KEYCODE_BUTTON_A
        val b = if (nin) KeyEvent.KEYCODE_BUTTON_A else KeyEvent.KEYCODE_BUTTON_B
        val x = if (nin) KeyEvent.KEYCODE_BUTTON_Y else KeyEvent.KEYCODE_BUTTON_X
        val y = if (nin) KeyEvent.KEYCODE_BUTTON_X else KeyEvent.KEYCODE_BUTTON_Y
        // Holding B: one delete now, then after half a second keep deleting until it's let go.
        if (code == b) {
            if (e.repeatCount == 0) {
                backspace()
                holdJob?.cancel()
                holdJob = AppState.scope.launch {
                    delay(500)
                    while (true) { backspace(); delay(55) }
                }
            }
            return true
        }
        if (e.repeatCount > 0 && code !in setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) return true
        if (mode == Mode.CLIP) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT -> clipMove(-1)
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> clipMove(1)
                a -> clipActivate()
                KeyEvent.KEYCODE_BUTTON_L2 -> switchMode(nextMode())
                KeyEvent.KEYCODE_BUTTON_START -> enter()
                KeyEvent.KEYCODE_BUTTON_SELECT -> toggleSpot()
                else -> return false
            }
            return true
        }
        val r = rows()
        fun clampCol() { fc = fc.coerceIn(0, r[fr].lastIndex) }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> { focusShown = true; if (fr > 0) { fr--; clampCol() }; Haptics.tick() }
            KeyEvent.KEYCODE_DPAD_DOWN -> { focusShown = true; if (fr < r.lastIndex) { fr++; clampCol() }; Haptics.tick() }
            KeyEvent.KEYCODE_DPAD_LEFT -> { focusShown = true; fc = (fc - 1).mod(r[fr].size); Haptics.tick() }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { focusShown = true; fc = (fc + 1).mod(r[fr].size); Haptics.tick() }
            a -> { focusShown = true; clampCol(); press(r[fr][fc]) }
            x -> type(" ")
            y -> shiftTap()
            KeyEvent.KEYCODE_BUTTON_L1 -> arrow(true)
            KeyEvent.KEYCODE_BUTTON_R1 -> arrow(false)
            KeyEvent.KEYCODE_BUTTON_START -> enter()
            KeyEvent.KEYCODE_BUTTON_SELECT -> toggleSpot()
            KeyEvent.KEYCODE_BUTTON_L2 -> switchMode(nextMode())
            KeyEvent.KEYCODE_BUTTON_R2 -> switchMode(if (mode == Mode.PAD) Mode.ABC else Mode.PAD)
            else -> return false
        }
        return true
    }

    private var holdJob: kotlinx.coroutines.Job? = null

    fun onKeyUp(code: Int): Boolean {
        if (!open || padOnly) return false
        val b = if (Store.settings.nintendo) KeyEvent.KEYCODE_BUTTON_A else KeyEvent.KEYCODE_BUTTON_B
        if (code == b) { holdJob?.cancel(); holdJob = null; return true }
        return false
    }

    // ------------------------------------------------------------ clipboard
    /** Recent copies (newest first). Kept in memory only, never written to disk. */
    val clips = androidx.compose.runtime.mutableStateListOf<String>()
    var clipIdx by mutableIntStateOf(0)
    private var watching = false
    private val cm get() = App.instance.getSystemService(android.content.ClipboardManager::class.java)

    private fun nextMode(): Mode = when (mode) { Mode.ABC -> Mode.SYM; Mode.SYM, Mode.SYM2 -> Mode.CLIP; else -> Mode.ABC }

    /** As the active keyboard, Android lets KOKOBOARD see what gets copied. */
    fun watchClipboard() {
        if (watching) return
        watching = true
        runCatching { cm.addPrimaryClipChangedListener { grabClip() } }
        grabClip()
    }

    private fun grabClip() {
        val t = runCatching { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(App.instance)?.toString() }.getOrNull()
        if (t.isNullOrBlank()) return
        clips.remove(t)
        clips.add(0, t)
        while (clips.size > 15) clips.removeAt(clips.lastIndex)
    }

    private fun menu(id: Int) { ic()?.performContextMenuAction(id); feedback() }

    /** Buttons shown above the history: (label, action). Inside KOKORO only paste makes sense. */
    private fun clipActions(): List<Pair<String, () -> Unit>> =
        if (sinkNow != null) listOf("PASTE" to { pasteLatest() })
        else listOf(
            "SELECT ALL" to { menu(android.R.id.selectAll) },
            "COPY" to { menu(android.R.id.copy); AppState.scope.launch { delay(150); grabClip() }; Unit },
            "CUT" to { menu(android.R.id.cut); AppState.scope.launch { delay(150); grabClip() }; Unit },
            "PASTE" to { pasteLatest() },
        )

    private fun pasteLatest() {
        grabClip()
        val t = clips.firstOrNull() ?: run { AppState.toast("CLIPBOARD IS EMPTY"); return }
        pasteText(t)
    }

    fun pasteText(t: String) {
        val sink = sinkNow
        if (sink != null) t.forEach { sink.type(it.toString()) } else ic()?.commitText(t, 1)
        feedback()
    }

    private fun clipMove(d: Int) {
        val n = clipActions().size + clips.size
        clipIdx = (clipIdx + d).coerceIn(0, (n - 1).coerceAtLeast(0))
        focusShown = true
        Haptics.tick()
    }

    private fun clipActivate() {
        val acts = clipActions()
        if (clipIdx < acts.size) acts[clipIdx].second() else clips.getOrNull(clipIdx - acts.size)?.let { pasteText(it) }
    }

    @Composable
    private fun ClipPanel(modifier: Modifier) {
        val pal = LocalPal.current
        val acts = clipActions()
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.u)) {
            Row(Modifier.fillMaxWidth().height(40.u), horizontalArrangement = Arrangement.spacedBy(6.u)) {
                acts.forEachIndexed { i, (label, run) ->
                    val sel = focusShown && clipIdx == i
                    val fill = if (label == "PASTE") pal.acc else pal.soft
                    Box(Modifier.weight(1f).fillMaxHeight().flat(fill, pal.ink, SoftChamfer(8.u, 7.u), if (sel) 2.8.u else 1.6.u, 3.u).tap("clipact$label") { clipIdx = i; run() },
                        contentAlignment = Alignment.Center) { Tx(label, 11f, pal.on(fill), head = true) }
                }
                if (clips.isNotEmpty()) Box(Modifier.width(70.u).fillMaxHeight().flat(pal.surf, pal.ink, SoftChamfer(8.u, 7.u), 1.6.u, 3.u).tap("clipclear") { clips.clear(); clipIdx = 0 },
                    contentAlignment = Alignment.Center) { Tx("CLEAR", 10f, pal.ink2, head = true) }
            }
            if (clips.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Tx("COPY SOMETHING AND IT SHOWS UP HERE · TAP IT TO PASTE", 10f, pal.ink2, spacing = 1f)
                }
            } else {
                val start = ((clipIdx - acts.size) - 3).coerceIn(0, (clips.size - 4).coerceAtLeast(0))
                Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.u)) {
                    clips.withIndex().drop(start).take(4).forEach { (i, t) ->
                        val sel = focusShown && clipIdx == acts.size + i
                        val fill = if (sel) pal.acc else pal.surf
                        Box(Modifier.weight(1f).fillMaxWidth().flat(fill, pal.ink, Pill, if (sel) 2.4.u else 1.6.u, 2.u).tap("clip$i") { clipIdx = acts.size + i; pasteText(t) },
                            contentAlignment = Alignment.CenterStart) {
                            Tx(t.replace('\n', ' ').take(80), 11f, pal.on(fill), maxLines = 1, modifier = Modifier.padding(horizontal = 14.u))
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ embedded in KOKORO
    /** KOKOBOARD inside a KOKORO page, typing into [sink]. [focused] shows the controller cursor. */
    @Composable
    fun Embedded(sink: Sink, focused: Boolean, modifier: Modifier = Modifier) {
        androidx.compose.runtime.DisposableEffect(sink) {
            val prev = local
            local = sink
            if (mode == Mode.PAD) mode = Mode.ABC
            onDispose { if (local === sink) local = prev }
        }
        androidx.compose.runtime.SideEffect { focusShown = focused }
        Box(modifier) { if (local != null) Board() }
    }

    /** Controller navigation for the embedded board. Returns false when UP leaves the top row (caller decides). */
    fun localAct(a: Act): Boolean {
        if (mode == Mode.CLIP) {
            when (a) {
                Act.UP -> { if (clipIdx == 0) return false; clipMove(-1) }
                Act.DOWN, Act.RIGHT -> clipMove(1)
                Act.LEFT -> clipMove(-1)
                Act.A -> clipActivate()
                Act.L1 -> switchMode(nextMode())
                else -> return false
            }
            return true
        }
        val r = rows()
        fun clampCol() { fc = fc.coerceIn(0, r[fr].lastIndex) }
        fr = fr.coerceIn(0, r.lastIndex); clampCol()
        when (a) {
            Act.UP -> { if (fr == 0) return false; fr--; clampCol(); Sfx.play(Sfx.S.NAV) }
            Act.DOWN -> if (fr < r.lastIndex) { fr++; clampCol(); Sfx.play(Sfx.S.NAV) }
            Act.LEFT -> { fc = (fc - 1).mod(r[fr].size); Sfx.play(Sfx.S.NAV) }
            Act.RIGHT -> { fc = (fc + 1).mod(r[fr].size); Sfx.play(Sfx.S.NAV) }
            Act.A -> press(r[fr][fc])
            Act.X -> type(" ")
            Act.Y -> shiftTap()
            Act.L1 -> switchMode(nextMode())
            else -> return false
        }
        return true
    }

    // ------------------------------------------------------------ UI
    @Composable
    private fun BoardWindow() {
        val pal = LocalPal.current
        BoxWithConstraints(Modifier.fillMaxSize().background(pal.field)) {
            val unit = minOf(maxWidth / 600f, maxHeight / 300f)
            CompositionLocalProvider(LocalU provides unit) { Board() }
        }
    }

    @Composable
    fun Board() {
        val pal = LocalPal.current
        Column(Modifier.fillMaxSize().background(pal.field).padding(horizontal = 8.u, vertical = 6.u), verticalArrangement = Arrangement.spacedBy(6.u)) {
            // header: name, modes, screen toggle, hide
            Row(Modifier.fillMaxWidth().height(26.u), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.u)) {
                Glyph(G.HEART, pal.acc, Modifier.size(18.u))
                Tx("KOKOBOARD", 13f, head = true)
                Spacer(Modifier.width(4.u))
                if (!padOnly) {
                    ModeChip("ABC", mode == Mode.ABC) { switchMode(Mode.ABC) }
                    ModeChip("?123", mode == Mode.SYM || mode == Mode.SYM2) { switchMode(Mode.SYM) }
                    ModeChip("CLIPBOARD", mode == Mode.CLIP) { switchMode(if (mode == Mode.CLIP) Mode.ABC else Mode.CLIP) }
                }
                val embedded = sinkNow != null
                if (!embedded) ModeChip("TRACKPAD", mode == Mode.PAD) { if (!padOnly) switchMode(if (mode == Mode.PAD) Mode.ABC else Mode.PAD) }
                Spacer(Modifier.weight(1f))
                if (embedded) ModeChip(when (shift) { 2 -> "CAPS"; 1 -> "SHIFT"; else -> "abc" }, shift > 0) { shiftTap() }
                if (!embedded && !inline && Screens.bottom() != null) ModeChip(if (spot == Spot.BOTTOM) "TO TOP SCREEN" else "TO BOTTOM SCREEN", false) { toggleSpot() }
                if (!embedded) ModeChip("HIDE", false) { hideBoard() }
            }
            if (mode == Mode.PAD) {
                TrackpadPanel(Modifier.weight(1f))
            } else if (mode == Mode.CLIP) {
                ClipPanel(Modifier.weight(1f))
            } else {
                val r = rows()
                r.forEachIndexed { ri, keys ->
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.u)) {
                        keys.forEachIndexed { ci, k ->
                            Box(Modifier.weight(k.w).fillMaxHeight()) {
                                if (k.kind != 9) Key(k, focusShown && ri == fr && ci == fc)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ModeChip(label: String, on: Boolean, onTap: () -> Unit) {
        val pal = LocalPal.current
        Box(Modifier.tap("kb$label") { onTap() }) { Chip(label, if (on) pal.acc else pal.surf, 9f) }
    }

    @Composable
    private fun Key(k: K, focused: Boolean) {
        val pal = LocalPal.current
        var down by androidx.compose.runtime.remember { mutableStateOf(false) }
        val fill: Color = when (k.kind) { 2 -> pal.acc; 1 -> pal.soft; else -> pal.surf }
        val lift by animateFloatAsState(if (down) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 900f), label = "key")
        val repeat = k.label == "DEL" || k.label == "◀" || k.label == "▶"
        val label = if (k.out != null && k.out.length == 1 && k.out[0].isLetter() && shift > 0) k.label.uppercase() else k.label
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { translationY = lift * 3f * density; val s = 1f - 0.04f * lift; scaleX = s; scaleY = s }
                .flat(fill, pal.ink, SoftChamfer(7.u, 6.u), if (focused) 2.6.u else 1.6.u, if (down) 0.u else 3.u)
                .pointerInput(k.label, k.kind, mode) {
                    detectTapGestures(onPress = {
                        down = true
                        press(k)
                        coroutineScope {
                            val j = launch {
                                if (!repeat) return@launch
                                delay(500)
                                while (true) { press(k); delay(55) }
                            }
                            tryAwaitRelease()
                            j.cancel()
                        }
                        down = false
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            if (k.label == "◀" || k.label == "▶") Arrow(k.label == "◀", 12f, pal.on(fill))
            else Tx(label, if (label.length > 2) 10f else 16f, pal.on(fill), head = label.length > 2)
            if (focused) Box(Modifier.matchParentSize().padding(2.u).flat(Color.Transparent, pal.acc, SoftChamfer(6.u, 5.u), 2.4.u, 0.u))
        }
    }

    // ------------------------------------------------------------ setup state (for KOKORO's settings)
    fun enabled(): Boolean {
        val imm = App.instance.getSystemService(InputMethodManager::class.java)
        return imm.enabledInputMethodList.any { it.packageName == App.instance.packageName }
    }

    fun active(): Boolean =
        Settings.Secure.getString(App.instance.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(App.instance.packageName) == true

    fun setup() {
        val ctx = AppState.activityRef?.get() ?: App.instance
        when {
            !enabled() -> {
                runCatching { ctx.startActivity(android.content.Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                AppState.toast("TURN ON KOKOBOARD, THEN COME BACK")
            }
            !active() -> App.instance.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            !Screens.canOverlay() -> Screens.requestOverlay()
            !KokoPointerService.enabled() -> KokoPointerService.openSettings()
            else -> AppState.toast("KOKOBOARD IS READY")
        }
    }

    fun status(): String = when {
        !enabled() -> "OFF"
        !active() -> "PICK IT"
        !Screens.canOverlay() -> "NEEDS OVERLAY"
        else -> "ACTIVE"
    }
}
