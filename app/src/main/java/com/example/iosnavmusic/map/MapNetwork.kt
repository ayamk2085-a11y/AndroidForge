package com.example.iosnavmusic.map

import com.mapbox.geojson.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class PlaceResult(val name: String, val point: Point)

data class RouteResult(
    val points: List<Point>,
    val distanceKm: Double,
    val durationMin: Int,
    val latencyMs: Long = 0L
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

    /** Cari beberapa tempat sekaligus. Hasil dibias ke [near] (tanpa dibatasi area). */
    suspend fun search(query: String, near: Point?, limit: Int = 5): List<PlaceResult> =
        withContext(Dispatchers.IO) {
            val q = URLEncoder.encode(query, "UTF-8")
            var url = "https://nominatim.openstreetmap.org/search?format=json&accept-language=id" +
                    "&limit=$limit&q=$q"
            if (near != null) {
                val d = 0.2
                val lon = near.longitude()
                val lat = near.latitude()
                url += "&viewbox=${lon - d},${lat + d},${lon + d},${lat - d}&bounded=0"
            }
            val body = get(url) ?: return@withContext emptyList()
            runCatching {
                val arr = JSONArray(body)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    PlaceResult(
                        name = o.getString("display_name").substringBefore(","),
                        point = Point.fromLngLat(o.getDouble("lon"), o.getDouble("lat"))
                    )
                }
            }.getOrDefault(emptyList())
        }

    suspend fun route(from: Point, to: Point): RouteResult? = withContext(Dispatchers.IO) {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
                "${from.longitude()},${from.latitude()};${to.longitude()},${to.latitude()}" +
                "?overview=full&geometries=geojson"
        val t0 = System.currentTimeMillis()
        val body = get(url) ?: return@withContext null
        val latency = System.currentTimeMillis() - t0
        runCatching {
            val json = JSONObject(body)
            val routes = json.optJSONArray("routes") ?: return@runCatching null
            if (routes.length() == 0) return@runCatching null
            val r = routes.getJSONObject(0)
            val coords: JSONArray = r.getJSONObject("geometry").getJSONArray("coordinates")
            val points = (0 until coords.length()).map { i ->
                val c = coords.getJSONArray(i)
                Point.fromLngLat(c.getDouble(0), c.getDouble(1))
            }
            RouteResult(
                points = points,
                distanceKm = r.getDouble("distance") / 1000.0,
                durationMin = (r.getDouble("duration") / 60.0).toInt(),
                latencyMs = latency
            )
        }.getOrNull()
    }
}
