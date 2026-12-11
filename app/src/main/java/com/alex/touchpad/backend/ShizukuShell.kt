package com.alex.touchpad.backend

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/**
 * Optional replacement for the bundled adb client. When enabled, `adb -s X shell CMD` runs CMD
 * through Shizuku (shell uid), and the adb connection commands are answered locally.
 */
object ShizukuShell {
    private const val PREFS = "privilege_mode"
    private const val KEY_ENABLED = "use_shizuku"
    private const val FAKE_SERIAL = "127.0.0.1:5555"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    const val PACKAGE = "moe.shizuku.privileged.api"

    fun isInstalled(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess

    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun isReady(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Starts [builder] normally in adb mode, or routes its adb command through Shizuku. */
    fun start(context: Context, builder: ProcessBuilder): Process {
        val args = builder.command()
        // "adb keygen" and other local helpers always run as-is.
        if (!isEnabled(context) || args.getOrNull(1) == "keygen") return builder.start()
        if (!isReady()) return local("echo 'Shizuku is not running or permission not granted'; exit 1")

        val shellIndex = args.indexOf("shell")
        if (shellIndex >= 0) {
            return newRemoteProcess("exec 2>&1\n" + args.drop(shellIndex + 1).joinToString(" "))
        }
        return when {
            "get-state" in args -> local("echo device")
            "devices" in args -> local("echo 'List of devices attached'; echo '$FAKE_SERIAL device'")
            else -> local("echo ok") // connect / pair are not needed with Shizuku
        }
    }

    private fun local(script: String): Process = ProcessBuilder("/system/bin/sh", "-c", script).start()

    fun newRemoteProcess(script: String): Process {
        // Shizuku.newProcess is private in API 13; reflection is the usual way to reach it.
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java,
        )
        method.isAccessible = true
        val remote = method.invoke(null, arrayOf("sh", "-c", script), null, null)
        return RemoteProcess(remote as rikka.shizuku.ShizukuRemoteProcess)
    }

    /** Makes timed waits and liveness checks use the remote process's own binder calls. */
    private class RemoteProcess(private val remote: rikka.shizuku.ShizukuRemoteProcess) : Process() {
        override fun getOutputStream(): OutputStream = remote.outputStream
        override fun getInputStream(): InputStream = remote.inputStream
        override fun getErrorStream(): InputStream = remote.errorStream
        override fun waitFor(): Int = remote.waitFor()
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = remote.waitForTimeout(timeout, unit)
        override fun exitValue(): Int = remote.exitValue()
        override fun isAlive(): Boolean = runCatching { remote.alive() }.getOrDefault(false)
        override fun destroy() {
            runCatching { remote.destroy() }
        }
        override fun destroyForcibly(): Process {
            destroy()
            return this
        }
    }
}
