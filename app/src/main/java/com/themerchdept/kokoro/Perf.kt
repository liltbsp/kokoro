package com.themerchdept.kokoro

import android.content.ComponentCallbacks2

/**
 * LOW RAM MODE / ALWAYS LITE. While a game runs (or always, in lite), KOKORO lets go of everything
 * it can rebuild later: cached art, iiDB thumbnails, players, animations.
 */
object Perf {
    /** A game is up (or about to be). */
    val gaming: Boolean get() = AppState.nowPlaying != null || AppState.launching != null

    /** Skip animations / video / GIFs right now. */
    val lite: Boolean get() = Store.settings.alwaysLite || (Store.settings.lowRam && gaming)

    /** Bottom-screen mode during play (low RAM forces at least minimal). */
    val npScreen: Int get() = if (Store.settings.lowRam) maxOf(1, Store.settings.npScreen) else Store.settings.npScreen

    fun applyLite() = Art.setLite(Store.settings.alwaysLite)

    /** Called the moment a game launches. */
    fun onGameStart() {
        if (!Store.settings.lowRam) return
        release()
    }

    /** Android says memory is tight: give it back. */
    fun onTrim(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || (Store.settings.lowRam && level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)) release()
    }

    fun release() {
        Art.trim()
        Remote.trim()
        Jingle.stop()
        if (gaming) Music.pause()
        Runtime.getRuntime().gc()
    }
}
