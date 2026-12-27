package com.example.iosnavmusic.map

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class PlaceResult(val name: String, val point: GeoPt)

/** Satu langkah navigasi: titik manuver dan teks instruksi (Bahasa Indonesia). */
data class RouteStep(val point: GeoPt, val text: String)

data class RouteResult(
    val points: List<GeoPt>,
    val distanceKm: Double,
    val durationMin: Int,
    val steps: List<RouteStep>,
    val latencyMs: Long
)

/**
 * Pencarian (Nominatim/OSM) dan rute (OSRM demo server). Tanpa API key.
 * Catatan: server demo OSRM hanya punya profil mobil (driving). Profil motor
 * atau penghindaran tol tidak tersedia di sana.
 */
object MapNetwork {

    private const val USER_AGENT = "IosNavMusic/1.0 (Android app)"

    private fun get(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", USER_AGENT)
            connectTimeout = 8_000
            readTimeout = 10_000
        }
        return try {
            if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else null
        } catch (e: IOException) {
            null
        } finally {
            conn.disconnect()
        }
    }

    suspend fun search(query: String, near: GeoPt?, limit: Int = 5): List<PlaceResult> =
        withContext(Dispatchers.IO) {
            val q = URLEncoder.encode(query, "UTF-8")
            var url = "https://nominatim.openstreetmap.org/search?format=json&accept-language=id&limit=$limit&q=$q"
            if (near != null) {
                val d = 0.2
                url += "&viewbox=${near.lng - d},${near.lat + d},${near.lng + d},${near.lat - d}&bounded=0"
            }
            val body = get(url) ?: return@withContext emptyList()
            runCatching {
                val arr = JSONArray(body)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    PlaceResult(
                        name = o.getString("display_name").substringBefore(","),
                        point = GeoPt(o.getDouble("lat"), o.getDouble("lon"))
                    )
                }
            }.getOrDefault(emptyList())
        }

    suspend fun route(from: GeoPt, to: GeoPt): RouteResult? = withContext(Dispatchers.IO) {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
                "${from.lng},${from.lat};${to.lng},${to.lat}" +
                "?overview=full&geometries=geojson&steps=true"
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
                GeoPt(c.getDouble(1), c.getDouble(0))
            }
            val steps = mutableListOf<RouteStep>()
            val legs = r.optJSONArray("legs")
            if (legs != null && legs.length() > 0) {
                val arr = legs.getJSONObject(0).optJSONArray("steps")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val s = arr.getJSONObject(i)
                        val loc = s.getJSONObject("maneuver").getJSONArray("location")
                        steps += RouteStep(
                            point = GeoPt(loc.getDouble(1), loc.getDouble(0)),
                            text = instructionText(
                                type = s.getJSONObject("maneuver").optString("type"),
                                modifier = s.getJSONObject("maneuver").optString("modifier"),
                                street = s.optString("name")
                            )
                        )
                    }
                }
            }
            RouteResult(
                points = points,
                distanceKm = r.getDouble("distance") / 1000.0,
                durationMin = (r.getDouble("duration") / 60.0).toInt(),
                steps = steps,
                latencyMs = latency
            )
        }.getOrNull()
    }

    /** Menerjemahkan manuver OSRM ke kalimat Bahasa Indonesia. */
    private fun instructionText(type: String, modifier: String, street: String): String {
        val dir = when (modifier) {
            "left" -> "belok kiri"
            "right" -> "belok kanan"
            "slight left" -> "belok sedikit ke kiri"
            "slight right" -> "belok sedikit ke kanan"
            "sharp left" -> "belok tajam ke kiri"
            "sharp right" -> "belok tajam ke kanan"
            "uturn" -> "putar balik"
            "straight" -> "lurus"
            else -> "lanjutkan"
        }
        val action = when (type) {
            "arrive" -> "Tiba di tujuan"
            "depart" -> "Mulai"
            "roundabout", "rotary" -> "Masuk bundaran"
            else -> dir.replaceFirstChar { it.uppercase() }
        }
        return if (street.isNotBlank() && type != "arrive") "$action ke $street" else action
    }
}
