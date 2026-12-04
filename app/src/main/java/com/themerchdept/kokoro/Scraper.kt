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
            Art.Kind.ICON -> "media/icons"
            Art.Kind.HERO -> "media/heroes"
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

    internal enum class T(val folder: String, val kind: Art.Kind?, val dir: String) {
        BOX("Named_Boxarts", Art.Kind.COVER, "media/covers"),
        SNAP("Named_Snaps", Art.Kind.SHOT, "media/screenshots"),
        TITLE("Named_Titles", null, "media/titlescreens"),
        LOGO("", Art.Kind.LOGO, "media/marquees"),
        ICON("", Art.Kind.ICON, "media/icons"),
        HERO("", Art.Kind.HERO, "media/heroes"),
        VIDEO("", null, "media/videos"),
        GIF("", null, "media/gifs"),
        JINGLE("", null, "media/jingles"),
    }

    // ---------------- iiDB (iiSU database) — main source when an API key is set ----------------
    private const val IIDB = "https://iidb-api.iisu.network/api/v1"
    private val IIDB_SLOTS = listOf("iisu_boxart", "boxart", "screenshot", "hero", "logo")

    internal fun regionOf(base: String): String? {
        val tags = Regex("""\(([^)]*)\)""").findAll(base).map { it.groupValues[1] }.toList()
        return when {
            tags.any { it.contains("USA") } -> "USA"
            tags.any { it.contains("Europe") } -> "Europe"
            tags.any { it.contains("Japan") } -> "Japan"
            else -> null
        }
    }

    /** Which auth header iiDB accepted last (header key vs bearer). */
    @Volatile private var useBearer = false

    internal fun iidbCall(path: String, body: JSONObject?): JSONObject? {
        val r = iidbCallOnce(path, body, useBearer)
        if (r.second == 401 || r.second == 403) {
            // try the other way of sending the key, and remember whichever works
            val r2 = iidbCallOnce(path, body, !useBearer)
            if (r2.first != null) useBearer = !useBearer
            return r2.first
        }
        return r.first
    }

    private fun iidbCallOnce(path: String, body: JSONObject?, bearer: Boolean): Pair<JSONObject?, Int> {
        val key = Store.iidbKey.trim().trim('"', '\'', ' ').replace(Regex("\\s"), "")
        if (key.isEmpty()) return null to 0
        var c: HttpURLConnection? = null
        var code = 0
        return try {
            c = (URL(IIDB + path).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 20000
                if (bearer) setRequestProperty("Authorization", "Bearer $key") else setRequestProperty("X-API-Key", key)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "KOKORO/0.6 (Android frontend)")
                if (body != null) {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    outputStream.use { it.write(body.toString().toByteArray()) }
                }
            }
            code = c.responseCode
            val how = if (bearer) "bearer" else "x-api-key"
            if (code !in 200..299) {
                val err = runCatching { c.errorStream?.use { it.readBytes() }?.toString(Charsets.UTF_8) }.getOrNull()
                log("${if (body != null) "POST" else "GET"} $path [$how] → $code ${err?.take(300) ?: ""}")
                null to code
            } else {
                val txt = c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
                log("${if (body != null) "POST" else "GET"} $path [$how] → $code ${txt.take(160)}")
                JSONObject(txt) to code
            }
        } catch (e: Exception) {
            log("$path → ${e.javaClass.simpleName}: ${e.message?.take(120)}")
            null to code
        } finally {
            c?.disconnect()
        }
    }

    /** Last iiDB requests, written to Kokoro/iidb-log.txt so problems can be diagnosed. */
    private fun log(line: String) {
        runCatching {
            val f = File(Backup.dir(), "iidb-log.txt")
            Backup.dir().mkdirs()
            if (f.length() > 256_000) f.writeText("")
            f.appendText(java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + "  " + line.replace('\n', ' ') + "\n")
        }
    }

    private val parentCache = HashMap<String, Int>()

    /** The game's name from its file, so renaming a game never breaks scraping. */
    /** The name from the file (or Android's app name). */
    private fun fileTitle(g: Game) = AppGames.appOf(g)?.label ?: Library.cleanTitle(g.base)

    /** Lets a renamed game be tried again by the automatic scraper. */
    fun forgetMiss(gameId: String) {
        runCatching {
            val f = File(Backup.dir(), "scrape-misses-v2.txt")
            if (f.isFile) f.writeText(f.readLines().filter { it != gameId }.joinToString("\n", postfix = "\n"))
        }
    }

    /** Your custom name for the game, if you renamed it. */
    private fun customTitle(g: Game): String? =
        (Store.names["game:" + g.id] ?: AppGames.appOf(g)?.let { Store.names["app:" + it.id] })?.trim()?.takeIf { it.isNotEmpty() }

    /** What we search iiDB with: your name if you renamed the game, otherwise the file's. */
    private fun realTitle(g: Game) = customTitle(g) ?: fileTitle(g)

    /** Search names to try: your name first (if renamed), then the file's name, each with a few variations. */
    private fun queries(g: Game): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in listOfNotNull(customTitle(g), fileTitle(g))) {
            val t = raw.replace(Regex("\\s+"), " ").trim()
            out += t
            if (t.endsWith(", The")) out += "The " + t.removeSuffix(", The")
            t.split(" - ", ": ").firstOrNull()?.trim()?.takeIf { it.length >= 3 }?.let { out += it }
            out += t.replace(" - ", ": ")
            out += t.replace("&", "and")
        }
        return out.toList()
    }

    /** Words that identify the system in iiDB's platform names. */
    private fun platformWords(g: Game): List<String> {
        val s = Systems.byId(g.system) ?: return emptyList()
        return (listOf(s.name, s.code, s.id) + when (s.id) {
            "gba" -> listOf("game boy advance"); "gbc" -> listOf("game boy color"); "gb" -> listOf("game boy")
            "nds" -> listOf("nintendo ds"); "n3ds" -> listOf("3ds"); "n64" -> listOf("nintendo 64")
            "snes" -> listOf("super nintendo", "super famicom", "snes"); "nes" -> listOf("nintendo entertainment", "famicom")
            "gc" -> listOf("gamecube"); "psx" -> listOf("playstation", "ps1"); "ps2" -> listOf("playstation 2")
            "psp" -> listOf("playstation portable", "psp"); "genesis" -> listOf("genesis", "mega drive")
            "segacd" -> listOf("sega cd", "mega-cd"); "dreamcast" -> listOf("dreamcast"); "saturn" -> listOf("saturn")
            "switch" -> listOf("switch"); "wii" -> listOf("wii"); "pcengine" -> listOf("pc engine", "turbografx")
            else -> emptyList()
        }).map { it.lowercase() }
    }

    /**
     * iiDB's game id for [g]. Uses the game's name as search metadata (iiDB's name search, preferring
     * a hit on the right platform), then falls back to the resolver.
     */
    internal fun iidbParent(g: Game): Int? {
        val cacheKey = g.id + "|" + realTitle(g)
        parentCache[cacheKey]?.let { return it }
        val words = platformWords(g)
        val want = norm(realTitle(g))
        for (q in queries(g)) {
            val enc = URLEncoder.encode(q, "UTF-8")
            val res = iidbCall("/search/parents?q=$enc&limit=15&assets_only=true", null)?.takeIf { (it.optJSONArray("results")?.length() ?: 0) > 0 }
                ?: iidbCall("/search/parents?q=$enc&limit=15", null) ?: continue
            val arr = res.optJSONArray("candidates") ?: res.optJSONArray("results") ?: res.optJSONArray("items") ?: continue
            var best: Int? = null
            var bestScore = -1
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optInt("parent_id", o.optInt("id")).takeIf { it > 0 } ?: continue
                val plat = (o.optString("primary_platform") + " " + o.optString("platform_list")).lowercase()
                var score = 0
                if (words.any { it.isNotEmpty() && it in plat }) score += 50
                if (o.optBoolean("is_exact_match") || norm(o.optString("name")) == want) score += 40
                if (o.optString("match_reason") in setOf("name_exact", "alias_exact", "name_numeral_equivalent")) score += 20
                score += minOf(o.optInt("asset_count"), 20)
                score -= i // keep iiDB's own ranking as a tie-breaker
                if (score > bestScore) { bestScore = score; best = id }
            }
            if (best != null) { parentCache[cacheKey] = best; return best }
        }
        // fallback: the resolver
        val body = JSONObject().put("title", realTitle(g)).put("title_match", "fuzzy").put("artwork", "none")
            .put("preferred_region", regionOf(g.base) ?: "USA").put("max_candidates", 5)
        val res = iidbCall("/resolve", body) ?: return null
        val m = res.optJSONObject("match")
        val id = when (m?.optString("status")) {
            "matched" -> m?.optJSONObject("parent")?.optInt("id")?.takeIf { it > 0 }
            "needs_choice" -> res.optJSONArray("candidates")?.optJSONObject(0)?.optInt("id")?.takeIf { it > 0 }
            else -> null
        }
        if (id == null) log("NO MATCH for '${g.title}' (${g.system})")
        return id?.also { parentCache[cacheKey] = it }
    }

    private fun isAudio(o: JSONObject): Boolean {
        val mime = o.optString("mime_type")
        val u = o.optString("url").substringBefore('?').lowercase()
        return mime.startsWith("audio") || listOf(".mp3", ".ogg", ".wav", ".m4a", ".opus", ".flac").any { u.endsWith(it) }
    }

    private fun isAnimated(o: JSONObject): Boolean {
        val u = o.optString("url").substringBefore('?').lowercase()
        return !isVideo(o) && !isAudio(o) && (o.optBoolean("is_animated") || u.endsWith(".gif") || o.optString("mime_type").contains("gif"))
    }

    private fun isVideo(o: JSONObject): Boolean {
        val mime = o.optString("mime_type")
        val u = o.optString("url").substringBefore('?').lowercase()
        return mime.startsWith("video") || u.endsWith(".mp4") || u.endsWith(".webm") || u.endsWith(".mkv")
    }

    /** Recommended artwork for [g] by slot name, including whatever video slot iiDB offers. */
    private fun iidbRecommended(g: Game): Map<String, JSONObject> {
        val region = regionOf(g.base) ?: "USA"
        val parent = iidbParent(g) ?: return emptyMap()
        val out = HashMap<String, JSONObject>()
        fun absorb(art: JSONObject?) {
            art ?: return
            art.keys().forEach { k -> art.optJSONArray(k)?.optJSONObject(0)?.let { if (it.optString("url").startsWith("http")) out.putIfAbsent(k, it) } }
        }
        // no slot list = every slot iiDB has for this game
        absorb(iidbCall("/assets/parents/$parent?candidates_per_slot=1&preferred_region=$region", null)?.optJSONObject("artwork"))
        if (out.isEmpty()) {
            val q = "?slots=" + IIDB_SLOTS.joinToString(",") + "&candidates_per_slot=1&preferred_region=" + region
            absorb(iidbCall("/assets/parents/$parent$q", null)?.optJSONObject("artwork"))
        }
        return out
    }

    /** Image URLs from iiDB for [g], keyed by type. Empty when there's no key or no match. */
    private fun iidbUrls(g: Game): Map<T, String> {
        if (Store.iidbKey.isEmpty()) return emptyMap()
        val a = iidbRecommended(g)
        if (a.isEmpty()) return emptyMap()
        log("slots for '${g.title}': ${a.keys.joinToString(",")}")
        fun first(slot: String): String? = a[slot]?.takeIf { !isVideo(it) && !isAudio(it) && !isAnimated(it) }?.optString("url")
        val out = HashMap<T, String>()
        // Plain box art first: iisu_boxart has the system banner baked in.
        (first("boxart") ?: a.entries.firstOrNull { "box" in it.key && it.key != "iisu_boxart" && "icon" !in it.key && !isVideo(it.value) }?.value?.optString("url") ?: first("iisu_boxart"))?.let { out[T.BOX] = it }
        first("screenshot")?.let { out[T.SNAP] = it }
        (first("hero") ?: first("fanart") ?: first("background"))?.let { out[T.HERO] = it }
        (first("icon") ?: a.entries.firstOrNull { "icon" in it.key && !isAnimated(it.value) }?.value?.optString("url"))?.let { out[T.ICON] = it }
        first("logo")?.let { out[T.LOGO] = it }
        a.values.firstOrNull { isVideo(it) }?.optString("url")?.let { out[T.VIDEO] = it }
        (a.entries.firstOrNull { isAudio(it.value) } ?: a.entries.firstOrNull { "jingle" in it.key || "audio" in it.key || "sound" in it.key || "music" in it.key })
            ?.value?.optString("url")?.let { out[T.JINGLE] = it }
        a.values.firstOrNull { isAnimated(it) }?.optString("url")?.let { out[T.GIF] = it }
        return out
    }

    // ---------------- iiDB browsing (art picker) ----------------
    /** Every asset iiDB has for the game, grouped by type (boxart, screenshot, hero, logo, video...). */
    internal fun iidbGallery(g: Game): Pair<Map<String, List<IiVariant>>, String?> {
        if (Store.iidbKey.isEmpty()) return emptyMap<String, List<IiVariant>>() to "ADD YOUR IIDB KEY IN SETTINGS"
        val region = regionOf(g.base) ?: "USA"
        val parent = iidbParent(g) ?: return emptyMap<String, List<IiVariant>>() to "IIDB DOESN'T KNOW THIS GAME"
        val known = iidbCall("/assets/parents/$parent?candidates_per_slot=1&preferred_region=$region", null)
            ?.optJSONObject("artwork")?.keys()?.asSequence()?.toList() ?: emptyList()
        log("types for '${g.title}' (#$parent): ${known.joinToString(",")}")
        val wanted = listOf("boxart", "icon", "hero", "video", "logo", "screenshot", "jingle", "animated", "iisu_boxart", "audio", "gif", "titlescreen", "fanart")
        val types = (known.sortedBy { k -> wanted.indexOf(k).let { if (it < 0) 99 else it } } + wanted).distinct().take(8)
        val body = JSONObject()
            .put("pages", JSONArray(types.map { JSONObject().put("asset_type", it).put("limit", 40) }))
            .put("preferred_region", region)
        val groups = iidbCall("/assets/parents/$parent/gallery", body)?.optJSONObject("groups") ?: JSONObject().also { g2 ->
            // grouped call refused: ask type by type
            for (t in types) iidbCall("/assets/parents/$parent/gallery?asset_type=$t&limit=40&preferred_region=$region", null)?.let { g2.put(t, it) }
        }
        val out = LinkedHashMap<String, List<IiVariant>>()
        for (t in types) {
            val arr = groups.optJSONObject(t)?.optJSONArray("items") ?: continue
            val list = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { IiVariant.from(it) } }.filter { it.url.startsWith("http") }
            if (list.isNotEmpty()) out[t] = list
        }
        return out to (if (out.isEmpty()) "NO ART ON IIDB FOR THIS GAME YET" else null)
    }

    /** Saves [v] as this game's cover/screenshot/logo/video, replacing what was there. */
    internal fun saveVariant(g: Game, slot: T, v: IiVariant): Boolean {
        val bytes = get(v.url) ?: return false
        val dir = File(g.sysDir, slot.dir).apply { mkdirs() }
        val ext = when {
            slot == T.VIDEO -> v.url.substringBefore('?').substringAfterLast('.', "mp4").lowercase().takeIf { it in setOf("mp4", "webm", "mkv") } ?: "mp4"
            slot == T.JINGLE -> v.url.substringBefore('?').substringAfterLast('.', "mp3").lowercase().takeIf { it in setOf("mp3", "ogg", "wav", "m4a", "opus", "flac") } ?: "mp3"
            slot == T.GIF -> v.url.substringBefore('?').substringAfterLast('.', "gif").lowercase().takeIf { it in setOf("gif", "webp", "png") } ?: "gif"
            v.mime.contains("jpeg") || v.url.substringBefore('?').lowercase().let { it.endsWith(".jpg") || it.endsWith(".jpeg") } -> "jpg"
            v.mime.contains("webp") || v.url.substringBefore('?').lowercase().endsWith(".webp") -> "webp"
            else -> "png"
        }
        dir.listFiles()?.filter { it.nameWithoutExtension.equals(g.base, ignoreCase = true) }?.forEach { it.delete() }
        return runCatching { File(dir, g.base + "." + ext).writeBytes(bytes); true }.getOrDefault(false)
    }

    /** One-time fix: swap every iiDB cover for plain box art (no system banner). */
    fun redoCovers() {
        if (running) { stop(); return }
        if (Store.iidbKey.isEmpty()) { AppState.error("ADD YOUR IIDB KEY FIRST"); return }
        val todo = Library.index.games.filter { supported(it) }
        running = true; done = 0; total = todo.size; found = 0
        AppState.toast("REDOING ${todo.size} COVERS...")
        job = AppState.scope.launch {
            for (g in todo) {
                if (!isActive) break
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val url = iidbUrls(g)[T.BOX] ?: return@runCatching false
                        val bytes = get(url) ?: return@runCatching false
                        val dir = File(g.sysDir, T.BOX.dir).apply { mkdirs() }
                        dir.listFiles()?.filter { it.nameWithoutExtension.equals(g.base, ignoreCase = true) }?.forEach { it.delete() }
                        File(dir, g.base + ".png").writeBytes(bytes); true
                    }.getOrDefault(false)
                }
                if (ok) found++
                done++
                if (done % 6 == 0) Art.clear()
            }
            running = false
            Art.clear()
            AppState.toast("COVERS DONE · $found REPLACED")
        }
    }

    /** Runs every iiDB step for one game and returns a readable report (also in the log). */
    fun diagnose(g: Game?): String {
        val out = StringBuilder()
        val key = Store.iidbKey
        out.append("KEY: ").append(if (key.isEmpty()) "NOT SET" else "…" + key.takeLast(4) + " (" + key.length + " chars)").append('\n')
        if (key.isEmpty()) return out.append("Paste your key in Settings → IIDB API KEY first.").toString()
        val me = iidbCall("/me/access", null)
        out.append("ACCESS: ").append(if (me == null) "FAILED (see log below)" else "OK").append('\n')
        val title = g?.let { realTitle(it) } ?: "Mario Kart Wii"
        val sr = iidbCall("/search/parents?q=" + URLEncoder.encode(title, "UTF-8") + "&limit=5", null)
        val arr = sr?.optJSONArray("results")
        out.append("SEARCH '").append(title).append("': ").append(arr?.length() ?: "FAILED").append(" results").append('\n')
        for (i in 0 until minOf(arr?.length() ?: 0, 3)) arr!!.optJSONObject(i)?.let {
            out.append("  #").append(it.optInt("parent_id")).append(' ').append(it.optString("name")).append(" · ").append(it.optString("primary_platform"))
                .append(" · ").append(it.optInt("asset_count")).append(" assets").append('\n')
        }
        if (g != null) {
            parentCache.clear()
            val pid = iidbParent(g)
            out.append("PICKED: ").append(pid ?: "NONE").append('\n')
            if (pid != null) {
                val art = iidbCall("/assets/parents/$pid?candidates_per_slot=1", null)?.optJSONObject("artwork")
                out.append("SLOTS: ").append(art?.keys()?.asSequence()?.joinToString(", ") ?: "FAILED").append('\n')
            }
        }
        val log = runCatching { File(Backup.dir(), "iidb-log.txt").readLines().takeLast(14).joinToString("\n") }.getOrDefault("")
        return out.append("\nLAST REQUESTS:\n").append(log).toString()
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
        val missFile = File(Backup.dir(), "scrape-misses-v2.txt")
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
            if (t == T.GIF || t == T.JINGLE) {
                if ((if (t == T.GIF) Extras.gif(g) else Extras.jingle(g)) != null) continue
                val bytes = get(url, 20L shl 20) ?: continue
                val ext = url.substringBefore('?').substringAfterLast('.', if (t == T.GIF) "gif" else "mp3").lowercase().take(4)
                val dest = File(File(g.sysDir, t.dir), g.base + "." + ext)
                dest.parentFile?.mkdirs()
                runCatching { dest.writeBytes(bytes); n++ }
                continue
            }
            if (t == T.VIDEO) {
                if (Art.findVideo(g) != null) continue
                val bytes = get(url, 40L shl 20) ?: continue
                val dest = File(File(g.sysDir, t.dir), g.base + ".mp4")
                dest.parentFile?.mkdirs()
                runCatching { dest.writeBytes(bytes); n++ }
                continue
            }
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
        val keys = listOfNotNull(norm(g.base), customTitle(g)?.let { norm(it) }).distinct()
        val region = Regex("""\((USA|Europe|Japan|World|[^)]*)\)""").find(g.base)?.groupValues?.get(1)
        for (sys in systems) {
            val names = keys.firstNotNullOfOrNull { listing(sys, t)[it] } ?: continue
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

    internal fun get(u: String, max: Long = 80L shl 20): ByteArray? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(u).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 20000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "KOKORO/0.2 (Android frontend)")
            }
            if (c.responseCode != 200 || c.contentLengthLong > max) null else c.inputStream.use { it.readBytes() }
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }
}

/** One asset from the iiDB gallery. */
data class IiVariant(
    val id: Int, val type: String, val url: String, val thumb: String,
    val region: String, val resolution: String, val platform: String, val name: String,
    val mime: String, val video: Boolean, val animated: Boolean, val likes: Int,
    val audio: Boolean = false,
) {
    companion object {
        fun from(o: JSONObject): IiVariant {
            val url = o.optString("url")
            val mime = o.optString("mime_type").takeIf { it != "null" } ?: ""
            val u = url.substringBefore('?').lowercase()
            val video = mime.startsWith("video") || u.endsWith(".mp4") || u.endsWith(".webm") || u.endsWith(".mkv")
            val audio = mime.startsWith("audio") || listOf(".mp3", ".ogg", ".wav", ".m4a", ".opus", ".flac").any { u.endsWith(it) }
            fun str(k: String) = o.optString(k).takeIf { it.isNotEmpty() && it != "null" } ?: ""
            return IiVariant(
                o.optInt("id"), str("type"), url, str("thumbnail_url").ifEmpty { if (video || audio) "" else url },
                str("region"), str("resolution"), str("platform_name"), str("display_name"),
                mime, video, o.optBoolean("is_animated") || u.endsWith(".gif"), o.optInt("like_count"), audio,
            )
        }
    }
}
