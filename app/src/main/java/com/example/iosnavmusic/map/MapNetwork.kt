package com.example.iosnavmusic.map

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class PlaceResult(val name: String, val point: GeoPoint)

data class RouteResult(
    val points: List<GeoPoint>,
    val distanceKm: Double,
    val durationMin: Int
)

/** Pencarian tempat (Nominatim/OSM) dan rute (OSRM demo server). Tanpa API key. */
object MapNetwork {

    private const val USER_AGENT = "IosNavMusic/1.0 (Android app)"

    private fun get(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", USER_AGENT)
            connectTimeout = 8_000
            readTimeout = 10_000
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } catch (e: IOException) {
            null
        } finally {
            conn.disconnect()
        }
    }

    suspend fun geocode(query: String, near: GeoPoint?): PlaceResult? = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        var url = "https://nominatim.openstreetmap.org/search?format=json&limit=1&q=$q"
        if (near != null) {
            val d = 0.2
            url += "&viewbox=${near.longitude - d},${near.latitude + d},${near.longitude + d},${near.latitude - d}&bounded=0"
        }
        val body = get(url) ?: return@withContext null
        val arr = JSONArray(body)
        if (arr.length() == 0) return@withContext null
        val o = arr.getJSONObject(0)
        PlaceResult(
            name = o.getString("display_name").substringBefore(","),
            point = GeoPoint(o.getDouble("lat"), o.getDouble("lon"))
        )
    }

    suspend fun route(from: GeoPoint, to: GeoPoint): RouteResult? = withContext(Dispatchers.IO) {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
                "${from.longitude},${from.latitude};${to.longitude},${to.latitude}" +
                "?overview=full&geometries=geojson"
        val body = get(url) ?: return@withContext null
        val json = JSONObject(body)
        val routes = json.optJSONArray("routes") ?: return@withContext null
        if (routes.length() == 0) return@withContext null
        val r = routes.getJSONObject(0)
        val coords: JSONArray = r.getJSONObject("geometry").getJSONArray("coordinates")
        val points = (0 until coords.length()).map { i ->
            val c = coords.getJSONArray(i)
            GeoPoint(c.getDouble(1), c.getDouble(0))
        }
        RouteResult(
            points = points,
            distanceKm = r.getDouble("distance") / 1000.0,
            durationMin = (r.getDouble("duration") / 60.0).toInt()
        )
    }
}
