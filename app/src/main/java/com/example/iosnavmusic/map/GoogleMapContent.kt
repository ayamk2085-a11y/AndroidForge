package com.example.iosnavmusic.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.RoundCap
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberMarkerState

/** Pilihan Layers: Normal, Satelit, Hibrida, Terrain. */
enum class MapLayerType { NORMAL, SATELLITE, HYBRID, TERRAIN }

/** Pin pencarian, kategori, atau preset Kebumen/Kutowinangun. */
data class MapMarker(val name: String, val point: GeoPt, val preset: Boolean = false)

data class MapRenderState(
    val isDark: Boolean,
    val layer: MapLayerType,
    val is3d: Boolean,
    val routePoints: List<GeoPt>,
    val crumbs: List<GeoPt>,
    val markers: List<MapMarker>,
    val presets: List<MapMarker>,
    val me: GeoPt?,
    val cameraTarget: GeoPt?,
    val cameraTick: Int,
    val cameraZoom: Double,
    val cameraTilt: Double,
    val cameraBearing: Double?
)

fun GeoPt.toLatLng(): LatLng = LatLng(lat, lng)

private fun MapLayerType.toMapType(): MapType = when (this) {
    MapLayerType.NORMAL -> MapType.NORMAL
    MapLayerType.SATELLITE -> MapType.SATELLITE
    MapLayerType.HYBRID -> MapType.HYBRID
    MapLayerType.TERRAIN -> MapType.TERRAIN
}

@Composable
fun GoogleMapContent(state: MapRenderState, modifier: Modifier = Modifier) {
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(LatLng(-7.6705, 109.6553), 15.3f)
    }
    val styleLight = remember { MapStyleOptions(MapStyleJson.build(false)) }
    val styleDark = remember { MapStyleOptions(MapStyleJson.build(true)) }
    val styled = state.layer == MapLayerType.NORMAL || state.layer == MapLayerType.TERRAIN

    val properties = MapProperties(
        mapType = state.layer.toMapType(),
        mapStyleOptions = if (styled) (if (state.isDark) styleDark else styleLight) else null,
        isBuildingEnabled = state.is3d
    )

    // Kamera dianimasi setiap kali cameraTick berubah (pencarian, lokasi, kompas, mode 3D).
    LaunchedEffect(state.cameraTick) {
        val t = state.cameraTarget ?: return@LaunchedEffect
        cameraPositionState.animate(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(t.toLatLng())
                    .zoom(state.cameraZoom.toFloat())
                    .tilt(state.cameraTilt.toFloat())
                    .bearing((state.cameraBearing ?: 0.0).toFloat())
                    .build()
            )
        )
    }

    GoogleMap(
        modifier = modifier,
        cameraPositionState = cameraPositionState,
        properties = properties,
        uiSettings = MapUiSettings(
            zoomControlsEnabled = false,
            compassEnabled = false,
            myLocationButtonEnabled = false,
            mapToolbarEnabled = false
        )
    ) {
        if (state.crumbs.size > 1) {
            Polyline(
                points = state.crumbs.map { it.toLatLng() },
                color = Color(0x88007AFF),
                width = 8f,
                jointType = JointType.ROUND,
                startCap = RoundCap(),
                endCap = RoundCap()
            )
        }
        if (state.routePoints.size > 1) {
            // Rute utama #007AFF dengan ujung dan sambungan membulat.
            Polyline(
                points = state.routePoints.map { it.toLatLng() },
                color = Color(0xFF007AFF),
                width = 14f,
                jointType = JointType.ROUND,
                startCap = RoundCap(),
                endCap = RoundCap()
            )
        }
        state.presets.forEach { m ->
            key(m.name, m.point.lat, m.point.lng) {
                Marker(
                    state = rememberMarkerState(position = m.point.toLatLng()),
                    title = m.name,
                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
                )
            }
        }
        state.markers.forEach { m ->
            key(m.name, m.point.lat, m.point.lng) {
                Marker(
                    state = rememberMarkerState(position = m.point.toLatLng()),
                    title = m.name
                )
            }
        }
        state.me?.let { me ->
            Circle(
                center = me.toLatLng(),
                radius = 12.0,
                fillColor = Color(0x330A84FF),
                strokeColor = Color(0xFF007AFF),
                strokeWidth = 4f
            )
        }
    }
}
