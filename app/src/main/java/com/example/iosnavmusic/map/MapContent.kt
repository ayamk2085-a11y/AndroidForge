package com.example.iosnavmusic.map

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.Style
import com.mapbox.maps.extension.compose.MapEffect
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.animation.viewport.rememberMapViewportState
import com.mapbox.maps.extension.compose.annotation.generated.CircleAnnotation
import com.mapbox.maps.extension.compose.annotation.generated.PolylineAnnotation
import com.mapbox.maps.extension.compose.style.BooleanValue
import com.mapbox.maps.extension.compose.style.ColorValue
import com.mapbox.maps.extension.compose.style.DoubleValue
import com.mapbox.maps.extension.compose.style.MapStyle
import com.mapbox.maps.extension.compose.style.layers.generated.LineCapValue
import com.mapbox.maps.extension.compose.style.layers.generated.LineJoinValue
import com.mapbox.maps.extension.compose.style.layers.generated.LineLayer
import com.mapbox.maps.extension.compose.style.sources.GeoJSONData
import com.mapbox.maps.extension.compose.style.sources.generated.rememberGeoJsonSourceState
import com.mapbox.maps.extension.localization.localizeLabels
import com.mapbox.maps.plugin.locationcomponent.location
import java.util.Locale

/** Layer peta. Pada mode gelap, style Light/Streets/Standar diganti Style.DARK (satelit tetap). */
enum class MapLayer(val styleUri: String, val label: String) {
    STREETS(Style.MAPBOX_STREETS, "Terang (Streets)"),
    STANDARD(Style.STANDARD, "Standar 3D"),
    SATELLITE(Style.SATELLITE_STREETS, "Satelit")
}

/** Marker hasil pencarian (biru) atau preset lokal (abu-abu). */
data class MapMarker(val name: String, val point: Point, val preset: Boolean = false)

/** Titik awal: pusat Kebumen (perkiraan, dipakai sebelum lokasi GPS didapat). */
private val InitialCenter: Point = Point.fromLngLat(109.6553, -7.6705)

fun effectiveStyle(layer: MapLayer, isDark: Boolean): String =
    if (isDark && layer != MapLayer.SATELLITE) Style.DARK else layer.styleUri

/**
 * Konten peta berbasis Mapbox Maps SDK (Compose).
 * - Rute: LineLayer native (cap & join ROUND) dari GeoJSON.
 * - Jejak: PolylineAnnotation transparan.
 * - Label Indonesia: hanya untuk Style.MAPBOX_STREETS (localizeLabels tidak mendukung Standard).
 */
@Composable
fun MapboxMapContent(
    layer: MapLayer,
    isDark: Boolean,
    routePoints: List<Point>,
    markers: List<MapMarker>,
    presets: List<MapMarker>,
    breadcrumbs: List<Point>,
    cameraTarget: Point?,
    cameraTick: Int,
    cameraZoom: Double,
    cameraPitch: Double,
    modifier: Modifier = Modifier
) {
    val styleUri = effectiveStyle(layer, isDark)
    val viewportState = rememberMapViewportState {
        setCameraOptions {
            center(InitialCenter)
            zoom(15.3)
        }
    }

    LaunchedEffect(cameraTick) {
        val target = cameraTarget ?: return@LaunchedEffect
        viewportState.flyTo(
            CameraOptions.Builder()
                .center(target)
                .zoom(cameraZoom)
                .pitch(cameraPitch)
                .build()
        )
    }

    val routeSource = rememberGeoJsonSourceState { }
    LaunchedEffect(routePoints) {
        if (routePoints.size >= 2) {
            routeSource.data = GeoJSONData(LineString.fromLngLats(routePoints))
        }
    }

    MapboxMap(
        modifier = modifier.fillMaxSize(),
        mapViewportState = viewportState,
        style = { MapStyle(style = styleUri) },
        compass = {
            Compass(
                modifier = Modifier.statusBarsPadding().padding(12.dp),
                alignment = Alignment.CenterEnd,
                contentPadding = PaddingValues(0.dp)
            )
        },
        scaleBar = {
            ScaleBar(
                modifier = Modifier.statusBarsPadding().padding(12.dp),
                primaryColor = if (isDark) Color.White else Color(0xFF1C1C1E)
            )
        }
    ) {
        MapEffect(Unit) { mapView ->
            mapView.location.updateSettings {
                enabled = true
                pulsingEnabled = true
            }
        }

        MapEffect(styleUri) { mapView ->
            if (styleUri == Style.MAPBOX_STREETS) {
                mapView.mapboxMap.getStyle { style ->
                    style?.localizeLabels(Locale("id", "ID"))
                }
            }
        }

        if (breadcrumbs.size >= 2) {
            PolylineAnnotation(points = breadcrumbs) {
                lineColor = Color(0x80007AFF)
                lineWidth = 5.0
            }
        }

        if (routePoints.size >= 2) {
            LineLayer(sourceState = routeSource) {
                lineColor = ColorValue(Color(0xFF007AFF))
                lineWidth = DoubleValue(8.0)
                lineCap = LineCapValue.ROUND
                lineJoin = LineJoinValue.ROUND
            }
        }

        markers.forEach { m ->
            CircleAnnotation(point = m.point) {
                circleColor = Color(0xFF007AFF)
                circleRadius = 7.0
                circleStrokeColor = Color.White
                circleStrokeWidth = 2.0
            }
        }

        presets.forEach { m ->
            CircleAnnotation(point = m.point) {
                circleColor = Color(0xFF8E8E93)
                circleRadius = 6.0
                circleStrokeColor = Color.White
                circleStrokeWidth = 2.0
            }
        }
    }
}
