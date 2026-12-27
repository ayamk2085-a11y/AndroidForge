package com.example.iosnavmusic.map

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File

enum class MapLayer { LIGHT, STANDARD }

/**
 * Tile terang minimalis (gaya Carto Positron) sebagai tampilan utama,
 * mendekati kesan Apple Maps. Gratis, tanpa API key.
 */
private val LightTiles = XYTileSource(
    "CartoLight",
    0,
    20,
    256,
    ".png",
    arrayOf(
        "https://a.basemaps.cartocdn.com/light_all/",
        "https://b.basemaps.cartocdn.com/light_all/",
        "https://c.basemaps.cartocdn.com/light_all/"
    ),
    "© OpenStreetMap contributors © CARTO"
)

/** Wajib dipanggil sebelum MapView dibuat: set user agent dan lokasi cache tile. */
fun initOsmdroid(context: Context) {
    val cfg = Configuration.getInstance()
    cfg.load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    cfg.userAgentValue = context.packageName
    val base = File(context.cacheDir, "osmdroid")
    cfg.osmdroidBasePath = base
    cfg.osmdroidTileCache = File(base, "tiles")
}

/**
 * Konten peta. Dipisah dari layout agar mudah diganti ke Google Maps Compose
 * nanti (tinggal ganti composable ini, parameter lain tetap dipakai).
 */
@Composable
fun OsmMapContent(
    layer: MapLayer,
    routePoints: List<GeoPoint>,
    myLocation: GeoPoint?,
    cameraTarget: GeoPoint?,
    cameraTick: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val mapView = remember {
        MapView(context).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setTilesScaledToDpi(true)
            controller.setZoom(15.0)
            controller.setCenter(GeoPoint(-6.2, 106.816))
        }
    }

    val routeLine = remember(mapView) {
        Polyline(mapView).apply {
            outlinePaint.color = 0xFF007AFF.toInt()
            outlinePaint.strokeWidth = 14f
            outlinePaint.strokeCap = Paint.Cap.ROUND
            outlinePaint.strokeJoin = Paint.Join.ROUND
            outlinePaint.isAntiAlias = true
        }
    }

    val myMarker = remember(mapView) {
        Marker(mapView).apply {
            title = "Lokasi saya"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        }
    }

    // Siklus hidup MapView: resume/pause mengikuti Activity, detach saat komposisi dibuang.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier.fillMaxSize(),
        update = { view ->
            val wanted = if (layer == MapLayer.LIGHT) LightTiles else TileSourceFactory.MAPNIK
            if (view.tileProvider.tileSource != wanted) {
                view.setTileSource(wanted)
            }

            if (!view.overlays.contains(routeLine)) {
                view.overlays.add(routeLine)
            }
            routeLine.setPoints(routePoints)

            if (myLocation != null) {
                myMarker.position = myLocation
                if (!view.overlays.contains(myMarker)) view.overlays.add(myMarker)
            } else {
                view.overlays.remove(myMarker)
            }
            view.invalidate()
        }
    )

    LaunchedEffect(cameraTick) {
        cameraTarget?.let { mapView.controller.animateTo(it, 17.0, 600L) }
    }
}
