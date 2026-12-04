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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Every art slot a game has, filled from your own files: box art, grid icon, hero background, logo,
 * screenshot, GIF, gameplay video, jingle. Same slots iiDB fills — works for ROMs and Android games alike.
 */
object FileArt {
    var game by mutableStateOf<Game?>(null)
        private set
    /** Set when the menu is for an Android app (adds icon / full-image controls). */
    var app by mutableStateOf<AppEntry?>(null)
        private set
    var idx by mutableIntStateOf(0)

    /** One row of the menu: [state] is shown on the right, A runs [press], X runs [clear]. */
    private class FRow(val label: String, val state: () -> String, val press: () -> Unit, val clear: (() -> Unit)? = null)

    private class Slot(val label: String, val t: Scraper.T, val mimes: Array<String>, val find: (Game) -> File?)

    private val slots = listOf(
        Slot("BOX ART", Scraper.T.BOX, arrayOf("image/*")) { Art.find(it, Art.Kind.COVER) },
        Slot("GRID ICON", Scraper.T.ICON, arrayOf("image/*")) { Art.find(it, Art.Kind.ICON) },
        Slot("BACKGROUND (HERO)", Scraper.T.HERO, arrayOf("image/*")) { Art.find(it, Art.Kind.HERO) },
        Slot("LOGO", Scraper.T.LOGO, arrayOf("image/*")) { Art.find(it, Art.Kind.LOGO) },
        Slot("SCREENSHOT", Scraper.T.SNAP, arrayOf("image/*")) { Art.find(it, Art.Kind.SHOT) },
        Slot("GIF", Scraper.T.GIF, arrayOf("image/gif", "image/webp", "image/*")) { Extras.gif(it) },
        Slot("GAMEPLAY VIDEO", Scraper.T.VIDEO, arrayOf("video/*")) { Art.findVideo(it) },
        Slot("JINGLE", Scraper.T.JINGLE, arrayOf("audio/*")) { Extras.jingle(it) },
    )

    val isOpen get() = game != null || app != null

    fun open(g: Game) { game = g; app = AppGames.appOf(g); idx = 0; Sfx.play(Sfx.S.SELECT) }

    /** Images for an app: game slots too if it's treated as a game. */
    fun openApp(a: AppEntry) { app = a; game = if (a.id in Store.gameApps) AppGames.gameFor(a) else null; idx = 0; Sfx.play(Sfx.S.SELECT) }

    fun close() { game = null; app = null; Sfx.play(Sfx.S.BACK) }

    private fun rows(have: Set<Int>): List<FRow> {
        val out = ArrayList<FRow>()
        val a = app
        if (a != null) {
            val key = "app:" + a.id
            val st = Folders.style(key)
            out += FRow("APP ICON", { if (a.id in Store.appIcons) "CUSTOM" else "ANDROID" }, { AppState.pickIcon(a) }) {
                Store.setAppIcon(a.id, null); AppState.toast("ICON RESET")
            }
            out += FRow("FULL IMAGE", { if (st.art.isNotEmpty()) "SET" else "—" }, { AppState.pickTileArt(key, hideIcon = true) }) {
                Folders.setStyle(key) { it.copy(art = "", showIcon = true) }; AppState.toast("FULL IMAGE REMOVED")
            }
            out += FRow("APP ICON AS FULL IMAGE", { if (a.id in Store.iconFull) "ON" else "OFF" }, {
                val on = Store.toggleIconFull(a.id); Sfx.play(Sfx.S.TOGGLE); AppState.toast(if (on) "ICON FILLS THE TILE" else "ICON BACK TO NORMAL")
            })
            out += FRow("SHOW FULL IMAGE", { if (st.artOn) "ON" else "OFF" }, {
                if (st.art.isEmpty()) AppState.error("PICK A FULL IMAGE FIRST") else { Folders.setStyle(key) { it.copy(artOn = !it.artOn) }; Sfx.play(Sfx.S.TOGGLE) }
            })
            out += FRow("ICON LOOK", { IconFx.names[(Store.iconFx[a.id] ?: 0).coerceIn(0, 3)] }, {
                Store.setIconFx(a.id, ((Store.iconFx[a.id] ?: 0) + 1) % 4); Sfx.play(Sfx.S.TOGGLE)
            }) { Store.setIconFx(a.id, 0); AppState.toast("ICON LOOK: AUTO") }
            out += FRow("ICON ON TOP OF IMAGE", { if (st.showIcon) "ON" else "OFF" }, { Folders.setStyle(key) { it.copy(showIcon = !it.showIcon) }; Sfx.play(Sfx.S.TOGGLE) })
        }
        val g = game
        if (g != null) slots.forEachIndexed { i, sl ->
            out += FRow(sl.label, { if (i in have) "SET" else "—" }, { pick(g, sl) }) { remove(g, sl) }
        }
        return out
    }

    private fun ext(mime: String, fallback: String): String = when {
        "png" in mime -> "png"; "jpeg" in mime || "jpg" in mime -> "jpg"; "webp" in mime -> "webp"; "gif" in mime -> "gif"
        "mp4" in mime -> "mp4"; "webm" in mime -> "webm"; "matroska" in mime -> "mkv"
        "mpeg" in mime || "mp3" in mime -> "mp3"; "ogg" in mime -> "ogg"; "wav" in mime -> "wav"; "aac" in mime || "m4a" in mime || "mp4a" in mime -> "m4a"
        else -> fallback
    }

    private fun pick(g: Game, s: Slot) {
        AppState.pickFile(s.mimes) { uri ->
            val ctx = AppState.activityRef?.get() ?: App.instance
            val mime = ctx.contentResolver.getType(uri) ?: ""
            val fallback = when (s.t) { Scraper.T.VIDEO -> "mp4"; Scraper.T.JINGLE -> "mp3"; Scraper.T.GIF -> "gif"; else -> "png" }
            val dest = File(File(g.sysDir, s.t.dir), g.base + "." + ext(mime, fallback))
            AppState.importRaw(uri, dest) { ok ->
                if (ok) { Sfx.play(Sfx.S.FAVE); AppState.toast("${s.label} SET") } else AppState.error("COULDN'T SAVE THAT FILE")
            }
        }
    }

    private fun remove(g: Game, s: Slot) {
        val f = s.find(g) ?: run { AppState.error("NOTHING TO REMOVE"); return }
        if (f.delete()) { Art.clear(); Sfx.play(Sfx.S.BACK); AppState.toast("${s.label} REMOVED") }
    }

    private var lastHave: Set<Int> = emptySet()

    fun onAct(a: Act) {
        if (!isOpen) return
        val r = rows(lastHave)
        when (a) {
            Act.UP -> if (idx > 0) { idx--; Sfx.play(Sfx.S.NAV) }
            Act.DOWN -> if (idx < r.size) { idx++; Sfx.play(Sfx.S.NAV) }
            Act.A -> if (idx >= r.size) close() else r[idx].press()
            Act.X -> r.getOrNull(idx)?.clear?.invoke()
            Act.B -> close()
            else -> {}
        }
    }

    @Composable
    fun View() {
        val pal = LocalPal.current
        if (!isOpen) return
        val g = game
        // which game slots are filled (re-checked whenever art changes)
        val have = produceState(emptySet<Int>(), g?.id, Art.version) {
            value = if (g == null) emptySet() else withContext(Dispatchers.IO) { slots.indices.filter { slots[it].find(g) != null }.toSet() }
        }.value
        lastHave = have
        val r = rows(have)
        val title = g?.title ?: app?.displayName ?: ""
        Box(Modifier.fillMaxSize()) {
            Dim()
            Panel(Modifier.align(Alignment.Center).width(380.u), fill = pal.surf, cut = 16f, stroke = 2.4f, shadow = 7f) {
                Column(Modifier.padding(14.u), verticalArrangement = Arrangement.spacedBy(4.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip(if (g != null) "ART & IMAGES" else "APP IMAGES", pal.acc, 11f, head = true)
                        Spacer(Modifier.width(8.u))
                        Tx(title.uppercase(), 11f, maxLines = 1, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(2.u))
                    val all = r.map { it.label to it.state() } + ("DONE" to "")
                    val start = (idx - 9).coerceAtLeast(0)
                    all.withIndex().drop(start).take(11).forEach { (i, row) ->
                        val sel = i == idx
                        ListRow(sel, Modifier.tap("fa$i") { idx = i; onAct(Act.A) }, height = 26f) { fg ->
                            val v = row.second
                            Glyph(if (i == r.size) G.HEART else if (v == "SET" || v == "ON" || v == "CUSTOM") G.STAR else G.PLUS, if (sel) pal.surf else pal.soft, Modifier.size(15.u), shadow = false)
                            Spacer(Modifier.width(10.u))
                            Tx(row.first, 11.5f, fg, spacing = 1f, modifier = Modifier.weight(1f))
                            if (v.isNotEmpty()) Tx(v, 10f, fg, head = true)
                        }
                    }
                    Spacer(Modifier.height(2.u))
                    Row { Hint("A", "PICK / TOGGLE"); Spacer(Modifier.width(12.u)); Hint("X", "REMOVE") }
                }
            }
        }
    }
}
