package com.themerchdept.kokoro

import android.graphics.BitmapFactory
import android.util.LruCache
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Small cache of images pulled straight from the web (iiDB thumbnails and previews). */
object Remote {
    private val mem = object : LruCache<String, ImageBitmap>(48) {}
    fun trim() { mem.evictAll() }

    suspend fun load(url: String, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        if (url.isEmpty()) return@withContext null
        val key = "$maxPx|$url"
        mem.get(key)?.let { return@withContext it }
        val bytes = Scraper.get(url, 12L shl 20) ?: return@withContext null
        runCatching {
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
            var sample = 1
            while (b.outWidth / (sample * 2) >= maxPx || b.outHeight / (sample * 2) >= maxPx) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.asImageBitmap()?.also { mem.put(key, it) }
        }.getOrNull()
    }
}

@Composable
fun rememberRemote(url: String?, maxPx: Int = 360): ImageBitmap? {
    val s = produceState<ImageBitmap?>(null, url, maxPx) { value = if (url.isNullOrEmpty()) null else Remote.load(url, maxPx) }
    return s.value
}

/**
 * Browse everything iiDB has for one game and pick what Kokoro uses:
 * the grid (menu screen) lists thumbnails per asset type, the showcase shows the selection big.
 */
object ArtBrowser {
    var game by mutableStateOf<Game?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var groups by mutableStateOf<Map<String, List<IiVariant>>>(emptyMap())
        private set
    var tab by mutableIntStateOf(0)
        private set
    var busy by mutableStateOf(false)
        private set

    private const val COLS = 4
    private const val PER = 8

    val isOpen get() = game != null
    private val types get() = groups.keys.toList()
    private fun key() = "artpick:" + (types.getOrNull(tab) ?: "")
    fun items(): List<IiVariant> = groups[types.getOrNull(tab)] ?: emptyList()
    fun selected(): IiVariant? = items().getOrNull(AppState.cursor(key()))

    fun open(g: Game) {
        game = g; groups = emptyMap(); tab = 0; error = null; loading = true
        Sfx.play(Sfx.S.SELECT)
        AppState.scope.launch {
            val (res, err) = withContext(Dispatchers.IO) { runCatching { Scraper.iidbGallery(g) }.getOrElse { emptyMap<String, List<IiVariant>>() to "IIDB ERROR · ${it.javaClass.simpleName.uppercase()}" } }
            if (game?.id != g.id) return@launch
            groups = res
            error = err
            loading = false
            types.forEach { AppState.setCursor("artpick:$it", 0) }
        }
    }

    fun dismiss() { game = null }

    fun close() {
        Jingle.stop()
        game = null
        Sfx.play(Sfx.S.BACK)
    }

    /** Where an asset type goes in Kokoro. */
    internal fun slotFor(v: IiVariant, type: String): Scraper.T {
        val t = type.lowercase()
        return when {
            v.audio || "jingle" in t || "audio" in t || "sound" in t || "music" in t -> Scraper.T.JINGLE
            v.video || "video" in t -> Scraper.T.VIDEO
            v.animated || "gif" in t || "animated" in t -> Scraper.T.GIF
            "icon" in t -> Scraper.T.ICON
            "hero" in t || "fanart" in t || "background" in t -> Scraper.T.HERO
            "logo" in t || "wheel" in t || "marquee" in t -> Scraper.T.LOGO
            "screen" in t || "snap" in t || "title" in t -> Scraper.T.SNAP
            else -> Scraper.T.BOX
        }
    }

    private fun slotName(s: Scraper.T) = when (s) {
        Scraper.T.BOX -> "COVER"; Scraper.T.SNAP, Scraper.T.TITLE -> "SCREENSHOT"; Scraper.T.LOGO -> "LOGO"; Scraper.T.VIDEO -> "VIDEO"
        Scraper.T.GIF -> "GIF"; Scraper.T.JINGLE -> "JINGLE"
        Scraper.T.ICON -> "GRID ICON"; Scraper.T.HERO -> "BACKGROUND"
    }

    fun useLabel(): String {
        val v = selected() ?: return "USE"
        return "USE AS " + slotName(slotFor(v, types.getOrNull(tab) ?: ""))
    }

    private fun apply(asCover: Boolean) {
        val g = game ?: return
        val v = selected() ?: return
        if (busy) return
        val slot = if (asCover && !v.video && !v.audio) Scraper.T.BOX else slotFor(v, types.getOrNull(tab) ?: "")
        busy = true
        Sfx.play(Sfx.S.SELECT)
        AppState.toast(if (slot == Scraper.T.VIDEO) "DOWNLOADING VIDEO..." else "SAVING...")
        AppState.scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Scraper.saveVariant(g, slot, v) }.getOrDefault(false) }
            busy = false
            Art.clear()
            if (ok) { Sfx.play(Sfx.S.FAVE); AppState.toast("${slotName(slot)} UPDATED") } else AppState.error("DOWNLOAD FAILED")
        }
    }

    fun onAct(a: Act) {
        if (a == Act.B) { close(); return }
        if (loading) return
        val n = types.size
        when (a) {
            // triggers flip between box art / logo / hero / icon / video...; bumpers page through the grid
            Act.L2 -> if (n > 1) { tab = (tab - 1).mod(n); Sfx.play(Sfx.S.TOGGLE); Haptics.tick() }
            Act.R2 -> if (n > 1) { tab = (tab + 1).mod(n); Sfx.play(Sfx.S.TOGGLE); Haptics.tick() }
            Act.A -> apply(false)
            Act.Y -> selected()?.let { v -> if (v.audio) { Jingle.preview(v.url); AppState.toast("PLAYING PREVIEW") } else apply(true) }
            else -> AppState.move(key(), items().size, COLS, a, PER)
        }
    }

    // ------------------------------------------------------------------ menu screen
    @Composable
    fun Grid() {
        val pal = LocalPal.current
        val g = game ?: return
        Box(Modifier.fillMaxSize()) {
            Panel(Modifier.fillMaxSize().padding(10.u), fill = pal.field, cut = 16f, stroke = 2.4f, shadow = 6f) {
                Column(Modifier.fillMaxSize().padding(14.u), verticalArrangement = Arrangement.spacedBy(8.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip("IIDB ART", pal.acc, 11f, head = true)
                        Spacer(Modifier.width(8.u))
                        Tx(g.title.uppercase(), 11f, pal.ink2, maxLines = 1, modifier = Modifier.weight(1f))
                        Box(Modifier.tap("artclose") { close() }) { KeyBadge("B", 20f) }
                    }
                    when {
                        loading -> Box(Modifier.weight(1f).fillMaxWidth()) { Notice(G.SEARCH, "ASKING IIDB...", "Loading every cover, screenshot, logo and video for this game.") }
                        error != null && groups.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth()) { Notice(G.SEARCH, "NOTHING TO SHOW", error ?: "") }
                        else -> {
                            // asset-type tabs
                            Row(horizontalArrangement = Arrangement.spacedBy(6.u), verticalAlignment = Alignment.CenterVertically) {
                                Tx("L2", 8f, pal.ink2, head = true)
                                types.forEachIndexed { i, t ->
                                    Box(Modifier.tap("arttab$i") { tab = i; Sfx.play(Sfx.S.TOGGLE) }) {
                                        Chip(t.replace('_', ' ').uppercase() + " ${groups[t]?.size ?: 0}", if (i == tab) pal.acc else pal.surf, 9f)
                                    }
                                }
                                Tx("R2", 8f, pal.ink2, head = true)
                            }
                            val list = items()
                            val idx = AppState.cursor(key()).coerceIn(0, (list.size - 1).coerceAtLeast(0))
                            val page = idx / PER
                            PageSlide(page + tab * 1000, Modifier.weight(1f).fillMaxWidth()) { code ->
                                val pg = code % 1000
                                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.u)) {
                                    for (r in 0 until PER / COLS) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.u)) {
                                        for (c in 0 until COLS) {
                                            val i = pg * PER + r * COLS + c
                                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                                list.getOrNull(i)?.let { v -> Thumb(v, i, i == idx) }
                                            }
                                        }
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.u)) {
                                Hint("A", useLabel())
                                selected()?.let { if (it.audio) Hint("Y", "LISTEN") else if (!it.video) Hint("Y", "USE AS COVER") }
                                Spacer(Modifier.weight(1f))
                                PagerChip(page, (list.size + PER - 1) / PER)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Thumb(v: IiVariant, i: Int, sel: Boolean) {
        val pal = LocalPal.current
        val img = rememberRemote(v.thumb.ifEmpty { null }, 300)
        ShapedTile("thumb:${v.id}", sel, if (sel) pal.acc else pal.surf, Modifier.tap("thumb${v.id}") {
            if (AppState.cursor(key()) == i) apply(false) else { AppState.setCursor(key(), i); Sfx.play(Sfx.S.NAV) }
        }, cut = 10f, stroke = 1.8f, shadow = 3f) { _ ->
            if (img != null) {
                Image(img, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(5.u))
            } else {
                Glyph(if (v.audio) G.NOTE else if (v.video) G.PAD else G.SPARKLE, pal.soft, Modifier.align(Alignment.Center).size(26.u), shadow = false)
            }
            if (v.video || v.audio || v.animated) Chip(if (v.audio) "JINGLE" else if (v.video) "VIDEO" else "GIF", pal.ink, 7f, modifier = Modifier.align(Alignment.BottomStart).padding(4.u))
            if (v.region.isNotEmpty()) Chip(v.region.uppercase().take(6), pal.surf, 7f, modifier = Modifier.align(Alignment.TopEnd).padding(4.u))
        }
    }

    // ------------------------------------------------------------------ showcase screen
    @Composable
    fun BoxScope.Preview() {
        val pal = LocalPal.current
        val g = game ?: return
        val v = selected()
        Row(Modifier.fillMaxSize().padding(horizontal = 30.u, vertical = 24.u)) {
            Box(Modifier.weight(1.4f).fillMaxHeight()) {
                Panel(Modifier.fillMaxSize(), fill = pal.surf, cut = 22f, stroke = 3f, shadow = 9f) {
                    val shape = SoftChamfer(20.u, 18.u)
                    when {
                        v == null -> Notice(G.SEARCH, if (loading) "LOADING" else "PICK SOMETHING", g.title)
                        v.audio -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Glyph(G.NOTE, pal.acc, Modifier.size(140.u))
                            Spacer(Modifier.height(10.u))
                            Box(Modifier.tap("listen") { Jingle.preview(v.url) }) { Chip("Y · LISTEN", pal.ink, 12f) }
                        }
                        v.video -> Box(Modifier.fillMaxSize().padding(4.u).clip(shape)) { LoopVideo(v.url, startDelayMs = 250) }
                        else -> {
                            val big = rememberRemote(v.url, 900) ?: rememberRemote(v.thumb, 300)
                            if (big != null) Image(big, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(10.u).clip(shape))
                            else Notice(G.SPARKLE, "LOADING", "")
                        }
                    }
                }
            }
            Spacer(Modifier.width(26.u))
            Column(Modifier.weight(1f).fillMaxHeight().padding(top = 8.u), verticalArrangement = Arrangement.spacedBy(10.u)) {
                Chip("CHOOSE ART", pal.acc, 12f, head = true)
                Tx(g.title.uppercase(), 28f, head = true, maxLines = 3)
                if (v != null) {
                    val t = types.getOrNull(tab) ?: ""
                    Tx(t.replace('_', ' ').uppercase(), 16f, pal.ink2, head = true)
                    listOfNotNull(
                        v.name.takeIf { it.isNotEmpty() },
                        v.platform.takeIf { it.isNotEmpty() },
                        v.region.takeIf { it.isNotEmpty() }?.let { "REGION · $it" },
                        v.resolution.takeIf { it.isNotEmpty() }?.let { "SIZE · $it" },
                        if (v.likes > 0) "LIKES · ${v.likes}" else null,
                    ).forEach { Tx(it.uppercase(), 12f, pal.ink2, spacing = 1f, maxLines = 1) }
                    Spacer(Modifier.weight(1f))
                    Panel(Modifier.tap("artuse") { apply(false) }, fill = pal.acc, stroke = 2.6f, shadow = 7f, shape = Pill) {
                        Row(Modifier.padding(horizontal = 20.u, vertical = 10.u), verticalAlignment = Alignment.CenterVertically) {
                            KeyBadge("A", 20f)
                            Spacer(Modifier.width(10.u))
                            Tx(if (busy) "SAVING..." else useLabel(), 18f, pal.on(pal.acc), head = true)
                        }
                    }
                    Spacer(Modifier.height(6.u))
                }
            }
        }
    }
}
