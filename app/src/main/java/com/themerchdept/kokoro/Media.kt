package com.themerchdept.kokoro

import androidx.compose.ui.graphics.toArgb

import androidx.compose.ui.graphics.asAndroidBitmap

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Environment
import android.provider.Settings as AndroidSettings
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ======================================================================
// Installed Android apps
// ======================================================================
data class AppEntry(val label: String, val pkg: String, val activity: String, val icon: ImageBitmap?) {
    val id: String get() = "$pkg/$activity"
}

/** The name KOKORO shows for an app: yours if you renamed it, otherwise Android's. */
val AppEntry.displayName: String get() = Store.names["app:$id"] ?: Store.names["game:${AppGames.SYSTEM}/$id"] ?: label

object AppsRepo {
    var apps by mutableStateOf<List<AppEntry>>(emptyList())
        private set

    suspend fun load(ctx: Context) {
        val list = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != ctx.packageName }
                .map { ri ->
                    val icon = runCatching { ri.loadIcon(pm).toBitmap(144, 144).asImageBitmap() }.getOrNull()
                    AppEntry(ri.loadLabel(pm).toString(), ri.activityInfo.packageName, ri.activityInfo.name, icon)
                }
                .distinctBy { it.pkg + "/" + it.activity }
                .sortedBy { it.label.lowercase() }
        }
        apps = list
        if (Store.gameApps.isNotEmpty()) Library.renamed()
    }

    private val iconCache = HashMap<String, ImageBitmap?>()

    /** The app's icon (or the custom one picked from a file), stamped in the theme's ink if ICON LOOK says so. */
    fun icon(app: AppEntry): ImageBitmap? {
        val path = Store.appIcons[app.id]
        val base = path?.let { iconCache.getOrPut(it) { runCatching { android.graphics.BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() } } ?: app.icon
        return IconFx.apply(app.id, path ?: "", base)
    }

    private val bigCache = HashMap<String, ImageBitmap?>()

    /** A large copy of the app's icon (custom one if set) for filling a whole tile, in its ICON LOOK. */
    fun bigIcon(app: AppEntry): ImageBitmap? {
        val path = Store.appIcons[app.id]
        val src = path ?: ("pm:" + app.id)
        val base = bigCache.getOrPut(src) {
            runCatching {
                if (path != null) android.graphics.BitmapFactory.decodeFile(path)?.asImageBitmap()
                else {
                    val d = App.instance.packageManager.getActivityIcon(ComponentName(app.pkg, app.activity))
                    val out = android.graphics.Bitmap.createBitmap(384, 384, android.graphics.Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, 384, 384); d.draw(android.graphics.Canvas(out)); out.asImageBitmap()
                }
            }.getOrNull()
        } ?: return icon(app)
        return IconFx.apply(app.id, "$src#big", base)
    }

    /** Apps in the user's custom order. */
    fun ordered(): List<AppEntry> = Store.ordered("apps", apps.filter { !Store.isHidden("app:" + it.id) }) { it.id }

    fun byId(id: String): AppEntry? = apps.firstOrNull { it.id == id }

    fun launch(ctx: Context, app: AppEntry, displayId: Int?): String? = try {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.pkg, app.activity))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val opts = if (displayId != null) android.app.ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle() else null
        ctx.startActivity(i, opts)
        null
    } catch (e: Exception) {
        "CAN'T OPEN ${app.displayName.uppercase()}"
    }

    fun openInfo(ctx: Context, app: AppEntry) {
        runCatching {
            ctx.startActivity(
                Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

// ======================================================================
// UI sounds
// ======================================================================
/** Tiny tick on every cursor move so the d-pad feels physical. */
object Haptics {
    private val vib: android.os.Vibrator? by lazy {
        runCatching {
            @Suppress("DEPRECATION")
            App.instance.getSystemService(android.os.Vibrator::class.java)
        }.getOrNull()
    }
    private var last = 0L

    fun tick() {
        if (!Store.settings.haptics) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - last < 35) return
        last = now
        runCatching { vib?.vibrate(android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_TICK)) }
    }

    fun click() {
        if (!Store.settings.haptics) return
        runCatching { vib?.vibrate(android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_CLICK)) }
    }
}

object Sfx {
    enum class S { NAV, SELECT, BACK, TOGGLE, ERROR, LAUNCH, BOOT, FAVE }

    private var pool: SoundPool? = null
    private val ids = HashMap<S, Int>()

    fun init(ctx: Context) {
        val p = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            ).build()
        ids[S.NAV] = p.load(ctx, R.raw.sfx_nav, 1)
        ids[S.SELECT] = p.load(ctx, R.raw.sfx_select, 1)
        ids[S.BACK] = p.load(ctx, R.raw.sfx_back, 1)
        ids[S.TOGGLE] = p.load(ctx, R.raw.sfx_toggle, 1)
        ids[S.ERROR] = p.load(ctx, R.raw.sfx_error, 1)
        ids[S.LAUNCH] = p.load(ctx, R.raw.sfx_launch, 1)
        ids[S.BOOT] = p.load(ctx, R.raw.sfx_boot, 1)
        ids[S.FAVE] = p.load(ctx, R.raw.sfx_fave, 1)
        pool = p
    }

    fun play(s: S) {
        if (!Store.settings.sounds) return
        val id = ids[s] ?: return
        pool?.play(id, 0.8f, 0.8f, 1, 0, 1f)
    }
}

// ======================================================================
// Music player (launcher BGM + Music page)
// ======================================================================
object Music {
    var tracks by mutableStateOf<List<File>>(emptyList())
        private set
    var current by mutableIntStateOf(-1)
        private set
    var playing by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)

    private var mp: MediaPlayer? = null
    private val exts = setOf("mp3", "ogg", "m4a", "flac", "wav", "opus", "aac")

    val currentTrack: File? get() = tracks.getOrNull(current)

    fun folders(): List<File> = Store.settings.musicDir.takeIf { it.isNotEmpty() }?.let { listOf(File(it)) } ?: listOf(
        File(Environment.getExternalStorageDirectory(), "Kokoro/music"),
        File(Environment.getExternalStorageDirectory(), "Music"),
        File(File(Store.settings.romsRoot).parentFile ?: Environment.getExternalStorageDirectory(), "Music"),
    ).distinctBy { it.absolutePath }

    suspend fun scan() {
        val found = withContext(Dispatchers.IO) {
            val out = ArrayList<File>()
            folders().forEach { d -> d.walkTopDown().maxDepth(3).filter { it.isFile && it.extension.lowercase() in exts }.forEach { out += it } }
            out.distinctBy { it.absolutePath }.sortedBy { it.name.lowercase() }
        }
        val playingPath = currentTrack?.absolutePath
        tracks = found
        current = if (playingPath != null) found.indexOfFirst { it.absolutePath == playingPath } else -1
    }

    fun play(i: Int) {
        val f = tracks.getOrNull(i) ?: return
        release()
        runCatching {
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setDataSource(f.absolutePath)
                setOnCompletionListener { next() }
                prepare()
                val v = Store.settings.musicVolume / 10f
                setVolume(v, v)
                start()
            }
            current = i
            playing = true
        }.onFailure {
            playing = false
            AppState.toast("CAN'T PLAY ${f.name.uppercase()}")
        }
    }

    fun toggle() {
        val p = mp
        if (p == null) {
            if (tracks.isNotEmpty()) play(if (current >= 0) current else 0)
            return
        }
        if (p.isPlaying) { p.pause(); playing = false } else { p.start(); playing = true }
    }

    fun pause() {
        mp?.let { if (it.isPlaying) it.pause() }
        playing = false
    }

    fun next() {
        if (tracks.isEmpty()) return
        play(if (shuffle) tracks.indices.random() else (current + 1).mod(tracks.size))
    }

    fun prev() {
        if (tracks.isEmpty()) return
        play((current - 1).mod(tracks.size))
    }

    /** 0..1 progress, for the UI to poll. */
    fun progress(): Float {
        val p = mp ?: return 0f
        return runCatching { if (p.duration <= 0) 0f else p.currentPosition.toFloat() / p.duration }.getOrDefault(0f)
    }

    fun positionText(): String {
        val p = mp ?: return "00:00 / 00:00"
        fun f(ms: Int) = "%02d:%02d".format(ms / 60000, (ms / 1000) % 60)
        return runCatching { "${f(p.currentPosition)} / ${f(p.duration)}" }.getOrDefault("00:00 / 00:00")
    }

    /** Lowers the launcher music while a game jingle plays. */
    fun duck(on: Boolean) {
        val v = Store.settings.musicVolume / 10f
        runCatching { mp?.setVolume(if (on) v * 0.15f else v, if (on) v * 0.15f else v) }
    }

    fun applyVolume() = duck(false)

    private fun release() {
        runCatching { mp?.release() }
        mp = null
    }
}


/**
 * ICON LOOK: "stamp" turns an icon into a one-colour mark. Each pixel is thresholded on brightness
 * (like Photoshop's Threshold); the dark half drops out (the lighter-colour blend lets the tile show through)
 * and the light half is painted in the theme's ink. INVERTED keeps the dark half instead, for dark logos
 * on light squares. See-through pixels always stay see-through.
 */
object IconFx {
    val names = listOf("AUTO", "NORMAL", "STAMP", "STAMP INVERTED")
    private val cache = HashMap<String, ImageBitmap>()

    /** 0 normal, 1 stamp, 2 inverted stamp, for [appId] right now. */
    fun mode(appId: String): Int = when (Store.iconFx[appId] ?: 0) {
        1 -> 0
        2 -> 1
        3 -> 2
        else -> if (Store.settings.iconStyle == 1) 1 else 0
    }

    fun apply(appId: String, src: String, base: ImageBitmap?): ImageBitmap? {
        base ?: return null
        val m = mode(appId)
        if (m == 0) return base
        val ink = AppState.palette.ink.toArgb()
        val t = Store.settings.iconThreshold
        val key = "$appId|$src|$m|$t|$ink"
        cache[key]?.let { return it }
        val out = runCatching { stamp(base.asAndroidBitmap(), t, m == 2, ink).asImageBitmap() }.getOrNull() ?: return base
        if (cache.size > 400) cache.clear()
        cache[key] = out
        return out
    }

    /**
     * Works at twice the size, softens it slightly (a small blur) so curves don't step, then thresholds.
     * Pixels right at the cut-off get a half-strength edge, which keeps the outline smooth.
     */
    fun stamp(src: android.graphics.Bitmap, t: Int, invert: Boolean, ink: Int): android.graphics.Bitmap {
        val base = if (src.config == android.graphics.Bitmap.Config.HARDWARE) src.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else src
        val scale = if (maxOf(base.width, base.height) < 400) 2 else 1
        val b = if (scale == 1) base else android.graphics.Bitmap.createScaledBitmap(base, base.width * scale, base.height * scale, true)
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        // brightness (see-through counts as dark) and coverage, per pixel
        val lum = FloatArray(w * h)
        val cov = FloatArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            val a = (c ushr 24) / 255f
            lum[i] = ((((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000f) * a
            cov[i] = a
        }
        val bl = blur(lum, w, h)
        val bc = blur(cov, w, h)
        val inkRgb = ink and 0x00FFFFFF
        val soft = 10f
        for (i in px.indices) {
            if (bc[i] < 0.35f) { px[i] = 0; continue }
            // un-premultiply so edges of a light logo don't read as dark
            val l = bl[i] / bc[i].coerceAtLeast(0.01f)
            var k = ((l - (t - soft)) / (2 * soft)).coerceIn(0f, 1f)
            if (invert) k = 1f - k
            val alpha = (k * ((bc[i] - 0.35f) / 0.3f).coerceIn(0f, 1f) * 255f).toInt()
            px[i] = if (alpha <= 0) 0 else (alpha shl 24) or inkRgb
        }
        return android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    }

    /** Small 5-tap separable blur (radius 2, weights 1-4-6-4-1). */
    private fun blur(v: FloatArray, w: Int, h: Int): FloatArray {
        val k = floatArrayOf(1f, 4f, 6f, 4f, 1f)
        val tmp = FloatArray(v.size)
        val out = FloatArray(v.size)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            for (j in -2..2) s += v[y * w + (x + j).coerceIn(0, w - 1)] * k[j + 2]
            tmp[y * w + x] = s / 16f
        }
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            for (j in -2..2) s += tmp[(y + j).coerceIn(0, h - 1) * w + x] * k[j + 2]
            out[y * w + x] = s / 16f
        }
        return out
    }
}
