package dev.xacnio.radiocove.service

import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.t
import uniffi.radiocove_mobile.PlaybackStatus

/** The media session's view of [Radio]: lock screen, notification, headsets, Bluetooth, Auto. */
@UnstableApi
class RadioPlayer(looper: Looper) : SimpleBasePlayer(looper) {

    fun refresh() = invalidateState()

    override fun getState(): State {
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE,
            )
            .build()
        val station = Radio.current
        val builder = State.Builder().setAvailableCommands(commands)
        if (station == null) {
            return builder.setPlaybackState(Player.STATE_IDLE).build()
        }
        val playing = Radio.isPlaying()
        val playbackState = when (Radio.status) {
            PlaybackStatus.CONNECTING, PlaybackStatus.RECONNECTING -> Player.STATE_BUFFERING
            else -> Player.STATE_READY
        }
        val song = Radio.shazam?.takeIf { Radio.track == "${it.artist} - ${it.title}" } ?: Radio.itunes
        val artwork = song?.cover?.takeIf { it.isNotEmpty() } ?: station.favicon.takeIf { it.isNotEmpty() }
        val title = when {
            song != null -> song.title
            !Radio.track.isNullOrBlank() -> Radio.track
            else -> station.name
        }
        val subtitle = when {
            song != null -> "${song.artist} · ${station.name}"
            !Radio.track.isNullOrBlank() -> station.name
            else -> Radio.error ?: t("playing.nowPlaying", "Now Playing")
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(subtitle)
            .setStation(station.name)
            .setDisplayTitle(title)
            .setArtworkUri(artwork?.let { Uri.parse(it) })
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .build()
        val item = MediaItemData.Builder(station.id)
            .setMediaItem(MediaItem.Builder().setMediaId(station.id).setUri(station.url).setMediaMetadata(metadata).build())
            .setMediaMetadata(metadata)
            .setIsDynamic(true)
            .setIsSeekable(false)
            .setLiveConfiguration(MediaItem.LiveConfiguration.UNSET)
            .build()
        return builder
            .setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(playbackState)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            if (!Radio.isPlaying()) Radio.current?.let { Radio.play(it) }
        } else {
            Radio.pause()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        Radio.stopPlayback()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> Radio.nextWrapping()
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> Radio.previousWrapping()
        }
        return Futures.immediateVoidFuture()
    }
}
