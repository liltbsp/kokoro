package com.themerchdept.kokoro

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Swipe in from the right edge of either screen, over any app, to open KOKORO's notifications.
 * A thin invisible strip sits on each screen's right edge; the drawer opens in a window on that screen.
 */
object NotifEdge {
    /** 0 = only inside KOKORO, 1 = everywhere except while a game runs, 2 = everywhere. */
    val modeNames = listOf("KOKORO ONLY", "EVERYWHERE BUT GAMES", "EVERYWHERE")

    private class Win(val wm: WindowManager, val view: View)

    private val strips = HashMap<Int, Win>()
    private var panel: Win? = null
    var panelShowing by mutableStateOf(false)
        private set
    private val owner = ServiceOwner()

    private fun wanted(): Boolean = when (Store.settings.edgeNotifs) {
        2 -> true
        1 -> AppState.nowPlaying == null
        else -> false
    } && Screens.canOverlay() && Notifs.hasAccess()

    fun install() {
        AppState.scope.launch {
            delay(3000)
            snapshotFlow { Triple(Store.settings.edgeNotifs, AppState.nowPlaying == null, Thor.bottomOff) }
                .distinctUntilChanged()
                .collect { sync() }
        }
        AppState.scope.launch {
            snapshotFlow { Notifs.open }.distinctUntilChanged().collect { if (!it) hidePanel() }
        }
    }

    /** Adds or removes the edge strips to match the setting. */
    fun sync() {
        if (!wanted()) { strips.values.forEach { runCatching { it.wm.removeView(it.view) } }; strips.clear(); return }
        val displays = listOfNotNull(Screens.top(), if (Thor.bottomOff) null else Screens.bottom())
        val ids = displays.map { it.displayId }.toSet()
        strips.keys.filter { it !in ids }.forEach { id -> strips.remove(id)?.let { runCatching { it.wm.removeView(it.view) } } }
        displays.filter { it.displayId !in strips }.forEach { d -> addStrip(d) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addStrip(d: Display) {
        runCatching {
            val c = Screens.windowContext(d)
            val wm = c.getSystemService(WindowManager::class.java)
            val dp = c.resources.displayMetrics.density
            val v = View(c)
            var startX = 0f
            var fired = false
            v.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { startX = e.rawX; fired = false }
                    MotionEvent.ACTION_MOVE -> if (!fired && startX - e.rawX > 28 * dp) { fired = true; openOn(d) }
                }
                true
            }
            val p = WindowManager.LayoutParams(
                (12 * dp).toInt(), WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.END or Gravity.TOP; title = "KOKORO edge" }
            wm.addView(v, p)
            strips[d.displayId] = Win(wm, v)
        }
    }

    private class KeyFrame(c: Context) : FrameLayout(c) {
        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            val a = Input.map(e.keyCode) ?: return super.dispatchKeyEvent(e)
            if (e.action == KeyEvent.ACTION_DOWN) Notifs.onAct(a)
            return true
        }
    }

    /** Shows the drawer on [d], above whatever is running there. */
    fun openOn(d: Display) {
        if (panel != null) return
        Haptics.tick()
        runCatching {
            val c = Screens.windowContext(d)
            val wm = c.getSystemService(WindowManager::class.java)
            val frame = KeyFrame(c)
            val cv = ComposeView(c)
            owner.attach(cv); owner.attach(frame)
            cv.setContent { CompositionLocalProvider(LocalPal provides AppState.palette) { Scaled(600f) { Notifs.Center() } } }
            frame.addView(cv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            frame.isFocusable = true
            frame.isFocusableInTouchMode = true
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START; title = "KOKORO notifications" }
            wm.addView(frame, p)
            frame.requestFocus()
            panel = Win(wm, frame)
            panelShowing = true
            if (!Notifs.open) Notifs.toggle()
        }.onFailure { hidePanel() }
    }

    private fun hidePanel() {
        panel?.let { runCatching { it.wm.removeView(it.view) } }
        panel = null
        panelShowing = false
    }
}
