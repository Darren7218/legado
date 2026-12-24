package io.legado.app.help

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream

/**
 * Lightweight Media3 [SimpleBasePlayer] adapter that bridges custom audio, TTS,
 * and floating video services to [MediaSession] and system media controls.
 */
@OptIn(UnstableApi::class)
class RemoteControlPlayer(
    private val mediaId: String,
    private val onPlay: () -> Unit,
    private val onPause: () -> Unit,
    private val onStop: () -> Unit,
    private val onSkipToNext: () -> Unit,
    private val onSkipToPrevious: () -> Unit,
    private val onSeekTo: ((Long) -> Unit)? = null,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    @Volatile
    private var playbackStateValue: MediaPlaybackState = MediaPlaybackState.STOPPED

    @Volatile
    private var currentPositionMs: Long = 0L

    @Volatile
    private var currentBufferedPositionMs: Long = 0L

    @Volatile
    private var currentDurationMs: Long = C.TIME_UNSET

    @Volatile
    private var currentTitle: CharSequence? = null

    @Volatile
    private var currentArtist: CharSequence? = null

    @Volatile
    private var currentAlbum: CharSequence? = null

    @Volatile
    private var cachedArtworkBitmap: Bitmap? = null

    @Volatile
    private var cachedArtworkBytes: ByteArray? = null

    fun updatePlaybackState(
        state: MediaPlaybackState,
        positionMs: Long,
        bufferedPositionMs: Long = positionMs,
        durationMs: Long = currentDurationMs,
    ) {
        playbackStateValue = state
        currentPositionMs = positionMs.coerceAtLeast(0L)
        currentBufferedPositionMs = bufferedPositionMs.coerceAtLeast(currentPositionMs)
        currentDurationMs = if (durationMs > 0L) durationMs else C.TIME_UNSET
        runOnMain { invalidateState() }
    }

    fun updateMetadata(
        title: CharSequence?,
        artist: CharSequence?,
        album: CharSequence?,
        artwork: Bitmap?,
        durationMs: Long = currentDurationMs,
    ) {
        currentTitle = title
        currentArtist = artist
        currentAlbum = album
        if (durationMs > 0L) {
            currentDurationMs = durationMs
        }
        if (artwork !== cachedArtworkBitmap) {
            cachedArtworkBitmap = artwork
            cachedArtworkBytes = null
            if (artwork != null && !artwork.isRecycled) {
                io.legado.app.help.coroutine.Coroutine.async {
                    if (artwork.isRecycled) null else runCatching {
                        ByteArrayOutputStream().use { out ->
                            artwork.compress(Bitmap.CompressFormat.JPEG, 85, out)
                            out.toByteArray()
                        }
                    }.getOrNull()
                }.onSuccess { bytes ->
                    if (cachedArtworkBitmap === artwork) {
                        cachedArtworkBytes = bytes
                        runOnMain { invalidateState() }
                    }
                }
            }
        }
        runOnMain { invalidateState() }
    }

    private fun runOnMain(block: () -> Unit) {
        val looper = Looper.getMainLooper()
        if (Looper.myLooper() == looper) {
            block()
        } else {
            android.os.Handler(looper).post(block)
        }
    }

    override fun getState(): State {
        val state = playbackStateValue
        val playerState = when (state) {
            MediaPlaybackState.STOPPED -> Player.STATE_IDLE
            MediaPlaybackState.BUFFERING -> Player.STATE_BUFFERING
            MediaPlaybackState.PAUSED, MediaPlaybackState.PLAYING -> Player.STATE_READY
        }
        val commandsBuilder = Player.Commands.Builder()
            .add(Player.COMMAND_PLAY_PAUSE)
            .add(Player.COMMAND_STOP)
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
            .add(Player.COMMAND_GET_METADATA)
            .add(Player.COMMAND_GET_TIMELINE)
        if (onSeekTo != null) {
            commandsBuilder.add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(currentTitle)
            .setArtist(currentArtist)
            .setAlbumTitle(currentAlbum)
        cachedArtworkBytes?.let { bytes ->
            metadataBuilder.setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }
        val mediaMetadata = metadataBuilder.build()
        val durationUs = if (currentDurationMs > 0L) currentDurationMs * 1000L else C.TIME_UNSET
        val mediaItem = MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(mediaMetadata)
            .build()
        val itemData = MediaItemData.Builder(mediaId)
            .setMediaItem(mediaItem)
            .setMediaMetadata(mediaMetadata)
            .setDurationUs(durationUs)
            .setIsSeekable(onSeekTo != null)
            .build()

        return State.Builder()
            .setAvailableCommands(commandsBuilder.build())
            .setPlayWhenReady(
                state == MediaPlaybackState.PLAYING || state == MediaPlaybackState.BUFFERING,
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST,
            )
            .setPlaybackState(playerState)
            .setPlaylist(listOf(itemData))
            .setCurrentMediaItemIndex(0)
            .setPlaylistMetadata(mediaMetadata)
            .setContentPositionMs { currentPositionMs }
            .setContentBufferedPositionMs { currentBufferedPositionMs }
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            onPlay()
        } else {
            onPause()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        onStop()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: @Player.Command Int,
    ): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            -> onSkipToNext()

            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            -> onSkipToPrevious()

            else -> {
                val safePos = positionMs.coerceAtLeast(0L)
                currentPositionMs = safePos
                onSeekTo?.invoke(safePos)
            }
        }
        return Futures.immediateVoidFuture()
    }

    companion object {
        fun buildMediaSession(
            context: Context,
            id: String,
            player: RemoteControlPlayer,
            customActions: Map<String, () -> Unit> = emptyMap(),
            onMediaButtonEvent: ((Intent) -> Boolean)? = null,
        ): MediaSession {
            return MediaSession.Builder(context, player)
                .setId(id)
                .setCallback(object : MediaSession.Callback {
                    override fun onConnect(
                        session: MediaSession,
                        controller: MediaSession.ControllerInfo,
                    ): MediaSession.ConnectionResult {
                        val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                            .buildUpon()
                            .apply {
                                customActions.keys.forEach { action ->
                                    add(SessionCommand(action, Bundle.EMPTY))
                                }
                            }
                            .build()
                        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                            .setAvailableSessionCommands(sessionCommands)
                            .build()
                    }

                    override fun onCustomCommand(
                        session: MediaSession,
                        controller: MediaSession.ControllerInfo,
                        customCommand: SessionCommand,
                        args: Bundle,
                    ): ListenableFuture<SessionResult> {
                        val handler = customActions[customCommand.customAction]
                        return if (handler != null) {
                            handler()
                            Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                        } else {
                            Futures.immediateFuture(
                                SessionResult(androidx.media3.session.SessionError.ERROR_NOT_SUPPORTED)
                            )
                        }
                    }

                    override fun onMediaButtonEvent(
                        session: MediaSession,
                        controllerInfo: MediaSession.ControllerInfo,
                        intent: Intent,
                    ): Boolean {
                        return onMediaButtonEvent?.invoke(intent)
                            ?: super.onMediaButtonEvent(session, controllerInfo, intent)
                    }
                })
                .build()
        }
    }
}
