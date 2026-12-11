package com.alex.touchpad.update

import android.content.Context
import com.alex.touchpad.BuildConfig
import com.alex.touchpad.backend.ShizukuShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val notes: String,
    val downloadUrl: String,
    /** CI artifacts arrive as a zip with the APK inside. */
    val zipped: Boolean,
) {
    val isNewer: Boolean get() = versionCode > BuildConfig.VERSION_CODE
}

object AppUpdater {
    private const val API = "https://api.github.com/repos/lwprfs/adb-touchpad"
    private const val CI_WORKFLOW = "build-release.yml"
    private val VERSION = Regex("""(\d+\.\d+\.\d+-[a-z]+\+(\d{8}))""")

    /** Latest build on [channel]; throws IOException with a readable message. */
    suspend fun check(channel: UpdateChannel): UpdateInfo = withContext(Dispatchers.IO) {
        when (channel) {
            UpdateChannel.STABLE -> latestRelease()
            UpdateChannel.CI -> latestCiBuild()
        }
    }

    private fun latestRelease(): UpdateInfo {
        val release = getJson("$API/releases/latest")
        val version = VERSION.find(release.getString("tag_name"))
            ?: throw IOException("The latest release has no comparable version")
        val assets = release.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.getString("name").endsWith(".apk")) {
                return UpdateInfo(
                    version.groupValues[1],
                    version.groupValues[2].toInt(),
                    release.optString("body"),
                    asset.getString("url"),
                    zipped = false,
                )
            }
        }
        throw IOException("The latest release has no APK")
    }

    private fun latestCiBuild(): UpdateInfo {
        if (BuildConfig.GH_TOKEN.isBlank()) throw IOException("CI channel needs a build made with GH_TOKEN")
        val runs = getJson("$API/actions/workflows/$CI_WORKFLOW/runs?status=success&per_page=1")
            .getJSONArray("workflow_runs")
        if (runs.length() == 0) throw IOException("No successful CI build yet")
        val run = runs.getJSONObject(0)
        val artifacts = getJson(run.getString("artifacts_url")).getJSONArray("artifacts")
        for (i in 0 until artifacts.length()) {
            val artifact = artifacts.getJSONObject(i)
            val version = VERSION.find(artifact.getString("name")) ?: continue
            if (artifact.optBoolean("expired")) continue
            return UpdateInfo(
                version.groupValues[1],
                version.groupValues[2].toInt(),
                run.optJSONObject("head_commit")?.optString("message").orEmpty(),
                artifact.getString("archive_download_url"),
                zipped = true,
            )
        }
        throw IOException("The latest CI run has no usable APK")
    }

    /** Follows redirects by hand so the token is only ever sent to api.github.com. */
    private fun open(url: String, accept: String): HttpURLConnection {
        var current = URL(url)
        repeat(5) {
            val connection = current.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "Touchpad-Updater")
            connection.setRequestProperty("Accept", accept)
            if (current.host == "api.github.com" && BuildConfig.GH_TOKEN.isNotBlank()) {
                connection.setRequestProperty("Authorization", "Bearer ${BuildConfig.GH_TOKEN}")
            }
            val code = connection.responseCode
            if (code in 200..299) return connection
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            if (code !in 300..399 || location == null) {
                throw IOException(
                    when (code) {
                        401 -> "GitHub rejected the token (401)"
                        403, 429 -> "GitHub refused or rate-limited the request ($code)"
                        404 -> "Nothing found on GitHub (404): no release yet, or no access"
                        else -> "GitHub error $code"
                    },
                )
            }
            current = URL(current, location)
        }
        throw IOException("Too many redirects")
    }

    private fun getJson(url: String): JSONObject =
        open(url, "application/vnd.github+json").inputStream.bufferedReader().use { JSONObject(it.readText()) }

    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply {
                deleteRecursively()
                mkdirs()
            }
            val target = File(dir, "update.apk")
            val raw = File(dir, if (info.zipped) "update.zip" else "update.apk")
            val accept = if (info.zipped) "application/vnd.github+json" else "application/octet-stream"
            val connection = open(info.downloadUrl, accept)
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                raw.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = -1
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            withContext(Dispatchers.Main) { onProgress(percent) }
                        }
                    }
                }
            }
            if (info.zipped) {
                raw.inputStream().use { extractApk(it, target) }
                raw.delete()
            }
            target
        }

    private fun extractApk(source: InputStream, target: File) {
        ZipInputStream(source).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name.endsWith(".apk")) {
                    target.outputStream().use { zip.copyTo(it) }
                    return
                }
            }
        }
        throw IOException("No APK inside the CI artifact")
    }

    /** Streams the APK into `pm install` through Shizuku. Android restarts the app on success. */
    suspend fun installWithShizuku(apk: File) = withContext(Dispatchers.IO) {
        if (!ShizukuShell.isReady()) throw IOException("Shizuku is not running or permission is not granted")
        val process = ShizukuShell.newRemoteProcess("exec 2>&1\npm install -r -S ${apk.length()}")
        process.outputStream.use { output -> apk.inputStream().use { it.copyTo(output) } }
        val result = process.inputStream.bufferedReader().readText().trim()
        if (process.waitFor() != 0 || !result.contains("Success")) {
            throw IOException(result.ifBlank { "Install failed" })
        }
    }
}
