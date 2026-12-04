package com.themerchdept.kokoro

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.MediaScannerConnection
import android.os.BatteryManager
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The AYN Thor's hardware, as the stock firmware exposes it (system settings that AYN's own services
 * watch), plus live stats, quick toggles, per-game profiles and the AYN button takeover.
 * Values come from the community's notes on the stock firmware; writes go through [PServer].
 */
object Thor {
    const val STOCK = "com.odin.dualscreen.assistant"
    private const val STOCK_SERVICE = "$STOCK/.services.TccServices"

    // ---- firmware keys (Settings.System) ----
    private const val K_PERF = "performance_mode"            // 0 standard, 1 performance, 2 high
    private const val K_FAN = "fan_Service_mode"             // 0 off, 1 quiet, 4 smart, 5 sport, 6 custom
    private const val K_FAN_PCT = "fan_custom_speed_percentage" // 35..100
    private const val K_LED = "led_light_brightness_percent"  // 0..100
    private const val K_PAD = "controller_style_type"        // 0 xbox, 1 odin, 2 off
    private const val K_DIRECT = "is_charging_separation"    // 0/1
    private const val K_SCREENS = "dual_screen_display_mode" // 0 both on, 1 bottom off

    val perfNames = listOf("STANDARD", "PERFORMANCE", "HIGH")
    val fanModes = listOf(0, 1, 4, 5, 6)
    val fanNames = listOf("OFF", "QUIET", "SMART", "SPORT", "CUSTOM")
    val padModes = listOf(0, 1, 2)
    val padNames = listOf("XBOX", "ODIN", "OFF")

    // ---- live state ----
    var helper by mutableStateOf(false)
        private set
    var perf by mutableIntStateOf(0)
        private set
    var fan by mutableIntStateOf(4)
        private set
    var fanPct by mutableIntStateOf(60)
        private set
    var led by mutableIntStateOf(0)
        private set
    var pad by mutableIntStateOf(0)
        private set
    var direct by mutableStateOf(false)
        private set
    var bottomOff by mutableStateOf(false)
        private set

    var battery by mutableIntStateOf(0)
        private set
    var charging by mutableStateOf(false)
        private set
    var batTemp by mutableFloatStateOf(0f)
        private set
    var cpuTemp by mutableFloatStateOf(0f)
        private set
    var gpuTemp by mutableFloatStateOf(0f)
        private set
    var ramUsed by mutableFloatStateOf(0f)
        private set
    var ramTotal by mutableFloatStateOf(0f)
        private set
    var volume by mutableIntStateOf(0)
        private set
    var volumeMax by mutableIntStateOf(15)
        private set
    var brightness by mutableIntStateOf(128)
        private set
    var wifi by mutableStateOf(false)
        private set
    var bluetooth by mutableStateOf(false)
        private set
    var airplane by mutableStateOf(false)
        private set
    var dnd by mutableStateOf(false)
        private set

    private val ctx get() = App.instance
    private val cr get() = ctx.contentResolver

    private fun sysInt(key: String, def: Int): Int = runCatching { Settings.System.getInt(cr, key) }.getOrDefault(def)
    private fun globalInt(key: String, def: Int): Int = runCatching { Settings.Global.getInt(cr, key) }.getOrDefault(def)

    /** Re-reads everything (cheap; call while the panel is open). */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        helper = PServer.available
        perf = sysInt(K_PERF, perf).coerceIn(0, 2)
        fan = sysInt(K_FAN, fan)
        fanPct = sysInt(K_FAN_PCT, fanPct).coerceIn(35, 100)
        led = sysInt(K_LED, led).coerceIn(0, 100)
        pad = sysInt(K_PAD, pad)
        direct = sysInt(K_DIRECT, 0) == 1
        bottomOff = sysInt(K_SCREENS, 0) == 1
        brightness = sysInt(Settings.System.SCREEN_BRIGHTNESS, brightness)

        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { b ->
            val lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
            val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            battery = lvl * 100 / scale
            charging = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            batTemp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        }
        val mi = ActivityManager.MemoryInfo()
        ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        ramTotal = mi.totalMem / 1_073_741_824f
        ramUsed = (mi.totalMem - mi.availMem) / 1_073_741_824f

        val am = ctx.getSystemService(AudioManager::class.java)
        volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

        wifi = globalInt("wifi_on", 0) != 0
        bluetooth = globalInt("bluetooth_on", 0) != 0
        airplane = globalInt(Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        dnd = ctx.getSystemService(NotificationManager::class.java).currentInterruptionFilter.let {
            it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        }
        readTemps()
    }

    // ---- temperatures: straight from sysfs, or via the root helper if the app can't read it ----
    private val tempFile get() = File(ctx.cacheDir, "thor-temps.txt")
    private var lastDump = 0L

    private fun readTemps() {
        val lines = runCatching {
            File("/sys/class/thermal").listFiles()?.filter { it.name.startsWith("thermal_zone") }?.mapNotNull { z ->
                val t = File(z, "type").readText().trim()
                val v = File(z, "temp").readText().trim()
                "$t $v"
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: run {
            if (helper && SystemClock.uptimeMillis() - lastDump > 2500) {
                lastDump = SystemClock.uptimeMillis()
                val f = tempFile.absolutePath
                PServer.runNow("for z in /sys/class/thermal/thermal_zone*; do echo \"$(cat \$z/type) $(cat \$z/temp)\"; done > $f; chmod 644 $f")
            }
            runCatching { tempFile.readLines() }.getOrNull() ?: emptyList()
        }
        fun maxOf(prefix: String): Float = lines.mapNotNull { l ->
            val p = l.trim().split(" ")
            if (p.size < 2 || !p[0].lowercase().startsWith(prefix)) null
            else p[1].toFloatOrNull()?.let { if (it > 1000f) it / 1000f else it }
        }.filter { it in 1f..150f }.maxOrNull() ?: 0f
        cpuTemp = maxOf("cpu")
        gpuTemp = maxOf("gpu")
    }

    // ---- hardware controls ----
    private fun write(key: String, v: Any, after: () -> Unit = {}) {
        AppState.scope.launch {
            if (!PServer.putSystem(key, v)) AppState.error("THE THOR'S HELPER DIDN'T ANSWER")
            after()
            delay(250); refresh()
        }
    }

    fun changePerf(v: Int) {
        perf = v.coerceIn(0, 2)
        write(K_PERF, perf)
        // the stock menu never lets HIGH run with the fan off
        if (perf == 2 && fan == 0) changeFan(4)
    }

    fun changeFan(mode: Int) {
        if (perf == 2 && mode == 0) { AppState.error("HIGH NEEDS THE FAN ON"); return }
        fan = mode
        write(K_FAN, mode)
    }

    fun changeFanPct(p: Int) {
        fanPct = p.coerceIn(35, 100)
        write(K_FAN_PCT, fanPct)
        if (fan != 6) changeFan(6)
    }

    fun changeLed(p: Int) {
        led = p.coerceIn(0, 100)
        write(K_LED, led) {
            PServer.runNow("am broadcast -a com.ro.external.request.light.adj.action --ei light_brightness ${led * 255 / 100} --ez isShow ${led > 0}")
        }
    }

    fun changePad(mode: Int) { pad = mode; write(K_PAD, mode) }
    fun changeDirect(on: Boolean) { direct = on; write(K_DIRECT, if (on) 1 else 0) }

    fun changeBottomOff(off: Boolean) {
        if (off) KokoManager.hide()
        bottomOff = off
        write(K_SCREENS, if (off) 1 else 0)
    }

    fun cleanMemory() {
        AppState.scope.launch {
            val before = withContext(Dispatchers.IO) { ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.availMem }
            if (helper) PServer.run("am kill-all") else withContext(Dispatchers.IO) {
                val am = ctx.getSystemService(ActivityManager::class.java)
                ctx.packageManager.getInstalledApplications(0).forEach { runCatching { am.killBackgroundProcesses(it.packageName) } }
            }
            delay(900)
            val after = withContext(Dispatchers.IO) { ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.availMem }
            val freed = ((after - before) / 1_048_576).coerceAtLeast(0)
            AppState.toast("MEMORY CLEANED · ${freed}MB FREED")
            refresh()
        }
    }

    // ---- quick controls ----
    fun changeVolume(v: Int) {
        volume = v.coerceIn(0, volumeMax)
        runCatching { ctx.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0) }
    }

    fun changeBrightness(v: Int) {
        brightness = v.coerceIn(1, 255)
        AppState.scope.launch {
            PServer.run("settings put system screen_brightness_mode 0; settings put system screen_brightness $brightness")
        }
    }

    fun toggleWifi() { wifi = !wifi; shell("svc wifi ${if (wifi) "enable" else "disable"}") }
    fun toggleBluetooth() { bluetooth = !bluetooth; shell("svc bluetooth ${if (bluetooth) "enable" else "disable"}") }
    fun toggleAirplane() { airplane = !airplane; shell("cmd connectivity airplane-mode ${if (airplane) "enable" else "disable"}") }
    fun toggleDnd() { dnd = !dnd; shell("cmd notification set_dnd ${if (dnd) "priority" else "off"}") }

    private fun shell(cmd: String) {
        AppState.scope.launch {
            if (!PServer.run(cmd)) AppState.error("THE THOR'S HELPER DIDN'T ANSWER")
            delay(1200); refresh()
        }
    }

    /** Captures the top screen (where the game is) to Pictures/Screenshots. */
    fun screenshot() {
        val dir = File(Environment.getExternalStorageDirectory(), "Pictures/Screenshots")
        val f = File(dir, "KOKORO_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".png")
        AppState.scope.launch {
            if (!PServer.run("mkdir -p ${dir.absolutePath}; screencap -p ${f.absolutePath}")) { AppState.error("SCREENSHOTS NEED THE THOR'S HELPER"); return@launch }
            delay(1500)
            MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), arrayOf("image/png"), null)
            Sfx.play(Sfx.S.FAVE)
            AppState.toast("SCREENSHOT SAVED")
        }
    }

    // ---- per-game profiles: performance + fan, switched when a game starts and put back after ----
    data class Profile(val perf: Int, val fan: Int, val led: String = "")

    var profiles by mutableStateOf<Map<String, Profile>>(emptyMap())
        private set
    private var before: Profile? = null
    private val prefs get() = ctx.getSharedPreferences("kokoro", Context.MODE_PRIVATE)

    private fun loadProfiles() {
        profiles = runCatching {
            val o = JSONObject(prefs.getString("thorProfiles", "{}")!!)
            buildMap { o.keys().forEach { k -> val p = o.getJSONObject(k); put(k, Profile(p.optInt("p"), p.optInt("f", 4), p.optString("l", ""))) } }
        }.getOrDefault(emptyMap())
    }

    private fun saveProfiles() {
        val o = JSONObject()
        profiles.forEach { (k, p) -> o.put(k, JSONObject().put("p", p.perf).put("f", p.fan).put("l", p.led)) }
        prefs.edit().putString("thorProfiles", o.toString()).apply()
    }

    fun saveProfile(gameId: String) { profiles = profiles + (gameId to Profile(perf, fan, Bifrost.active)); saveProfiles() }
    fun forgetProfile(gameId: String) { profiles = profiles - gameId; saveProfiles() }

    private fun apply(p: Profile) {
        if (Bifrost.installed && p.led != Bifrost.active) { if (p.led.isEmpty()) Bifrost.off() else Bifrost.play(p.led) }
        AppState.scope.launch {
            PServer.run("settings put system $K_FAN ${p.fan}; settings put system $K_PERF ${p.perf}")
            delay(300); refresh()
        }
    }

    private fun onGame(id: String?) {
        if (!Store.settings.gameProfiles || !helper) return
        if (id != null) {
            val p = profiles[id] ?: return
            before = Profile(perf, fan, Bifrost.active)
            apply(p)
        } else {
            before?.let { apply(it) }
            before = null
        }
    }

    // ---- the AYN button ----
    private var lastPress = 0L
    private var longHandled = false

    private fun flag(i: Intent, k: String): Boolean? = when (val v = i.extras?.get(k)) {
        is Boolean -> v
        is Int -> v != 0
        is String -> v == "true" || v == "1"
        else -> null
    }

    private val button = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!Store.settings.kokoManager) return
            val down = flag(i, "key_action_down")
            val long = flag(i, "key_isLongPress") == true
            when {
                long -> if (!longHandled) { longHandled = true; changeBottomOff(!bottomOff) }
                down == true -> longHandled = false
                else -> {
                    if (longHandled) { longHandled = false; return }
                    val now = SystemClock.uptimeMillis()
                    if (now - lastPress < 200) return
                    lastPress = now
                    if (bottomOff) changeBottomOff(false) else KokoManager.toggle()
                    takeOver(true) // keeps the stock menu asleep if it came back
                }
            }
        }
    }

    // ---- pausing AYN's stock menu so only KOKOMANAGER answers the button ----
    fun takeOver(on: Boolean) {
        AppState.scope.launch(Dispatchers.IO) {
            if (!PServer.available) return@launch
            if (on) PServer.script(
                """
                P=$STOCK
                p=${'$'}(pidof ${'$'}P)
                if [ -n "${'$'}p" ] && grep -q 'stopped' /proc/${'$'}p/status; then exit 0; fi
                pm disable $STOCK_SERVICE
                am force-stop ${'$'}P
                sleep 3
                p=${'$'}(pidof ${'$'}P)
                [ -n "${'$'}p" ] && kill -STOP ${'$'}p
                pm enable $STOCK_SERVICE
                """.trimIndent()
            ) else PServer.script(
                """
                P=$STOCK
                pm enable $STOCK_SERVICE
                p=${'$'}(pidof ${'$'}P)
                [ -n "${'$'}p" ] && kill -CONT ${'$'}p
                am force-stop ${'$'}P
                sleep 1
                am start-foreground-service -n $STOCK_SERVICE || am startservice -n $STOCK_SERVICE
                """.trimIndent()
            )
        }
    }

    fun setManager(on: Boolean) {
        Store.update { it.copy(kokoManager = on) }
        takeOver(on)
        if (!on) KokoManager.hide()
        AppState.toast(if (on) "AYN BUTTON OPENS KOKOMANAGER" else "AYN BUTTON OPENS AYN'S MENU")
    }

    fun install(c: Context) {
        loadProfiles()
        runCatching {
            ContextCompat.registerReceiver(c, button, IntentFilter("action.tcc.button.key.event"), "android.permission.DUMP", null, ContextCompat.RECEIVER_EXPORTED)
        }
        Bifrost.resume()
        AppState.scope.launch {
            refresh()
            snapshotFlow { AppState.nowPlaying?.id }.distinctUntilChanged().collect { onGame(it) }
        }
        AppState.scope.launch {
            // let AYN's own services finish starting after a boot, then take the button
            delay(8000)
            if (Store.settings.kokoManager) takeOver(true)
        }
    }
}
