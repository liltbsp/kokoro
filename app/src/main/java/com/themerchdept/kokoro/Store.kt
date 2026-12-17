package com.themerchdept.kokoro

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

data class Settings(
    val palette: String = "pink",
    /** false: menu on the secondary display (bottom), showcase on the primary (top). */
    val swap: Boolean = false,
    /** Where games open: 0 primary display, 1 secondary display, 2 let Android decide. */
    val gameDisplay: Int = 0,
    /** Nintendo layout swaps confirm/back (A/B) and X/Y. */
    val nintendo: Boolean = false,
    val sounds: Boolean = true,
    val bgm: Boolean = false,
    val romsRoot: String = "",
    val emuFor: Map<String, String> = emptyMap(),
    /** -1 = random every launch, otherwise a fixed loading screen index. */
    val loader: Int = -1,
    /** Small moving elements in the negative space. */
    val ambient: Boolean = true,
    /** Tile shape: 0 soft chamfer, 1 rounded, 2 circle, 3 squircle, 4 hexagon, 5 random per tile. */
    val shape: Int = 0,
    /** Launch animation length: 0 quick, 1 normal, 2 full. */
    val launchSpeed: Int = 1,
    val bootAnim: Boolean = true,
    val haptics: Boolean = true,
    /** Fetch art for newly found games automatically after a scan (needs an iiDB key or uses libretro). */
    val autoScrape: Boolean = true,
    /** Icons per page on Home and Apps: index into Grid.sizes (default 4×3). */
    val gridSize: Int = 2,
    /** Banner on the showcase screen when a notification arrives. */
    val notifPopups: Boolean = true,
    /** Game jingles: 0 off, 1 on highlight, 2 on launch, 3 both. */
    val jingleMode: Int = 1,
    /** Faint full-screen game art behind the showcase. */
    val wallpaper: Boolean = true,
    /** KOKOBOARD trackpad speed 1..5. */
    val trackSpeed: Int = 3,
    /** Trackpad cursor: index into Cursors.names. */
    val cursor: Int = 0,
    /** Folders default to the full-bleed art grid instead of the list. */
    val artGrid: Boolean = false,
    /** Controller shortcut for KOKOBOARD/trackpad: 0 off, 1 L3+R3, 2 SELECT+L3, 3 SELECT+R3. */
    val kbShortcut: Int = 1,
    /** Free KOKORO's memory and go quiet while a game runs. */
    val lowRam: Boolean = false,
    /** Keep KOKORO light all the time: small caches, no video, GIFs or background motion. */
    val alwaysLite: Boolean = false,
    /** Bottom screen during play: 0 full Now Playing, 1 minimal, 2 off (black). */
    val npScreen: Int = 0,
    /** Music source folder ("" = Kokoro/music + Music). */
    val musicDir: String = "",
    val musicShuffle: Boolean = true,
    /** 0..10 */
    val musicVolume: Int = 7,
    /** Keep launcher music playing while a game runs. */
    val musicInGames: Boolean = false,
    /** KOKOMANAGER answers the AYN button instead of AYN's stock menu. */
    val kokoManager: Boolean = true,
    /** Switch performance/fan per game automatically. */
    val gameProfiles: Boolean = true,
    /** Bifrost preset KOKORO keeps playing on the sticks ("" = Bifrost decides). */
    val ledPreset: String = "",
    /** Right-edge swipe for notifications: 0 KOKORO only, 1 everywhere but games, 2 everywhere. */
    val edgeNotifs: Int = 1,
    /** App icons: 0 normal, 1 stamped in the theme's ink. */
    val iconStyle: Int = 0,
    /** Brightness cut-off for stamped icons, 0..255. */
    val iconThreshold: Int = 128,
    /** KOKOMANAGER screenshots: 0 top, 1 bottom, 2 both. */
    val shotTarget: Int = 0,
    /** Keep KOKOMANAGER open when opening Blip (true = background, false = close). */
    val blipBackground: Boolean = false,
    /** KOKOMANAGER's brightness / volume sliders act on: 0 top screen, 1 bottom screen, 2 both. */
    val briTarget: Int = 2,
    val volTarget: Int = 2,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("palette", palette); put("swap", swap); put("gameDisplay", gameDisplay)
        put("nintendo", nintendo); put("sounds", sounds); put("bgm", bgm); put("romsRoot", romsRoot)
        put("loader", loader); put("ambient", ambient)
        put("shape", shape); put("launchSpeed", launchSpeed); put("bootAnim", bootAnim)
        put("haptics", haptics); put("autoScrape", autoScrape); put("gridSize", gridSize); put("notifPopups", notifPopups); put("jingleMode", jingleMode); put("wallpaper", wallpaper); put("trackSpeed", trackSpeed); put("cursor", cursor); put("artGrid", artGrid); put("kbShortcut", kbShortcut); put("lowRam", lowRam); put("alwaysLite", alwaysLite); put("npScreen", npScreen); put("musicDir", musicDir); put("musicShuffle", musicShuffle); put("musicVolume", musicVolume); put("musicInGames", musicInGames); put("kokoManager", kokoManager); put("gameProfiles", gameProfiles); put("ledPreset", ledPreset); put("edgeNotifs", edgeNotifs); put("iconStyle", iconStyle); put("iconThreshold", iconThreshold); put("shotTarget", shotTarget); put("blipBackground", blipBackground); put("briTarget", briTarget); put("volTarget", volTarget)
        put("emuFor", JSONObject().apply { emuFor.forEach { (k, v) -> put(k, v) } })
    }

    companion object {
        fun fromJson(o: JSONObject): Settings {
            val emu = HashMap<String, String>()
            o.optJSONObject("emuFor")?.let { e -> e.keys().forEach { k -> emu[k] = e.optString(k) } }
            return Settings(
                palette = o.optString("palette", "pink"),
                swap = o.optBoolean("swap", false),
                gameDisplay = o.optInt("gameDisplay", 0),
                nintendo = o.optBoolean("nintendo", false),
                sounds = o.optBoolean("sounds", true),
                bgm = o.optBoolean("bgm", false),
                romsRoot = o.optString("romsRoot", ""),
                emuFor = emu,
                loader = o.optInt("loader", -1),
                ambient = o.optBoolean("ambient", true),
                shape = o.optInt("shape", 0),
                launchSpeed = o.optInt("launchSpeed", 1),
                bootAnim = o.optBoolean("bootAnim", true),
                haptics = o.optBoolean("haptics", true),
                autoScrape = o.optBoolean("autoScrape", true),
                gridSize = o.optInt("gridSize", 2),
                notifPopups = o.optBoolean("notifPopups", true),
                jingleMode = o.optInt("jingleMode", 1),
                wallpaper = o.optBoolean("wallpaper", true),
                trackSpeed = o.optInt("trackSpeed", 3),
                cursor = o.optInt("cursor", 0),
                artGrid = o.optBoolean("artGrid", false),
                kbShortcut = o.optInt("kbShortcut", 1),
                lowRam = o.optBoolean("lowRam", false),
                alwaysLite = o.optBoolean("alwaysLite", false),
                npScreen = o.optInt("npScreen", 0),
                musicDir = o.optString("musicDir", ""),
                musicShuffle = o.optBoolean("musicShuffle", true),
                musicVolume = o.optInt("musicVolume", 7),
                musicInGames = o.optBoolean("musicInGames", false),
                kokoManager = o.optBoolean("kokoManager", true),
                gameProfiles = o.optBoolean("gameProfiles", true),
                ledPreset = o.optString("ledPreset", ""),
                edgeNotifs = o.optInt("edgeNotifs", 1),
                iconStyle = o.optInt("iconStyle", 0),
                iconThreshold = o.optInt("iconThreshold", 128),
                shotTarget = o.optInt("shotTarget", 0),
                blipBackground = o.optBoolean("blipBackground", false),
                briTarget = o.optInt("briTarget", 2),
                volTarget = o.optInt("volTarget", 2),
            )
        }
    }
}

data class GameStat(val plays: Int = 0, val seconds: Long = 0, val last: Long = 0, val longest: Long = 0)

data class Badge(val id: String, val title: String, val desc: String)

object Store {
    private lateinit var prefs: SharedPreferences

    var settings by mutableStateOf(Settings())
        private set
    var favorites by mutableStateOf<Set<String>>(emptySet())
        private set
    var stats by mutableStateOf<Map<String, GameStat>>(emptyMap())
        private set
    var unlocked by mutableStateOf<Map<String, Long>>(emptyMap())
        private set
    private var flags: Set<String> = emptySet()

    /** Apps pinned to the home grid ("pkg/activity"). */
    var pinned by mutableStateOf<List<String>>(emptyList())
        private set
    /** Custom app icons: "pkg/activity" -> png path in app storage. */
    var appIcons by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    /** Custom ordering per list (home, apps, games:<col>). */
    var orders by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set
    var iidbKey by mutableStateOf("")
        private set
    /** Up to 5 apps on the dock along the bottom of the showcase screen ("pkg/activity"). */
    var dock by mutableStateOf<List<String>>(emptyList())
        private set
    const val DOCK_SIZE = 5

    /** Android apps you've marked TREAT AS A GAME (ids "pkg/activity"): they get play time, art, GIFs... like any game. */
    var gameApps by mutableStateOf<Set<String>>(emptySet())
        private set

    fun toggleGameApp(id: String): Boolean {
        gameApps = if (id in gameApps) gameApps - id else gameApps + id
        prefs.edit().putStringSet("gameApps", gameApps).apply()
        Library.renamed()
        return id in gameApps
    }

    /** Your own names for games ("game:<id>") and apps ("app:<pkg/activity>"). */
    var names by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    fun setName(key: String, name: String?) {
        val n = name?.trim()
        names = if (n.isNullOrEmpty()) names - key else names + (key to n)
        val o = JSONObject()
        names.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("names", o.toString()).apply()
        if (key.startsWith("game:") || (key.startsWith("app:") && key.removePrefix("app:") in gameApps)) Library.renamed()
        if (key.startsWith("game:")) Scraper.forgetMiss(key.removePrefix("game:"))
    }

    /** Apps whose own icon (in its ICON LOOK) fills the whole tile. */
    var iconFull by mutableStateOf<Set<String>>(emptySet())
        private set

    fun toggleIconFull(id: String): Boolean {
        iconFull = if (id in iconFull) iconFull - id else iconFull + id
        prefs.edit().putStringSet("iconFull", iconFull).apply()
        return id in iconFull
    }

    /** Per-app ICON LOOK: 0 auto, 1 normal, 2 stamp, 3 stamp inverted. */
    var iconFx by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    fun setIconFx(id: String, mode: Int) {
        iconFx = if (mode == 0) iconFx - id else iconFx + (id to mode)
        prefs.edit().putString("iconFx", JSONObject().apply { iconFx.forEach { (k, v) -> put(k, v) } }.toString()).apply()
    }

    /** Hidden apps ("app:pkg/activity") and games (game id). */
    var hidden by mutableStateOf<Set<String>>(emptySet())
        private set

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("kokoro", Context.MODE_PRIVATE)
        // A brand-new install (e.g. after an update that needed an uninstall): ask Backup to restore once storage is readable.
        if (!prefs.contains("settings") && !prefs.contains("restoreChecked")) Backup.pendingRestore = true
        Backup.attach(prefs)
        load()
    }

    /** (Re)reads everything from prefs into state. */
    fun load() {
        settings = runCatching { Settings.fromJson(JSONObject(prefs.getString("settings", "{}")!!)) }.getOrDefault(Settings())
        if (settings.romsRoot.isEmpty()) settings = settings.copy(romsRoot = romCandidates().firstOrNull() ?: defaultRoms())
        favorites = runCatching { JSONArray(prefs.getString("favorites", "[]")).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }.getOrDefault(emptySet())
        stats = runCatching {
            val o = JSONObject(prefs.getString("stats", "{}")!!)
            buildMap {
                o.keys().forEach { k ->
                    val s = o.getJSONObject(k)
                    put(k, GameStat(s.optInt("p"), s.optLong("s"), s.optLong("l"), s.optLong("x")))
                }
            }
        }.getOrDefault(emptyMap())
        unlocked = runCatching {
            val o = JSONObject(prefs.getString("badges", "{}")!!)
            buildMap { o.keys().forEach { put(it, o.getLong(it)) } }
        }.getOrDefault(emptyMap())
        flags = prefs.getStringSet("flags", emptySet())?.toSet() ?: emptySet()
        pinned = runCatching { JSONArray(prefs.getString("pinned", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
        appIcons = runCatching {
            val o = JSONObject(prefs.getString("appIcons", "{}")!!)
            buildMap { o.keys().forEach { put(it, o.getString(it)) } }
        }.getOrDefault(emptyMap())
        orders = runCatching {
            val o = JSONObject(prefs.getString("orders", "{}")!!)
            buildMap { o.keys().forEach { k -> val a = o.getJSONArray(k); put(k, (0 until a.length()).map { a.getString(it) }) } }
        }.getOrDefault(emptyMap())
        iidbKey = prefs.getString("iidbKey", "") ?: ""
        dock = runCatching { JSONArray(prefs.getString("dock", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
        hidden = prefs.getStringSet("hidden", emptySet())?.toSet() ?: emptySet()
        iconFull = prefs.getStringSet("iconFull", emptySet())?.toSet() ?: emptySet()
        iconFx = runCatching {
            val o = JSONObject(prefs.getString("iconFx", "{}")!!)
            buildMap { o.keys().forEach { put(it, o.getInt(it)) } }
        }.getOrDefault(emptyMap())
        Folders.load(prefs)
        gameApps = prefs.getStringSet("gameApps", emptySet())?.toSet() ?: emptySet()
        names = runCatching {
            val o = JSONObject(prefs.getString("names", "{}")!!)
            buildMap { o.keys().forEach { put(it, o.getString(it)) } }
        }.getOrDefault(emptyMap())
        if (iidbKey.isEmpty()) {
            runCatching { File(Environment.getExternalStorageDirectory(), "Kokoro/iidb_key.txt").readText().trim() }
                .getOrNull()?.takeIf { it.isNotEmpty() }?.let { setIidbKey(it) }
        }
        unlock("boot")
    }

    // ---------------- settings ----------------
    fun update(f: (Settings) -> Settings) {
        settings = f(settings)
        prefs.edit().putString("settings", settings.toJson().toString()).apply()
    }

    fun defaultRoms(): String = File(Environment.getExternalStorageDirectory(), "ROMs").absolutePath

    /** ROM folders found on internal storage and SD cards. */
    fun romCandidates(): List<String> {
        val names = listOf("ROMs", "Roms", "roms", "ROMS", "Emulation/roms")
        val roots = buildList {
            add(Environment.getExternalStorageDirectory())
            File("/storage").listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" }?.let { addAll(it) }
        }
        val out = LinkedHashSet<String>()
        roots.forEach { r -> names.forEach { n -> File(r, n).takeIf { it.isDirectory }?.let { out.add(it.absolutePath) } } }
        return out.toList()
    }

    // ---------------- apps, icons, ordering, keys ----------------
    fun isPinned(id: String) = id in pinned

    fun togglePin(id: String): Boolean {
        pinned = if (id in pinned) pinned - id else pinned + id
        prefs.edit().putString("pinned", JSONArray(pinned).toString()).apply()
        return id in pinned
    }

    fun inDock(id: String) = id in dock

    /** Adds/removes an app on the dock. Returns null on success or an error message. */
    fun toggleDock(id: String): String? {
        if (id in dock) dock = dock - id
        else if (dock.size >= DOCK_SIZE) return "DOCK IS FULL · REMOVE ONE FIRST"
        else dock = dock + id
        saveDock()
        return null
    }

    fun moveDock(from: Int, to: Int) {
        if (from !in dock.indices || to !in dock.indices) return
        dock = dock.toMutableList().apply { add(to, removeAt(from)) }
        saveDock()
    }

    private fun saveDock() = prefs.edit().putString("dock", JSONArray(dock).toString()).apply()

    fun setAppIcon(id: String, path: String?) {
        appIcons = if (path == null) appIcons - id else appIcons + (id to path)
        val o = JSONObject()
        appIcons.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("appIcons", o.toString()).apply()
    }

    fun setOrder(key: String, ids: List<String>) {
        orders = orders + (key to ids)
        val o = JSONObject()
        orders.forEach { (k, v) -> o.put(k, JSONArray(v)) }
        prefs.edit().putString("orders", o.toString()).apply()
    }

    /** Applies a saved custom order: known ids first in saved order, new items after in default order. */
    fun <T> ordered(key: String, items: List<T>, id: (T) -> String): List<T> {
        val order = orders[key] ?: return items
        val pos = order.withIndex().associate { it.value to it.index }
        return items.withIndex().sortedWith(compareBy({ pos[id(it.value)] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
    }

    @JvmName("saveIidbKey")
    fun setIidbKey(k: String) {
        iidbKey = k.trim()
        prefs.edit().putString("iidbKey", iidbKey).apply()
    }

    fun isHidden(id: String) = id in hidden

    fun hide(id: String) {
        hidden = hidden + id
        prefs.edit().putStringSet("hidden", hidden).apply()
    }

    fun unhideAll(): Int {
        val n = hidden.size
        hidden = emptySet()
        prefs.edit().putStringSet("hidden", hidden).apply()
        return n
    }

    // ---------------- favorites ----------------
    fun isFav(id: String) = id in favorites

    fun toggleFav(id: String): Boolean {
        favorites = if (id in favorites) favorites - id else favorites + id
        prefs.edit().putString("favorites", JSONArray(favorites.toList()).toString()).apply()
        if (favorites.size >= 10) unlock("collector")
        return id in favorites
    }

    // ---------------- sessions & stats ----------------
    fun stat(id: String): GameStat = stats[id] ?: GameStat()

    fun startSession(game: Game) {
        val now = System.currentTimeMillis()
        prefs.edit().putString("session", JSONObject().put("id", game.id).put("t", now).toString()).apply()
        val s = stat(game.id)
        putStat(game.id, s.copy(plays = s.plays + 1, last = now))
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (hour in 0..4) addFlag("nightowl")
        checkBadges()
    }

    /** Closes the running session (if any). Returns (game id, seconds) for the welcome-back toast. */
    fun endSession(): Pair<String, Long>? {
        val raw = prefs.getString("session", null) ?: return null
        prefs.edit().remove("session").apply()
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val id = o.optString("id")
        val secs = ((System.currentTimeMillis() - o.optLong("t")) / 1000).coerceIn(0, 12 * 3600)
        val s = stat(id)
        putStat(id, s.copy(seconds = s.seconds + secs, longest = maxOf(s.longest, secs)))
        checkBadges()
        return id to secs
    }

    private fun putStat(id: String, s: GameStat) {
        stats = stats + (id to s)
        val o = JSONObject()
        stats.forEach { (k, v) -> o.put(k, JSONObject().put("p", v.plays).put("s", v.seconds).put("l", v.last).put("x", v.longest)) }
        prefs.edit().putString("stats", o.toString()).apply()
    }

    private fun addFlag(f: String) {
        flags = flags + f
        prefs.edit().putStringSet("flags", flags).apply()
    }

    val totalSeconds: Long get() = stats.values.sumOf { it.seconds }
    val totalPlays: Int get() = stats.values.sumOf { it.plays }

    // ---------------- badges ----------------
    val badges = listOf(
        Badge("boot", "FIRST BOOT", "Started Kokoro for the first time."),
        Badge("first", "PLAYER 1", "Launched your first game."),
        Badge("s10", "REGULAR", "10 play sessions."),
        Badge("s50", "DEVOTED", "50 play sessions."),
        Badge("h1", "WARMED UP", "1 hour of total play time."),
        Badge("h10", "HIGH SCORE", "10 hours of total play time."),
        Badge("h50", "LEGEND", "50 hours of total play time."),
        Badge("sys5", "GLOBETROTTER", "Played games on 5 different systems."),
        Badge("collector", "COLLECTOR", "10 favourites saved."),
        Badge("nightowl", "NIGHT OWL", "Started a game between midnight and 5am."),
        Badge("marathon", "MARATHON", "One session longer than 2 hours."),
        Badge("loyal", "LOYAL", "Played the same game 10 times."),
    )

    fun checkBadges() {
        val plays = totalPlays
        val secs = totalSeconds
        if (plays >= 1) unlock("first")
        if (plays >= 10) unlock("s10")
        if (plays >= 50) unlock("s50")
        if (secs >= 3600) unlock("h1")
        if (secs >= 36000) unlock("h10")
        if (secs >= 180000) unlock("h50")
        if (stats.filterValues { it.plays > 0 }.keys.map { it.substringBefore('/') }.toSet().size >= 5) unlock("sys5")
        if (favorites.size >= 10) unlock("collector")
        if ("nightowl" in flags) unlock("nightowl")
        if (stats.values.any { it.longest >= 7200 }) unlock("marathon")
        if (stats.values.any { it.plays >= 10 }) unlock("loyal")
    }

    private fun unlock(id: String) {
        if (id in unlocked) return
        unlocked = unlocked + (id to System.currentTimeMillis())
        val o = JSONObject()
        unlocked.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("badges", o.toString()).apply()
        if (id != "boot") AppState.pendingBadge = badges.firstOrNull { it.id == id }
    }
}
