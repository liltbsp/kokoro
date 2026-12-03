package com.themerchdept.kokoro

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

/**
 * Muted, looping, centre-cropped video. TextureView (not SurfaceView) so it clips, fades and
 * animates like any other Compose content. [source] is a file path or an https URL.
 * Starts after [startDelayMs] so scrolling fast through a list doesn't spin up a player per row.
 */
@Composable
fun LoopVideo(source: String, modifier: Modifier = Modifier, startDelayMs: Long = 450, onReady: (Boolean) -> Unit = {}) {
    var go by remember(source) { mutableStateOf(false) }
    LaunchedEffect(source) { go = false; delay(startDelayMs); go = true }
    if (!go) return
    val holder = remember(source) { arrayOfNulls<MediaPlayer>(1) }
    DisposableEffect(source) {
        onDispose {
            holder[0]?.let { runCatching { it.stop() }; it.release() }
            holder[0] = null
            onReady(false)
        }
    }
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        val mp = MediaPlayer()
                        holder[0] = mp
                        runCatching {
                            mp.setSurface(Surface(st))
                            mp.setDataSource(source)
                            mp.isLooping = true
                            mp.setVolume(0f, 0f)
                            mp.setOnPreparedListener { p ->
                                crop(this@apply, p.videoWidth, p.videoHeight)
                                p.start()
                                onReady(true)
                            }
                            mp.setOnErrorListener { _, _, _ -> onReady(false); true }
                            mp.prepareAsync()
                        }.onFailure { onReady(false) }
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                        holder[0]?.let { runCatching { crop(this@apply, it.videoWidth, it.videoHeight) } }
                    }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        holder[0]?.let { runCatching { it.stop() }; it.release() }
                        holder[0] = null
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
    )
}

/** Scale the video to fill the view, cropping the overflow (like ContentScale.Crop). */
private fun crop(v: TextureView, vw: Int, vh: Int) {
    if (vw <= 0 || vh <= 0 || v.width <= 0 || v.height <= 0) return
    val sx = v.width.toFloat() / vw
    val sy = v.height.toFloat() / vh
    val s = maxOf(sx, sy)
    val m = Matrix()
    // TextureView stretches the video to the view first; undo that, then scale uniformly.
    m.setScale(vw * s / v.width, vh * s / v.height, v.width / 2f, v.height / 2f)
    v.setTransform(m)
}
