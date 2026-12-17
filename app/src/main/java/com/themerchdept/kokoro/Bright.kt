package com.themerchdept.kokoro

import android.os.SystemClock
import java.io.Writer
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors

/**
 * Each screen's own brightness. Writing the brightness settings isn't enough on the Thor: the top screen's
 * setting moves both screens, and the bottom screen's setting is only a note AYN's menu keeps. What actually
 * sets one screen is Android's DisplayManager.setBrightness(display, level), which needs system rights.
 *
 * So KOKOMANAGER starts a tiny helper process from its own APK through the Thor's built-in helper
 * ([BrightDaemon]) and streams levels to it over a local socket while you drag. If that can't start, each
 * change on release runs as a one-off command instead (slower, but still per screen).
 */
object Bright {
    private val worker = Executors.newSingleThreadExecutor()
    private var out: Writer? = null
    /** Held so the connection isn't closed when it's garbage collected. */
    private var sock: java.net.Socket? = null
    private var failedAt = 0L
    /** Last thing that went wrong, for the screen (empty when fine). */
    @Volatile var problem = ""
        private set

    private val apk get() = App.instance.applicationInfo.sourceDir
    private val cls = BrightDaemon::class.java.name

    /** [display]: Android display id. [level]: 0..1. [final]: false while dragging, true on release. */
    fun send(display: Int, level: Float, final: Boolean) {
        val line = "${if (final) "s" else "t"} $display ${"%.4f".format(java.util.Locale.US, level.coerceIn(0.004f, 1f))}"
        worker.execute {
            val w = out ?: connect()
            if (w != null) {
                val ok = runCatching { w.write(line + "\n"); w.flush() }.isSuccess
                if (ok) return@execute
                out = null
                connect()?.let { w2 -> if (runCatching { w2.write(line + "\n"); w2.flush() }.isSuccess) return@execute }
            }
            // one-off fallback: only for the final level (one helper call each)
            if (final) PServer.runNow("CLASSPATH=$apk app_process /system/bin $cls $line")
        }
    }

    /** Starts the helper process and waits up to 4 s for it to call back. Null if it didn't. */
    private fun connect(): Writer? {
        if (SystemClock.uptimeMillis() - failedAt < 60_000 && failedAt != 0L) return null
        return runCatching {
            ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
                server.soTimeout = 4000
                if (!PServer.runNow("CLASSPATH=$apk nohup app_process /system/bin $cls port ${server.localPort} >/dev/null 2>&1 &")) {
                    problem = "HELPER DIDN'T ANSWER"; return@runCatching null
                }
                val s = try { server.accept() } catch (e: SocketTimeoutException) { problem = "BRIGHTNESS HELPER DIDN'T START"; return@runCatching null }
                problem = ""
                sock = s
                s.getOutputStream().bufferedWriter().also { out = it }
            }
        }.getOrNull().also { if (it == null) failedAt = SystemClock.uptimeMillis() }
    }
}

/**
 * Runs inside the helper process (started with app_process, with the Thor helper's rights), not in the app.
 * `port N`: reads "t|s DISPLAY LEVEL" lines from KOKOMANAGER until it closes. Otherwise applies one line and exits.
 * t = temporary (while dragging, smooth), s = set (on release, remembered).
 */
object BrightDaemon {
    @JvmStatic
    fun main(args: Array<String>) {
        val k = Class.forName("android.hardware.display.DisplayManagerGlobal")
        val g = k.getMethod("getInstance").invoke(null)
        val i = Int::class.javaPrimitiveType
        val f = Float::class.javaPrimitiveType
        val set = k.getMethod("setBrightness", i, f)
        val temp = runCatching { k.getMethod("setTemporaryBrightness", i, f) }.getOrNull()
        fun apply(line: String) {
            val p = line.trim().split(' ')
            if (p.size < 3) return
            val d = p[1].toIntOrNull() ?: return
            val v = p[2].toFloatOrNull()?.coerceIn(0f, 1f) ?: return
            runCatching { if (p[0] == "t" && temp != null) temp.invoke(g, d, v) else set.invoke(g, d, v) }
        }
        if (args.firstOrNull() != "port") { apply(args.joinToString(" ")); return }
        val port = args.getOrNull(1)?.toIntOrNull() ?: return
        java.net.Socket(InetAddress.getLoopbackAddress(), port).use { s ->
            s.getInputStream().bufferedReader().forEachLine { apply(it) }
        }
    }
}
