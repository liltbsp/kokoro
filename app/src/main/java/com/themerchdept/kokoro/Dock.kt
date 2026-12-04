package com.themerchdept.kokoro

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Five app slots along the bottom of the showcase (top) screen.
 * Touch: tap to open, tap an empty slot to go pick apps. Buttons: R2 focuses the dock,
 * left/right to choose, A opens, X for the app's options, L2/R2... B or UP leaves.
 */
object Dock {
    fun apps(): List<AppEntry?> {
        val list = Store.dock.map { AppsRepo.byId(it) }.filterNotNull()
        return List(Store.DOCK_SIZE) { list.getOrNull(it) }
    }

    fun focus() {
        AppState.dockFocus = 0
        Sfx.play(Sfx.S.SELECT)
        if (Store.dock.isEmpty()) AppState.toast("DOCK IS EMPTY · X ON ANY APP → ADD TO DOCK")
    }

    private fun leave() {
        AppState.dockFocus = -1
        Sfx.play(Sfx.S.BACK)
    }

    fun onAct(a: Act) {
        val i = AppState.dockFocus
        val slots = apps()
        when (a) {
            Act.LEFT -> if (i > 0) { AppState.dockFocus = i - 1; Sfx.play(Sfx.S.NAV); Haptics.tick() }
            Act.RIGHT -> if (i < Store.DOCK_SIZE - 1) { AppState.dockFocus = i + 1; Sfx.play(Sfx.S.NAV); Haptics.tick() }
            Act.L1 -> if (i > 0 && slots[i] != null) { Store.moveDock(i, i - 1); AppState.dockFocus = i - 1; Sfx.play(Sfx.S.TOGGLE) }
            Act.R1 -> if (slots.getOrNull(i + 1) != null && slots[i] != null) { Store.moveDock(i, i + 1); AppState.dockFocus = i + 1; Sfx.play(Sfx.S.TOGGLE) }
            Act.A -> {
                val app = slots[i]
                if (app != null) { AppState.dockFocus = -1; AppState.launchApp(app) } else pickApps()
            }
            Act.X -> slots[i]?.let { AppState.dockFocus = -1; AppMenu.open(it) }
            Act.B, Act.UP, Act.R2 -> leave()
            Act.START -> { AppState.dockFocus = -1; AppState.act(Act.START) }
            Act.SELECT -> AppState.swapScreens()
            else -> {}
        }
    }

    private fun pickApps() {
        AppState.dockFocus = -1
        if (AppState.page != Page.Apps) AppState.push(Page.Apps)
        AppState.toast("PRESS X ON AN APP → ADD TO DOCK")
    }

    @Composable
    fun Bar(modifier: Modifier = Modifier) {
        val pal = LocalPal.current
        val slots = apps()
        val focused = AppState.dockFocus
        Box(modifier.fillMaxWidth().height(70.u), contentAlignment = Alignment.BottomCenter) {
            // the shelf
            Panel(Modifier.width(470.u).height(54.u), fill = pal.surf, shape = Pill, stroke = 2.2f, shadow = 5f) {}
            Row(
                Modifier.width(470.u).height(70.u).padding(horizontal = 22.u),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                slots.forEachIndexed { i, app -> Slot(i, app, i == focused) }
            }
            if (focused < 0) {
                Row(Modifier.align(Alignment.BottomEnd).padding(end = 6.u, bottom = 18.u), verticalAlignment = Alignment.CenterVertically) {
                    KeyBadge("R2", 22f)
                }
            }
        }
    }

    @Composable
    private fun Slot(i: Int, app: AppEntry?, sel: Boolean) {
        val pal = LocalPal.current
        val lift by animateFloatAsState(if (sel) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow), label = "dockLift")
        Box(
            Modifier.size(60.u)
                .graphicsLayer { translationY = -lift * 14f * density; val s = 1f + 0.12f * lift; scaleX = s; scaleY = s }
                .tap("dock$i") {
                    if (app != null) AppState.launchApp(app) else pickApps()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (app != null) {
                val fill = if (sel) pal.acc else pal.field
                ShapedTile("dock:" + app.id, sel, fill, cut = 10f, stroke = 2f, shadow = 3f) { _ ->
                    if (app.id in Store.gameApps) {
                        val g = AppGames.gameFor(app)
                        (rememberArt(g, Art.Kind.ICON) ?: rememberArt(g, Art.Kind.COVER))?.let { img ->
                            androidx.compose.foundation.Image(img, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.matchParentSize().padding(3.u).clip(innerTileShape("dock:" + app.id, 10f, 3f)))
                            return@ShapedTile
                        }
                    }
                    val st = Folders.style("app:" + app.id)
                    if (TileArtInset("dock:" + app.id, st, 10f, 3f)) { with(Notifs) { Dot(app.pkg, 15f) }; return@ShapedTile }
                    AppsRepo.icon(app)?.let { Image(it, null, Modifier.align(Alignment.Center).size(38.u)) }
                        ?: Glyph(G.GRID, pal.soft, Modifier.align(Alignment.Center).size(30.u))
                    with(Notifs) { Dot(app.pkg, 15f) }
                }
            } else {
                val ink = pal.ink2
                val dash = 4.u
                Box(
                    Modifier.size(46.u).drawBehind {
                        val o = Pill.createOutline(size, layoutDirection, this)
                        drawOutline(o, ink.copy(alpha = 0.6f), style = Stroke(2f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), dash.toPx()))))
                    },
                    contentAlignment = Alignment.Center,
                ) { Glyph(G.PLUS, if (sel) pal.acc else pal.soft, Modifier.size(18.u), shadow = false) }
            }
            if (sel && app != null) {
                Chip(app.displayName.uppercase().take(14), pal.ink, 8f, modifier = Modifier.align(Alignment.TopCenter).offset(0.u, (-24).u))
            }
        }
    }
}
