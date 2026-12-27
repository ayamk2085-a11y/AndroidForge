package com.example.iosnavmusic.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.mapbox.geojson.Point
import java.util.Locale

const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

/** Format "(lat, lng)" dengan titik desimal, untuk salin dan bagikan. */
fun formatCoords(p: Point): String =
    String.format(Locale.US, "(%.6f, %.6f)", p.latitude(), p.longitude())

/** Street View lewat Google Maps. Tanpa API key. Jatuh ke browser bila Maps tidak ada. */
fun openStreetView(context: Context, p: Point) {
    val lat = p.latitude()
    val lng = p.longitude()
    val gmm = Intent(Intent.ACTION_VIEW, Uri.parse("google.streetview:cbll=$lat,$lng"))
        .setPackage(GOOGLE_MAPS_PACKAGE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(gmm)
        return
    } catch (e: ActivityNotFoundException) {
        // Google Maps tidak terpasang: lanjut ke browser.
    }
    val web = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("https://www.google.com/maps/@?api=1&map_action=pano&viewpoint=$lat,$lng")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(web)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Tidak ada app untuk membuka Street View", Toast.LENGTH_SHORT).show()
    }
}

fun copyCoords(context: Context, p: Point) {
    val text = formatCoords(p)
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Koordinat", text))
    Toast.makeText(context, "Disalin $text", Toast.LENGTH_SHORT).show()
}

fun shareCoords(context: Context, p: Point) {
    val text = "${formatCoords(p)} https://maps.google.com/?q=${p.latitude()},${p.longitude()}"
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(
        Intent.createChooser(send, "Bagikan koordinat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
