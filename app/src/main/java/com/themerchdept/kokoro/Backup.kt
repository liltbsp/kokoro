package com.themerchdept.kokoro

import android.content.SharedPreferences
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Keeps settings, favourites, stats, orders, pins, hidden items and the iiDB key in
 * /storage/emulated/0/Kokoro/kokoro-backup.json so a reinstall (or a new signing key) loses nothing.
 * Art already lives next to the ROMs and custom icons live in Kokoro/icons, so those survive too.
 */
object Backup {
    var pendingRestore = false
    private var prefs: SharedPreferences? = null
    private var job: Job? = null
    private val skip = setOf("session", "restoreChecked")

    fun dir(): File = File(Environment.getExternalStorageDirectory(), "Kokoro")
    fun file(): File = File(dir(), "kokoro-backup.json")
    fun iconDir(): File = File(dir(), "icons")

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && key !in skip) schedule()
    }

    fun attach(p: SharedPreferences) {
        prefs = p
        p.registerOnSharedPreferenceChangeListener(listener)
    }

    /** Debounced write: changes pile up for 1.5s, then one file write. */
    fun schedule() {
        if (pendingRestore) return // never overwrite a good backup with a blank fresh install
        job?.cancel()
        job = AppState.scope.launch {
            delay(1500)
            withContext(Dispatchers.IO) { runCatching { write() } }
        }
    }

    private fun write() {
        val p = prefs ?: return
        if (!Environment.isExternalStorageManager()) return
        val o = JSONObject()
        p.all.forEach { (k, v) ->
            if (k in skip || v == null) return@forEach
            val t = JSONObject()
            when (v) {
                is String -> t.put("t", "s").put("v", v)
                is Boolean -> t.put("t", "b").put("v", v)
                is Int -> t.put("t", "i").put("v", v)
                is Long -> t.put("t", "l").put("v", v)
                is Float -> t.put("t", "f").put("v", v.toDouble())
                is Set<*> -> t.put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                else -> return@forEach
            }
            o.put(k, t)
        }
        val root = JSONObject().put("app", "kokoro").put("v", 1).put("saved", System.currentTimeMillis()).put("prefs", o)
        dir().mkdirs()
        val tmp = File(dir(), "kokoro-backup.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file())
    }

    /**
     * Called whenever storage access is available. On a fresh install, pulls the backup back in.
     * Returns true if something was restored (caller re-reads Store).
     */
    fun tryRestore(): Boolean {
        val p = prefs ?: return false
        if (!pendingRestore || !Environment.isExternalStorageManager()) return false
        pendingRestore = false
        p.edit().putBoolean("restoreChecked", true).apply()
        val f = file()
        if (!f.isFile) { schedule(); return false }
        val o = runCatching { JSONObject(f.readText()).getJSONObject("prefs") }.getOrNull() ?: return false
        val e = p.edit()
        o.keys().forEach { k ->
            val t = o.optJSONObject(k) ?: return@forEach
            when (t.optString("t")) {
                "s" -> e.putString(k, t.optString("v"))
                "b" -> e.putBoolean(k, t.optBoolean("v"))
                "i" -> e.putInt(k, t.optInt("v"))
                "l" -> e.putLong(k, t.optLong("v"))
                "f" -> e.putFloat(k, t.optDouble("v").toFloat())
                "ss" -> t.optJSONArray("v")?.let { a -> e.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
            }
        }
        e.commit()
        return true
    }
}
