package com.kebumen.warmhorizon.engine

import android.content.Context
import android.graphics.Bitmap
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.google.android.filament.*
import com.google.android.filament.filamat.MaterialBuilder
import com.google.android.filament.filamat.MaterialPackage
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.kebumen.warmhorizon.data.CropStage
import com.kebumen.warmhorizon.data.KebumenWorld
import com.kebumen.warmhorizon.data.dist2
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.*
import kotlin.random.Random

class WorldRenderer(
    private val context: Context,
    private val surfaceView: SurfaceView,
    private val state: GameState
) : SurfaceHolder.Callback {

    private lateinit var engine: Engine
    private lateinit var renderer: Renderer
    private lateinit var scene: Scene
    private lateinit var view: View
    private lateinit var camera: Camera
    private var swapChain: SwapChain? = null

    private lateinit var litMaterial: Material
    private lateinit var waterMaterial: Material
    private val cropMaterials = mutableListOf<Material>()
    private val cropStageApplied = IntArray(8) { -1 }
    private lateinit var assetLoader: AssetLoader
    private lateinit var resourceLoader: ResourceLoader

    private var sunEntity = 0
    private var skybox: Skybox? = null
    private var indirectLight: IndirectLight? = null
    private var playerEntity = 0
    private val cropEntities = mutableListOf<Int>()
    private val boatEntities = mutableListOf<Triple<Int, Float, Float>>()
    private val restorationEntities = mutableMapOf<String, MutableList<Int>>()
    private val shownRestorations = mutableSetOf<String>()
    private val allocatedEntities = mutableListOf<Int>()
    private val allocatedBuffers = mutableListOf<Pair<VertexBuffer, IndexBuffer>>()

    private var elapsed = 0f

    init {
        MaterialBuilder.init()
        surfaceView.holder.addCallback(this)
        initEngine()
        buildWorld()
    }

    private fun initEngine() {
        engine = Engine.create()
        renderer = engine.createRenderer()
        scene = engine.createScene()
        view = engine.createView()
        camera = engine.createCamera(engine.entityManager.create())

        view.scene = scene
        view.camera = camera
        view.antiAliasing = View.AntiAliasing.FXAA
        view.setSampleCount(2)
        view.isPostProcessingEnabled = true
        view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply { enabled = false }

        // Material PBR vertex-color dibangun on-device lewat filamat
        litMaterial = createLitMaterial(transparent = false)
        waterMaterial = createLitMaterial(transparent = true)
        CropStage.values().forEach { cropMaterials.add(createCropMaterial(it)) }

        val provider: MaterialProvider = UbershaderProvider(engine)
        assetLoader = AssetLoader(engine, provider, EntityManager.get())
        resourceLoader = ResourceLoader(engine)

        // 3-band SH ambient light
        val sh = FloatArray(27)
        sh[0] = 0.72f; sh[1] = 0.76f; sh[2] = 0.80f
        sh[3] = 0.14f; sh[4] = 0.22f; sh[5] = 0.28f
        indirectLight = IndirectLight.Builder()
            .irradiance(3, sh)
            .intensity(24000f)
            .build(engine)
        scene.indirectLight = indirectLight

        skybox = Skybox.Builder().color(0.58f, 0.78f, 0.90f, 1.0f).build(engine)
        scene.skybox = skybox

        sunEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.SUN)
            .color(1.0f, 0.93f, 0.80f)
            .intensity(95000f)
            .direction(0.5f, -0.75f, -0.45f)
            .castShadows(true)
            .build(engine, sunEntity)
        scene.addEntity(sunEntity)
        allocatedEntities.add(sunEntity)
    }

    private fun createLitMaterial(transparent: Boolean): Material {
        val code = if (transparent) {
            """
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                material.baseColor = getColor();
                material.roughness = 0.16;
                material.metallic = 0.18;
            }
            """.trimIndent()
        } else {
            """
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                material.baseColor = getColor();
                material.roughness = 0.84;
                material.metallic = 0.02;
            }
            """.trimIndent()
        }

        val pkg: MaterialPackage = MaterialBuilder()
            .name(if (transparent) "kebumen_water" else "kebumen_lit")
            .material(code)
            .shading(MaterialBuilder.Shading.LIT)
            .blending(if (transparent) MaterialBuilder.BlendingMode.TRANSPARENT else MaterialBuilder.BlendingMode.OPAQUE)
            .require(MaterialBuilder.VertexAttribute.COLOR)
            .targetApi(MaterialBuilder.TargetApi.OPENGL)
            .platform(MaterialBuilder.Platform.MOBILE)
            .build()
        check(pkg.isValid) { "filamat gagal mengompilasi material lit" }

        return Material.Builder().payload(pkg.buffer, pkg.buffer.remaining()).build(engine)
    }

    /** Satu material statis per tahap sawah: warna tahap dikalikan ke vertex color. */
    private fun createCropMaterial(stage: CropStage): Material {
        val c = cropTint(stage)
        val code = """
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                material.baseColor = getColor() * vec4(${c[0]}, ${c[1]}, ${c[2]}, 1.0);
                material.roughness = 0.9;
                material.metallic = 0.0;
            }
        """.trimIndent()

        val pkg: MaterialPackage = MaterialBuilder()
            .name("kebumen_crop_${stage.name.lowercase()}")
            .material(code)
            .shading(MaterialBuilder.Shading.LIT)
            .blending(MaterialBuilder.BlendingMode.OPAQUE)
            .require(MaterialBuilder.VertexAttribute.COLOR)
            .targetApi(MaterialBuilder.TargetApi.OPENGL)
            .platform(MaterialBuilder.Platform.MOBILE)
            .build()
        check(pkg.isValid) { "filamat gagal mengompilasi material sawah ${stage.name}" }

        return Material.Builder().payload(pkg.buffer, pkg.buffer.remaining()).build(engine)
    }

    private fun spawnMesh(mesh: MeshData, mat: MaterialInstance, x: Float, y: Float, z: Float, rotY: Float = 0f, castShadow: Boolean = true): Int {
        val (vb, ib, box) = mesh.toFilamentBuffers(engine)
        allocatedBuffers.add(vb to ib)
        val e = EntityManager.get().create()
        RenderableManager.Builder(1)
            .boundingBox(box)
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, mesh.indices.size)
            .material(0, mat)
            .castShadows(castShadow)
            .receiveShadows(true)
            .build(engine, e)
        engine.transformManager.create(e)
        setTransform(e, x, y, z, rotY)
        scene.addEntity(e)
        allocatedEntities.add(e)
        return e
    }

    private fun tryLoadGlb(assetName: String, x: Float, y: Float, z: Float, scale: Float = 1f): Boolean {
        return runCatching {
            val bytes = context.assets.open("models/$assetName").use { it.readBytes() }
            val buf = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() }
            val asset = assetLoader.createAsset(buf) ?: return false
            resourceLoader.loadResources(asset)
            asset.releaseSourceData()
            engine.transformManager.create(asset.root)
            setTransform(asset.root, x, y, z, 0f, scale)
            scene.addEntities(asset.entities)
            true
        }.getOrDefault(false)
    }

    private fun setTransform(entity: Int, x: Float, y: Float, z: Float, rotY: Float = 0f, scale: Float = 1f) {
        val ti = engine.transformManager.getInstance(entity)
        if (ti == 0) return
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, x, y, z)
        Matrix.rotateM(m, 0, Math.toDegrees(rotY.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.scaleM(m, 0, scale, scale, scale)
        engine.transformManager.setTransform(ti, m)
    }

    private fun buildWorld() {
        val mat = litMaterial.defaultInstance
        val waterMat = waterMaterial.defaultInstance

        // 1. Terrain & Air
        spawnMesh(MeshFactory.buildTerrain(88), mat, 0f, 0f, 0f, castShadow = false)
        spawnMesh(MeshFactory.buildFlatPlane(KebumenWorld.WORLD_SIZE, floatArrayOf(0.16f, 0.62f, 0.72f, 0.78f)), waterMat, 0f, KebumenWorld.WATER_LEVEL, 0f, castShadow = false)

        // 2. Rumah Limasan Kutowinangun
        if (!tryLoadGlb("rumah_limasan.glb", 20f, KebumenWorld.terrainHeight(20f, 8f), 8f)) {
            val gy = KebumenWorld.terrainHeight(20f, 8f)
            spawnMesh(MeshFactory.buildBox(5.8f, 0.5f, 4.6f, floatArrayOf(0.55f, 0.51f, 0.45f, 1f)), mat, 20f, gy, 8f)
            spawnMesh(MeshFactory.buildBox(4.8f, 2.3f, 3.6f, floatArrayOf(0.92f, 0.86f, 0.72f, 1f)), mat, 20f, gy + 0.5f, 8f)
            spawnMesh(MeshFactory.buildPrism(4.3f, 0.4f, 2.2f, 4, floatArrayOf(0.75f, 0.34f, 0.21f, 1f)), mat, 20f, gy + 2.8f, 8f, (PI / 4).toFloat())
        }

        // 3. Benteng Van Der Wijck (segi-8 bata merah)
        if (!tryLoadGlb("benteng_vanderwijck.glb", -28f, KebumenWorld.terrainHeight(-28f, -8f), -8f)) {
            val by = KebumenWorld.terrainHeight(-28f, -8f)
            spawnMesh(MeshFactory.buildPrism(6.5f, 6.2f, 2.8f, 8, floatArrayOf(0.65f, 0.25f, 0.19f, 1f)), mat, -28f, by, -8f)
            spawnMesh(MeshFactory.buildPrism(1.6f, 1.3f, 4.2f, 8, floatArrayOf(0.58f, 0.22f, 0.17f, 1f)), mat, -28f, by, -8f)
        }

        // 4. Mercusuar Pantai Menganti
        if (!tryLoadGlb("mercusuar_menganti.glb", -22f, KebumenWorld.terrainHeight(-22f, 30f), 30f)) {
            val my = KebumenWorld.terrainHeight(-22f, 30f)
            spawnMesh(MeshFactory.buildPrism(1.3f, 0.78f, 6.5f, 10, floatArrayOf(0.96f, 0.94f, 0.88f, 1f)), mat, -22f, my, 30f)
            spawnMesh(MeshFactory.buildPrism(1.05f, 0.92f, 1.4f, 10, floatArrayOf(0.84f, 0.28f, 0.22f, 1f)), mat, -22f, my + 2.8f, 30f)
            spawnMesh(MeshFactory.buildPrism(0.75f, 0.75f, 0.95f, 10, floatArrayOf(1.0f, 0.90f, 0.45f, 1f)), mat, -22f, my + 6.5f, 30f)
            spawnMesh(MeshFactory.buildPrism(1.0f, 0.05f, 1.2f, 10, floatArrayOf(0.84f, 0.28f, 0.22f, 1f)), mat, -22f, my + 7.45f, 30f)
        }

        // 5. Gerobak Sate Ambal & Alun-Alun Kota Kebumen
        val ay = KebumenWorld.terrainHeight(-4f, 4f)
        spawnMesh(MeshFactory.buildBox(2.4f, 1.2f, 1.2f, floatArrayOf(0.48f, 0.30f, 0.16f, 1f)), mat, -4f, ay, 4f)
        spawnMesh(MeshFactory.buildBox(2.8f, 0.24f, 1.6f, floatArrayOf(0.88f, 0.46f, 0.19f, 1f)), mat, -4f, ay + 2.1f, 4f)

        // Klaster rumah sederhana Kota Kebumen & Prembun
        val townCoords = listOf(-10f to 2f, -8f to 9f, 0f to -2f, 30f to 6f, 34f to 11f, -15f to 7f)
        for ((tx, tz) in townCoords) {
            val ty = KebumenWorld.terrainHeight(tx, tz)
            spawnMesh(MeshFactory.buildBox(3.4f, 1.9f, 2.8f, floatArrayOf(0.89f, 0.84f, 0.74f, 1f)), mat, tx, ty, tz)
            spawnMesh(MeshFactory.buildPrism(2.9f, 0.2f, 1.5f, 4, floatArrayOf(0.73f, 0.33f, 0.21f, 1f)), mat, tx, ty + 1.9f, tz, (PI / 4).toFloat())
        }

        // 6. 8 Petak Sawah Kutowinangun. Material per tahap; diganti di renderFrame saat tahap berubah.
        state.crops.forEach { plot ->
            val py = KebumenWorld.terrainHeight(plot.worldX, plot.worldZ)
            val stageMat = cropMaterials[plot.stage.ordinal].defaultInstance
            val e = spawnMesh(MeshFactory.buildBox(1.85f, 0.18f, 1.9f, floatArrayOf(1f, 1f, 1f, 1f)), stageMat, plot.worldX, py + 0.02f, plot.worldZ, castShadow = false)
            cropEntities.add(e)
            cropStageApplied[plot.id] = plot.stage.ordinal
        }

        // 7. Fasilitas desa hasil restorasi (tersembunyi sampai proyek selesai)
        restorationEntities["bridge_lukulo"] = mutableListOf(
            spawnMesh(MeshFactory.buildBox(8.6f, 0.45f, 2.6f, floatArrayOf(0.56f, 0.39f, 0.23f, 1f)), mat, 8f, 1.35f, 12f)
        )
        restorationEntities["pier_wadas"] = mutableListOf(
            spawnMesh(MeshFactory.buildBox(2.4f, 0.35f, 7.2f, floatArrayOf(0.56f, 0.40f, 0.25f, 1f)), mat, 32f, 0.65f, -19f)
        )
        restorationEntities["gazebo_menganti"] = mutableListOf(
            spawnMesh(MeshFactory.buildPrism(2.2f, 0.2f, 1.3f, 6, floatArrayOf(0.78f, 0.36f, 0.22f, 1f)), mat, -19f, KebumenWorld.terrainHeight(-19f, 27f) + 2.2f, 27f)
        )
        restorationEntities.values.flatten().forEach { scene.removeEntity(it) }

        // 8. Pohon kelapa pantai & pohon rindang pedalaman
        val rng = Random(42)
        repeat(46) {
            val tx = (rng.nextFloat() - 0.5f) * 124f
            val tz = (rng.nextFloat() - 0.5f) * 102f - 4f
            val ty = KebumenWorld.terrainHeight(tx, tz)
            if (ty > 1.2f && dist2(tx - 20f, tz - 10f) > 9.5f && dist2(tx + 28f, tz + 8f) > 10f) {
                val h = if (tz > 20f) 4.4f + rng.nextFloat() * 1.4f else 2.6f + rng.nextFloat() * 1.2f
                spawnMesh(MeshFactory.buildPrism(0.24f, 0.14f, h, 6, floatArrayOf(0.45f, 0.32f, 0.20f, 1f)), mat, tx, ty, tz)
                spawnMesh(MeshFactory.buildPrism(1.6f, 0.15f, 1.9f, 7, floatArrayOf(0.26f, 0.56f, 0.25f, 1f)), mat, tx, ty + h - 0.2f, tz)
            }
        }

        // 9. Perahu Nelayan (Waduk Wadaslintang & Pantai Menganti)
        val b1 = spawnMesh(MeshFactory.buildBox(1.3f, 0.45f, 3.2f, floatArrayOf(0.92f, 0.90f, 0.84f, 1f)), mat, 38f, 0.1f, -24f)
        val b2 = spawnMesh(MeshFactory.buildBox(1.3f, 0.45f, 3.2f, floatArrayOf(0.18f, 0.50f, 0.72f, 1f)), mat, -16f, 0.1f, 41f)
        boatEntities.add(Triple(b1, 38f, -24f))
        boatEntities.add(Triple(b2, -16f, 41f))

        // 10. Karakter Pemain
        playerEntity = spawnMesh(MeshFactory.buildPrism(0.38f, 0.32f, 1.4f, 10, floatArrayOf(0.22f, 0.52f, 0.58f, 1f)), mat, state.playerX, state.playerY, state.playerZ)
        // Topi caping/traveler di atas pemain
        val hat = spawnMesh(MeshFactory.buildPrism(0.68f, 0.08f, 0.36f, 10, floatArrayOf(0.88f, 0.76f, 0.44f, 1f)), mat, 0f, 1.38f, 0f)
        engine.transformManager.setParent(engine.transformManager.getInstance(hat), engine.transformManager.getInstance(playerEntity))
    }

    /** Warna petak sawah per tahap. */
    private fun cropTint(stage: CropStage): FloatArray = when (stage) {
        CropStage.EMPTY -> floatArrayOf(0.44f, 0.34f, 0.22f, 1f)     // tanah kering
        CropStage.TILLED -> floatArrayOf(0.30f, 0.22f, 0.14f, 1f)    // tanah basah tercangkul
        CropStage.PLANTED -> floatArrayOf(0.55f, 0.72f, 0.35f, 1f)   // bibit baru tumbuh
        CropStage.WATERED -> floatArrayOf(0.25f, 0.55f, 0.25f, 1f)   // padi hijau tersiram
        CropStage.READY -> floatArrayOf(0.88f, 0.72f, 0.30f, 1f)     // padi menguning siap panen
    }

    fun renderFrame(dt: Float) {
        val sc = swapChain ?: return
        elapsed += dt

        // Update sun & skybox according to 4-phase day cycle
        val p = state.sunProgress // 0..1 (0.25 = 06:00, 0.5 = 12:00, 0.75 = 18:00)
        val sunElev = sin((p - 0.25f) * 2f * PI.toFloat())
        val isNight = sunElev < -0.05f
        val isGolden = sunElev in -0.05f..0.28f

        val lm = engine.lightManager
        val li = lm.getInstance(sunEntity)
        if (li != 0) {
            if (isNight) {
                lm.setColor(li, 0.35f, 0.44f, 0.72f)
                lm.setIntensity(li, 18000f)
                skybox?.setColor(0.06f, 0.09f, 0.16f, 1f)
            } else if (isGolden) {
                lm.setColor(li, 1.0f, 0.68f, 0.38f)
                lm.setIntensity(li, 68000f)
                skybox?.setColor(0.88f, 0.58f, 0.40f, 1f)
            } else {
                lm.setColor(li, 1.0f, 0.94f, 0.82f)
                lm.setIntensity(li, 98000f)
                skybox?.setColor(0.58f, 0.78f, 0.92f, 1f)
            }
            lm.setDirection(li, 0.45f, -max(0.2f, abs(sunElev)), -0.4f)
        }

        // Player walking bob
        val bob = if (state.isMoving) abs(sin(elapsed * 12f)) * 0.12f else 0f
        setTransform(playerEntity, state.playerX, state.playerY + bob, state.playerZ, state.playerYaw)

        // Sawah: tinggi tanaman & warna mengikuti tahap
        state.crops.forEachIndexed { idx, plot ->
            val e = cropEntities.getOrNull(idx) ?: return@forEachIndexed

            // Ganti material hanya saat tahap berubah
            if (cropStageApplied[plot.id] != plot.stage.ordinal) {
                cropStageApplied[plot.id] = plot.stage.ordinal
                val ri = engine.renderableManager.getInstance(e)
                if (ri != 0) {
                    engine.renderableManager.setMaterialInstanceAt(
                        ri, 0, cropMaterials[plot.stage.ordinal].defaultInstance
                    )
                }
            }

            val py = KebumenWorld.terrainHeight(plot.worldX, plot.worldZ)
            val sy = when (plot.stage) {
                CropStage.EMPTY -> 0.5f
                CropStage.TILLED -> 0.9f
                CropStage.PLANTED -> 1.8f
                CropStage.WATERED -> 1.8f + plot.progress * 3.2f
                CropStage.READY -> 5.4f
            }
            val ti = engine.transformManager.getInstance(e)
            if (ti != 0) {
                val m = FloatArray(16)
                Matrix.setIdentityM(m, 0)
                Matrix.translateM(m, 0, plot.worldX, py + 0.02f, plot.worldZ)
                Matrix.scaleM(m, 0, 1f, sy, 1f)
                engine.transformManager.setTransform(ti, m)
            }
        }

        // Fasilitas restorasi: tampil hanya setelah proyeknya selesai
        restorationEntities.forEach { (id, ents) ->
            val done = state.restoredIds.contains(id)
            if (done && shownRestorations.add(id)) {
                ents.forEach { scene.addEntity(it) }
            } else if (!done && shownRestorations.remove(id)) {
                ents.forEach { scene.removeEntity(it) }
            }
        }

        // Animate boats on water
        boatEntities.forEachIndexed { i, (e, bx, bz) ->
            setTransform(e, bx, KebumenWorld.WATER_LEVEL + sin(elapsed * 1.8f + i) * 0.07f, bz, sin(elapsed * 0.5f + i) * 0.1f)
        }

        // Third-person orbit camera (zooms in smoothly during Photo Mode)
        val dist = if (state.photoMode) state.cameraDistance / state.photoZoom else state.cameraDistance
        val camX = state.playerX + sin(state.cameraYaw) * cos(state.cameraPitch) * dist
        val camY = state.playerY + 1.8f + sin(state.cameraPitch) * dist
        val camZ = state.playerZ + cos(state.cameraYaw) * cos(state.cameraPitch) * dist
        val targetY = state.playerY + (if (state.photoMode) 2.2f else 1.4f)

        camera.lookAt(
            camX.toDouble(), camY.toDouble(), camZ.toDouble(),
            state.playerX.toDouble(), targetY.toDouble(), state.playerZ.toDouble(),
            0.0, 1.0, 0.0
        )

        if (renderer.beginFrame(sc, System.nanoTime())) {
            renderer.render(view)
            renderer.endFrame()
        }
    }

    fun capturePhoto(onDone: (Boolean, String) -> Unit) {
        val w = surfaceView.width
        val h = surfaceView.height
        if (w <= 0 || h <= 0) {
            onDone(false, "Viewport belum siap")
            return
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        PixelCopy.request(surfaceView, bitmap, { result ->
            if (result == PixelCopy.SUCCESS) {
                val fileName = "kebumen_${System.currentTimeMillis()}.jpg"
                val file = File(state.photoDir, fileName)
                runCatching {
                    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                    val label = state.registerPhoto(fileName)
                    onDone(true, label)
                }.onFailure { onDone(false, "Gagal menyimpan foto") }
            } else {
                onDone(false, "Gagal mengambil frame")
            }
        }, Handler(Looper.getMainLooper()))
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        swapChain = engine.createSwapChain(holder.surface)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        view.viewport = Viewport(0, 0, width, height)
        camera.setProjection(50.0, width.toDouble() / height.toDouble(), 0.2, 320.0, Camera.Fov.VERTICAL)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        swapChain?.let { engine.destroySwapChain(it) }
        swapChain = null
    }

    fun destroy() {
        resourceLoader.destroy()
        assetLoader.destroy()
        allocatedEntities.forEach { e ->
            scene.removeEntity(e)
            engine.destroyEntity(e)
            EntityManager.get().destroy(e)
        }
        allocatedBuffers.forEach { (vb, ib) ->
            engine.destroyVertexBuffer(vb)
            engine.destroyIndexBuffer(ib)
        }
        cropMaterials.forEach { engine.destroyMaterial(it) }
        engine.destroyMaterial(litMaterial)
        engine.destroyMaterial(waterMaterial)
        skybox?.let { engine.destroySkybox(it) }
        indirectLight?.let { engine.destroyIndirectLight(it) }
        swapChain?.let { engine.destroySwapChain(it) }
        engine.destroyRenderer(renderer)
        engine.destroyView(view)
        engine.destroy()
        MaterialBuilder.shutdown()
    }
}
