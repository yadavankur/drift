package app.drift

import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    private val back10 = SessionCommand("drift.BACK10", Bundle.EMPTY)
    private val fwd10 = SessionCommand("drift.FWD10", Bundle.EMPTY)

    private val layout: ImmutableList<CommandButton> by lazy {
        ImmutableList.of(
            CommandButton.Builder()
                .setDisplayName("Back 10 seconds")
                .setIconResId(R.drawable.ic_back10)
                .setSessionCommand(back10)
                .build(),
            CommandButton.Builder()
                .setDisplayName("Forward 10 seconds")
                .setIconResId(R.drawable.ic_fwd10)
                .setSessionCommand(fwd10)
                .build(),
        )
    }

    override fun onCreate() {
        super.onCreate()
        PlayStats.init(this)
        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Back within the first 5 s goes to the previous track, later it restarts.
            .setMaxSeekToPreviousPositionMs(4_999)
            .build()
        exo.addListener(PlayTracker(exo))
        val player = LoopAwarePlayer(exo)

        val callback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult {
                val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(back10)
                    .add(fwd10)
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(commands)
                    .setCustomLayout(layout)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                val p = session.player
                when (customCommand.customAction) {
                    back10.customAction -> p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0))
                    fwd10.customAction -> {
                        val d = p.duration
                        val target = p.currentPosition + 10_000
                        p.seekTo(if (d > 0) target.coerceAtMost(d - 500) else target)
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }

        session = MediaSession.Builder(this, player).setCallback(callback).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/** Skipping (next, or back to the previous track) leaves repeat-one and goes to repeat-all. */
class LoopAwarePlayer(player: Player) : ForwardingPlayer(player) {
    private fun exitLoopOne() {
        if (repeatMode == Player.REPEAT_MODE_ONE) repeatMode = Player.REPEAT_MODE_ALL
    }

    override fun seekToNext() {
        exitLoopOne()
        super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        exitLoopOne()
        super.seekToNextMediaItem()
    }

    override fun seekToPrevious() {
        if (hasPreviousMediaItem() && currentPosition <= maxSeekToPreviousPosition) exitLoopOne()
        super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() {
        exitLoopOne()
        super.seekToPreviousMediaItem()
    }
}
