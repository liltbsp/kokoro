package com.themerchdept.kokoro

import android.app.Application
import android.app.ActivityOptions
import android.app.Presentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Environment
import android.provider.Settings as AndroidSettings
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Store.init(this)
        Sfx.init(this)
        AppState.palette = Palettes.byId(Store.settings.palette)
        Library.loadCache(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}

fun hideBars(window: Window) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    WindowCompat.getInsetsController(window, window.decorView).apply {
        hide(WindowInsetsCompat.Type.systemBars())
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

class MainActivity : ComponentActivity() {
    private var presentation: CompanionPresentation? = null
    private var pendingArt: Pair<Game, Art.Kind>? = null
    private var pendingIcon: AppEntry? = null

    /** Android's file picker for "cover / screenshot from file" and custom app icons. */
    private val artPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pendingArt
        val app = pendingIcon
        pendingArt = null
        pendingIcon = null
        if (uri == null) return@registerForActivityResult
        if (app != null) {
            lifecycleScope.launch {
                val err = IconImport.fromUri(this@MainActivity, uri, app)
                if (err == null) { Sfx.play(Sfx.S.FAVE); AppState.toast("ICON UPDATED") } else AppState.error(err)
            }
            return@registerForActivityResult
        }
        if (target == null) return@registerForActivityResult
        lifecycleScope.launch {
            val err = ArtImport.fromUri(this@MainActivity, uri, target.first, target.second)
            if (err == null) {
                Art.clear()
                Sfx.play(Sfx.S.FAVE)
                AppState.toast(if (target.second == Art.Kind.COVER) "COVER SAVED" else "SCREENSHOT SAVED")
            } else AppState.error(err)
        }
    }

    fun pickIcon(app: AppEntry) {
        pendingIcon = app
        pendingArt = null
        try {
            artPicker.launch(arrayOf("image/*"))
        } catch (e: Exception) {
            pendingIcon = null
            AppState.error("NO FILE PICKER AVAILABLE")
        }
    }

    fun pickArt(game: Game, kind: Art.Kind) {
        pendingIcon = null
        pendingArt = game to kind
        try {
            artPicker.launch(arrayOf("image/*"))
        } catch (e: Exception) {
            pendingArt = null
            AppState.error("NO FILE PICKER AVAILABLE")
        }
    }
    private lateinit var dm: DisplayManager

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = syncSecondary(force = true)
        override fun onDisplayRemoved(displayId: Int) = syncSecondary(force = true)
        override fun onDisplayChanged(displayId: Int) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppState.activityRef = WeakReference(this)
        dm = getSystemService(DisplayManager::class.java)
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        hideBars(window)
        setContent { Root(isMainWindow = true) }

        AppState.startBoot()

        // Clock + battery for the status bar.
        lifecycleScope.launch {
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            while (true) {
                AppState.clock = fmt.format(Date())
                val b = ContextCompat.registerReceiver(this@MainActivity, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
                if (b != null) {
                    val lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    AppState.battery = if (lvl >= 0 && scale > 0) lvl * 100 / scale else -1
                    val st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    AppState.charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                }
                delay(15_000)
            }
        }

        lifecycleScope.launch { AppsRepo.load(this@MainActivity) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home button while already home: jump back to the top level.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) AppState.goHome()
    }

    override fun onStart() {
        super.onStart()
        dm.registerDisplayListener(displayListener, null)
    }

    override fun onStop() {
        dm.unregisterDisplayListener(displayListener)
        presentation?.dismiss()
        presentation = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        hideBars(window)
        AppState.nowPlaying = null
        // Take the bottom screen back every time KOKORO comes to the front.
        syncSecondary(force = false)
        val had = AppState.hasStorage
        AppState.hasStorage = Environment.isExternalStorageManager()
        if (AppState.hasStorage && Backup.tryRestore()) {
            Store.load()
            AppState.palette = Palettes.byId(Store.settings.palette)
            Art.clear()
            AppState.toast("WELCOME BACK · SETTINGS RESTORED")
        } else if (AppState.hasStorage) Backup.schedule()
        Store.endSession()?.let { (id, secs) ->
            AppState.lastSession = id to secs
            val title = Library.index.byId[id]?.title ?: "GAME"
            AppState.toast("WELCOME BACK · ${title.uppercase().take(24)} · ${fmtDuration(secs)}")
        }
        if (AppState.hasStorage && (!had || Library.index.games.isEmpty() || !AppState.booted)) {
            lifecycleScope.launch {
                Library.scan(this@MainActivity)
                Scraper.autoScrape()
                Music.scan()
                if (Store.settings.bgm && !Music.playing && Music.tracks.isNotEmpty()) {
                    Music.shuffle = true
                    Music.next()
                }
            }
        }
        if (Store.settings.bgm && Music.tracks.isNotEmpty() && !Music.playing && AppState.booted) Music.toggle()
    }

    override fun onPause() {
        super.onPause()
        if (Store.settings.bgm) Music.pause()
    }

    fun requestStorage() {
        try {
            startActivity(Intent(AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            runCatching { startActivity(Intent(AndroidSettings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        }
    }

    fun openHomeSettings() {
        runCatching { startActivity(Intent(AndroidSettings.ACTION_HOME_SETTINGS)) }
            .onFailure { AppState.error("HOME SETTINGS NOT AVAILABLE") }
    }

    private var lastSecondaryLaunch = 0L

    /**
     * Puts KOKORO on the second display. Preferred: a real activity there (SecondaryActivity), which is also
     * registered as the secondary-display home so the stock launcher can't take that screen.
     * Fallback: a Presentation window if Android refuses to start an activity on that display.
     */
    private fun syncSecondary(force: Boolean) {
        val myId = display?.displayId ?: Display.DEFAULT_DISPLAY
        AppState.primaryDisplay = myId
        val candidates = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).toList() + dm.displays.toList()
        val other = candidates.firstOrNull { it.displayId != myId && (it.flags and Display.FLAG_PRIVATE) == 0 }
        if (other == null) {
            presentation?.dismiss()
            presentation = null
            AppState.secondScreen = false
            AppState.secondaryDisplay = null
            return
        }
        AppState.secondaryDisplay = other.displayId
        AppState.secondScreen = true
        if (SecondaryActivity.resumed && !force) return
        val now = System.currentTimeMillis()
        if (now - lastSecondaryLaunch < 1500 && !force) return
        lastSecondaryLaunch = now
        try {
            val i = Intent(this, SecondaryActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(other.displayId).toBundle())
            presentation?.dismiss()
            presentation = null
        } catch (e: Exception) {
            showPresentation(other)
        }
    }

    private fun showPresentation(other: Display) {
        if (presentation?.display?.displayId == other.displayId && presentation?.isShowing == true) return
        presentation?.dismiss()
        val p = CompanionPresentation(this, other)
        try {
            p.show()
            presentation = p
        } catch (e: Exception) {
            presentation = null
            AppState.secondScreen = false
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        Input.onKey(event) || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean =
        Input.onMotion(ev) || super.dispatchGenericMotionEvent(ev)
}

/**
 * KOKORO on the second (bottom) display. Registered as SECONDARY_HOME, so when KOKORO is the
 * default home app, Android puts this here instead of the stock launcher.
 */
class SecondaryActivity : ComponentActivity() {
    companion object {
        @Volatile var resumed = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        hideBars(window)
        setContent { Root(isMainWindow = false) }
        AppState.startBoot()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        hideBars(window)
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_SECONDARY_HOME)) AppState.goHome()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        Input.onKey(event) || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean =
        Input.onMotion(ev) || super.dispatchGenericMotionEvent(ev)
}

/** Fallback second screen when an activity can't be started there. Shares all state; renders the other role. */
class CompanionPresentation(private val host: MainActivity, display: Display) : Presentation(host, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(host)
            setViewTreeSavedStateRegistryOwner(host)
            setContent { Root(isMainWindow = false) }
        }
        setContentView(view)
        window?.let {
            it.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            hideBars(it)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        Input.onKey(event) || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean =
        Input.onMotion(ev) || super.dispatchGenericMotionEvent(ev)
}
