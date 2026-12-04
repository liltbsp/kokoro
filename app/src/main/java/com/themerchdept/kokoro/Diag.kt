package com.themerchdept.kokoro

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Black box recorder. Crashes go to Kokoro/crash-log.txt; any time the UI thread stalls for more than
 * four seconds, what it was stuck on goes to Kokoro/freeze-log.txt. Both are trimmed so they stay small.
 */
object Diag {
    private const val STALL_MS = 4000L
    @Volatile private var lastPong = SystemClock.uptimeMillis()
    @Volatile private var reported = false

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    private fun append(name: String, text: String) {
        runCatching {
            val f = File(Backup.dir(), name)
            f.parentFile?.mkdirs()
            val old = if (f.isFile) f.readText().takeLast(60_000) else ""
            f.writeText(old + text + "\n")
        }
    }

    private var ver = "?"

    fun install(ctx: android.content.Context) {
        ver = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            append("crash-log.txt", "==== ${stamp()} KOKORO $ver crashed on ${t.name}\n" + e.stackTraceToString())
            prev?.uncaughtException(t, e)
        }
        val main = Handler(Looper.getMainLooper())
        val pong = Runnable { lastPong = SystemClock.uptimeMillis(); reported = false }
        Thread({
            while (true) {
                main.post(pong)
                val t0 = SystemClock.uptimeMillis()
                Thread.sleep(1000)
                // the whole app was paused by Android (in the background): not a freeze
                if (SystemClock.uptimeMillis() - t0 > 2500) { lastPong = SystemClock.uptimeMillis(); continue }
                val stuck = SystemClock.uptimeMillis() - lastPong
                if (stuck > STALL_MS && !reported) {
                    reported = true
                    val trace = Looper.getMainLooper().thread.stackTrace.joinToString("\n") { "    at $it" }
                    val rt = Runtime.getRuntime()
                    val mem = "heap ${(rt.totalMemory() - rt.freeMemory()) / 1048576}MB / ${rt.maxMemory() / 1048576}MB"
                    append("freeze-log.txt", "==== ${stamp()} KOKORO $ver UI stuck ${stuck}ms ($mem)\n$trace")
                }
            }
        }, "kokoro-watchdog").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }
}
