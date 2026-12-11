package com.themerchdept.kokoro

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

// ======================================================================
// START: quick menu
// ======================================================================
object QuickMenu {
    private data class Item(val label: String, val glyph: G, val run: () -> Unit)

    // most-used first
    private val items = listOf(
        Item("HOME", G.STAR) { AppState.goHome(); Sfx.play(Sfx.S.BACK) },
        Item("SEARCH", G.SEARCH) { open(Page.Search) },
        Item("KOKOMANAGER", G.METER) { AppState.quick = false; Siblings.showManager() },
        Item("NOTIFICATIONS", G.BELL) { AppState.quick = false; Notifs.toggle() },
        Item("SETTINGS", G.GEAR) { open(Page.Config) },
        Item("APPS", G.GRID) { open(Page.Apps) },
        Item("MUSIC", G.NOTE) { open(Page.Tunes) },
        Item("SWAP SCREENS", G.PAD) { AppState.quick = false; AppState.swapScreens() },
        Item("NEW FOLDER", G.FOLDER) { AppState.quick = false; TileMenu.newFolder(false) },
        Item("NEW SMART FOLDER", G.SPARKLE) { AppState.quick = false; TileMenu.newFolder(true) },
        Item("STATS & BADGES", G.TROPHY) { open(Page.Stats) },
        Item("RESCAN LIBRARY", G.DISC) { AppState.quick = false; AppState.rescan() },
    )

    private fun open(p: Page) {
        AppState.quick = false
        if (AppState.page != p) AppState.push(p) else Sfx.play(Sfx.S.SELECT)
    }

    fun onAct(a: Act) {
        when (a) {
            Act.UP -> if (AppState.quickIdx > 0) { AppState.quickIdx--; Sfx.play(Sfx.S.NAV) }
            Act.DOWN -> if (AppState.quickIdx < items.lastIndex) { AppState.quickIdx++; Sfx.play(Sfx.S.NAV) }
            Act.A -> items[AppState.quickIdx].run()
            Act.B, Act.START -> { AppState.quick = false; Sfx.play(Sfx.S.BACK) }
            else -> {}
        }
    }

    @Composable
    fun View() {
        val pal = LocalPal.current
        Box(Modifier.fillMaxSize()) {
            Dim()
            Panel(Modifier.align(Alignment.Center).width(300.u), fill = pal.surf, cut = 16f, stroke = 2.4f, shadow = 7f) {
                Column(Modifier.padding(16.u), verticalArrangement = Arrangement.spacedBy(6.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip("QUICK MENU", pal.acc, 11f, head = true)
                        Spacer(Modifier.weight(1f))
                        SegMeter(5, 3, segW = 5f, segH = 12f, gap = 2f)
                    }
                    Spacer(Modifier.height(4.u))
                    val start = (AppState.quickIdx - 8).coerceIn(0, (items.size - 10).coerceAtLeast(0))
                    items.withIndex().drop(start).take(10).forEach { (i, item) ->
                        ListRow(i == AppState.quickIdx, Modifier.tap(i) { AppState.quickIdx = i; items[i].run() }, height = 34f) { fg ->
                            Glyph(item.glyph, if (i == AppState.quickIdx) pal.surf else pal.soft, Modifier.size(20.u), shadow = false)
                            Spacer(Modifier.width(10.u))
                            Tx(item.label, 13f, fg, spacing = 1f)
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// X on a game: options
// ======================================================================
object GameMenu {
    private const val ROWS = 11

    fun open(g: Game) {
        AppState.menuGame = g
        AppState.menuIdx = 0
        Sfx.play(Sfx.S.SELECT)
    }

    private fun cycleEmu(g: Game, dir: Int) {
        val sys = Systems.byId(g.system) ?: return
        if (sys.emus.size < 2) { Sfx.play(Sfx.S.ERROR); return }
        val cur = sys.emus.indexOf(Emulators.chosenFor(sys)).coerceAtLeast(0)
        val next = sys.emus[(cur + dir).mod(sys.emus.size)]
        Store.update { it.copy(emuFor = it.emuFor + (sys.id to next)) }
        Sfx.play(Sfx.S.TOGGLE)
    }

    fun onAct(a: Act) {
        val g = AppState.menuGame ?: return
        when (a) {
            Act.UP -> if (AppState.menuIdx > 0) { AppState.menuIdx--; Sfx.play(Sfx.S.NAV) }
            Act.DOWN -> if (AppState.menuIdx < ROWS - 1) { AppState.menuIdx++; Sfx.play(Sfx.S.NAV) }
            Act.LEFT -> if (AppState.menuIdx == 2 && g.system != AppGames.SYSTEM) cycleEmu(g, -1)
            Act.RIGHT -> if (AppState.menuIdx == 2 && g.system != AppGames.SYSTEM) cycleEmu(g, 1)
            Act.A -> when (AppState.menuIdx) {
                0 -> { AppState.menuGame = null; AppState.launchGame(g) }
                1 -> { Store.toggleFav(g.id); Sfx.play(Sfx.S.FAVE) }
                2 -> AppGames.appOf(g)?.let { AppState.menuGame = null; AppMenu.open(it) } ?: cycleEmu(g, 1)
                3 -> { AppState.menuGame = null; if (g.system == AppGames.SYSTEM && Store.iidbKey.isEmpty()) FileArt.open(g) else ArtBrowser.open(g) }
                4 -> { AppState.menuGame = null; FileArt.open(g) }
                5 -> { AppState.menuGame = null; FolderPicker.open("game:" + g.id) }
                6 -> {
                    val on = Store.togglePin("game:" + g.id)
                    Sfx.play(Sfx.S.FAVE)
                    AppState.toast(if (on) "ADDED TO HOME" else "REMOVED FROM HOME")
                }
                7 -> { AppState.menuGame = null; AppState.prompt("RENAME GAME", g.title) { n -> Store.setName("game:" + g.id, n); AppState.toast(if (n.isBlank()) "NAME RESET" else "RENAMED") } }
                8 -> { AppState.menuGame = null; Sfx.play(Sfx.S.SELECT); Scraper.scrapeOne(g) }
                9 -> { AppState.menuGame = null; Store.hide(g.id); Sfx.play(Sfx.S.BACK); AppState.toast("HIDDEN · UNHIDE IN SETTINGS") }
                else -> { AppState.menuGame = null; Sfx.play(Sfx.S.BACK) }
            }
            Act.B, Act.X -> { AppState.menuGame = null; Sfx.play(Sfx.S.BACK) }
            else -> {}
        }
    }

    @Composable
    fun View(g: Game) {
        val pal = LocalPal.current
        val sys = Systems.byId(g.system)
        val emu = sys?.let { Emulators.byId(Emulators.chosenFor(it)) }
        val installed = g.system == AppGames.SYSTEM || (emu?.let { Emulators.installedPackage(App.instance, it) != null } ?: false)
        Box(Modifier.fillMaxSize()) {
            Dim()
            Panel(Modifier.align(Alignment.Center).width(340.u), fill = pal.surf, cut = 16f, stroke = 2.4f, shadow = 7f) {
                Column(Modifier.padding(16.u), verticalArrangement = Arrangement.spacedBy(6.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip(sys?.code ?: "GAME", pal.acc, 11f, head = true)
                        Spacer(Modifier.width(8.u))
                        Tx(g.title.uppercase(), 12f, maxLines = 1, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(4.u))
                    val fav = Store.isFav(g.id)
                    val rows = listOf(
                        Triple(G.PAD, "PLAY", ""),
                        Triple(G.STAR, if (fav) "REMOVE FAVORITE" else "ADD TO FAVORITES", ""),
                        if (g.system == AppGames.SYSTEM) Triple(G.GEAR, "APP OPTIONS…", "")
                        else Triple(G.CART, "EMULATOR", (emu?.name ?: "NONE") + if (installed) "" else " · MISSING"),
                        Triple(G.STAR, "CHOOSE ART, VIDEO & JINGLE (IIDB)", ""),
                        Triple(G.FOLDER, if (g.system == AppGames.SYSTEM) "ART & IMAGES…" else "ART FROM FILES…", ""),
                        Triple(G.FOLDER, "FOLDERS…", ""),
                        Triple(G.GRID, if (Store.isPinned("game:" + g.id)) "REMOVE FROM HOME" else "ADD TO HOME", ""),
                        Triple(G.SEARCH, "RENAME", ""),
                        Triple(G.SEARCH, if (Scraper.supported(g)) "SCRAPE ART ONLINE" else "NO ONLINE ART FOR THIS SYSTEM", ""),
                        Triple(G.SPARKLE, "HIDE GAME", ""),
                        Triple(G.HEART, "CLOSE", ""),
                    )
                    rows.forEachIndexed { i, (gl, label, value) ->
                        val sel = i == AppState.menuIdx
                        ListRow(sel, Modifier.tap(i) { AppState.menuIdx = i; onAct(Act.A) }, height = 30f) { fg ->
                            Glyph(gl, if (sel) pal.surf else pal.soft, Modifier.size(20.u), shadow = false)
                            Spacer(Modifier.width(10.u))
                            Tx(label, 13f, fg, spacing = 1f)
                            Spacer(Modifier.weight(1f))
                            if (value.isNotEmpty()) {
                                Arrow(true, 8f, fg)
                                Spacer(Modifier.width(6.u))
                                Tx(value, 11f, fg)
                                Spacer(Modifier.width(6.u))
                                Arrow(false, 8f, fg)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// X on an app: options
// ======================================================================
object AppMenu {
    private const val ROWS = 10

    fun open(app: AppEntry) {
        AppState.appMenu = app
        AppState.appMenuIdx = 0
        Sfx.play(Sfx.S.SELECT)
    }

    private fun close() {
        AppState.appMenu = null
    }

    fun onAct(a: Act) {
        val app = AppState.appMenu ?: return
        when (a) {
            Act.UP -> if (AppState.appMenuIdx > 0) { AppState.appMenuIdx--; Sfx.play(Sfx.S.NAV) }
            Act.DOWN -> if (AppState.appMenuIdx < ROWS - 1) { AppState.appMenuIdx++; Sfx.play(Sfx.S.NAV) }
            Act.A -> when (AppState.appMenuIdx) {
                0 -> { close(); AppState.launchApp(app) }
                1 -> {
                    val on = Store.togglePin(app.id)
                    Sfx.play(Sfx.S.FAVE)
                    AppState.toast(if (on) "ADDED TO HOME" else "REMOVED FROM HOME")
                }
                2 -> {
                    val err = Store.toggleDock(app.id)
                    if (err != null) AppState.error(err)
                    else { Sfx.play(Sfx.S.FAVE); AppState.toast(if (Store.inDock(app.id)) "ADDED TO DOCK" else "REMOVED FROM DOCK") }
                }
                3 -> { close(); FolderPicker.open("app:" + app.id) }
                8 -> {
                    val on = Store.toggleGameApp(app.id)
                    Sfx.play(Sfx.S.FAVE)
                    AppState.toast(if (on) "NOW A GAME · FIND IT IN ANDROID GAMES" else "BACK TO BEING AN APP")
                }
                4 -> { close(); AppState.prompt("RENAME APP", app.displayName) { n -> Store.setName("app:" + app.id, n); AppState.toast(if (n.isBlank()) "NAME RESET" else "RENAMED") } }
                5 -> { close(); FileArt.openApp(app) }
                6 -> { close(); AppsRepo.openInfo(App.instance, app) }
                7 -> {
                    close()
                    Store.hide("app:" + app.id)
                    if (Store.isPinned(app.id)) Store.togglePin(app.id)
                    if (Store.inDock(app.id)) Store.toggleDock(app.id)
                    Sfx.play(Sfx.S.BACK)
                    AppState.toast("HIDDEN · UNHIDE IN SETTINGS")
                }
                else -> { close(); Sfx.play(Sfx.S.BACK) }
            }
            Act.B, Act.X -> { close(); Sfx.play(Sfx.S.BACK) }
            else -> {}
        }
    }

    @Composable
    fun View(app: AppEntry) {
        val pal = LocalPal.current
        Box(Modifier.fillMaxSize()) {
            Dim()
            Panel(Modifier.align(Alignment.Center).width(340.u), fill = pal.surf, cut = 16f, stroke = 2.4f, shadow = 7f) {
                Column(Modifier.padding(16.u), verticalArrangement = Arrangement.spacedBy(6.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppsRepo.icon(app)?.let { androidx.compose.foundation.Image(it, null, Modifier.size(30.u)) }
                        Spacer(Modifier.width(10.u))
                        Tx(app.displayName.uppercase(), 13f, head = true, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(4.u))
                    val rows = listOf(
                        G.PAD to "OPEN",
                        G.STAR to if (Store.isPinned(app.id)) "REMOVE FROM HOME" else "ADD TO HOME",
                        G.GRID to if (Store.inDock(app.id)) "REMOVE FROM DOCK" else "ADD TO DOCK",
                        G.FOLDER to "FOLDERS…",
                        G.SEARCH to "RENAME",
                        G.SPARKLE to if (app.id in Store.gameApps) "ART & IMAGES…" else "ICON & FULL IMAGE…",
                        G.GEAR to "APP INFO",
                        G.SPARKLE to "HIDE APP",
                        G.PAD to if (app.id in Store.gameApps) "TREAT AS AN APP" else "TREAT AS A GAME",
                        G.HEART to "CLOSE",
                    )
                    rows.forEachIndexed { i, (gl, label) ->
                        val sel = i == AppState.appMenuIdx
                        ListRow(sel, Modifier.tap(i) { AppState.appMenuIdx = i; onAct(Act.A) }, height = 30f) { fg ->
                            Glyph(gl, if (sel) pal.surf else pal.soft, Modifier.size(18.u), shadow = false)
                            Spacer(Modifier.width(10.u))
                            Tx(label, 12f, fg, spacing = 1f)
                        }
                    }
                }
            }
        }
    }
}
