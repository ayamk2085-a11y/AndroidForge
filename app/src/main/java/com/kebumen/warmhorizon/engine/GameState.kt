package com.kebumen.warmhorizon.engine

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import com.kebumen.warmhorizon.data.*
import java.io.File
import kotlin.math.*
import kotlin.random.Random

/** Sesi memancing. Field yang dibaca UI dibuat observable agar bar ikut bergerak. */
class FishingSession(
    val zone: String,
    val fish: FishDef
) {
    var indicator by mutableFloatStateOf(0.25f)
    var velocity: Float = 0f
    var targetCenter by mutableFloatStateOf(0.52f)
    var targetDir: Float = 1f
    var progress by mutableFloatStateOf(0.2f)
    var holding: Boolean = false
}

class GameState(private val context: Context) {
    private val gson = Gson()
    private val saveFile = File(context.filesDir, "kebumen_save.json")
    val photoDir = File(context.filesDir, "photos").apply { mkdirs() }

    // World & player
    var playerX by mutableFloatStateOf(20f)
    var playerZ by mutableFloatStateOf(13f)
    var playerY by mutableFloatStateOf(KebumenWorld.terrainHeight(20f, 13f))
    var playerYaw by mutableFloatStateOf(PI.toFloat())
    var isMoving by mutableStateOf(false)

    // Continuous inputs (sticky while joystick is held)
    var inputX = 0f
    var inputZ = 0f
    var cameraYaw = 0f
    var cameraPitch = 0.42f
    var cameraDistance = 13.5f

    // Time & stats
    var day by mutableIntStateOf(1)
    var minutes by mutableFloatStateOf(450f) // 07:30
    var coins by mutableIntStateOf(350)
    var energy by mutableIntStateOf(100)
    var speedBuffSec by mutableFloatStateOf(0f)
    var luckBuffSec by mutableFloatStateOf(0f)

    // Audio & UI state
    var audioEnabled by mutableStateOf(true)
    var toastMessage by mutableStateOf("Desa Kutowinangun")
    var toastTimer by mutableFloatStateOf(3.0f)
    var activeModal by mutableStateOf<String?>(null) // "bag", "cook", "npc", "map", "dialogue"
    var photoMode by mutableStateOf(false)
    var photoFilter by mutableStateOf("Natural") // "Natural", "Golden", "Film"
    var photoZoom by mutableFloatStateOf(1.0f)
    var activeDialogueNpc by mutableStateOf<NpcDef?>(null)
    var activeDialogueText by mutableStateOf("")
    var fishing by mutableStateOf<FishingSession?>(null)

    val inventory = mutableStateMapOf("bibit_padi" to 10, "padi" to 2)
    val crops = mutableStateListOf<CropPlot>().apply {
        for (i in 0 until 8) {
            val col = i % 4
            val row = i / 4
            add(CropPlot(i, 16.5f + col * 2.3f, 16.0f + row * 2.4f))
        }
    }
    val restoredIds = mutableStateListOf<String>()
    val discoveredZones = mutableStateListOf("kutowinangun")
    val photographedSpots = mutableStateListOf<String>()
    val photos = mutableStateListOf<PhotoRecord>()

    var onSfx: ((String) -> Unit)? = null

    init {
        load()
    }

    val explorationPercent: Int
        get() {
            val zPart = discoveredZones.size.toFloat() / KebumenWorld.LANDMARKS.size
            val pPart = photographedSpots.size.toFloat() / KebumenWorld.LANDMARKS.size
            val rPart = restoredIds.size.toFloat() / KebumenWorld.PROJECTS.size
            return ((zPart * 0.4f + pPart * 0.3f + rPart * 0.3f) * 100f).toInt().coerceIn(0, 100)
        }

    val timeLabel: String
        get() {
            val h = ((minutes / 60f).toInt()) % 24
            val m = (minutes % 60f).toInt()
            return String.format("Hari %d • %02d:%02d", day, h, m)
        }

    val sunProgress: Float
        get() = ((minutes / 1440f)).coerceIn(0f, 1f)

    fun showToast(msg: String, duration: Float = 2.6f) {
        toastMessage = msg
        toastTimer = duration
    }

    fun update(dt: Float) {
        if (toastTimer > 0f) toastTimer = (toastTimer - dt).coerceAtLeast(0f)
        if (speedBuffSec > 0f) speedBuffSec = (speedBuffSec - dt).coerceAtLeast(0f)
        if (luckBuffSec > 0f) luckBuffSec = (luckBuffSec - dt).coerceAtLeast(0f)

        // Advance simulation clock (1 game minute per 0.65 real seconds)
        if (activeModal == null && fishing == null && !photoMode) {
            minutes += dt * 1.54f
            if (minutes >= 1440f) {
                minutes -= 1440f
                day += 1
            }
        }

        // Crop real-time growth (28s from WATERED to READY)
        for (plot in crops) {
            if (plot.stage == CropStage.WATERED) {
                plot.progress += dt / 28f
                if (plot.progress >= 1f) {
                    plot.progress = 1f
                    plot.stage = CropStage.READY
                    onSfx?.invoke("harvest")
                }
            }
        }

        // Active fishing tension simulation
        fishing?.let { f ->
            val lift = if (f.holding) 0.95f else -0.78f
            f.velocity = (f.velocity + lift * dt).coerceIn(-0.9f, 0.9f)
            f.indicator = (f.indicator + f.velocity * dt).coerceIn(0.02f, 0.98f)
            f.targetCenter += f.targetDir * (0.16f * f.fish.difficulty) * dt
            if (f.targetCenter > 0.82f || f.targetCenter < 0.18f) f.targetDir = -f.targetDir

            val inZone = abs(f.indicator - f.targetCenter) < 0.14f
            f.progress = (f.progress + (if (inZone) 0.34f else -0.18f) * dt).coerceIn(0f, 1f)
            if (f.progress >= 1f) {
                addItem(f.fish.id, 1)
                coins += 15
                onSfx?.invoke("harvest")
                showToast("Dapat ${f.fish.name}! (+15 Koin)")
                fishing = null
                save()
            } else if (f.progress <= 0f) {
                showToast("Ikan lepas! Coba pancing lagi.")
                fishing = null
            }
        }

        // Camera-relative movement while joystick held
        if (activeModal == null && fishing == null && !photoMode) {
            val mag = hypotF(inputX, inputZ)
            if (mag > 0.08f) {
                val speed = (if (speedBuffSec > 0f) 11.5f else 8.2f)
                val normX = inputX / max(1f, mag)
                val normZ = inputZ / max(1f, mag)
                val sinY = sin(cameraYaw)
                val cosY = cos(cameraYaw)
                val worldDx = normX * cosY + normZ * sinY
                val worldDz = -normX * sinY + normZ * cosY
                val nextX = (playerX + worldDx * speed * dt).coerceIn(-72f, 72f)
                val nextZ = (playerZ + worldDz * speed * dt).coerceIn(-68f, 44f)
                val nextH = KebumenWorld.terrainHeight(nextX, nextZ)
                if (nextH > -0.22f) {
                    playerX = nextX
                    playerZ = nextZ
                    playerY = nextH
                }
                playerYaw = atan2(worldDx, worldDz)
                isMoving = true
            } else {
                isMoving = false
            }
        } else {
            isMoving = false
        }

        // Zone discovery check
        for (lm in KebumenWorld.LANDMARKS) {
            val d = dist2(playerX - lm.x, playerZ - lm.z)
            if (d < 11.5f && !discoveredZones.contains(lm.id)) {
                discoveredZones.add(lm.id)
                coins += 40
                onSfx?.invoke("harvest")
                showToast("Wilayah baru: ${lm.name} (+40 Koin)")
                save()
            }
        }
    }

    private fun hypotF(a: Float, b: Float): Float = dist2(a, b)

    fun getContextAction(): ContextAction? {
        if (photoMode || fishing != null || activeModal != null) return null

        // Check nearest sawah plot
        val plot = crops.minByOrNull { dist2(playerX - it.worldX, playerZ - it.worldZ) }
        if (plot != null && dist2(playerX - plot.worldX, playerZ - plot.worldZ) < 2.15f) {
            val lbl = when (plot.stage) {
                CropStage.EMPTY -> "Cangkul"
                CropStage.TILLED -> "Tanam Padi"
                CropStage.PLANTED -> "Siram"
                CropStage.WATERED -> "Tumbuh ${(plot.progress * 100).toInt()}%"
                CropStage.READY -> "Panen Padi"
            }
            return ContextAction(lbl, "crop", plot.id.toString())
        }

        // Basecamp house sleep & kitchen
        if (dist2(playerX - 20f, playerZ - 8f) < 5.0f) {
            return ContextAction("Tidur & Ganti Hari", "sleep")
        }
        // Sate Ambal cart in Kota Kebumen
        if (dist2(playerX + 4f, playerZ - 4f) < 4.5f) {
            return ContextAction("Masak Kuliner", "cook")
        }
        // NPCs
        val npc = KebumenWorld.NPCS.minByOrNull { dist2(playerX - it.x, playerZ - it.z) }
        if (npc != null && dist2(playerX - npc.x, playerZ - npc.z) < 3.8f) {
            return ContextAction("Bicara: ${npc.name}", "npc", npc.id)
        }
        // Fishing water check
        val waterZone = KebumenWorld.isNearWater(playerX, playerZ)
        if (waterZone != null) {
            return ContextAction("Pancing Ikan", "fish", waterZone)
        }
        return null
    }

    fun triggerContextAction() {
        val action = getContextAction() ?: return
        when (action.type) {
            "crop" -> interactCrop(action.targetId.toInt())
            "sleep" -> sleepNextDay()
            "cook" -> activeModal = "cook"
            "npc" -> {
                val npc = KebumenWorld.NPCS.firstOrNull { it.id == action.targetId } ?: return
                activeDialogueNpc = npc
                activeDialogueText = npc.lines[Random.nextInt(npc.lines.size)]
                activeModal = "dialogue"
            }
            "fish" -> startFishing(action.targetId)
        }
    }

    private fun interactCrop(plotId: Int) {
        val plot = crops.firstOrNull { it.id == plotId } ?: return
        when (plot.stage) {
            CropStage.EMPTY -> {
                if (energy < 5) { showToast("Energi habis! Makan atau tidur dulu."); return }
                energy -= 5
                plot.stage = CropStage.TILLED
                showToast("Petak dicangkul.")
            }
            CropStage.TILLED -> {
                if (getItem("bibit_padi") <= 0) {
                    showToast("Bibit habis. Beli di menu Tas.")
                    return
                }
                addItem("bibit_padi", -1)
                plot.stage = CropStage.PLANTED
                showToast("Bibit padi ditanam!")
            }
            CropStage.PLANTED -> {
                plot.stage = CropStage.WATERED
                plot.progress = 0f
                onSfx?.invoke("splash")
                showToast("Sawah disiram. Padi mulai tumbuh!")
            }
            CropStage.WATERED -> showToast("Menunggu padi menguning (${(plot.progress * 100).toInt()}%)")
            CropStage.READY -> {
                plot.stage = CropStage.EMPTY
                plot.progress = 0f
                addItem("padi", 2)
                coins += 25
                onSfx?.invoke("harvest")
                showToast("Panen 2 Padi Kebumen! (+25 Koin)")
                save()
            }
        }
    }

    fun sleepNextDay() {
        day += 1
        minutes = 390f // 06:30
        energy = 100
        for (plot in crops) {
            if (plot.stage == CropStage.WATERED) {
                plot.stage = CropStage.READY
                plot.progress = 1f
            }
        }
        onSfx?.invoke("harvest")
        showToast("Selamat pagi Hari $day! Padi yang disiram siap panen.")
        save()
    }

    fun startFishing(zone: String) {
        if (energy < 8) { showToast("Energi kurang untuk memancing."); return }
        energy -= 8
        val pool = KebumenWorld.FISH_LIST.filter { it.zone == zone }.ifEmpty { KebumenWorld.FISH_LIST }
        val chosen = if (luckBuffSec > 0f) pool.maxByOrNull { it.value } ?: pool.random() else pool.random()
        onSfx?.invoke("splash")
        fishing = FishingSession(zone = zone, fish = chosen)
    }

    fun cook(recipe: RecipeDef) {
        if (recipe.ingredients.any { getItem(it.key) < it.value }) {
            showToast("Bahan kurang untuk ${recipe.name}.")
            return
        }
        recipe.ingredients.forEach { (k, v) -> addItem(k, -v) }
        addItem(recipe.id, 1)
        coins += recipe.coinBonus
        energy = (energy + recipe.energyRestore).coerceAtMost(100)
        if (recipe.speedBuffSec > 0f) speedBuffSec = recipe.speedBuffSec
        if (recipe.luckBuffSec > 0f) luckBuffSec = recipe.luckBuffSec
        onSfx?.invoke("harvest")
        showToast("Berhasil masak ${recipe.name}! (+${recipe.coinBonus} Koin)")
        save()
    }

    fun buySeeds() {
        if (coins < 40) { showToast("Koin kurang (butuh 40)."); return }
        coins -= 40
        addItem("bibit_padi", 5)
        showToast("Beli 5 Bibit Padi Kebumen.")
        save()
    }

    fun restoreProject(p: RestorationProject) {
        if (restoredIds.contains(p.id)) return
        if (coins < p.coinCost) { showToast("Koin kurang (${p.coinCost})."); return }
        if (p.requiredItem != null && getItem(p.requiredItem) < p.requiredQty) {
            val label = KebumenWorld.ITEM_LABELS[p.requiredItem] ?: p.requiredItem
            showToast("Butuh ${p.requiredQty} $label.")
            return
        }
        if (photographedSpots.size < p.requiredPhotos) {
            showToast("Butuh minimal ${p.requiredPhotos} foto spot Kebumen.")
            return
        }
        coins -= p.coinCost
        if (p.requiredItem != null) addItem(p.requiredItem, -p.requiredQty)
        restoredIds.add(p.id)
        onSfx?.invoke("harvest")
        showToast("${p.title} selesai! Dunia berubah.")
        save()
    }

    fun registerPhoto(fileName: String): String {
        val spot = KebumenWorld.LANDMARKS.minByOrNull { dist2(playerX - it.x, playerZ - it.z) }
        val inRange = spot != null && dist2(playerX - spot.x, playerZ - spot.z) < 22f
        val label = if (inRange && spot != null) spot.name else "Pemandangan Kebumen"
        if (inRange && spot != null && !photographedSpots.contains(spot.id)) {
            photographedSpots.add(spot.id)
            coins += 60
            showToast("Foto baru: $label (+60 Koin)")
        } else {
            showToast("Foto tersimpan: $label")
        }
        photos.add(0, PhotoRecord(fileName, label, day, photoFilter))
        if (photos.size > 12) photos.removeAt(photos.lastIndex)
        save()
        return label
    }

    fun teleportTo(lm: LandmarkDef) {
        playerX = lm.x
        playerZ = (lm.z + 4f).coerceAtMost(42f)
        playerY = KebumenWorld.terrainHeight(playerX, playerZ)
        activeModal = null
        showToast("Tiba di ${lm.name}")
        save()
    }

    fun addItem(key: String, delta: Int) {
        val next = (inventory[key] ?: 0) + delta
        if (next <= 0) inventory.remove(key) else inventory[key] = next
    }

    fun getItem(key: String): Int = inventory[key] ?: 0

    fun save() {
        runCatching {
            val snap = SaveSnapshot(
                day = day,
                minutes = minutes,
                coins = coins,
                energy = energy,
                playerX = playerX,
                playerZ = playerZ,
                inventory = inventory.toMap(),
                crops = crops.map { it.stage.name },
                cropProgress = crops.map { it.progress },
                restoredIds = restoredIds.toList(),
                discoveredZones = discoveredZones.toList(),
                photographedSpots = photographedSpots.toList(),
                photos = photos.toList()
            )
            saveFile.writeText(gson.toJson(snap))
        }
    }

    private fun load() {
        if (!saveFile.exists()) return
        runCatching {
            val snap = gson.fromJson(saveFile.readText(), SaveSnapshot::class.java) ?: return
            day = snap.day
            minutes = snap.minutes
            coins = snap.coins
            energy = snap.energy
            playerX = snap.playerX
            playerZ = snap.playerZ
            playerY = KebumenWorld.terrainHeight(playerX, playerZ)
            inventory.clear(); inventory.putAll(snap.inventory)
            snap.crops.forEachIndexed { i, s ->
                if (i < crops.size) {
                    crops[i].stage = runCatching { CropStage.valueOf(s) }.getOrDefault(CropStage.EMPTY)
                    crops[i].progress = snap.cropProgress.getOrElse(i) { 0f }
                }
            }
            restoredIds.clear(); restoredIds.addAll(snap.restoredIds)
            discoveredZones.clear(); discoveredZones.addAll(snap.discoveredZones)
            photographedSpots.clear(); photographedSpots.addAll(snap.photographedSpots)
            photos.clear(); photos.addAll(snap.photos)
        }
    }
}
