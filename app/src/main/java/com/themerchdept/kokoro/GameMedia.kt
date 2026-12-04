package com.themerchdept.kokoro

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Per-game extras that live next to the ROMs: animated art (GIF / animated WebP) and jingles. */
object Extras {
    private val gifExts = setOf("gif", "webp", "apng", "png")
    private val audioExts = setOf("mp3", "ogg", "wav", "m4a", "opus", "flac", "aac")

    private fun find(game: Game, dirs: List<String>, exts: Set<String>): File? {
        val key = game.base.lowercase()
        for (d in dirs) {
            val dir = File(game.sysDir, d)
            dir.listFiles()?.firstOrNull { it.isFile && it.nameWithoutExtension.lowercase() == key && it.extension.lowercase() in exts }?.let { return it }
        }
        return null
    }

    fun gif(game: Game): File? = find(game, listOf("media/gifs", "media/animated"), gifExts)
    fun jingle(game: Game): File? = find(game, listOf("media/jingles", "media/sounds", "media/audio"), audioExts)
}

/**
 * Frameless animated image (GIF / animated WebP), looping forever; static images just show.
 * Drawn by Compose itself (not an Android View), so clips, shapes, fades and scaling apply to it
 * exactly like any other picture. [crop] fills the box (cutting edges) instead of fitting inside it.
 */
@Composable
fun AnimatedArt(file: File, modifier: Modifier = Modifier, crop: Boolean = false) {
    val d = produceState<Drawable?>(null, file.absolutePath, Art.version) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                // decode small: a tile never needs more than ~480px, and full-size animated frames add up fast
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { dec, info, _ ->
                    val big = maxOf(info.size.width, info.size.height)
                    var sample = 1
                    while (big / (sample * 2) >= 480) sample *= 2
                    if (sample > 1) dec.setTargetSampleSize(sample)
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()
        }
    }.value ?: return
    // redraw only when the GIF itself moves to its next frame (not every display refresh)
    var tick by androidx.compose.runtime.remember(d) { androidx.compose.runtime.mutableLongStateOf(0L) }
    DisposableEffect(d) {
        val anim = d as? AnimatedImageDrawable
        anim?.callback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) { tick++ }
            override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {}
            override fun unscheduleDrawable(who: Drawable, what: Runnable) {}
        }
        anim?.apply { repeatCount = AnimatedImageDrawable.REPEAT_INFINITE; start() }
        onDispose { anim?.stop(); anim?.callback = null }
    }
    androidx.compose.foundation.Canvas(modifier) {
        tick // read so each frame invalidates the draw
        val iw = d.intrinsicWidth.coerceAtLeast(1).toFloat()
        val ih = d.intrinsicHeight.coerceAtLeast(1).toFloat()
        val k = if (crop) maxOf(size.width / iw, size.height / ih) else minOf(size.width / iw, size.height / ih)
        val w = iw * k
        val h = ih * k
        val l = ((size.width - w) / 2f).toInt()
        val t = ((size.height - h) / 2f).toInt()
        d.setBounds(l, t, l + w.toInt(), t + h.toInt())
        drawIntoCanvas { c ->
            if (crop) { c.save(); c.clipRect(0f, 0f, size.width, size.height) }
            d.draw(c.nativeCanvas)
            if (crop) c.restore()
        }
    }
}

@Composable
fun rememberGif(game: Game?): File? =
    produceState<File?>(null, game?.id, Art.version, Perf.lite) { value = if (Perf.lite) null else game?.let { withContext(Dispatchers.IO) { Extras.gif(it) } } }.value

/** The game's own art, huge and faint, behind the whole showcase. */
@Composable
fun BoxScope.GameWallpaper(game: Game, alpha: Float = 0.30f) {
    if (Perf.lite) return
    // hero art is made for backgrounds; fall back to a screenshot, then the cover
    val img = rememberArt(game, Art.Kind.HERO) ?: rememberArt(game, Art.Kind.SHOT) ?: rememberArt(game, Art.Kind.COVER) ?: return
    Image(img, null, contentScale = ContentScale.Crop, alpha = alpha, modifier = Modifier.fillMaxSize())
}

/** Short game theme tunes from iiDB (or your own files), played on highlight and/or launch. */
object Jingle {
    private var mp: MediaPlayer? = null
    private var job: Job? = null
    private var lastId: String? = null

    /** 0 off, 1 on highlight, 2 on launch, 3 both. */
    private val mode get() = Store.settings.jingleMode
    val names = listOf("OFF", "ON HIGHLIGHT", "ON LAUNCH", "HIGHLIGHT + LAUNCH")

    fun onHighlight(g: Game?) {
        if (g?.id == lastId) return
        lastId = g?.id
        job?.cancel()
        stop()
        if (g == null || (mode != 1 && mode != 3)) return
        job = AppState.scope.launch {
            delay(550) // only if you stop on it
            val f = withContext(Dispatchers.IO) { Extras.jingle(g) } ?: return@launch
            play(f)
        }
    }

    fun onLaunch(g: Game) {
        job?.cancel()
        stop()
        if (mode != 2 && mode != 3) return
        AppState.scope.launch {
            val f = withContext(Dispatchers.IO) { Extras.jingle(g) } ?: return@launch
            play(f)
        }
    }

    fun preview(url: String) {
        job?.cancel(); stop()
        play(null, url)
    }

    private fun play(f: File?, url: String? = null) {
        runCatching {
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setDataSource(f?.absolutePath ?: url!!)
                setOnPreparedListener { Music.duck(true); it.start() }
                setOnCompletionListener { stop() }
                prepareAsync()
            }
        }.onFailure { stop() }
    }

    fun stop() {
        mp?.let { runCatching { it.stop() }; it.release() }
        mp = null
        Music.duck(false)
    }

    fun leave() { lastId = null; job?.cancel(); stop() }
}


/** A game's logo, gently bobbing up and down (still in lite mode). */
@Composable
fun FloatingLogo(img: androidx.compose.ui.graphics.ImageBitmap, modifier: Modifier = Modifier, lift: Float = 6f) {
    val liftPx = with(androidx.compose.ui.platform.LocalDensity.current) { (LocalU.current * lift).toPx() }
    val t = if (Perf.lite) 0f else {
        val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "logo")
        tr.animateFloat(0f, (2 * Math.PI).toFloat(),
            androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(3600, easing = androidx.compose.animation.core.LinearEasing)),
            label = "logoT").value
    }
    Image(img, null, contentScale = ContentScale.Fit, modifier = modifier.graphicsLayer {
        translationY = kotlin.math.sin(t) * liftPx
        rotationZ = kotlin.math.sin(t * 0.5f) * 1.2f
        val s = 1f + kotlin.math.cos(t) * 0.012f
        scaleX = s; scaleY = s
    })
}
