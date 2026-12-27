package com.example.iosnavmusic

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.iosnavmusic.map.OsmMapContent
import com.example.iosnavmusic.map.initOsmdroid
import com.example.iosnavmusic.ui.IosMapsMusicScreen
import com.example.iosnavmusic.ui.MusicSourceSheet
import com.example.iosnavmusic.ui.theme.IosNavMusicTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initOsmdroid(applicationContext)
        enableEdgeToEdge()
        setContent {
            IosNavMusicTheme {
                AppRoot()
            }
        }
    }
}

@Composable
fun AppRoot(vm: MapViewModel = viewModel()) {
    val context = LocalContext.current

    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val routeTitle by vm.routeTitle.collectAsStateWithLifecycle()
    val routeSubtitle by vm.routeSubtitle.collectAsStateWithLifecycle()
    val routePoints by vm.routePoints.collectAsStateWithLifecycle()
    val myLocation by vm.myLocation.collectAsStateWithLifecycle()
    val cameraTarget by vm.cameraTarget.collectAsStateWithLifecycle()
    val cameraTick by vm.cameraTick.collectAsStateWithLifecycle()
    val layer by vm.layer.collectAsStateWithLifecycle()
    val useExternal by vm.useExternalApp.collectAsStateWithLifecycle()
    val musicState by vm.musicState.collectAsStateWithLifecycle()
    val localTracks by vm.localTracks.collectAsStateWithLifecycle()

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
        searchQuery = searchQuery,
        onSearchChange = vm::onQueryChange,
        routeTitle = routeTitle,
        routeSubtitle = routeSubtitle,
        musicState = musicState,
        useExternalApp = useExternal,
        onToggleMusicSource = { external -> vm.setUseExternal(external) },
        onPlayPause = {
            askNotificationPermission(context, notifLauncher)
            vm.togglePlayPause()
        },
        onPrev = vm::previous,
        onNext = vm::next,
        onSeek = vm::seekTo,
        onToggleLayer = vm::toggleLayer,
        onMyLocation = {
            if (hasLocationPermission(context)) {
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
            OsmMapContent(
                layer = layer,
                routePoints = routePoints,
                myLocation = myLocation,
                cameraTarget = cameraTarget,
                cameraTick = cameraTick
            )
        }
    )

    if (showPicker) {
        MusicSourceSheet(
            tracks = localTracks,
            onDismiss = { showPicker = false },
            onPickTrack = { track -> vm.playLocal(track) },
            onPlayUrl = { url -> vm.playStreamUrl(url) }
        )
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

private fun hasLocationPermission(context: Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    return fine || coarse
}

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
