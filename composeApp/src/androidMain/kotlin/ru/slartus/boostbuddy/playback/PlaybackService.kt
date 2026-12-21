package ru.slartus.boostbuddy.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Builds the video player; used by [PlaybackService] when background playback is
 * enabled and directly by the video screen otherwise.
 */
@OptIn(UnstableApi::class)
internal fun buildVideoPlayer(context: Context): ExoPlayer =
    ExoPlayer.Builder(context)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(DefaultDataSource.Factory(context, loggingHttpFactory()))
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()
        .apply { addAnalyticsListener(LoadDiagnosticsListener) }

/**
 * Owns the video player when background playback is enabled, so playback survives
 * the app going to background (screen off, switching apps) and exposes it to the
 * system media notification.
 *
 * The video screen connects through a MediaController and calls [stop] when it
 * is closed; swiping the app away from recents stops playback as well.
 */
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = buildVideoPlayer(this)

        val builder = MediaSession.Builder(this, LiveSeekRestrictingPlayer(player))
        launchIntent()?.let { launchIntent ->
            builder.setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        mediaSession = builder.build()
    }

    /** The TV build is opened from the leanback launcher, i.e. TvAppActivity. */
    private fun launchIntent(): Intent? {
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return (if (isTv) packageManager.getLeanbackLaunchIntentForPackage(packageName) else null)
            ?: packageManager.getLaunchIntentForPackage(packageName)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        mediaSession?.player?.let { player ->
            player.stop()
            player.clearMediaItems()
        }
        stopSelf()
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        /**
         * Leaves the started state; the service is destroyed once the last
         * controller disconnects.
         */
        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }
}

/**
 * The app UI does not support seeking in live streams (no DVR), so do not let the
 * media notification or other controllers seek a live stream either: on older
 * Android versions the notification "previous" button would rewind it to the start
 * of the available window. The app itself starts live streams at the default
 * position via setMediaItem, which is not affected.
 */
@OptIn(UnstableApi::class)
private class LiveSeekRestrictingPlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
    override fun getState(): State {
        val state = super.getState()
        if (!player.isCurrentMediaItemLive) return state
        return state.buildUpon()
            .setAvailableCommands(
                state.availableCommands.buildUpon().removeAll(*LIVE_RESTRICTED_COMMANDS).build()
            )
            .build()
    }

    private companion object {
        val LIVE_RESTRICTED_COMMANDS = intArrayOf(
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
        )
    }
}
