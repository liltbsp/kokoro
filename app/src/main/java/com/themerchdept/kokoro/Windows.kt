package com.themerchdept.kokoro

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.togetherWith

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

enum class Role { GRID, SHOW, BOTH }

/** Entry point for both windows. The activity is the "main" window; the Presentation is the other. */
@Composable
fun Root(isMainWindow: Boolean) {
    val pal = AppState.palette
    val role = when {
        isMainWindow && !AppState.secondScreen -> Role.BOTH
        isMainWindow != Store.settings.swap -> Role.SHOW
        else -> Role.GRID
    }
    CompositionLocalProvider(LocalPal provides pal) {
        Box(Modifier.fillMaxSize().background(pal.field)) {
            when (role) {
                Role.GRID -> Scaled(600f) { GridWindow() }
                Role.SHOW -> Scaled(900f) { ShowWindow() }
                Role.BOTH -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(0.46f).fillMaxWidth()) { Scaled(900f) { ShowWindow() } }
                    Box(Modifier.weight(0.54f).fillMaxWidth()) { Scaled(600f) { GridWindow() } }
                }
            }
        }
    }
}

// ======================================================================
// The menu window (bottom screen by default)
// ======================================================================
@Composable
fun GridWindow() {
    Field {
        FrameLine(inset = 6f, cut = 16f, alpha = 0.45f)
        Ambient(grid = true)
        val playing = AppState.nowPlaying
        if (AppState.booted && playing != null) {
            NowPlaying(playing)
        } else if (AppState.booted) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.u, vertical = 14.u)) {
                StatusBar()
                Spacer(Modifier.height(10.u))
                PageSwap(Modifier.weight(1f).fillMaxWidth().gridSwipe().graphicsLayer { translationX = SwipeFx.dx.value }) { PageGrid(it) }
                Spacer(Modifier.height(8.u))
                HintBar()
            }
            // pull in from the right edge = notifications drawer
            Box(Modifier.align(Alignment.CenterEnd).width(22.u).fillMaxHeight().notifEdge())
            if (AppState.quick) QuickMenu.View()
            AppState.menuGame?.let { GameMenu.View(it) }
            AppState.appMenu?.let { AppMenu.View(it) }
            if (ArtBrowser.isOpen) ArtBrowser.Grid()
            if (Notifs.open && !NotifEdge.panelShowing) Notifs.Center()
            if (TileMenu.isOpen) TileMenu.View()
            if (FileArt.isOpen) FileArt.View()
            if (FolderPicker.isOpen) FolderPicker.View()
            if (AppState.textPrompt != null) PromptBoard()
            AppState.pendingBadge?.let { BadgePopup(it) }
            Toast()
        } else BootGrid()
        if (AppState.launching != null) Loaders.Overlay(big = false)
    }
}

// ======================================================================
// The showcase window (top screen by default)
// ======================================================================
@Composable
fun ShowWindow() {
    Field {
        FrameLine(inset = 10f, cut = 22f, alpha = 0.5f)
        if (AppState.booted) Backdrop()
        val focusGame = if (AppState.booted && !ArtBrowser.isOpen) currentGame() else null
        androidx.compose.runtime.LaunchedEffect(focusGame?.id) { Jingle.onHighlight(focusGame); if (focusGame != null) AppState.lastGame = focusGame }
        if (focusGame != null && Store.settings.wallpaper) {
            androidx.compose.animation.Crossfade(focusGame, animationSpec = tween(300), label = "wall") { g -> Box(Modifier.fillMaxSize()) { GameWallpaper(g) } }
        }
        Ambient(grid = false)
        if (AppState.booted && ArtBrowser.isOpen) {
            with(ArtBrowser) { Preview() }
        } else if (AppState.booted) {
            Column(Modifier.fillMaxSize().padding(start = 30.u, end = 30.u, top = 24.u, bottom = 8.u)) {
                PageSwap(Modifier.weight(1f).fillMaxWidth().swipeNav()) { PageShow(it) }
                Dock.Bar()
            }
        } else BootShow()
        if (AppState.booted) with(Notifs) { Banner() }
        if (AppState.booted) PromptBar()
        if (AppState.launching != null) Loaders.Overlay(big = true)
    }
}

/** Opening a folder zooms in a touch, backing out zooms out — instead of a hard cut. */
@Composable
private fun PageSwap(modifier: Modifier, content: @Composable (Page) -> Unit) {
    val depth = remember { intArrayOf(AppState.stack.size) }
    androidx.compose.animation.AnimatedContent(
        targetState = AppState.page,
        modifier = modifier,
        contentKey = { it.key },
        transitionSpec = {
            val forward = AppState.stack.size >= depth[0]
            depth[0] = AppState.stack.size
            val from = if (forward) 0.94f else 1.06f
            (androidx.compose.animation.fadeIn(tween(170)) + androidx.compose.animation.scaleIn(tween(200), initialScale = from)) togetherWith
                androidx.compose.animation.fadeOut(tween(110))
        },
        label = "pageSwap",
    ) { p -> content(p) }
}

@Composable
private fun PageGrid(page: Page) {
    when (val p = page) {
        Page.Home -> HomePage.Grid()
        is Page.Games -> GamesPage.Grid(p)
        Page.Apps -> AppsPage.Grid()
        Page.Search -> SearchPage.Grid()
        Page.Config -> ConfigPage.Grid()
        Page.Emus -> EmusPage.Grid()
        Page.Stats -> StatsPage.Grid()
        Page.Tunes -> TunesPage.Grid()
        is Page.Folder -> FolderPage.Grid(p)
    }
}

@Composable
private fun PageShow(page: Page) {
    when (val p = page) {
        Page.Home -> HomePage.Show()
        is Page.Games -> GamesPage.Show(p)
        Page.Apps -> AppsPage.Show()
        Page.Search -> SearchPage.Show()
        Page.Config -> ConfigPage.Show()
        Page.Emus -> EmusPage.Show()
        Page.Stats -> StatsPage.Show()
        Page.Tunes -> TunesPage.Show()
        is Page.Folder -> FolderPage.Show(p)
    }
}

private fun titleFor(p: Page): String = when (p) {
    Page.Home -> "HOME"
    is Page.Games -> Library.collectionTitle(p.col).let { t -> Systems.byId(p.col.removePrefix("sys:"))?.code ?: t }
    Page.Apps -> "APPS"
    Page.Search -> "SEARCH"
    Page.Config -> "SETTINGS"
    Page.Emus -> "EMULATORS"
    Page.Stats -> "STATS"
    Page.Tunes -> "MUSIC"
    is Page.Folder -> Folders.byId(p.id)?.name?.take(14) ?: "FOLDER"
}

private fun hintsFor(p: Page): List<Pair<String, String>> = when (p) {
    Page.Home -> listOf("A" to "OPEN", "X" to "OPTIONS", "Y" to "APPS", "L2" to "SORT", "R2" to "DOCK")
    is Page.Games -> listOf("A" to "PLAY", "Y" to "FAVE", "X" to "OPTIONS", "L2" to "SORT")
    Page.Apps -> listOf("A" to "OPEN", "X" to "OPTIONS", "L2" to "SORT", "B" to "BACK")
    Page.Search -> listOf("A" to "TYPE", "X" to "DELETE", "Y" to "SPACE", "B" to "BACK")
    Page.Config -> listOf("<>" to "CHANGE", "A" to "SELECT", "B" to "BACK")
    Page.Emus -> listOf("<>" to "EMULATOR", "B" to "BACK")
    Page.Stats -> listOf("<>" to "BADGES", "B" to "BACK")
    Page.Tunes -> listOf("A" to "PLAY", "L/R" to "SKIP", "Y" to "SHUFFLE", "B" to "BACK")
    is Page.Folder -> listOf("A" to "OPEN", "X" to "OPTIONS", "Y" to "EDIT", "L2" to "SORT", "B" to "BACK")
}

// ======================================================================
// Chrome
// ======================================================================
@Composable
fun StatusBar() {
    val pal = LocalPal.current
    Row(
        Modifier.fillMaxWidth().height(26.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Chip("KOKORO", pal.acc, 10f, head = true)
        Spacer(Modifier.width(8.u))
        Chip(titleFor(AppState.page), pal.surf, 9.5f)
        Spacer(Modifier.weight(1f))
        if (Scraper.running) {
            Chip("ART ${Scraper.done}/${Scraper.total}", pal.soft, 8.5f)
            Spacer(Modifier.width(10.u))
        }
        if (Music.playing) {
            Glyph(G.NOTE, pal.soft, Modifier.size(16.u), shadow = false)
            Spacer(Modifier.width(10.u))
        }
        Notifs.Bell()
        Spacer(Modifier.width(12.u))
        val bat = AppState.battery
        if (bat >= 0) {
            SegMeter(5, ((bat + 10) / 20).coerceIn(0, 5), segW = 5f, segH = 12f, gap = 2f, rising = false,
                fill = if (bat <= 15 && !AppState.charging) pal.acc else pal.ink)
            Spacer(Modifier.width(5.u))
            Tx(if (AppState.charging) "$bat%+" else "$bat%", 10f)
            Spacer(Modifier.width(12.u))
        }
        Tx(AppState.clock, 17f, head = true)
    }
}

@Composable
fun HintBar() {
    Row(Modifier.fillMaxWidth().height(18.u), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.u)) {
        (if (AppState.dockFocus >= 0) listOf("A" to "OPEN", "X" to "OPTIONS", "L1/R1" to "MOVE", "B" to "LEAVE DOCK") else hintsFor(AppState.page)).forEach { (k, l) -> Hint(k, l) }
        Spacer(Modifier.weight(1f))
        Barcode(54f, 12f, 7)
    }
}

/** A list/menu row: accent and lifted when selected, flat surface otherwise. */
@Composable
fun ListRow(selected: Boolean, modifier: Modifier = Modifier, height: Float = 30f, content: @Composable RowScope.(fg: Color) -> Unit) {
    val pal = LocalPal.current
    val fill = if (selected) pal.acc else pal.surf
    Panel(
        modifier.fillMaxWidth().height(height.u).offset(if (selected) (-2).u else 0.u, if (selected) (-2).u else 0.u),
        fill = fill, stroke = if (selected) 2.2f else 1.4f, shadow = if (selected) 4f else 0f, shape = Pill,
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = (height * 0.45f).u), verticalAlignment = Alignment.CenterVertically) {
            content(pal.on(fill))
        }
    }
}

@Composable
fun BoxScope.Toast() {
    val t = AppState.toastText ?: return
    val pal = LocalPal.current
    Panel(
        Modifier.align(Alignment.BottomCenter).padding(bottom = 34.u),
        fill = pal.ink, stroke = 2f, shadow = 4f, ink = pal.ink, shape = Pill,
    ) {
        Row(Modifier.padding(horizontal = 14.u, vertical = 8.u), verticalAlignment = Alignment.CenterVertically) {
            Sparkle(12f, pal.soft)
            Spacer(Modifier.width(8.u))
            Tx(t, 11f, pal.surf, spacing = 1f)
        }
    }
}

@Composable
fun Dim() {
    Box(Modifier.fillMaxSize().background(LocalPal.current.ink.copy(alpha = 0.35f)).tap(null) {})
}

@Composable
private fun BoxScope.BadgePopup(b: Badge) {
    val pal = LocalPal.current
    Dim()
    Panel(Modifier.align(Alignment.Center).width(320.u), fill = pal.surf, cut = 16f, stroke = 2.4f, shadow = 7f) {
        Column(Modifier.padding(18.u), horizontalAlignment = Alignment.CenterHorizontally) {
            Chip("BADGE UNLOCKED", pal.acc, 10f, head = true)
            Spacer(Modifier.height(12.u))
            Glyph(G.TROPHY, pal.soft, Modifier.size(84.u))
            Spacer(Modifier.height(10.u))
            Tx(b.title, 24f, head = true)
            Spacer(Modifier.height(4.u))
            Tx(b.desc, 11f, pal.ink2, maxLines = 2, align = TextAlign.Center)
            Spacer(Modifier.height(12.u))
            Hint("A", "NICE")
        }
    }
}

// ======================================================================
// Boot
// ======================================================================
@Composable
private fun bootProgress(): Float {
    val tr = rememberInfiniteTransition(label = "boot")
    val t by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "bootT")
    return t
}

@Composable
fun BoxScope.BootShow() {
    val pal = LocalPal.current
    val t = bootProgress()
    Halftone(16, 6, 16f, 5f, Modifier.align(Alignment.BottomStart).padding(30.u))
    Sparkle(34f, pal.surf, Modifier.align(Alignment.TopEnd).padding(top = 70.u, end = 140.u))
    Sparkle(18f, pal.acc, Modifier.align(Alignment.TopEnd).padding(top = 120.u, end = 110.u))
    Target(120f, Modifier.align(Alignment.BottomEnd).offset(30.u, 30.u))
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Panel(fill = pal.acc, cut = 22f, stroke = 3f, shadow = 9f) {
            Tx("KOKORO", 78f, pal.on(pal.acc), head = true, modifier = Modifier.padding(horizontal = 34.u, vertical = 14.u))
        }
        Spacer(Modifier.height(22.u))
        Row(horizontalArrangement = Arrangement.spacedBy(10.u)) {
            Chip("DUAL SCREEN", pal.surf, 12f)
            Chip(pal.theme, pal.soft, 12f)
            Chip(AppState.version, pal.ink, 12f)
        }
        Spacer(Modifier.height(22.u))
        SegMeter(16, (t * 17).toInt().coerceAtMost(16), segW = 14f, segH = 20f, gap = 5f, rising = false)
    }
}

@Composable
fun BoxScope.BootGrid() {
    val pal = LocalPal.current
    val t = bootProgress()
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph(G.HEART, pal.acc, Modifier.size(110.u))
        Spacer(Modifier.height(18.u))
        Tx("BOOTING" + ".".repeat(((t * 4).toInt() % 4)), 30f, head = true)
        Spacer(Modifier.height(10.u))
        Tx("LOADING LIBRARY · ${Library.index.games.size} GAMES", 11f, pal.ink2, spacing = 2f)
        Spacer(Modifier.height(16.u))
        Barcode(160f, 24f, 11)
    }
}

// ======================================================================
// Launch transition
// ======================================================================
@Composable
fun LaunchOverlay(big: Boolean) {
    val pal = LocalPal.current
    val tr = rememberInfiniteTransition(label = "launch")
    val t by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "launchT")
    val stripe = 28.u
    Box(Modifier.fillMaxSize().background(pal.acc).tap(null) {}) {
        Canvas(Modifier.fillMaxSize()) {
            val st = stripe.toPx()
            val shift = t * st * 2
            clipRect {
                var x = -size.height + shift - st * 2
                while (x < size.width + st) {
                    val p = Path().apply {
                        moveTo(x, size.height); lineTo(x + st, size.height)
                        lineTo(x + st + size.height * 0.6f, 0f); lineTo(x + size.height * 0.6f, 0f); close()
                    }
                    drawPath(p, pal.ink.copy(alpha = 0.12f))
                    x += st * 2
                }
            }
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Tx(if (big) "NOW LOADING" else "LOADING", if (big) 70f else 40f, pal.on(pal.acc), head = true)
            Spacer(Modifier.height(16.u))
            Chip((AppState.launching ?: "").uppercase().take(40), pal.surf, if (big) 16f else 12f)
            Spacer(Modifier.height(18.u))
            SegMeter(14, (t * 15).toInt().coerceAtMost(14), segW = if (big) 16f else 11f, segH = if (big) 22f else 16f, gap = 5f,
                rising = false, fill = pal.surf, empty = pal.acc)
        }
    }
}


/** Bottom screen while a game runs on the top one: the game's art faint and full screen, its GIF big and frameless. */
@Composable
private fun BoxScope.NowPlaying(g: Game) {
    val pal = LocalPal.current
    when (Perf.npScreen) {
        2 -> { NowPlayingOff(); return }
        1 -> { NowPlayingMinimal(g); return }
    }
    val gif = rememberGif(g)
    val art = rememberArt(g, Art.Kind.COVER)
    val logo = rememberArt(g, Art.Kind.LOGO)
    var secs by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(g.id) {
        while (true) {
            secs = (System.currentTimeMillis() - AppState.nowPlayingSince) / 1000
            kotlinx.coroutines.delay(1000)
        }
    }
    GameWallpaper(g, 0.30f)
    Column(Modifier.fillMaxSize().padding(horizontal = 20.u, vertical = 16.u), horizontalAlignment = Alignment.CenterHorizontally) {
        Chip("NOW PLAYING", pal.acc, 11f, head = true)
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.u), contentAlignment = Alignment.Center) {
            // GIF or cover behind; with a logo it steps back so the logo leads
            val back = Modifier.fillMaxSize().graphicsLayer { alpha = if (logo != null) 0.35f else 1f }
            when {
                gif != null -> AnimatedArt(gif, back)
                art != null -> androidx.compose.foundation.Image(art, null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = back)
                logo == null -> Glyph(G.PAD, pal.soft, Modifier.size(120.u))
            }
            if (logo != null) FloatingLogo(logo, Modifier.fillMaxWidth(0.82f).fillMaxHeight(0.7f), lift = 8f)
        }
        if (logo == null) OutlinedTx(g.title.uppercase(), 20f, pal.surf, pal.ink, shadow = 0f, maxLines = 1, align = TextAlign.Center)
        Spacer(Modifier.height(4.u))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tx("%02d:%02d:%02d".format(secs / 3600, (secs / 60) % 60, secs % 60), 22f, head = true)
            Spacer(Modifier.width(14.u))
            Chip("TAP TO RETURN", pal.surf, 9f, modifier = Modifier.tap("np") { AppState.nowPlaying = null })
        }
    }
}

/** OFF: pure black (AMOLED pixels off). A tap shows how to get back for a few seconds. */
@Composable
private fun BoxScope.NowPlayingOff() {
    var hint by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(hint) { if (hint) { kotlinx.coroutines.delay(3000); hint = false } }
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).tap("npoff") { if (hint) AppState.nowPlaying = null else hint = true })
    if (hint) Tx("TAP AGAIN TO RETURN TO KOKORO", 12f, androidx.compose.ui.graphics.Color(0xFF555555), modifier = Modifier.align(Alignment.Center))
}

/** MINIMAL: near-black, game name and minutes played, nothing moving. */
@Composable
private fun BoxScope.NowPlayingMinimal(g: Game) {
    val pal = LocalPal.current
    var mins by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(g.id) {
        while (true) {
            mins = (System.currentTimeMillis() - AppState.nowPlayingSince) / 60000
            kotlinx.coroutines.delay(30_000)
        }
    }
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF070707)).tap("npmin") { AppState.nowPlaying = null })
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Tx(g.title.uppercase(), 22f, pal.acc, head = true, maxLines = 1)
        Spacer(Modifier.height(6.u))
        Tx("%d:%02d PLAYED · TAP TO RETURN".format(mins / 60, mins % 60), 11f, androidx.compose.ui.graphics.Color(0xFF777777), spacing = 1.5f)
    }
}

/** The game the showcase is about right now (for wallpaper and jingles). */
@Composable
private fun currentGame(): Game? = when (val p = AppState.page) {
    Page.Home -> HomePage.tiles().getOrNull(AppState.cursor("home"))?.game
    Page.Apps -> AppsRepo.ordered().getOrNull(AppState.cursor("apps"))?.takeIf { it.id in Store.gameApps }?.let { AppGames.gameFor(it) }
    is Page.Games -> GamesPage.selected(p)
    is Page.Folder -> FolderPage.selectedGame(p)
    else -> null
}

/** Swiping left from the screen's right edge opens the notifications drawer. */
fun Modifier.notifEdge(): Modifier = this.pointerInput(Unit) {
    var dx = 0f
    var fired = false
    detectDragGestures(
        onDragStart = { dx = 0f; fired = false },
        onDrag = { change, amount ->
            change.consume()
            dx += amount.x
            if (!fired && dx < -44.dp.toPx()) { fired = true; if (!Notifs.open) Notifs.toggle() }
        },
    )
}

/** Live finger offset for the bottom-screen page (pages follow your finger while you swipe). */
object SwipeFx {
    val dx = androidx.compose.animation.core.Animatable(0f)
}

/**
 * Bottom-screen finger navigation. The page tracks your finger, flips the moment you've dragged far
 * enough (no waiting for lift-off), and a quick flick flips it too. Swipe in from the left edge to go back.
 */
fun Modifier.gridSwipe(): Modifier = composed {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    this.pointerInput(Unit) {
        val vt = androidx.compose.ui.input.pointer.util.VelocityTracker()
        var total = androidx.compose.ui.geometry.Offset.Zero
        var startX = 0f
        var fired = false
        var axis = 0 // 0 undecided, 1 horizontal, 2 vertical
        fun paged() = AppState.page != Page.Tunes && AppState.page != Page.Search
        fun fire(next: Boolean) {
            fired = true
            AppState.act(if (next) Act.R1 else Act.L1)
            scope.launch { SwipeFx.dx.snapTo(0f) }
        }
        detectDragGestures(
            onDragStart = { total = androidx.compose.ui.geometry.Offset.Zero; startX = it.x; fired = false; axis = 0; vt.resetTracking() },
            onDrag = { change, amount ->
                change.consume()
                vt.addPosition(change.uptimeMillis, change.position)
                total += amount
                if (axis == 0) axis = if (kotlin.math.abs(total.x) >= kotlin.math.abs(total.y)) 1 else 2
                if (fired) return@detectDragGestures
                val edgeBack = startX < 28.dp.toPx()
                if (axis == 1 && !edgeBack && paged()) scope.launch { SwipeFx.dx.snapTo(total.x * 0.6f) }
                val trip = 72.dp.toPx()
                when {
                    edgeBack && axis == 1 && total.x > 64.dp.toPx() -> { fired = true; AppState.act(Act.B) }
                    // settings: sideways swipes flip tabs
                    AppState.page == Page.Config && axis == 1 && kotlin.math.abs(total.x) > trip -> { fired = true; ConfigPage.swipe(total.x < 0); scope.launch { SwipeFx.dx.snapTo(0f) } }
                    !paged() -> {}
                    axis == 1 && total.x < -trip -> fire(true)
                    axis == 1 && total.x > trip -> fire(false)
                    axis == 2 && total.y < -trip -> fire(true)
                    axis == 2 && total.y > trip -> fire(false)
                }
            },
            onDragEnd = {
                if (!fired && paged()) {
                    val v = vt.calculateVelocity()
                    val fling = 450.dp.toPx()
                    val min = 24.dp.toPx()
                    when {
                        axis == 1 && v.x < -fling && total.x < -min -> fire(true)
                        axis == 1 && v.x > fling && total.x > min && startX >= 28.dp.toPx() -> fire(false)
                        axis == 2 && v.y < -fling && total.y < -min -> fire(true)
                        axis == 2 && v.y > fling && total.y > min -> fire(false)
                    }
                }
                scope.launch { SwipeFx.dx.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 600f)) }
            },
            onDragCancel = { scope.launch { SwipeFx.dx.animateTo(0f) } },
        )
    }
}

/** Top-screen touch: swipe to move the cursor (left/right on grids, up/down on lists). */
fun Modifier.swipeNav(): Modifier = this.pointerInput(Unit) {
    var total = androidx.compose.ui.geometry.Offset.Zero
    var startY = 0f
    var steps = 0
    detectDragGestures(
        onDragStart = { total = androidx.compose.ui.geometry.Offset.Zero; startY = it.y; steps = 0 },
        onDrag = { change, amount ->
            change.consume()
            total += amount
            val step = 44.dp.toPx()
            val horiz = kotlin.math.abs(total.x) > kotlin.math.abs(total.y)
            if (!horiz && startY > size.height - 90.dp.toPx() && total.y < -step) {
                if (steps == 0) { steps = 1; Dock.focus() }
                return@detectDragGestures
            }
            // move one item per [step] of travel, as you drag — no waiting for lift-off
            val n = ((if (horiz) -total.x else -total.y) / step).toInt()
            while (steps < n) { steps++; AppState.act(if (horiz) Act.RIGHT else Act.DOWN) }
            while (steps > n) { steps--; AppState.act(if (horiz) Act.LEFT else Act.UP) }
        },
    )
}
