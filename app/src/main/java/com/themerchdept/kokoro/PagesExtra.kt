package com.themerchdept.kokoro

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

// ======================================================================
// APPS
// ======================================================================
object AppsPage {
    private val COLS get() = GridSize.cols
    private val PER get() = GridSize.per

    fun startSort() {
        val apps = AppsRepo.ordered()
        Sorter.start("apps", "apps", apps.map { it.id }, COLS, AppState.cursor("apps").coerceIn(0, (apps.size - 1).coerceAtLeast(0)))
    }

    fun onAct(a: Act): Boolean {
        val apps = AppsRepo.ordered()
        if (AppState.move("apps", apps.size, COLS, a, PER)) return true
        val app = apps.getOrNull(AppState.cursor("apps")) ?: return false
        return when (a) {
            Act.A -> { AppState.launchApp(app); true }
            Act.X -> { if (app.id in Store.gameApps) GameMenu.open(AppGames.gameFor(app)) else AppMenu.open(app); true }
            else -> false
        }
    }

    @Composable
    fun Grid() {
        val pal = LocalPal.current
        val apps = AppsRepo.ordered()
        if (apps.isEmpty()) { Notice(G.GRID, "LOADING APPS", "Reading installed apps..."); return }
        val idx = AppState.cursor("apps").coerceIn(0, apps.lastIndex)
        val page = idx / PER
        Column(Modifier.fillMaxSize()) {
            PageSlide(page, Modifier.weight(1f)) { pg ->
              Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.u)) {
                for (r in 0 until GridSize.rows) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (GridSize.per > 12) 9.u else 12.u)) {
                    for (c in 0 until COLS) {
                        val i = pg * PER + r * COLS + c
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            apps.getOrNull(i)?.let { app ->
                                val sel = i == idx
                                Box(Modifier.fillMaxSize().sortable(i, Sorter.isHeld("apps", i), start = { AppState.setCursor("apps", i); startSort() }) {
                                    if (AppState.cursor("apps") == i) AppState.launchApp(app) else { AppState.setCursor("apps", i); Sfx.play(Sfx.S.NAV) }
                                }) {
                                    if (app.id in Store.gameApps) {
                                        val g = AppGames.gameFor(app)
                                        ArtTile("app:" + app.id, sel, rememberArt(g, Art.Kind.ICON) ?: rememberArt(g, Art.Kind.COVER), g.title)
                                        return@Box
                                    }
                                    ShapedTile("app:" + app.id, sel, if (sel) pal.acc else pal.surf, cut = 12f, stroke = 1.8f, shadow = 3f) { round ->
                                        with(Notifs) { Dot(app.pkg) }
                                        val st = Folders.style("app:" + app.id)
                                        if (TileArtInset("app:" + app.id, st, 12f)) {
                                            // full image: no little icon, just the name if wanted
                                            if (st.showTitle) Chip(app.displayName.uppercase().take(12), pal.surf, 7.5f, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.u))
                                            return@ShapedTile
                                        }
                                        Column(Modifier.fillMaxSize().padding(if (round) 14.u else 8.u), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                            AppsRepo.icon(app)?.let { Image(it, null, Modifier.size((if (round) 40f else 46f).times(GridSize.scale).u)) } ?: Glyph(G.GRID, pal.soft, Modifier.size(40.u))
                                            Spacer(Modifier.height(if (round) 3.u else 6.u))
                                            Tx(app.displayName.uppercase(), (if (round) 8f else 9f) * GridSize.scale.coerceAtLeast(0.85f), pal.on(if (sel) pal.acc else pal.surf), maxLines = 1, align = TextAlign.Center)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
              }
            }
            Spacer(Modifier.height(8.u))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tx("${apps.size} APPS", 9f, pal.ink2, spacing = 1.5f)
                Spacer(Modifier.weight(1f))
                PagerChip(page, (apps.size + PER - 1) / PER)
            }
        }
    }

    @Composable
    fun Show() {
        val pal = LocalPal.current
        val app = AppsRepo.ordered().getOrNull(AppState.cursor("apps")) ?: run { ShowcaseIdle(); return }
        if (app.id in Store.gameApps) { GamesPage.GameShow(AppGames.gameFor(app)); return }
        Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                val st = Folders.style("app:" + app.id)
                Panel(Modifier.size(300.u).tap("app") { AppState.launchApp(app) }, fill = pal.surf, cut = 26f, stroke = 3f, shadow = 10f, contentAlignment = Alignment.Center) {
                    val iconFull = app.id in Store.iconFull
                    val full = iconFull || (st.activeArt.isNotEmpty() && java.io.File(st.activeArt).isFile)
                    if (iconFull) AppsRepo.bigIcon(app)?.let { Image(it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize().bevelled(26f)) }
                    else if (full) Box(Modifier.matchParentSize().bevelled(26f)) { TileArt(st) }
                    if (!iconFull && (!full || st.showIcon)) AppsRepo.icon(app)?.let { Image(it, null, Modifier.size(if (full) 110.u else 190.u)) } ?: Glyph(G.GRID, pal.soft, Modifier.size(160.u))
                }
                Spacer(Modifier.width(36.u))
                Column(Modifier.weight(1f)) {
                    Chip("ANDROID APP", pal.acc, 12f)
                    Spacer(Modifier.height(14.u))
                    Tx(app.displayName.uppercase(), 46f, head = true, maxLines = 2)
                    Spacer(Modifier.height(8.u))
                    Tx(app.pkg, 12f, pal.ink2, spacing = 0.5f)
                    Spacer(Modifier.height(28.u))
                    Row(horizontalArrangement = Arrangement.spacedBy(18.u)) {
                        Hint("A", "OPEN")
                        Hint("X", "OPTIONS")
                    }
                }
            }
            Halftone(16, 6, 14f, 4.5f, Modifier.align(Alignment.BottomEnd))
        }
    }
}

// ======================================================================
// SEARCH (on-screen keyboard)
// ======================================================================
data class Hit(val game: Game?, val app: AppEntry?) {
    val label: String get() = game?.title ?: app?.displayName ?: ""
}

object SearchPage {
    private const val ROWS_VISIBLE = 4

    fun hits(): List<Hit> {
        val q = AppState.query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val g = Library.index.games.filter { it.title.lowercase().contains(q) }.take(60).map { Hit(it, null) }
        val a = AppsRepo.apps.filter { it.displayName.lowercase().contains(q) }.take(20).map { Hit(null, it) }
        return g + a
    }

    fun type(s: String) {
        if (AppState.query.length < 32) AppState.query += s
        Sfx.play(Sfx.S.TOGGLE)
        AppState.setCursor("search:hits", 0)
    }

    fun del() {
        if (AppState.query.isNotEmpty()) { AppState.query = AppState.query.dropLast(1); Sfx.play(Sfx.S.BACK) }
        AppState.setCursor("search:hits", 0)
    }

    private fun press(k: String) {
        when (k) {
            "SPACE" -> type(" ")
            "DEL" -> del()
            "CLEAR" -> { AppState.query = ""; Sfx.play(Sfx.S.BACK) }
            "DONE" -> if (hits().isNotEmpty()) { AppState.searchZone = 1; AppState.setCursor("search:hits", 0); Sfx.play(Sfx.S.SELECT) } else Sfx.play(Sfx.S.ERROR)
            else -> type(k)
        }
    }

    /** KOKOBOARD types straight into the search box. */
    private val sink = object : KB.Sink {
        override fun type(s: String) = this@SearchPage.type(s.lowercase())
        override fun del() = this@SearchPage.del()
        override fun clear() { AppState.query = ""; AppState.setCursor("search:hits", 0) }
        override fun enter() {
            if (hits().isNotEmpty()) { AppState.searchZone = 1; AppState.setCursor("search:hits", 0); Sfx.play(Sfx.S.SELECT) } else Sfx.play(Sfx.S.ERROR)
        }
    }

    private fun open(h: Hit) {
        h.game?.let { AppState.launchGame(it) }
        h.app?.let { AppState.launchApp(it) }
    }

    fun onAct(a: Act): Boolean {
        val hits = hits()
        if (AppState.searchZone == 1 && hits.isNotEmpty()) {
            val i = AppState.cursor("search:hits").coerceIn(0, hits.lastIndex)
            when (a) {
                Act.DOWN -> if (i >= hits.lastIndex) { AppState.searchZone = 0; Sfx.play(Sfx.S.NAV) } else AppState.move("search:hits", hits.size, 1, a)
                Act.UP -> AppState.move("search:hits", hits.size, 1, a)
                Act.A -> open(hits[i])
                Act.X -> del()
                Act.Y -> type(" ")
                Act.B -> { AppState.searchZone = 0; Sfx.play(Sfx.S.BACK) }
                else -> return false
            }
            return true
        }
        AppState.searchZone = 0
        if (a == Act.B) return if (AppState.query.isNotEmpty()) { del(); true } else false
        if (a == Act.R1) { if (hits.isNotEmpty()) { AppState.searchZone = 1; Sfx.play(Sfx.S.NAV) }; return true }
        if (KB.localAct(a)) return true
        if (a == Act.UP && hits.isNotEmpty()) {
            AppState.searchZone = 1
            AppState.setCursor("search:hits", hits.lastIndex.coerceAtMost(ROWS_VISIBLE - 1))
            Sfx.play(Sfx.S.NAV)
            return true
        }
        return a == Act.UP
    }

    @Composable
    fun Grid() {
        val pal = LocalPal.current
        val hits = hits()
        val hi = AppState.cursor("search:hits").coerceIn(0, (hits.size - 1).coerceAtLeast(0))
        val start = (hi / ROWS_VISIBLE) * ROWS_VISIBLE
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.u)) {
            Panel(Modifier.fillMaxWidth().height(30.u), fill = pal.surf, shadow = 3f, shape = Pill) {
                Row(Modifier.fillMaxSize().padding(horizontal = 14.u), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(G.SEARCH, pal.soft, Modifier.size(18.u), shadow = false)
                    Spacer(Modifier.width(8.u))
                    Tx(if (AppState.query.isEmpty()) "TYPE A NAME..." else AppState.query + "_", 15f, if (AppState.query.isEmpty()) pal.ink2 else pal.ink, head = true)
                    Spacer(Modifier.weight(1f))
                    Tx("${hits.size} FOUND", 9f, pal.ink2, spacing = 1f)
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.u)) {
                for (r in 0 until ROWS_VISIBLE) {
                    val i = start + r
                    val h = hits.getOrNull(i)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (h != null) {
                            val sel = AppState.searchZone == 1 && i == hi
                            ListRow(sel, Modifier.tap(i) { AppState.searchZone = 1; AppState.setCursor("search:hits", i); open(h) }, height = 26f) { fg ->
                                Tx(h.game?.let { Systems.byId(it.system)?.code } ?: "APP", 9f, fg, head = true, modifier = Modifier.width(34.u))
                                Tx(h.label, 12f, fg, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            // KOKOBOARD, built right into the page
            KB.Embedded(sink, focused = AppState.searchZone == 0, modifier = Modifier.fillMaxWidth().height(236.u))
        }
    }

    @Composable
    fun Show() {
        val pal = LocalPal.current
        val hits = hits()
        val h = if (AppState.searchZone == 1) hits.getOrNull(AppState.cursor("search:hits")) else hits.firstOrNull()
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Chip("SEARCH", pal.acc, 12f, head = true)
                Spacer(Modifier.height(16.u))
                Panel(Modifier.fillMaxWidth(), fill = pal.surf, cut = 18f, stroke = 3f, shadow = 9f) {
                    Tx(if (AppState.query.isEmpty()) "_" else AppState.query + "_", 64f, head = true, modifier = Modifier.padding(horizontal = 24.u, vertical = 14.u))
                }
                Spacer(Modifier.height(18.u))
                Tx(if (AppState.query.isEmpty()) "START TYPING ON THE BOTTOM SCREEN" else "${hits.size} RESULTS", 13f, pal.ink2, spacing = 2f)
                Spacer(Modifier.height(18.u))
                if (h != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (h.game != null) {
                            val art = rememberArt(h.game, Art.Kind.COVER)
                            ArtOrPlaceholder(art, Systems.byId(h.game.system)?.code ?: "", h.game.title, Modifier.size(150.u), fit = art != null)
                        } else {
                            Panel(Modifier.size(150.u), fill = pal.surf, cut = 16f, shadow = 7f, contentAlignment = Alignment.Center) {
                                h.app?.icon?.let { Image(it, null, Modifier.size(100.u)) }
                            }
                        }
                        Spacer(Modifier.width(24.u))
                        Column {
                            Chip(if (h.game != null) "TOP MATCH · GAME" else "TOP MATCH · APP", pal.soft, 10f)
                            Spacer(Modifier.height(8.u))
                            Tx(h.label.uppercase(), 28f, head = true, maxLines = 2)
                            Spacer(Modifier.height(8.u))
                            Hint("A", if (h.game != null) "PLAY" else "OPEN")
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// SETTINGS
// ======================================================================
object ConfigPage {
    private class Opt(
        val label: String,
        val desc: String,
        val value: () -> String,
        val change: ((Int) -> Unit)? = null,
        val press: (() -> Unit)? = null,
    )

    /** Settings are grouped into tabs; L2/R2 or a sideways swipe flips between them. */
    private val tabs = listOf(
        "LOOK" to listOf("THEME", "ICON LOOK", "ICON THRESHOLD", "TILE SHAPE", "ICONS PER PAGE", "FOLDER VIEW", "GAME WALLPAPER", "AMBIENT MOTION", "LOADING SCREEN", "LAUNCH SPEED", "BOOT ANIMATION"),
        "GAMES" to listOf("GAMES OPEN ON", "EMULATORS", "ROM FOLDER", "RESCAN LIBRARY", "LOW RAM MODE", "NOW PLAYING SCREEN", "ALWAYS LITE", "GAME JINGLES", "HIDDEN ITEMS"),
        "ART" to listOf("IIDB API KEY", "IIDB CHECK", "AUTO ART FOR NEW GAMES", "SCRAPE MISSING ART", "REDO COVERS (NO BANNERS)"),
        "CONTROLS" to listOf("BUTTON LAYOUT", "SWAP SCREENS", "HAPTICS", "UI SOUNDS"),
        "MUSIC" to listOf("LAUNCHER MUSIC", "MUSIC FOLDER", "SHUFFLE", "MUSIC VOLUME", "MUSIC DURING GAMES", "RESCAN MUSIC", "OPEN MUSIC PLAYER"),
        "KEYBOARD" to listOf("KOKOBOARD", "KEYBOARD SHORTCUT", "TRACKPAD CLICKS", "TRACKPAD SPEED", "CURSOR", "CURSOR FROM FILE"),
        "SYSTEM" to listOf("KOKOMANAGER", "OPEN KOKOMANAGER", "AUTO GAME PROFILES", "SET AS HOME SCREEN", "RESTART KOKORO", "NOTIFICATIONS", "NOTIFICATION POP-UPS", "EDGE SWIPE", "FILE ACCESS", "SYSTEM SETTINGS", "BACKUP", "ABOUT"),
    )
    private var tab by androidx.compose.runtime.mutableIntStateOf(0)
    private fun key() = "config:" + tab

    /** The rows on the current tab (anything not listed lands on SYSTEM so nothing is ever lost). */
    private fun shown(t: Int = tab): List<Opt> {
        val placed = tabs.flatMap { it.second }.toSet()
        val want = tabs[t].second
        val list = want.mapNotNull { l -> allRows.firstOrNull { it.label == l } }
        return if (tabs[t].first == "SYSTEM") list + allRows.filter { it.label !in placed } else list
    }

    private fun flip(d: Int) {
        tab = (tab + d).mod(tabs.size)
        Sfx.play(Sfx.S.TOGGLE)
        Haptics.tick()
    }

    private val allRows: List<Opt> by lazy {
        listOf(
            Opt("THEME", "Every colour theme from the Flat Y2K kit. Changes both screens instantly.",
                { AppState.palette.theme }, change = { d ->
                    val all = Palettes.all
                    val next = all[(all.indexOf(AppState.palette) + d).mod(all.size)]
                    AppState.palette = next
                    Store.update { it.copy(palette = next.id) }
                }),
            Opt("SWAP SCREENS", "Put the menu on the other screen. SELECT does this from anywhere.",
                { if (Store.settings.swap) "ON" else "OFF" }, change = { AppState.swapScreens() }),
            Opt("GAMES OPEN ON", "Which screen emulators and apps start on. MAIN is the screen this launcher's home lives on.",
                { listOf("MAIN SCREEN", "SECOND SCREEN", "LET ANDROID DECIDE")[Store.settings.gameDisplay.coerceIn(0, 2)] },
                change = { d -> Store.update { it.copy(gameDisplay = (it.gameDisplay + d).mod(3)) } }),
            Opt("BUTTON LAYOUT", "Swap confirm/back if your face buttons are set to Nintendo style.",
                { if (Store.settings.nintendo) "B = CONFIRM" else "A = CONFIRM" },
                change = { Store.update { it.copy(nintendo = !it.nintendo) } }),
            Opt("LOADING SCREEN", "Which loading screen plays when a game starts. RANDOM picks a new one every launch.",
                { if (Store.settings.loader in Loaders.names.indices) Loaders.names[Store.settings.loader] else "RANDOM" },
                change = { d -> Store.update { it.copy(loader = ((it.loader + 1 + d).mod(Loaders.names.size + 1)) - 1) } }),
            Opt("AMBIENT MOTION", "Little shooting stars, sparkles and orbits drifting around the edges.",
                { if (Store.settings.ambient) "ON" else "OFF" }, change = { Store.update { it.copy(ambient = !it.ambient) } }),
            Opt("GAME JINGLES", "Short theme tunes from iiDB (or Kokoro media/jingles files). Play them when you land on a game, when it launches, or both.",
                { Jingle.names[Store.settings.jingleMode.coerceIn(0, 3)] }, change = { d -> Store.update { it.copy(jingleMode = (it.jingleMode + d).mod(4)) } }),
            Opt("GAME WALLPAPER", "The highlighted game's art, full screen at 30% behind the showcase.",
                { if (Store.settings.wallpaper) "ON" else "OFF" }, change = { Store.update { it.copy(wallpaper = !it.wallpaper) } }),
            Opt("IIDB CHECK", "Tests your key, searches iiDB for the last game you looked at (or Mario Kart Wii) and shows exactly what came back. Screenshot it if art still won't load.",
                { "" }, press = {
                    AppState.toast("ASKING IIDB...")
                    AppState.scope.launch {
                        val g = AppState.lastGame
                        val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { Scraper.diagnose(g) }.getOrElse { "ERROR: $it" } }
                        AppState.activityRef?.get()?.showText("IIDB CHECK", report)
                    }
                }),
            Opt("ICONS PER PAGE", "How many tiles fit on a page of Home and Apps.",
                { GridSize.label(Store.settings.gridSize.coerceIn(0, GridSize.sizes.lastIndex)) },
                change = { d ->
                    Store.update { it.copy(gridSize = (it.gridSize + d).mod(GridSize.sizes.size)) }
                    AppState.setCursor("home", 0); AppState.setCursor("apps", 0)
                }),
            Opt("LOW RAM MODE", "For heavy games. When a game starts, KOKORO drops its cached art, players and sounds, stops all motion and keeps the bottom screen minimal (or off). Everything reloads when you come back.",
                { if (Store.settings.lowRam) "ON" else "OFF" }, change = { Store.update { it.copy(lowRam = !it.lowRam) } }),
            Opt("NOW PLAYING SCREEN", "What the bottom screen shows while you play. MINIMAL is near-black text that never animates; OFF is pure black (AMOLED pixels off). Low RAM mode uses at least MINIMAL.",
                { listOf("FULL", "MINIMAL", "OFF")[Store.settings.npScreen.coerceIn(0, 2)] }, change = { d -> Store.update { it.copy(npScreen = (it.npScreen + d).mod(3)) } }),
            Opt("ALWAYS LITE", "Run KOKORO light all the time: smaller art cache, no video previews, GIFs, wallpaper or background motion. Most headroom, plainer looks.",
                { if (Store.settings.alwaysLite) "ON" else "OFF" }, change = { Store.update { it.copy(alwaysLite = !it.alwaysLite) }; Perf.applyLite(); Perf.release() }),
            Opt("FOLDER VIEW", "How system folders, collections and your folders show games: a list, or a grid of full-bleed icon art in your tile shape. Each folder can override this (X on its home tile → VIEW).",
                { if (Store.settings.artGrid) "ART GRID" else "LIST" }, change = { Store.update { it.copy(artGrid = !it.artGrid) } }),
            Opt("TILE SHAPE", "Shape of the tiles on Home, Apps and Badges. RANDOM gives every tile its own shape (it stays put).",
                { TileShapes.names[Store.settings.shape.coerceIn(0, TileShapes.COUNT - 1)] },
                change = { d -> Store.update { it.copy(shape = (it.shape + d).mod(TileShapes.COUNT)) } }),
            Opt("LAUNCH SPEED", "How long the loading screen plays before the game opens.",
                { listOf("QUICK · 0.6S", "NORMAL · 1S", "FULL · 1.5S")[Store.settings.launchSpeed.coerceIn(0, 2)] },
                change = { d -> Store.update { it.copy(launchSpeed = (it.launchSpeed + d).mod(3)) } }),
            Opt("BOOT ANIMATION", "The KOKORO splash when the launcher starts. OFF goes straight to your games.",
                { if (Store.settings.bootAnim) "ON" else "OFF" }, change = { Store.update { it.copy(bootAnim = !it.bootAnim) } }),
            Opt("HAPTICS", "A tiny vibration tick on every cursor move.",
                { if (Store.settings.haptics) "ON" else "OFF" }, change = { Store.update { it.copy(haptics = !it.haptics) }; Haptics.click() }),
            Opt("IIDB API KEY", "iiDB (the iiSU database) is KOKORO's main art source. Get your free key at accounts.iisu.network, copy it on the Thor, then press A here to paste it. You can also put it in Kokoro/iidb_key.txt. Left/right tests the key.",
                { if (Store.iidbKey.isEmpty()) "NOT SET" else "SET · " + Store.iidbKey.takeLast(4) },
                change = { if (Store.iidbKey.isEmpty()) AppState.error("NO KEY YET") else Scraper.testKey() },
                press = {
                    val cm = App.instance.getSystemService(android.content.ClipboardManager::class.java)
                    val txt = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(App.instance)?.toString()?.trim()
                    if (txt.isNullOrEmpty() || txt.length < 16 || txt.contains(' ')) AppState.error("COPY YOUR IIDB KEY FIRST")
                    else { Store.setIidbKey(txt); Sfx.play(Sfx.S.FAVE); AppState.toast("IIDB KEY SAVED"); Scraper.testKey() }
                }),
            Opt("HIDDEN ITEMS", "Apps and games you hid from their options menu. Press A to bring them all back.",
                { "${Store.hidden.size}" }, press = {
                    val n = Store.unhideAll()
                    Sfx.play(Sfx.S.FAVE)
                    AppState.toast(if (n == 0) "NOTHING IS HIDDEN" else "UNHID $n ITEMS")
                }),
            Opt("SCRAPE MISSING ART", "Download art for every game without a cover: iiDB first (if your key is set), then the libretro thumbnail database. Press again to stop.",
                { if (Scraper.running) "${Scraper.done}/${Scraper.total}" else "" }, press = { Scraper.scrapeMissing() }),
            Opt("REDO COVERS (NO BANNERS)", "Re-download every cover from iiDB as plain box art, replacing the versions with the system banner. Press again to stop.",
                { if (Scraper.running) "${Scraper.done}/${Scraper.total}" else "" }, press = { Scraper.redoCovers() }),
            Opt("AUTO ART FOR NEW GAMES", "After every scan, quietly fetch art for games that don't have any yet. Games with no match are remembered so they aren't retried.",
                { if (Store.settings.autoScrape) "ON" else "OFF" }, change = { Store.update { it.copy(autoScrape = !it.autoScrape) } }),
            Opt("BACKUP", "Settings, favourites, stats, sorting, pins and your iiDB key are saved to Kokoro/kokoro-backup.json and restored automatically after a reinstall.",
                { if (Backup.file().isFile) "SAVED" else "NOT YET" }, press = { Backup.schedule(); Sfx.play(Sfx.S.FAVE); AppState.toast("BACKUP SAVED TO KOKORO/") }),
            Opt("UI SOUNDS", "Bleeps and bloops on every move.",
                { if (Store.settings.sounds) "ON" else "OFF" }, change = { Store.update { it.copy(sounds = !it.sounds) } }),
            Opt("LAUNCHER MUSIC", "Shuffle your music folder while you browse. Pauses when a game starts.",
                { if (Store.settings.bgm) "ON" else "OFF" }, change = {
                    Store.update { it.copy(bgm = !it.bgm) }
                    if (Store.settings.bgm) { Music.shuffle = Store.settings.musicShuffle; if (!Music.playing) Music.next() } else Music.pause()
                }),
            Opt("MUSIC FOLDER", "Where launcher music comes from. Press A to pick a folder in the file manager; left/right goes back to the default (Kokoro/music + Music).",
                { Store.settings.musicDir.removePrefix("/storage/emulated/0").ifEmpty { "DEFAULT" }.takeLast(22) },
                change = { Store.update { it.copy(musicDir = "") }; AppState.scope.launch { Music.scan(); AppState.toast("${Music.tracks.size} TRACKS") } },
                press = {
                    AppState.pickFolder { path ->
                        Store.update { it.copy(musicDir = path) }
                        AppState.scope.launch { Music.scan(); AppState.toast("${Music.tracks.size} TRACKS FOUND") }
                    }
                }),
            Opt("SHUFFLE", "Play tracks in a random order.",
                { if (Store.settings.musicShuffle) "ON" else "OFF" }, change = { Store.update { it.copy(musicShuffle = !it.musicShuffle) }; Music.shuffle = Store.settings.musicShuffle }),
            Opt("MUSIC VOLUME", "Launcher music loudness (game jingles still duck it).",
                { "${Store.settings.musicVolume * 10}%" }, change = { d -> Store.update { it.copy(musicVolume = (it.musicVolume + d).coerceIn(0, 10)) }; Music.applyVolume() }),
            Opt("MUSIC DURING GAMES", "Keep the launcher music going while you play, or pause it when a game starts.",
                { if (Store.settings.musicInGames) "KEEP PLAYING" else "PAUSE" }, change = { Store.update { it.copy(musicInGames = !it.musicInGames) } }),
            Opt("RESCAN MUSIC", "Look for new tracks in the music folder.", { "${Music.tracks.size} TRACKS" },
                press = { AppState.toast("SCANNING MUSIC..."); AppState.scope.launch { Music.scan(); AppState.toast("${Music.tracks.size} TRACKS") } }),
            Opt("OPEN MUSIC PLAYER", "The jukebox: pick tracks, skip, shuffle.", { "" }, press = { AppState.push(Page.Tunes) }),
            Opt("ROM FOLDER", "Where your system folders live (snes/, gba/, psx/...). Press A to pick it in the file manager; left/right cycles folders found on internal storage and SD cards.",
                { Store.settings.romsRoot.removePrefix("/storage/emulated/0").ifEmpty { "/" } },
                change = { d ->
                    val list = (Store.romCandidates() + Store.settings.romsRoot).distinct()
                    val next = list[(list.indexOf(Store.settings.romsRoot) + d).mod(list.size)]
                    Store.update { it.copy(romsRoot = next) }
                }, press = { AppState.pickFolder { path -> Store.update { it.copy(romsRoot = path) }; AppState.rescan() } }),
            Opt("EMULATORS", "Pick the emulator for each system.", { "" }, press = { AppState.push(Page.Emus) }),
            Opt("RESCAN LIBRARY", "Look for new games and art.", { "" }, press = { AppState.rescan() }),
            Opt("FILE ACCESS", "Needed to read ROMs and music anywhere on the device.",
                { if (AppState.hasStorage) "GRANTED" else "NEEDED" }, press = { AppState.requestStorage() }),
            Opt("KOKOBOARD", "KOKORO's own keyboard for every app. Opens on the bottom screen, can jump to the top, and has a trackpad. Press A to walk through setup (turn it on, pick it, allow it over apps, allow trackpad clicks).",
                { KB.status() }, press = { KB.setup() }),
            Opt("KEYBOARD SHORTCUT", "Buttons that pop KOKOBOARD's trackpad open from anywhere, even in other apps (needs TRACKPAD CLICKS on). Tap a text box with it to type.",
                { listOf("OFF", "L3 + R3", "SELECT + L3", "SELECT + R3")[Store.settings.kbShortcut.coerceIn(0, 3)] },
                change = { d -> Store.update { it.copy(kbShortcut = (it.kbShortcut + d).mod(4)) } }),
            Opt("TRACKPAD CLICKS", "Lets the trackpad tap where the cursor points (Android accessibility). KOKORO doesn't read your screen.",
                { if (KokoPointerService.enabled()) "ON" else "NEEDED" }, press = { KokoPointerService.openSettings() }),
            Opt("CURSOR", "The trackpad pointer: arrow, heart, kunai, katana, spade, shuriken — or your own image (CURSOR FROM FILE).",
                { Cursors.names[Store.settings.cursor.coerceIn(0, Cursors.names.lastIndex)] }, change = { d ->
                    val n = if (Cursors.customFile() != null) Cursors.names.size else Cursors.names.size - 1
                    Store.update { it.copy(cursor = (it.cursor + d).mod(n)) }
                }),
            Opt("CURSOR FROM FILE", "Use any image (PNG with transparency works best) as the trackpad cursor. It clicks at the image's top-left corner.",
                { if (Cursors.customFile() != null) "SET" else "" }, press = {
                    AppState.pickFile(arrayOf("image/*")) { uri ->
                        val ctx = AppState.activityRef?.get() ?: App.instance
                        val ext = if ((ctx.contentResolver.getType(uri) ?: "").contains("png")) "png" else "webp"
                        AppState.importRaw(uri, java.io.File(Backup.dir(), "cursor.$ext")) { ok ->
                            if (ok) { Store.update { it.copy(cursor = Cursors.CUSTOM) }; AppState.toast("CURSOR SET") } else AppState.error("COULDN'T SAVE THAT IMAGE")
                        }
                    }
                }),
            Opt("TRACKPAD SPEED", "How far the cursor moves for each swipe.",
                { "${Store.settings.trackSpeed}" }, change = { d -> Store.update { it.copy(trackSpeed = (it.trackSpeed + d).coerceIn(1, 5)) } }),
            Opt("NOTIFICATIONS", "Let KOKORO read notifications so they show in its bell, pop-ups and app badges instead of Android's shade. Press A to grant access.",
                { if (Notifs.hasAccess()) "ON · ${Notifs.count}" else "NEEDS ACCESS" }, press = { if (Notifs.hasAccess()) Notifs.toggle() else Notifs.requestAccess() }),
            Opt("EDGE SWIPE", "Swipe in from the right edge of either screen to open notifications. EVERYWHERE works over any app; EVERYWHERE BUT GAMES leaves game touch screens alone.",
                { NotifEdge.modeNames[Store.settings.edgeNotifs.coerceIn(0, 2)] }, change = { d -> Store.update { it.copy(edgeNotifs = (it.edgeNotifs + d).mod(3)) } }),
            Opt("ICON LOOK", "STAMP turns every app icon into a one-colour mark in the theme's ink: light parts stay, dark parts drop out so the tile shows through. Override single apps in their ICON & FULL IMAGE menu, including STAMP INVERTED for dark logos.",
                { if (Store.settings.iconStyle == 1) "STAMP" else "NORMAL" }, change = { Store.update { it.copy(iconStyle = 1 - it.iconStyle) } }),
            Opt("ICON THRESHOLD", "How bright a pixel must be to stay in a stamped icon. Lower keeps more of the icon.",
                { "${Store.settings.iconThreshold}" }, change = { d -> Store.update { it.copy(iconThreshold = (it.iconThreshold + d * 16).coerceIn(16, 240)) } }),
            Opt("NOTIFICATION POP-UPS", "Show a banner on the showcase screen when something new arrives.",
                { if (Store.settings.notifPopups) "ON" else "OFF" }, change = { Store.update { it.copy(notifPopups = !it.notifPopups) } }),
            Opt("KOKOMANAGER", "What the AYN button opens: KOKOMANAGER (performance, fan, lights, screens, quick toggles, stats) or AYN's stock menu. While it's on, AYN's menu app is switched off (turn this off to bring it back, and do that before uninstalling KOKORO).",
                { if (Store.settings.kokoManager) "ON" else "AYN MENU" }, change = { Thor.setManager(!Store.settings.kokoManager) }),
            Opt("OPEN KOKOMANAGER", "Open it now on the bottom screen. Long-press the AYN button to turn the bottom screen off; press it again to turn it back on.",
                { if (Thor.helper) "HELPER OK" else "NO HELPER" }, press = { KokoManager.show() }),
            Opt("AUTO GAME PROFILES", "Save a performance + fan setting per game in KOKOMANAGER; it switches when the game starts and goes back when you return.",
                { if (Store.settings.gameProfiles) "ON · ${Thor.profiles.size} SAVED" else "OFF" }, change = { Store.update { it.copy(gameProfiles = !it.gameProfiles) } }),
            Opt("RESTART KOKORO", "Closes KOKORO completely and opens it again. Handy after changing permissions or if something gets stuck.", { "" },
                press = { AppState.restart() }),
            Opt("SYSTEM SETTINGS", "Open the Thor's real Android settings.", { "" },
                press = { AppState.openSystemSettings() }),
            Opt("SET AS HOME SCREEN", "Make Kokoro the home app. Required so the home button — and the bottom screen — never fall back to Quickstep.",
                { if (AppState.activityRef?.get()?.isDefaultHome() == true) "DONE" else "NOT YET" },
                press = { AppState.activityRef?.get()?.openHomeSettings() }),
            Opt("ABOUT", "Kokoro · a Flat Y2K launcher built for the AYN Thor and other dual-screen handhelds.",
                { "${AppState.version} · ${Library.index.games.size} GAMES" }),
        )
    }

    fun onAct(a: Act): Boolean {
        if (a == Act.L2) { flip(-1); return true }
        if (a == Act.R2) { flip(1); return true }
        val rows = shown()
        if (AppState.move(key(), rows.size, 1, a, 11)) return true
        val r = rows.getOrNull(AppState.cursor(key()).coerceIn(0, rows.lastIndex)) ?: return false
        return when (a) {
            Act.LEFT -> { r.change?.let { it(-1); Sfx.play(Sfx.S.TOGGLE) }; true }
            Act.RIGHT -> { r.change?.let { it(1); Sfx.play(Sfx.S.TOGGLE) }; true }
            Act.A -> {
                when {
                    r.press != null -> { r.press.invoke() }
                    r.change != null -> { r.change.invoke(1); Sfx.play(Sfx.S.TOGGLE) }
                }
                true
            }
            else -> false
        }
    }

    /** Sideways swipe on the settings list flips tabs. */
    fun swipe(next: Boolean) = flip(if (next) 1 else -1)

    @Composable
    fun Grid() {
        val pal = LocalPal.current
        val rows = shown()
        val idx = AppState.cursor(key()).coerceIn(0, (rows.size - 1).coerceAtLeast(0))
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.u)) {
            // tab strip
            Row(Modifier.fillMaxWidth().height(24.u), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.u, Alignment.CenterHorizontally)) {
                Tx("L2", 8f, pal.ink2, head = true)
                Spacer(Modifier.width(2.u))
                tabs.forEachIndexed { i, (name, _) ->
                    // each chip is as wide as its word, so nothing gets cut off
                    Box(Modifier.tap("cfgtab$i") { tab = i; Sfx.play(Sfx.S.TOGGLE) }, contentAlignment = Alignment.Center) {
                        Chip(name, if (i == tab) pal.acc else pal.surf, 8.5f, head = true)
                    }
                }
                Spacer(Modifier.width(2.u))
                Tx("R2", 8f, pal.ink2, head = true)
            }
            PageSlide(tab, Modifier.weight(1f).fillMaxWidth()) { t ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.u)) {
                    for (r in 0 until 10) {
                        val opt = shown(t).getOrNull(r)
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (opt != null) ListRow(t == tab && r == idx, Modifier.tap("cfg$t-$r") { AppState.setCursor(key(), r); onAct(Act.A) }, height = 30f) { fg ->
                                Tx(opt.label, 12f, fg, spacing = 1f, modifier = Modifier.weight(1f))
                                val v = opt.value()
                                if (opt.change != null) {
                                    Arrow(true, 8f, fg); Spacer(Modifier.width(6.u))
                                    Tx(v, 11f, fg, head = true)
                                    Spacer(Modifier.width(6.u)); Arrow(false, 8f, fg)
                                } else if (v.isNotEmpty()) Tx(v, 11f, fg, head = true)
                                else Tx(">", 13f, fg, head = true)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun Show() {
        val pal = LocalPal.current
        val rows = shown()
        val r = rows.getOrNull(AppState.cursor(key()).coerceIn(0, (rows.size - 1).coerceAtLeast(0))) ?: return
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.u)) {
                    Chip("SETTINGS", pal.acc, 12f, head = true)
                    Chip(tabs[tab].first, pal.surf, 12f)
                }
                Spacer(Modifier.height(18.u))
                Tx(r.label, 48f, head = true)
                Spacer(Modifier.height(8.u))
                Tx(r.desc, 14f, pal.ink2, maxLines = 3)
                Spacer(Modifier.height(20.u))
                val v = r.value()
                if (v.isNotEmpty()) Panel(Modifier.tap("value") { r.change?.invoke(1) ?: r.press?.invoke(); Sfx.play(Sfx.S.TOGGLE) }, fill = pal.surf, cut = 12f, shadow = 6f) {
                    Tx(v, 26f, head = true, modifier = Modifier.padding(horizontal = 18.u, vertical = 10.u))
                }
                Spacer(Modifier.weight(1f))
                if (tabs[tab].first == "LOOK") {
                Tx("THEMES", 10f, pal.ink2, spacing = 2f)
                Spacer(Modifier.height(8.u))
                Palettes.all.chunked(5).forEach { chunk ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.u), modifier = Modifier.padding(bottom = 8.u)) {
                    chunk.forEach { p ->
                        val cur = p.id == pal.id
                        Column(Modifier.tap(p.id) { AppState.palette = p; Store.update { it.copy(palette = p.id) }; Sfx.play(Sfx.S.TOGGLE) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Panel(Modifier.offset(if (cur) (-3).u else 0.u, if (cur) (-3).u else 0.u), fill = p.field, cut = 8f, stroke = if (cur) 2.6f else 1.6f, shadow = if (cur) 6f else 3f) {
                                Row(Modifier.padding(6.u), horizontalArrangement = Arrangement.spacedBy(3.u)) {
                                    listOf(p.surf, p.acc, p.soft, p.ink).forEach { c ->
                                        Box(Modifier.size(12.u).background(c))
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.u))
                            Tx(p.theme, 9f, if (cur) pal.ink else pal.ink2, head = true)
                        }
                    }
                }
                }
                }
            }
            Target(110f, Modifier.align(Alignment.TopEnd).offset(10.u, (-6).u))
        }
    }
}

// ======================================================================
// EMULATORS (per system)
// ======================================================================
object EmusPage {
    private const val PER = 10

    private fun systems(): List<GameSystem> = Library.index.systems.ifEmpty { Systems.all }.filter { it.id != AppGames.SYSTEM }

    fun onAct(a: Act): Boolean {
        val list = systems()
        if (AppState.move("emus", list.size, 1, a, PER)) return true
        val s = list.getOrNull(AppState.cursor("emus")) ?: return false
        val dir = when (a) { Act.LEFT -> -1; Act.RIGHT, Act.A -> 1; else -> 0 }
        if (dir == 0) return false
        if (s.emus.size < 2) { Sfx.play(Sfx.S.ERROR); AppState.toast("ONLY ONE OPTION FOR ${s.code}"); return true }
        val cur = s.emus.indexOf(Emulators.chosenFor(s)).coerceAtLeast(0)
        val next = s.emus[(cur + dir).mod(s.emus.size)]
        Store.update { it.copy(emuFor = it.emuFor + (s.id to next)) }
        Sfx.play(Sfx.S.TOGGLE)
        return true
    }

    @Composable
    fun Grid() {
        val pal = LocalPal.current
        val list = systems()
        val idx = AppState.cursor("emus").coerceIn(0, list.lastIndex)
        val page = idx / PER
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.u)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip("EMULATORS", pal.acc, 11f, head = true)
                Spacer(Modifier.weight(1f))
                PagerChip(page, (list.size + PER - 1) / PER)
            }
            for (r in 0 until PER) {
                val i = page * PER + r
                val s = list.getOrNull(i)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (s != null) {
                        val emu = Emulators.byId(Emulators.chosenFor(s))
                        val ok = emu?.let { Emulators.installedPackage(App.instance, it) != null } ?: false
                        ListRow(i == idx, Modifier.tap(i) { AppState.setCursor("emus", i) }, height = 32f) { fg ->
                            Tx(s.code, 11f, fg, head = true, modifier = Modifier.width(44.u))
                            Tx(s.name, 10f, fg, modifier = Modifier.weight(1f))
                            if (s.emus.size > 1) { Arrow(true, 7f, fg); Spacer(Modifier.width(4.u)) }
                            Tx(emu?.name ?: "-", 10f, fg, head = true)
                            if (s.emus.size > 1) { Spacer(Modifier.width(4.u)); Arrow(false, 7f, fg) }
                            Spacer(Modifier.width(8.u))
                            Box(Modifier.size(10.u).flat(if (ok) pal.soft else pal.ink, pal.ink, androidx.compose.foundation.shape.CircleShape, 1.2f.u, 0.u))
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun Show() {
        val pal = LocalPal.current
        val list = systems()
        val s = list.getOrNull(AppState.cursor("emus")) ?: run { ShowcaseIdle(); return }
        val emu = Emulators.byId(Emulators.chosenFor(s))
        val pkg = emu?.let { Emulators.installedPackage(App.instance, it) }
        Row(Modifier.fillMaxSize()) {
            Panel(Modifier.fillMaxHeight().aspectRatio(0.9f).padding(top = 10.u, bottom = 40.u, end = 26.u), fill = pal.acc, cut = 26f, stroke = 3f, shadow = 10f, contentAlignment = Alignment.Center) {
                Tx(s.code, if (s.code.length > 3) 74f else 96f, pal.on(pal.acc), head = true)
            }
            Column(Modifier.weight(1f).padding(top = 14.u)) {
                Chip("${s.maker} · ${s.year}", pal.surf, 11f)
                Spacer(Modifier.height(12.u))
                Tx(s.name, 34f, head = true, maxLines = 2)
                Spacer(Modifier.height(20.u))
                Tx("EMULATOR", 10f, pal.ink2, spacing = 2f)
                Spacer(Modifier.height(4.u))
                Tx(emu?.name ?: "NONE", 30f, head = true)
                Spacer(Modifier.height(8.u))
                Chip(if (pkg != null) "INSTALLED · $pkg" else "NOT INSTALLED", if (pkg != null) pal.soft else pal.ink, 10f)
                if (emu?.mode == LaunchMode.RETROARCH) {
                    Spacer(Modifier.height(8.u))
                    Tx("CORE · ${s.core ?: "NONE"}_libretro_android.so", 11f, pal.ink2)
                }
                Spacer(Modifier.height(16.u))
                Tx("OPTIONS: " + s.emus.mapNotNull { Emulators.byId(it)?.name }.joinToString("  /  "), 11f, pal.ink2, maxLines = 2)
                Spacer(Modifier.height(4.u))
                Tx("FOLDERS: " + s.folders.joinToString(", ") + "    FILES: " + s.exts.sorted().joinToString(" "), 10f, pal.ink2, maxLines = 3)
            }
        }
    }
}

// ======================================================================
// STATS & BADGES
// ======================================================================
object StatsPage {
    private const val COLS = 4

    fun onAct(a: Act): Boolean = AppState.move("stats", Store.badges.size, COLS, a)

    @Composable
    fun Grid() {
        val pal = LocalPal.current
        val idx = AppState.cursor("stats").coerceIn(0, Store.badges.lastIndex)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.u)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip("BADGES", pal.acc, 11f, head = true)
                Spacer(Modifier.width(8.u))
                Tx("${Store.unlocked.size} / ${Store.badges.size} UNLOCKED", 10f, pal.ink2, spacing = 1f)
            }
            val rows = (Store.badges.size + COLS - 1) / COLS
            for (r in 0 until rows) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.u)) {
                for (c in 0 until COLS) {
                    val i = r * COLS + c
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        Store.badges.getOrNull(i)?.let { b ->
                            val got = b.id in Store.unlocked
                            val sel = i == idx
                            val fill = if (!got) pal.field else if (sel) pal.acc else pal.surf
                            Box(Modifier.fillMaxSize().tap(i) { AppState.setCursor("stats", i) }) {
                                ShapedTile("badge:" + b.id, sel, fill, cut = 12f, stroke = 1.6f, shadow = 3f, dim = !got) { round ->
                                    Column(Modifier.fillMaxSize().padding(if (round) 10.u else 6.u), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Glyph(if (got) G.TROPHY else G.STAR, if (got) (if (sel) pal.soft else pal.acc) else pal.field, Modifier.size(if (round) 28.u else 36.u), shadow = got)
                                        Spacer(Modifier.height(4.u))
                                        Tx(if (got) b.title else "???", if (round) 8f else 9f, pal.on(fill), head = true, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun Show() {
        val pal = LocalPal.current
        val b = Store.badges[AppState.cursor("stats").coerceIn(0, Store.badges.lastIndex)]
        val top = Library.mostPlayed().take(5)
        val maxSecs = top.maxOfOrNull { Store.stat(it.id).seconds }?.coerceAtLeast(1) ?: 1
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Chip("STATS", pal.acc, 12f, head = true)
                Spacer(Modifier.height(14.u))
                Tx("TOTAL PLAY TIME", 10f, pal.ink2, spacing = 2f)
                Tx(fmtDuration(Store.totalSeconds), 64f, head = true)
                Spacer(Modifier.height(10.u))
                Row(horizontalArrangement = Arrangement.spacedBy(26.u)) {
                    GamesPage.StatBlock("SESSIONS", "${Store.totalPlays}")
                    GamesPage.StatBlock("GAMES", "${Store.stats.count { it.value.plays > 0 }}")
                    GamesPage.StatBlock("FAVES", "${Store.favorites.size}")
                    GamesPage.StatBlock("BADGES", "${Store.unlocked.size}/${Store.badges.size}")
                }
                Spacer(Modifier.height(20.u))
                Tx("MOST PLAYED", 10f, pal.ink2, spacing = 2f)
                Spacer(Modifier.height(8.u))
                if (top.isEmpty()) Tx("PLAY SOMETHING TO FILL THIS UP", 12f, pal.ink2)
                top.forEachIndexed { i, g ->
                    val secs = Store.stat(g.id).seconds
                    Row(Modifier.padding(vertical = 3.u), verticalAlignment = Alignment.CenterVertically) {
                        Tx("${i + 1}", 14f, head = true, modifier = Modifier.width(22.u))
                        Tx(g.title.uppercase(), 11f, modifier = Modifier.width(220.u))
                        Box(Modifier.width((180f * secs / maxSecs + 6f).u).height(14.u).flat(if (i == 0) pal.acc else pal.soft, pal.ink, Pill, 1.4f.u, 3.u))
                        Spacer(Modifier.width(10.u))
                        Tx(fmtDuration(secs), 10f, pal.ink2)
                    }
                }
            }
            Spacer(Modifier.width(20.u))
            val got = b.id in Store.unlocked
            Panel(Modifier.width(260.u).fillMaxHeight().padding(bottom = 20.u), fill = if (got) pal.surf else pal.field, cut = 22f, stroke = 2.6f, shadow = 9f) {
                Column(Modifier.fillMaxSize().padding(18.u), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Glyph(G.TROPHY, if (got) pal.acc else pal.field, Modifier.size(130.u), shadow = got)
                    Spacer(Modifier.height(14.u))
                    Tx(if (got) b.title else "LOCKED", 26f, head = true, align = TextAlign.Center)
                    Spacer(Modifier.height(6.u))
                    Tx(b.desc, 12f, pal.ink2, maxLines = 3, align = TextAlign.Center)
                    Spacer(Modifier.height(10.u))
                    Store.unlocked[b.id]?.let { Chip("EARNED " + fmtAgo(it), pal.soft, 10f) }
                }
            }
        }
    }
}

// ======================================================================
// MUSIC
// ======================================================================
object TunesPage {
    private const val PER = 10

    fun onAct(a: Act): Boolean {
        val n = Music.tracks.size
        if (AppState.move("tunes", n, 1, a)) return true
        return when (a) {
            Act.A -> {
                val i = AppState.cursor("tunes")
                if (i == Music.current) Music.toggle() else Music.play(i)
                Sfx.play(Sfx.S.SELECT); true
            }
            Act.L1, Act.LEFT -> { Music.prev(); AppState.setCursor("tunes", Music.current.coerceAtLeast(0)); true }
            Act.R1, Act.RIGHT -> { Music.next(); AppState.setCursor("tunes", Music.current.coerceAtLeast(0)); true }
            Act.Y -> { Music.shuffle = !Music.shuffle; Sfx.play(Sfx.S.TOGGLE); AppState.toast(if (Music.shuffle) "SHUFFLE ON" else "SHUFFLE OFF"); true }
            Act.X -> {
                AppState.toast("RESCANNING MUSIC...")
                AppState.scope.launch {
                    Music.scan()
                    AppState.toast("${Music.tracks.size} TRACKS")
                }
                true
            }
            else -> false
        }
    }

    @Composable
    fun Grid() {
        val pal = LocalPal.current
        val tracks = Music.tracks
        if (tracks.isEmpty()) {
            Notice(G.NOTE, "NO MUSIC FOUND", "Put mp3/ogg/flac files in Kokoro/music or Music on your storage, then press X.", "X" to "RESCAN")
            return
        }
        val idx = AppState.cursor("tunes").coerceIn(0, tracks.lastIndex)
        val page = idx / PER
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.u)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip("JUKEBOX", pal.acc, 11f, head = true)
                Spacer(Modifier.width(8.u))
                Tx("${tracks.size} TRACKS" + if (Music.shuffle) " · SHUFFLE" else "", 10f, pal.ink2, spacing = 1f)
                Spacer(Modifier.weight(1f))
                PagerChip(page, (tracks.size + PER - 1) / PER)
            }
            for (r in 0 until PER) {
                val i = page * PER + r
                val f = tracks.getOrNull(i)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (f != null) {
                        ListRow(i == idx, Modifier.tap(i) { AppState.setCursor("tunes", i); Music.play(i) }, height = 32f) { fg ->
                            if (i == Music.current) Glyph(G.NOTE, if (i == idx) pal.surf else pal.acc, Modifier.size(14.u), shadow = false)
                            else Tx("%02d".format(i + 1), 9f, fg)
                            Spacer(Modifier.width(10.u))
                            Tx(f.nameWithoutExtension, 12f, fg, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun Show() {
        val pal = LocalPal.current
        var prog by remember { mutableFloatStateOf(0f) }
        var pos by remember { mutableStateOf("00:00 / 00:00") }
        LaunchedEffect(Unit) {
            while (true) {
                prog = Music.progress()
                pos = Music.positionText()
                delay(400)
            }
        }
        val tr = rememberInfiniteTransition(label = "eq")
        val t by tr.animateFloat(0f, 6.283f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "eqT")
        val track = Music.currentTrack
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            // cassette
            Panel(Modifier.width(360.u).height(240.u).tap("cassette") { Music.toggle() }, fill = pal.acc, cut = 22f, stroke = 3f, shadow = 10f) {
                Column(Modifier.fillMaxSize().padding(18.u)) {
                    Panel(Modifier.fillMaxWidth().height(70.u), fill = pal.surf, cut = 10f, shadow = 0f) {
                        Column(Modifier.padding(horizontal = 12.u, vertical = 8.u)) {
                            Tx("SIDE A · KOKORO MIX", 9f, pal.ink2, spacing = 1.5f)
                            Tx((track?.nameWithoutExtension ?: "NO TRACK").uppercase(), 17f, head = true)
                        }
                    }
                    Spacer(Modifier.height(14.u))
                    Row(Modifier.fillMaxWidth().height(72.u).background(pal.ink).padding(horizontal = 30.u), verticalAlignment = Alignment.CenterVertically) {
                        Reel(if (Music.playing) t else 0f)
                        Spacer(Modifier.weight(1f))
                        Reel(if (Music.playing) t else 0f)
                    }
                    Spacer(Modifier.weight(1f))
                    Barcode(120f, 14f, 21)
                }
            }
            Spacer(Modifier.width(34.u))
            Column(Modifier.weight(1f)) {
                Chip(if (Music.playing) "NOW PLAYING" else "PAUSED", if (Music.playing) pal.acc else pal.surf, 12f, head = true)
                Spacer(Modifier.height(12.u))
                Tx((track?.nameWithoutExtension ?: "PICK A TRACK").uppercase(), 34f, head = true, maxLines = 2)
                Spacer(Modifier.height(18.u))
                // equalizer
                Row(Modifier.height(60.u), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.u)) {
                    repeat(22) { i ->
                        val h = if (Music.playing) 0.25f + 0.75f * abs(sin(t * 1.3f + i * 0.7f) * sin(t * 0.6f + i * 0.31f)) else 0.12f
                        Box(Modifier.width(8.u).height((60f * h).u).background(if (i < 14) pal.acc else pal.soft))
                    }
                }
                Spacer(Modifier.height(12.u))
                Box(Modifier.fillMaxWidth().height(14.u).flat(pal.surf, pal.ink, Pill, 1.6f.u, 3.u)) {
                    Box(Modifier.fillMaxWidth(prog.coerceIn(0.04f, 1f)).fillMaxHeight().padding(2.u).flat(pal.acc, pal.acc, Pill, 0.u, 0.u))
                }
                Spacer(Modifier.height(6.u))
                Tx(pos, 12f, pal.ink2, head = true)
                Spacer(Modifier.height(16.u))
                Row(horizontalArrangement = Arrangement.spacedBy(16.u)) {
                    Hint("A", if (Music.playing) "PAUSE" else "PLAY")
                    Hint("L", "PREV")
                    Hint("R", "NEXT")
                    Hint("Y", if (Music.shuffle) "SHUFFLE ON" else "SHUFFLE OFF")
                }
            }
        }
    }

    @Composable
    private fun Reel(angle: Float) {
        val pal = LocalPal.current
        androidx.compose.foundation.Canvas(Modifier.size(52.u)) {
            val r = size.minDimension / 2
            val c = androidx.compose.ui.geometry.Offset(r, r)
            drawCircle(pal.surf, r, c)
            for (k in 0 until 6) {
                val a = angle + k * 1.0472f
                drawCircle(pal.ink, r * 0.12f, androidx.compose.ui.geometry.Offset(c.x + r * 0.55f * kotlin.math.cos(a), c.y + r * 0.55f * kotlin.math.sin(a)))
            }
            drawCircle(pal.ink, r * 0.2f, c)
        }
    }
}
