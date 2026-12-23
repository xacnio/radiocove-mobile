package dev.xacnio.radiocove.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Plays the engine's PCM (stereo at the native rate); [stalledMs] feeds [Radio]'s watchdog. */
class AudioOutput(context: Context) {
    private companion object {
        const val TAG = "RadiocoveAudio"
    }

    /** Each thread runs while its own flag is set, so a restart never overlaps an old thread. */
    private class Run { @Volatile var running = true }

    /** The device's native output rate; the engine resamples to it. */
    val nativeRate: Int = context.getSystemService(AudioManager::class.java)
        ?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
        ?.takeIf { it in 8000..192000 } ?: 48000

    @Volatile private var duck = 1f
    @Volatile private var startedAt = 0L
    @Volatile private var lastWriteAt = 0L

    /** Why the output failed last (null while it works); shown and logged by the watchdog. */
    @Volatile var lastFailure: String? = null
        private set

    private var run: Run? = null
    private var thread: Thread? = null

    init {
        uniffi.radiocove_mobile.playerSetOutputRate(nativeRate.toUInt())
        Log.i(TAG, "Native output rate $nativeRate Hz")
    }

    @Synchronized
    fun start() {
        startedAt = SystemClock.elapsedRealtime()
        lastWriteAt = 0L
        lastFailure = null
        if (run != null) return
        val token = Run()
        run = token
        thread = Thread({ loop(token) }, "radiocove-audio").also { it.start() }
    }

    @Synchronized
    fun stop() {
        run?.running = false
        run = null
        thread?.interrupt()
        thread = null
    }

    /** How long since audio last reached the speaker (or since start), in ms. */
    fun stalledMs(): Long {
        val since = maxOf(lastWriteAt, startedAt)
        return if (since == 0L) 0L else SystemClock.elapsedRealtime() - since
    }

    /** 1 normal, lower while another app speaks briefly. */
    fun setDuck(level: Float) {
        duck = level
    }

    private fun fail(message: String, error: Throwable? = null) {
        if (lastFailure != message) Log.e(TAG, message, error)
        lastFailure = message
    }

    private fun loop(token: Run) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var track: AudioTrack? = null
        var pcm16 = false
        var shorts = ShortArray(0)
        var rate = 0
        var channels = 0
        var appliedDuck = -1f
        var buffer = ByteBuffer.allocateDirect(64 * 1024).order(ByteOrder.LITTLE_ENDIAN)
        try {
            while (token.running) {
                val chunk = uniffi.radiocove_mobile.playerPull(2048u, 100u) ?: continue
                if (chunk.flush) track?.let { runCatching { it.pause(); it.flush(); it.play() } }
                if (chunk.data.isEmpty()) continue
                val chunkRate = chunk.sampleRate.toInt()
                val chunkChannels = chunk.channels.toInt()
                if (track == null || chunkRate != rate || chunkChannels != channels) {
                    track?.release()
                    // Float first; 16-bit for devices that refuse float.
                    track = build(chunkRate, chunkChannels, AudioFormat.ENCODING_PCM_FLOAT)
                    pcm16 = false
                    if (track == null) {
                        track = build(chunkRate, chunkChannels, AudioFormat.ENCODING_PCM_16BIT)
                        pcm16 = true
                    }
                    rate = chunkRate
                    channels = chunkChannels
                    appliedDuck = -1f
                    if (track == null) {
                        fail("No audio output for $chunkRate Hz × $chunkChannels")
                        Thread.sleep(1000)
                        continue
                    }
                    Log.i(TAG, "AudioTrack $chunkRate Hz × $chunkChannels ${if (pcm16) "16-bit" else "float"}")
                    runCatching { track.play() }.onFailure { fail("Audio output did not start", it) }
                }
                val out = track ?: continue
                if (appliedDuck != duck) {
                    out.setVolume(duck)
                    appliedDuck = duck
                }
                if (buffer.capacity() < chunk.data.size) {
                    buffer = ByteBuffer.allocateDirect(chunk.data.size).order(ByteOrder.LITTLE_ENDIAN)
                }
                buffer.clear()
                if (pcm16) {
                    // f32 LE -> s16 LE.
                    val floats = ByteBuffer.wrap(chunk.data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                    val count = floats.remaining()
                    if (shorts.size < count) shorts = ShortArray(count)
                    for (i in 0 until count) {
                        shorts[i] = (floats.get(i).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    }
                    buffer.asShortBuffer().put(shorts, 0, count)
                    buffer.limit(count * 2)
                } else {
                    buffer.put(chunk.data)
                    buffer.flip()
                }
                while (buffer.hasRemaining() && token.running) {
                    val written = out.write(buffer, buffer.remaining(), AudioTrack.WRITE_BLOCKING)
                    if (written < 0) {
                        fail("Audio output write failed ($written)")
                        // A dead track (e.g. the output device went away) is rebuilt next chunk.
                        out.release()
                        track = null
                        break
                    }
                    if (written > 0) {
                        lastWriteAt = SystemClock.elapsedRealtime()
                        lastFailure = null
                    }
                }
            }
        } catch (_: InterruptedException) {
        } finally {
            track?.let {
                runCatching { it.pause(); it.flush() }
                it.release()
            }
        }
    }

    private fun build(rate: Int, channels: Int, encoding: Int): AudioTrack? {
        val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val format = AudioFormat.Builder()
            .setEncoding(encoding)
            .setSampleRate(rate)
            .setChannelMask(mask)
            .build()
        val bytes = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val frame = (if (channels == 1) 1 else 2) * bytes
        val minimum = AudioTrack.getMinBufferSize(rate, mask, encoding)
        // About 250 ms, a whole number of frames (some devices refuse anything else).
        val size = (maxOf(minimum, rate * frame / 4) + frame - 1) / frame * frame
        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(format)
                .setBufferSizeInBytes(size)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .also {
                    if (it.state != AudioTrack.STATE_INITIALIZED) {
                        it.release()
                        error("AudioTrack not initialized")
                    }
                }
        }.onFailure { Log.w(TAG, "AudioTrack $rate Hz × $channels encoding $encoding failed", it) }.getOrNull()
    }
}
