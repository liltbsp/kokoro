package com.themerchdept.kokoro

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
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ======================================================================
// Tile art (full-panel custom images for home tiles)
// ======================================================================
@Composable
fun rememberFileImage(path: String, maxPx: Int = 720): ImageBitmap? =
    produceState<ImageBitmap?>(null, path, Art.version) {
        value = if (path.isEmpty()) null else withContext(Dispatchers.IO) {
            runCatching {
                val b = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(path, b)
                var s = 1
                while (b.outWidth / (s * 2) >= maxPx || b.outHeight / (s * 2) >= maxPx) s *= 2
                android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
            }.getOrNull()
        }
    }.value

/** Draws a tile's custom art filling the whole panel (animated if it's a GIF). Returns true if it drew something. */
@Composable
fun BoxScope.TileArt(style: TileStyle): Boolean {
    if (style.activeArt.isEmpty()) return false
    val f = File(style.activeArt)
    if (!f.isFile) return false
    if (f.extension.lowercase() in setOf("gif", "webp")) {
        AnimatedArt(f, Modifier.matchParentSize(), crop = true)
        return true
    }
    val raw = rememberFileImage(style.activeArt) ?: return true
    val img = androidx.compose.runtime.remember(raw) { trimClearCorners(raw) }
    Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
    return true
}

/**
 * Art that comes with its own rounded or cut corners (see-through) would let the frame's fill peek out
 * around KOKORO's bevel. Walk in from each corner along the diagonal until the picture is solid, and trim
 * that much off every side, so the frame's own bevel is the only corner shape you see.
 */
fun trimClearCorners(img: androidx.compose.ui.graphics.ImageBitmap): androidx.compose.ui.graphics.ImageBitmap {
  return runCatching {
    val b = img.asAndroidBitmap()
    val w = b.width
    val h = b.height
    if (w < 16 || h < 16 || !b.hasAlpha()) return@runCatching img
    val max = minOf(w, h) * 15 / 100
    fun solid(x: Int, y: Int) = (b.getPixel(x, y) ushr 24) >= 200
    fun depth(sx: Int, sy: Int, dx: Int, dy: Int): Int {
        var i = 0
        while (i < max && !solid(sx + dx * i, sy + dy * i)) i++
        return i
    }
    val t = maxOf(depth(0, 0, 1, 1), depth(w - 1, 0, -1, 1), depth(0, h - 1, 1, -1), depth(w - 1, h - 1, -1, -1))
    if (t == 0 || t >= max) return@runCatching img
    val k = t + 1
    android.graphics.Bitmap.createBitmap(b, k, k, w - 2 * k, h - 2 * k).asImageBitmap()
  }.getOrDefault(img)
}

fun glyphByName(n: String): G? = G.entries.firstOrNull { it.name == n }

// ======================================================================
// A folder's contents (games and apps mixed, or a smart folder)
// ======================================================================
object FolderPage {
    private val COLS get() = GridSize.cols
    private val PER get() = GridSize.per

    fun items(p: Page.Folder): List<FItem> = Folders.byId(p.id)?.let { Folders.contents(it) } ?: emptyList()

    fun selected(p: Page.Folder): FItem? = items(p).getOrNull(AppState.cursor(p.key))

    fun selectedGame(p: Page.Folder): Game? = (selected(p) as? FItem.GameItem)?.game

    fun startSort(p: Page.Folder) {
        val f = Folders.byId(p.id) ?: return
        if (f.smart) { AppState.error("SMART FOLDERS SORT THEMSELVES"); return }
        val list = items(p)
        Sorter.start(f.key, p.key, list.map { it.key }, COLS, AppState.cursor(p.key).coerceIn(0, (list.size - 1).coerceAtLeast(0)))
    }

    private fun open(it: FItem) = when (it) {
        is FItem.GameItem -> AppState.launchGame(it.game)
        is FItem.AppItem -> AppState.launchApp(it.app)
    }

    fun onAct(p: Page.Folder, a: Act): Boolean {
        val list = items(p)
        if (AppState.move(p.key, list.size, COLS, a, PER)) return true
        return when (a) {
            Act.A -> { list.getOrNull(AppState.cursor(p.key))?.let { open(it) }; true }
            Act.X -> {
                when (val it = list.getOrNull(AppState.cursor(p.key))) {
                    is FItem.GameItem -> GameMenu.open(it.game)
                    is FItem.AppItem -> AppMenu.open(it.app)
                    null -> {}
                }
                true
            }
            Act.Y -> { TileMenu.open("fold:" + p.id); true }
            else -> false
        }
    }

    @Composable
    fun Grid(p: Page.Folder) {
        val pal = LocalPal.current
        val f = Folders.byId(p.id)
        if (f == null) { Notice(G.FOLDER, "FOLDER GONE", "This folder was deleted."); return }
        val list = items(p)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.u)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip(f.name, pal.acc, 11f, head = true)
                Spacer(Modifier.width(8.u))
                Tx(if (f.smart) "SMART · " + Folders.ruleSummary(f.rule) else "${list.size} ITEMS", 9f, pal.ink2, spacing = 1f, maxLines = 1, modifier = Modifier.weight(1f))
            }
            if (list.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (f.smart) Notice(G.SPARKLE, "NOTHING MATCHES YET", "Press Y to change what this smart folder collects.")
                    else Notice(G.FOLDER, "EMPTY FOLDER", "On any game or app press X → FOLDERS to put it here. Y edits this folder.")
                }
                return@Column
            }
            val idx = AppState.cursor(p.key).coerceIn(0, list.lastIndex)
            val page = idx / PER
            PageSlide(page, Modifier.weight(1f).fillMaxWidth()) { pg ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.u)) {
                    for (r in 0 until GridSize.rows) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u)) {
                        for (c in 0 until COLS) {
                            val i = pg * PER + r * COLS + c
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                list.getOrNull(i)?.let { item -> ItemTile(p, f, item, i, i == idx) }
                            }
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Hint("Y", "EDIT FOLDER")
                Spacer(Modifier.weight(1f))
                PagerChip(page, (list.size + PER - 1) / PER)
            }
        }
    }

    @Composable
    private fun ItemTile(p: Page.Folder, f: KFolder, item: FItem, i: Int, sel: Boolean) {
        val pal = LocalPal.current
        val fill = if (sel) pal.acc else pal.surf
        Box(Modifier.fillMaxSize().sortable(i, Sorter.isHeld(p.key, i), start = { AppState.setCursor(p.key, i); startSort(p) }) {
            if (AppState.cursor(p.key) == i) open(item) else { AppState.setCursor(p.key, i); Sfx.play(Sfx.S.NAV) }
        }) {
            if (Folders.artGrid(f.key)) {
                // art grid: icon art (or the app icon) filling the tile shape, nothing on top
                val img = when (item) {
                    is FItem.GameItem -> rememberArt(item.game, Art.Kind.ICON) ?: rememberArt(item.game, Art.Kind.COVER)
                    is FItem.AppItem -> AppsRepo.icon(item.app)
                }
                ArtTile(item.key, sel, img, when (item) { is FItem.GameItem -> item.game.title; is FItem.AppItem -> item.app.displayName })
                return@Box
            }
            ShapedTile(item.key, sel, fill, cut = 12f, stroke = 1.8f, shadow = 3f) { round ->
                when (item) {
                    is FItem.GameItem -> {
                        val cover = rememberArt(item.game, Art.Kind.COVER)
                        if (cover != null) Image(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().padding(4.u).clip(innerTileShape(item.key, 12f)))
                        else Column(Modifier.align(Alignment.Center).padding(8.u), horizontalAlignment = Alignment.CenterHorizontally) {
                            Tx(Systems.byId(item.game.system)?.code ?: "", 14f, pal.on(fill), head = true)
                            Tx(item.game.title.uppercase(), 8f, pal.on(fill), maxLines = 2, align = TextAlign.Center)
                        }
                    }
                    is FItem.AppItem -> {
                        if (TileArtInset(item.key, Folders.style("app:" + item.app.id), 12f)) { with(Notifs) { Dot(item.app.pkg) }; return@ShapedTile }
                        Column(Modifier.fillMaxSize().padding(if (round) 14.u else 8.u), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            AppsRepo.icon(item.app)?.let { Image(it, null, Modifier.size(42.u)) } ?: Glyph(G.GRID, pal.soft, Modifier.size(36.u))
                            Spacer(Modifier.height(4.u))
                            Tx(item.app.displayName.uppercase(), 8.5f, pal.on(fill), maxLines = 1, align = TextAlign.Center)
                        }
                        with(Notifs) { Dot(item.app.pkg) }
                    }
                }
            }
        }
    }

    @Composable
    fun Show(p: Page.Folder) {
        val pal = LocalPal.current
        when (val it = selected(p)) {
            is FItem.GameItem -> GamesPage.GameShow(it.game)
            is FItem.AppItem -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Panel(Modifier.fillMaxHeight().aspectRatio(0.92f).padding(top = 10.u, bottom = 40.u, end = 26.u), fill = pal.acc, cut = 26f, stroke = 3f, shadow = 10f) {
                    AppsRepo.icon(it.app)?.let { ic -> Image(ic, null, Modifier.align(Alignment.Center).size(180.u)) }
                }
                Column(Modifier.weight(1f)) {
                    Chip("APP", pal.surf, 11f)
                    Spacer(Modifier.height(12.u))
                    Tx(it.app.displayName.uppercase(), 40f, head = true, maxLines = 2)
                }
            }
            null -> ShowcaseIdle()
        }
    }
}

// ======================================================================
// Add/remove a game or app to folders
// ======================================================================
object FolderPicker {
    var item by mutableStateOf<String?>(null)
        private set
    var idx by mutableIntStateOf(0)

    val isOpen get() = item != null
    private fun manual() = Folders.all.filter { !it.smart }

    fun open(itemKey: String) { item = itemKey; idx = 0; Sfx.play(Sfx.S.SELECT) }
    fun close() { item = null; Sfx.play(Sfx.S.BACK) }

    private fun press() {
        val key = item ?: return
        val list = manual()
        if (idx == list.size) {
            AppState.prompt("NEW FOLDER NAME") { name ->
                val f = Folders.create(name, smart = false)
                Folders.toggleItem(f.id, key)
                Sfx.play(Sfx.S.FAVE)
                AppState.toast("ADDED TO ${f.name}")
            }
            return
        }
        val f = list.getOrNull(idx) ?: return
        val added = Folders.toggleItem(f.id, key)
        Sfx.play(if (added) Sfx.S.FAVE else Sfx.S.BACK)
        AppState.toast(if (added) "ADDED TO ${f.name}" else "REMOVED FROM ${f.name}")
    }

    fun onAct(a: Act) {
        val n = manual().size + 1
        when (a) {
            Act.UP -> if (idx > 0) { idx--; Sfx.play(Sfx.S.NAV) }
            Act.DOWN -> if (idx < n - 1) { idx++; Sfx.play(Sfx.S.NAV) }
            Act.A -> press()
            Act.B, Act.X -> close()
            else -> {}
        }
    }

    @Composable
    fun View() {
        val pal = LocalPal.current
        val key = item ?: return
        val list = manual()
        Box(Modifier.fillMaxSize()) {
            Dim()
            Panel(Modifier.align(Alignment.Center).width(340.u), fill = pal.surf, cut = 16f, stroke = 2.4f, shadow = 7f) {
                Column(Modifier.padding(16.u), verticalArrangement = Arrangement.spacedBy(6.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Glyph(G.FOLDER, pal.acc, Modifier.size(22.u))
                        Spacer(Modifier.width(8.u))
                        Chip("FOLDERS", pal.acc, 11f, head = true)
                    }
                    Spacer(Modifier.height(4.u))
                    val start = (idx - 6).coerceAtLeast(0)
                    (list.map { it.name to (key in it.items) } + ("+ NEW FOLDER" to false)).withIndex().drop(start).take(8).forEach { (i, row) ->
                        val sel = i == idx
                        ListRow(sel, Modifier.tap("fp$i") { idx = i; press() }, height = 30f) { fg ->
                            Glyph(if (i == list.size) G.PLUS else G.FOLDER, if (sel) pal.surf else pal.soft, Modifier.size(18.u), shadow = false)
                            Spacer(Modifier.width(10.u))
                            Tx(row.first, 12f, fg, spacing = 1f, modifier = Modifier.weight(1f), maxLines = 1)
                            if (row.second) Chip("IN", if (sel) pal.surf else pal.acc, 8f)
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// Options for any home tile: art, title/icon on/off, rename, smart rules, delete, new folders
// ======================================================================
object TileMenu {
    var key by mutableStateOf<String?>(null)
        private set
    var idx by mutableIntStateOf(0)
    private var armedDelete = false

    val isOpen get() = key != null

    fun open(k: String) { key = k; idx = 0; armedDelete = false; Sfx.play(Sfx.S.SELECT) }
    fun close() { key = null; Sfx.play(Sfx.S.BACK) }

    private class TRow(val label: String, val value: () -> String = { "" }, val change: ((Int) -> Unit)? = null, val press: (() -> Unit)? = null)

    private fun folder(): KFolder? = key?.takeIf { it.startsWith("fold:") }?.let { Folders.byId(it.removePrefix("fold:")) }

    private fun rows(): List<TRow> {
        val k = key ?: return emptyList()
        val st = Folders.style(k)
        val f = folder()
        val out = ArrayList<TRow>()
        out += TRow("ART FROM FILE", press = { close(); AppState.pickTileArt(k) })
        if (st.art.isNotEmpty()) out += TRow("REMOVE ART", press = { Folders.setStyle(k) { it.copy(art = "") }; Sfx.play(Sfx.S.BACK) })
        out += TRow("SHOW TITLE", { if (st.showTitle) "ON" else "OFF" }, change = { Folders.setStyle(k) { it.copy(showTitle = !it.showTitle) } })
        out += TRow("SHOW ICON", { if (st.showIcon) "ON" else "OFF" }, change = { Folders.setStyle(k) { it.copy(showIcon = !it.showIcon) } })
        val glyphs = listOf("") + G.entries.map { it.name }
        out += TRow("ICON", { st.glyph.ifEmpty { "DEFAULT" } }, change = { d ->
            Folders.setStyle(k) { s -> s.copy(glyph = glyphs[(glyphs.indexOf(s.glyph).coerceAtLeast(0) + d).mod(glyphs.size)]) }
        })
        out += TRow("RENAME", { (f?.name ?: st.title).take(14) }, press = {
            AppState.prompt("TILE NAME", f?.name ?: st.title) { name ->
                if (f != null) Folders.update(f.id) { it.copy(name = name.trim().uppercase().ifEmpty { it.name }) }
                else Folders.setStyle(k) { it.copy(title = name.trim().uppercase()) }
            }
        })
        if (f != null && f.smart) {
            val systems = listOf("") + Library.index.systems.map { it.id }
            out += TRow("SYSTEM", { if (f.rule.system.isEmpty()) "ALL" else Systems.byId(f.rule.system)?.code ?: f.rule.system }, change = { d ->
                Folders.update(f.id) { it.copy(rule = it.rule.copy(system = systems[(systems.indexOf(it.rule.system).coerceAtLeast(0) + d).mod(systems.size)])) }
            })
            out += TRow("COLLECT", { SmartRule.filters[f.rule.filter] }, change = { d ->
                Folders.update(f.id) { it.copy(rule = it.rule.copy(filter = (it.rule.filter + d).mod(SmartRule.filters.size))) }
            })
            out += TRow("SORT", { SmartRule.sorts[f.rule.sort] }, change = { d ->
                Folders.update(f.id) { it.copy(rule = it.rule.copy(sort = (it.rule.sort + d).mod(SmartRule.sorts.size))) }
            })
            out += TRow("NAME CONTAINS", { f.rule.query.ifEmpty { "ANY" }.uppercase().take(12) }, press = {
                AppState.prompt("ONLY GAMES WHOSE NAME CONTAINS", f.rule.query) { q -> Folders.update(f.id) { it.copy(rule = it.rule.copy(query = q.trim())) } }
            })
        }
        if (f != null || k.startsWith("sys:") || k in setOf("fav", "recent", "top")) {
            val views = listOf("DEFAULT", if (f != null) "LABELLED" else "LIST", "ART GRID")
            out += TRow("VIEW", { views[st.view.coerceIn(0, 2)] }, change = { d -> Folders.setStyle(k) { it.copy(view = (it.view + d).mod(3)) } })
        }
        out += TRow("RESET LOOK", press = { Folders.setStyle(k) { TileStyle() }; Sfx.play(Sfx.S.BACK); AppState.toast("TILE RESET") })
        if (f != null) out += TRow("DELETE FOLDER", { if (armedDelete) "PRESS A AGAIN" else "" }, press = {
            if (!armedDelete) { armedDelete = true; Sfx.play(Sfx.S.ERROR) } else {
                Folders.delete(f.id); key = null
                if (AppState.page == Page.Folder(f.id)) AppState.back()
                AppState.toast("FOLDER DELETED")
            }
        })
        out += TRow("NEW FOLDER", press = { newFolder(false) })
        out += TRow("NEW SMART FOLDER", press = { newFolder(true) })
        return out
    }

    fun newFolder(smart: Boolean) {
        key = null
        AppState.prompt(if (smart) "SMART FOLDER NAME" else "NEW FOLDER NAME") { name ->
            val f = Folders.create(name, smart)
            Sfx.play(Sfx.S.FAVE)
            AppState.toast(if (smart) "SMART FOLDER MADE · Y INSIDE IT TO SET RULES" else "FOLDER MADE · X ON GAMES/APPS → FOLDERS")
            if (smart) { AppState.push(Page.Folder(f.id)); open(f.key) }
        }
    }

    fun onAct(a: Act) {
        val r = rows()
        if (r.isEmpty()) { key = null; return }
        idx = idx.coerceIn(0, r.lastIndex)
        val row = r[idx]
        when (a) {
            Act.UP -> if (idx > 0) { idx--; armedDelete = false; Sfx.play(Sfx.S.NAV) }
            Act.DOWN -> if (idx < r.lastIndex) { idx++; armedDelete = false; Sfx.play(Sfx.S.NAV) }
            Act.LEFT -> row.change?.let { it(-1); Sfx.play(Sfx.S.TOGGLE) }
            Act.RIGHT -> row.change?.let { it(1); Sfx.play(Sfx.S.TOGGLE) }
            Act.A -> when {
                row.press != null -> row.press.invoke()
                row.change != null -> { row.change.invoke(1); Sfx.play(Sfx.S.TOGGLE) }
            }
            Act.B, Act.X, Act.Y -> close()
            else -> {}
        }
    }

    @Composable
    fun View() {
        val pal = LocalPal.current
        val k = key ?: return
        val r = rows()
        val title = folder()?.name ?: HomePage.tiles().firstOrNull { it.key == k }?.title ?: "TILE"
        Box(Modifier.fillMaxSize()) {
            Dim()
            Panel(Modifier.align(Alignment.Center).width(360.u), fill = pal.surf, cut = 16f, stroke = 2.4f, shadow = 7f) {
                Column(Modifier.padding(16.u), verticalArrangement = Arrangement.spacedBy(5.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip("TILE", pal.acc, 11f, head = true)
                        Spacer(Modifier.width(8.u))
                        Tx(title.uppercase(), 12f, maxLines = 1, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(4.u))
                    val start = (idx - 8).coerceAtLeast(0)
                    r.withIndex().drop(start).take(10).forEach { (i, row) ->
                        val sel = i == idx
                        ListRow(sel, Modifier.tap("tm$i") { idx = i; onAct(Act.A) }, height = 28f) { fg ->
                            Tx(row.label, 11.5f, fg, spacing = 1f, modifier = Modifier.weight(1f))
                            val v = row.value()
                            if (v.isNotEmpty()) {
                                if (row.change != null) Arrow(true, 7f, fg)
                                Spacer(Modifier.width(6.u))
                                Tx(v, 10.5f, fg, head = true)
                                Spacer(Modifier.width(6.u))
                                if (row.change != null) Arrow(false, 7f, fg)
                            }
                        }
                    }
                }
            }
        }
    }
}
