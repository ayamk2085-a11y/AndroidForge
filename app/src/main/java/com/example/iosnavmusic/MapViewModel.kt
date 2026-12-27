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
import com.example.iosnavmusic.map.MapMarker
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
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** AUTO = ikut tema sistem, atau gelap otomatis pukul 18.00-05.59. */
enum class ThemeMode { AUTO, LIGHT, DARK }

/**
 * Menyimpan state peta, tema, dan musik. ViewModel bertahan saat rotasi
 * (configChanges di manifest mencegah Activity di-recreate), dan ExoPlayer
 * dibagi lewat PlaybackPlayer sehingga lagu tidak berhenti saat orientasi berubah.
 */
class MapViewModel(application: Application) : AndroidViewModel(application) {

    private val appCtx: Application = application
    private val ext = ExternalMusicController(appCtx)
    private val local = AudioPlayerManager(appCtx)
    private val fused = LocationServices.getFusedLocationProviderClient(appCtx)

    val searchQuery = MutableStateFlow("")
    val activeCategory = MutableStateFlow<String?>(null)
    val routeTitle = MutableStateFlow("Cari tujuan")
    val routeSubtitle = MutableStateFlow("Ketik nama tempat atau pilih kategori")
    val routePoints = MutableStateFlow<List<Point>>(emptyList())
    val markers = MutableStateFlow<List<MapMarker>>(emptyList())
    val presets = MutableStateFlow<List<MapMarker>>(emptyList())

    val myLocation = MutableStateFlow<Point?>(null)
    val cameraTarget = MutableStateFlow<Point?>(null)
    val cameraTick = MutableStateFlow(0)

    val mapLayer = MutableStateFlow(MapLayer.STREETS)
    val themeMode = MutableStateFlow(ThemeMode.AUTO)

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
        // Preset lokal: koordinat diambil dari Nominatim saat app dibuka, bukan ditulis manual.
        viewModelScope.launch {
            val kebumen = resolvePreset("Kebumen, Jawa Tengah", "Kebumen")
            val kutowinangun = resolvePreset("Kutowinangun, Kebumen", "Kutowinangun")
            presets.value = listOfNotNull(kebumen, kutowinangun)
        }
    }

    private suspend fun resolvePreset(query: String, label: String): MapMarker? =
        MapNetwork.search(query, DEFAULT_CENTER, 1)
            .firstOrNull()
            ?.let { MapMarker(label, it.point, preset = true) }

    // ---------- Tema ----------

    fun setThemeMode(mode: ThemeMode) {
        themeMode.value = mode
    }

    fun cycleThemeMode() {
        themeMode.value = when (themeMode.value) {
            ThemeMode.AUTO -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.AUTO
        }
    }

    /** Menentukan apakah tampilan gelap aktif untuk mode dan tema sistem saat ini. */
    fun resolveDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.AUTO -> {
            val hour = LocalTime.now().hour
            systemDark || hour >= 18 || hour < 6
        }
    }

    // ---------- Peta ----------

    fun setMapLayer(layer: MapLayer) {
        mapLayer.value = layer
    }

    fun onQueryChange(query: String) {
        searchQuery.value = query
        activeCategory.value = null
        scheduleSearch(query)
    }

    /** Kategori: mencari "<kategori> Kebumen". Ketuk lagi untuk menghapus pencarian. */
    fun onCategory(category: String) {
        if (activeCategory.value == category) {
            clearSearch()
            return
        }
        activeCategory.value = category
        searchQuery.value = category
        scheduleSearch("$category Kebumen")
    }

    fun clearSearch() {
        searchJob?.cancel()
        searchQuery.value = ""
        activeCategory.value = null
        markers.value = emptyList()
        routeTitle.value = "Cari tujuan"
        routeSubtitle.value = "Ketik nama tempat atau pilih kategori"
        routePoints.value = emptyList()
    }

    private fun scheduleSearch(term: String) {
        searchJob?.cancel()
        if (term.isBlank()) {
            markers.value = emptyList()
            return
        }
        searchJob = viewModelScope.launch {
            delay(500L) // debounce
            val from = myLocation.value ?: DEFAULT_CENTER
            val results = MapNetwork.search(term, from, 5)
            markers.value = results.map { MapMarker(it.name, it.point) }

            val first = results.firstOrNull()
            if (first == null) {
                routeTitle.value = "Tidak ditemukan"
                routeSubtitle.value = "Coba kata kunci lain"
                routePoints.value = emptyList()
                return@launch
            }
            val route = MapNetwork.route(from, first.point)
            if (route != null) {
                routePoints.value = route.points
                routeSubtitle.value = "${route.durationMin} mnt • ${"%.1f".format(route.distanceKm)} km"
            } else {
                routePoints.value = listOf(from, first.point)
                routeSubtitle.value = "Garis lurus (rute tidak tersedia)"
            }
            routeTitle.value = first.name
            cameraTarget.value = first.point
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
        /** Pusat Kebumen (perkiraan) sebagai fallback bila lokasi GPS belum ada. */
        val DEFAULT_CENTER: Point = Point.fromLngLat(109.6553, -7.6705)
    }
}
