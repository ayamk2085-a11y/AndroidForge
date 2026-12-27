package com.kebumen.warmhorizon.data

import kotlin.math.*

/** Jarak 2D untuk Float. kotlin.math.hypot hanya menerima Double. */
fun dist2(a: Float, b: Float): Float = sqrt(a * a + b * b)

data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f)

enum class CropStage { EMPTY, TILLED, PLANTED, WATERED, READY }

data class CropPlot(
    val id: Int,
    val worldX: Float,
    val worldZ: Float,
    var stage: CropStage = CropStage.EMPTY,
    var progress: Float = 0f
)

data class LandmarkDef(
    val id: String,
    val name: String,
    val x: Float,
    val z: Float,
    val subtitle: String,
    val isPhotoSpot: Boolean = true
)

data class FishDef(
    val id: String,
    val name: String,
    val zone: String,
    val value: Int,
    val difficulty: Float
)

data class RecipeDef(
    val id: String,
    val name: String,
    val description: String,
    val ingredients: Map<String, Int>,
    val coinBonus: Int,
    val speedBuffSec: Float = 0f,
    val luckBuffSec: Float = 0f,
    val energyRestore: Int = 0
)

data class NpcDef(
    val id: String,
    val name: String,
    val role: String,
    val x: Float,
    val z: Float,
    val lines: List<String>
)

data class RestorationProject(
    val id: String,
    val title: String,
    val locationName: String,
    val x: Float,
    val z: Float,
    val coinCost: Int,
    val requiredItem: String? = null,
    val requiredQty: Int = 0,
    val requiredPhotos: Int = 0
)

data class PhotoRecord(
    val fileName: String,
    val label: String,
    val day: Int,
    val filter: String
)

data class ContextAction(
    val label: String,
    val type: String,
    val targetId: String = ""
)

data class SaveSnapshot(
    val day: Int = 1,
    val minutes: Float = 450f,
    val coins: Int = 350,
    val energy: Int = 100,
    val playerX: Float = 20f,
    val playerZ: Float = 13f,
    val inventory: Map<String, Int> = mapOf("bibit_padi" to 10, "padi" to 2),
    val crops: List<String> = List(8) { CropStage.EMPTY.name },
    val cropProgress: List<Float> = List(8) { 0f },
    val restoredIds: List<String> = emptyList(),
    val discoveredZones: List<String> = listOf("kutowinangun"),
    val photographedSpots: List<String> = emptyList(),
    val photos: List<PhotoRecord> = emptyList()
)

object KebumenWorld {
    const val WORLD_SIZE = 160f
    const val WATER_LEVEL = 0.08f

    fun riverCenterX(z: Float): Float = 8f + sin(z * 0.075f) * 5.2f

    fun coastLineZ(x: Float): Float = 35f + sin(x * 0.06f) * 3.8f

    fun terrainHeight(x: Float, z: Float): Float {
        var h = 2.0f + sin(x * 0.065f) * 0.25f + cos(z * 0.065f) * 0.25f

        if (z < -12f) {
            val north = ((-12f - z) / 52f).coerceIn(0f, 1f)
            h += north.pow(1.42f) * 15.5f
            h += sin(x * 0.11f + 0.8f) * cos(z * 0.13f) * 4.0f * north
        }

        val dKarang = dist2(x - 10f, z + 40f)
        if (dKarang < 16f) h += cos((dKarang / 16f) * (PI / 2).toFloat()) * 6.0f

        val dSempor = dist2((x + 44f) * 1.12f, z + 26f)
        if (dSempor < 13.5f) h = min(h, -2.2f + (dSempor / 13.5f).pow(2) * 4.5f)

        val dWadas = dist2((x - 44f) * 0.94f, z + 26f)
        if (dWadas < 16.5f) h = min(h, -2.4f + (dWadas / 16.5f).pow(2) * 4.8f)

        val dRiver = abs(x - riverCenterX(z))
        if (dRiver < 4.8f && z > -48f) {
            val t = dRiver / 4.8f
            h = min(h, -1.5f + t.pow(1.85f) * 3.5f)
        }

        val dMenganti = dist2(x + 22f, (z - 30f) * 1.12f)
        if (dMenganti < 12.5f) {
            val m = (1f - dMenganti / 12.5f).coerceAtLeast(0f)
            h += m.pow(0.75f) * 6.4f
        } else if (z > coastLineZ(x)) {
            h = min(h, -0.45f - (z - coastLineZ(x)) * 0.45f)
        }

        return max(-3.6f, h)
    }

    fun isNearWater(x: Float, z: Float): String? {
        val dWadas = dist2(x - 44f, z + 26f)
        if (dWadas in 10f..19.5f) return "wadaslintang"
        val dSempor = dist2(x + 44f, z + 26f)
        if (dSempor in 8f..16f) return "sempor"
        if (abs(x - riverCenterX(z)) in 2.6f..7.2f && z in -32f..32f) return "lukulo"
        if (z > coastLineZ(x) - 5.5f || dist2(x + 22f, z - 30f) < 15f && z > 24f) return "menganti"
        return null
    }

    fun biomeColor(x: Float, z: Float, y: Float): FloatArray {
        val nearRoadR3 = abs(z - (4f + sin(x * 0.04f) * 2.5f)) < 2.2f && x in -48f..48f
        val nearJalansel = abs(z - (26f + sin(x * 0.05f) * 2.2f)) < 1.9f && x in -48f..44f
        return when {
            nearRoadR3 || nearJalansel -> floatArrayOf(0.32f, 0.31f, 0.30f, 1f)
            y < -0.4f -> floatArrayOf(0.54f, 0.48f, 0.36f, 1f)
            y < 0.85f -> floatArrayOf(0.74f, 0.65f, 0.48f, 1f)
            dist2(x + 22f, z - 30f) < 12.5f && y > 3.7f -> floatArrayOf(0.58f, 0.59f, 0.52f, 1f)
            y > 9.0f -> floatArrayOf(0.24f, 0.42f, 0.22f, 1f)
            y > 4.4f -> floatArrayOf(0.34f, 0.55f, 0.26f, 1f)
            abs(x - 20f) < 13f && abs(z - 10f) < 11f -> floatArrayOf(0.45f, 0.70f, 0.26f, 1f)
            else -> floatArrayOf(0.38f, 0.62f, 0.27f, 1f)
        }
    }

    val LANDMARKS = listOf(
        LandmarkDef("kutowinangun", "Kutowinangun (Rumah)", 20f, 8f, "Rumah Limasan genteng Sokka & 8 petak sawah."),
        LandmarkDef("alun_alun", "Alun-Alun Kota Kebumen", -4f, 4f, "Pusat kota, gerobak Sate Ambal & Lanting."),
        LandmarkDef("benteng", "Benteng Van Der Wijck", -28f, -8f, "Benteng bata merah segi-8 ikonik di Gombong."),
        LandmarkDef("lukulo", "Sungai Lukulo", 8f, 12f, "Jembatan kayu & spot mancing air tawar."),
        LandmarkDef("wadaslintang", "Waduk Wadaslintang", 44f, -26f, "Danau timur laut & dermaga nelayan."),
        LandmarkDef("sempor", "Waduk Sempor", -44f, -26f, "Danau tenang berlatar perbukitan barat."),
        LandmarkDef("karangsambung", "Geopark Karangsambung", 10f, -40f, "Kawasan batuan purba di pegunungan utara."),
        LandmarkDef("menganti", "Pantai Menganti", -22f, 30f, "Tebing karst, mercusuar & sunset Samudra Hindia."),
        LandmarkDef("karangbolong", "Karangbolong & Logending", -46f, 24f, "Pesisir barat & deretan kelapa.")
    )

    val FISH_LIST = listOf(
        FishDef("nila", "Ikan Nila Wadaslintang", "wadaslintang", 45, 0.7f),
        FishDef("gabus", "Gabus Raksasa", "wadaslintang", 85, 1.1f),
        FishDef("wader", "Wader Kali", "sempor", 30, 0.5f),
        FishDef("sidat", "Sidat Sungai Lukulo", "lukulo", 90, 1.15f),
        FishDef("udang_galah", "Udang Galah", "lukulo", 65, 0.85f),
        FishDef("kakap", "Kakap Karang Menganti", "menganti", 100, 1.2f),
        FishDef("layur", "Ikan Layur", "menganti", 55, 0.75f)
    )

    val RECIPES = listOf(
        RecipeDef(
            id = "sate_ambal",
            name = "Sate Ambal",
            description = "Saus tempe gurih. +35% lari cepat 90 detik.",
            ingredients = mapOf("nila" to 1, "padi" to 1),
            coinBonus = 110,
            speedBuffSec = 90f,
            energyRestore = 35
        ),
        RecipeDef(
            id = "lanting",
            name = "Lanting Kebumen",
            description = "Camilan angka delapan renyah. Energi +45.",
            ingredients = mapOf("padi" to 1),
            coinBonus = 70,
            energyRestore = 45
        ),
        RecipeDef(
            id = "nasi_penggel",
            name = "Nasi Penggel",
            description = "Hangat pagi hari. +Peluang ikan langka 120 detik.",
            ingredients = mapOf("padi" to 2, "sidat" to 1),
            coinBonus = 160,
            luckBuffSec = 120f,
            energyRestore = 60
        ),
        RecipeDef(
            id = "teh_gula_jawa",
            name = "Teh Gula Jawa",
            description = "Pulihkan seluruh energi seketika.",
            ingredients = mapOf("padi" to 1),
            coinBonus = 30,
            energyRestore = 100
        )
    )

    val NPCS = listOf(
        NpcDef(
            "pak_slamet", "Pak Slamet", "Petani Kutowinangun", 16f, 10f,
            listOf(
                "Sugeng rawuh! Sawah di sebelah rumah siap dicangkul lan ditandur padi.",
                "Kalau capek, istirahat di rumah Limasan biar besok padi langsung matang."
            )
        ),
        NpcDef(
            "bu_siti", "Bu Siti", "Penjual Sate Ambal", -2f, 6f,
            listOf(
                "Monggo mampir! Bumbu tempe Sate Ambal bikin lari makin enteng keliling kota.",
                "Kalau lampu alun-alun jadi diperbaiki, malam hari pasti makin ramai."
            )
        ),
        NpcDef(
            "mas_dimas", "Mas Dimas", "Pemancing Wadaslintang", 32f, -15f,
            listOf(
                "Ikan nila dan gabus gede-gede di tepi Waduk Wadaslintang pagi ini.",
                "Bantu benerin dermaga biar nelayan makin nyaman bersandar!"
            )
        ),
        NpcDef(
            "mbak_rina", "Mbak Rina", "Ranger Geopark & Menganti", -18f, 24f,
            listOf(
                "Cahaya golden hour di Mercusuar Menganti & Benteng Van Der Wijck paling juara.",
                "Kumpulkan foto spot ikonik buat naikkan progres eksplorasi Kebumen!"
            )
        )
    )

    val PROJECTS = listOf(
        RestorationProject("bridge_lukulo", "Perbaiki Jembatan Lukulo", "Sungai Lukulo", 8f, 12f, 180, "padi", 3),
        RestorationProject("pier_wadas", "Restorasi Dermaga Wadaslintang", "Waduk Wadaslintang", 30f, -17f, 240, "nila", 2),
        RestorationProject("gazebo_menganti", "Bangun Gazebo Sunset Menganti", "Pantai Menganti", -19f, 27f, 260, requiredPhotos = 2),
        RestorationProject("lamps_alun", "Nyalakan Lampu Taman Alun-Alun", "Kota Kebumen", -4f, 4f, 200, "lanting", 2)
    )

    val ITEM_LABELS = mapOf(
        "bibit_padi" to "Bibit Padi",
        "padi" to "Padi Kebumen",
        "nila" to "Ikan Nila Wadaslintang",
        "gabus" to "Gabus Raksasa",
        "wader" to "Wader Kali",
        "sidat" to "Sidat Sungai Lukulo",
        "udang_galah" to "Udang Galah",
        "kakap" to "Kakap Karang Menganti",
        "layur" to "Ikan Layur",
        "sate_ambal" to "Sate Ambal",
        "lanting" to "Lanting Kebumen",
        "nasi_penggel" to "Nasi Penggel",
        "teh_gula_jawa" to "Teh Gula Jawa"
    )
}
