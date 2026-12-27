package com.example.iosnavmusic.map

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString

/** Data yang dibutuhkan konten peta. Semua nilai sudah diputuskan oleh ViewModel. */
data class MapRenderState(
    val isDark: Boolean,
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

private const val SRC_ROUTE = "src-route"
private const val SRC_CRUMBS = "src-crumbs"
private const val SRC_MARKERS = "src-markers"
private const val SRC_PRESETS = "src-presets"
private const val SRC_ME = "src-me"
private const val BUILDING_LAYER = "building-3d"

/** Inisialisasi MapLibre. Dipanggil sebelum MapView dibuat. */
fun initMapLibre(context: Context) {
    MapLibre.getInstance(context)
}

/**
 * Peta MapLibre Native di Compose (AndroidView). Rute, jejak, marker, dan posisi saya
 * digambar sebagai GeoJSON source + layer native di atas style OpenFreeMap.
 */
@Composable
fun MapLibreMapContent(state: MapRenderState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val mapView = remember {
        initMapLibre(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf<Style?>(null) }

    // Meneruskan siklus hidup Activity ke MapView (wajib untuk MapLibre).
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Satu kali saja: ambil MapLibreMap setelah view siap.
    DisposableEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.isCompassEnabled = false
            map = m
        }
        onDispose { }
    }

    AndroidView(factory = { mapView }, modifier = modifier)

    // Ganti tema: muat ulang style lalu pasang ulang overlay.
    LaunchedEffect(map, state.isDark) {
        val m = map ?: return@LaunchedEffect
        styleReady = null
        m.setStyle(Style.Builder().fromJson(MapStyleJson.build(state.isDark))) { style ->
            styleReady = style
        }
    }

    // Layer overlay dibuat sekali per style.
    LaunchedEffect(styleReady) {
        val style = styleReady ?: return@LaunchedEffect
        installOverlays(style)
    }

    // Perbarui data overlay dan mode 3D.
    LaunchedEffect(styleReady, state.routePoints, state.crumbs, state.markers, state.presets, state.me) {
        val style = styleReady ?: return@LaunchedEffect
        updateOverlays(style, state)
    }
    LaunchedEffect(styleReady, state.is3d) {
        val style = styleReady ?: return@LaunchedEffect
        style.getLayer(BUILDING_LAYER)?.setProperties(
            PropertyFactory.visibility(if (state.is3d) Property.VISIBLE else Property.NONE)
        )
    }

    // Kamera: animasi ke target, lengkap dengan zoom, kemiringan, dan arah.
    LaunchedEffect(state.cameraTick) {
        val m = map ?: return@LaunchedEffect
        val target = state.cameraTarget ?: return@LaunchedEffect
        val position = CameraPosition.Builder()
            .target(LatLng(target.lat, target.lng))
            .zoom(state.cameraZoom)
            .tilt(state.cameraTilt)
            .bearing(state.cameraBearing ?: 0.0)
            .build()
        m.animateCamera(CameraUpdateFactory.newCameraPosition(position), 700)
    }
}

/** Membuat source & layer overlay. Dipanggil setiap style selesai dimuat. */
private fun installOverlays(style: Style) {
    fun ensureSource(id: String) {
        if (style.getSource(id) == null) style.addSource(GeoJsonSource(id))
    }
    listOf(SRC_ROUTE, SRC_CRUMBS, SRC_MARKERS, SRC_PRESETS, SRC_ME).forEach { ensureSource(it) }

    if (style.getLayer("layer-crumbs") == null) {
        style.addLayer(
            LineLayer("layer-crumbs", SRC_CRUMBS).withProperties(
                PropertyFactory.lineColor("#80007AFF"),
                PropertyFactory.lineWidth(5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer("layer-route") == null) {
        style.addLayer(
            LineLayer("layer-route", SRC_ROUTE).withProperties(
                PropertyFactory.lineColor("#007AFF"),
                PropertyFactory.lineWidth(8f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer("layer-presets") == null) {
        style.addLayer(
            CircleLayer("layer-presets", SRC_PRESETS).withProperties(
                PropertyFactory.circleColor("#8E8E93"),
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f)
            )
        )
    }
    if (style.getLayer("layer-markers") == null) {
        style.addLayer(
            CircleLayer("layer-markers", SRC_MARKERS).withProperties(
                PropertyFactory.circleColor("#007AFF"),
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f)
            )
        )
    }
    if (style.getLayer("layer-me") == null) {
        style.addLayer(
            CircleLayer("layer-me", SRC_ME).withProperties(
                PropertyFactory.circleColor("#007AFF"),
                PropertyFactory.circleRadius(9f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(3f)
            )
        )
    }
}

private fun updateOverlays(style: Style, state: MapRenderState) {
    style.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.let { src ->
        if (state.routePoints.size >= 2) {
            src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(state.routePoints.map { it.toPosition() })))
        } else {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        }
    }
    style.getSourceAs<GeoJsonSource>(SRC_CRUMBS)?.let { src ->
        if (state.crumbs.size >= 2) {
            src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(state.crumbs.map { it.toPosition() })))
        } else {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        }
    }
    style.getSourceAs<GeoJsonSource>(SRC_MARKERS)?.setGeoJson(pointCollection(state.markers))
    style.getSourceAs<GeoJsonSource>(SRC_PRESETS)?.setGeoJson(pointCollection(state.presets))
    style.getSourceAs<GeoJsonSource>(SRC_ME)?.setGeoJson(
        state.me?.let { Feature.fromGeometry(org.maplibre.geojson.Point.fromLngLat(it.lng, it.lat)) }
            ?.let { FeatureCollection.fromFeatures(listOf(it)) }
            ?: FeatureCollection.fromFeatures(emptyList())
    )
}

private fun pointCollection(items: List<MapMarker>): FeatureCollection =
    FeatureCollection.fromFeatures(
        items.map {
            Feature.fromGeometry(org.maplibre.geojson.Point.fromLngLat(it.point.lng, it.point.lat))
        }
    )

private fun GeoPt.toPosition(): org.maplibre.geojson.Point =
    org.maplibre.geojson.Point.fromLngLat(lng, lat)

/** Marker hasil pencarian (biru) atau preset lokal (abu-abu). */
data class MapMarker(val name: String, val point: GeoPt, val preset: Boolean = false)
