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
    private const val K_SUB_BRIGHT = "sub_screen_brightness"       // 0..255, bottom screen
    private const val K_SUB_VOLUME = "secondary_screen_volume_level" // 0..15, apps on the bottom screen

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
    /** GPU busy %, clock in MHz. */
    var gpuLoad by mutableFloatStateOf(0f)
        private set
    var gpuMhz by mutableIntStateOf(0)
        private set
    /** Power in watts going out of (or, charging, into) the battery. */
    var watts by mutableFloatStateOf(0f)
        private set
    var ramUsed by mutableFloatStateOf(0f)
        private set
    // ---- extra detail for KOKOMANAGER's monitor cards ----
    var volts by mutableFloatStateOf(0f)
        private set
    /** Battery current in mA (positive). */
    var milliamps by mutableIntStateOf(0)
        private set
    var batHealth by mutableStateOf("")
        private set
    var plugged by mutableStateOf("")
        private set
    /** Minutes to full while charging, -1 unknown. */
    var toFullMin by mutableIntStateOf(-1)
        private set
    /** Current clock of each CPU core in MHz. */
    var coreMhz by mutableStateOf<List<Int>>(emptyList())
        private set
    var gpuMaxMhz by mutableIntStateOf(0)
        private set
    var ramAvail by mutableFloatStateOf(0f)
        private set
    var lowMem by mutableStateOf(false)
        private set
    var ramTotal by mutableFloatStateOf(0f)
        private set
    var volume by mutableIntStateOf(0)
        private set
    var volumeMax by mutableIntStateOf(15)
        private set
    var brightness by mutableIntStateOf(128)
        private set
    /** Bottom screen brightness 0..255 and bottom-screen app volume 0..15 (AYN's own system settings). */
    var subBrightness by mutableIntStateOf(128)
        private set
    var subVolume by mutableIntStateOf(8)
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
        // not while a slider is being moved (the settings lag behind and would make it jump back)
        val held = SystemClock.uptimeMillis() < holdUntil
        if (!held) {
            brightness = sysInt(Settings.System.SCREEN_BRIGHTNESS, brightness)
            subBrightness = sysInt(K_SUB_BRIGHT, subBrightness)
            subVolume = sysInt(K_SUB_VOLUME, subVolume)
        }

        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { b ->
            val lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
            val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            battery = lvl * 100 / scale
            charging = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            batTemp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
            val mv = b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0).toFloat()
            val raw = ctx.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            volts = if (mv > 100f) mv / 1000f else mv
            if (raw != Int.MIN_VALUE && mv > 0) {
                val amps = kotlin.math.abs(raw.toFloat()).let { if (it > 20_000f) it / 1_000_000f else it / 1000f }
                watts = amps * volts
                milliamps = (amps * 1000f).toInt()
            }
            batHealth = when (b.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "GOOD"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "OVERHEATING"
                BatteryManager.BATTERY_HEALTH_DEAD -> "DEAD"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "OVER VOLTAGE"
                BatteryManager.BATTERY_HEALTH_COLD -> "COLD"
                else -> "UNKNOWN"
            }
            plugged = when (b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
                BatteryManager.BATTERY_PLUGGED_AC -> "WALL"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "WIRELESS"
                0 -> "UNPLUGGED"
                else -> "PLUGGED IN"
            }
            toFullMin = if (charging) ctx.getSystemService(BatteryManager::class.java).computeChargeTimeRemaining().let { if (it > 0) (it / 60_000).toInt() else -1 } else -1
        }
        val mi = ActivityManager.MemoryInfo()
        ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        ramTotal = mi.totalMem / 1_073_741_824f
        ramUsed = (mi.totalMem - mi.availMem) / 1_073_741_824f
        ramAvail = mi.availMem / 1_073_741_824f
        lowMem = mi.lowMemory
        coreMhz = (0 until 16).mapNotNull { i ->
            runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq").readText().trim().toInt() / 1000 }.getOrNull()
        }
        if (gpuMaxMhz == 0) gpuMaxMhz = runCatching { File("/sys/class/kgsl/kgsl-3d0/max_gpuclk").readText().trim().toLong().let { (it / 1_000_000).toInt() } }.getOrDefault(0)

        val am = ctx.getSystemService(AudioManager::class.java)
        if (SystemClock.uptimeMillis() >= holdUntil) volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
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
        fun direct(): List<String>? = runCatching {
            val zones = File("/sys/class/thermal").listFiles()?.filter { it.name.startsWith("thermal_zone") }?.mapNotNull { z ->
                "${File(z, "type").readText().trim()} ${File(z, "temp").readText().trim()}"
            } ?: emptyList()
            val kgsl = File("/sys/class/kgsl/kgsl-3d0")
            zones + listOf(
                "gpubusy " + File(kgsl, "gpu_busy_percentage").readText().trim(),
                "gpuclk " + File(kgsl, "gpuclk").readText().trim(),
            )
        }.getOrNull()?.takeIf { it.size > 2 }
        val lines = direct() ?: run {
            if (helper && SystemClock.uptimeMillis() - lastDump > 2500) {
                lastDump = SystemClock.uptimeMillis()
                val f = tempFile.absolutePath
                PServer.script(
                    "for z in /sys/class/thermal/thermal_zone*; do echo \"$(cat \$z/type) $(cat \$z/temp)\"; done > $f\n" +
                        "echo \"gpubusy $(cat /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage)\" >> $f\n" +
                        "echo \"gpuclk $(cat /sys/class/kgsl/kgsl-3d0/gpuclk)\" >> $f\n" +
                        "chmod 644 $f",
                )
            }
            runCatching { tempFile.readLines() }.getOrNull() ?: emptyList()
        }
        fun maxOf(prefix: String): Float = lines.mapNotNull { l ->
            val p = l.trim().split(" ")
            if (p.size < 2 || !p[0].lowercase().startsWith(prefix)) null
            else p[1].toFloatOrNull()?.let { if (it > 1000f) it / 1000f else it }
        }.filter { it in 1f..150f }.maxOrNull() ?: 0f
        fun value(key: String): Float? = lines.firstOrNull { it.startsWith("$key ") }
            ?.removePrefix("$key ")?.trim()?.split(" ", "%")?.firstOrNull()?.toFloatOrNull()
        cpuTemp = maxOf("cpu")
        gpuTemp = maxOf("gpu")
        gpuLoad = value("gpubusy")?.coerceIn(0f, 100f) ?: gpuLoad
        gpuMhz = value("gpuclk")?.let { (it / 1_000_000f).toInt() } ?: gpuMhz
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

    @Volatile private var holdUntil = 0L
    private fun hold() { holdUntil = SystemClock.uptimeMillis() + 2500 }

    /**
     * Brightness for [target] (0 top, 1 bottom, 2 both) from a slider, [f] 0..1. Each screen is set on its own
     * through [Bright]; while dragging ([final] false) it's a smooth temporary level, on release it sticks.
     */
    fun screenBright(target: Int, f: Float, final: Boolean) {
        hold()
        val v = (f * 255 + 0.5f).toInt().coerceIn(1, 255)
        if (target != 1) { brightness = v; Bright.send(android.view.Display.DEFAULT_DISPLAY, f, final) }
        if (target != 0) { subBrightness = v; Bright.send(Screens.bottom()?.displayId ?: 4, f, final) }
        if (final) AppState.scope.launch {
            // manual brightness (auto would fight it); keep AYN's own note of the bottom level in step
            PServer.run("settings put system screen_brightness_mode 0" + if (target != 0) "; settings put system $K_SUB_BRIGHT $v" else "")
        }
    }

    /** Volume from a slider: the top (media) volume moves live; the bottom screen's is written on release. */
    fun screenVolume(target: Int, f: Float, final: Boolean) {
        hold()
        if (target != 1) { val v = (f * volumeMax + 0.5f).toInt().coerceIn(0, volumeMax); if (v != volume) changeVolume(v) }
        if (target != 0) {
            subVolume = (f * 15 + 0.5f).toInt().coerceIn(0, 15)
            if (final) AppState.scope.launch { PServer.putSystem(K_SUB_VOLUME, subVolume) }
        }
    }

    /** Brightness 0..255 for [target]: 0 top, 1 bottom, 2 both. */
    fun changeBrightnessOn(target: Int, v: Int) {
        if (target != 1) changeBrightness(v)
        if (target != 0) { subBrightness = v.coerceIn(1, 255); write(K_SUB_BRIGHT, subBrightness) }
    }

    /** Volume for [target]: 0 top (the Thor's media volume), 1 apps on the bottom screen (0..15), 2 both. */
    fun changeVolumeOn(target: Int, v: Int) {
        if (target != 1) changeVolume(v)
        if (target != 0) { subVolume = (if (target == 2) v * 15 / volumeMax.coerceAtLeast(1) else v).coerceIn(0, 15); write(K_SUB_VOLUME, subVolume) }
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

    val shotNames = listOf("TOP SCREEN", "BOTTOM SCREEN", "BOTH SCREENS")

    /** Captures the top, bottom or both screens to Pictures/Screenshots (both = one image, top above bottom). */
    fun screenshot(which: Int = Store.settings.shotTarget) {
        val dir = File(Environment.getExternalStorageDirectory(), "Pictures/Screenshots")
        val stamp = "KOKORO_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val top = File(dir, "$stamp${if (which == 2) "_top" else ""}.png")
        val bot = File(dir, "$stamp${if (which == 2) "_bottom" else ""}.png")
        val wantTop = which != 1
        val wantBot = which != 0
        AppState.scope.launch {
            val ok = PServer.script(
                """
                mkdir -p ${dir.absolutePath}
                set -- ${'$'}(dumpsys SurfaceFlinger --display-id 2>/dev/null | awk '/^Display/{print ${'$'}2}')
                ${if (wantTop) "if [ -n \"${'$'}1\" ]; then screencap -d ${'$'}1 -p ${top.absolutePath}; else screencap -p ${top.absolutePath}; fi" else ""}
                ${if (wantBot) "[ -n \"${'$'}2\" ] && screencap -d ${'$'}2 -p ${bot.absolutePath}" else ""}
                chmod 666 ${top.absolutePath} ${bot.absolutePath} 2>/dev/null
                """.trimIndent()
            )
            if (!ok) { AppState.error("SCREENSHOTS NEED THE THOR'S HELPER"); return@launch }
            // wait for the files to land
            var tries = 0
            while (tries++ < 20 && ((wantTop && !top.isFile) || (wantBot && !bot.isFile))) delay(300)
            delay(300)
            val out: File? = withContext(Dispatchers.IO) {
                when {
                    which == 2 && top.isFile && bot.isFile -> runCatching {
                        val a = android.graphics.BitmapFactory.decodeFile(top.absolutePath)
                        val b = android.graphics.BitmapFactory.decodeFile(bot.absolutePath)
                        val w = maxOf(a.width, b.width)
                        val merged = android.graphics.Bitmap.createBitmap(w, a.height + b.height, android.graphics.Bitmap.Config.ARGB_8888)
                        android.graphics.Canvas(merged).apply {
                            drawColor(android.graphics.Color.BLACK)
                            drawBitmap(a, ((w - a.width) / 2).toFloat(), 0f, null)
                            drawBitmap(b, ((w - b.width) / 2).toFloat(), a.height.toFloat(), null)
                        }
                        val f = File(dir, "$stamp.png")
                        f.outputStream().use { merged.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                        top.delete(); bot.delete()
                        f
                    }.getOrNull() ?: top.takeIf { it.isFile }
                    wantTop && top.isFile -> top
                    wantBot && bot.isFile -> bot
                    else -> null
                }
            }
            if (out == null) { AppState.error(if (which == 1) "COULDN'T CAPTURE THE BOTTOM SCREEN" else "SCREENSHOT FAILED"); return@launch }
            MediaScannerConnection.scanFile(ctx, arrayOf(out.absolutePath), arrayOf("image/png"), null)
            Sfx.play(Sfx.S.FAVE)
            AppState.toast("SCREENSHOT SAVED · ${shotNames[which]}")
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

    private val wake = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // KOKOMANAGER only ever touches the AYN button: around sleep it closes its panel and lets go of the controller
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                if (KokoManager.open) KokoManager.hide()
                KokoPointerService.instance?.releaseKeys()
                return
            }
            KokoPointerService.instance?.releaseKeys()
            if (Store.settings.kokoManager) wakeStock()
        }
    }

    private val button = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            aynSignalAt = System.currentTimeMillis()
            aynSignals++
            aynLastExtras = i.extras?.keySet()?.sorted()?.joinToString(" ") { k -> "$k=${i.extras?.get(k)}" }?.ifEmpty { null } ?: "NO EXTRAS"
            if (!Store.settings.kokoManager) { aynNote("AYN · KOKOMANAGER IS SWITCHED OFF IN ITS QUICK TAB"); return }
            // Toggle, the way Better Dual Screen Assistant documents it: the press going down does nothing, the
            // release toggles KOKOMANAGER, a long press is left to AYN. One press can arrive as several signals,
            // so anything within 0.7 s of the last toggle is ignored. Signals without down/up details count as a release.
            val down = flag(i, "key_action_down")
            val long = flag(i, "key_isLongPress") == true
            val now = SystemClock.uptimeMillis()
            // hold: KOKOMANAGER closes and the bottom screen turns off (set, not flipped, so AYN doing the same
            // thing on its side can't cancel it out)
            if (long) {
                if (!longHandled) { longHandled = true; lastPress = now; KokoManager.hide(); changeBottomOff(true) }
                return
            }
            if (down == true) { longHandled = false; return }
            if (longHandled) { longHandled = false; return } // the release that ends a hold
            if (now - lastPress < 700) return
            lastPress = now
            aynPressedAt = System.currentTimeMillis()
            // a press while the bottom screen is off just turns it back on
            if (sysInt(K_SCREENS, 0) == 1) { changeBottomOff(false); return }
            if (KokoManager.showing) { KokoManager.hide(); return } // hide() also clears AYN's menu
            val what = KokoManager.aynOpen()
            if (what.startsWith("COULDN'T")) aynNote("AYN · $what")
            suppressStock()
            // something can shut it straight back as AYN's menu comes up: look again and reopen it if so
            val h = android.os.Handler(android.os.Looper.getMainLooper())
            for (ms in longArrayOf(350, 800)) h.postDelayed({
                if (Store.settings.kokoManager && !KokoManager.showing && SystemClock.uptimeMillis() - lastPress < 1200) KokoManager.aynOpen()
            }, ms)
        }
    }

    // ---- KOKOMANAGER on the AYN button ----
    // No more freezing or switching off AYN's app (0.9.5/0.9.6 did, through the Thor's helper, and it tied the
    // helper up). AYN's menu is left running; KOKOMANAGER instead opens in an accessibility window, a layer
    // Android keeps above ordinary app overlays like AYN's menu.
    private val freezeOn get() = File(ctx.cacheDir, "ayn-freeze.on")
    /** Every AYN-button signal KOKORO receives (any kind), for the check row in KOKOMANAGER. */
    var aynSignalAt by mutableStateOf(0L)
        private set
    var aynSignals by mutableIntStateOf(0)
        private set
    /** What the last AYN signal carried, shown in KOKOMANAGER's AYN SIGNAL row. */
    var aynLastExtras by mutableStateOf("")
        private set
    /** Last controller/system key the accessibility service saw (to find the AYN button if it's a key). */
    var lastKey by mutableIntStateOf(0)
    /** When KOKORO last heard the AYN button (0 = never this run). */
    var aynPressedAt by mutableStateOf(0L)
        private set
    /** When AYN's own menu last put a window up (seen through KOKORO's accessibility service). */
    var stockMenuAt by mutableStateOf(0L)
        private set
    fun stockMenuSeen() { stockMenuAt = System.currentTimeMillis() }

    /** Closes AYN's menu by closing its app (one quick command; Android starts its service again by itself). */
    fun closeStockMenu() {
        AppState.scope.launch(Dispatchers.IO) {
            if (PServer.available) PServer.runNow("am force-stop $STOCK; am start-foreground-service -n $STOCK_SERVICE || am startservice -n $STOCK_SERVICE")
        }
    }

    /**
     * A short system message on the top screen for each AYN press (shows over any app), so we can see what
     * KOKORO did with it. Only one at a time.
     */
    private var lastNote: android.widget.Toast? = null
    private var lastNoteText = ""
    private var lastNoteAt = 0L
    private fun aynNote(text: String) {
        val now = System.currentTimeMillis()
        if (text == lastNoteText && now - lastNoteAt < 400) return // one press's repeat signals
        lastNoteText = text; lastNoteAt = now
        runCatching { lastNote?.cancel(); lastNote = android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_SHORT).also { it.show() } }
    }

    /**
     * Keeps Dual Screen Assistant's menu from showing, the way Better Dual Screen Assistant documents it: its app
     * stays installed and enabled but is frozen in memory, so it can't draw. Short one-time root commands (no
     * loop): an awake copy is closed once, and the copy Android brings back is frozen. It is never restarted by
     * KOKORO (that is what made Android report "Dual Screen Assistant has stopped").
     */
    fun suppressStock() {
        if (!Store.settings.kokoManager) return
        AppState.scope.launch(Dispatchers.IO) {
            if (!PServer.available) return@launch
            runCatching { freezeOn.writeText("1") }
            // Close it outright, frozen or not: a menu that opened just before the keeper froze it would otherwise
            // stay stuck on screen. Android brings the app back by itself and the keeper freezes the new copy.
            delay(250)
            PServer.script("pkill -f ayn-freeze.sh\nfor p in \$(pgrep -f $STOCK); do kill -9 \$p; done")
        }
    }

    /** Until when the keeper leaves Dual Screen Assistant awake (it gets a few seconds to wake up with the Thor). */
    @Volatile private var graceUntil = 0L

    /**
     * The Thor woke up: let Dual Screen Assistant run for 5 seconds so it can do its part of the wake-up (the
     * controller and which screen gets the buttons), which it can't do frozen. It handles the wake-up it missed
     * as soon as it's thawed. Then the keeper freezes it again.
     */
    private fun wakeStock() {
        graceUntil = SystemClock.uptimeMillis() + 5000
        AppState.scope.launch(Dispatchers.IO) {
            if (PServer.available) PServer.script("for p in \$(pgrep -f $STOCK); do kill -CONT \$p; done")
        }
    }

    /** Shell loop head: each awake Dual Screen Assistant process (not frozen, state isn't T). */
    private val AWAKE = "for p in \$(pgrep -f $STOCK); do s=\$(cut -d' ' -f3 /proc/\$p/stat 2>/dev/null); [ -n \"\$s\" ] && [ \"\$s\" != T ]"
    private val stateFile get() = File(ctx.cacheDir, "ayn-state.txt")

    /** Live status of Dual Screen Assistant, from the keeper's last check (shown in KOKOMANAGER and its setup). */
    var stockState by mutableStateOf("NOT CHECKED YET")
        private set

    /**
     * The keeper: every 1.5 s, one quick root command freezes any awake copy of Dual Screen Assistant (Android
     * restarts it at its own pace, sometimes many seconds later) and writes what it saw. Short commands only,
     * so the Thor's helper is never tied up.
     */
    private fun startKeeper() {
        AppState.scope.launch(Dispatchers.IO) {
            delay(4000)
            while (true) {
                // asleep: nothing to guard (and no battery spent checking)
                if (!ctx.getSystemService(android.os.PowerManager::class.java).isInteractive) { delay(1500); continue }
                // just woke: leave it awake for its wake-up work
                if (SystemClock.uptimeMillis() < graceUntil) { stockState = "AWAKE · WAKING UP WITH THE THOR"; delay(500); continue }
                if (Store.settings.kokoManager && PServer.available) {
                    val f = stateFile.absolutePath
                    PServer.script(
                        "n=0; a=0\nfor p in \$(pgrep -f $STOCK); do n=\$((n+1)); s=\$(cut -d' ' -f3 /proc/\$p/stat 2>/dev/null); " +
                            "if [ \"\$s\" != T ] && [ -n \"\$s\" ]; then a=\$((a+1)); kill -STOP \$p; fi; done\n" +
                            "echo \"\$(date +%s) \$a \$n\" > $f; chmod 644 $f",
                    )
                    delay(400)
                    stockState = runCatching {
                        val (at, woke, total) = stateFile.readText().trim().split(" ").map { it.toLong() }
                        when {
                            System.currentTimeMillis() / 1000 - at > 10 -> "HELPER NOT RUNNING COMMANDS"
                            total == 0L -> "NOT RUNNING"
                            woke > 0L -> "WAS AWAKE · FROZE IT"
                            else -> "ASLEEP"
                        }
                    }.getOrDefault("HELPER NOT RUNNING COMMANDS")
                } else stockState = if (!Store.settings.kokoManager) "LEFT ALONE (AYN MENU)" else "NO HELPER"
                delay(400)
            }
        }
    }

    /** KOKORO no longer handles the AYN button (KOKOMANAGER's app does): undo anything an older KOKORO froze. */
    fun kokoroCleanup() {
        if (freezeOn.exists() || runCatching { ctx.packageManager.getApplicationEnabledSetting(STOCK) >= android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED }.getOrDefault(false)) {
            freezeOn.delete()
            AppState.scope.launch(Dispatchers.IO) {
                delay(3000)
                // only if KOKOMANAGER isn't installed to look after it
                if (!Siblings.installed(Siblings.MANAGER) && PServer.available)
                    PServer.script("for p in \$(pgrep -f $STOCK); do kill -CONT \$p; done\npm enable $STOCK")
            }
        }
    }

    /** Undoes any freeze so AYN's app works normally (when the AYN button is handed back to AYN). */
    private fun thawStock() {
        AppState.scope.launch(Dispatchers.IO) {
            freezeOn.delete()
            if (PServer.available) PServer.script("pkill -f ayn-freeze.sh\nfor p in \$(pgrep -f $STOCK); do kill -CONT \$p; done")
        }
    }

    /** Puts AYN's app back to normal if an earlier build froze it or switched it off. */
    fun releaseStock() {
        val disabled = runCatching {
            ctx.packageManager.getApplicationEnabledSetting(STOCK) >= android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }.getOrDefault(false)
        val frozeBefore = freezeOn.exists()
        if (!disabled && !frozeBefore) return
        if (Store.settings.kokoManager && !disabled) return // still wanted: suppressStock keeps it asleep
        freezeOn.delete() // the old watchdog loop stops by itself once this is gone
        AppState.scope.launch(Dispatchers.IO) {
            delay(1500)
            if (PServer.available) PServer.script("for p in \$(pgrep -f $STOCK); do kill -CONT \$p; done\npm enable $STOCK\nam start-foreground-service -n $STOCK_SERVICE || am startservice -n $STOCK_SERVICE")
        }
    }

    fun setManager(on: Boolean) {
        Store.update { it.copy(kokoManager = on) }
        if (!on) { KokoManager.hide(); thawStock(); releaseStock() } else suppressStock()
        AppState.toast(if (on) "AYN BUTTON OPENS KOKOMANAGER" else "AYN BUTTON OPENS AYN'S MENU")
    }

    fun install(c: Context) {
        loadProfiles()
        runCatching {
            // no sender permission required: whatever sends the AYN button's signal on this firmware may not hold one
            ContextCompat.registerReceiver(c.applicationContext, button, IntentFilter("action.tcc.button.key.event"), null, null, ContextCompat.RECEIVER_EXPORTED)
        }
        Bifrost.resume()
        AppState.scope.launch {
            refresh()
            snapshotFlow { AppState.nowPlaying?.id }.distinctUntilChanged().collect { onGame(it) }
        }
        releaseStock()
        AppState.scope.launch { delay(5000); suppressStock() }
        startKeeper()
        // Waking the Thor: Dual Screen Assistant does part of the controller's wake-up, which it can't do while
        // frozen (the buttons stayed dead until an AYN press restarted it). Restart it the moment the screen comes
        // on, the same way an AYN press does; the keeper freezes the fresh copy again.
        runCatching {
            ContextCompat.registerReceiver(c.applicationContext, wake, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }
}
