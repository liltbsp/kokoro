package com.themerchdept.kokoro

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** How a profile hands the ROM to the emulator. */
enum class LaunchMode {
    /** RetroArch: ROM path + core .so + config file as extras. */
    RETROARCH,
    /** Explicit activity, ROM as a plain file path in [EmuProfile.extra]. */
    EXTRA_PATH,
    /** Explicit activity, ROM as a content:// URI string in [EmuProfile.extra]. */
    EXTRA_URI,
    /** ACTION_VIEW with a content:// URI (activity optional). */
    VIEW_URI,
}

data class EmuProfile(
    val id: String,
    val name: String,
    val packages: List<String>,
    val activity: String?,
    val mode: LaunchMode,
    val extra: String = "",
    /** App names to find it by when the package isn't known (letters/digits only, e.g. "XENDROID"). */
    val labels: List<String> = emptyList(),
    /** If ACTION_VIEW isn't handled: (activity class, extra key) pairs to try; "" key = ACTION_VIEW to that activity. */
    val fallbacks: List<Pair<String, String>> = emptyList(),
)

object Emulators {
    val all = listOf(
        EmuProfile("ra", "RETROARCH", listOf("com.retroarch.aarch64", "com.retroarch", "com.retroarch.ra32"),
            "com.retroarch.browser.retroactivity.RetroActivityFuture", LaunchMode.RETROARCH),
        EmuProfile("duckstation", "DUCKSTATION", listOf("com.github.stenzek.duckstation"),
            "com.github.stenzek.duckstation.EmulationActivity", LaunchMode.EXTRA_URI, "bootPath"),
        EmuProfile("nethersx2", "NETHERSX2", listOf("xyz.aethersx2.android"),
            "xyz.aethersx2.android.EmulationActivity", LaunchMode.EXTRA_URI, "bootPath"),
        EmuProfile("ppsspp", "PPSSPP", listOf("org.ppsspp.ppssppgold", "org.ppsspp.ppsspp"),
            "org.ppsspp.ppsspp.PpssppActivity", LaunchMode.VIEW_URI),
        EmuProfile("dolphin", "DOLPHIN", listOf("org.dolphinemu.dolphinemu"),
            "org.dolphinemu.dolphinemu.ui.main.MainActivity", LaunchMode.EXTRA_URI, "AutoStartFile"),
        EmuProfile("melonds", "MELONDS", listOf("me.magnum.melonds"),
            "me.magnum.melonds.ui.emulator.EmulatorActivity", LaunchMode.EXTRA_URI, "uri"),
        EmuProfile("drastic", "DRASTIC", listOf("com.dsemu.drastic"),
            "com.dsemu.drastic.DraSticActivity", LaunchMode.EXTRA_PATH, "GAMEPATH"),
        EmuProfile("azahar", "AZAHAR / LIME3DS", listOf("org.azahar_emu.azahar", "io.github.lime3ds.android"),
            "org.citra.citra_emu.activities.EmulationActivity", LaunchMode.VIEW_URI),
        EmuProfile("flycast", "FLYCAST", listOf("com.flycast.emulator"),
            "com.flycast.emulator.MainActivity", LaunchMode.VIEW_URI),
        EmuProfile("eden", "EDEN", listOf("dev.eden.eden_emulator"),
            "org.yuzu.yuzu_emu.activities.EmulationActivity", LaunchMode.VIEW_URI),
        EmuProfile("m64plus", "M64PLUS FZ", listOf("org.mupen64plusae.v3.fzurita"),
            "paulscode.android.mupen64plusae.SplashActivity", LaunchMode.VIEW_URI),
        // ---- found by package and/or by app name; ROM handed over with ACTION_VIEW like frontends do ----
        EmuProfile("armsx3", "ARMSX3", listOf("com.armsx3.play", "com.armsx3"), null, LaunchMode.VIEW_URI, labels = listOf("ARMSX3")),
        EmuProfile("rpcsx", "RPCSX", listOf("net.rpcsx"), null, LaunchMode.VIEW_URI, labels = listOf("RPCSX")),
        EmuProfile("armsx2", "ARMSX2", listOf("come.nanodata.armsx2"), null, LaunchMode.VIEW_URI, labels = listOf("ARMSX2"),
            fallbacks = listOf("come.nanodata.armsx2.EmulationActivity" to "bootPath", "xyz.aethersx2.android.EmulationActivity" to "bootPath")),
        EmuProfile("azaharplus", "AZAHAR PLUS", emptyList(), null, LaunchMode.VIEW_URI, labels = listOf("AZAHARPLUS", "AZAHAR+"),
            fallbacks = listOf("org.citra.citra_emu.activities.EmulationActivity" to "")),
        EmuProfile("citra", "CITRA", listOf("org.citra.citra_emu", "org.citra.citra_emu.canary"),
            "org.citra.citra_emu.activities.EmulationActivity", LaunchMode.VIEW_URI, labels = listOf("CITRA")),
        EmuProfile("cemu", "CEMU", listOf("info.cemu.cemu", "info.cemu.Cemu"), null, LaunchMode.VIEW_URI, labels = listOf("CEMU")),
        EmuProfile("edenduo", "EDEN DUO", emptyList(), null, LaunchMode.VIEW_URI, labels = listOf("EDENDUO"),
            fallbacks = listOf("org.yuzu.yuzu_emu.activities.EmulationActivity" to "")),
        EmuProfile("nyushu", "NYUSHU", emptyList(), null, LaunchMode.VIEW_URI, labels = listOf("NYUSHU"),
            fallbacks = listOf("org.yuzu.yuzu_emu.activities.EmulationActivity" to "")),
        EmuProfile("droiddeck", "DROID DECK", emptyList(), null, LaunchMode.VIEW_URI, labels = listOf("DROIDDECK")),
        EmuProfile("gbaduo", "GBA DUO", emptyList(), null, LaunchMode.VIEW_URI, labels = listOf("GBADUO")),
        EmuProfile("hakux", "HAKUX", emptyList(), null, LaunchMode.VIEW_URI, labels = listOf("HAKUX")),
        EmuProfile("ppssppduo", "PPSSPP DUO", listOf("org.ppsspp.ppssppduo"), null, LaunchMode.VIEW_URI, labels = listOf("PPSSPPDUO"),
            fallbacks = listOf("org.ppsspp.ppsspp.PpssppActivity" to "")),
        EmuProfile("pokedaisy", "POKEDAISY", emptyList(), null, LaunchMode.VIEW_URI, labels = listOf("POKEDAISY")),
        EmuProfile("xendroid", "XENDROID+", emptyList(), null, LaunchMode.VIEW_URI, labels = listOf("XENDROID", "XENDROIDPLUS")),
    )

    private fun norm(s: String) = s.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '+' }.replace("+", "PLUS")

    private var labelCache: Pair<Any, HashMap<String, String?>>? = null

    /** Packages of installed apps whose name matches one of [p]'s labels (exact first, then "starts with"). */
    private fun byLabel(ctx: Context, p: EmuProfile): String? {
        if (p.labels.isEmpty()) return null
        val key: Any = AppsRepo.apps
        val cache = labelCache?.takeIf { it.first === key }?.second ?: HashMap<String, String?>().also { labelCache = key to it }
        return cache.getOrPut(p.id) { findByLabel(ctx, p) }
    }

    private fun findByLabel(ctx: Context, p: EmuProfile): String? {
        val want = p.labels.map { norm(it) }
        val apps = AppsRepo.apps.map { it.label to it.pkg }.ifEmpty {
            runCatching {
                val pm = ctx.packageManager
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            }.getOrDefault(emptyList())
        }
        val named = apps.map { (l, pkg) -> norm(l) to pkg }
        return named.firstOrNull { (l, _) -> l in want }?.second
            ?: named.firstOrNull { (l, _) -> want.any { w -> l.startsWith(w) } }?.second
    }

    fun byId(id: String): EmuProfile? = all.firstOrNull { it.id == id }

    fun installedPackage(ctx: Context, p: EmuProfile): String? =
        p.packages.firstOrNull { isInstalled(ctx, it) } ?: byLabel(ctx, p)

    @Suppress("DEPRECATION")
    fun isInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: Exception) {
        false
    }

    /** The profile id currently chosen for [sys]. */
    fun chosenFor(sys: GameSystem): String =
        Store.settings.emuFor[sys.id]?.takeIf { it in sys.emus }
            ?: sys.emus.firstOrNull { id -> byId(id)?.let { installedPackage(App.instance, it) } != null }
            ?: sys.emus.firstOrNull() ?: ""

    private fun provider(ctx: Context, f: File): Uri =
        FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    /**
     * Starts [game]. Returns null on success or a short error for the toast.
     * [displayId] picks the screen the emulator opens on (null = let Android decide).
     */
    /** Package of the last game KOKORO started (emulator or Android game), to bring it back to the front. */
    var lastPkg: String? = null

    fun launch(ctx: Context, game: Game, displayId: Int?): String? {
        if (game.system == AppGames.SYSTEM) { lastPkg = AppGames.appOf(game)?.pkg; return AppGames.launch(ctx, game, displayId) }
        val sys = Systems.byId(game.system) ?: return "UNKNOWN SYSTEM"
        val prof = byId(chosenFor(sys)) ?: return "NO EMULATOR SET"
        val pkg = installedPackage(ctx, prof) ?: return "${prof.name} IS NOT INSTALLED"
        lastPkg = pkg
        val file = File(game.path)
        if (!file.exists()) return "FILE MISSING - RESCAN"

        val intent: Intent = try {
            when (prof.mode) {
                LaunchMode.RETROARCH -> {
                    val core = sys.core ?: return "NO RETROARCH CORE FOR ${sys.code}"
                    Intent(Intent.ACTION_MAIN).apply {
                        component = ComponentName(pkg, prof.activity!!)
                        putExtra("ROM", file.absolutePath)
                        putExtra("LIBRETRO", "/data/data/$pkg/cores/${core}_libretro_android.so")
                        putExtra("CONFIGFILE", "/storage/emulated/0/Android/data/$pkg/files/retroarch.cfg")
                        putExtra("QUITFOCUS", "")
                        putExtra("IME", "com.android.inputmethod.latin/.LatinIME")
                    }
                }
                LaunchMode.EXTRA_PATH -> Intent(Intent.ACTION_MAIN).apply {
                    component = ComponentName(pkg, prof.activity!!)
                    putExtra(prof.extra, file.absolutePath)
                }
                LaunchMode.EXTRA_URI -> {
                    val uri = provider(ctx, file)
                    ctx.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    Intent(Intent.ACTION_MAIN).apply {
                        component = ComponentName(pkg, prof.activity!!)
                        putExtra(prof.extra, uri.toString())
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                LaunchMode.VIEW_URI -> {
                    val uri = provider(ctx, file)
                    ctx.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/octet-stream")
                        if (prof.activity != null) component = ComponentName(pkg, prof.activity) else setPackage(pkg)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
            }
        } catch (e: IllegalArgumentException) {
            return "CAN'T SHARE FILE: ${e.message?.take(40)}"
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

        val opts = if (displayId != null) ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle() else null
        return try {
            ctx.startActivity(intent, opts)
            null
        } catch (e: android.content.ActivityNotFoundException) {
            fallback(ctx, prof, pkg, file, opts)
        } catch (e: Exception) {
            "${prof.name}: ${e.javaClass.simpleName.uppercase()}"
        }
    }

    /** The emulator didn't answer ACTION_VIEW: try its known activities, then just open it. Null = launched. */
    private fun fallback(ctx: Context, prof: EmuProfile, pkg: String, file: File, opts: android.os.Bundle?): String? {
        val uri = runCatching { provider(ctx, file) }.getOrNull() ?: return "CAN'T SHARE FILE"
        ctx.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        for ((act, key) in prof.fallbacks) {
            val i = if (key.isEmpty()) Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream")
            else Intent(Intent.ACTION_MAIN).putExtra(key, uri.toString())
            i.component = ComponentName(pkg, act)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (runCatching { ctx.startActivity(i, opts) }.isSuccess) return null
        }
        val main = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return "${prof.name} WON'T OPEN"
        ctx.startActivity(main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), opts)
        AppState.toast("${prof.name} OPENED · PICK THE GAME THERE")
        return null
    }
}
