package com.example.iosnavmusic.music

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer

data class MusicUiState(
    val title: String = "Belum ada lagu",
    val artist: String = "Pilih MP3, URL, atau buka app musik",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val albumArt: Bitmap? = null,
    val sourceLabel: String = "Lokal"
)

data class LocalTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val uri: Uri,
    val durationMs: Long
)

class MediaBridgeListener : NotificationListenerService()

/** Mengontrol lagu dari Spotify, YouTube Music, dll. yang sedang aktif */
class ExternalMusicController(private val context: Context) {

    fun hasNotificationAccess(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)

    fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun getActiveController(): MediaController? {
        if (!hasNotificationAccess()) return null
        return try {
            val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE)
                    as MediaSessionManager
            val sessions = manager.getActiveSessions(
                ComponentName(context, MediaBridgeListener::class.java)
            )
            sessions.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: sessions.firstOrNull()
        } catch (e: SecurityException) {
            null
        }
    }

    fun readState(): MusicUiState {
        val controller = getActiveController() ?: return MusicUiState(
            title = if (hasNotificationAccess()) "Tidak ada sesi musik" else "Izin notifikasi belum aktif",
            artist = if (hasNotificationAccess()) "Putar Spotify / YT Music" else "Ketuk untuk aktifkan",
            sourceLabel = "App Lain"
        )
        val meta = controller.metadata
        val state = controller.playbackState
        return MusicUiState(
            title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Tanpa judul",
            artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: controller.packageName,
            isPlaying = state?.state == PlaybackState.STATE_PLAYING,
            positionMs = state?.position ?: 0L,
            durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            albumArt = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART),
            sourceLabel = "App Lain"
        )
    }

    fun playPause() {
        val c = getActiveController() ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) {
            c.transportControls.pause()
        } else {
            c.transportControls.play()
        }
    }

    fun next() {
        getActiveController()?.transportControls?.skipToNext()
    }

    fun previous() {
        getActiveController()?.transportControls?.skipToPrevious()
    }

    fun seekTo(posMs: Long) {
        getActiveController()?.transportControls?.seekTo(posMs)
    }
}

/**
 * Memutar file MP3 lokal dari HP maupun link streaming HTTP/HTTPS.
 * Memakai instance ExoPlayer bersama milik [PlaybackPlayer], yang juga dipakai
 * oleh MusicPlaybackService (MediaSessionService), sehingga lagu tetap berjalan
 * di background dan tidak ter-reset saat layar diputar.
 */
class AudioPlayerManager(private val context: Context) {
    private val player: ExoPlayer = PlaybackPlayer.get(context)
    private var currentTitle = "Siap memutar"
    private var currentArtist = "MP3 / Stream URL"

    fun playSource(uri: Uri, title: String, artist: String) {
        currentTitle = title
        currentArtist = artist
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.play()
    }

    fun playStreamUrl(url: String, title: String = "Online Stream") {
        playSource(Uri.parse(url.trim()), title, "Audio Stream")
    }

    fun playPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(posMs: Long) {
        player.seekTo(posMs.coerceAtLeast(0L))
    }

    fun currentState(): MusicUiState = MusicUiState(
        title = currentTitle,
        artist = currentArtist,
        isPlaying = player.isPlaying,
        positionMs = player.currentPosition.coerceAtLeast(0L),
        durationMs = player.duration.takeIf { it > 0L } ?: 0L,
        sourceLabel = "Lokal/URL"
    )

    fun scanLocalMp3(): List<LocalTrack> {
        val results = mutableListOf<LocalTrack>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            "${MediaStore.Audio.Media.TITLE} ASC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                results += LocalTrack(
                    id = id,
                    title = cursor.getString(titleCol) ?: "Unknown",
                    artist = cursor.getString(artistCol) ?: "Unknown Artist",
                    uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id),
                    durationMs = cursor.getLong(durCol)
                )
            }
        }
        return results
    }

    fun setVolume(v: Float) {
        player.volume = v.coerceIn(0f, 1f)
    }

    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
    }

    fun audioSessionId(): Int = player.audioSessionId

    fun positionMs(): Long = player.currentPosition.coerceAtLeast(0L)

    fun seekBy(deltaMs: Long) {
        val max = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0L, max))
    }

    /** Player bersifat singleton (hidup selama proses app), jadi tidak di-release di sini. */
    fun release() {
        // no-op: lifetime dikelola PlaybackPlayer
    }
}
