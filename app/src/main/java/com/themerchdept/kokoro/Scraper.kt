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
import org.json.JSONArray
import org.json.JSONObject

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

/** Custom app icon from a picked image: centre-cropped square PNG in app storage. */
object IconImport {
    suspend fun fromUri(ctx: Context, uri: Uri, app: AppEntry): String? = withContext(Dispatchers.IO) {
        try {
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: return@withContext "COULDN'T READ THAT IMAGE"
            val side = minOf(bmp.width, bmp.height)
            val sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            val out = Bitmap.createScaledBitmap(sq, 256, 256, true)
            // Kokoro/icons on shared storage survives reinstalls; fall back to app storage without access.
            val dir = (if (android.os.Environment.isExternalStorageManager()) Backup.iconDir() else File(ctx.filesDir, "appicons")).apply { mkdirs() }
            dir.listFiles()?.filter { it.name.startsWith(app.pkg + "_") }?.forEach { it.delete() }
            val f = File(dir, "${app.pkg}_${System.currentTimeMillis()}.png")
            FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            withContext(Dispatchers.Main) { Store.setAppIcon(app.id, f.absolutePath) }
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
        LOGO("", Art.Kind.LOGO, "media/marquees"),
    }

    // ---------------- iiDB (iiSU database) — main source when an API key is set ----------------
    private const val IIDB = "https://iidb-api.iisu.network/api/v1"
    private val IIDB_SLOTS = listOf("iisu_boxart", "boxart", "screenshot", "hero", "logo")

    private fun regionOf(base: String): String? {
        val tags = Regex("""\(([^)]*)\)""").findAll(base).map { it.groupValues[1] }.toList()
        return when {
            tags.any { it.contains("USA") } -> "USA"
            tags.any { it.contains("Europe") } -> "Europe"
            tags.any { it.contains("Japan") } -> "Japan"
            else -> null
        }
    }

    private fun iidbCall(path: String, body: JSONObject?): JSONObject? {
        val key = Store.iidbKey
        if (key.isEmpty()) return null
        var c: HttpURLConnection? = null
        return try {
            c = (URL(IIDB + path).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 20000
                setRequestProperty("X-API-Key", key)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "KOKORO/0.3 (Android frontend)")
                if (body != null) {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(body.toString().toByteArray()) }
                }
            }
            if (c.responseCode !in 200..299) null else JSONObject(c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    /** Image URLs from iiDB for [g], keyed by type. Empty when there's no key or no match. */
    private fun iidbUrls(g: Game): Map<T, String> {
        if (Store.iidbKey.isEmpty()) return emptyMap()
        val region = regionOf(g.base) ?: "USA"
        val body = JSONObject()
            .put("title", g.title)
            .put("artwork", "recommended")
            .put("slots", JSONArray(IIDB_SLOTS))
            .put("candidates_per_slot", 1)
            .put("preferred_region", region)
        val res = iidbCall("/resolve", body) ?: return emptyMap()
        var art = res.optJSONObject("artwork")
        when (res.optJSONObject("match")?.optString("status")) {
            "matched" -> {}
            "needs_choice" -> {
                val id = res.optJSONArray("candidates")?.optJSONObject(0)?.optInt("id") ?: return emptyMap()
                val q = "?slots=" + IIDB_SLOTS.joinToString(",") + "&candidates_per_slot=1&preferred_region=" + region
                art = iidbCall("/assets/parents/$id$q", null)?.optJSONObject("artwork")
            }
            else -> return emptyMap()
        }
        val a = art ?: return emptyMap()
        fun first(slot: String): String? = a.optJSONArray(slot)?.optJSONObject(0)?.optString("url")?.takeIf { it.startsWith("http") }
        val out = HashMap<T, String>()
        (first("iisu_boxart") ?: first("boxart"))?.let { out[T.BOX] = it }
        (first("screenshot") ?: first("hero"))?.let { out[T.SNAP] = it }
        first("logo")?.let { out[T.LOGO] = it }
        return out
    }

    /** Checks the key against iiDB. */
    fun testKey() {
        AppState.scope.launch {
            val ok = withContext(Dispatchers.IO) { iidbCall("/me/access", null) != null }
            if (ok) AppState.toast("IIDB KEY WORKS") else AppState.error("IIDB KEY REJECTED OR OFFLINE")
        }
    }

    /** "<system>/<type>" → normalised title → file names on the server. */
    private val listings = HashMap<String, Map<String, List<String>>>()

    fun supported(g: Game) = Store.iidbKey.isNotEmpty() || lr.containsKey(g.system)

    fun hasCover(g: Game) = Art.find(g, Art.Kind.COVER) != null

    // ---------------- public entry points ----------------
    fun scrapeOne(g: Game) {
        if (running) { AppState.toast("SCRAPER IS BUSY"); return }
        if (!supported(g)) { AppState.error("NO ART SOURCE FOR ${Systems.byId(g.system)?.code ?: "THIS SYSTEM"} · ADD AN IIDB KEY"); return }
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

    /**
     * Quiet background pass after every scan: only games with no cover that we haven't already
     * failed to match. Misses are remembered in Kokoro/scrape-misses.txt so we don't hammer the APIs.
     */
    fun autoScrape() {
        if (running || !Store.settings.autoScrape) return
        val missFile = File(Backup.dir(), "scrape-misses.txt")
        val misses = runCatching { missFile.readLines().toHashSet() }.getOrDefault(HashSet())
        val todo = Library.index.games.filter { supported(it) && !hasCover(it) && it.id !in misses }
        if (todo.isEmpty()) return
        running = true; done = 0; total = todo.size; found = 0
        AppState.toast("NEW GAMES · FETCHING ART FOR ${todo.size}")
        job = AppState.scope.launch {
            for (g in todo) {
                if (!isActive) break
                val got = withContext(Dispatchers.IO) { runCatching { fetchAll(g) }.getOrDefault(0) }
                if (got > 0) found++ else withContext(Dispatchers.IO) {
                    runCatching { Backup.dir().mkdirs(); missFile.appendText(g.id + "\n") }
                }
                done++
                if (done % 6 == 0) Art.clear()
            }
            running = false
            Art.clear()
            if (found > 0) AppState.toast("ART READY · $found NEW")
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
        // 1) iiDB first
        for ((t, url) in iidbUrls(g)) {
            val dest = File(File(g.sysDir, t.dir), g.base + ".png")
            if (dest.exists()) continue
            val bytes = get(url) ?: continue
            dest.parentFile?.mkdirs()
            runCatching { dest.writeBytes(bytes); n++ }
        }
        // 2) libretro thumbnails fill the gaps
        for (t in listOf(T.BOX, T.SNAP, T.TITLE)) {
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
