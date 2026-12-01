package com.themerchdept.kokoro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

// ======================================================================
// Artwork from files (Android's picker → <system>/media/covers|screenshots)
// ======================================================================
object ArtImport {
    fun dirFor(game: Game, kind: Art.Kind): File = File(
        game.sysDir,
        when (kind) {
            Art.Kind.COVER -> "media/covers"
            Art.Kind.SHOT -> "media/screenshots"
            Art.Kind.LOGO -> "media/marquees"
        },
    )

    /** Copies the picked image in as PNG, replacing any older art for this game. Returns an error or null. */
    suspend fun fromUri(ctx: Context, uri: Uri, game: Game, kind: Art.Kind): String? = withContext(Dispatchers.IO) {
        try {
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: return@withContext "COULDN'T READ THAT IMAGE"
            val max = 1600
            val scaled = if (bmp.width > max || bmp.height > max) {
                val k = max.toFloat() / maxOf(bmp.width, bmp.height)
                Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
            } else bmp
            val dir = dirFor(game, kind)
            dir.mkdirs()
            dir.listFiles()?.filter { it.nameWithoutExtension.equals(game.base, true) }?.forEach { it.delete() }
            FileOutputStream(File(dir, game.base + ".png")).use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
            null
        } catch (e: Exception) {
            "SAVE FAILED: ${e.javaClass.simpleName.uppercase()}"
        }
    }
}

// ======================================================================
// Database scraping: libretro thumbnails (free, no account needed)
// https://thumbnails.libretro.com/<System>/Named_Boxarts|Named_Snaps|Named_Titles/<Game>.png
// ======================================================================
object Scraper {
    var running by mutableStateOf(false)
        private set
    var done by mutableIntStateOf(0)
        private set
    var total by mutableIntStateOf(0)
        private set
    var found by mutableIntStateOf(0)
        private set
    private var job: Job? = null

    private const val BASE = "https://thumbnails.libretro.com/"

    /** Libretro database folder names per KOKORO system id. */
    private val lr: Map<String, List<String>> = mapOf(
        "nes" to listOf("Nintendo - Nintendo Entertainment System", "Nintendo - Family Computer Disk System"),
        "snes" to listOf("Nintendo - Super Nintendo Entertainment System"),
        "n64" to listOf("Nintendo - Nintendo 64"),
        "gb" to listOf("Nintendo - Game Boy"),
        "gbc" to listOf("Nintendo - Game Boy Color", "Nintendo - Game Boy"),
        "gba" to listOf("Nintendo - Game Boy Advance"),
        "nds" to listOf("Nintendo - Nintendo DS"),
        "n3ds" to listOf("Nintendo - Nintendo 3DS"),
        "gc" to listOf("Nintendo - GameCube"),
        "wii" to listOf("Nintendo - Wii"),
        "virtualboy" to listOf("Nintendo - Virtual Boy"),
        "psx" to listOf("Sony - PlayStation"),
        "ps2" to listOf("Sony - PlayStation 2"),
        "psp" to listOf("Sony - PlayStation Portable"),
        "genesis" to listOf("Sega - Mega Drive - Genesis"),
        "segacd" to listOf("Sega - Mega-CD - Sega CD"),
        "sega32x" to listOf("Sega - 32X"),
        "mastersystem" to listOf("Sega - Master System - Mark III"),
        "gamegear" to listOf("Sega - Game Gear"),
        "saturn" to listOf("Sega - Saturn"),
        "dreamcast" to listOf("Sega - Dreamcast"),
        "pcengine" to listOf("NEC - PC Engine - TurboGrafx 16", "NEC - PC Engine CD - TurboGrafx-CD"),
        "ngp" to listOf("SNK - Neo Geo Pocket Color", "SNK - Neo Geo Pocket"),
        "atari2600" to listOf("Atari - 2600"),
        "atari7800" to listOf("Atari - 7800"),
        "lynx" to listOf("Atari - Lynx"),
        "wonderswan" to listOf("Bandai - WonderSwan Color", "Bandai - WonderSwan"),
    )

    private enum class T(val folder: String, val kind: Art.Kind?, val dir: String) {
        BOX("Named_Boxarts", Art.Kind.COVER, "media/covers"),
        SNAP("Named_Snaps", Art.Kind.SHOT, "media/screenshots"),
        TITLE("Named_Titles", null, "media/titlescreens"),
    }

    /** "<system>/<type>" → normalised title → file names on the server. */
    private val listings = HashMap<String, Map<String, List<String>>>()

    fun supported(g: Game) = lr.containsKey(g.system)

    fun hasCover(g: Game) = Art.find(g, Art.Kind.COVER) != null

    // ---------------- public entry points ----------------
    fun scrapeOne(g: Game) {
        if (running) { AppState.toast("SCRAPER IS BUSY"); return }
        if (!supported(g)) { AppState.error("NO ONLINE ART SOURCE FOR ${Systems.byId(g.system)?.code ?: "THIS SYSTEM"}"); return }
        running = true; done = 0; total = 1; found = 0
        job = AppState.scope.launch {
            val got = withContext(Dispatchers.IO) { fetchAll(g) }
            done = 1
            running = false
            Art.clear()
            if (got > 0) { found = 1; AppState.toast("GOT $got IMAGES FOR ${g.title.uppercase().take(22)}") }
            else AppState.error("NO MATCH FOUND ONLINE")
        }
    }

    fun scrapeMissing() {
        if (running) { stop(); return }
        val todo = Library.index.games.filter { supported(it) && !hasCover(it) }
        if (todo.isEmpty()) { AppState.toast("EVERY GAME ALREADY HAS ART"); return }
        running = true; done = 0; total = todo.size; found = 0
        AppState.toast("SCRAPING ${todo.size} GAMES...")
        job = AppState.scope.launch {
            for (g in todo) {
                if (!isActive) break
                val got = withContext(Dispatchers.IO) { runCatching { fetchAll(g) }.getOrDefault(0) }
                if (got > 0) found++
                done++
                if (done % 8 == 0) Art.clear()
            }
            running = false
            Art.clear()
            AppState.toast("ART DONE · $found OF $total MATCHED")
        }
    }

    fun stop() {
        job?.cancel()
        running = false
        Art.clear()
        AppState.toast("SCRAPER STOPPED · $found FOUND")
    }

    // ---------------- internals ----------------
    /** Downloads box art, snap and title screen for [g]. Returns how many images were saved. */
    private fun fetchAll(g: Game): Int {
        var n = 0
        for (t in T.values()) {
            val dest = File(File(g.sysDir, t.dir), g.base + ".png")
            if (dest.exists()) continue
            val bytes = fetchType(g, t) ?: continue
            dest.parentFile?.mkdirs()
            runCatching { dest.writeBytes(bytes); n++ }
        }
        return n
    }

    private fun fetchType(g: Game, t: T): ByteArray? {
        val systems = lr[g.system] ?: return null
        val direct = sanitize(g.base)
        for (sys in systems) {
            get(url(sys, t, direct))?.let { return it }
        }
        // Fuzzy: match by normalised title against the server's file list.
        val key = norm(g.base)
        val region = Regex("""\((USA|Europe|Japan|World|[^)]*)\)""").find(g.base)?.groupValues?.get(1)
        for (sys in systems) {
            val names = listing(sys, t)[key] ?: continue
            val pick = names.firstOrNull { region != null && it.contains("($region") }
                ?: names.firstOrNull { it.contains("(USA") }
                ?: names.firstOrNull { it.contains("(World") }
                ?: names.first()
            get(url(sys, t, pick))?.let { return it }
        }
        return null
    }

    private fun url(sys: String, t: T, name: String): String =
        BASE + enc(sys) + "/" + t.folder + "/" + enc(name) + ".png"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** libretro rule: these characters become underscores in thumbnail names. */
    fun sanitize(s: String): String = s.map { if (it in "&*/:`<>?\\|\"") '_' else it }.joinToString("")

    /** Title key for fuzzy matching: no tags, no punctuation, "X, The" == "The X". */
    fun norm(s: String): String {
        var t = s.replace(Regex("""\s*[(\[][^)\]]*[)\]]"""), "").trim().lowercase()
        if (t.endsWith(", the")) t = "the " + t.removeSuffix(", the")
        t = t.removePrefix("the ")
        return t.replace("&", "and").filter { it.isLetterOrDigit() }
    }

    private fun listing(sys: String, t: T): Map<String, List<String>> = synchronized(listings) {
        listings.getOrPut("$sys/${t.folder}") {
            val html = get(BASE + enc(sys) + "/" + t.folder + "/")?.toString(Charsets.UTF_8) ?: return@getOrPut emptyMap()
            Regex("""href="([^"]+)\.png"""").findAll(html)
                .map { URLDecoder.decode(it.groupValues[1].replace("+", "%2B"), "UTF-8") }
                .map { it.substringAfterLast('/') }
                .groupBy { norm(it) }
        }
    }

    private fun get(u: String): ByteArray? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(u).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 20000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "KOKORO/0.2 (Android frontend)")
            }
            if (c.responseCode != 200) null else c.inputStream.use { it.readBytes() }
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }
}
