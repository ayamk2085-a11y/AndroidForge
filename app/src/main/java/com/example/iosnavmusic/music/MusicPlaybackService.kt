package com.example.iosnavmusic.music

import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Satu-satunya ExoPlayer di aplikasi. Dibagikan antara ViewModel (kontrol UI)
 * dan MusicPlaybackService (foreground media session), sehingga state musik
 * tidak hilang saat orientasi berubah.
 */
object PlaybackPlayer {
    @Volatile
    private var instance: ExoPlayer? = null

    fun get(context: Context): ExoPlayer =
        instance ?: synchronized(this) {
            instance ?: ExoPlayer.Builder(context.applicationContext)
                .setAudioAttributes(AudioAttributes.DEFAULT, true)
                .setHandleAudioBecomingNoisy(true)
                .build()
                .also { instance = it }
        }
}

/** Foreground service media3: menjaga musik tetap jalan saat layar mati / app di background. */
class MusicPlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = PlaybackPlayer.get(this)
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        /** Memastikan service hidup sebelum pemutaran dimulai dari app. */
        fun start(context: Context) {
            context.startService(Intent(context, MusicPlaybackService::class.java))
        }
    }
}
