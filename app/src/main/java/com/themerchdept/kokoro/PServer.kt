package com.themerchdept.kokoro

import android.os.IBinder
import android.os.Parcel
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * AYN's stock firmware ships a root helper service, "PServerBinder", that runs a shell command for any
 * app (it's how AYN's own menu changes the fan and performance modes). Wire format, as documented by
 * the community: transaction 0, no interface token, int32 count, then the command and "0" (no output).
 * Every call here runs off the main thread. Commands longer than one line go through a script file.
 */
object PServer {
    private const val TAG = "KokoPServer"

    private fun binder(): IBinder? = runCatching {
        val sm = Class.forName("android.os.ServiceManager")
        sm.getMethod("checkService", String::class.java).invoke(null, "PServerBinder") as IBinder?
    }.getOrNull()

    /** True when the Thor's root helper answers. */
    val available: Boolean get() = binder()?.isBinderAlive == true

    /** Runs [cmd] as root. Returns true if the helper accepted it (not that it succeeded). */
    fun runNow(cmd: String): Boolean {
        val b = binder() ?: return false
        val line = if (cmd.toByteArray().size <= 240) cmd else return script(cmd)
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInt(2)
            data.writeString(line)
            data.writeString("0")
            b.transact(0, data, reply, 0)
        } catch (t: Throwable) {
            Log.w(TAG, "transact failed", t); false
        } finally {
            data.recycle(); reply.recycle()
        }
    }

    /** Longer jobs: written to a file in KOKORO's cache, then run with sh. */
    fun script(body: String): Boolean {
        val f = File(App.instance.cacheDir, "pserver-${body.hashCode().toUInt()}.sh")
        runCatching { f.writeText(body + "\n"); f.setReadable(true, false); App.instance.cacheDir.setExecutable(true, false) }
        return runNow("sh ${f.absolutePath}")
    }

    suspend fun run(cmd: String): Boolean = withContext(Dispatchers.IO) { runNow(cmd) }

    /** settings put system [key] [value], as root. */
    suspend fun putSystem(key: String, value: Any) = run("settings put system $key $value")
    suspend fun putGlobal(key: String, value: Any) = run("settings put global $key $value")
}
