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
    var idx by mutableIntStateOf(0)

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

    val isOpen get() = game != null

    fun open(g: Game) { game = g; idx = 0; Sfx.play(Sfx.S.SELECT) }
    fun close() { game = null; Sfx.play(Sfx.S.BACK) }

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

    fun onAct(a: Act) {
        val g = game ?: return
        when (a) {
            Act.UP -> if (idx > 0) { idx--; Sfx.play(Sfx.S.NAV) }
            Act.DOWN -> if (idx < slots.size) { idx++; Sfx.play(Sfx.S.NAV) }
            Act.A -> if (idx == slots.size) close() else pick(g, slots[idx])
            Act.X -> slots.getOrNull(idx)?.let { remove(g, it) }
            Act.B -> close()
            else -> {}
        }
    }

    @Composable
    fun View() {
        val pal = LocalPal.current
        val g = game ?: return
        // which slots are filled (re-checked whenever art changes)
        val have = produceState(emptySet<Int>(), g.id, Art.version) {
            value = withContext(Dispatchers.IO) { slots.indices.filter { slots[it].find(g) != null }.toSet() }
        }.value
        Box(Modifier.fillMaxSize()) {
            Dim()
            Panel(Modifier.align(Alignment.Center).width(360.u), fill = pal.surf, cut = 16f, stroke = 2.4f, shadow = 7f) {
                Column(Modifier.padding(16.u), verticalArrangement = Arrangement.spacedBy(5.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip("ART FROM FILES", pal.acc, 11f, head = true)
                        Spacer(Modifier.width(8.u))
                        Tx(g.title.uppercase(), 11f, maxLines = 1, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(2.u))
                    (slots.map { it.label } + "DONE").forEachIndexed { i, label ->
                        val sel = i == idx
                        ListRow(sel, Modifier.tap("fa$i") { idx = i; onAct(Act.A) }, height = 28f) { fg ->
                            Glyph(if (i == slots.size) G.HEART else if (i in have) G.STAR else G.PLUS, if (sel) pal.surf else pal.soft, Modifier.size(16.u), shadow = false)
                            Spacer(Modifier.width(10.u))
                            Tx(label, 12f, fg, spacing = 1f, modifier = Modifier.weight(1f))
                            if (i < slots.size) Tx(if (i in have) "SET" else "—", 10f, fg, head = true)
                        }
                    }
                    Spacer(Modifier.height(2.u))
                    Row { Hint("A", "PICK FILE"); Spacer(Modifier.width(12.u)); Hint("X", "REMOVE") }
                }
            }
        }
    }
}
