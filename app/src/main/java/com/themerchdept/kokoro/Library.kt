package com.themerchdept.kokoro

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Environment
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Game(
    /** "<system>/<file name>" — stable across ROM root moves. */
    val id: String,
    val system: String,
    /** Absolute path of the system folder (art lookups start here). */
    val sysDir: String,
    val path: String,
    /** File name without extension. */
    val base: String,
    val title: String,
)

class LibIndex(val games: List<Game>) {
    val bySystem: Map<String, List<Game>> = games.groupBy { it.system }
    val byId: Map<String, Game> = games.associateBy { it.id }
    /** Systems that have at least one game, in catalogue order. */
    val systems: List<GameSystem> = Systems.all.filter { bySystem.containsKey(it.id) }
}

/**
 * Android apps treated as games. Each becomes a Game on the "android" system, so play tracking, favourites,
 * folders, iiDB art, GIFs, heroes, jingles and videos all just work. Their media lives in Kokoro/android.
 */
object AppGames {
    const val SYSTEM = "android"
    fun dir(): File = File(Backup.dir(), "android")

    fun games(): List<Game> = Store.gameApps.mapNotNull { id ->
        val app = AppsRepo.byId(id) ?: return@mapNotNull null
        Game("$SYSTEM/$id", SYSTEM, dir().absolutePath, "app:$id", app.pkg, app.displayName)
    }

    /** The library's Game for [app] (built on the spot if the index hasn't caught up yet). */
    fun gameFor(app: AppEntry): Game = Library.index.byId["$SYSTEM/${app.id}"]
        ?: Game("$SYSTEM/${app.id}", SYSTEM, dir().absolutePath, "app:${app.id}", app.pkg, app.displayName)

    fun appOf(g: Game): AppEntry? = if (g.system == SYSTEM) AppsRepo.byId(g.path.removePrefix("app:")) else null

    fun launch(ctx: Context, g: Game, displayId: Int?): String? {
        val app = appOf(g) ?: return "THAT APP ISN'T INSTALLED ANYMORE"
        return AppsRepo.launch(ctx, app, displayId)
    }
}

object Library {
    var index by mutableStateOf(LibIndex(emptyList()))
        private set
    /** Games exactly as scanned (before your custom names). */
    private var raw: List<Game> = emptyList()

    private fun named(list: List<Game>): LibIndex {
        raw = list
        val n = Store.names
        val all = list + AppGames.games()
        return LibIndex(if (n.isEmpty()) all else all.map { g -> n["game:" + g.id]?.let { g.copy(title = it) } ?: g })
    }

    /** Re-applies custom names after a rename. */
    fun renamed() { index = named(raw) }
    var scanning by mutableStateOf(false)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set

    private val skipDirs = setOf(
        "media", "images", "videos", "manuals", "snaps", "snap", "screenshots", "covers", "marquees",
        "boxart", "box2dfront", "wheel", "titles", "fanart", "downloaded_media", "bios", "saves", "states",
    )

    private val tagRegex = Regex("""\s*[(\[][^)\]]*[)\]]""")

    fun cleanTitle(base: String): String {
        val t = base.replace('_', ' ').replace(tagRegex, "").trim()
        return (if (t.isEmpty()) base else t).replace(Regex("\\s+"), " ")
    }

    // ---------------- cache ----------------
    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "library.json")

    fun loadCache(ctx: Context) {
        runCatching {
            val f = cacheFile(ctx)
            if (!f.exists()) return
            val a = JSONArray(f.readText())
            val list = ArrayList<Game>(a.length())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                list += Game(o.getString("i"), o.getString("s"), o.getString("d"), o.getString("p"), o.getString("b"), o.getString("t"))
            }
            index = named(list)
        }
    }

    private fun saveCache(ctx: Context, list: List<Game>) {
        runCatching {
            val a = JSONArray()
            list.forEach { g ->
                a.put(JSONObject().put("i", g.id).put("s", g.system).put("d", g.sysDir).put("p", g.path).put("b", g.base).put("t", g.title))
            }
            cacheFile(ctx).writeText(a.toString())
        }
    }

    // ---------------- scan ----------------
    suspend fun scan(ctx: Context) {
        if (scanning) return
        scanning = true
        lastError = null
        val root = File(Store.settings.romsRoot)
        val result = withContext(Dispatchers.IO) {
            val out = ArrayList<Game>()
            val dirs = root.listFiles()?.filter { it.isDirectory } ?: emptyList()
            for (dir in dirs) {
                val sys = Systems.forFolder(dir.name) ?: continue
                val files = ArrayList<File>()
                collect(dir, 0, files)
                val referenced = HashSet<String>()
                files.filter { it.extension.lowercase() in setOf("cue", "m3u", "gdi") }.forEach { referenced += referencedBy(it) }
                for (f in files) {
                    val ext = f.extension.lowercase()
                    if (ext !in sys.exts) continue
                    if (f.name.lowercase() in referenced) continue
                    val base = f.nameWithoutExtension
                    out += Game("${sys.id}/${f.name}", sys.id, dir.absolutePath, f.absolutePath, base, cleanTitle(base))
                }
            }
            out.sortWith(compareBy<Game>({ Systems.order(it.system) }, { it.title.lowercase() }))
            out
        }
        if (!root.isDirectory) lastError = "ROM FOLDER NOT FOUND"
        else if (result.isEmpty()) lastError = "NO GAMES FOUND IN ${root.name.uppercase()}"
        index = named(result)
        scanning = false
        withContext(Dispatchers.IO) { saveCache(ctx, result) }
        if (result.size >= 500) Store.checkBadges()
    }

    private fun collect(dir: File, depth: Int, out: MutableList<File>) {
        val list = dir.listFiles() ?: return
        for (f in list) {
            if (f.name.startsWith(".")) continue
            if (f.isDirectory) {
                if (depth < 2 && f.name.lowercase() !in skipDirs) collect(f, depth + 1, out)
            } else out += f
        }
    }

    /** Files a .cue / .m3u / .gdi points at, so we only list the playlist itself. */
    private fun referencedBy(f: File): Set<String> {
        if (f.length() > 64 * 1024) return emptySet()
        return runCatching { referencedLines(f) }.getOrDefault(emptySet())
    }

    private fun referencedLines(f: File): Set<String> {
        val out = HashSet<String>()
        f.readLines().forEach { raw ->
            val line = raw.trim()
            when (f.extension.lowercase()) {
                "cue" -> if (line.startsWith("FILE", true)) {
                    val q = line.substringAfter('"', "").substringBefore('"', "")
                    if (q.isNotEmpty()) out += File(q).name.lowercase()
                }
                "m3u" -> if (line.isNotEmpty() && !line.startsWith("#")) out += File(line).name.lowercase()
                "gdi" -> line.split(Regex("\\s+")).filter { it.contains('.') }.forEach { out += File(it.trim('"')).name.lowercase() }
            }
        }
        return out
    }

    // ---------------- collections ----------------
    fun favorites(): List<Game> = index.games.filter { Store.isFav(it.id) }

    fun recent(): List<Game> = index.games.filter { Store.stat(it.id).last > 0 }
        .sortedByDescending { Store.stat(it.id).last }.take(40)

    fun mostPlayed(): List<Game> = index.games.filter { Store.stat(it.id).plays > 0 }
        .sortedWith(compareByDescending<Game> { Store.stat(it.id).seconds }.thenByDescending { Store.stat(it.id).plays }).take(40)

    fun collection(col: String): List<Game> = collectionAll(col).filter { !Store.isHidden(it.id) }

    private fun collectionAll(col: String): List<Game> = when {
        col == "fav" -> favorites()
        col == "recent" -> recent()
        col == "top" -> mostPlayed()
        col == "all" -> index.games
        col.startsWith("sys:") -> index.bySystem[col.removePrefix("sys:")] ?: emptyList()
        else -> emptyList()
    }

    fun collectionTitle(col: String): String = when {
        col == "fav" -> "FAVORITES"
        col == "recent" -> "RECENT"
        col == "top" -> "MOST PLAYED"
        col == "all" -> "ALL GAMES"
        col.startsWith("sys:") -> Systems.byId(col.removePrefix("sys:"))?.name ?: "GAMES"
        else -> "GAMES"
    }
}

/** Box art / screenshots on disk. Supports Cocoon/ES-DE style media folders. */
object Art {
    enum class Kind { COVER, SHOT, LOGO, ICON, HERO }

    private val mem = object : LruCache<String, ImageBitmap>(40) {}

    /** Drops cached pictures (they reload from disk when needed). */
    fun trim() { mem.evictAll() }
    fun setLite(lite: Boolean) { mem.resize(if (lite) 12 else 40) }

    /** Bumped whenever art on disk changes so on-screen images reload. */
    var version by mutableIntStateOf(0)
        private set
    private val dirIndex = HashMap<String, Map<String, File>>()
    private val exts = setOf("png", "jpg", "jpeg", "webp")

    private val coverDirs = listOf("media/covers", "media/boxart", "media/box2dfront", "media/box2d", "media/images", "media/thumbnails", "images", "covers", "boxart")
    private val shotDirs = listOf("media/screenshots", "media/snaps", "media/snap", "media/titlescreens", "screenshots", "snaps")
    private val logoDirs = listOf("media/marquees", "media/wheel", "media/logos", "marquees", "wheel")

    private fun esde(game: Game, sub: String): File =
        File(Environment.getExternalStorageDirectory(), "ES-DE/downloaded_media/${File(game.sysDir).name}/$sub")

    private fun candidates(game: Game, kind: Kind): List<File> {
        val sys = File(game.sysDir)
        return when (kind) {
            Kind.COVER -> coverDirs.map { File(sys, it) } + esde(game, "covers") + esde(game, "3dboxes") + sys
            Kind.SHOT -> shotDirs.map { File(sys, it) } + esde(game, "screenshots") + esde(game, "titlescreens")
            Kind.LOGO -> logoDirs.map { File(sys, it) } + esde(game, "marquees")
            Kind.ICON -> listOf("media/icons", "media/icon", "icons").map { File(sys, it) } + esde(game, "icons")
            Kind.HERO -> listOf("media/heroes", "media/hero", "media/fanart", "media/backgrounds", "fanart").map { File(sys, it) } + esde(game, "fanart")
        }
    }

    private fun indexOf(dir: File): Map<String, File> = synchronized(dirIndex) {
        dirIndex.getOrPut(dir.absolutePath) {
            dir.listFiles()?.filter { it.isFile && it.extension.lowercase() in exts }
                ?.associateBy { it.nameWithoutExtension.lowercase() } ?: emptyMap()
        }
    }

    fun clear() {
        synchronized(dirIndex) { dirIndex.clear() }
        mem.evictAll()
        version++
    }

    private val videoExts = setOf("mp4", "webm", "mkv", "m4v", "3gp")

    /** Gameplay clip: Kokoro/Skyscraper media/videos or ES-DE downloaded_media/<sys>/videos. */
    fun findVideo(game: Game): File? {
        val sys = File(game.sysDir)
        val dirs = listOf(File(sys, "media/videos"), File(sys, "videos"), File(sys, "media/video"), esde(game, "videos"))
        val key = game.base.lowercase()
        for (d in dirs) {
            val hit = synchronized(dirIndex) {
                dirIndex.getOrPut("v:" + d.absolutePath) {
                    d.listFiles()?.filter { it.isFile && it.extension.lowercase() in videoExts }
                        ?.associateBy { it.nameWithoutExtension.lowercase() } ?: emptyMap()
                }
            }
            hit[key]?.let { return it }
        }
        return null
    }

    fun find(game: Game, kind: Kind): File? {
        val keys = listOf(game.base, game.base + "-image", game.base + "-thumb", game.base + "-marquee").map { it.lowercase() }
        for (d in candidates(game, kind)) {
            val idx = indexOf(d)
            if (idx.isEmpty()) continue
            for (k in keys) idx[k]?.let { return it }
        }
        return null
    }

    suspend fun load(game: Game, kind: Kind, maxPx: Int = 720): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = "${game.id}|$kind"
        mem.get(key)?.let { return@withContext it }
        val f = find(game, kind) ?: return@withContext (
            // an Android game with no art yet still shows its app icon as cover/grid icon
            if (kind == Kind.COVER || kind == Kind.ICON || kind == Kind.HERO) AppGames.appOf(game)?.let { app ->
                Folders.style("app:" + app.id).activeArt.takeIf { it.isNotEmpty() && File(it).isFile }?.let { path ->
                    runCatching { BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() }.getOrNull()
                } ?: if (kind == Kind.HERO) null else AppsRepo.icon(app)
            } else null
        )
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxPx || bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
            val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            bmp?.asImageBitmap()?.also { mem.put(key, it) }
        }.getOrNull()
    }
}

@Composable
fun rememberArt(game: Game?, kind: Art.Kind): ImageBitmap? {
    val state = produceState<ImageBitmap?>(initialValue = null, game?.id, kind, Art.version) {
        value = if (game == null) null else Art.load(game, kind)
    }
    return state.value
}
