package com.yavqo.helloworld.update

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import com.yavqo.helloworld.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub Releases for a newer build, downloads it and hands it to the
 * system package installer.
 *
 * Android does not allow a sideloaded app to install silently: the user confirms
 * once in the system installer. After the update the system kills the process and
 * [PackageReplacedReceiver] brings the new version back to the foreground.
 */
object UpdateManager {

    private const val RELEASES_API =
        "https://api.github.com/repos/YlsooAI/MessagesAndroid/releases/latest"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    private const val CHECK_INTERVAL_MS = 60 * 60 * 1000L
    private const val PREFS = "updates"
    private const val KEY_LAST_CHECK = "last_check"

    enum class Status { Idle, Available, Downloading, Installing, Failed }

    data class State(
        val status: Status = Status.Idle,
        val version: String? = null,
        val downloadUrl: String? = null,
        val progress: Int = 0,
    ) {
        val isBusy: Boolean
            get() = status == Status.Downloading || status == Status.Installing
    }

    private data class Release(val version: String, val apkUrl: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    private var appContext: Context? = null
    private var waitingForInstallPermission = false

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Looks for a newer release, at most once an hour. Silent on any failure. */
    fun checkForUpdate() {
        val context = appContext ?: return
        if (_state.value.isBusy) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sinceLastCheck = System.currentTimeMillis() - prefs.getLong(KEY_LAST_CHECK, 0L)
        if (sinceLastCheck < CHECK_INTERVAL_MS) return

        scope.launch {
            val release = withContext(Dispatchers.IO) { fetchLatestRelease() } ?: return@launch
            prefs.edit { putLong(KEY_LAST_CHECK, System.currentTimeMillis()) }
            if (isNewerVersion(release.version, BuildConfig.VERSION_NAME)) {
                _state.value = State(
                    status = Status.Available,
                    version = release.version,
                    downloadUrl = release.apkUrl,
                )
            }
        }
    }

    /** Downloads the newer release and opens the system installer. */
    fun update() {
        val context = appContext ?: return
        val current = _state.value
        if (current.isBusy || current.downloadUrl == null || current.version == null) return

        if (!canInstallPackages(context)) {
            waitingForInstallPermission = true
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    "package:${context.packageName}".toUri(),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }

        downloadAndInstall(context, current.version, current.downloadUrl)
    }

    /** Called when the app returns to the foreground. */
    fun onForeground() {
        val context = appContext ?: return

        if (waitingForInstallPermission && canInstallPackages(context)) {
            waitingForInstallPermission = false
            val current = _state.value
            if (current.downloadUrl != null && current.version != null) {
                downloadAndInstall(context, current.version, current.downloadUrl)
                return
            }
        }

        // The user backed out of the installer, so offer the update again.
        if (_state.value.status == Status.Installing) {
            _state.value = _state.value.copy(status = Status.Available, progress = 0)
        }
    }

    private fun downloadAndInstall(context: Context, version: String, url: String) {
        _state.value = _state.value.copy(
            status = Status.Downloading,
            progress = 0,
        )
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) { download(context, version, url) }
                _state.value = _state.value.copy(status = Status.Installing, progress = 100)
                install(context, apk)
            } catch (error: Throwable) {
                _state.value = _state.value.copy(status = Status.Failed)
            }
        }
    }

    private fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }

    private fun download(context: Context, version: String, url: String): File {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        directory.listFiles()?.forEach { it.delete() }
        val apk = File(directory, "MessagesAndroid-$version.apk")

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "YavqoMessages-Android")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Download failed with HTTP ${connection.responseCode}")
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                apk.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        read += count
                        if (total > 0) {
                            val percent = (read * 100 / total).toInt()
                            _state.value = _state.value.copy(progress = percent)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        return apk
    }

    private fun fetchLatestRelease(): Release? {
        val connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "YavqoMessages-Android")
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null

            val version = json.optString("tag_name").trim().removePrefix("v").removePrefix("V")
            val assets = json.optJSONArray("assets") ?: return null
            for (index in 0 until assets.length()) {
                val asset = assets.getJSONObject(index)
                val name = asset.optString("name")
                val url = asset.optString("browser_download_url")
                if (name.endsWith(".apk", ignoreCase = true) && url.isNotEmpty()) {
                    if (version.isEmpty()) return null
                    return Release(version, url)
                }
            }
            null
        } catch (error: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()
}

/** True when [remote] is a higher dotted version than [installed], e.g. 0.0.10 > 0.0.9. */
internal fun isNewerVersion(remote: String, installed: String): Boolean {
    val remoteParts = remote.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    val installedParts = installed.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    for (index in 0 until maxOf(remoteParts.size, installedParts.size)) {
        val newer = remoteParts.getOrElse(index) { 0 }
        val current = installedParts.getOrElse(index) { 0 }
        if (newer != current) return newer > current
    }
    return false
}
