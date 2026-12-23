package dev.xacnio.radiocove.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import dev.xacnio.radiocove.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class Release(
    val version: String,
    val title: String,
    val date: String,
    val notes: String,
    val page: String,
    val apk: String?,
)

enum class UpdateStatus { Idle, Checking, Latest, Found, Error }

object Updater {
    const val REPOSITORY = "xacnio/radiocove-mobile"
    private const val API = "https://api.github.com/repos/$REPOSITORY/releases"

    var status by mutableStateOf(UpdateStatus.Idle)
    var available by mutableStateOf<Release?>(null)
    var progress by mutableStateOf<Int?>(null)
    var whatsNew by mutableStateOf<List<Release>>(emptyList())
    var dialog by mutableStateOf(false)

    private var download: Job? = null

    fun onLaunch() {
        announceChanges()
        if (!BuildConfig.PLAY && Radio.settings.autoUpdate) check(announce = true)
    }

    fun check(announce: Boolean = false) {
        if (BuildConfig.PLAY || status == UpdateStatus.Checking || progress != null) return
        status = UpdateStatus.Checking
        Radio.scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { latest() } }
            result.onSuccess { release ->
                if (release != null && newer(release.version, BuildConfig.VERSION_NAME)) {
                    available = release
                    status = UpdateStatus.Found
                    if (announce) dialog = true
                } else {
                    status = UpdateStatus.Latest
                }
            }.onFailure {
                status = UpdateStatus.Error
                if (!announce) Toasts.error(t("settings.updateError", "Update error"), it.message.orEmpty())
            }
        }
    }

    fun install(context: Context) {
        val release = available ?: return
        val url = release.apk
        if (url == null) {
            open(context, release.page)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            Toasts.info(t("mobile.allowInstalls", "Allow installs from Radiocove, then try again"))
            context.startActivity(
                Intent(SystemSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        if (download?.isActive == true) return
        progress = 0
        download = Radio.scope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) { fetch(context, url, release.version) }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                context.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure { Toasts.error(t("settings.updateError", "Update error"), it.message.orEmpty()) }
            progress = null
        }
    }

    fun dismissWhatsNew() {
        whatsNew = emptyList()
    }

    private fun announceChanges() {
        val current = BuildConfig.VERSION_NAME
        val seen = Radio.settings.lastSeenVersion
        if (seen == null || !newer(current, seen)) {
            if (seen != current) Radio.updateSettings { it.copy(lastSeenVersion = current) }
            return
        }
        Radio.scope.launch {
            val items = runCatching { withContext(Dispatchers.IO) { releases() } }.getOrNull() ?: return@launch
            whatsNew = items
                .filter { newer(it.version, seen) && !newer(it.version, current) }
                .sortedWith { a, b -> compare(b.version, a.version) }
            Radio.updateSettings { it.copy(lastSeenVersion = current) }
        }
    }

    private fun latest(): Release? = get("$API/latest")?.let { release(JSONObject(it)) }

    private fun releases(): List<Release> {
        val array = JSONArray(get(API) ?: return emptyList())
        return (0 until array.length()).map { array.getJSONObject(it) }
            .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            .map(::release)
    }

    private fun release(json: JSONObject): Release {
        val assets = json.optJSONArray("assets") ?: JSONArray()
        val apks = (0 until assets.length()).map { assets.getJSONObject(it) }
            .filter { it.optString("name").endsWith(".apk") }
        val apk = (android.os.Build.SUPPORTED_ABIS.toList() + "universal")
            .firstNotNullOfOrNull { abi -> apks.firstOrNull { it.optString("name").endsWith("_$abi.apk") } }
            ?.optString("browser_download_url")
        val tag = json.optString("tag_name")
        return Release(
            version = tag.removePrefix("v"),
            title = json.optString("name").ifBlank { tag },
            date = json.optString("published_at").take(10),
            notes = clean(json.optString("body")),
            page = json.optString("html_url"),
            apk = apk,
        )
    }

    private fun get(url: String): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "Radiocove-Android")
        return try {
            when (connection.responseCode) {
                200 -> connection.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> error("HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun fetch(context: Context, url: String, version: String): File {
        val dir = File(context.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "radiocove-$version.apk")
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "Radiocove-Android")
        try {
            if (connection.responseCode != 200) error("HTTP ${connection.responseCode}")
            val total = connection.contentLengthLong
            var done = 0L
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) progress = (done * 100 / total).toInt()
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        return file
    }

    private fun open(context: Context, url: String) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private val commitLink = Regex("""\s*\(\[[0-9a-f]{7,40}]\([^)]*\)\)""")

    /** Keeps the "What's New" list of a CI release body. */
    fun clean(body: String): String {
        val text = body.replace("\r", "").replace(commitLink, "")
        val marker = text.indexOf("What's New")
        if (marker >= 0) {
            val rest = text.substring(text.indexOf('\n', marker).takeIf { it >= 0 } ?: text.length).trimStart()
            val end = listOf(rest.indexOf("\n---"), rest.indexOf("###")).filter { it >= 0 }.minOrNull() ?: rest.length
            val changes = rest.substring(0, end).trim()
            if (changes.isNotEmpty()) return changes
        }
        return text.substringBefore("\n---").trim()
    }

    private fun numbers(version: String): List<Int> =
        version.removePrefix("v").split('.', '-').mapNotNull { it.toIntOrNull() }

    private fun compare(a: String, b: String): Int {
        val x = numbers(a)
        val y = numbers(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val diff = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (diff != 0) return diff
        }
        return 0
    }

    private fun newer(a: String, b: String) = compare(a, b) > 0
}
