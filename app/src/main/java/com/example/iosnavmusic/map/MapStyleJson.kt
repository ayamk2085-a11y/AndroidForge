package com.example.iosnavmusic.map

/** Style JSON Google Maps bergaya Apple Maps untuk mode Normal/Terrain (Satellite/Hybrid tidak memakai style). */
object MapStyleJson {
    private data class Palette(
        val land: String,
        val water: String,
        val green: String,
        val road: String,
        val motorway: String,
        val label: String,
        val labelStroke: String,
        val border: String
    )

    private val LIGHT = Palette(
        land = "#F5F4F0", water = "#AADAFF", green = "#D4E8C5", road = "#FFFFFF",
        motorway = "#F7D070", label = "#3C3C43", labelStroke = "#FFFFFF", border = "#D1CFC8"
    )
    private val DARK = Palette(
        land = "#1C1E22", water = "#162C42", green = "#1E2E24", road = "#2E323A",
        motorway = "#3A3F48", label = "#E0E3E8", labelStroke = "#1C1E22", border = "#2A2D33"
    )

    fun build(isDark: Boolean): String {
        val c = if (isDark) DARK else LIGHT
        val rules = listOf(
            rule(null, "geometry", c.land),
            rule("landscape.natural", "geometry", c.land),
            rule("water", "geometry", c.water),
            rule("poi.park", "geometry", c.green),
            rule("road", "geometry", c.road),
            rule("road.highway", "geometry", c.motorway),
            rule(null, "labels.text.fill", c.label),
            rule(null, "labels.text.stroke", c.labelStroke),
            rule("administrative", "geometry.stroke", c.border)
        )
        return "[" + rules.joinToString(",") + "]"
    }

    private fun rule(feature: String?, element: String, color: String): String {
        val f = feature?.let { "\"featureType\":\"$it\"," } ?: ""
        return "{$f\"elementType\":\"$element\",\"stylers\":[{\"color\":\"$color\"}]}"
    }
}
