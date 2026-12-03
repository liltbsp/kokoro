package com.themerchdept.kokoro

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Minimal lifecycle so Compose can live in service-owned windows (keyboard, trackpad, cursor). */
class ServiceOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val reg = LifecycleRegistry(this)
    private val ssc = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = reg
    override val savedStateRegistry: SavedStateRegistry get() = ssc.savedStateRegistry

    init {
        ssc.performAttach()
        ssc.performRestore(null)
        reg.currentState = Lifecycle.State.RESUMED
    }

    fun attach(v: android.view.View) {
        v.setViewTreeLifecycleOwner(this)
        v.setViewTreeSavedStateRegistryOwner(this)
    }
}

/** Which physical screen is which on a dual-screen handheld. */
object Screens {
    private val dm get() = App.instance.getSystemService(DisplayManager::class.java)

    fun top(): Display? = dm.getDisplay(Display.DEFAULT_DISPLAY)

    /** The second (bottom) screen, or null on single-screen devices. */
    fun bottom(): Display? = dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY && (it.flags and Display.FLAG_PRIVATE) == 0 }

    fun byId(id: Int): Display? = dm.getDisplay(id)

    fun canOverlay(): Boolean = Settings.canDrawOverlays(App.instance)

    fun windowContext(d: Display): Context =
        App.instance.createDisplayContext(d).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)

    fun requestOverlay() {
        val ctx = AppState.activityRef?.get() ?: App.instance
        runCatching {
            ctx.startActivity(
                android.content.Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + ctx.packageName))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { AppState.error("COULDN'T OPEN THAT SETTING") }
        AppState.toast("ALLOW KOKORO TO DISPLAY OVER OTHER APPS")
    }
}

/** A Compose window floating on a chosen display, above every app (needs "display over other apps"). */
class Overlay(private val touchable: Boolean = true) {
    private var view: ComposeView? = null
    private var wm: WindowManager? = null
    private val owner = ServiceOwner()
    var displayId: Int = -1
        private set
    val showing get() = view != null
    private var params: WindowManager.LayoutParams? = null

    /** Shows [content] on [d], [heightPx] tall along the bottom (or a small window at x/y when [floating]). */
    fun show(d: Display, heightPx: Int, floating: Boolean = false, content: @Composable () -> Unit): Boolean {
        if (!Screens.canOverlay()) return false
        if (view != null && displayId == d.displayId) return true
        hide()
        return runCatching {
            val ctx = Screens.windowContext(d)
            val w = ctx.getSystemService(WindowManager::class.java)
            val v = ComposeView(ctx)
            owner.attach(v)
            v.setContent { CompositionLocalProvider(LocalPal provides AppState.palette) { content() } }
            var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            val p = WindowManager.LayoutParams(
                if (floating) WindowManager.LayoutParams.WRAP_CONTENT else WindowManager.LayoutParams.MATCH_PARENT,
                if (floating) WindowManager.LayoutParams.WRAP_CONTENT else heightPx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = if (floating) Gravity.TOP or Gravity.START else Gravity.BOTTOM
                title = "KOKOBOARD"
            }
            w.addView(v, p)
            view = v; wm = w; params = p; displayId = d.displayId
            true
        }.getOrElse { hide(); false }
    }

    /** Moves a floating overlay (the cursor). */
    fun moveTo(x: Int, y: Int) {
        val p = params ?: return
        val v = view ?: return
        p.x = x; p.y = y
        runCatching { wm?.updateViewLayout(v, p) }
    }

    fun hide() {
        view?.let { v -> runCatching { wm?.removeView(v) } }
        view = null; wm = null; params = null; displayId = -1
    }
}
