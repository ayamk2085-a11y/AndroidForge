package com.example.iosnavmusic

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.iosnavmusic.map.MapLayer
import com.example.iosnavmusic.map.MapNetwork
import com.example.iosnavmusic.music.AudioPlayerManager
import com.example.iosnavmusic.music.ExternalMusicController
import com.example.iosnavmusic.music.LocalTrack
import com.example.iosnavmusic.music.MusicPlaybackService
import com.example.iosnavmusic.music.MusicUiState
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.mapbox.geojson.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Menyimpan state peta dan musik. ViewModel bertahan saat rotasi (configChanges
 * di manifest mencegah Activity di-recreate), dan ExoPlayer dibagi lewat
 * PlaybackPlayer sehingga lagu tidak berhenti saat orientasi berubah.
 */
class MapViewModel(application: Application) : AndroidViewModel(application) {

    private val appCtx: Application = application
    private val ext = ExternalMusicController(appCtx)
    private val local = AudioPlayerManager(appCtx)
    private val fused = LocationServices.getFusedLocationProviderClient(appCtx)

    val searchQuery = MutableStateFlow("")
    val routeTitle = MutableStateFlow("Cari tujuan")
    val routeSubtitle = MutableStateFlow("Ketik nama tempat atau pilih kategori")
    val routePoints = MutableStateFlow<List<Point>>(emptyList())

    val myLocation = MutableStateFlow<Point?>(null)
    val cameraTarget = MutableStateFlow<Point?>(null)
    val cameraTick = MutableStateFlow(0)
    val layer = MutableStateFlow(MapLayer.LIGHT)

    val useExternalApp = MutableStateFlow(false)
    val musicState = MutableStateFlow(MusicUiState())
    val localTracks = MutableStateFlow<List<LocalTrack>>(emptyList())

    private var searchJob: Job? = null

    init {
        // Polling state musik: cepat saat playing, lebih jarang saat pause.
        viewModelScope.launch {
            while (isActive) {
                val s = if (useExternalApp.value) ext.readState() else local.currentState()
                musicState.value = s
                delay(if (s.isPlaying) 500L else 1000L)
            }
        }
    }

    // ---------- Peta ----------

    /** Light -> Streets -> Satellite -> Light. */
    fun toggleLayer() {
        layer.value = when (layer.value) {
            MapLayer.LIGHT -> MapLayer.STANDARD
            MapLayer.STANDARD -> MapLayer.SATELLITE
            MapLayer.SATELLITE -> MapLayer.LIGHT
        }
    }

    fun onQueryChange(query: String) {
        searchQuery.value = query
        searchJob?.cancel()
        if (query.isBlank()) return
        searchJob = viewModelScope.launch {
            delay(500L) // debounce
            val place = MapNetwork.geocode(query, myLocation.value)
            if (place == null) {
                routeTitle.value = "Tidak ditemukan"
                routeSubtitle.value = "Coba kata kunci lain"
                routePoints.value = emptyList()
                return@launch
            }
            val from = myLocation.value ?: DEFAULT_CENTER
            val route = MapNetwork.route(from, place.point)
            if (route != null) {
                routePoints.value = route.points
                routeTitle.value = place.name
                routeSubtitle.value = "${route.durationMin} mnt • ${"%.1f".format(route.distanceKm)} km"
            } else {
                routePoints.value = listOf(from, place.point)
                routeTitle.value = place.name
                routeSubtitle.value = "Garis lurus (rute tidak tersedia)"
            }
            cameraTarget.value = place.point
            cameraTick.value++
        }
    }

    @SuppressLint("MissingPermission")
    fun locateMe() {
        val hasFine = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return

        fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    applyLocation(loc)
                } else {
                    fused.lastLocation.addOnSuccessListener { last -> applyLocation(last) }
                }
            }
    }

    private fun applyLocation(loc: Location?) {
        loc ?: return
        val p = Point.fromLngLat(loc.longitude, loc.latitude)
        myLocation.value = p
        cameraTarget.value = p
        cameraTick.value++
    }

    // ---------- Musik ----------

    fun setUseExternal(external: Boolean) {
        useExternalApp.value = external
    }

    fun hasNotificationAccess(): Boolean = ext.hasNotificationAccess()

    fun openNotificationSettings() = ext.openNotificationSettings()

    fun refreshLocalTracks() {
        viewModelScope.launch {
            localTracks.value = withContext(Dispatchers.IO) { local.scanLocalMp3() }
        }
    }

    fun playLocal(track: LocalTrack) {
        useExternalApp.value = false
        MusicPlaybackService.start(appCtx)
        local.playSource(track.uri, track.title, track.artist)
    }

    fun playStreamUrl(url: String) {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return
        useExternalApp.value = false
        MusicPlaybackService.start(appCtx)
        local.playStreamUrl(clean)
    }

    fun togglePlayPause() {
        if (useExternalApp.value) {
            ext.playPause()
        } else {
            MusicPlaybackService.start(appCtx)
            local.playPause()
        }
    }

    fun previous() {
        if (useExternalApp.value) ext.previous() else local.seekTo(0L)
    }

    fun next() {
        if (useExternalApp.value) ext.next()
    }

    fun seekTo(posMs: Long) {
        if (useExternalApp.value) ext.seekTo(posMs) else local.seekTo(posMs)
    }

    companion object {
        /** Jakarta. Titik awal bila lokasi belum diketahui. */
        val DEFAULT_CENTER: Point = Point.fromLngLat(106.816, -6.2)
    }
}
