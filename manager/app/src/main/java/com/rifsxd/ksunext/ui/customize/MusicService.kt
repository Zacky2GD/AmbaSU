package com.rifsxd.ksunext.ui.customize

import android.content.Intent
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * AmbaSU7: hosts the media session so music keeps playing in the
 * background with a media notification + lockscreen controls.
 *
 * The ExoPlayers live in [MusicPlayer] (process singleton shared with
 * the UI). This service only wraps the currently active player in a
 * [MediaSession]; when a crossfade swaps the active player, the session
 * is re-pointed at the new one. The forwarding wrapper advertises
 * next/previous commands and routes them into AmbaSU's own queue logic
 * (shuffle, repeat-one, YouTube radio), since each ExoPlayer only ever
 * holds a single media item.
 */
class MusicService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        MusicPlayer.init(this)
        val exo = MusicPlayer.activeExoPlayer() ?: return
        session = MediaSession.Builder(this, AmbaForwardingPlayer(exo)).build()
        addSession(session!!)
        MusicPlayer.onActivePlayerChanged = { newPlayer ->
            session?.setPlayer(AmbaForwardingPlayer(newPlayer))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping AmbaSU away keeps music playing; if nothing is playing,
        // let the service die with the task.
        if (!MusicPlayer.isPlaying) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        MusicPlayer.onActivePlayerChanged = null
        session?.release()
        session = null
        super.onDestroy()
    }
}

/** Routes notification/lockscreen next & previous into AmbaSU's queue. */
class AmbaForwardingPlayer(player: Player) : ForwardingPlayer(player) {

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon()
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .build()

    override fun hasNextMediaItem(): Boolean = MusicPlayer.hasQueue

    override fun hasPreviousMediaItem(): Boolean = MusicPlayer.hasQueue

    override fun seekToNextMediaItem() = MusicPlayer.next()

    override fun seekToPreviousMediaItem() = MusicPlayer.prev()

    override fun seekToNext() = MusicPlayer.next()

    override fun seekToPrevious() = MusicPlayer.prev()
}
