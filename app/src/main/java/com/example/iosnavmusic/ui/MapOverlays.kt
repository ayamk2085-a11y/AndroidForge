package com.example.iosnavmusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.iosnavmusic.map.GeoPt
import com.google.android.gms.maps.StreetViewPanoramaView
import com.google.android.gms.maps.model.LatLng

/**
 * Street View asli di dalam app (StreetViewPanoramaView dari Google Play services).
 * Tombol di bawah membuka Google Maps bila panorama tidak tersedia di lokasi ini.
 */
@Composable
fun StreetViewOverlay(point: GeoPt, onClose: () -> Unit, onOpenExternal: () -> Unit) {
    val context = LocalContext.current
    val view = remember { StreetViewPanoramaView(context).apply { onCreate(null) } }

    DisposableEffect(view) {
        view.onStart()
        view.onResume()
        onDispose {
            view.onPause()
            view.onStop()
            view.onDestroy()
        }
    }

    LaunchedEffect(point) {
        view.getStreetViewPanoramaAsync { pano ->
            pano.setPosition(LatLng(point.lat, point.lng), 50)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())

        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(12.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
        ) {
            Icon(Icons.Rounded.Close, "Tutup Street View", tint = Color.White)
        }

        Surface(
            onClick = onOpenExternal,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.9f)
        ) {
            Text(
                "Buka di Google Maps",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                color = Color(0xFF1C1C1E),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/** Banner halus saat MAPS_API_KEY belum diatur. Build tetap berjalan. */
@Composable
fun MapsKeyBanner(modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = CircleShape, color = Color(0xCC1C1C1E)) {
        Text(
            "Google Maps API key belum diatur (MAPS_API_KEY)",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            color = Color.White,
            fontSize = 11.sp
        )
    }
}
