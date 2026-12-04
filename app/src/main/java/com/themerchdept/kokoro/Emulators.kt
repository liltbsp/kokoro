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
    )

    fun byId(id: String): EmuProfile? = all.firstOrNull { it.id == id }

    fun installedPackage(ctx: Context, p: EmuProfile): String? =
        p.packages.firstOrNull { isInstalled(ctx, it) }

    @Suppress("DEPRECATION")
    fun isInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: Exception) {
        false
    }

    /** The profile id currently chosen for [sys]. */
    fun chosenFor(sys: GameSystem): String =
        Store.settings.emuFor[sys.id]?.takeIf { it in sys.emus } ?: sys.emus.firstOrNull() ?: ""

    private fun provider(ctx: Context, f: File): Uri =
        FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    /**
     * Starts [game]. Returns null on success or a short error for the toast.
     * [displayId] picks the screen the emulator opens on (null = let Android decide).
     */
    fun launch(ctx: Context, game: Game, displayId: Int?): String? {
        if (game.system == AppGames.SYSTEM) return AppGames.launch(ctx, game, displayId)
        val sys = Systems.byId(game.system) ?: return "UNKNOWN SYSTEM"
        val prof = byId(chosenFor(sys)) ?: return "NO EMULATOR SET"
        val pkg = installedPackage(ctx, prof) ?: return "${prof.name} IS NOT INSTALLED"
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

        return try {
            val opts = if (displayId != null) ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle() else null
            ctx.startActivity(intent, opts)
            null
        } catch (e: Exception) {
            "${prof.name}: ${e.javaClass.simpleName.uppercase()}"
        }
    }
}
