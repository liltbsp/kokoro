package com.themerchdept.kokoro

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign

// ======================================================================
// Shared bits
// ======================================================================
data class Tile(
    val key: String,
    val label: String,
    val title: String,
    val code: String?,
    val glyph: G?,
    val count: Int?,
    val sub: String,
    val app: AppEntry? = null,
    /** A game pinned straight to Home. */
    val game: Game? = null,
    val open: () -> Unit,
)

/** The selected-tile cursor: a softly pulsing accent outline around a lifted tile. */
@Composable
fun BoxScope.CursorFrame(shape: androidx.compose.ui.graphics.Shape? = null) {
    val pal = LocalPal.current
    val tr = rememberInfiniteTransition(label = "cursor")
    val a by tr.animateFloat(1f, 0.5f, infiniteRepeatable(tween(760), RepeatMode.Reverse), label = "cursorA")
    val ext = 5.u
    val cut = 16.u
    val sw = 3.u
    val sh = shape ?: SoftChamfer(cut, cut)
    Box(
        Modifier.matchParentSize().drawBehind {
            val e = ext.toPx()
            translate(-e, -e) {
                val o = sh.createOutline(Size(size.width + 2 * e, size.height + 2 * e), layoutDirection, this)
                drawOutline(o, pal.acc.copy(alpha = a), style = Stroke(sw.toPx()))
            }
        }
    )
}

@Composable
fun ArtOrPlaceholder(art: ImageBitmap?, code: String, title: String, modifier: Modifier = Modifier, cut: Float = 16f, fit: Boolean = false) {
    val pal = LocalPal.current
    Panel(modifier, fill = pal.surf, cut = cut, stroke = 2.4f, shadow = 7f) {
        if (art != null) {
            Image(
                art, contentDescription = null,
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize().bevelled(cut),
            )
        } else {
            Halftone(12, 6, 12f, 3.5f, Modifier.align(Alignment.BottomStart).padding(10.u))
            Column(Modifier.align(Alignment.Center).padding(16.u), horizontalAlignment = Alignment.CenterHorizontally) {
                Panel(fill = pal.acc, cut = 10f, shadow = 5f) {
                    Tx(code, 30f, pal.on(pal.acc), head = true, modifier = Modifier.padding(horizontal = 14.u, vertical = 6.u))
                }
                Spacer(Modifier.height(12.u))
                Tx(title.uppercase(), 13f, pal.ink2, maxLines = 3, align = TextAlign.Center, spacing = 1f)
            }
            Sparkle(18f, pal.soft, Modifier.align(Alignment.TopEnd).padding(12.u))
        }
    }
}

@Composable
fun PagerChip(page: Int, pages: Int, modifier: Modifier = Modifier) {
    if (pages <= 1) return
    val pal = LocalPal.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.u)) {
        Tx("L1", 8f, pal.ink2, head = true)
        repeat(pages.coerceAtMost(12)) { i ->
            Box(Modifier.size(if (i == page) 9.u else 6.u).flat(if (i == page) pal.acc else pal.surf, pal.ink, androidx.compose.foundation.shape.CircleShape, 1.u, 0.u))
        }
        Tx("R1", 8f, pal.ink2, head = true)
    }
}

// ======================================================================
// HOME
// ======================================================================
object HomePage {
    private val COLS get() = GridSize.cols
    private val PER get() = GridSize.per

    fun tiles(): List<Tile> {
        val lib = Library.index
        val out = ArrayList<Tile>()
        out += Tile("fav", "FAVES", "FAVORITES", null, G.STAR, Store.favorites.count { lib.byId.containsKey(it) }, "YOUR STARRED GAMES") { AppState.push(Page.Games("fav")) }
        out += Tile("recent", "RECENT", "RECENTLY PLAYED", null, G.CLOCK, null, "PICK UP WHERE YOU LEFT OFF") { AppState.push(Page.Games("recent")) }
        if (Store.stats.isNotEmpty()) out += Tile("top", "TOP", "MOST PLAYED", null, G.METER, null, "RANKED BY PLAY TIME") { AppState.push(Page.Games("top")) }
        Folders.all.forEach { f ->
            val n = if (f.smart) null else f.items.size
            out += Tile(f.key, f.name.take(10), f.name, null, if (f.smart) G.SPARKLE else G.FOLDER, n, if (f.smart) "SMART · " + Folders.ruleSummary(f.rule) else "YOUR FOLDER") { AppState.push(Page.Folder(f.id)) }
        }
        lib.systems.forEach { s ->
            out += Tile("sys:${s.id}", s.code, s.name, s.code, null, lib.bySystem[s.id]?.size ?: 0, "${s.maker} · ${s.year}") { AppState.push(Page.Games("sys:${s.id}")) }
        }
        Store.pinned.forEach { id ->
            if (id.startsWith("game:")) {
                lib.byId[id.removePrefix("game:")]?.let { g ->
                    out += Tile(id, g.title.uppercase().take(10), g.title.uppercase(), null, null, null,
                        (Systems.byId(g.system)?.name ?: "GAME") + " · PINNED", game = g) { AppState.launchGame(g) }
                }
                return@forEach
            }
            AppsRepo.byId(id)?.let { app ->
                if (app.id in Store.gameApps) {
                    val g = AppGames.gameFor(app)
                    out += Tile("app:$id", g.title.uppercase().take(10), g.title.uppercase(), null, null, null, "ANDROID GAME", game = g) { AppState.launchGame(g) }
                    return@forEach
                }
                out += Tile("app:$id", app.displayName.uppercase().take(8), app.displayName.uppercase(), null, null, null, "ANDROID APP", app) { AppState.launchApp(app) }
            }
        }
        out += Tile("apps", "APPS", "ANDROID APPS", null, G.GRID, AppsRepo.apps.size, "EVERYTHING ELSE ON THE THOR") { AppState.push(Page.Apps) }
        out += Tile("music", "MUSIC", "MUSIC", null, G.NOTE, Music.tracks.size, "LAUNCHER JUKEBOX") { AppState.push(Page.Tunes) }
        out += Tile("stats", "STATS", "STATS & BADGES", null, G.TROPHY, Store.unlocked.size, "PLAY TIME AND ACHIEVEMENTS") { AppState.push(Page.Stats) }
        out += Tile("search", "FIND", "SEARCH", null, G.SEARCH, null, "TYPE TO FIND ANY GAME OR APP") { AppState.push(Page.Search) }
        out += Tile("config", "SETUP", "SETTINGS", null, G.GEAR, null, "THEMES, SCREENS, EMULATORS") { AppState.push(Page.Config) }
        return Store.ordered("home", out) { it.key }
    }

    fun startSort() {
        val t = tiles()
        Sorter.start("home", "home", t.map { it.key }, COLS, AppState.cursor("home").coerceIn(0, t.lastIndex))
    }

    fun onAct(a: Act): Boolean {
        if (!AppState.hasStorage) {
            if (a == Act.A) { AppState.requestStorage(); Sfx.play(Sfx.S.SELECT) }
            return a != Act.SELECT
        }
        val t = tiles()
        if (AppState.move("home", t.size, COLS, a, PER)) return true
        return when (a) {
            Act.A -> { t.getOrNull(AppState.cursor("home").coerceIn(0, t.lastIndex))?.open?.invoke(); true }
            Act.X -> {
                val tile = t.getOrNull(AppState.cursor("home"))
                when {
                    tile?.app != null -> AppMenu.open(tile.app)
                    tile?.game != null -> GameMenu.open(tile.game)
                    tile != null -> TileMenu.open(tile.key)
                }
                true
            }
            Act.Y -> { AppState.push(Page.Apps); true }
            Act.B -> true
            else -> false
        }
    }

    @Composable
    fun Grid() {
        val pal = LocalPal.current
        if (!AppState.hasStorage) {
            Notice(G.CART, "FILE ACCESS NEEDED", "Kokoro needs 'All files access' to find your ROM folders and music.", "A" to "GRANT ACCESS")
            return
        }
        val tiles = remember(Library.index, Store.favorites, Store.stats.size, Store.pinned, Store.orders, AppsRepo.apps.size, Music.tracks.size, Store.unlocked.size, Store.hidden, Folders.all, Store.gameApps) { tiles() }
        val idx = AppState.cursor("home").coerceIn(0, (tiles.size - 1).coerceAtLeast(0))
        val page = idx / PER
        val pages = (tiles.size + PER - 1) / PER
        Column(Modifier.fillMaxSize()) {
            if (Library.index.games.isEmpty() && !Library.scanning) {
                Panel(Modifier.fillMaxWidth().padding(bottom = 10.u), fill = pal.ink, cut = 8f, shadow = 0f) {
                    Tx(
                        (Library.lastError ?: "NO GAMES YET") + " · ROMS GO IN ${Store.settings.romsRoot}/<SYSTEM>/",
                        9.5f, pal.surf, spacing = 0.6f, modifier = Modifier.padding(horizontal = 10.u, vertical = 6.u),
                    )
                }
            }
            PageSlide(page, Modifier.weight(1f).fillMaxWidth()) { pg ->
                val gap = if (GridSize.per > 12) 10 else 14
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap.u)) {
                    for (r in 0 until GridSize.rows) {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap.u)) {
                            for (c in 0 until COLS) {
                                val i = pg * PER + r * COLS + c
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    tiles.getOrNull(i)?.let { HomeTile(it, i, i == idx, pal.tiles[i % pal.tiles.size]) }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.u))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Tx(if (Library.scanning) "SCANNING..." else "${Library.index.games.size} GAMES · ${Library.index.systems.size} SYSTEMS", 9f, pal.ink2, spacing = 1.5f)
                Spacer(Modifier.weight(1f))
                PagerChip(page, pages)
            }
        }
    }

    @Composable
    private fun HomeTile(t: Tile, i: Int, sel: Boolean, fill: Color) {
        val pal = LocalPal.current
        val fg = pal.on(fill)
        val held = Sorter.isHeld("home", i)
        Box(Modifier.fillMaxSize().sortable(i, held, start = { AppState.setCursor("home", i); startSort() }) {
            if (AppState.cursor("home") == i) t.open() else { AppState.setCursor("home", i); Sfx.play(Sfx.S.NAV) }
        }) {
            val st = Folders.style(t.key).let { if (t.app != null && t.app.id in Store.iconFull) it.copy(showIcon = false) else it }
            val label = st.title.ifEmpty { t.label }
            val glyph = glyphByName(st.glyph) ?: t.glyph
            if (t.game != null) {
                val img = rememberArt(t.game, Art.Kind.ICON) ?: rememberArt(t.game, Art.Kind.COVER)
                ArtTile(t.key, sel, img, t.game.title)
                if (held) Chip("MOVE", pal.ink, 9f, modifier = Modifier.align(Alignment.TopCenter).offset(0.u, (-10).u))
                return@Box
            }
            // with custom art the tile frames it exactly like a game cover: plain surface band (accent when selected), same cut and inset
            val artOn = (t.app != null && t.app.id in Store.iconFull) || (st.activeArt.isNotEmpty() && java.io.File(st.activeArt).isFile)
            val tileFill = if (artOn) (if (sel) pal.acc else pal.surf) else fill
            ShapedTile(t.key, sel, tileFill, cut = if (artOn) 12f else 14f, stroke = 2f, shadow = if (artOn) 3f else 4f) { round ->
                t.app?.let { with(Notifs) { Dot(it.pkg) } }
                val hasArt = artOn && TileArtInset(t.key, st, 12f)
                // system folders get their hardware drawing as a faint backdrop
                if (!hasArt && t.key.startsWith("sys:")) ConsoleArt.res(t.key.removePrefix("sys:"))?.let { r ->
                    ConsoleImage(r, alpha = 0.26f, tint = fg, modifier = Modifier.matchParentSize().padding(if (round) 14.u else 6.u))
                }
                val glyphOrCode: @Composable (Float) -> Unit = { sz ->
                    if (t.app != null) {
                        AppsRepo.icon(t.app)?.let { Image(it, null, Modifier.size((sz + 2f).u)) } ?: Glyph(G.GRID, pal.soft, Modifier.size((sz - 4f).u))
                    } else if (glyph != null) {
                        val gf = if (fill == pal.acc || fill == pal.ink) pal.soft else if (fill == pal.soft) pal.surf else pal.acc
                        Glyph(glyph, gf, Modifier.size(sz.u))
                    } else {
                        Tx(t.code ?: "", if ((t.code ?: "").length > 3) sz * 0.44f else sz * 0.56f, fg, head = true)
                    }
                }
                val k = GridSize.scale
                if (hasArt) {
                    // art fills the panel; icon and title float on top (each can be switched off)
                    if (st.showIcon) Box(Modifier.align(Alignment.Center).padding(bottom = 10.u)) { glyphOrCode(38f * k) }
                    if (st.showTitle) Chip(label, pal.surf, 9.5f * k.coerceAtMost(1.1f), head = true,
                        modifier = Modifier.align(if (round) Alignment.BottomCenter else Alignment.BottomStart).padding(start = if (round) 0.u else 6.u, bottom = if (round) 12.u else 6.u))
                } else if (round) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (st.showIcon) glyphOrCode(40f * k)
                        Spacer(Modifier.height(3.u))
                        if (st.showTitle) Tx(label, 10f * k, fg, head = true, maxLines = 1)
                        if (k >= 1f) t.count?.let { Tx("$it", 8f, fg) }
                    }
                } else {
                    if (k >= 0.85f) Tx("%02d".format(i + 1), 10f, fg, modifier = Modifier.align(Alignment.TopStart).padding(8.u))
                    t.count?.let { n -> Tx("$n", 9f, fg, modifier = Modifier.align(Alignment.TopEnd).padding(8.u)) }
                    if (st.showIcon) Box(Modifier.align(Alignment.Center).padding(top = 4.u, bottom = 12.u)) { glyphOrCode(50f * k) }
                    if (st.showTitle) Tx(label, 12f * k, fg, head = true, maxLines = 1, modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.u, bottom = 6.u, end = 6.u))
                }
            }
            if (held) Chip("MOVE", pal.ink, 9f, modifier = Modifier.align(Alignment.TopCenter).offset(0.u, (-10).u))
        }
    }

    @Composable
    fun Show() {
        val pal = LocalPal.current
        val tiles = tiles()
        if (!AppState.hasStorage || tiles.isEmpty()) {
            ShowcaseIdle()
            return
        }
        val idx = AppState.cursor("home").coerceIn(0, tiles.lastIndex)
        val t = tiles[idx]
        if (t.game != null) { GamesPage.GameShow(t.game); return }
        val fill = pal.tiles[idx % pal.tiles.size]
        Box(Modifier.fillMaxSize()) {
            Halftone(18, 7, 14f, 4.5f, Modifier.align(Alignment.BottomStart).offset((-6).u, 8.u))
            Sparkle(30f, pal.surf, Modifier.align(Alignment.TopEnd).padding(top = 6.u, end = 300.u))
            Sparkle(16f, pal.acc, Modifier.align(Alignment.TopEnd).padding(top = 40.u, end = 270.u))
            Row(Modifier.fillMaxSize()) {
                // big tile
                Box(Modifier.fillMaxHeight().aspectRatio(0.92f).padding(top = 10.u, bottom = 40.u, end = 26.u)) {
                    val st = Folders.style(t.key).let { if (t.app != null && t.app.id in Store.iconFull) it.copy(showIcon = false) else it }
                    val glyph = glyphByName(st.glyph) ?: t.glyph
                    val appFull = t.app != null && t.app.id in Store.iconFull
                    val artOn = appFull || (st.activeArt.isNotEmpty() && java.io.File(st.activeArt).isFile)
                    // with art: same frame as game covers and app images (plain surface band, even bevel)
                    // with art: exactly the game cover's frame (same cut, keyline, shadow and bevel)
                    val bigCut = if (artOn) 22f else 26f
                    Panel(Modifier.fillMaxSize().tap("bigtile") { t.open() }, fill = if (artOn) pal.surf else fill, cut = bigCut,
                        stroke = if (artOn) 2.4f else 3f, shadow = if (artOn) 7f else 10f) {
                        val hasArt = artOn
                        if (appFull) AppsRepo.bigIcon(t.app!!)?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().bevelled(bigCut)) }
                        else if (artOn) Box(Modifier.matchParentSize().bevelled(bigCut)) { TileArt(st) }
                        if (!hasArt) Tx("%02d".format(idx + 1), 18f, pal.on(fill), head = true, modifier = Modifier.align(Alignment.TopStart).padding(16.u))
                        if (st.showIcon) Box(Modifier.align(Alignment.Center)) {
                            if (t.app != null) {
                                AppsRepo.icon(t.app)?.let { Image(it, null, Modifier.size(180.u)) }
                            } else if (glyph != null) {
                                val gf = if (fill == pal.acc || fill == pal.ink) pal.soft else if (fill == pal.soft) pal.surf else pal.acc
                                Glyph(glyph, gf, Modifier.size(if (hasArt) 120.u else 190.u))
                            } else Tx(t.code ?: "", if ((t.code ?: "").length > 3) 74f else 96f, pal.on(fill), head = true)
                        }
                        if (st.showTitle) {
                            val label = st.title.ifEmpty { t.label }
                            if (hasArt) Chip(label, pal.surf, 16f, head = true, modifier = Modifier.align(Alignment.BottomStart).padding(16.u))
                            else Tx(label, 22f, pal.on(fill), head = true, modifier = Modifier.align(Alignment.BottomStart).padding(16.u))
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight().padding(top = 14.u)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.u)) {
                        Chip(if (t.code != null) "SYSTEM" else "COLLECTION", pal.acc, 11f)
                        Chip(t.sub, pal.surf, 11f)
                    }
                    Spacer(Modifier.height(14.u))
                    Tx(Folders.style(t.key).title.ifEmpty { t.title }, 40f, head = true, maxLines = 2)
                    Spacer(Modifier.height(10.u))
                    if (t.code != null) {
                        val sysId = t.key.removePrefix("sys:")
                        val games = Library.index.bySystem[sysId] ?: emptyList()
                        val secs = games.sumOf { Store.stat(it.id).seconds }
                        val share = if (Store.totalSeconds > 0) (secs * 12 / Store.totalSeconds).toInt() else 0
                        val sys = Systems.byId(sysId)
                        val emu = sys?.let { Emulators.byId(Emulators.chosenFor(it))?.name } ?: ""
                        Tx("${games.size} GAMES · ${fmtDuration(secs)} PLAYED · $emu", 13f, pal.ink2, spacing = 1f)
                        Spacer(Modifier.height(12.u))
                        Row(verticalAlignment = Alignment.Bottom) {
                            SegMeter(12, share.coerceIn(if (secs > 0) 1 else 0, 12), segW = 10f, segH = 26f, gap = 4f)
                            Spacer(Modifier.width(10.u))
                            Tx("PLAY SHARE", 10f, pal.ink2, spacing = 2f)
                        }
                        val last = games.filter { Store.stat(it.id).last > 0 }.maxByOrNull { Store.stat(it.id).last }
                        Spacer(Modifier.weight(1f))
                        if (last != null) LastPlayedCard(last, "LAST PLAYED") else Tx("NOTHING PLAYED HERE YET", 11f, pal.ink2, spacing = 2f)
                    } else {
                        Tx(t.count?.let { "$it ITEMS" } ?: "", 13f, pal.ink2, spacing = 1f)
                        Spacer(Modifier.weight(1f))
                        ContinueCard()
                    }
                    Spacer(Modifier.height(30.u))
                }
            }
            Barcode(140f, 18f, idx + 3, Modifier.align(Alignment.BottomEnd))
        }
    }

    @Composable
    fun ContinueCard() {
        val pal = LocalPal.current
        val recent = Library.recent().firstOrNull()
        if (recent == null) {
            Panel(fill = pal.surf, cut = 10f, shadow = 5f) {
                Row(Modifier.padding(12.u), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(G.PAD, pal.soft, Modifier.size(34.u))
                    Spacer(Modifier.width(12.u))
                    Tx("PICK A SYSTEM AND PRESS A TO PLAY", 12f, spacing = 1f)
                }
            }
        } else LastPlayedCard(recent, if (AppState.lastSession?.first == recent.id) "LAST SESSION · ${fmtDuration(AppState.lastSession!!.second)}" else "CONTINUE")
    }

    @Composable
    fun LastPlayedCard(g: Game, label: String) {
        val pal = LocalPal.current
        val art = rememberArt(g, Art.Kind.COVER)
        Panel(Modifier.fillMaxWidth(0.9f), fill = pal.surf, cut = 12f, shadow = 6f) {
            Row(Modifier.padding(10.u), verticalAlignment = Alignment.CenterVertically) {
                ArtOrPlaceholder(art, Systems.byId(g.system)?.code ?: "", "", Modifier.size(64.u), cut = 8f)
                Spacer(Modifier.width(14.u))
                Column(Modifier.weight(1f)) {
                    Chip(label, pal.acc, 9f)
                    Spacer(Modifier.height(6.u))
                    Tx(g.title.uppercase(), 16f, head = true)
                    Spacer(Modifier.height(2.u))
                    val s = Store.stat(g.id)
                    Tx("${s.plays}× · ${fmtDuration(s.seconds)} · ${fmtAgo(s.last)}", 10f, pal.ink2, spacing = 1f)
                }
            }
        }
    }
}

/** Showcase when there's nothing selected: big logo + clock. */
@Composable
fun ShowcaseIdle() {
    val pal = LocalPal.current
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Tx(AppState.clock, 120f, head = true)
            Spacer(Modifier.height(10.u))
            Chip("KOKORO · ${pal.theme}", pal.acc, 14f)
        }
        Target(140f, Modifier.align(Alignment.BottomEnd).offset(20.u, 20.u))
        Halftone(16, 6, 14f, 4.5f, Modifier.align(Alignment.BottomStart))
    }
}

/** Centered message panel for empty / permission states. */
@Composable
fun Notice(glyph: G, title: String, body: String, hint: Pair<String, String>? = null) {
    val pal = LocalPal.current
    Box(Modifier.fillMaxSize()) {
        Panel(Modifier.align(Alignment.Center).fillMaxWidth(0.86f), fill = pal.surf, cut = 16f, stroke = 2.4f, shadow = 7f) {
            Column(Modifier.padding(20.u), horizontalAlignment = Alignment.CenterHorizontally) {
                Glyph(glyph, pal.soft, Modifier.size(64.u))
                Spacer(Modifier.height(10.u))
                Tx(title, 20f, head = true, align = TextAlign.Center)
                Spacer(Modifier.height(6.u))
                Tx(body, 11f, pal.ink2, maxLines = 4, align = TextAlign.Center)
                if (hint != null) {
                    Spacer(Modifier.height(14.u))
                    Hint(hint.first, hint.second)
                }
            }
        }
    }
}

// ======================================================================
// GAMES (a system or a collection)
// ======================================================================
object GamesPage {
    private const val PER = 9

    private fun sortable(p: Page.Games) = p.col == "fav" || p.col.startsWith("sys:")

    private fun games(p: Page.Games): List<Game> {
        val base = Library.collection(p.col)
        return if (sortable(p)) Store.ordered(p.key, base) { it.id } else base
    }

    fun startSort(p: Page.Games) {
        if (!sortable(p)) { AppState.error("THIS LIST SORTS ITSELF"); return }
        val list = games(p)
        Sorter.start(p.key, p.key, list.map { it.id }, if (Folders.artGrid(p.col)) GridSize.cols else 1, AppState.cursor(p.key).coerceIn(0, (list.size - 1).coerceAtLeast(0)))
    }

    fun selected(p: Page.Games): Game? {
        val list = games(p)
        if (list.isEmpty()) return null
        return list[AppState.cursor(p.key).coerceIn(0, list.lastIndex)]
    }

    fun onAct(p: Page.Games, a: Act): Boolean {
        val list = games(p)
        if (Folders.artGrid(p.col)) {
            if (AppState.move(p.key, list.size, GridSize.cols, a, GridSize.per)) return true
        } else {
            val mapped = when (a) { Act.LEFT -> Act.L1; Act.RIGHT -> Act.R1; else -> a }
            if (AppState.move(p.key, list.size, 1, mapped, PER)) return true
        }
        val g = selected(p) ?: return false
        return when (a) {
            Act.A -> { AppState.launchGame(g); true }
            Act.Y -> {
                val on = Store.toggleFav(g.id)
                Sfx.play(Sfx.S.FAVE)
                AppState.toast(if (on) "ADDED TO FAVORITES" else "REMOVED FROM FAVORITES")
                true
            }
            Act.X -> { GameMenu.open(g); true }
            else -> false
        }
    }

    @Composable
    fun Grid(p: Page.Games) {
        val pal = LocalPal.current
        val list = games(p)
        if (list.isEmpty()) {
            when (p.col) {
                "fav" -> Notice(G.STAR, "NO FAVORITES YET", "Press Y on any game to star it.")
                "recent", "top" -> Notice(G.CLOCK, "NOTHING PLAYED YET", "Games you launch from Kokoro show up here.")
                else -> Notice(G.CART, "NO GAMES", "This folder is empty. Rescan from the START menu.")
            }
            return
        }
        if (Folders.artGrid(p.col)) { ArtGrid(p, list); return }
        val idx = AppState.cursor(p.key).coerceIn(0, list.lastIndex)
        val page = idx / PER
        val pages = (list.size + PER - 1) / PER
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.u)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Chip(Library.collectionTitle(p.col), pal.acc, 11f, head = true)
                Spacer(Modifier.width(8.u))
                Tx("${idx + 1} / ${list.size}", 10f, pal.ink2, spacing = 1f)
                Spacer(Modifier.weight(1f))
                PagerChip(page, pages)
            }
            PageSlide(page, Modifier.weight(PER.toFloat()).fillMaxWidth()) { pg ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.u)) {
            for (r in 0 until PER) {
                val i = pg * PER + r
                val g = list.getOrNull(i)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (g != null) {
                        val sel = i == idx
                        ListRow(sel, Modifier.sortable(i, Sorter.isHeld(p.key, i), start = { AppState.setCursor(p.key, i); startSort(p) }) {
                            if (AppState.cursor(p.key) == i) AppState.launchGame(g) else { AppState.setCursor(p.key, i); Sfx.play(Sfx.S.NAV) }
                        }, height = 36f) { fg ->
                            Tx("%03d".format(i + 1), 9f, fg.copy(alpha = 0.7f))
                            Spacer(Modifier.width(8.u))
                            if (Store.isFav(g.id)) {
                                Glyph(G.STAR, if (sel) pal.surf else pal.acc, Modifier.size(13.u), shadow = false)
                                Spacer(Modifier.width(6.u))
                            }
                            Tx(g.title, 13f, fg, modifier = Modifier.weight(1f))
                            if (!p.col.startsWith("sys:")) {
                                Tx(Systems.byId(g.system)?.code ?: "", 9f, fg, head = true)
                                Spacer(Modifier.width(8.u))
                            }
                            val st = Store.stat(g.id)
                            if (st.plays > 0) Tx("${st.plays}×", 9f, fg)
                        }
                    }
                }
            }
            }
            }
        }
    }

    /** Grid mode: every game's icon art (box art if there's no icon) filling the theme's tile shape. */
    @Composable
    private fun ArtGrid(p: Page.Games, list: List<Game>) {
        val pal = LocalPal.current
        val cols = GridSize.cols
        val per = GridSize.per
        val idx = AppState.cursor(p.key).coerceIn(0, list.lastIndex)
        val page = idx / per
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.u)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Chip(Library.collectionTitle(p.col), pal.acc, 11f, head = true)
                Spacer(Modifier.width(8.u))
                Tx("${idx + 1} / ${list.size}", 10f, pal.ink2, spacing = 1f)
                Spacer(Modifier.weight(1f))
                PagerChip(page, (list.size + per - 1) / per)
            }
            PageSlide(page, Modifier.weight(1f).fillMaxWidth()) { pg ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                    for (r in 0 until GridSize.rows) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                        for (c in 0 until cols) {
                            val i = pg * per + r * cols + c
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                list.getOrNull(i)?.let { g ->
                                    val img = rememberArt(g, Art.Kind.ICON) ?: rememberArt(g, Art.Kind.COVER)
                                    ArtTile("game:" + g.id, i == idx, img, g.title,
                                        Modifier.sortable(i, Sorter.isHeld(p.key, i), start = { AppState.setCursor(p.key, i); startSort(p) }) {
                                            if (AppState.cursor(p.key) == i) AppState.launchGame(g) else { AppState.setCursor(p.key, i); Sfx.play(Sfx.S.NAV) }
                                        })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Looping, muted gameplay clip when one exists, otherwise the screenshot — always filling the frame. */
    @Composable
    private fun GameMedia(g: Game, shot: ImageBitmap?, modifier: Modifier) {
        val pal = LocalPal.current
        val video = remember(g.id, Art.version, Perf.lite) { if (Perf.lite) null else Art.findVideo(g) }
        var playing by remember(g.id, Art.version) { mutableStateOf(false) }
        Panel(modifier.tap("media") { GameMenu.open(g) }, fill = pal.ink, cut = 14f, stroke = 2.4f, shadow = 7f) {
            val clip = Modifier.fillMaxSize().bevelled(14f)
            if (shot != null) Image(shot, null, contentScale = ContentScale.Crop, modifier = clip)
            else Box(clip) { Glyph(G.PAD, pal.ink2, Modifier.align(Alignment.Center).size(46.u), shadow = false) }
            if (video != null) {
                Box(clip.graphicsLayer { alpha = if (playing) 1f else 0f }) { LoopVideo(video.absolutePath, onReady = { playing = it }) }
            }
            if (video != null) Chip(if (playing) "PLAYING" else "VIDEO", pal.acc, 8f, modifier = Modifier.align(Alignment.TopStart).padding(8.u))
        }
    }

    @Composable
    fun Show(p: Page.Games) {
        val g = selected(p)
        if (g == null) {
            ShowcaseIdle()
            return
        }
        GameShow(g)
    }

    /** The big game showcase (used by system lists, collections and folders). */
    @Composable
    fun GameShow(g: Game) {
        val pal = LocalPal.current
        val sys = Systems.byId(g.system)
        val cover = rememberArt(g, Art.Kind.COVER)
        val shot = rememberArt(g, Art.Kind.SHOT)
        val st = Store.stat(g.id)
        val emu = sys?.let { Emulators.byId(Emulators.chosenFor(it)) }
        val isApp = g.system == AppGames.SYSTEM
        val installed = isApp || (emu?.let { Emulators.installedPackage(App.instance, it) != null } ?: false)
        Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxHeight().aspectRatio(0.8f).zIndex(1f)) {
                    ArtOrPlaceholder(
                        cover ?: shot, sys?.code ?: "", g.title,
                        Modifier.fillMaxSize().padding(top = 8.u, bottom = 14.u, end = 10.u).tap("cover") { GameMenu.open(g) },
                        cut = 22f, fit = false,
                    )
                    // frameless animated art hanging off the cover's bottom-right corner
                    rememberGif(g)?.let { gif ->
                        AnimatedArt(gif, Modifier.align(Alignment.BottomEnd).offset(46.u, 16.u).size(150.u))
                    }
                }
                Spacer(Modifier.width(26.u))
                Column(Modifier.weight(1f).fillMaxHeight().padding(top = 10.u)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.u), verticalAlignment = Alignment.CenterVertically) {
                        Chip(sys?.code ?: "?", pal.acc, 12f, head = true)
                        Chip(sys?.name ?: "", pal.surf, 10f)
                        if (Store.isFav(g.id)) Glyph(G.STAR, pal.acc, Modifier.size(22.u))
                    }
                    Spacer(Modifier.height(14.u))
                    Tx(g.title.uppercase(), 30f, head = true, maxLines = 2)
                    Spacer(Modifier.height(10.u))
                    Row(horizontalArrangement = Arrangement.spacedBy(20.u)) {
                        StatBlock("PLAYED", "${st.plays}×")
                        StatBlock("TIME", fmtDuration(st.seconds))
                        StatBlock("LAST", fmtAgo(st.last))
                    }
                    Spacer(Modifier.height(12.u))
                    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                            // the game's logo floats in the space between the cover and the video
                            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.u, vertical = 6.u), contentAlignment = Alignment.Center) {
                                rememberArt(g, Art.Kind.LOGO)?.let { FloatingLogo(it, Modifier.fillMaxSize()) }
                            }
                            Chip(if (isApp) "ANDROID GAME" else (emu?.name ?: "NO EMULATOR") + (if (emu?.mode == LaunchMode.RETROARCH) " · ${sys?.core?.uppercase() ?: ""}" else ""), if (installed) pal.surf else pal.ink, 9f)
                            if (!installed) Tx("NOT INSTALLED · X TO CHANGE", 8f, pal.acc, spacing = 1f)
                            Panel(Modifier.tap("play") { AppState.launchGame(g) }, fill = pal.acc, stroke = 2.6f, shadow = 7f, shape = Pill) {
                                Row(Modifier.padding(horizontal = 16.u, vertical = 9.u), verticalAlignment = Alignment.CenterVertically) {
                                    KeyBadge("A", 18f)
                                    Spacer(Modifier.width(8.u))
                                    Tx("PLAY", 22f, pal.on(pal.acc), head = true)
                                }
                            }
                        }
                        Spacer(Modifier.width(12.u))
                        // gameplay video (or screenshot), big, bottom-right
                        GameMedia(g, shot, Modifier.fillMaxHeight().aspectRatio(4f / 3f).padding(bottom = 4.u))
                    }
                    Spacer(Modifier.height(16.u))
                }
            }
        }
    }

    @Composable
    fun StatBlock(label: String, value: String) {
        val pal = LocalPal.current
        Column {
            Tx(label, 9f, pal.ink2, spacing = 2f)
            Spacer(Modifier.height(2.u))
            Tx(value, 18f, head = true)
        }
    }
}
