package com.example.iosnavmusic

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.audiofx.Equalizer
import android.os.Build
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.iosnavmusic.map.GeoPt
import com.example.iosnavmusic.map.MapLayerType
import com.example.iosnavmusic.map.MapMarker
import com.example.iosnavmusic.map.MapNetwork
import com.example.iosnavmusic.map.RouteStep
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
import java.time.LocalTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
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

/** Instruksi belokan berikutnya dan jaraknya dari posisi saat ini. */
data class NextTurn(val text: String, val meters: Double)

/** Pilihan batas kecepatan pada HUD (km/h). */
val SpeedLimits = listOf(40, 60, 80, 100)

private val PlaybackSpeeds = listOf(0.75f, 1f, 1.25f, 1.5f)

/**
 * State peta, navigasi, motor, tema, dan musik. ViewModel bertahan saat rotasi
 * (configChanges di manifest mencegah Activity di-recreate), dan ExoPlayer dibagi
 * lewat PlaybackPlayer sehingga lagu tidak berhenti saat orientasi berubah.
 * Pengaturan disimpan di SharedPreferences (per perangkat).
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
    val routePoints = MutableStateFlow<List<GeoPt>>(emptyList())
    val markers = MutableStateFlow<List<MapMarker>>(emptyList())
    val presets = MutableStateFlow<List<MapMarker>>(emptyList())
    val crumbs = MutableStateFlow<List<GeoPt>>(emptyList())
    val nextTurn = MutableStateFlow<NextTurn?>(null)

    val myLocation = MutableStateFlow<GeoPt?>(null)
    val cameraTarget = MutableStateFlow<GeoPt?>(null)
    val cameraTick = MutableStateFlow(0)
    val cameraZoom = MutableStateFlow(15.3)
    val cameraTilt = MutableStateFlow(0.0)
    val cameraBearing = MutableStateFlow<Double?>(null)
    val follow = MutableStateFlow(false)
    val tracking = MutableStateFlow(false)
    val is3d = MutableStateFlow(readBool(K_3D, false))
    val mapLayer = MutableStateFlow(readEnum(K_LAYER, MapLayerType.NORMAL))
    val streetViewOn = MutableStateFlow(false)
    val mapsKeyLoaded = MutableStateFlow(false)

    // ---------- Navigasi & telemetri ----------
    val speedKmh = MutableStateFlow(0.0)
    val accuracyM = MutableStateFlow(0.0)
    val bearingDeg = MutableStateFlow<Double?>(null)
    val lastOsrmMs = MutableStateFlow<Long?>(null)
    val speedLimit = MutableStateFlow(readInt(K_SPEED_LIMIT, 60))
    val breadcrumbsOn = MutableStateFlow(readBool(K_CRUMBS, false))
    val telemetryOn = MutableStateFlow(readBool(K_TELEMETRY, false))
    val keepOnMode = MutableStateFlow(readEnum(K_KEEP_ON, KeepOn.AUTO))
    val tripKm = MutableStateFlow(0.0)
    val fuelKmPerL = MutableStateFlow(readFloat(K_FUEL, 40f))

    // ---------- Mode motor ----------
    val motoMode = MutableStateFlow(readBool(K_MOTO, false))
    val gloveLocked = MutableStateFlow(false)
    val dimmed = MutableStateFlow(false)
    val proximityWave = MutableStateFlow(readBool(K_WAVE, false))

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
    val helmEq = MutableStateFlow(readBool(K_EQ, false))

    private var searchJob: Job? = null
    private var steps: List<RouteStep> = emptyList()
    private var stepIndex = 0
    private var announcedStep = -1
    private var lastFix: GeoPt? = null
    private var lastFixMs = 0L
    private var stoppedSince: Long? = null
    private var lastSharpTurnMs = 0L
    private val track = ArrayList<GeoPt>()
    private var equalizer: Equalizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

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
        // Smart dim: redup saat berhenti lebih dari 45 detik, pulih saat bergerak > 8 km/h.
        viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                updateDim()
            }
        }
        // Preset lokal: koordinat diambil dari Nominatim saat app dibuka, bukan ditulis manual.
        viewModelScope.launch {
            val kebumen = resolvePreset("Kebumen, Jawa Tengah", "Kebumen")
            val kutowinangun = resolvePreset("Kutowinangun, Kebumen", "Kutowinangun")
            presets.value = listOfNotNull(kebumen, kutowinangun)
        }
        tts = TextToSpeech(appCtx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("id", "ID"))
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = restoreDuck()
                    override fun onError(utteranceId: String?) = restoreDuck()
                })
            }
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
            // Gagal menyimpan: pengaturan tetap berlaku untuk sesi ini.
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

    fun setFuelKmPerL(v: Float) {
        fuelKmPerL.value = v
        save { putFloat(K_FUEL, v) }
    }

    fun resetTrip() {
        tripKm.value = 0.0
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
        crumbs.value = if (breadcrumbsOn.value) track.toList() else emptyList()
    }

    fun resetBreadcrumbs() {
        track.clear()
        crumbs.value = emptyList()
    }

    fun toggleTelemetry() {
        telemetryOn.value = !telemetryOn.value
        save { putBoolean(K_TELEMETRY, telemetryOn.value) }
    }

    fun toggleGlove() {
        gloveLocked.value = !gloveLocked.value
    }

    fun toggleMoto() {
        motoMode.value = !motoMode.value
        save { putBoolean(K_MOTO, motoMode.value) }
        if (motoMode.value) startTracking()
        if (!motoMode.value) {
            dimmed.value = false
            nextTurn.value = null
        }
    }

    fun toggleProximityWave() {
        proximityWave.value = !proximityWave.value
        save { putBoolean(K_WAVE, proximityWave.value) }
    }

    /** Gelombang di atas sensor kedekatan: lagu berikutnya bila musik berputar, jika tidak re-center. */
    fun onProximityWave() {
        if (!proximityWave.value) return
        if (musicState.value.isPlaying || useExternalApp.value) next() else locateMe()
    }

    fun toggleHelmEq() {
        helmEq.value = !helmEq.value
        save { putBoolean(K_EQ, helmEq.value) }
        applyEq()
    }

    /** Kompas: kembali menghadap utara (bearing 0) dengan pusat di posisi aktif. */
    fun resetNorth() {
        cameraBearing.value = 0.0
        cameraTarget.value = activePoint()
        cameraTick.value++
    }

    fun setMapLayer(layer: MapLayerType) {
        mapLayer.value = layer
        save { putString(K_LAYER, layer.name) }
    }

    fun setMapsKeyLoaded(v: Boolean) {
        mapsKeyLoaded.value = v
    }

    fun showStreetView() {
        streetViewOn.value = true
    }

    fun closeStreetView() {
        streetViewOn.value = false
    }

    fun toggle3d() {
        is3d.value = !is3d.value
        save { putBoolean(K_3D, is3d.value) }
        cameraTilt.value = if (is3d.value) 38.0 else 0.0
        cameraTarget.value?.let { cameraTick.value++ }
    }

    // ---------- Peta ----------

    /** Titik aktif untuk Street View, salin, dan bagikan: pin tujuan, lalu lokasi saya, lalu pusat Kebumen. */
    fun activePoint(): GeoPt = cameraTarget.value ?: myLocation.value ?: DEFAULT_CENTER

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
        steps = emptyList()
        nextTurn.value = null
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
                steps = emptyList()
                return@launch
            }
            val route = MapNetwork.route(from, first.point)
            if (route != null) {
                routePoints.value = route.points
                steps = route.steps
                stepIndex = 0
                announcedStep = -1
                routeSubtitle.value = "${route.durationMin} mnt • ${"%.1f".format(route.distanceKm)} km"
                lastOsrmMs.value = route.latencyMs
            } else {
                routePoints.value = listOf(from, first.point)
                steps = emptyList()
                routeSubtitle.value = "Garis lurus (rute tidak tersedia)"
                lastOsrmMs.value = null
            }
            routeTitle.value = first.name
            follow.value = false
            cameraZoom.value = 17.0
            cameraTilt.value = if (is3d.value) 38.0 else 0.0
            cameraBearing.value = 0.0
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
        val p = GeoPt(loc.latitude, loc.longitude)
        val now = System.currentTimeMillis()
        myLocation.value = p
        accuracyM.value = loc.accuracy.toDouble()
        bearingDeg.value = if (loc.hasBearing()) loc.bearing.toDouble() else null
        val kmh = if (loc.hasSpeed()) loc.speed * 3.6 else 0.0
        speedKmh.value = kmh
        lastFixMs = now

        // Jarak perjalanan: hanya saat bergerak dan lompatan GPS kecil.
        lastFix?.let { prev ->
            val d = dist(prev, p)
            if (kmh > 3.0 && d < 200.0) {
                tripKm.value = tripKm.value + d / 1000.0
            }
        }
        lastFix = p

        // Jejak: selalu direkam untuk deteksi tikungan, hanya ditampilkan bila diaktifkan.
        val last = track.lastOrNull()
        if (last == null || dist(last, p) >= 5.0) {
            track.add(p)
            if (track.size > 500) track.removeAt(0)
            if (breadcrumbsOn.value) crumbs.value = track.toList()
        }

        if (motoMode.value) checkSharpTurn(kmh, now)
        updateNextTurn(p)

        if (follow.value) {
            cameraZoom.value = zoomForSpeed(kmh)
            cameraTilt.value = if (is3d.value) 38.0 else 0.0
            cameraBearing.value = if (loc.hasBearing() && kmh > 5.0) loc.bearing.toDouble() else 0.0
            cameraTarget.value = p
            cameraTick.value++
        }
    }

    private fun zoomForSpeed(kmh: Double): Double = when {
        kmh < 20.0 -> 17.0
        kmh < 60.0 -> 16.0
        else -> 15.0
    }

    /** Tikungan tajam: perubahan arah > 55 derajat dalam 120 m. Getar + chime singkat, debounce 20 detik. */
    private fun checkSharpTurn(kmh: Double, now: Long) {
        if (kmh < 15.0 || now - lastSharpTurnMs < 20_000L) return
        if (track.size < 3) return
        var acc = 0.0
        var start = track.size - 1
        while (start > 0 && acc < 120.0) {
            acc += dist(track[start - 1], track[start])
            start--
        }
        val seg = track.subList(start, track.size)
        if (seg.size < 3) return
        val bearings = (0 until seg.size - 1).map { bearingOf(seg[it], seg[it + 1]) }
        var maxDiff = 0.0
        for (i in 1 until bearings.size) maxDiff = max(maxDiff, angleDiff(bearings[i - 1], bearings[i]))
        if (maxDiff > 55.0) {
            lastSharpTurnMs = now
            vibrateShort()
            chime()
        }
    }

    /** Instruksi belokan berikutnya dari OSRM. Langkah dilewati bila sudah dekat (< 25 m). */
    private fun updateNextTurn(p: GeoPt) {
        if (steps.isEmpty()) {
            nextTurn.value = null
            return
        }
        while (stepIndex < steps.size - 1 && dist(p, steps[stepIndex].point) < 25.0) stepIndex++
        val s = steps[stepIndex]
        val d = dist(p, s.point)
        nextTurn.value = NextTurn(s.text, d)
        if (d < 250.0 && announcedStep != stepIndex) {
            announcedStep = stepIndex
            val lead = if (d >= 50.0) "Dalam ${d.toInt()} meter, " else ""
            speak(lead + s.text)
        }
    }

    private fun updateDim() {
        if (!motoMode.value) {
            dimmed.value = false
            stoppedSince = null
            return
        }
        val now = System.currentTimeMillis()
        // GPS yang diam sering tidak mengirim update: anggap 0 km/h bila data sudah lama.
        val v = if (now - lastFixMs > 10_000L) 0.0 else speedKmh.value
        if (v <= 0.5) {
            val since = stoppedSince ?: now.also { stoppedSince = it }
            if (now - since > 45_000L) dimmed.value = true
        } else {
            stoppedSince = null
            if (v > 8.0) dimmed.value = false
        }
    }

    // ---------- Notifikasi suara & getar ----------

    private fun speak(text: String) {
        if (!ttsReady) {
            chime()
            return
        }
        if (!useExternalApp.value) local.setVolume(duckLevel.value)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav-${System.nanoTime()}")
    }

    private fun restoreDuck() {
        viewModelScope.launch(Dispatchers.Main) {
            if (!useExternalApp.value) local.setVolume(if (ducked.value) duckLevel.value else 1f)
        }
    }

    @SuppressLint("MissingPermission")
    private fun vibrateShort() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appCtx.getSystemService(VibratorManager::class.java)
                vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(250L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = appCtx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createOneShot(250L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (e: Exception) {
            // Perangkat tanpa getar: diabaikan.
        }
    }

    private fun chime() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
            viewModelScope.launch {
                delay(400L)
                tg.release()
            }
        } catch (e: Exception) {
            // Chime gagal: tidak mengganggu navigasi.
        }
    }

    // ---------- Geometri ----------

    private fun dist(a: GeoPt, b: GeoPt): Double {
        val r = FloatArray(1)
        Location.distanceBetween(a.lat, a.lng, b.lat, b.lng, r)
        return r[0].toDouble()
    }

    private fun bearingOf(a: GeoPt, b: GeoPt): Double {
        val r = FloatArray(2)
        Location.distanceBetween(a.lat, a.lng, b.lat, b.lng, r)
        return r[1].toDouble()
    }

    private fun angleDiff(a: Double, b: Double): Double {
        var d = abs(a - b) % 360.0
        if (d > 180.0) d = 360.0 - d
        return d
    }

    // ---------- Musik ----------

    fun setUseExternal(external: Boolean) {
        useExternalApp.value = external
        if (external) equalizer?.release().also { equalizer = null }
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
        afterLocalStart()
    }

    fun playStreamUrl(url: String) {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return
        useExternalApp.value = false
        MusicPlaybackService.start(appCtx)
        local.playStreamUrl(clean)
        afterLocalStart()
    }

    private fun afterLocalStart() {
        resetLoop()
        local.setVolume(if (ducked.value) duckLevel.value else 1f)
        local.setSpeed(playbackSpeed.value)
        applyEq()
    }

    /** Preset EQ sederhana. "Helm TWS" = dorongan bass dan presensi (perkiraan, bukan profil resmi). */
    private fun applyEq() {
        equalizer?.release()
        equalizer = null
        if (!helmEq.value || useExternalApp.value) return
        try {
            val sid = local.audioSessionId()
            if (sid == 0) return
            val e = Equalizer(0, sid)
            e.enabled = true
            val range = e.bandLevelRange
            val minL = range[0].toInt()
            val maxL = range[1].toInt()
            for (band in 0 until e.numberOfBands.toInt()) {
                val hz = e.getCenterFreq(band.toShort()) / 1000
                val db = when {
                    hz < 250 -> 3
                    hz in 1000..4000 -> 2
                    else -> 0
                }
                e.setBandLevel(band.toShort(), (db * 100).coerceIn(minL, maxL).toShort())
            }
            equalizer = e
        } catch (ex: Exception) {
            equalizer = null
        }
    }

    /** Duck manual. Hanya berlaku untuk MP3/URL lokal, tidak untuk Spotify/YTM. */
    fun toggleDuck() {
        ducked.value = !ducked.value
        if (!useExternalApp.value) local.setVolume(if (ducked.value) duckLevel.value else 1f)
    }

    fun setDuckLevel(v: Float) {
        duckLevel.value = v
        save { putFloat(K_DUCK, v) }
        if (ducked.value && !useExternalApp.value) local.setVolume(v)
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
        equalizer?.release()
        equalizer = null
        tts?.shutdown()
        tts = null
        super.onCleared()
    }

    companion object {
        /** Pusat Kebumen (perkiraan) sebagai fallback bila lokasi GPS belum ada. */
        val DEFAULT_CENTER = GeoPt(-7.6705, 109.6553)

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
        private const val K_3D = "is_3d"
        private const val K_FUEL = "fuel_km_per_l"
        private const val K_MOTO = "moto_mode"
        private const val K_WAVE = "proximity_wave"
        private const val K_EQ = "helm_eq"
        private const val K_LAYER = "map_layer"
    }
}
