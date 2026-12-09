package com.misatv.compose.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Single Media3 player shared by the Compose page and the background session. */
object PlayerHub {
    @Volatile
    private var instance: ExoPlayer? = null

    fun get(context: Context): ExoPlayer = instance ?: synchronized(this) {
        instance ?: run {
            val dataSource = DefaultDataSource.Factory(context.applicationContext)
            val sourceFactory = DefaultMediaSourceFactory(context.applicationContext)
                .setDataSourceFactory(dataSource)
            ExoPlayer.Builder(context.applicationContext)
                .setMediaSourceFactory(sourceFactory)
                .setHandleAudioBecomingNoisy(true)
                .build()
                .also { instance = it }
        }
    }

    fun play(context: Context, url: String, title: String, subtitle: String = "") {
        if (url.isBlank()) return
        val player = get(context)
        val item = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(subtitle)
                    .setArtworkUri(null)
                    .build()
            )
            .build()
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = true
    }

    fun release() {
        instance?.release()
        instance = null
    }
}

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = PlayerHub.get(this) as Player
        session = MediaSession.Builder(this, player)
            .setId("misatv_compose_playback")
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}
