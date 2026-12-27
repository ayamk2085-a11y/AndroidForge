package com.example.iosnavmusic

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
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
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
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

/** Layar tetap menyala: AUTO = saat navigasi, lacak GPS, atau musik berputar. */
enum class KeepOn { AUTO, ON, OFF }

/** Pilihan batas kecepatan pada HUD (km/h). */
val SpeedLimits = listOf(40, 60, 80, 100)

private val PlaybackSpeeds = listOf(0.75f, 1f, 1.25f, 1.5f)

/**
 * Menyimpan state peta, navigasi, tema, dan musik. ViewModel bertahan saat rotasi
 * (configChanges di manifest mencegah Activity di-recreate), dan ExoPlayer dibagi lewat
 * PlaybackPlayer sehingga lagu tidak berhenti saat orientasi berubah.
 * Pengaturan tuner disimpan di SharedPreferences (per perangkat).
 */
class MapViewModel(application: Application) : AndroidViewModel(application) {

    private val appCtx: Application = application
    private val ext = ExternalMusicController(appCtx)
    private val local = AudioPlayerManager(appCtx)
    private val fused = LocationServices.getFusedLocationProviderClient(appCtx)
    private val prefs: SharedPreferences? = try {
        appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    } catch (e: Exception) {
        null
    }

    // ---------- Peta & pencarian ----------
    val searchQuery = MutableStateFlow("")
    val activeCategory = MutableStateFlow<String?>(null)
    val routeTitle = MutableStateFlow("Cari tujuan")
    val routeSubtitle = MutableStateFlow("Ketik nama tempat atau pilih kategori")
    val routePoints = MutableStateFlow<List<Point>>(emptyList())
    val markers = MutableStateFlow<List<MapMarker>>(emptyList())
    val presets = MutableStateFlow<List<MapMarker>>(emptyList())
    val breadcrumbs = MutableStateFlow<List<Point>>(emptyList())

    val myLocation = MutableStateFlow<Point?>(null)
    val cameraTarget = MutableStateFlow<Point?>(null)
    val cameraTick = MutableStateFlow(0)
    val cameraZoom = MutableStateFlow(15.3)
    val cameraPitch = MutableStateFlow(0.0)
    val follow = MutableStateFlow(false)
    val tracking = MutableStateFlow(false)

    val mapLayer = MutableStateFlow(MapLayer.STREETS)
    val activeStyle = MutableStateFlow("")
    val tokenPresent = MutableStateFlow(false)

    // ---------- Navigasi & telemetri ----------
    val speedKmh = MutableStateFlow(0.0)
    val accuracyM = MutableStateFlow(0.0)
    val bearingDeg = MutableStateFlow<Double?>(null)
    val lastOsrmMs = MutableStateFlow<Long?>(null)
    val speedLimit = MutableStateFlow(readInt(K_SPEED_LIMIT, 60))
    val breadcrumbsOn = MutableStateFlow(readBool(K_CRUMBS, false))
    val telemetryOn = MutableStateFlow(readBool(K_TELEMETRY, false))
    val keepOnMode = MutableStateFlow(readEnum(K_KEEP_ON, KeepOn.AUTO))

    // ---------- Tema & tuner ----------
    val themeMode = MutableStateFlow(readEnum(K_THEME, ThemeMode.AUTO))
    val glassAlpha = MutableStateFlow(readFloat(K_GLASS, 0.86f))
    val borderStrength = MutableStateFlow(readFloat(K_BORDER, 1f))
    val cornerRadius = MutableStateFlow(readFloat(K_CORNER, 24f))
    val amoled = MutableStateFlow(readBool(K_AMOLED, false))

    // ---------- Musik ----------
    val useExternalApp = MutableStateFlow(false)
    val musicState = MutableStateFlow(MusicUiState())
    val localTracks = MutableStateFlow<List<LocalTrack>>(emptyList())
    val duckLevel = MutableStateFlow(readFloat(K_DUCK, 0.35f))
    val ducked = MutableStateFlow(false)
    val abA = MutableStateFlow<Long?>(null)
    val abB = MutableStateFlow<Long?>(null)
    val abLoopOn = MutableStateFlow(false)
    val playbackSpeed = MutableStateFlow(1f)
    val gloveLocked = MutableStateFlow(false)

    private var searchJob: Job? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { onNewLocation(it) }
        }
    }

    init {
        // Polling state musik + pengulangan A/B untuk file lokal.
        viewModelScope.launch {
            while (isActive) {
                val s = if (useExternalApp.value) ext.readState() else local.currentState()
                musicState.value = s
                if (!useExternalApp.value && abLoopOn.value) {
                    val a = abA.value
                    val b = abB.value
                    if (a != null && b != null && local.positionMs() >= b) local.seekTo(a)
                }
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

    // ---------- Pengaturan tersimpan ----------

    private fun readFloat(k: String, d: Float): Float =
        try { prefs?.getFloat(k, d) ?: d } catch (e: Exception) { d }

    private fun readInt(k: String, d: Int): Int =
        try { prefs?.getInt(k, d) ?: d } catch (e: Exception) { d }

    private fun readBool(k: String, d: Boolean): Boolean =
        try { prefs?.getBoolean(k, d) ?: d } catch (e: Exception) { d }

    private inline fun <reified T : Enum<T>> readEnum(k: String, d: T): T =
        try {
            prefs?.getString(k, null)?.let { s -> enumValues<T>().firstOrNull { it.name == s } } ?: d
        } catch (e: Exception) {
            d
        }

    private fun save(block: SharedPreferences.Editor.() -> Unit) {
        try {
            prefs?.edit()?.apply(block)?.apply()
        } catch (e: Exception) {
            // Penyimpanan gagal: pengaturan tetap berlaku untuk sesi ini.
        }
    }

    // ---------- Tema ----------

    fun setThemeMode(mode: ThemeMode) {
        themeMode.value = mode
        save { putString(K_THEME, mode.name) }
    }

    fun cycleThemeMode() {
        setThemeMode(
            when (themeMode.value) {
                ThemeMode.AUTO -> ThemeMode.LIGHT
                ThemeMode.LIGHT -> ThemeMode.DARK
                ThemeMode.DARK -> ThemeMode.AUTO
            }
        )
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

    fun setGlassAlpha(v: Float) {
        glassAlpha.value = v
        save { putFloat(K_GLASS, v) }
    }

    fun setBorderStrength(v: Float) {
        borderStrength.value = v
        save { putFloat(K_BORDER, v) }
    }

    fun setCornerRadius(v: Float) {
        cornerRadius.value = v
        save { putFloat(K_CORNER, v) }
    }

    fun setAmoled(v: Boolean) {
        amoled.value = v
        save { putBoolean(K_AMOLED, v) }
    }

    fun setKeepOnMode(mode: KeepOn) {
        keepOnMode.value = mode
        save { putString(K_KEEP_ON, mode.name) }
    }

    fun shouldKeepScreenOn(navActive: Boolean, playing: Boolean): Boolean = when (keepOnMode.value) {
        KeepOn.ON -> true
        KeepOn.OFF -> false
        KeepOn.AUTO -> navActive || tracking.value || playing
    }

    fun cycleSpeedLimit() {
        val i = SpeedLimits.indexOf(speedLimit.value)
        val next = SpeedLimits[(i + 1) % SpeedLimits.size]
        speedLimit.value = next
        save { putInt(K_SPEED_LIMIT, next) }
    }

    fun toggleBreadcrumbs() {
        breadcrumbsOn.value = !breadcrumbsOn.value
        save { putBoolean(K_CRUMBS, breadcrumbsOn.value) }
    }

    fun resetBreadcrumbs() {
        breadcrumbs.value = emptyList()
    }

    fun toggleTelemetry() {
        telemetryOn.value = !telemetryOn.value
        save { putBoolean(K_TELEMETRY, telemetryOn.value) }
    }

    fun toggleGlove() {
        gloveLocked.value = !gloveLocked.value
    }

    fun setActiveStyle(style: String) {
        activeStyle.value = style
    }

    fun setTokenPresent(present: Boolean) {
        tokenPresent.value = present
    }

    // ---------- Peta ----------

    fun setMapLayer(layer: MapLayer) {
        mapLayer.value = layer
    }

    /** Titik aktif untuk Street View, salin, dan bagikan: pin tujuan, lalu lokasi saya, lalu pusat Kebumen. */
    fun activePoint(): Point = cameraTarget.value ?: myLocation.value ?: DEFAULT_CENTER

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
        lastOsrmMs.value = null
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
                lastOsrmMs.value = route.latencyMs
            } else {
                routePoints.value = listOf(from, first.point)
                routeSubtitle.value = "Garis lurus (rute tidak tersedia)"
                lastOsrmMs.value = null
            }
            routeTitle.value = first.name
            follow.value = false
            cameraZoom.value = 17.0
            cameraPitch.value = 0.0
            cameraTarget.value = first.point
            cameraTick.value++
        }
    }

    @SuppressLint("MissingPermission")
    fun locateMe() {
        if (!hasLocationPermission()) return
        follow.value = true
        startTracking()

        fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    onNewLocation(loc)
                } else {
                    fused.lastLocation.addOnSuccessListener { last -> last?.let { onNewLocation(it) } }
                }
            }
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(appCtx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    private fun startTracking() {
        if (tracking.value || !hasLocationPermission()) return
        try {
            val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                .setMinUpdateDistanceMeters(3f)
                .build()
            fused.requestLocationUpdates(req, locationCallback, Looper.getMainLooper())
            tracking.value = true
        } catch (e: SecurityException) {
            tracking.value = false
        }
    }

    private fun stopTracking() {
        fused.removeLocationUpdates(locationCallback)
        tracking.value = false
    }

    private fun onNewLocation(loc: Location) {
        val p = Point.fromLngLat(loc.longitude, loc.latitude)
        myLocation.value = p
        accuracyM.value = loc.accuracy.toDouble()
        bearingDeg.value = if (loc.hasBearing()) loc.bearing.toDouble() else null
        val kmh = if (loc.hasSpeed()) loc.speed * 3.6 else 0.0
        speedKmh.value = kmh
        if (breadcrumbsOn.value) addCrumb(p)

        if (follow.value) {
            // Kamera adaptif: lebih dekat dan datar saat pelan, lebih jauh dan miring saat ngebut.
            cameraZoom.value = zoomForSpeed(kmh)
            cameraPitch.value = if (kmh > 20.0) 45.0 else 0.0
            cameraTarget.value = p
            cameraTick.value++
        }
    }

    private fun zoomForSpeed(kmh: Double): Double = when {
        kmh < 20.0 -> 17.0
        kmh < 60.0 -> 16.0
        else -> 15.0
    }

    private fun addCrumb(p: Point) {
        val last = breadcrumbs.value.lastOrNull()
        if (last != null) {
            val res = FloatArray(1)
            Location.distanceBetween(last.latitude(), last.longitude(), p.latitude(), p.longitude(), res)
            if (res[0] < 5f) return
        }
        breadcrumbs.value = (breadcrumbs.value + p).takeLast(500)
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
        applyLocalAudio()
        resetLoop()
    }

    fun playStreamUrl(url: String) {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return
        useExternalApp.value = false
        MusicPlaybackService.start(appCtx)
        local.playStreamUrl(clean)
        applyLocalAudio()
        resetLoop()
    }

    private fun applyLocalAudio() {
        local.setVolume(if (ducked.value) duckLevel.value else 1f)
        local.setSpeed(playbackSpeed.value)
    }

    /** Duck manual. Hanya berlaku untuk MP3/URL lokal, tidak untuk Spotify/YTM. */
    fun toggleDuck() {
        ducked.value = !ducked.value
        local.setVolume(if (ducked.value) duckLevel.value else 1f)
    }

    fun setDuckLevel(v: Float) {
        duckLevel.value = v
        save { putFloat(K_DUCK, v) }
        if (ducked.value) local.setVolume(v)
    }

    fun cyclePlaybackSpeed() {
        val i = PlaybackSpeeds.indexOf(playbackSpeed.value)
        val next = PlaybackSpeeds[(i + 1) % PlaybackSpeeds.size]
        playbackSpeed.value = next
        local.setSpeed(next)
    }

    fun setLoopA() {
        if (useExternalApp.value) return
        abA.value = local.positionMs()
        abLoopOn.value = false
    }

    fun setLoopB() {
        if (useExternalApp.value) return
        abB.value = local.positionMs()
        abLoopOn.value = false
    }

    /** Loop hanya aktif bila A dan B sudah diset dan B lebih besar dari A. */
    fun toggleLoop() {
        val a = abA.value
        val b = abB.value
        if (a == null || b == null || b <= a) return
        abLoopOn.value = !abLoopOn.value
    }

    private fun resetLoop() {
        abA.value = null
        abB.value = null
        abLoopOn.value = false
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

    /** Lompat maju/mundur (double-tap kartu musik). */
    fun skip(deltaMs: Long) {
        if (useExternalApp.value) {
            ext.seekTo((musicState.value.positionMs + deltaMs).coerceAtLeast(0L))
        } else {
            local.seekBy(deltaMs)
        }
    }

    override fun onCleared() {
        stopTracking()
        super.onCleared()
    }

    companion object {
        /** Pusat Kebumen (perkiraan) sebagai fallback bila lokasi GPS belum ada. */
        val DEFAULT_CENTER: Point = Point.fromLngLat(109.6553, -7.6705)

        private const val PREFS = "iosnav_settings"
        private const val K_THEME = "theme"
        private const val K_GLASS = "glass_alpha"
        private const val K_BORDER = "border_strength"
        private const val K_CORNER = "corner_radius"
        private const val K_AMOLED = "amoled"
        private const val K_KEEP_ON = "keep_on"
        private const val K_SPEED_LIMIT = "speed_limit"
        private const val K_DUCK = "duck_level"
        private const val K_CRUMBS = "breadcrumbs"
        private const val K_TELEMETRY = "telemetry"
    }
}
