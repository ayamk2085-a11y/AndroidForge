package com.example.iosnavmusic

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.iosnavmusic.map.MapboxMapContent
import com.example.iosnavmusic.map.effectiveStyle
import com.example.iosnavmusic.ui.IosMapsMusicScreen
import com.example.iosnavmusic.ui.MusicSourceSheet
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

    val mapLayer by vm.mapLayer.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val routePoints by vm.routePoints.collectAsStateWithLifecycle()
    val markers by vm.markers.collectAsStateWithLifecycle()
    val presets by vm.presets.collectAsStateWithLifecycle()
    val breadcrumbs by vm.breadcrumbs.collectAsStateWithLifecycle()
    val cameraTarget by vm.cameraTarget.collectAsStateWithLifecycle()
    val cameraTick by vm.cameraTick.collectAsStateWithLifecycle()
    val cameraZoom by vm.cameraZoom.collectAsStateWithLifecycle()
    val cameraPitch by vm.cameraPitch.collectAsStateWithLifecycle()
    val useExternal by vm.useExternalApp.collectAsStateWithLifecycle()
    val musicState by vm.musicState.collectAsStateWithLifecycle()
    val localTracks by vm.localTracks.collectAsStateWithLifecycle()
    val keepOnMode by vm.keepOnMode.collectAsStateWithLifecycle()

    val hasMapboxToken = remember { context.getString(R.string.mapbox_access_token).isNotBlank() }
    val activeStyle = effectiveStyle(mapLayer, isDark)

    LaunchedEffect(activeStyle) { vm.setActiveStyle(activeStyle) }
    LaunchedEffect(hasMapboxToken) { vm.setTokenPresent(hasMapboxToken) }

    // Layar tetap menyala sesuai mode: AUTO = saat navigasi, lacak GPS, atau musik berputar.
    val navActive = routePoints.isNotEmpty()
    val keepOn = when (keepOnMode) {
        KeepOn.ON -> true
        KeepOn.OFF -> false
        KeepOn.AUTO -> navActive || musicState.isPlaying
    }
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
            if (hasMapboxToken) {
                MapboxMapContent(
                    layer = mapLayer,
                    isDark = isDark,
                    routePoints = routePoints,
                    markers = markers,
                    presets = presets,
                    breadcrumbs = breadcrumbs,
                    cameraTarget = cameraTarget,
                    cameraTick = cameraTick,
                    cameraZoom = cameraZoom,
                    cameraPitch = cameraPitch
                )
            } else {
                MapTokenMissing()
            }
        }
    )

    // Notifikasi izin dipanggil saat tombol play ditekan, sama seperti sebelumnya.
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

@Composable
private fun MapTokenMissing() {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "Token Mapbox belum diatur.\nTambahkan GitHub Secret MAPBOX_ACCESS_TOKEN lalu build ulang.",
            style = MaterialTheme.typography.bodyLarge
        )
    }
}
