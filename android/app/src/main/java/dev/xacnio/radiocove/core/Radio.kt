package dev.xacnio.radiocove.core

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.radiocove_mobile.GroupKind
import uniffi.radiocove_mobile.IdentifyListener
import uniffi.radiocove_mobile.IdentifyPhase
import uniffi.radiocove_mobile.IdentifyResult
import uniffi.radiocove_mobile.ListQuery
import uniffi.radiocove_mobile.PlaybackStatus
import uniffi.radiocove_mobile.PlayerListener
import uniffi.radiocove_mobile.Settings
import uniffi.radiocove_mobile.Song
import uniffi.radiocove_mobile.Station
import uniffi.radiocove_mobile.StreamInfo
import java.io.File

enum class View { Library, Favorites, History, Settings }

/** A library filter from the sidebar or a badge: (group, value, title shown in the header). */
data class Filter(val kind: GroupKind, val value: String, val title: String)

/** What the identify card shows. */
sealed interface IdentifyCard {
    data object Busy : IdentifyCard
    data class Found(val shazam: Song?, val itunes: Song?) : IdentifyCard
    data object NotFound : IdentifyCard
    data class ApiError(val message: String) : IdentifyCard
    data object Failed : IdentifyCard
}

/** App state and actions; blocking Rust calls run on [Dispatchers.IO], state changes on main. */
@SuppressLint("StaticFieldLeak")
object Radio {
    lateinit var context: Context
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var output: AudioOutput

    var settings by mutableStateOf(defaultSettings())
        private set
    var library by mutableStateOf<List<Station>>(emptyList())
        private set
    var libraryError by mutableStateOf<String?>(null)
        private set

    // Station list view (the desktop's main view state).
    var view by mutableStateOf(View.Library)
        private set
    var filter by mutableStateOf<Filter?>(null)
        private set
    var search by mutableStateOf("")
        private set
    var visible by mutableStateOf<List<Station>>(emptyList())
        private set

    // Playback.
    var current by mutableStateOf<Station?>(null)
        private set
    var status by mutableStateOf(PlaybackStatus.STOPPED)
        private set
    var info by mutableStateOf<StreamInfo?>(null)
        private set
    /** The stream's title, or "Artist - Title" after a match. */
    var track by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var itunes by mutableStateOf<Song?>(null)
        private set
    var shazam by mutableStateOf<Song?>(null)
        private set
    var previewUrl by mutableStateOf<String?>(null)
        private set
    var previewStatus by mutableStateOf(PlaybackStatus.STOPPED)
        private set

    // Song recognition.
    var identifyBusy by mutableStateOf(false)
        private set
    var identifyPhase by mutableStateOf<IdentifyPhase?>(null)
        private set
    var identifyCard by mutableStateOf<IdentifyCard?>(null)
    private var identifyIsAuto = false
    private var autoNextAt = 0L
    private var lastAutoSong: String? = null

    private var volumeSave: Job? = null
    private var enrichJob: Job? = null
    private var mutedVolume = 0.8f

    fun init(context: Context) {
        if (this::context.isInitialized) return
        this.context = context.applicationContext
        // State written outside a composition (the service, Rust callbacks) still reaches
        // snapshotFlow observers when no screen is open.
        var pending = false
        Snapshot.registerGlobalWriteObserver {
            if (!pending) {
                pending = true
                scope.launch {
                    pending = false
                    Snapshot.sendApplyNotifications()
                }
            }
        }
        val images = File(context.filesDir, "images")
        uniffi.radiocove_mobile.start(context.filesDir.absolutePath, images.absolutePath)
        output = AudioOutput(this.context)
        settings = uniffi.radiocove_mobile.settings()
        Strings.load(settings.language)
        uniffi.radiocove_mobile.playerSetListener(Listener)
        restorePlace()
        reloadLibrary()
        scope.launch { autoIdentifyLoop() }
        scope.launch { audioWatchdog() }
    }

    /** The audio output's last failure, for the diagnostics report. */
    fun audioFailure(): String? = if (this::output.isInitialized) output.lastFailure else null

    /** Playing but silent for a while: retry once, then stop and report why. */
    private suspend fun audioWatchdog() {
        var retried = false
        while (true) {
            delay(1000)
            val playing = previewUrl == null && status == PlaybackStatus.PLAYING
            if (!playing) continue
            val stalled = output.stalledMs()
            if (stalled < 1500) {
                retried = false
                continue
            }
            if (stalled < 6000) continue
            val reason = output.lastFailure ?: "No audio reached the output"
            android.util.Log.e("RadiocoveAudio", "Watchdog: silent while playing ($reason), retried=$retried")
            val station = current ?: continue
            if (!retried) {
                retried = true
                play(station)
            } else {
                retried = false
                stopPlayback()
                Toasts.error(t("mobile.audioFailed", "Audio output could not be started"), reason)
            }
        }
    }

    private fun defaultSettings() = Settings(
        volume = 0.8f, lastUrl = null, sortBy = "manual", sortOrder = "asc", language = null,
        theme = "system", accentColor = "green", mixAccent = false, stationGrid = false,
        hideLocation = false, hideLanguage = false, hideTags = false, skipAds = true,
        autoIdentify = false, autoIdentifyCooldownSuccess = 60u, autoIdentifyCooldownFail = 30u,
        eqEnabled = true, eqGains = List(7) { 0f }, duckOnInterruption = true, autoUpdate = true, keepPlayingOnClose = false,
        lastView = null, lastFilter = null, lastSeenVersion = null,
    )

    // -----------------------------------------------------------------------------------------
    // Settings

    fun updateSettings(change: (Settings) -> Settings) {
        val before = settings
        val next = change(before.copy())
        settings = next
        if (next.language != before.language) Strings.load(next.language)
        if (next.sortBy != before.sortBy || next.sortOrder != before.sortOrder) refreshVisible()
        scope.launch(Dispatchers.IO) {
            runCatching { uniffi.radiocove_mobile.saveSettings(next) }.onFailure {
                withContext(Dispatchers.Main) { Toasts.error(t("app.error", "Error"), it.message.orEmpty()) }
            }
            if (next.skipAds != before.skipAds && status != PlaybackStatus.STOPPED && status != PlaybackStatus.PAUSED) {
                withContext(Dispatchers.Main) { current?.let { play(it) } }
            }
        }
    }

    fun factoryReset() {
        scope.launch {
            stopPlayback()
            val defaults = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.factoryReset() } }
            defaults.onSuccess { settings = it }.onFailure {
                Toasts.error(t("app.error", "Error"), t("app.resetFailed", "Reset failed: ") + it.message)
            }
            Strings.load(settings.language)
            current = null
            info = null
            track = null
            select(View.Library)
            reloadLibrary()
        }
    }

    // -----------------------------------------------------------------------------------------
    // Library and list

    fun reloadLibrary() {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.stations() } }
            result.onSuccess {
                library = it
                libraryError = null
                current = current?.let { cur -> it.firstOrNull { s -> s.id == cur.id } ?: cur }
                    ?: it.firstOrNull { s -> s.url == settings.lastUrl }.takeUnless { restoredCurrent }
                restoredCurrent = true
            }.onFailure { libraryError = it.message }
            refreshVisible()
        }
    }

    fun query(): ListQuery = ListQuery(
        favorites = view == View.Favorites,
        filterKind = filter?.kind,
        filterValue = filter?.value,
        search = search,
        sortBy = settings.sortBy,
        descending = settings.sortOrder == "desc",
    )

    fun refreshVisible() {
        val query = query()
        scope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.visibleStations(query) }.getOrNull() }
            if (list != null && query == query()) visible = list
        }
    }

    fun select(next: View) {
        view = next
        filter = null
        search = ""
        savePlace()
        when (next) {
            View.Library, View.Favorites -> reloadLibrary()
            else -> {}
        }
    }

    fun applyFilter(kind: GroupKind, value: String, title: String) {
        view = View.Library
        search = ""
        filter = Filter(kind, value, title)
        savePlace()
        refreshVisible()
    }

    private var restoredCurrent = false

    private fun restorePlace() {
        if (settings.lastView == "favorites") view = View.Favorites
        val saved = settings.lastFilter
        if (view == View.Library && saved != null && saved.size == 3) {
            val kind = GroupKind.entries.firstOrNull { it.name.equals(saved[0], ignoreCase = true) }
            if (kind != null) filter = Filter(kind, saved[1], saved[2])
        }
    }

    private fun savePlace() {
        if (view != View.Library && view != View.Favorites) return
        val lastView = if (view == View.Favorites) "favorites" else "library"
        val lastFilter = filter?.let { listOf(it.kind.name.lowercase(), it.value, it.title) }
        if (settings.lastView != lastView || settings.lastFilter != lastFilter) {
            updateSettings { it.copy(lastView = lastView, lastFilter = lastFilter) }
        }
    }

    fun setSearchText(text: String) {
        search = text
        refreshVisible()
    }

    fun canReorder() = filter == null && search.isBlank() && settings.sortBy == "manual" &&
        (view == View.Library || view == View.Favorites)

    /** Moves a station within the visible list (drag and drop) and saves the order. */
    fun move(from: Int, to: Int) {
        if (!canReorder() || from == to || from !in visible.indices || to !in visible.indices) return
        val list = visible.toMutableList()
        list.add(to, list.removeAt(from))
        visible = list
        val favorites = view == View.Favorites
        val order = list.map { it.id }
        scope.launch(Dispatchers.IO) {
            runCatching { uniffi.radiocove_mobile.reorderStations(favorites, order) }
            withContext(Dispatchers.Main) { reloadLibrary() }
        }
    }

    fun toggleFavorite(station: Station) {
        val favorite = !station.favorite
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.setFavorite(station.id, favorite) } }
            if (current?.id == station.id) current = current?.copy(favorite = favorite)
            reloadLibrary()
        }
    }

    fun stationSaved(station: Station) {
        if (current?.id == station.id) current = station
        reloadLibrary()
    }

    fun stationDeleted(id: String) {
        if (current?.id == id) {
            stopPlayback()
            current = null
            info = null
            track = null
        }
        reloadLibrary()
    }

    // -----------------------------------------------------------------------------------------
    // Playback

    fun play(station: Station) {
        stopPreview()
        val switching = current?.id != station.id
        current = station
        info = null
        track = null
        error = null
        itunes = null
        if (switching) {
            shazam = null
            // A recognition still running belongs to the old radio: drop it and start over here.
            cancelIdentify()
            autoNextAt = 0
            lastAutoSong = null
        }
        identifyCard = null
        status = PlaybackStatus.CONNECTING
        if (settings.lastUrl != station.url) updateSettings { it.copy(lastUrl = station.url) }
        acquire()
        uniffi.radiocove_mobile.playerPlay(station.url)
        output.start()
    }

    /** Desktop's toggle: play the selection when stopped, otherwise pause or resume. */
    fun toggle() {
        val station = current ?: visible.firstOrNull() ?: return
        when (status) {
            PlaybackStatus.STOPPED, PlaybackStatus.PAUSED -> play(station)
            else -> pause()
        }
    }

    /** A live stream can't wait: pausing stops it, resuming reconnects. */
    fun pause() {
        if (status == PlaybackStatus.STOPPED || status == PlaybackStatus.PAUSED) return
        uniffi.radiocove_mobile.playerStop()
        output.stop()
        status = PlaybackStatus.PAUSED
        release()
        cancelIdentify()
    }

    fun stopPlayback() {
        uniffi.radiocove_mobile.playerStop()
        output.stop()
        status = PlaybackStatus.STOPPED
        release()
        cancelIdentify()
    }

    fun next() = step(1, visible)
    fun previous() = step(-1, visible)

    /** Media buttons wrap around the whole library, as the desktop's media keys do. */
    fun nextWrapping() = stepWrapping(1)
    fun previousWrapping() = stepWrapping(-1)

    private fun step(delta: Int, list: List<Station>) {
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == current?.id }
        if (index < 0) return play(list.first())
        // Past either end wraps around, so "next" on the last radio starts the list over.
        play(list[(index + delta + list.size) % list.size])
    }

    private fun stepWrapping(delta: Int) {
        val list = library
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == current?.id }
        val target = if (index < 0) 0 else (index + delta + list.size) % list.size
        play(list[target])
    }

    fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        settings = settings.copy(volume = v)
        uniffi.radiocove_mobile.playerSetVolume(v)
        volumeSave?.cancel()
        volumeSave = scope.launch {
            delay(250)
            updateSettings { it.copy(volume = v) }
        }
    }

    fun toggleMute() {
        if (settings.volume > 0f) {
            mutedVolume = settings.volume
            setVolume(0f)
        } else {
            setVolume(if (mutedVolume > 0f) mutedVolume else 0.8f)
        }
    }

    fun level(): Float = runCatching { uniffi.radiocove_mobile.playerLevel() }.getOrDefault(0f)

    // Database preview: plays through the same engine, outside the player state.
    fun preview(url: String) {
        if (previewUrl == url) return stopPreview()
        if (status != PlaybackStatus.STOPPED) stopPlayback()
        previewUrl = url
        previewStatus = PlaybackStatus.CONNECTING
        uniffi.radiocove_mobile.playerSetVolume(settings.volume * 0.6f)
        acquire()
        uniffi.radiocove_mobile.playerPlay(url)
        output.start()
    }

    fun stopPreview() {
        if (previewUrl == null) return
        previewUrl = null
        previewStatus = PlaybackStatus.STOPPED
        uniffi.radiocove_mobile.playerStop()
        output.stop()
        uniffi.radiocove_mobile.playerSetVolume(settings.volume)
        release()
    }

    private object Listener : PlayerListener {
        override fun onStatus(status: PlaybackStatus) {
            scope.launch {
                if (previewUrl != null) {
                    previewStatus = status
                    if (status == PlaybackStatus.STOPPED) stopPreview()
                    return@launch
                }
                if (Radio.status == PlaybackStatus.PAUSED || Radio.status == PlaybackStatus.STOPPED) return@launch
                Radio.status = status
                if (status == PlaybackStatus.STOPPED) {
                    output.stop()
                    release()
                }
            }
        }

        override fun onMetadata(info: StreamInfo) {
            scope.launch {
                if (previewUrl != null) return@launch
                val title = info.title
                Radio.info = info
                if (title != null && title != track) {
                    track = title
                    itunes = null
                    enrich(title)
                }
            }
        }

        override fun onError(message: String) {
            scope.launch {
                if (previewUrl != null) {
                    Toasts.error(t("app.error", "Error"), message)
                    return@launch
                }
                error = message
            }
        }
    }

    private fun enrich(title: String) {
        val station = current?.name ?: return
        enrichJob?.cancel()
        enrichJob = scope.launch {
            val song = withContext(Dispatchers.IO) { uniffi.radiocove_mobile.enrich(title, station) }
            if (song != null && track == title) itunes = song
        }
    }

    // -----------------------------------------------------------------------------------------
    // Audio focus, noisy audio, locks

    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocus = false
    private var noisyRegistered = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        scope.launch {
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    output.setDuck(1f)
                    if (resumeOnFocus) {
                        resumeOnFocus = false
                        current?.let { play(it) }
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                    if (settings.duckOnInterruption) output.setDuck(0.25f) else {
                        resumeOnFocus = isPlaying(); pause()
                    }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    resumeOnFocus = isPlaying(); pause()
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    resumeOnFocus = false; pause()
                }
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isPlaying()) {
                pause()
                stopPreview()
                Toasts.info(t("mobile.headphonesUnplugged", "Paused: headphones disconnected"))
            }
        }
    }

    fun isPlaying() = status == PlaybackStatus.PLAYING || status == PlaybackStatus.CONNECTING ||
        status == PlaybackStatus.RECONNECTING

    private fun acquire() {
        val audio = context.getSystemService(AudioManager::class.java)
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            .setOnAudioFocusChangeListener(focusListener)
            .setWillPauseWhenDucked(false)
            .build().also { focusRequest = it }
        audio.requestAudioFocus(request)
        output.setDuck(1f)
        if (!noisyRegistered) {
            ContextCompat.registerReceiver(
                context, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyRegistered = true
        }
        if (wakeLock == null) {
            wakeLock = context.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "radiocove:playback")
                .apply { setReferenceCounted(false) }
        }
        wakeLock?.acquire(6 * 60 * 60 * 1000L)
        if (wifiLock == null) {
            @Suppress("DEPRECATION")
            wifiLock = context.getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "radiocove:stream")
                .apply { setReferenceCounted(false) }
        }
        wifiLock?.acquire()
    }

    private fun release() {
        if (noisyRegistered) {
            runCatching { context.unregisterReceiver(noisyReceiver) }
            noisyRegistered = false
        }
        // Keep focus through a transient pause so we hear when it comes back.
        if (!resumeOnFocus) focusRequest?.let { context.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
    }

    // -----------------------------------------------------------------------------------------
    // Song recognition

    /** Tap on the identify button. */
    fun identifyTap() {
        if (settings.autoIdentify) {
            updateSettings { it.copy(autoIdentify = false) }
            cancelIdentify()
            Toasts.info(t("mobile.autoIdentifyOff", "Auto identify off"))
            return
        }
        if (identifyBusy || status != PlaybackStatus.PLAYING) return
        identify(auto = false)
    }

    fun identifyAgain() {
        if (!identifyBusy && status == PlaybackStatus.PLAYING) identify(auto = false)
    }

    /** Long press: toggles auto mode; turning it on starts at once. */
    fun identifyHold() {
        val on = !settings.autoIdentify
        updateSettings { it.copy(autoIdentify = on) }
        if (on) {
            Toasts.info(t("mobile.autoIdentifyOn", "Auto identify on"))
            autoNextAt = 0
            if (!identifyBusy && status == PlaybackStatus.PLAYING) identify(auto = true)
        } else {
            cancelIdentify()
            Toasts.info(t("mobile.autoIdentifyOff", "Auto identify off"))
        }
    }

    fun cancelIdentify() {
        if (identifyBusy) uniffi.radiocove_mobile.cancelIdentify()
    }

    /** The disc tap: shows what is known about the song. */
    fun showSongCard() {
        if (shazam != null || itunes != null) identifyCard = IdentifyCard.Found(shazam, itunes)
    }

    private fun identify(auto: Boolean) {
        val station = current?.name.orEmpty()
        val stationId = current?.id
        identifyBusy = true
        identifyIsAuto = auto
        identifyPhase = IdentifyPhase.RECORDING
        if (!auto) identifyCard = IdentifyCard.Busy
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                uniffi.radiocove_mobile.identify(station, object : IdentifyListener {
                    override fun onPhase(phase: IdentifyPhase) {
                        scope.launch { identifyPhase = phase }
                    }
                })
            }
            identifyBusy = false
            identifyPhase = null
            if (current?.id != stationId) return@launch // the radio changed while listening
            val showCard = !auto && identifyCard != null
            when (result) {
                is IdentifyResult.Found -> {
                    val song = result.song
                    shazam = song
                    track = "${song.artist} - ${song.title}"
                    autoNextAt = System.currentTimeMillis() + settings.autoIdentifyCooldownSuccess.toLong() * 1000
                    if (showCard) identifyCard = IdentifyCard.Found(song, itunes?.takeIf { it.title != song.title || it.artist != song.artist })
                    val key = "${song.artist}|${song.title}"
                    if (auto && key != lastAutoSong) {
                        Toasts.show(ToastKind.Shazam, song.title, song.artist, song)
                    }
                    lastAutoSong = key
                }
                IdentifyResult.Cancelled -> {
                    if (showCard) identifyCard = null
                }
                else -> {
                    autoNextAt = System.currentTimeMillis() + settings.autoIdentifyCooldownFail.toLong() * 1000
                    if (showCard) identifyCard = when (result) {
                        is IdentifyResult.Failed -> IdentifyCard.ApiError(result.message)
                        IdentifyResult.NoMatch, IdentifyResult.NoAudio -> IdentifyCard.NotFound
                        else -> IdentifyCard.Failed
                    }
                }
            }
        }
    }

    private suspend fun autoIdentifyLoop() {
        while (true) {
            delay(2000)
            if (settings.autoIdentify && !identifyBusy && status == PlaybackStatus.PLAYING &&
                previewUrl == null && System.currentTimeMillis() >= autoNextAt
            ) identify(auto = true)
        }
    }
}
