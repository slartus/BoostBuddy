package ru.slartus.boostbuddy.ui.widgets

import androidx.compose.runtime.Composable
import ru.slartus.boostbuddy.components.video.VideoState
import ru.slartus.boostbuddy.data.repositories.models.PlayerUrl
import ru.slartus.boostbuddy.data.repositories.models.VideoScaleMode

/**
 * @param latestSource reads the current player URL and retry token from snapshot state.
 * Unlike [playerUrl]/[retryToken], it is observed without recomposition, so a reload
 * (e.g. recovery of an expired CDN URL) is applied during background playback too.
 */
@Composable
expect fun VideoPlayer(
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
    isLive: Boolean,
    liveStartedAtSeconds: Long?,
    retryToken: Int,
    latestSource: () -> Pair<PlayerUrl, Int>,
    onVideoStateChange: (VideoState) -> Unit,
    onContentPositionChange: (Long) -> Unit,
    onStopClick: () -> Unit,
    onSettingsClick: (() -> Unit)?
)