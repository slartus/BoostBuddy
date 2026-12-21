package ru.slartus.boostbuddy.ui.widgets

import android.content.ComponentName
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import ru.slartus.boostbuddy.components.video.VideoState
import ru.slartus.boostbuddy.data.repositories.models.PlayerUrl
import ru.slartus.boostbuddy.data.repositories.models.VideoQuality
import ru.slartus.boostbuddy.data.repositories.models.VideoScaleMode
import ru.slartus.boostbuddy.playback.PlaybackService
import ru.slartus.boostbuddy.playback.buildVideoPlayer
import ru.slartus.boostbuddy.ui.common.LocalPlatformConfiguration

private const val SEEK_UPDATE_INTERVAL_MS = 1000L

private class ReloadKeyHolder(var playerUrl: PlayerUrl, var retryToken: Int)

private class MediaInfo(
    val mediaId: String,
    val title: String,
    val artist: String?,
    val artworkUrl: String?,
)

@Composable
actual fun VideoPlayer(
    vid: String,
    playerUrl: PlayerUrl,
    title: String,
    postTitle: String,
    mediaTitle: String,
    mediaArtist: String?,
    artworkUrl: String?,
    position: Long,
    playbackSpeed: Float,
    scaleMode: VideoScaleMode,
    backgroundPlayback: Boolean,
    isLive: Boolean,
    liveStartedAtSeconds: Long?,
    retryToken: Int,
    latestSource: () -> Pair<PlayerUrl, Int>,
    onVideoStateChange: (VideoState) -> Unit,
    onContentPositionChange: (Long) -> Unit,
    onStopClick: () -> Unit,
    onSettingsClick: (() -> Unit)?
) {
    // The setting is fixed for the lifetime of the video screen in practice; if it ever
    // changes, start over with the other kind of player.
    val player = key(backgroundPlayback) {
        if (backgroundPlayback) rememberMediaController() else rememberLocalPlayer()
    }
    if (player == null) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val mediaInfo = MediaInfo(
        mediaId = vid,
        title = mediaTitle.ifBlank { title },
        artist = mediaArtist,
        artworkUrl = artworkUrl,
    )
    VideoPlayerContent(
        player = player,
        mediaInfo = mediaInfo,
        playerUrl = playerUrl,
        title = title,
        postTitle = postTitle,
        position = position,
        playbackSpeed = playbackSpeed,
        scaleMode = scaleMode,
        backgroundPlayback = backgroundPlayback,
        isLive = isLive,
        liveStartedAtSeconds = liveStartedAtSeconds,
        retryToken = retryToken,
        latestSource = latestSource,
        onVideoStateChange = onVideoStateChange,
        onContentPositionChange = onContentPositionChange,
        onStopClick = onStopClick,
        onSettingsClick = onSettingsClick,
    )
}

@Composable
private fun VideoPlayerContent(
    player: Player,
    mediaInfo: MediaInfo,
    playerUrl: PlayerUrl,
    title: String,
    postTitle: String,
    position: Long,
    playbackSpeed: Float,
    scaleMode: VideoScaleMode,
    backgroundPlayback: Boolean,
    isLive: Boolean,
    liveStartedAtSeconds: Long?,
    retryToken: Int,
    latestSource: () -> Pair<PlayerUrl, Int>,
    onVideoStateChange: (VideoState) -> Unit,
    onContentPositionChange: (Long) -> Unit,
    onStopClick: () -> Unit,
    onSettingsClick: (() -> Unit)?
) {
    var playingPosition by remember { mutableLongStateOf(0L) }

    var isEnded by remember { mutableStateOf(false) }

    val currentOnVideoStateChange by rememberUpdatedState(onVideoStateChange)
    val currentOnContentPositionChange by rememberUpdatedState(onContentPositionChange)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                playingPosition = player.contentPosition
                currentOnContentPositionChange(player.contentPosition)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val state = when (playbackState) {
                    Player.STATE_IDLE -> VideoState.Idle
                    Player.STATE_BUFFERING -> VideoState.Buffering
                    Player.STATE_READY -> VideoState.Ready
                    Player.STATE_ENDED -> VideoState.Ended
                    else -> return
                }
                currentOnVideoStateChange(state)
                isEnded = state == VideoState.Ended
            }

            override fun onPlayerError(error: PlaybackException) {
                currentOnVideoStateChange(VideoState.Error)
                isEnded = false
            }
        }
        player.addListener(listener)
        player.apply {
            // The start position goes together with the item: a controller ignores a
            // seek until the session reports the new item's commands.
            setMediaItem(
                buildMediaItem(mediaInfo, playerUrl),
                if (isLive && position <= 0L) C.TIME_UNSET else position
            )
            playWhenReady = true
            prepare()
        }
        onDispose {
            player.removeListener(listener)
            player.stop()
            player.clearMediaItems()
            player.setVideoTrackEnabled(true)
        }
    }

    // Player events are not emitted while playback just progresses, so report the
    // position every tick as well: TimeCodeManager debounces what is sent to Boosty.
    // Otherwise a long session in background would not be saved.
    LaunchedEffect(player) {
        while (isActive) {
            playingPosition = player.contentPosition
            if (player.isPlaying) {
                currentOnContentPositionChange(player.contentPosition)
            }
            delay(SEEK_UPDATE_INTERVAL_MS)
        }
    }

    player.observeLifeCycle(
        pauseInBackground = !backgroundPlayback || LocalPlatformConfiguration.current.platform.isTV
    )

    // Reload on a new URL (quality change, expired CDN URL recovery) is driven by
    // snapshotFlow rather than recomposition: recomposition is paused while the
    // activity is stopped, and recovery must also work during background playback.
    val currentLatestSource by rememberUpdatedState(latestSource)
    val currentMediaInfo by rememberUpdatedState(mediaInfo)
    val currentIsLive by rememberUpdatedState(isLive)
    val lastReloadKey = remember(player) { ReloadKeyHolder(playerUrl, retryToken) }
    LaunchedEffect(player) {
        snapshotFlow { currentLatestSource() }.collect { (newPlayerUrl, newRetryToken) ->
            if (newPlayerUrl == lastReloadKey.playerUrl && newRetryToken == lastReloadKey.retryToken) {
                return@collect
            }
            lastReloadKey.playerUrl = newPlayerUrl
            lastReloadKey.retryToken = newRetryToken
            val savedPosition = player.currentPosition
            val wasPlaying = player.playWhenReady
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(
                buildMediaItem(currentMediaInfo, newPlayerUrl),
                if (currentIsLive) C.TIME_UNSET else savedPosition
            )
            player.playWhenReady = wasPlaying
            player.prepare()
        }
    }

    LaunchedEffect(player, playbackSpeed) {
        player.setPlaybackSpeed(playbackSpeed)
    }

    val playbackMode = remember(isLive, liveStartedAtSeconds) {
        if (isLive) PlaybackMode.Live(liveStartedAtSeconds) else PlaybackMode.Vod
    }
    VideoPlayerChrome(
        exoPlayer = player,
        title = title,
        postTitle = postTitle,
        playingPosition = playingPosition,
        isEnded = isEnded,
        playbackMode = playbackMode,
        scaleMode = scaleMode,
        onStopClick = onStopClick,
        onSettingsClick = onSettingsClick,
    )
}

private fun buildMediaItem(mediaInfo: MediaInfo, playerUrl: PlayerUrl): MediaItem =
    MediaItem.Builder()
        .setUri(playerUrl.url)
        .setMediaId(mediaInfo.mediaId)
        .apply {
            when (playerUrl.quality) {
                VideoQuality.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
                VideoQuality.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
                else -> Unit
            }
        }
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(mediaInfo.title)
                .setDisplayTitle(mediaInfo.title)
                .setArtist(mediaInfo.artist?.takeIf { it.isNotBlank() })
                .setArtworkUri(mediaInfo.artworkUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse))
                .build()
        )
        .build()

/**
 * With background playback enabled (phones only) playback continues in background,
 * owned by [PlaybackService]; the video track is disabled while the UI is not visible
 * to save battery and traffic. Otherwise playback pauses with the activity, as before.
 */
@Composable
private fun Player.observeLifeCycle(pauseInBackground: Boolean) {
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(this, lifecycleOwner, pauseInBackground) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> if (pauseInBackground) pause()
                Lifecycle.Event.ON_STOP ->
                    if (pauseInBackground) pause() else setVideoTrackEnabled(false)

                Lifecycle.Event.ON_START -> setVideoTrackEnabled(true)
                else -> Unit
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
}

private fun Player.setVideoTrackEnabled(enabled: Boolean) {
    if (!isCommandAvailable(Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS)) return
    if (trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) == !enabled) return
    trackSelectionParameters = trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled)
        .build()
}

/**
 * Without background playback the screen owns the player, as before: no media
 * session, notification or foreground service.
 */
@Composable
private fun rememberLocalPlayer(): Player {
    val context = LocalContext.current.applicationContext
    val player = remember { buildVideoPlayer(context) }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    return player
}

/** With background playback the player lives in [PlaybackService]. */
@Composable
private fun rememberMediaController(): MediaController? {
    val context = LocalContext.current.applicationContext
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(context) {
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        var disposed = false
        future.addListener(
            {
                if (!disposed && !future.isCancelled) {
                    controller = runCatching { future.get() }.getOrNull()
                }
            },
            ContextCompat.getMainExecutor(context)
        )
        onDispose {
            disposed = true
            controller = null
            MediaController.releaseFuture(future)
            PlaybackService.stop(context)
        }
    }
    return controller
}

internal fun Player.startPlayer() {
    playWhenReady = true
    play()
}

internal fun Player.pausePlayer() {
    playWhenReady = false
    pause()
}
