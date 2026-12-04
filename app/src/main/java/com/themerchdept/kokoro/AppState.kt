package com.themerchdept.kokoro

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

enum class Act { UP, DOWN, LEFT, RIGHT, A, B, X, Y, L1, R1, L2, R2, START, SELECT }

sealed class Page(val key: String) {
    data object Home : Page("home")
    data class Games(val col: String) : Page("games:$col")
    data object Apps : Page("apps")
    data object Search : Page("search")
    data object Config : Page("config")
    data object Emus : Page("emus")
    data object Stats : Page("stats")
    data object Tunes : Page("tunes")
    data class Folder(val id: String) : Page("folder:$id")
}

object AppState {
    val scope = MainScope()

    // ---- lifecycle ----
    var booted by mutableStateOf(false)
    var bootStarted = false
    /** The game running right now (shown on the bottom screen while you play). */
    var nowPlaying by mutableStateOf<Game?>(null)
    var nowPlayingSince = 0L

    fun startBoot() {
        if (bootStarted) return
        bootStarted = true
        scope.launch {
            if (!Store.settings.bootAnim) { booted = true; return@launch }
            delay(150)
            Sfx.play(Sfx.S.BOOT)
            delay(1725) // 1.5x the old boot, it looks nice
            booted = true
        }
    }
    var hasStorage by mutableStateOf(true)
    var secondScreen by mutableStateOf(false)
    var primaryDisplay: Int = 0
    var secondaryDisplay: Int? = null
    var activityRef: WeakReference<MainActivity>? = null

    // ---- look ----
    var palette by mutableStateOf(Palettes.all[0])

    // ---- navigation ----
    val stack = mutableStateListOf<Page>(Page.Home)
    val page: Page get() = stack.last()
    private val cursors = mutableStateMapOf<String, Int>()

    // ---- overlays ----
    var quick by mutableStateOf(false)
    var quickIdx by mutableIntStateOf(0)
    var menuGame by mutableStateOf<Game?>(null)
    var menuIdx by mutableIntStateOf(0)
    var appMenu by mutableStateOf<AppEntry?>(null)
    var appMenuIdx by mutableIntStateOf(0)
    /** -1 = dock not focused, otherwise the selected dock slot. */
    var dockFocus by mutableIntStateOf(-1)
    var launching by mutableStateOf<String?>(null)
    /** Direction of the last page turn (+1 forward, -1 back) for the slide animation. */
    var pageDir = 1
    /** Last game the showcase was on (for diagnostics). */
    var lastGame: Game? = null
    /** Which loading screen is showing, the game's system code, and a counter that restarts animations. */
    var loaderKind by mutableIntStateOf(0)
    var launchSys by mutableStateOf("")
    var launchSerial by mutableIntStateOf(0)
    var launchNumber by mutableIntStateOf(0)
    private var lastLoader = -1
    var toastText by mutableStateOf<String?>(null)
    private var toastJob: Job? = null
    var pendingBadge by mutableStateOf<Badge?>(null)
    var lastSession by mutableStateOf<Pair<String, Long>?>(null)

    // ---- status bar ----
    var clock by mutableStateOf("--:--")
    var battery by mutableIntStateOf(-1)
    var charging by mutableStateOf(false)

    // ---- search ----
    var query by mutableStateOf("")
    var searchZone by mutableIntStateOf(0)

    fun cursor(key: String): Int = cursors[key] ?: 0
    fun setCursor(key: String, v: Int) { cursors[key] = v }

    fun push(p: Page) {
        stack.add(p)
        Sfx.play(Sfx.S.SELECT)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        Sfx.play(Sfx.S.BACK)
        return true
    }

    /** Home button: drop everything and land on the first page of the home grid. */
    fun goHome() {
        if (Sorter.active) Sorter.end()
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        quick = false
        menuGame = null
        appMenu = null
        dockFocus = -1
        pendingBadge = null
        ArtBrowser.dismiss()
        Notifs.dismissCenter()
        if (FileArt.isOpen) FileArt.close()
        if (FolderPicker.isOpen) FolderPicker.close()
        if (TileMenu.isOpen) TileMenu.close()
        pageDir = -1
        setCursor("home", 0)
    }

    fun toast(msg: String) {
        toastText = msg
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(2800)
            toastText = null
        }
    }

    fun error(msg: String) {
        Sfx.play(Sfx.S.ERROR)
        toast(msg)
    }

    /**
     * Shared cursor movement. Grid when [cols] > 1, list when 1. L1/R1 jump by [pageSize].
     * Returns true when [a] is a movement action (so B/A etc. fall through).
     */
    fun move(key: String, count: Int, cols: Int, a: Act, pageSize: Int = 0): Boolean {
        val nav = a == Act.UP || a == Act.DOWN || (cols > 1 && (a == Act.LEFT || a == Act.RIGHT)) ||
            (pageSize > 0 && (a == Act.L1 || a == Act.R1))
        if (!nav) return false
        if (count <= 0) return true
        val i = cursor(key).coerceIn(0, count - 1)
        val lastRow = (count - 1) / cols
        val n = when (a) {
            // Grids with pages: running off the end of a row turns the page (same row on the next/prev page).
            Act.LEFT -> when {
                i % cols > 0 -> i - 1
                pageSize > 0 && i / pageSize > 0 -> {
                    val row = (i % pageSize) / cols
                    ((i / pageSize - 1) * pageSize + row * cols + cols - 1).coerceAtMost(count - 1)
                }
                else -> i
            }
            Act.RIGHT -> when {
                i % cols < cols - 1 && i + 1 < count -> i + 1
                pageSize > 0 && (i / pageSize + 1) * pageSize < count -> {
                    val row = (i % pageSize) / cols
                    ((i / pageSize + 1) * pageSize + row * cols).coerceAtMost(count - 1)
                }
                else -> i
            }
            Act.UP -> if (i - cols >= 0) i - cols else i
            Act.DOWN -> when {
                i + cols < count -> i + cols
                i / cols < lastRow -> count - 1
                else -> i
            }
            Act.L1 -> (i - pageSize).coerceAtLeast(0)
            Act.R1 -> (i + pageSize).coerceAtMost(count - 1)
            else -> i
        }
        if (n != i) {
            if (pageSize > 0 && n / pageSize != i / pageSize) pageDir = if (n > i) 1 else -1
            setCursor(key, n)
            Sfx.play(Sfx.S.NAV)
            Haptics.tick()
        } else if (cursor(key) != i) {
            setCursor(key, i)
        }
        return true
    }

    fun swapScreens() {
        Store.update { it.copy(swap = !it.swap) }
        Sfx.play(Sfx.S.TOGGLE)
        toast(if (Store.settings.swap) "SCREENS SWAPPED" else "SCREENS RESTORED")
    }

    fun gameDisplayId(): Int? = when (Store.settings.gameDisplay) {
        0 -> primaryDisplay
        1 -> secondaryDisplay ?: primaryDisplay
        else -> null
    }

    fun launchGame(game: Game) {
        if (launching != null) return
        // always use the library's current copy, so a rename shows in the loader and Now Playing
        val g = Library.index.byId[game.id] ?: game
        Haptics.click()
        if (!Store.settings.lowRam) Jingle.onLaunch(g)
        val fixed = Store.settings.loader
        loaderKind = if (fixed in Loaders.names.indices) fixed else {
            var k: Int
            do { k = Loaders.names.indices.random() } while (k == lastLoader && Loaders.names.size > 1)
            k
        }
        lastLoader = loaderKind
        launchSys = Systems.byId(g.system)?.code ?: ""
        launchNumber = (g.id.hashCode() and 0x7fffffff) % 900 + 100
        launchSerial++
        launching = g.title
        Sfx.play(Sfx.S.LAUNCH)
        if (!Store.settings.musicInGames) Music.pause()
        scope.launch {
            delay(Loaders.durationMs)
            val ctx = activityRef?.get() ?: App.instance
            val err = Emulators.launch(ctx, g, gameDisplayId())
            if (err == null) {
                Store.startSession(g)
                nowPlaying = g
                nowPlayingSince = System.currentTimeMillis()
                Perf.onGameStart()
            } else error(err)
            delay(250)
            launching = null
        }
    }

    fun launchApp(app: AppEntry) {
        // apps you treat as games launch like games: loading screen, play time, Now Playing
        if (app.id in Store.gameApps) { launchGame(AppGames.gameFor(app)); return }
        val ctx = activityRef?.get() ?: App.instance
        Sfx.play(Sfx.S.SELECT)
        AppsRepo.launch(ctx, app, null)?.let { error(it) }
    }

    /** Closes KOKORO's process and opens it fresh. */
    fun restart() {
        val ctx = activityRef?.get() ?: App.instance
        Sfx.play(Sfx.S.SELECT)
        runCatching { KokoManager.hide() }
        val home = android.content.ComponentName(ctx, MainActivity::class.java)
        scope.launch {
            delay(250)
            runCatching { ctx.startActivity(android.content.Intent.makeRestartActivityTask(home)) }
            Runtime.getRuntime().exit(0)
        }
    }

    fun openSystemSettings() {
        val ctx = activityRef?.get() ?: App.instance
        runCatching {
            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { error("COULDN'T OPEN SETTINGS") }
    }

    fun rescan() {
        val ctx = activityRef?.get() ?: App.instance
        Art.clear()
        toast("SCANNING ROMS...")
        scope.launch {
            Library.scan(ctx)
            val err = Library.lastError
            toast(err ?: "FOUND ${Library.index.games.size} GAMES ON ${Library.index.systems.size} SYSTEMS")
            if (err == null) { delay(1800); Scraper.autoScrape() }
        }
    }

    /** Android's file manager, choosing a folder; hands back a normal path like /storage/emulated/0/Music. */
    fun pickFolder(onPicked: (String) -> Unit) {
        activityRef?.get()?.pickFolder(onPicked) ?: error("OPEN KOKORO FIRST")
    }

    fun pickFile(mimes: Array<String>, onPicked: (android.net.Uri) -> Unit) {
        activityRef?.get()?.pickFile(mimes, onPicked) ?: error("OPEN KOKORO FIRST")
    }

    /** KOKORO's own text entry: a small themed bar on the showcase, KOKOBOARD on the menu screen. */
    class TextPrompt(val title: String, initial: String, val onDone: (String) -> Unit) {
        var text by mutableStateOf(initial)
    }
    var textPrompt by mutableStateOf<TextPrompt?>(null)
    private var lastStart = 0L
    private var lastSelect = 0L
    private var lastHome = 0L

    /** Home button: once = KOKORO's first page, twice quickly = KOKOMANAGER. */
    fun homePressed() {
        val now = android.os.SystemClock.uptimeMillis()
        val gap = now - lastHome
        if (gap < 90) return // both screens heard the same press
        if (gap < 450) { lastHome = 0; KokoManager.show(); return }
        lastHome = now
        goHome()
    }

    fun prompt(title: String, initial: String = "", onDone: (String) -> Unit) {
        quick = false
        textPrompt = TextPrompt(title, initial, onDone)
        Sfx.play(Sfx.S.SELECT)
    }

    fun promptDone() {
        val p = textPrompt ?: return
        textPrompt = null
        p.onDone(p.text)
    }

    fun promptCancel() { textPrompt = null; Sfx.play(Sfx.S.BACK) }

    /** Copies a picked file as-is into [dest] (GIFs keep their animation). */
    fun importRaw(uri: android.net.Uri, dest: java.io.File, then: (Boolean) -> Unit) {
        val ctx = activityRef?.get() ?: App.instance
        scope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    dest.parentFile?.mkdirs()
                    dest.parentFile?.listFiles()?.filter { it.nameWithoutExtension.equals(dest.nameWithoutExtension, true) }?.forEach { it.delete() }
                    ctx.contentResolver.openInputStream(uri)!!.use { i -> dest.outputStream().use { i.copyTo(it) } }
                    true
                }.getOrDefault(false)
            }
            Art.clear()
            then(ok)
        }
    }

    fun pickGif(g: Game) {
        pickFile(arrayOf("image/gif", "image/webp", "image/*")) { uri ->
            val ctx = activityRef?.get() ?: App.instance
            val mime = ctx.contentResolver.getType(uri) ?: ""
            val ext = when { "webp" in mime -> "webp"; "png" in mime -> "png"; else -> "gif" }
            importRaw(uri, java.io.File(java.io.File(g.sysDir, "media/gifs"), g.base + "." + ext)) { ok ->
                if (ok) { Sfx.play(Sfx.S.FAVE); toast("GIF SAVED") } else error("COULDN'T SAVE THAT FILE")
            }
        }
    }

    /** Full-panel art for a home tile (folder, system, collection). Kept in Kokoro/tiles so it survives reinstalls. */
    fun pickTileArt(key: String, hideIcon: Boolean = false) {
        pickFile(arrayOf("image/*")) { uri ->
            val ctx = activityRef?.get() ?: App.instance
            val mime = ctx.contentResolver.getType(uri) ?: ""
            val ext = when { "gif" in mime -> "gif"; "webp" in mime -> "webp"; "png" in mime -> "png"; else -> "jpg" }
            val safe = key.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val dest = java.io.File(java.io.File(Backup.dir(), "tiles"), "$safe.$ext")
            importRaw(uri, dest) { ok ->
                if (ok) { Folders.setStyle(key) { it.copy(art = dest.absolutePath, showIcon = if (hideIcon) false else it.showIcon) }; Sfx.play(Sfx.S.FAVE); toast(if (hideIcon) "FULL IMAGE SET" else "TILE ART SET") }
                else error("COULDN'T SAVE THAT IMAGE")
            }
        }
    }

    /** Uses the app's own icon (or your custom one), at full size, as its full tile image. */
    fun iconAsFullImage(app: AppEntry) {
        val key = "app:" + app.id
        scope.launch {
            val dest = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val ctx = App.instance
                    val custom = Store.appIcons[app.id]?.let { android.graphics.BitmapFactory.decodeFile(it) }
                    val bmp = custom ?: run {
                        val d = ctx.packageManager.getActivityIcon(android.content.ComponentName(app.pkg, app.activity))
                        val out = android.graphics.Bitmap.createBitmap(512, 512, android.graphics.Bitmap.Config.ARGB_8888)
                        d.setBounds(0, 0, 512, 512); d.draw(android.graphics.Canvas(out)); out
                    }
                    val safe = key.replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val f = java.io.File(java.io.File(Backup.dir(), "tiles"), "${safe}_icon.png")
                    f.parentFile?.mkdirs()
                    f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    f
                }.getOrNull()
            }
            if (dest == null) { error("COULDN'T GET THAT ICON"); return@launch }
            Art.clear()
            Folders.setStyle(key) { it.copy(art = dest.absolutePath, artOn = true, showIcon = false) }
            Sfx.play(Sfx.S.FAVE); toast("ICON SET AS FULL IMAGE")
        }
    }

    fun pickIcon(app: AppEntry) {
        activityRef?.get()?.pickIcon(app) ?: error("OPEN KOKORO FIRST")
    }

    fun pickArt(g: Game, kind: Art.Kind) {
        activityRef?.get()?.pickArt(g, kind) ?: error("OPEN KOKORO FIRST")
    }

    fun requestStorage() {
        activityRef?.get()?.requestStorage()
    }

    /** Every button press lands here, from either screen. */
    fun act(a: Act) {
        if (!booted || launching != null) return
        pendingBadge?.let {
            if (a == Act.A || a == Act.B) {
                pendingBadge = null
                Sfx.play(Sfx.S.SELECT)
            }
            return
        }
        textPrompt?.let { p ->
            when {
                a == Act.B && p.text.isEmpty() -> promptCancel()
                a == Act.B -> p.text = p.text.dropLast(1)
                a == Act.START -> promptDone()
                else -> KB.localAct(a)
            }
            return
        }
        // double-tap START: straight to KOKORO's settings from anywhere
        if (a == Act.START) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastStart < 380) {
                lastStart = 0
                quick = false; menuGame = null; appMenu = null; dockFocus = -1
                if (TileMenu.isOpen) TileMenu.close()
                if (FolderPicker.isOpen) FolderPicker.close()
                ArtBrowser.dismiss(); Notifs.dismissCenter()
                if (page != Page.Config) push(Page.Config)
                Sfx.play(Sfx.S.SELECT)
                return
            }
            lastStart = now
        }
        // double-tap SELECT: the Thor's Android settings
        if (a == Act.SELECT) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastSelect < 380) {
                lastSelect = 0
                Sfx.play(Sfx.S.SELECT)
                Shortcuts.systemSettings()
                return
            }
            lastSelect = now
        }
        if (ArtBrowser.isOpen) { ArtBrowser.onAct(a); return }
        if (FileArt.isOpen) { FileArt.onAct(a); return }
        if (Notifs.open) { Notifs.onAct(a); return }
        if (FolderPicker.isOpen) { FolderPicker.onAct(a); return }
        if (TileMenu.isOpen) { TileMenu.onAct(a); return }
        if (Sorter.active) { Sorter.onAct(a); return }
        if (menuGame != null) { GameMenu.onAct(a); return }
        if (appMenu != null) { AppMenu.onAct(a); return }
        if (quick) { QuickMenu.onAct(a); return }
        if (dockFocus >= 0) { Dock.onAct(a); return }
        if (page == Page.Config && (a == Act.L2 || a == Act.R2)) { ConfigPage.onAct(a); return }
        if (a == Act.R2) { Dock.focus(); return }
        if (a == Act.L2) {
            when (val p = page) {
                Page.Home -> HomePage.startSort()
                Page.Apps -> AppsPage.startSort()
                is Page.Folder -> FolderPage.startSort(p)
                is Page.Games -> GamesPage.startSort(p)
                else -> error("NOTHING TO SORT HERE")
            }
            return
        }
        if (a == Act.START) {
            quick = true
            quickIdx = 0
            Sfx.play(Sfx.S.SELECT)
            return
        }
        val handled = when (val p = page) {
            Page.Home -> HomePage.onAct(a)
            is Page.Games -> GamesPage.onAct(p, a)
            Page.Apps -> AppsPage.onAct(a)
            Page.Search -> SearchPage.onAct(a)
            Page.Config -> ConfigPage.onAct(a)
            Page.Emus -> EmusPage.onAct(a)
            Page.Stats -> StatsPage.onAct(a)
            Page.Tunes -> TunesPage.onAct(a)
            is Page.Folder -> FolderPage.onAct(p, a)
        }
        if (!handled) {
            when (a) {
                Act.B -> back()
                Act.SELECT -> swapScreens()
                else -> {}
            }
        }
    }
}

fun fmtDuration(secs: Long): String {
    val h = secs / 3600
    val m = (secs % 3600) / 60
    return when {
        h > 0 -> "${h}H ${m}M"
        m > 0 -> "${m} MIN"
        else -> "${secs}S"
    }
}

fun fmtAgo(ms: Long): String {
    if (ms <= 0) return "NEVER"
    val d = (System.currentTimeMillis() - ms) / 1000
    return when {
        d < 90 -> "JUST NOW"
        d < 3600 -> "${d / 60} MIN AGO"
        d < 86400 -> "${d / 3600}H AGO"
        d < 86400 * 30 -> "${d / 86400} DAYS AGO"
        else -> "${d / (86400 * 30)} MONTHS AGO"
    }
}
