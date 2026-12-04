package com.themerchdept.kokoro

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Rules for a smart folder: it fills itself, like Favorites does. */
data class SmartRule(
    /** "" = every system, otherwise a system id. */
    val system: String = "",
    /** 0 all, 1 favorites, 2 played, 3 never played, 4 played in the last 14 days. */
    val filter: Int = 0,
    /** 0 title, 1 last played, 2 most played. */
    val sort: Int = 0,
    /** Title must contain this text (case-insensitive). */
    val query: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("system", system).put("filter", filter).put("sort", sort).put("query", query)

    companion object {
        val filters = listOf("EVERYTHING", "FAVORITES", "PLAYED", "NEVER PLAYED", "PLAYED THIS FORTNIGHT")
        val sorts = listOf("A → Z", "LAST PLAYED", "MOST PLAYED")
        fun from(o: JSONObject?) = if (o == null) SmartRule() else SmartRule(o.optString("system"), o.optInt("filter"), o.optInt("sort"), o.optString("query"))
    }
}

/** A user folder: a hand-picked mix of games ("game:<id>") and apps ("app:<pkg/activity>"), or a smart folder. */
data class KFolder(
    val id: String,
    val name: String,
    val smart: Boolean = false,
    val items: List<String> = emptyList(),
    val rule: SmartRule = SmartRule(),
) {
    val key get() = "fold:$id"

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("smart", smart)
        .put("items", JSONArray(items)).put("rule", rule.toJson())

    companion object {
        fun from(o: JSONObject) = KFolder(
            o.optString("id"), o.optString("name", "FOLDER"), o.optBoolean("smart"),
            o.optJSONArray("items")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            SmartRule.from(o.optJSONObject("rule")),
        )
    }
}

/**
 * Custom look for any home tile (system folders, collections, user folders):
 * full-panel art, and whether the title and icon are drawn on top.
 */
data class TileStyle(
    val art: String = "",
    val showTitle: Boolean = true,
    val showIcon: Boolean = true,
    /** Rename the tile ("" = default name). */
    val title: String = "",
    /** Glyph override by name ("" = default). */
    val glyph: String = "",
    /** How the folder shows its contents: 0 = default (Settings), 1 = list / labelled tiles, 2 = art grid. */
    val view: Int = 0,
    /** Custom art switched on (kept on disk when switched off). */
    val artOn: Boolean = true,
) {
    /** The art path to actually draw ("" when none or switched off). */
    val activeArt: String get() = if (artOn) art else ""

    fun toJson(): JSONObject = JSONObject().put("art", art).put("showTitle", showTitle).put("showIcon", showIcon).put("title", title).put("glyph", glyph).put("view", view).put("artOn", artOn)

    companion object {
        fun from(o: JSONObject) = TileStyle(o.optString("art"), o.optBoolean("showTitle", true), o.optBoolean("showIcon", true), o.optString("title"), o.optString("glyph"), o.optInt("view"), o.optBoolean("artOn", true))
    }
}

/** One thing inside a folder. */
sealed class FItem(val key: String) {
    class GameItem(val game: Game) : FItem("game:" + game.id)
    class AppItem(val app: AppEntry) : FItem("app:" + app.id)
}

object Folders {
    private var prefs: SharedPreferences? = null

    var all by mutableStateOf<List<KFolder>>(emptyList())
        private set
    var styles by mutableStateOf<Map<String, TileStyle>>(emptyMap())
        private set

    fun load(p: SharedPreferences) {
        prefs = p
        all = runCatching { JSONArray(p.getString("folders", "[]")).let { a -> (0 until a.length()).map { KFolder.from(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
        styles = runCatching {
            val o = JSONObject(p.getString("tileStyles", "{}")!!)
            buildMap { o.keys().forEach { put(it, TileStyle.from(o.getJSONObject(it))) } }
        }.getOrDefault(emptyMap())
    }

    private fun save() {
        prefs?.edit()?.putString("folders", JSONArray(all.map { it.toJson() }).toString())?.apply()
    }

    private fun saveStyles() {
        val o = JSONObject()
        styles.forEach { (k, v) -> o.put(k, v.toJson()) }
        prefs?.edit()?.putString("tileStyles", o.toString())?.apply()
    }

    fun byId(id: String) = all.firstOrNull { it.id == id }

    fun create(name: String, smart: Boolean): KFolder {
        val f = KFolder(System.currentTimeMillis().toString(36), name.trim().uppercase().ifEmpty { if (smart) "SMART FOLDER" else "NEW FOLDER" }, smart)
        all = all + f
        save()
        return f
    }

    fun update(id: String, f: (KFolder) -> KFolder) {
        all = all.map { if (it.id == id) f(it) else it }
        save()
    }

    fun delete(id: String) {
        all = all.filter { it.id != id }
        styles = styles - "fold:$id"
        save(); saveStyles()
    }

    fun toggleItem(id: String, item: String): Boolean {
        var added = false
        update(id) { f -> if (item in f.items) f.copy(items = f.items - item) else { added = true; f.copy(items = f.items + item) } }
        return added
    }

    fun style(key: String) = styles[key] ?: TileStyle()

    /** True when the folder [key] should show a full-bleed art grid (icon art in the tile shape, no labels). */
    fun artGrid(key: String): Boolean = when (style(key).view) { 1 -> false; 2 -> true; else -> Store.settings.artGrid }

    fun setStyle(key: String, f: (TileStyle) -> TileStyle) {
        styles = styles + (key to f(style(key)))
        saveStyles()
    }

    /** What's inside a folder, resolved against the current library and installed apps. */
    fun contents(f: KFolder): List<FItem> {
        if (!f.smart) {
            val lib = Library.index
            val list = f.items.mapNotNull { k ->
                when {
                    k.startsWith("game:") -> lib.byId[k.removePrefix("game:")]?.takeIf { !Store.isHidden(it.id) }?.let { FItem.GameItem(it) }
                    k.startsWith("app:") -> AppsRepo.byId(k.removePrefix("app:"))?.let { if (it.id in Store.gameApps) FItem.GameItem(AppGames.gameFor(it)) else FItem.AppItem(it) }
                    else -> null
                }
            }
            return Store.ordered(f.key, list) { it.key }
        }
        val r = f.rule
        val now = System.currentTimeMillis()
        var games = (if (r.system.isEmpty()) Library.index.games else Library.index.bySystem[r.system] ?: emptyList())
            .filter { !Store.isHidden(it.id) }
        games = when (r.filter) {
            1 -> games.filter { Store.isFav(it.id) }
            2 -> games.filter { Store.stat(it.id).plays > 0 }
            3 -> games.filter { Store.stat(it.id).plays == 0 }
            4 -> games.filter { now - Store.stat(it.id).last < 14L * 86400_000 }
            else -> games
        }
        if (r.query.isNotBlank()) games = games.filter { it.title.contains(r.query.trim(), ignoreCase = true) }
        games = when (r.sort) {
            1 -> games.sortedByDescending { Store.stat(it.id).last }
            2 -> games.sortedByDescending { Store.stat(it.id).seconds }
            else -> games.sortedBy { it.title.lowercase() }
        }
        return games.map { FItem.GameItem(it) }
    }

    fun ruleSummary(r: SmartRule): String = listOfNotNull(
        if (r.system.isEmpty()) "ALL SYSTEMS" else Systems.byId(r.system)?.code,
        SmartRule.filters[r.filter.coerceIn(0, SmartRule.filters.lastIndex)],
        r.query.takeIf { it.isNotBlank() }?.let { "\"${it.uppercase()}\"" },
    ).joinToString(" · ")
}
