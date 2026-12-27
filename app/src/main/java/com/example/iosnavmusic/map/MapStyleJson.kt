package com.example.iosnavmusic.map

/**
 * Style vektor bergaya Apple Maps, memakai skema OpenMapTiles dari OpenFreeMap.
 * Tanpa token. Warna mengikuti palet yang diminta (Light & Dark).
 * Belum diuji visual di perangkat: nama layer dan font mengikuti skema OpenMapTiles.
 */
object MapStyleJson {

    private const val SOURCE = "openmaptiles"

    fun build(isDark: Boolean): String {
        val p = if (isDark) DARK else LIGHT
        return TEMPLATE
            .replace("__NAME__", if (isDark) "IosNav Dark" else "IosNav Light")
            .replace("__LAND__", p.land)
            .replace("__WATER__", p.water)
            .replace("__GREEN__", p.green)
            .replace("__ROAD__", p.road)
            .replace("__CASING__", p.casing)
            .replace("__MOTORWAY__", p.motorway)
            .replace("__BUILDING__", p.building)
            .replace("__LABEL__", p.label)
            .replace("__SOURCE__", SOURCE)
    }

    private class Palette(
        val land: String, val water: String, val green: String, val road: String,
        val casing: String, val motorway: String, val building: String, val label: String
    )

    private val LIGHT = Palette(
        land = "#F5F4F0", water = "#AADAFF", green = "#D4E8C5", road = "#FFFFFF",
        casing = "#DCDAD3", motorway = "#F7D070", building = "#E4E1DA", label = "#3C3C43"
    )

    private val DARK = Palette(
        land = "#1C1E22", water = "#162C42", green = "#1E2E24", road = "#2E323A",
        casing = "#24272D", motorway = "#3A3F48", building = "#2A2D33", label = "#E5E5EA"
    )

    private val TEMPLATE = """
{
  "version": 8,
  "name": "__NAME__",
  "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
  "sources": {
    "__SOURCE__": { "type": "vector", "url": "https://tiles.openfreemap.org/planet" }
  },
  "layers": [
    { "id": "background", "type": "background", "paint": { "background-color": "__LAND__" } },
    { "id": "water", "type": "fill", "source": "__SOURCE__", "source-layer": "water",
      "paint": { "fill-color": "__WATER__" } },
    { "id": "waterway", "type": "line", "source": "__SOURCE__", "source-layer": "waterway",
      "paint": { "line-color": "__WATER__",
                 "line-width": ["interpolate", ["linear"], ["zoom"], 10, 0.5, 16, 3] } },
    { "id": "landcover-green", "type": "fill", "source": "__SOURCE__", "source-layer": "landcover",
      "filter": ["in", "class", "grass", "wood", "farmland"],
      "paint": { "fill-color": "__GREEN__" } },
    { "id": "park", "type": "fill", "source": "__SOURCE__", "source-layer": "park",
      "paint": { "fill-color": "__GREEN__" } },
    { "id": "road-casing", "type": "line", "source": "__SOURCE__", "source-layer": "transportation",
      "minzoom": 10,
      "filter": ["in", "class", "motorway", "trunk", "primary", "secondary", "tertiary", "minor", "service"],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "__CASING__",
                 "line-width": ["interpolate", ["linear"], ["zoom"], 10, 1, 16, 10] } },
    { "id": "road-fill", "type": "line", "source": "__SOURCE__", "source-layer": "transportation",
      "minzoom": 10,
      "filter": ["in", "class", "motorway", "trunk", "primary", "secondary", "tertiary", "minor", "service"],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": ["match", ["get", "class"], "motorway", "__MOTORWAY__", "trunk", "__MOTORWAY__", "__ROAD__"],
                 "line-width": ["interpolate", ["linear"], ["zoom"], 10, 0.6, 16, 7] } },
    { "id": "building-3d", "type": "fill-extrusion", "source": "__SOURCE__", "source-layer": "building",
      "minzoom": 15,
      "layout": { "visibility": "visible" },
      "paint": { "fill-extrusion-color": "__BUILDING__",
                 "fill-extrusion-height": ["get", "render_height"],
                 "fill-extrusion-base": ["get", "render_min_height"],
                 "fill-extrusion-opacity": 0.85 } },
    { "id": "road-name", "type": "symbol", "source": "__SOURCE__", "source-layer": "transportation_name",
      "minzoom": 14,
      "layout": { "text-field": ["get", "name"], "text-font": ["Noto Sans Regular"],
                  "text-size": 12, "symbol-placement": "line" },
      "paint": { "text-color": "__LABEL__", "text-halo-color": "__LAND__", "text-halo-width": 1.5 } },
    { "id": "place-label", "type": "symbol", "source": "__SOURCE__", "source-layer": "place",
      "layout": { "text-field": ["get", "name"], "text-font": ["Noto Sans Bold"],
                  "text-size": ["interpolate", ["linear"], ["zoom"], 6, 10, 12, 15] },
      "paint": { "text-color": "__LABEL__", "text-halo-color": "__LAND__", "text-halo-width": 1.5 } },
    { "id": "poi-label", "type": "symbol", "source": "__SOURCE__", "source-layer": "poi",
      "minzoom": 16,
      "layout": { "text-field": ["get", "name"], "text-font": ["Noto Sans Regular"], "text-size": 11,
                  "text-anchor": "top", "text-offset": [0, 0.6] },
      "paint": { "text-color": "__LABEL__", "text-halo-color": "__LAND__", "text-halo-width": 1.2 } }
  ]
}
"""
}
