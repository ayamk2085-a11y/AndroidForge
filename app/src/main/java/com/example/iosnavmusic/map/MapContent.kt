package com.example.iosnavmusic.map

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.Style
import com.mapbox.maps.extension.compose.MapEffect
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.annotation.generated.PolylineAnnotation
import com.mapbox.maps.extension.compose.style.MapStyle
import com.mapbox.maps.extension.compose.rememberMapViewportState
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin

/** Style peta. Tombol Layers memutar ketiganya. */
enum class MapLayer(val styleUri: String) {
    LIGHT(Style.LIGHT),
    STANDARD(Style.STANDARD),
    SATELLITE(Style.SATELLITE_STREETS)
}

private val InitialCenter: Point = Point.fromLngLat(106.816, -6.2) // Jakarta

/**
 * Konten peta berbasis Mapbox Maps SDK (Compose). Dipisah dari layout agar
 * mudah diganti nanti. Lokasi pengguna ditampilkan lewat location component,
 * dan kamera dianimasikan ke titik GPS saat [cameraTick] berubah.
 */
@Composable
fun MapboxMapContent(
    layer: MapLayer,
    routePoints: List<Point>,
    cameraTarget: Point?,
    cameraTick: Int,
    modifier: Modifier = Modifier
) {
    val viewportState = rememberMapViewportState {
        setCameraOptions {
            center(InitialCenter)
            zoom(15.0)
        }
    }

    LaunchedEffect(cameraTick) {
        val target = cameraTarget ?: return@LaunchedEffect
        viewportState.flyTo(
            CameraOptions.Builder()
                .center(target)
                .zoom(17.0)
                .build()
        )
    }

    MapboxMap(
        modifier = modifier.fillMaxSize(),
        mapViewportState = viewportState,
        style = { MapStyle(style = layer.styleUri) }
    ) {
        MapEffect(Unit) { mapView ->
            mapView.location.updateSettings {
                enabled = true
                pulsingEnabled = true
            }
        }

        if (routePoints.size >= 2) {
            PolylineAnnotation(points = routePoints) {
                lineColorString = "#007AFF"
                lineWidth = 8.0
                lineCap = LineCap.ROUND
                lineJoin = LineJoin.ROUND
            }
        }
    }
}
