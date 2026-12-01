package com.allenxr.cinderwatchxr.content

import android.util.Log
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * True Native Stereoscopic 3D Volumetric Tabletop Diorama for Cinderwatch XR.
 *
 * - Loads real Cinderwatch GLB biome islands, 12 tower levels, and 26 monsters/bosses via
 *   `Entity.loadSuspend("asset://...")` directly into PICO Spatial SDK 6.2.8 ECS.
 * - Zero WebView, zero 2D flat proxy — full native OLED resolution and locked 90 FPS.
 * - Every 3D tower pad carries native `CollisionComponent + InteractableComponent + HoverEffectComponent`
 *   for direct 3D Eye+Hand gaze highlight and single-pinch selection.
 */
internal class CinderwatchScene(
    private val scope: CoroutineScope,
    private val towerMounts: Map<TowerKind, List<TowerMountInfo>>,
    private val sim: CinderwatchSim,
) {
    companion object {
        private const val BASE_WORLD_SCALE = 0.029f // 36 world units -> ~1.04m physical 3D tabletop
        private const val DEFAULT_YAW = -45f
        private const val DEFAULT_PITCH = 22f
        private const val RANGE_SEGS = 28
        private const val SEL_SEGS = 14
        private const val ARROW_POOL = 24
        private const val SHELL_POOL = 10
        private const val BOLT_POOL = 18
        private const val PARTICLE_POOL = 36
        private const val WEATHER_COUNT = 18
        private const val FALL_DROPS = 10
        private const val BEACON_SPARKS = 6
    }

    val root: Entity = makeGroup("cinderwatch_volumetric_root")

    // Separate Pitch (outer tilt toward viewer) and Yaw (inner horizontal spin) -> ZERO sideways roll!
    private val pitchNode = makeGroup("diorama_pitch")
    private val turntable = makeGroup("diorama_turntable")
    private val islandPivot = makeGroup("island_pivot")
    private val entitiesLayer = makeGroup("entities_layer")
    private val vfxLayer = makeGroup("vfx_layer")
    private val padColliderLayer = makeGroup("pad_colliders")

    // Turntable interactive state (smoothly damped)
    var targetYawDeg: Float = DEFAULT_YAW
    var targetPitchDeg: Float = DEFAULT_PITCH
    var targetZoom: Float = 1.0f
    private var curYawDeg: Float = DEFAULT_YAW
    private var curPitchDeg: Float = DEFAULT_PITCH
    private var curZoom: Float = 1.0f

    // Real 3D Lighting rig (2 DirectionalLights: cool moonlight + warm Keep firelight rim -> locked 90 FPS!)
    private val moonLightEntity = makeGroup("moon_light")
    private val fillLightEntity = makeGroup("fill_light")

    // Active biome mesh
    private var currentBiomeEntity: Entity? = null
    private var biomeLoadSeq = 0

    // Interactive 3D pad registry (entity -> padId)
    private val padEntityToId = HashMap<Entity, Int>()
    private val padMarkers = mutableListOf<Entity>()
    private val padColliders = mutableListOf<Entity>()

    // Active 3D towers, monsters, footmen
    private data class TowerVisual(
        val holder: Entity,
        var model: Entity?,
        val flame: Entity?,
        var levelLoaded: Int,
        var loadSeq: Int,
    )
    private val towerVisuals = HashMap<Int, TowerVisual>()
    private val monsterVisuals = HashMap<Int, Entity>()
    private val monsterTypeById = HashMap<Int, String>()
    private val footmanVisuals = HashMap<Int, Entity>()

    // Unit GLB entity pool (recycles loaded GLBs with zero allocation & zero re-I/O!)
    private val unitPool = HashMap<String, ArrayDeque<Entity>>()

    // Shared primitive meshes & glowing additive materials (toGlobal() so they persist beyond SpatialView.initial!)
    private val unitBoxMesh = MeshResource.createBox(Vector3(1f, 1f, 1f)).apply { toGlobal() }
    private val unitSphereMesh = MeshResource.createSphere(0.5f).apply { toGlobal() }
    private val padGoldMat = unlitAdd(0xE8B04A).apply { toGlobal() }
    private val selGoldMat = unlitAdd(0xFFD970).apply { toGlobal() }
    private val rangeRingMat = unlitAdd(0xFFAA44).apply { toGlobal() }
    private val flameOuterMat = unlitAdd(0xFF6A1A).apply { toGlobal() }
    private val flameInnerMat = unlitAdd(0xFFD866).apply { toGlobal() }
    private val arrowMat = unlitAdd(0xFF9C38).apply { toGlobal() }
    private val shellMat = unlitOpaque(0x282A32).apply { toGlobal() }
    private val boltMat = unlitAdd(0x78D8FF).apply { toGlobal() }
    private val weatherMat = unlitAdd(0xFFE0B0).apply { toGlobal() }
    private val fallMat = unlitAdd(0x90B8E8).apply { toGlobal() }
    private val sparkMat = unlitAdd(0xFF9E3D).apply { toGlobal() }
    private val debrisWarmMat = unlitAdd(0xFF9638).apply { toGlobal() }
    private val debrisGoldMat = unlitAdd(0xFFE055).apply { toGlobal() }
    private val debrisStoneMat = unlitOpaque(0x9A8E7C).apply { toGlobal() }

    // Selection & attack range rings
    private val selSegments = mutableListOf<Entity>()
    private val rangeSegments = mutableListOf<Entity>()

    // Keep beacon flames & rising sparks
    private val beaconFlameOuter = makeGroup("beacon_flame_outer")
    private val beaconFlameInner = makeGroup("beacon_flame_inner")
    private val beaconSparks = mutableListOf<Entity>()

    // Waterfall / lavafall droplets & biome weather
    private val fallDrops = mutableListOf<Entity>()
    private val weatherMotes = mutableListOf<Entity>()
    private val weatherX = FloatArray(WEATHER_COUNT)
    private val weatherY = FloatArray(WEATHER_COUNT)
    private val weatherZ = FloatArray(WEATHER_COUNT)
    private val weatherPhase = FloatArray(WEATHER_COUNT)

    // Combat VFX pools + dirty tracking (zero redundant native transform writes on hidden items!)
    private val arrowPool = mutableListOf<Entity>()
    private val shellPool = mutableListOf<Entity>()
    private val boltPool = mutableListOf<Entity>()
    private val particlePool = mutableListOf<Entity>()
    private var prevArrowCount = ARROW_POOL
    private var prevShellCount = SHELL_POOL
    private var prevBoltCount = BOLT_POOL
    private var prevParticleCount = PARTICLE_POOL
    private var prevSelVisible = true

    private var clockSec = 0f

    init {
        root.transform.setPosition(Vector3(0f, -0.04f, 0f))
        root.addChild(pitchNode)
        pitchNode.addChild(turntable)
        turntable.transform.setScaleVector(Vector3(BASE_WORLD_SCALE))
        turntable.addChild(islandPivot)
        islandPivot.addChild(entitiesLayer)
        islandPivot.addChild(vfxLayer)
        islandPivot.addChild(padColliderLayer)

        // Base turntable drag collider underneath the island so pinching/dragging empty ground rotates cleanly
        val baseDrag = makeGroup("diorama_base_drag").apply {
            transform.setPosition(Vector3(0f, -2.0f, 0f))
            components.set(
                CollisionComponent(
                    collisionShape = listOf(ShapeResource.createBox(Vector3(36f, 2.2f, 36f))),
                    physicsMaterial = PhysicsMaterialResource(),
                )
            )
            components.set(InteractableComponent())
        }
        islandPivot.addChild(baseDrag)

        // Cool moonlit key + warm orange Keep-beacon firelight directional bounce (zero PointLight overhead -> 90 FPS!)
        moonLightEntity.transform.setEulerAngles(EulerAngles(-46f, 145f, 0f))
        moonLightEntity.components.set(DirectionalLightComponent(rgbColor(0x98B4F2), 1.30f, false))
        root.addChild(moonLightEntity)

        fillLightEntity.transform.setEulerAngles(EulerAngles(-28f, -35f, 0f))
        fillLightEntity.components.set(DirectionalLightComponent(rgbColor(0xFF9C48), 0.72f, false))
        root.addChild(fillLightEntity)

        // Keep beacon 3D flame meshes
        beaconFlameOuter.components.set(ModelComponent(unitSphereMesh, flameOuterMat))
        beaconFlameInner.components.set(ModelComponent(unitSphereMesh, flameInnerMat))
        vfxLayer.addChild(beaconFlameOuter)
        vfxLayer.addChild(beaconFlameInner)

        repeat(BEACON_SPARKS) { i ->
            val sp = makeGroup("bspark_$i").apply {
                components.set(ModelComponent(unitBoxMesh, sparkMat))
                transform.setScaleVector(Vector3(0.001f))
            }
            vfxLayer.addChild(sp)
            beaconSparks.add(sp)
        }

        // Selection & range rings
        repeat(SEL_SEGS) { i ->
            val seg = makeGroup("sel_seg_$i").apply {
                components.set(ModelComponent(unitBoxMesh, selGoldMat))
                transform.setScaleVector(Vector3(0.001f))
            }
            vfxLayer.addChild(seg)
            selSegments.add(seg)
        }
        repeat(RANGE_SEGS) { i ->
            val seg = makeGroup("rng_seg_$i").apply {
                components.set(ModelComponent(unitBoxMesh, rangeRingMat))
                transform.setScaleVector(Vector3(0.001f))
            }
            vfxLayer.addChild(seg)
            rangeSegments.add(seg)
        }

        // Waterfall/lavafall droplets
        repeat(FALL_DROPS) { i ->
            val d = makeGroup("fall_$i").apply {
                components.set(ModelComponent(unitBoxMesh, fallMat))
                transform.setScaleVector(Vector3(0.001f))
            }
            vfxLayer.addChild(d)
            fallDrops.add(d)
        }

        // 3D Biome weather motes
        val rng = Random(99)
        repeat(WEATHER_COUNT) { i ->
            weatherX[i] = (rng.nextFloat() * 2f - 1f) * 16.5f
            weatherY[i] = 0.8f + rng.nextFloat() * 9.5f
            weatherZ[i] = (rng.nextFloat() * 2f - 1f) * 16.5f
            weatherPhase[i] = rng.nextFloat() * (2f * PI.toFloat())
            val m = makeGroup("wx_$i").apply {
                components.set(ModelComponent(unitBoxMesh, weatherMat))
                transform.setScaleVector(Vector3(0.14f))
            }
            vfxLayer.addChild(m)
            weatherMotes.add(m)
        }

        // Combat VFX pools
        repeat(ARROW_POOL) { i ->
            val e = makeGroup("arrow_$i").apply {
                components.set(ModelComponent(unitBoxMesh, arrowMat))
                transform.setScaleVector(Vector3(0.001f))
            }
            vfxLayer.addChild(e)
            arrowPool.add(e)
        }
        repeat(SHELL_POOL) { i ->
            val e = makeGroup("shell_$i").apply {
                components.set(ModelComponent(unitSphereMesh, shellMat))
                transform.setScaleVector(Vector3(0.001f))
            }
            vfxLayer.addChild(e)
            shellPool.add(e)
        }
        repeat(BOLT_POOL) { i ->
            val e = makeGroup("bolt_$i").apply {
                components.set(ModelComponent(unitBoxMesh, boltMat))
                transform.setScaleVector(Vector3(0.001f))
            }
            vfxLayer.addChild(e)
            boltPool.add(e)
        }
        repeat(PARTICLE_POOL) { i ->
            val mat = when {
                i % 5 == 0 -> debrisGoldMat
                i % 3 == 0 -> debrisStoneMat
                else -> debrisWarmMat
            }
            val e = makeGroup("pt_$i").apply {
                components.set(ModelComponent(unitBoxMesh, mat))
                transform.setScaleVector(Vector3(0.001f))
            }
            vfxLayer.addChild(e)
            particlePool.add(e)
        }

        // Wire simulation callbacks
        sim.onBiomeSwapped = { b -> onBiomeSwapped(b) }
        sim.onTowerSpawnedOrUpgraded = { t -> onTowerChanged(t) }
        sim.onTowerRemoved = { id -> onTowerRemoved(id) }
        sim.onMonsterSpawned = { m -> onMonsterSpawned(m) }
        sim.onMonsterRemoved = { id -> onMonsterRemoved(id) }
        sim.onFootmanSpawned = { f -> onFootmanSpawned(f) }
        sim.onFootmanRemoved = { id -> onFootmanRemoved(id) }
    }

    fun resetCameraView() {
        targetYawDeg = DEFAULT_YAW
        targetPitchDeg = DEFAULT_PITCH
        targetZoom = 1.0f
    }

    fun adjustZoom(factor: Float) {
        targetZoom = (targetZoom * factor).coerceIn(0.68f, 1.85f)
    }

    fun resolveTappedPadId(tappedEntity: Entity?): Int {
        var cur = tappedEntity
        while (cur != null) {
            val id = padEntityToId[cur]
            if (id != null) return id
            cur = cur.getParent()
        }
        return -1
    }

    private fun onBiomeSwapped(biome: BiomeSpec) {
        val seq = ++biomeLoadSeq

        // Update 3D lighting & weather palette to match this biome (set ONCE per biome -> zero per-frame rebuilds!)
        moonLightEntity.components.set(
            DirectionalLightComponent(rgbColor(biome.moonColor), (biome.moonIntensity * 0.88f).coerceIn(1.1f, 1.48f), false)
        )
        val warmFill = if (biome.key == "frost") 0xFFB068 else 0xFF9844
        fillLightEntity.components.set(
            DirectionalLightComponent(rgbColor(warmFill), 0.68f, false)
        )
        val (wxColor, flColor) = when (biome.key) {
            "frost" -> 0xDCEEFF to 0x9AD2FF
            "fen" -> 0xA8FF68 to 0x62B892
            "ember" -> 0xFF7B28 to 0xFF6B1A
            "dunes" -> 0xF0CA86 to 0x88C8E0
            else -> 0xC8D4EE to 0x86B6E8
        }
        weatherMat.setBaseColor(rgbColor(wxColor))
        fallMat.setBaseColor(rgbColor(flColor))

        // Rebuild interactive 3D pad colliders & golden empty-pad beacon markers
        padColliders.forEach { runCatching { it.destroy() } }
        padColliders.clear()
        padMarkers.forEach { runCatching { it.destroy() } }
        padMarkers.clear()
        padEntityToId.clear()

        for (pad in biome.pads) {
            val hit = makeGroup("pad_${pad.id}").apply {
                transform.setPosition(Vector3(pad.x, pad.y + 0.55f, pad.z))
                components.set(
                    CollisionComponent(
                        collisionShape = listOf(ShapeResource.createSphere(1.8f)),
                        physicsMaterial = PhysicsMaterialResource(),
                    )
                )
                components.set(InteractableComponent())
                components.set(HoverEffectComponent())
            }
            padColliderLayer.addChild(hit)
            padColliders.add(hit)
            padEntityToId[hit] = pad.id

            // Delicate floating golden crystal beacon pin above each empty stone pad (never hides the stone pad!)
            val marker = makeGroup("pad_mark_${pad.id}").apply {
                transform.setPosition(Vector3(pad.x, pad.y + 0.65f, pad.z))
                components.set(ModelComponent(unitBoxMesh, padGoldMat))
                transform.setScaleVector(Vector3(0.24f, 0.42f, 0.24f))
            }
            vfxLayer.addChild(marker)
            padMarkers.add(marker)
        }

        // Swap biome GLB asynchronously off the main thread
        currentBiomeEntity?.let { old ->
            runCatching { old.destroy() }
        }
        currentBiomeEntity = null

        scope.launch {
            try {
                val loaded = Entity.loadSuspend("asset://${biome.glbAsset}")
                if (seq != biomeLoadSeq) {
                    runCatching { loaded.destroy() }
                    return@launch
                }
                loaded.setName("biome_mesh_${biome.key}")
                islandPivot.addChild(loaded)
                currentBiomeEntity = loaded
                Log.i(LOG_TAG, "Loaded 3D biome GLB: ${biome.glbAsset}")
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to load biome GLB ${biome.glbAsset}", e)
            }
        }
    }

    private fun onTowerChanged(tower: SimTower) {
        val existing = towerVisuals[tower.id]
        val holder = existing?.holder ?: makeGroup("tower_${tower.id}").apply {
            transform.setPosition(Vector3(tower.pad.x, tower.pad.y, tower.pad.z))
            transform.setEulerAngles(EulerAngles(0f, tower.pad.face * RAD_TO_DEG, 0f))
            entitiesLayer.addChild(this)
        }
        val mount = towerMounts[tower.kind]?.getOrNull(tower.level)
        val flame = existing?.flame ?: makeGroup("tflame_${tower.id}").apply {
            components.set(ModelComponent(unitSphereMesh, if (tower.kind == TowerKind.SPIRE) boltMat else flameOuterMat))
            holder.addChild(this)
        }
        val fp = mount?.flame ?: mount?.lightAt ?: Vec3Data(0f, 2.3f, 0f)
        flame.transform.setPosition(Vector3(fp.x, fp.y + 0.12f, fp.z))
        flame.transform.setScaleVector(Vector3(mount?.flameSize ?: 0.35f))

        existing?.model?.let { old ->
            runCatching { old.destroy() }
        }
        val nextSeq = (existing?.loadSeq ?: 0) + 1
        val vis = TowerVisual(holder, null, flame, tower.level, nextSeq)
        towerVisuals[tower.id] = vis

        val glbPath = mount?.glbAsset ?: "cinderwatch3d/towers/${tower.kind.key}_${tower.level}.glb"
        scope.launch {
            try {
                val model = Entity.loadSuspend("asset://$glbPath")
                val cur = towerVisuals[tower.id]
                if (cur == null || cur.loadSeq != nextSeq) {
                    runCatching { model.destroy() }
                    return@launch
                }
                holder.addChild(model)
                cur.model = model
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to load tower GLB $glbPath", e)
            }
        }
    }

    private fun onTowerRemoved(towerId: Int) {
        val vis = towerVisuals.remove(towerId) ?: return
        runCatching { vis.holder.destroy() }
    }

    private fun acquireUnitEntity(type: String, onReady: (Entity) -> Unit) {
        val pool = unitPool.getOrPut(type) { ArrayDeque() }
        val recycled = pool.removeFirstOrNull()
        if (recycled != null) {
            recycled.enabled = true
            onReady(recycled)
            return
        }
        scope.launch {
            try {
                val loaded = Entity.loadSuspend("asset://cinderwatch3d/units/$type.glb")
                loaded.setName("unit_$type")
                entitiesLayer.addChild(loaded)
                onReady(loaded)
            } catch (e: Exception) {
                Log.e(LOG_TAG, "Failed to load unit GLB $type.glb", e)
            }
        }
    }

    private fun recycleUnitEntity(type: String, entity: Entity) {
        entity.enabled = false
        entity.transform.setScaleVector(Vector3(0.0001f))
        unitPool.getOrPut(type) { ArrayDeque() }.addLast(entity)
    }

    private fun onMonsterSpawned(m: SimMonster) {
        monsterTypeById[m.id] = m.def.type
        acquireUnitEntity(m.def.type) { ent ->
            if (m.dead || !monsterTypeById.containsKey(m.id)) {
                recycleUnitEntity(m.def.type, ent)
                return@acquireUnitEntity
            }
            ent.transform.setPosition(Vector3(m.x, m.y, m.z))
            ent.transform.setScaleVector(Vector3(m.def.scale))
            monsterVisuals[m.id] = ent
        }
    }

    private fun onMonsterRemoved(id: Int) {
        val type = monsterTypeById.remove(id)
        val ent = monsterVisuals.remove(id)
        if (ent != null && type != null) {
            recycleUnitEntity(type, ent)
        }
    }

    private fun onFootmanSpawned(f: SimFootman) {
        acquireUnitEntity("footman") { ent ->
            if (f.dead || sim.footmen.none { it.id == f.id }) {
                recycleUnitEntity("footman", ent)
                return@acquireUnitEntity
            }
            ent.transform.setPosition(Vector3(f.x, f.y, f.z))
            ent.transform.setScaleVector(Vector3(0.95f))
            footmanVisuals[f.id] = ent
        }
    }

    private fun onFootmanRemoved(id: Int) {
        val ent = footmanVisuals.remove(id) ?: return
        recycleUnitEntity("footman", ent)
    }

    fun syncFrame(dt: Float) {
        clockSec += dt

        // 1. Smoothly damp turntable rotation, tilt pitch, zoom, and battle tremor
        val dampK = (1f - kotlin.math.exp(-dt * 10f)).coerceIn(0f, 1f)
        curYawDeg += (targetYawDeg - curYawDeg) * dampK
        curPitchDeg += (targetPitchDeg - curPitchDeg) * dampK
        curZoom += (targetZoom - curZoom) * dampK

        val shakeX = if (sim.islandShake > 0.01f) sin(clockSec * 57f) * 0.012f * sim.islandShake else 0f
        val shakeY = if (sim.islandShake > 0.01f) cos(clockSec * 63f) * 0.008f * sim.islandShake else 0f
        pitchNode.transform.setPosition(Vector3(shakeX, shakeY, 0f))
        pitchNode.transform.setEulerAngles(EulerAngles(curPitchDeg, 0f, 0f))
        turntable.transform.setEulerAngles(EulerAngles(0f, curYawDeg, 0f))
        turntable.transform.setScaleVector(Vector3(BASE_WORLD_SCALE * curZoom))

        // 2. Dramatic 3D island crumble & rise animation
        when (sim.phase) {
            GamePhase.CRUMBLE -> {
                val u = (sim.phaseT / 1.55f).coerceIn(0f, 1f)
                val dropY = -18f * u * u
                islandPivot.transform.setPosition(Vector3(0f, dropY, 0f))
                islandPivot.transform.setEulerAngles(EulerAngles(u * 14f, u * 22f, u * -8f))
            }
            GamePhase.RISE -> {
                val u = (sim.phaseT / 1.55f).coerceIn(0f, 1f)
                val inv = 1f - u
                val ease = inv * inv * inv
                islandPivot.transform.setPosition(Vector3(0f, -16f * ease, 0f))
                islandPivot.transform.setEulerAngles(EulerAngles(-10f * ease, -24f * ease, 6f * ease))
            }
            else -> {
                // Gentle floating hover breathing when active
                val bob = sin(clockSec * 1.1f) * 0.12f
                islandPivot.transform.setPosition(Vector3(0f, bob, 0f))
                islandPivot.transform.setEulerAngles(EulerAngles(0f, 0f, 0f))
            }
        }

        // 3. Flickering Keep Beacon 3D fire (transform-only animation -> zero PointLight rebuild cost!)
        val b = sim.biome.beacon
        val liveBeacon = if (sim.phase == GamePhase.DEFEAT) 0f else (0.45f + 0.55f * (sim.lives / 20f))
        val flick = 0.86f + 0.14f * sin(clockSec * 13.7f) + 0.08f * sin(clockSec * 29.3f)
        val bScale = (1.28f * liveBeacon * flick).coerceAtLeast(0.001f)
        beaconFlameOuter.transform.setPosition(Vector3(b.x, b.y + 0.62f * liveBeacon, b.z))
        beaconFlameOuter.transform.setScaleVector(Vector3(bScale * 0.85f, bScale * 1.65f, bScale * 0.85f))
        beaconFlameInner.transform.setPosition(Vector3(b.x, b.y + 0.48f * liveBeacon, b.z))
        beaconFlameInner.transform.setScaleVector(Vector3(bScale * 0.48f, bScale * 1.0f, bScale * 0.48f))

        // Beacon rising ember sparks
        for (i in 0 until BEACON_SPARKS) {
            val cyc = (clockSec * (0.45f + (i % 4) * 0.12f) + i * 0.19f) % 1f
            val ang = clockSec * 1.8f + i * 1.7f
            val r = 0.25f + cyc * 0.85f
            val s = (1f - cyc) * 0.18f * liveBeacon
            beaconSparks[i].transform.setPosition(Vector3(b.x + cos(ang) * r, b.y + 0.3f + cyc * 3.8f, b.z + sin(ang) * r))
            beaconSparks[i].transform.setScaleVector(Vector3(s.coerceAtLeast(0.001f)))
        }

        // 4. Empty pad delicate floating golden beacon pins + selected pad ring & terrain-hugging 3D attack range ring
        val occupiedPads = sim.towers.map { it.pad.id }.toSet()
        for (i in padMarkers.indices) {
            val pad = sim.biome.pads.getOrNull(i) ?: continue
            val isEmpty = pad.id !in occupiedPads && sim.phase == GamePhase.PLAY
            if (isEmpty) {
                val bob = sin(clockSec * 3.0f + i * 1.1f) * 0.14f
                padMarkers[i].transform.setPosition(Vector3(pad.x, pad.y + 0.72f + bob, pad.z))
                padMarkers[i].transform.setEulerAngles(EulerAngles(35f, clockSec * 48f + i * 37f, 45f))
                padMarkers[i].transform.setScaleVector(Vector3(0.26f, 0.26f, 0.26f))
            } else {
                padMarkers[i].transform.setScaleVector(Vector3(0.0001f))
            }
        }

        val selPad = sim.biome.pads.getOrNull(sim.selectedPadId)
        if (selPad != null && sim.phase == GamePhase.PLAY) {
            prevSelVisible = true
            val selTower = sim.towers.firstOrNull { it.pad.id == selPad.id && it.alive }
            val rangeR = selTower?.range ?: sim.previewKind.range[0]
            val pulse = 1.0f + 0.06f * sin(clockSec * 6f)
            for (i in 0 until SEL_SEGS) {
                val a = i.toFloat() / SEL_SEGS * (2f * PI.toFloat())
                val rx = selPad.x + cos(a) * 1.65f * pulse
                val rz = selPad.z + sin(a) * 1.65f * pulse
                selSegments[i].transform.setPosition(Vector3(rx, selPad.y + 0.18f, rz))
                selSegments[i].transform.setEulerAngles(EulerAngles(0f, -a * RAD_TO_DEG, 0f))
                selSegments[i].transform.setScaleVector(Vector3(0.16f, 0.10f, 0.56f))
            }
            for (i in 0 until RANGE_SEGS) {
                val a = i.toFloat() / RANGE_SEGS * (2f * PI.toFloat())
                val rx = selPad.x + cos(a) * rangeR
                val rz = selPad.z + sin(a) * rangeR
                val ry = sim.biome.heightAt(rx, rz) + 0.24f
                val arcLen = (2f * PI.toFloat() * rangeR / RANGE_SEGS) * 0.72f
                rangeSegments[i].transform.setPosition(Vector3(rx, ry, rz))
                rangeSegments[i].transform.setEulerAngles(EulerAngles(0f, -a * RAD_TO_DEG, 0f))
                rangeSegments[i].transform.setScaleVector(Vector3(0.12f, 0.07f, arcLen))
            }
        } else if (prevSelVisible) {
            prevSelVisible = false
            for (seg in selSegments) seg.transform.setScaleVector(Vector3(0.0001f))
            for (seg in rangeSegments) seg.transform.setScaleVector(Vector3(0.0001f))
        }

        // 5. Update 3D Towers (construction rise animation + brazier flicker)
        for (t in sim.towers) {
            val vis = towerVisuals[t.id] ?: continue
            val p = t.buildProgress.coerceIn(0.05f, 1f)
            val ease = 1f - (1f - p) * (1f - p)
            vis.holder.transform.setScaleVector(Vector3(0.75f + 0.25f * ease, ease, 0.75f + 0.25f * ease))
            vis.flame?.let { fl ->
                val fScale = if (p > 0.85f && t.frozenT <= 0f) (0.34f + 0.09f * sin(clockSec * 16f + t.id)) else 0.001f
                fl.transform.setScaleVector(Vector3(fScale, fScale * 1.6f, fScale))
            }
        }

        // 6. Update 3D Monsters & Footmen (smooth walk bob + stride roll)
        for (m in sim.monsters) {
            val ent = monsterVisuals[m.id] ?: continue
            val bob = if (m.def.fly) 0f else abs(sin(m.animPhase)) * 0.14f * m.def.scale
            val roll = if (m.def.fly) sin(m.animPhase) * 9f else sin(m.animPhase) * 6.5f
            val hitScale = if (m.hitFlashT > 0f) 1.15f else 1.0f
            ent.transform.setPosition(Vector3(m.x, m.y + bob, m.z))
            ent.transform.setEulerAngles(EulerAngles(0f, m.yaw * RAD_TO_DEG, roll))
            ent.transform.setScaleVector(Vector3(m.def.scale * hitScale))
        }
        for (f in sim.footmen) {
            val ent = footmanVisuals[f.id] ?: continue
            val bob = abs(sin(f.animPhase)) * 0.09f
            ent.transform.setPosition(Vector3(f.x, f.y + bob, f.z))
            ent.transform.setEulerAngles(EulerAngles(0f, f.yaw * RAD_TO_DEG, sin(f.animPhase) * 5f))
            ent.transform.setScaleVector(Vector3(0.95f))
        }

        // 7. Update 3D Waterfall / Lavafall droplets
        val fall = sim.biome.fallAt
        if (fall != null && sim.biome.spray != "none" && sim.phase == GamePhase.PLAY) {
            val ax = abs(fall.oz)
            val az = abs(fall.ox)
            for (i in 0 until FALL_DROPS) {
                val cyc = (clockSec * 0.85f + i.toFloat() / FALL_DROPS) % 1f
                val tau = cyc * 1.28f
                val out = fall.ext + fall.v0 * tau
                val sd = (((i * 37) % 100) / 50f - 1f) * fall.w * 0.78f
                val fx = fall.x + fall.ox * out + ax * sd
                val fy = fall.y - 4.5f * tau * tau
                val fz = fall.z + fall.oz * out + az * sd
                val sz = (0.14f + 0.16f * (1f - cyc))
                fallDrops[i].transform.setPosition(Vector3(fx, fy, fz))
                fallDrops[i].transform.setScaleVector(Vector3(sz, sz * 2.6f, sz))
            }
        } else {
            for (d in fallDrops) d.transform.setScaleVector(Vector3(0.0001f))
        }

        // 8. Update 3D Biome Weather (snow / fireflies / volcanic embers / sand / dust)
        val bioKey = sim.biome.key
        for (i in 0 until WEATHER_COUNT) {
            val ph = weatherPhase[i]
            when (bioKey) {
                "frost" -> {
                    weatherY[i] -= dt * 1.9f
                    if (weatherY[i] < -1.5f) weatherY[i] = 10.5f
                    val wx = weatherX[i] + sin(clockSec * 1.4f + ph) * 0.9f
                    val wz = weatherZ[i] + cos(clockSec * 1.1f + ph) * 0.6f
                    weatherMotes[i].transform.setPosition(Vector3(wx, weatherY[i], wz))
                    weatherMotes[i].transform.setScaleVector(Vector3(0.14f))
                }
                "fen" -> {
                    val wy = 1.0f + (i % 5) * 0.75f + sin(clockSec * 1.7f + ph) * 0.55f
                    val wx = weatherX[i] + sin(clockSec * 0.8f + ph) * 1.4f
                    val wz = weatherZ[i] + cos(clockSec * 0.9f + ph) * 1.4f
                    val pulse = (0.09f + 0.10f * (0.5f + 0.5f * sin(clockSec * 4.5f + ph)))
                    weatherMotes[i].transform.setPosition(Vector3(wx, wy, wz))
                    weatherMotes[i].transform.setScaleVector(Vector3(pulse))
                }
                "ember" -> {
                    weatherY[i] += dt * 1.75f
                    if (weatherY[i] > 11f) weatherY[i] = 0.2f
                    val wx = weatherX[i] + sin(clockSec * 2.1f + ph) * 0.8f
                    val wz = weatherZ[i] + cos(clockSec * 1.6f + ph) * 0.8f
                    weatherMotes[i].transform.setPosition(Vector3(wx, weatherY[i], wz))
                    weatherMotes[i].transform.setScaleVector(Vector3(0.13f))
                }
                else -> {
                    weatherX[i] += dt * (if (bioKey == "dunes") 2.6f else 0.7f)
                    if (weatherX[i] > 17f) weatherX[i] = -17f
                    val wy = weatherY[i] + sin(clockSec * 1.2f + ph) * 0.35f
                    weatherMotes[i].transform.setPosition(Vector3(weatherX[i], wy, weatherZ[i]))
                    weatherMotes[i].transform.setScaleVector(Vector3(0.10f))
                }
            }
        }

        // 9. Update 3D Projectiles, Chain Lightning Bolts, and Burst/Coin Particles (only touch active/newly-hidden slots!)
        val aCount = sim.arrows.size.coerceAtMost(ARROW_POOL)
        for (i in 0 until aCount) {
            val a = sim.arrows[i]
            val yaw = atan2(a.tx - a.sx, a.tz - a.sz) * RAD_TO_DEG
            arrowPool[i].transform.setPosition(Vector3(a.x, a.y, a.z))
            arrowPool[i].transform.setEulerAngles(EulerAngles(0f, yaw, 0f))
            arrowPool[i].transform.setScaleVector(Vector3(0.10f, 0.10f, 0.72f))
        }
        for (i in aCount until prevArrowCount) arrowPool[i].transform.setScaleVector(Vector3(0.0001f))
        prevArrowCount = aCount

        val sCount = sim.shells.size.coerceAtMost(SHELL_POOL)
        for (i in 0 until sCount) {
            val s = sim.shells[i]
            shellPool[i].transform.setPosition(Vector3(s.x, s.y, s.z))
            shellPool[i].transform.setScaleVector(Vector3(0.42f))
        }
        for (i in sCount until prevShellCount) shellPool[i].transform.setScaleVector(Vector3(0.0001f))
        prevShellCount = sCount

        var boltIdx = 0
        for (b in sim.bolts) {
            for (k in 0 until b.points.size - 1) {
                if (boltIdx >= BOLT_POOL) break
                val p0 = b.points[k]
                val p1 = b.points[k + 1]
                val mx = (p0.x + p1.x) * 0.5f
                val my = (p0.y + p1.y) * 0.5f
                val mz = (p0.z + p1.z) * 0.5f
                val dx = p1.x - p0.x
                val dy = p1.y - p0.y
                val dz = p1.z - p0.z
                val len = hypot(hypot(dx, dz), dy).coerceAtLeast(0.1f)
                val yaw = atan2(dx, dz) * RAD_TO_DEG
                val pitch = -atan2(dy, hypot(dx, dz)) * RAD_TO_DEG
                val thick = 0.14f * (b.life / 0.24f).coerceIn(0.2f, 1f)
                boltPool[boltIdx].transform.setPosition(Vector3(mx, my, mz))
                boltPool[boltIdx].transform.setEulerAngles(EulerAngles(pitch, yaw, 0f))
                boltPool[boltIdx].transform.setScaleVector(Vector3(thick, thick, len))
                boltIdx++
            }
        }
        for (i in boltIdx until prevBoltCount) boltPool[i].transform.setScaleVector(Vector3(0.0001f))
        prevBoltCount = boltIdx

        val pCount = sim.particles.size.coerceAtMost(PARTICLE_POOL)
        for (i in 0 until pCount) {
            val p = sim.particles[i]
            val u = (p.life / p.maxLife).coerceIn(0f, 1f)
            val s = p.size * (0.35f + 0.9f * u)
            particlePool[i].transform.setPosition(Vector3(p.x, p.y, p.z))
            particlePool[i].transform.setScaleVector(Vector3(s))
        }
        for (i in pCount until prevParticleCount) particlePool[i].transform.setScaleVector(Vector3(0.0001f))
        prevParticleCount = pCount
    }

    fun destroy() {
        unitPool.values.forEach { q -> q.forEach { runCatching { it.destroy() } } }
        unitPool.clear()
        runCatching { root.destroy() }
        listOf(
            unitBoxMesh, unitSphereMesh, padGoldMat, selGoldMat, rangeRingMat,
            flameOuterMat, flameInnerMat, arrowMat, shellMat, boltMat,
            weatherMat, fallMat, sparkMat, debrisWarmMat, debrisGoldMat, debrisStoneMat,
        ).forEach { runCatching { it.close() } }
    }
}

private val Entity.transform: TransformComponent
    get() = checkNotNull(components[TransformComponent::class.java])

private fun makeGroup(name: String) = Entity().apply {
    setName(name)
    components.set(TransformComponent())
}

private fun rgbColor(rgb: Int) = Color4(
    ((rgb shr 16) and 255) / 255f,
    ((rgb shr 8) and 255) / 255f,
    (rgb and 255) / 255f,
    1f,
)

private fun unlitOpaque(rgb: Int) = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
    setBaseColor(rgbColor(rgb))
    setApplyToneMapping(false)
}

private fun unlitAdd(rgb: Int) = UnlitMaterial.create(BlendingMode.ADD).apply {
    setBaseColor(rgbColor(rgb))
    setDepthWrite(false)
    setApplyToneMapping(false)
}
