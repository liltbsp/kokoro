package com.themerchdept.kokoro

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Opens other apps (and their own shortcuts) on the top screen, where games and apps live. */
object Shortcuts {
    private val ctx get() = App.instance

    fun installed(pkg: String): Boolean = runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    private fun topOpts(): Bundle = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()

    /** Opens [pkg]'s main screen on the top display. */
    fun open(pkg: String, name: String): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) { AppState.error("$name ISN'T INSTALLED"); return false }
        return runCatching {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED), topOpts()); true
        }.getOrElse { AppState.error("CAN'T OPEN $name"); false }
    }

    /** Starts the app's own launcher shortcut whose label contains one of [words] (KOKORO is the home app, so it may). */
    fun startShortcut(pkg: String, words: List<String>): Boolean = runCatching {
        val la = ctx.getSystemService(LauncherApps::class.java)
        if (!la.hasShortcutHostPermission()) return false
        val q = LauncherApps.ShortcutQuery().setPackage(pkg).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
        )
        val list = la.getShortcuts(q, Process.myUserHandle()) ?: return false
        val hit = words.firstNotNullOfOrNull { w ->
            list.firstOrNull { s -> "${s.shortLabel} ${s.longLabel ?: ""}".lowercase().contains(w) && s.isEnabled }
        } ?: return false
        la.startShortcut(pkg, hit.id, null, topOpts(), Process.myUserHandle())
        true
    }.getOrDefault(false)

    /**
     * Opens [pkg] and then puts back what was in front on the top screen (the running game, or KOKORO),
     * so the app starts up behind everything.
     */
    fun openBehind(pkg: String, name: String) {
        if (!open(pkg, name)) return
        AppState.scope.launch { delay(900); reclaimFront() }
    }

    /** The app that was last in front on the top screen (from KOKORO's accessibility service). */
    @Volatile private var frontPkg: String? = null
    private val notFront = setOf("com.android.systemui", "android", Thor.STOCK, "net.blip.android", ProtonVpn.PKG, "com.themerchdept.kokomanager")

    fun noteForeground(pkg: String, cls: String) {
        if (pkg in notFront) return
        if (pkg == Siblings.KOKORO && "MainActivity" !in cls) return // KOKORO's bottom screen or its pop-ups
        frontPkg = pkg
    }

    /** Hands the top screen back to whatever you were doing: the app that was in front, else the game, else KOKORO. */
    fun reclaimFront() {
        runCatching {
            val pkg = frontPkg ?: if (AppState.nowPlaying != null) Emulators.lastPkg else null
            val back = pkg?.takeIf { it != ctx.packageName && it != Siblings.KOKORO }?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
            if (back != null) ctx.startActivity(back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), topOpts())
            else if (Siblings.isKokoro) ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), topOpts())
            else ctx.packageManager.getLaunchIntentForPackage(Siblings.KOKORO)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), topOpts()) }
        }
    }

    fun systemSettings() {
        runCatching {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), topOpts())
        }.onFailure { AppState.error("COULDN'T OPEN SETTINGS") }
    }
}

/** Proton VPN: shows whether a VPN is up; A starts its quick connect / disconnect shortcut, or opens the app. */
object ProtonVpn {
    const val PKG = "ch.protonvpn.android"
    var connected by mutableStateOf(false)
        private set

    fun refresh() {
        connected = runCatching {
            val cm = App.instance.getSystemService(ConnectivityManager::class.java)
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        }.getOrDefault(false)
    }

    /** Proton's quick-settings tile (the switch in the notification shade), found from its manifest. */
    private fun tile(): String? = runCatching {
        App.instance.packageManager.queryIntentServices(Intent("android.service.quicksettings.action.QS_TILE").setPackage(PKG), 0)
            .firstOrNull()?.serviceInfo?.let { "${it.packageName}/${it.name}" }
    }.getOrNull()

    /**
     * Connects or disconnects without opening Proton: KOKORO taps Proton's own switch in the quick-settings
     * shade through the Thor's helper (adding it to the shade first if it isn't there). If that can't work,
     * it falls back to Proton's quick-connect shortcut and puts KOKORO (or your game) straight back in front.
     */
    fun press() {
        if (!Shortcuts.installed(PKG)) { AppState.error("PROTON VPN ISN'T INSTALLED"); return }
        val was = connected
        AppState.toast(if (was) "DISCONNECTING VPN" else "CONNECTING VPN")
        AppState.scope.launch {
            suspend fun changed(secs: Int): Boolean { repeat(secs) { delay(1000); refresh(); if (connected != was) return true }; return false }
            // 1) Proton's own switch in the notification shade: connects/disconnects without opening Proton
            val t = tile()
            if (t != null && PServer.available) {
                PServer.run("cmd statusbar add-tile $t; cmd statusbar click-tile $t")
                if (changed(10)) return@launch
            }
            // 2) Proton's quick-connect shortcut, then straight back to whatever you were doing (Proton may flash)
            val words = if (was) listOf("disconnect") else listOf("quick connect", "fastest", "connect")
            if (Shortcuts.startShortcut(PKG, words)) {
                delay(900); Shortcuts.reclaimFront()
                if (changed(10)) return@launch
            }
            AppState.error(if (was) "PROTON VPN IS STILL CONNECTED" else "PROTON VPN DIDN'T CONNECT · CHECK IT'S SIGNED IN")
        }
    }
}

/**
 * PULSE (keiretrogaming's performance app). It has no public API, so KOKOMANAGER drives it the way you would:
 * its quick-settings tile (which steps through power tiers when it's set to cycle) and opening the app.
 * Found by its app name, so it works whatever its package is called.
 */
object Pulse {
    @Volatile private var cached: String? = null

    fun pkg(): String? = cached ?: runCatching {
        val pm = App.instance.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.loadLabel(pm).toString().trim().startsWith("pulse", ignoreCase = true) }
            // more than one "Pulse"? the one with a quick-settings tile is PULSE
            .let { l -> l.firstOrNull { tile(it.activityInfo.packageName) != null } ?: l.firstOrNull() }
            ?.activityInfo?.packageName
    }.getOrNull()?.also { cached = it }

    val installed get() = pkg() != null

    private fun tile(p: String): String? = runCatching {
        App.instance.packageManager.queryIntentServices(Intent("android.service.quicksettings.action.QS_TILE").setPackage(p), 0)
            .firstOrNull()?.serviceInfo?.let { "${it.packageName}/${it.name}" }
    }.getOrNull()

    fun open() {
        val p = pkg() ?: run { AppState.error("PULSE ISN'T INSTALLED"); return }
        Siblings.open(p, "PULSE")
    }

    /** Taps PULSE's quick-settings tile through the Thor's helper (adding it to the shade first if needed). */
    fun nextTier() {
        val p = pkg() ?: run { AppState.error("PULSE ISN'T INSTALLED"); return }
        val t = tile(p)
        if (t == null || !PServer.available) { AppState.error("PULSE'S TILE ISN'T REACHABLE · OPENING PULSE"); open(); return }
        AppState.scope.launch { PServer.run("cmd statusbar add-tile $t; cmd statusbar click-tile $t") }
        AppState.toast("PULSE · NEXT POWER TIER")
    }
}

/**
 * ClusterTune (CPU/GPU limits). Its content-provider API lists and applies profiles; the first time,
 * ClusterTune asks you to allow KOKORO.
 */
object ClusterTune {
    const val PKG = "com.aure.clustertune"
    private val uri = Uri.parse("content://com.aure.clustertune.api")

    var profiles by mutableStateOf<List<String>>(emptyList())
        private set
    var current by mutableStateOf<String?>(null)
        private set
    var status by mutableStateOf("")
        private set

    private suspend fun call(method: String, arg: String? = null): JSONObject? = withContext(Dispatchers.IO) {
        val b = runCatching {
            App.instance.contentResolver.call(uri, method, arg, Bundle().apply { putInt("api_version", 1) })
        }.getOrNull() ?: run { status = if (Shortcuts.installed(PKG)) "NO ANSWER" else "NOT INSTALLED"; return@withContext null }
        if (!b.getBoolean("ok")) {
            status = when (b.getString("code")) {
                "access_pending" -> "ALLOW KOKORO IN CLUSTERTUNE"
                "access_denied" -> "KOKORO IS DENIED IN CLUSTERTUNE"
                "unavailable" -> "CLUSTERTUNE CAN'T TUNE RIGHT NOW"
                else -> (b.getString("message") ?: "ERROR").uppercase().take(40)
            }
            return@withContext null
        }
        status = ""
        runCatching { JSONObject(b.getString("data") ?: "{}") }.getOrNull()
    }

    suspend fun refresh() {
        if (!Shortcuts.installed(PKG)) { status = "NOT INSTALLED"; return }
        call("profile.list")?.optJSONArray("profiles")?.let { a ->
            profiles = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotEmpty() } }
        }
        call("state.get")?.let { s -> current = s.optJSONObject("profile")?.optString("name")?.takeIf { it.isNotEmpty() } ?: "CUSTOM" }
    }

    fun step(d: Int) {
        if (profiles.isEmpty()) { AppState.scope.launch { refresh(); if (status.isNotEmpty()) AppState.error(status) }; return }
        val i = profiles.indexOf(current).let { if (it < 0) 0 else (it + d).mod(profiles.size) }
        val name = profiles[i]
        current = name
        AppState.scope.launch {
            if (call("profile.apply", name) != null) AppState.toast("CLUSTERTUNE · ${name.uppercase()}")
            else AppState.error(status.ifEmpty { "CLUSTERTUNE SAID NO" })
            refresh()
        }
    }

    fun open() = Shortcuts.open(PKG, "CLUSTERTUNE")
}

/**
 * Bifrost (stick LED controller). KOKORO plays one of your saved Bifrost presets through Bifrost's
 * external API. Bifrost treats it as a 1.5 s lease, so KOKORO renews it about once a second while it's on.
 * In Bifrost, turn on "Allow third-party LED control" and "Let apps start presets and reactive modes".
 */
object Bifrost {
    const val PKG = "com.moonbench.bifrost"
    private const val RECEIVER = "com.moonbench.bifrost.external.ExternalApiReceiver"
    private const val PERMISSION = "com.moonbench.bifrost.permission.CONTROL_LEDS"
    private const val A_APPLY = "com.moonbench.bifrost.api.ACTION_APPLY_PRESET"
    private const val A_CLEAR = "com.moonbench.bifrost.api.ACTION_CLEAR"
    private const val A_QUERY = "com.moonbench.bifrost.api.ACTION_QUERY"
    private const val NO_ANSWER = -100

    var presets by mutableStateOf<List<String>>(emptyList())
        private set
    var status by mutableStateOf("")
        private set
    /** The preset KOKORO is playing ("" = Bifrost runs on its own). */
    val active: String get() = Store.settings.ledPreset

    val installed: Boolean get() = Shortcuts.installed(PKG)

    private val ctx get() = App.instance
    private val token: PendingIntent by lazy {
        PendingIntent.getBroadcast(ctx, 0, Intent("${ctx.packageName}.BIFROST_ID").setPackage(ctx.packageName), PendingIntent.FLAG_IMMUTABLE)
    }
    private var beat: Job? = null

    private fun intent(action: String) = Intent(action).apply {
        setClassName(PKG, RECEIVER)
        putExtra("apiVersion", 2)
        putExtra("callerToken", token)
    }

    private fun explain(code: Int): String = when (code) {
        -1 -> "IN BIFROST: TURN ON ALLOW THIRD-PARTY LED CONTROL"
        -7 -> "IN BIFROST: TURN ON LET APPS START PRESETS"
        -8 -> "THAT PRESET NEEDS BIFROST'S SCREEN CAPTURE"
        -9 -> "OPEN BIFROST SO ITS LIGHTS ARE RUNNING"
        -5 -> "BIFROST IS BUSY, TRY AGAIN"
        1 -> "BIFROST DOESN'T HAVE THAT PRESET"
        -2, -6 -> "UPDATE BIFROST: THIS VERSION CAN'T SHARE PRESETS"
        -3 -> "BIFROST DIDN'T UNDERSTAND THE REQUEST"
        -4 -> "BIFROST COULDN'T TELL IT WAS KOKORO"
        else -> "BIFROST SAID NO ($code)"
    }

    private fun ordered(i: Intent, done: (Int, String?) -> Unit) {
        runCatching {
            ctx.sendOrderedBroadcast(i, PERMISSION, object : BroadcastReceiver() {
                override fun onReceive(c: Context, r: Intent) = done(resultCode, resultData)
            }, null, NO_ANSWER, null, null)
        }.onFailure { done(-100, null) }
    }

    /** Asks Bifrost for your saved presets. */
    fun refresh() {
        if (!installed) { presets = emptyList(); status = "NOT INSTALLED"; return }
        ordered(intent(A_QUERY)) { code, data ->
            if (data == null) { status = if (code == NO_ANSWER) "OPEN BIFROST ONCE" else explain(code); return@ordered }
            runCatching {
                val o = JSONObject(data)
                if (!o.optBoolean("enabled", true)) { status = explain(-1); return@ordered }
                val a = o.optJSONArray("presets")
                presets = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotEmpty() } }
                status = if (!o.optBoolean("serviceRunning", true)) explain(-9) else ""
            }
        }
    }

    /** Plays [name] until you pick another or turn it off. */
    fun play(name: String) {
        Store.update { it.copy(ledPreset = name) }
        ordered(intent(A_APPLY).apply { putExtra("presetName", name); putExtra("priority", 60); putExtra("until", "EXPLICIT_CLEAR") }) { code, _ ->
            if (code != 0) { val m = if (code == NO_ANSWER) "BIFROST ISN'T RUNNING · OPEN IT ONCE" else explain(code); AppState.error(m); status = m }
            else status = ""
        }
        startBeat()
    }

    /** Hands the lights back to Bifrost's own settings. */
    fun off() {
        Store.update { it.copy(ledPreset = "") }
        beat?.cancel(); beat = null
        runCatching { ctx.sendBroadcast(intent(A_CLEAR), PERMISSION) }
    }

    fun step(d: Int) {
        val all = listOf("") + presets
        val i = all.indexOf(active).let { if (it < 0) 0 else (it + d).mod(all.size) }
        if (all[i].isEmpty()) off() else play(all[i])
    }

    private fun startBeat() {
        beat?.cancel()
        beat = AppState.scope.launch {
            while (isActive && active.isNotEmpty()) {
                delay(900)
                val i = intent(A_APPLY).apply { putExtra("presetName", active); putExtra("priority", 60); putExtra("until", "EXPLICIT_CLEAR") }
                runCatching { ctx.sendBroadcast(i, PERMISSION) }
            }
        }
    }

    /** After KOKORO starts: carry on with the preset you picked. */
    fun resume() {
        if (active.isEmpty() || !installed) return
        AppState.scope.launch { delay(5000); if (active.isNotEmpty()) play(active) }
    }
}


/** KOKORO, KOKOMANAGER and KOKOBOARD are three apps built from this code; this opens one from another. */
object Siblings {
    const val KOKORO = "com.themerchdept.kokoro"
    const val MANAGER = "com.themerchdept.kokomanager"
    const val BOARD = "com.themerchdept.kokoboard"

    val isKokoro get() = BuildConfig.FLAVOR == "kokoro"
    val isManager get() = BuildConfig.FLAVOR == "manager"
    val isBoard get() = BuildConfig.FLAVOR == "board"

    fun installed(pkg: String) = Shortcuts.installed(pkg)

    fun open(pkg: String, name: String) {
        val ctx = App.instance
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) { AppState.error("$name ISN'T INSTALLED · GET IT FROM THE KOKORO RELEASES"); return }
        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { AppState.error("CAN'T OPEN $name") }
    }

    /** Pops KOKOMANAGER open (its launcher just shows the panel and steps aside). */
    /** KOKOMANAGER's SWAP SCREENS: asks KOKORO (if it's running) to swap its two screens, like a single Select tap. */
    const val SWAP = "com.themerchdept.kokoro.action.SWAP_SCREENS"
    /** Only apps signed like these three can send each other that. */
    const val PERM = "com.themerchdept.kokoro.permission.SIBLINGS"

    fun swapKokoro() {
        val ctx = App.instance
        if (!installed(KOKORO)) { AppState.error("KOKORO ISN'T INSTALLED"); return }
        runCatching {
            ctx.sendOrderedBroadcast(Intent(SWAP).setPackage(KOKORO), PERM, object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (resultCode == 1) AppState.toast("KOKORO'S SCREENS SWAPPED") else AppState.error("KOKORO ISN'T RUNNING · OPEN IT ONCE")
                }
            }, null, 0, null, null)
        }.onFailure { AppState.error("COULDN'T REACH KOKORO") }
    }

    /** KOKORO's side: listens for KOKOMANAGER's SWAP SCREENS. */
    fun listen(c: Context) {
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(c, object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) { AppState.swapScreens(); resultCode = 1 }
            }, android.content.IntentFilter(SWAP), PERM, null, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        }
    }

    fun showManager() = open(MANAGER, "KOKOMANAGER")
    fun openBoard() = open(BOARD, "KOKOBOARD")
    fun openKokoro() = open(KOKORO, "KOKORO")
}
