package com.themerchdept.kokoro

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One notification as KOKORO shows it. */
data class NItem(
    val key: String,
    val pkg: String,
    val app: String,
    val title: String,
    val text: String,
    val time: Long,
    val icon: ImageBitmap?,
    val intent: PendingIntent?,
    val clearable: Boolean,
)

/**
 * Android hands notifications to this service once the user allows "Notification access" for KOKORO.
 * We mirror them into [Notifs] so the launcher can show a bell count, a notification centre,
 * pop-up banners and unread dots on app tiles — without ever showing Android's own shade.
 */
class KokoroNotifService : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
        Notifs.connected = true
        refresh()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        Notifs.connected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        refresh()
        toItem(sbn)?.let { Notifs.onNew(it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) = refresh()

    private fun refresh() {
        val list = runCatching { activeNotifications?.toList() }.getOrNull() ?: emptyList()
        Notifs.publish(list.mapNotNull { toItem(it) }.sortedByDescending { it.time })
    }

    private fun toItem(sbn: StatusBarNotification): NItem? {
        val n = sbn.notification
        if (sbn.packageName == packageName) return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null
        val pm = packageManager
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
        val icon = runCatching { pm.getApplicationIcon(sbn.packageName).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        return NItem(sbn.key, sbn.packageName, label, title, text, sbn.postTime, icon, n.contentIntent, sbn.isClearable)
    }

    companion object {
        @Volatile var instance: KokoroNotifService? = null
    }
}

object Notifs {
    var items by mutableStateOf<List<NItem>>(emptyList())
        private set
    var connected by mutableStateOf(false)
    /** Notification centre overlay. */
    var open by mutableStateOf(false)
        private set
    var idx by mutableIntStateOf(0)
    /** Pop-up banner for the newest arrival. */
    var banner by mutableStateOf<NItem?>(null)
        private set
    private var bannerJob: Job? = null
    private var seen = HashSet<String>()

    val count get() = items.size
    fun countFor(pkg: String) = items.count { it.pkg == pkg }

    fun hasAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(App.instance).contains(App.instance.packageName)

    fun requestAccess() {
        val ctx = AppState.activityRef?.get() ?: App.instance
        val cn = ComponentName(ctx, KokoroNotifService::class.java).flattenToString()
        val detail = Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS")
            .putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME", cn)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(detail) }.onFailure {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { AppState.error("COULDN'T OPEN NOTIFICATION SETTINGS") }
        }
        AppState.toast("TURN ON KOKORO, THEN COME BACK")
    }

    internal fun publish(list: List<NItem>) {
        AppState.scope.launch {
            items = list
            idx = idx.coerceIn(0, (list.size - 1).coerceAtLeast(0))
            if (seen.isEmpty()) seen.addAll(list.map { it.key + "|" + it.time })
        }
    }

    internal fun onNew(n: NItem) {
        AppState.scope.launch {
            if (!n.clearable || !seen.add(n.key + "|" + n.time)) return@launch
            if (!Store.settings.notifPopups || AppState.launching != null || !AppState.booted) return@launch
            banner = n
            Sfx.play(Sfx.S.TOGGLE)
            bannerJob?.cancel()
            bannerJob = AppState.scope.launch { delay(4000); banner = null }
        }
    }

    fun toggle() {
        if (!hasAccess()) { requestAccess(); return }
        open = !open
        idx = 0
        Sfx.play(if (open) Sfx.S.SELECT else Sfx.S.BACK)
    }

    fun close() { open = false; Sfx.play(Sfx.S.BACK) }
    fun dismissCenter() { open = false }

    fun launch(n: NItem) {
        open = false
        banner = null
        val ctx = AppState.activityRef?.get() ?: App.instance
        val ok = runCatching { n.intent?.send(); n.intent != null }.getOrDefault(false)
        if (!ok) {
            // no tap action: open the app instead
            val i = ctx.packageManager.getLaunchIntentForPackage(n.pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (i != null) runCatching { ctx.startActivity(i) } else AppState.error("NOTHING TO OPEN")
        }
        if (n.clearable) dismiss(n, quiet = true)
        Sfx.play(Sfx.S.SELECT)
    }

    fun dismiss(n: NItem, quiet: Boolean = false) {
        if (!n.clearable) { if (!quiet) AppState.error("THIS ONE CAN'T BE CLEARED"); return }
        runCatching { KokoroNotifService.instance?.cancelNotification(n.key) }
        items = items.filter { it.key != n.key }
        if (!quiet) Sfx.play(Sfx.S.BACK)
    }

    fun clearAll() {
        runCatching { KokoroNotifService.instance?.cancelAllNotifications() }
        items = items.filter { !it.clearable }
        Sfx.play(Sfx.S.BACK)
        AppState.toast("CLEARED")
    }

    private const val PER = 5

    fun onAct(a: Act) {
        val list = items
        when (a) {
            Act.B, Act.SELECT -> close()
            Act.A -> list.getOrNull(idx)?.let { launch(it) }
            Act.X -> list.getOrNull(idx)?.let { dismiss(it) }
            Act.Y -> if (list.isNotEmpty()) clearAll()
            Act.UP -> if (idx > 0) { idx--; Sfx.play(Sfx.S.NAV); Haptics.tick() }
            Act.DOWN -> if (idx < list.lastIndex) { idx++; Sfx.play(Sfx.S.NAV); Haptics.tick() }
            Act.L1, Act.LEFT -> if (idx >= PER) { idx -= PER; Sfx.play(Sfx.S.NAV) }
            Act.R1, Act.RIGHT -> if (idx + PER <= list.lastIndex) { idx += PER; Sfx.play(Sfx.S.NAV) } else if (idx < list.lastIndex) { idx = list.lastIndex; Sfx.play(Sfx.S.NAV) }
            else -> {}
        }
    }

    fun ago(t: Long): String {
        val m = (System.currentTimeMillis() - t) / 60000
        return when {
            m < 1 -> "NOW"
            m < 60 -> "${m}M"
            m < 1440 -> "${m / 60}H"
            else -> "${m / 1440}D"
        }
    }

    // ------------------------------------------------------------------ UI
    /** The bell in the status bar: count + tap to open. */
    @Composable
    fun Bell() {
        val pal = LocalPal.current
        Row(Modifier.tap("bell") { toggle() }, verticalAlignment = Alignment.CenterVertically) {
            Glyph(G.BELL, if (count > 0) pal.acc else pal.soft, Modifier.size(17.u), shadow = false)
            if (count > 0) {
                Spacer(Modifier.width(3.u))
                Tx("$count", 10f, head = true)
            }
        }
    }

    /** Little count dot for app tiles and dock slots. */
    @Composable
    fun BoxScope.Dot(pkg: String, size: Float = 16f) {
        val n = countFor(pkg)
        if (n <= 0) return
        val pal = LocalPal.current
        Box(
            Modifier.align(Alignment.TopEnd).zIndex(3f).padding(3.u).size(size.u).flat(pal.acc, pal.ink, CircleShape, 1.6.u, 0.u),
            contentAlignment = Alignment.Center,
        ) { Tx(if (n > 9) "9+" else "$n", size * 0.55f, pal.on(pal.acc), head = true) }
    }

    /** Notification centre, drawn over the menu screen. */
    @Composable
    fun Center() {
        val pal = LocalPal.current
        // slides in from the right edge; drag it back to the right to close
        val slide = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(1f) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        androidx.compose.runtime.LaunchedEffect(Unit) { slide.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 500f)) }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wPx = with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth * 0.8f).toPx() }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - slide.value }) { Dim() }
            Box(Modifier.fillMaxSize().tap("ndim") { close() })
            Panel(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.8f).padding(vertical = 8.u)
                    .graphicsLayer { translationX = slide.value * wPx }
                    .pointerInput(Unit) {
                        var drag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { drag = 0f },
                            onHorizontalDrag = { ch, d ->
                                ch.consume()
                                drag = (drag + d).coerceAtLeast(0f)
                                scope.launch { slide.snapTo(drag / wPx) }
                            },
                            onDragEnd = {
                                if (drag > wPx * 0.3f) scope.launch { slide.animateTo(1f, androidx.compose.animation.core.tween(160)); close() }
                                else scope.launch { slide.animateTo(0f, androidx.compose.animation.core.spring()) }
                            },
                        )
                    },
                fill = pal.field, cut = 16f, stroke = 2.4f, shadow = 6f,
            ) {
                Column(Modifier.fillMaxSize().padding(12.u), verticalArrangement = Arrangement.spacedBy(6.u)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Glyph(G.BELL, pal.acc, Modifier.size(20.u))
                        Spacer(Modifier.width(6.u))
                        Chip("NOTIFICATIONS", pal.acc, 10f, head = true)
                        Spacer(Modifier.width(6.u))
                        Tx("${items.size}", 10f, pal.ink2)
                        Spacer(Modifier.weight(1f))
                        if (items.any { it.clearable }) Box(Modifier.tap("nclearall") { clearAll() }) { Chip("CLEAR ALL", pal.surf, 8.5f) }
                    }
                    val list = items
                    if (list.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) { Notice(G.BELL, "ALL CLEAR", "Nothing new. Swipe in from the right edge any time.") }
                    } else {
                        val i0 = idx.coerceIn(0, list.lastIndex)
                        val page = i0 / PER
                        PageSlide(page, Modifier.weight(1f).fillMaxWidth()) { pg ->
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.u)) {
                                for (r in 0 until PER) {
                                    val i = pg * PER + r
                                    Box(Modifier.weight(1f).fillMaxWidth()) {
                                        list.getOrNull(i)?.let { n ->
                                            androidx.compose.runtime.key(n.key) { SwipeRow(n, i == i0) { if (idx == i) launch(n) else idx = i } }
                                        }
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.u)) {
                            Hint("A", "OPEN"); Hint("X", "CLEAR")
                            Tx("SWIPE A ROW TO CLEAR", 8f, pal.ink2, spacing = 1f)
                            Spacer(Modifier.weight(1f))
                            PagerChip(page, (list.size + PER - 1) / PER)
                        }
                    }
                }
            }
        }
    }

    /** A notification you can fling sideways to clear (it springs back if it can't be cleared). */
    @Composable
    private fun SwipeRow(n: NItem, sel: Boolean, onTap: () -> Unit) {
        val off = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() }
            NRow(n, sel, Modifier
                .graphicsLayer { translationX = off.value; alpha = 1f - (kotlin.math.abs(off.value) / w).coerceIn(0f, 0.9f) }
                .pointerInput(n.key) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { ch, d -> ch.consume(); scope.launch { off.snapTo(off.value + d) } },
                        onDragEnd = {
                            if (kotlin.math.abs(off.value) > w * 0.35f && n.clearable) {
                                scope.launch {
                                    off.animateTo(if (off.value > 0) w else -w, androidx.compose.animation.core.tween(140))
                                    dismiss(n)
                                }
                            } else {
                                if (!n.clearable && kotlin.math.abs(off.value) > w * 0.35f) AppState.error("THIS ONE CAN'T BE CLEARED")
                                scope.launch { off.animateTo(0f, androidx.compose.animation.core.spring()) }
                            }
                        },
                    )
                }
                .tap("n" + n.key) { onTap() })
        }
    }

    @Composable
    private fun NRow(n: NItem, sel: Boolean, modifier: Modifier) {
        val pal = LocalPal.current
        val fill = if (sel) pal.acc else pal.surf
        val fg = pal.on(fill)
        Panel(modifier.fillMaxSize(), fill = fill, shape = Pill, stroke = if (sel) 2.4f else 1.8f, shadow = if (sel) 5f else 2f) {
            Row(Modifier.fillMaxSize().padding(horizontal = 10.u), verticalAlignment = Alignment.CenterVertically) {
                n.icon?.let { Image(it, null, Modifier.size(30.u)) } ?: Glyph(G.BELL, pal.soft, Modifier.size(26.u), shadow = false)
                Spacer(Modifier.width(10.u))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tx(n.app.uppercase(), 8f, fg.copy(alpha = 0.75f), spacing = 1f, maxLines = 1)
                        Spacer(Modifier.width(6.u))
                        Tx(ago(n.time), 8f, fg.copy(alpha = 0.6f))
                    }
                    Tx(n.title.ifEmpty { n.app }, 12f, fg, head = true, maxLines = 1)
                    if (n.text.isNotEmpty()) Tx(n.text, 9.5f, fg, maxLines = 1)
                }
            }
        }
    }

    /** Pop-up banner on the showcase screen when something new arrives. */
    @Composable
    fun BoxScope.Banner() {
        val pal = LocalPal.current
        val b = banner
        AnimatedVisibility(
            visible = b != null && !open,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.u),
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            val n = b ?: items.firstOrNull() ?: return@AnimatedVisibility
            Panel(Modifier.widthIn(max = 560.u).height(58.u).tap("banner") { launch(n) }, fill = pal.surf, shape = Pill, stroke = 2.4f, shadow = 7f) {
                Row(Modifier.fillMaxHeight().padding(horizontal = 14.u), verticalAlignment = Alignment.CenterVertically) {
                    n.icon?.let { Image(it, null, Modifier.size(34.u)) } ?: Glyph(G.BELL, pal.acc, Modifier.size(30.u))
                    Spacer(Modifier.width(12.u))
                    Column(Modifier.weight(1f, fill = false)) {
                        Tx(n.app.uppercase() + " · " + ago(n.time), 8.5f, pal.ink2, spacing = 1f, maxLines = 1)
                        Tx(n.title.ifEmpty { n.app }, 14f, head = true, maxLines = 1)
                        if (n.text.isNotEmpty()) Tx(n.text, 10f, pal.ink2, maxLines = 1)
                    }
                    Spacer(Modifier.width(12.u))
                    Chip("TAP", pal.acc, 9f)
                }
            }
        }
    }
}
