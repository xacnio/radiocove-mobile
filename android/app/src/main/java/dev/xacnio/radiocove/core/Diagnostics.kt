package dev.xacnio.radiocove.core

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import androidx.core.content.FileProvider
import dev.xacnio.radiocove.BuildConfig
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Device, audio and app-log report that the user can share; never sent automatically. */
object Diagnostics {
    private const val MAX_LOG_LINES = 4000

    fun report(context: Context): String = buildString {
        val audio = context.getSystemService(AudioManager::class.java)
        appendLine("Radiocove ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})${if (BuildConfig.DEBUG) " debug" else ""}")
        appendLine("Time: ${LocalDateTime.now()}")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ABIs ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("Audio: native rate ${audio?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)}, frames/buffer ${audio?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)}")
        appendLine("Audio devices: ${audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.joinToString { "${it.type}:${it.productName}" }}")
        appendLine("Playback: ${Radio.status}, station ${Radio.current?.url ?: "-"}, failure ${Radio.audioFailure() ?: "-"}")
        appendLine("Settings: skipAds=${Radio.settings.skipAds} eq=${Radio.settings.eqEnabled} volume=${Radio.settings.volume}")
        appendLine()
        appendLine("---- log ----")
        append(ownLog())
    }

    private fun ownLog(): String = runCatching {
        val process = ProcessBuilder(
            "logcat", "-d", "-v", "threadtime", "--pid=${android.os.Process.myPid()}",
        ).redirectErrorStream(true).start()
        val lines = process.inputStream.bufferedReader().readLines()
        process.waitFor()
        lines.takeLast(MAX_LOG_LINES).joinToString("\n")
    }.getOrElse { "(log unavailable: ${it.message})" }

    /** Writes the report and opens the share sheet. Call off the main thread for the write. */
    fun share(context: Context) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val file = File(dir, "radiocove-diagnostics-$stamp.txt")
        file.writeText(report(context))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Radiocove diagnostics (${Build.MANUFACTURER} ${Build.MODEL})")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
