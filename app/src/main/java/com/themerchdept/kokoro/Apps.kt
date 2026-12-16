package com.themerchdept.kokoro

import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

/** One line in a setup screen: a name, what it's set to, and what A / left-right do. */
class SetupRow(
    val label: String,
    val value: () -> String,
    val change: ((Int) -> Unit)? = null,
    val press: (() -> Unit)? = null,
)

/** Shared controller-friendly setup screen for the KOKOMANAGER and KOKOBOARD apps. */
abstract class SetupActivity : ComponentActivity() {
    abstract val title: String
    abstract val subtitle: String
    abstract fun rows(): List<SetupRow>

    private var idx by mutableIntStateOf(0)
    private var tick by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideBars(window)
        setContent {
            CompositionLocalProvider(LocalPal provides AppState.palette) { Scaled(720f) { Screen() } }
        }
    }

    override fun onResume() { super.onResume(); tick++ }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val list = rows()
        when (Input.map(keyCode)) {
            Act.UP -> idx = (idx - 1).coerceAtLeast(0)
            Act.DOWN -> idx = (idx + 1).coerceAtMost(list.lastIndex)
            Act.LEFT -> list.getOrNull(idx)?.change?.invoke(-1)
            Act.RIGHT -> list.getOrNull(idx)?.change?.invoke(1)
            Act.A -> list.getOrNull(idx)?.let { r -> (r.press ?: r.change?.let { c -> { c(1) } })?.invoke() }
            Act.B -> finish()
            else -> return super.onKeyDown(keyCode, event)
        }
        tick++
        return true
    }

    @Composable
    private fun Screen() {
        val pal = LocalPal.current
        LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } } // permissions change outside the app
        tick
        val list = rows()
        Box(Modifier.fillMaxSize().background(pal.field)) {
            Column(Modifier.fillMaxSize().padding(28.u)) {
                Tx(title, 40f, head = true)
                Tx(subtitle, 12f, pal.ink2, spacing = 1.2f, maxLines = 3)
                Spacer(Modifier.height(18.u))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.u)) {
                    list.forEachIndexed { i, r ->
                        val sel = i == idx
                        val fill = if (sel) pal.acc else pal.surf
                        Panel(Modifier.fillMaxWidth().height(54.u).tap("setup$i") { idx = i; (r.press ?: r.change?.let { c -> { c(1) } })?.invoke(); tick++ },
                            fill = fill, cut = 9f, stroke = if (sel) 2.6f else 1.8f, shadow = if (sel) 5f else 3f) {
                            Row(Modifier.fillMaxSize().padding(horizontal = 16.u), verticalAlignment = Alignment.CenterVertically) {
                                Tx(r.label, 16f, pal.on(fill), head = true, modifier = Modifier.weight(1f))
                                Tx(r.value(), 14f, pal.on(fill), spacing = 0.8f)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.u))
                Row(horizontalArrangement = Arrangement.spacedBy(12.u), verticalAlignment = Alignment.CenterVertically) {
                    Hint("A", "PRESS"); Hint("◀▶", "CHANGE"); Hint("B", "CLOSE")
                    Spacer(Modifier.weight(1f))
                    AppState.toastText?.let { Tx(it, 11f, pal.ink, spacing = 1f) }
                }
            }
        }
    }

    protected fun cycleTheme(d: Int) {
        val all = Palettes.all
        val p = all[(all.indexOf(AppState.palette).coerceAtLeast(0) + d).mod(all.size)]
        AppState.palette = p
        Store.update { it.copy(palette = p.id) }
    }
}

/**
 * KOKOMANAGER's app icon. Once it's set up (accessibility switch on, so it can sit above AYN's menu and keep
 * running for the AYN button), opening the app just pops the panel up. Until then, it shows setup.
 */
class ManagerActivity : SetupActivity() {
    override val title = "KOKOMANAGER"
    override val subtitle = "PERFORMANCE · FAN · LIGHTS · SCREENS · QUICK TOGGLES · STATS. THE AYN BUTTON OPENS AND CLOSES IT; HOLD IT TO TURN THE BOTTOM SCREEN OFF."

    private val ready get() = KokoPointerService.enabled() && Screens.canOverlay()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (ready && intent?.getBooleanExtra("setup", false) != true) { KokoManager.show(); finish() }
    }

    override fun rows() = listOf(
        SetupRow("1 · SHOW OVER APPS", { if (Screens.canOverlay()) "ALLOWED" else "A TO ALLOW" }, press = { Screens.requestOverlay() }),
        SetupRow("2 · ACCESSIBILITY", { if (KokoPointerService.enabled()) "ON" else "A · TURN ON 'KOKOMANAGER'" }, press = { KokoPointerService.openSettings() }),
        SetupRow("THE THOR'S HELPER", { if (PServer.available) "ANSWERING" else "NOT ANSWERING" }),
        SetupRow("AYN MENU APP", { Thor.stockState }),
        SetupRow("AYN BUTTON", { if (Store.settings.kokoManager) "KOKOMANAGER" else "AYN MENU" }, change = { Thor.setManager(!Store.settings.kokoManager) }),
        SetupRow("THEME", { AppState.palette.theme }, change = { d -> cycleTheme(d) }),
        SetupRow("OPEN KOKOMANAGER", { if (ready) "" else "FINISH 1 + 2 FIRST" }, press = { if (ready) { KokoManager.show(); finish() } else AppState.error("FINISH 1 AND 2 FIRST") }),
    )
}

/** KOKOBOARD's app: setup and settings for the system keyboard and trackpad. */
class BoardActivity : SetupActivity() {
    override val title = "KOKOBOARD"
    override val subtitle = "A KEYBOARD FOR EVERY APP, WITH A TRACKPAD. OPENS ON THE BOTTOM SCREEN AND CAN JUMP TO THE TOP."

    private val shortcuts = listOf("OFF", "L3 + R3", "SELECT + L3", "SELECT + R3")

    override fun rows() = listOf(
        SetupRow("1 · KEYBOARD", { KB.status() }, press = { KB.setup() }),
        SetupRow("2 · TRACKPAD CLICKS", { if (KokoPointerService.enabled()) "ON" else "A · TURN ON" }, press = { KokoPointerService.openSettings() }),
        SetupRow("3 · SHOW OVER APPS", { if (Screens.canOverlay()) "ALLOWED" else "A TO ALLOW" }, press = { Screens.requestOverlay() }),
        SetupRow("TRACKPAD SHORTCUT", { shortcuts[Store.settings.kbShortcut.coerceIn(0, 3)] },
            change = { d -> Store.update { it.copy(kbShortcut = (it.kbShortcut + d).mod(4)) } }),
        SetupRow("TRACKPAD SPEED", { "${Store.settings.trackSpeed}" },
            change = { d -> Store.update { it.copy(trackSpeed = (it.trackSpeed + d).coerceIn(1, 5)) } }),
        SetupRow("CURSOR", { Cursors.names[Store.settings.cursor.coerceIn(0, Cursors.names.lastIndex)] },
            change = { d -> Store.update { it.copy(cursor = (it.cursor + d).mod(Cursors.names.size - 1)) } }),
        SetupRow("THEME", { AppState.palette.theme }, change = { d -> cycleTheme(d) }),
        SetupRow("INPUT SETTINGS", { "" }, press = {
            runCatching { startActivity(android.content.Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }),
    )
}
