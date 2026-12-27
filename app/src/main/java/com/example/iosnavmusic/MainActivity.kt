package com.example.iosnavmusic

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.iosnavmusic.map.GoogleMapContent
import com.example.iosnavmusic.map.MapRenderState
import com.example.iosnavmusic.ui.IosMapsMusicScreen
import com.example.iosnavmusic.ui.MapsKeyBanner
import com.example.iosnavmusic.ui.MusicSourceSheet
import com.example.iosnavmusic.ui.StreetViewOverlay
import com.example.iosnavmusic.ui.openStreetView
import com.example.iosnavmusic.ui.theme.IosNavMusicTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppRoot()
        }
    }
}

@Composable
fun AppRoot(vm: MapViewModel = viewModel()) {
    val themeMode by vm.themeMode.collectAsStateWithLifecycle()
    val amoled by vm.amoled.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val isDark = vm.resolveDark(themeMode, systemDark)

    IosNavMusicTheme(darkTheme = isDark, amoled = amoled && isDark) {
        MapScreen(vm = vm, isDark = isDark)
    }
}

@Composable
private fun MapScreen(vm: MapViewModel, isDark: Boolean) {
    val context = LocalContext.current

    val is3d by vm.is3d.collectAsStateWithLifecycle()
    val mapLayer by vm.mapLayer.collectAsStateWithLifecycle()
    val streetOn by vm.streetViewOn.collectAsStateWithLifecycle()
    val routePoints by vm.routePoints.collectAsStateWithLifecycle()
    val markers by vm.markers.collectAsStateWithLifecycle()
    val presets by vm.presets.collectAsStateWithLifecycle()
    val crumbs by vm.crumbs.collectAsStateWithLifecycle()
    val myLocation by vm.myLocation.collectAsStateWithLifecycle()
    val cameraTarget by vm.cameraTarget.collectAsStateWithLifecycle()
    val cameraTick by vm.cameraTick.collectAsStateWithLifecycle()
    val cameraZoom by vm.cameraZoom.collectAsStateWithLifecycle()
    val cameraTilt by vm.cameraTilt.collectAsStateWithLifecycle()
    val cameraBearing by vm.cameraBearing.collectAsStateWithLifecycle()
    val useExternal by vm.useExternalApp.collectAsStateWithLifecycle()
    val musicState by vm.musicState.collectAsStateWithLifecycle()
    val localTracks by vm.localTracks.collectAsStateWithLifecycle()
    val motoMode by vm.motoMode.collectAsStateWithLifecycle()
    val dimmed by vm.dimmed.collectAsStateWithLifecycle()
    val proximityOn by vm.proximityWave.collectAsStateWithLifecycle()

    // Key Google Maps dibaca dari manifest (diisi dari MAPS_API_KEY saat build).
    val keyMissing = remember { mapsKeyMissing(context) }
    LaunchedEffect(keyMissing) { vm.setMapsKeyLoaded(!keyMissing) }

    // Layar tetap menyala sesuai mode; AUTO = navigasi, lacak GPS, atau musik berputar.
    val keepOn = vm.shouldKeepScreenOn(
        navActive = routePoints.isNotEmpty(),
        playing = musicState.isPlaying
    )
    val activity = context as? Activity
    LaunchedEffect(keepOn) {
        activity?.window?.let { w ->
            if (keepOn) {
                w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Smart Dim: kecerahan layar diturunkan saat berhenti lama di mode motor.
    LaunchedEffect(dimmed, motoMode) {
        activity?.window?.let { w ->
            val lp = w.attributes
            lp.screenBrightness = if (motoMode && dimmed) 0.05f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            w.attributes = lp
        }
    }

    // Sensor kedekatan: gelombang tangan di atas sensor untuk lompat lagu / re-center.
    DisposableEffect(proximityOn) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        var wasNear = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val max = sensor?.maximumRange ?: 5f
                val near = event.values[0] < max
                if (wasNear && !near) vm.onProximityWave()
                wasNear = near
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (proximityOn && sensor != null) {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
        onDispose { sm.unregisterListener(listener) }
    }

    var showPicker by rememberSaveable { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) vm.locateMe()
    }

    val mediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.refreshLocalTracks()
            showPicker = true
        }
    }

    IosMapsMusicScreen(
        vm = vm,
        isDark = isDark,
        onMyLocation = {
            if (vm.hasLocationPermission()) {
                vm.locateMe()
            } else {
                locationLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            }
        },
        onOpenMusicPickerOrSettings = {
            if (useExternal) {
                if (!vm.hasNotificationAccess()) vm.openNotificationSettings()
            } else if (hasMediaPermission(context)) {
                vm.refreshLocalTracks()
                showPicker = true
            } else {
                mediaLauncher.launch(mediaPermission())
            }
        },
        mapContent = {
            Box(modifier = Modifier.fillMaxSize()) {
                GoogleMapContent(
                    state = MapRenderState(
                        isDark = isDark,
                        layer = mapLayer,
                        is3d = is3d,
                        routePoints = routePoints,
                        crumbs = crumbs,
                        markers = markers,
                        presets = presets,
                        me = myLocation,
                        cameraTarget = cameraTarget,
                        cameraTick = cameraTick,
                        cameraZoom = cameraZoom,
                        cameraTilt = cameraTilt,
                        cameraBearing = cameraBearing
                    ),
                    modifier = Modifier.fillMaxSize()
                )
                if (keyMissing) {
                    MapsKeyBanner(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 8.dp, start = 130.dp, end = 70.dp)
                    )
                }
            }
        }
    )

    // Street View asli di dalam app, di atas peta.
    if (streetOn) {
        val point = vm.activePoint()
        StreetViewOverlay(
            point = point,
            onClose = { vm.closeStreetView() },
            onOpenExternal = { openStreetView(context, point) }
        )
    }

    if (showPicker) {
        MusicSourceSheet(
            tracks = localTracks,
            onDismiss = { showPicker = false },
            onPickTrack = { track -> vm.playLocal(track) },
            onPlayUrl = { url -> vm.playStreamUrl(url) }
        )
    }
    PlayPermissionRequester(context = context, notifLauncher = notifLauncher, musicPlaying = musicState.isPlaying)
}

/** Key dianggap belum diatur bila meta-data kosong atau masih placeholder DEMO_KEY_NOT_SET. */
private fun mapsKeyMissing(context: Context): Boolean {
    val key = try {
        context.packageManager
            .getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
            .metaData?.getString("com.google.android.geo.API_KEY")
    } catch (e: Exception) {
        null
    }
    return key.isNullOrBlank() || key == "DEMO_KEY_NOT_SET"
}

/** Minta izin notifikasi saat musik mulai berputar (Android 13+), tanpa menunggu tombol. */
@Composable
private fun PlayPermissionRequester(
    context: Context,
    notifLauncher: ManagedActivityResultLauncher<String, Boolean>,
    musicPlaying: Boolean
) {
    LaunchedEffect(musicPlaying) {
        if (musicPlaying) askNotificationPermission(context, notifLauncher)
    }
}

private fun mediaPermission(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

private fun hasMediaPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, mediaPermission()) == PackageManager.PERMISSION_GRANTED

private fun askNotificationPermission(
    context: Context,
    launcher: ManagedActivityResultLauncher<String, Boolean>
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
