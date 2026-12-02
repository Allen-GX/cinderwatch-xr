package com.allenxr.cinderwatchxr.content

import android.util.Log
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.DynamicShadowComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EnvironmentLightingSettingsComponent
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.LookAtComponent
import com.pico.spatial.core.ecs.LookAtForwardDirection
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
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
 * True Native Stereoscopic 3D Volumetric Tabletop Diorama for Cinderwatch XR (90 FPS locked).
 *
 * - Horizontally oriented facing the user (`FIXED_YAW = -90°`, strictly level `FIXED_PITCH = 0°`) so the
 *   monster spawn cave (`x = -14.5`) always sits at the farthest back edge (`-Z`) of the Volume.
 * - Supports smooth two-hand pinch scale (`adjustZoom`) with zero accidental single-hand map rotation.
 * - Positions two native 3D Compose UI panel owners (declared with Spatial Accessibility in `CinderwatchSpatialView.kt`):
 *   1. `TopFarHud`: Combined Info Bar + Control Toolbar anchored at the farthest-back top edge of the Volume,
 *      spherically billboarded toward the viewer via `LookAtComponent`.
 *   2. `PadFloatMenu`: Compact Build/Upgrade/Frenzy/Sell card floating directly above the tapped 3D pad or tower.
 */
internal class CinderwatchScene(
    private val scope: CoroutineScope,
    private val towerMounts: Map<TowerKind, List<TowerMountInfo>>,
    private val sim: CinderwatchSim,
) {
    companion object {
        private const val BASE_WORLD_SCALE = 0.0285f // 36 units -> ~1.03m horizontal square diorama
        private const val FIXED_YAW_DEG = -90f       // Cave (-X) -> farthest back (-Z); island squarely faces user
        private const val FIXED_PITCH_DEG = 0f       // Strictly level / horizontal parallel to real floor
        private const val ROOT_Y = -0.22f            // Slab bottom hugs CaptionBar (~3.5cm margin) with zero wasted void
        private const val RANGE_SEGS = 28
        private const val SEL_SEGS = 14
        private const val ARROW_POOL = 24
        private const val SHELL_POOL = 10
        private const val BOLT_POOL = 18
        private const val PARTICLE_POOL = 36
        private const val HP_BAR_POOL = 28
        private const val WEATHER_COUNT = 18
        private const val FALL_DROPS = 10
        private const val BEACON_SPARKS = 6
    }

    val root: Entity = makeGroup("cinderwatch_volumetric_root")

    // Fixed horizontal tabletop orientation: outer pitchNode (X tilt) -> inner turntable (Y = -90°)
    private val pitchNode = makeGroup("diorama_pitch")
    private val turntable = makeGroup("diorama_turntable")
    private val islandPivot = makeGroup("island_pivot")
    private val entitiesLayer = makeGroup("entities_layer")
    private val vfxLayer = makeGroup("vfx_layer")
    private val padColliderLayer = makeGroup("pad_colliders")

    // Two-hand pinch zoom (smoothly damped)
    var targetZoom: Float = 1.0f
    private var curZoom: Float = 1.0f

    // 3D UI panel entity owners (declared in CinderwatchSpatialView.kt)
    private var topFarHudEntity: Entity? = null
    private var padFloatMenuEntity: Entity? = null

    // Real 3D Cinematic 3-Point Lighting Rig (Key with Dynamic Shadows + Cool Sky Fill + Warm Beacon Rim + Environment IBL)
    private val moonLightEntity = makeGroup("moon_light")
    private val fillLightEntity = makeGroup("fill_light")
    private val rimLightEntity = makeGroup("rim_light")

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
        val levelBadge: Entity,
        var levelLoaded: Int,
        var frenzyBadgeActive: Boolean,
        var loadSeq: Int,
    )
    private val towerVisuals = HashMap<Int, TowerVisual>()
    private val monsterVisuals = HashMap<Int, Entity>()
    private val monsterTypeById = HashMap<Int, String>()
    private val footmanVisuals = HashMap<Int, Entity>()

    // Unit GLB entity pool
    private val unitPool = HashMap<String, ArrayDeque<Entity>>()

    // Shared global primitive meshes & glowing additive materials
    private val unitBoxMesh = MeshResource.createBox(Vector3(1f, 1f, 1f)).apply { toGlobal() }
    private val unitSphereMesh = MeshResource.createSphere(0.5f).apply { toGlobal() }
    private val badgeBoxMesh = MeshResource.createBox(Vector3(1.22f, 0.50f, 0.02f)).apply { toGlobal() }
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
    private val hpBgMat = unlitOpaque(0x1A1012).apply { toGlobal() }
    private val hpFillMat = unlitOpaque(0xF02E24).apply { toGlobal() }

    // Pre-rendered crisp floating Lv.1..Lv.5 (+ Frenzy) 3D pill badges above every built tower
    private val badgeTextures = mutableListOf<TextureResource>()
    private val levelBadgeMats: List<UnlitMaterial> = buildLevelBadgeMaterials(false, badgeTextures)
    private val frenzyBadgeMats: List<UnlitMaterial> = buildLevelBadgeMaterials(true, badgeTextures)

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

    // Combat VFX pools + body-matched 3D monster HP bar pool + dirty tracking
    private data class HpBarSlot(val root: Entity, val bg: Entity, val fill: Entity)
    private val arrowPool = mutableListOf<Entity>()
    private val shellPool = mutableListOf<Entity>()
    private val boltPool = mutableListOf<Entity>()
    private val particlePool = mutableListOf<Entity>()
    private val hpBarPool = mutableListOf<HpBarSlot>()
    private var prevArrowCount = ARROW_POOL
    private var prevShellCount = SHELL_POOL
    private var prevBoltCount = BOLT_POOL
    private var prevParticleCount = PARTICLE_POOL
    private var prevHpBarCount = HP_BAR_POOL
    private var prevSelVisible = true

    private var clockSec = 0f

    init {
        root.transform.setPosition(Vector3(0f, ROOT_Y, 0f))
        root.addChild(pitchNode)
        pitchNode.transform.setEulerAngles(EulerAngles(FIXED_PITCH_DEG, 0f, 0f))
        pitchNode.addChild(turntable)
        turntable.transform.setEulerAngles(EulerAngles(0f, FIXED_YAW_DEG, 0f))
        turntable.transform.setScaleVector(Vector3(BASE_WORLD_SCALE))
        turntable.addChild(islandPivot)
        islandPivot.addChild(entitiesLayer)
        islandPivot.addChild(vfxLayer)
        islandPivot.addChild(padColliderLayer)

        // Rich IBL reflection weight so normal-mapped stone, metallic brass, and glossy water gleam at locked 90 FPS
        root.components.set(EnvironmentLightingSettingsComponent(1.08f))

        // 2-point cinematic directional rig (Golden/Moon Key + Cool Sky/Fire Fill, shadows off for locked 90 FPS stereo budget)
        moonLightEntity.transform.setEulerAngles(EulerAngles(-44f, 132f, 0f))
        moonLightEntity.components.set(DirectionalLightComponent(rgbColor(0xFFE0B4), 1.85f, false))
        root.addChild(moonLightEntity)

        fillLightEntity.transform.setEulerAngles(EulerAngles(-30f, -45f, 0f))
        fillLightEntity.components.set(DirectionalLightComponent(rgbColor(0x88B2FF), 0.85f, false))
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
        // Pooled full-3D billboarded red HP bars above monsters (sized dynamically to each monster/boss)
        repeat(HP_BAR_POOL) { i ->
            val barRoot = makeGroup("hp_root_$i").apply {
                transform.setScaleVector(Vector3(0.0001f))
                components.set(
                    LookAtComponent().apply {
                        setViewerAsTarget()
                        alignLocalUpToWorldUp = false
                        lookAtForwardDirection = LookAtForwardDirection.POSITIVE_Z
                    }
                )
            }
            val bg = makeGroup("hp_bg_$i").apply {
                components.set(ModelComponent(unitBoxMesh, hpBgMat))
                transform.setPosition(Vector3(0f, 0f, -0.025f))
            }
            val fill = makeGroup("hp_fill_$i").apply {
                components.set(ModelComponent(unitBoxMesh, hpFillMat))
                transform.setPosition(Vector3(0f, 0f, 0.025f))
            }
            barRoot.addChild(bg)
            barRoot.addChild(fill)
            vfxLayer.addChild(barRoot)
            hpBarPool.add(HpBarSlot(barRoot, bg, fill))
        }

        sim.onBiomeSwapped = { b -> onBiomeSwapped(b) }
        sim.onTowerSpawnedOrUpgraded = { t -> onTowerChanged(t) }
        sim.onTowerRemoved = { id -> onTowerRemoved(id) }
        sim.onMonsterSpawned = { m -> onMonsterSpawned(m) }
        sim.onMonsterRemoved = { id -> onMonsterRemoved(id) }
        sim.onFootmanSpawned = { f -> onFootmanSpawned(f) }
        sim.onFootmanRemoved = { id -> onFootmanRemoved(id) }
    }

    /**
     * Place the combined Info Bar + Control Toolbar at the farthest-back top edge of the Volume,
     * using full spherical LookAtComponent (both yaw + pitch tracking toward the viewer's eyes!).
     */
    fun attachTopFarHud(entity: Entity) {
        entity.setName("TopFarHudOwner")
        entity.transform.setPosition(Vector3(0f, 0.21f, -0.46f))
        entity.transform.setEulerAngles(EulerAngles(0f, 0f, 0f))
        entity.transform.setScaleVector(Vector3(1.06f))
        entity.components.set(
            LookAtComponent().apply {
                setViewerAsTarget()
                alignLocalUpToWorldUp = false
                lookAtForwardDirection = LookAtForwardDirection.POSITIVE_Z
            }
        )
        topFarHudEntity = entity
    }

    /**
     * When the 5-map dropdown expands, float TopFarHud cleanly above the center of the map
     * (`z = +0.04m, y = +0.19m`) — comfortable reading distance, not too close to the face, and above towers/bosses!
     */
    fun setMapMenuOpen(open: Boolean) {
        val ent = topFarHudEntity ?: return
        if (open) {
            ent.transform.setPosition(Vector3(0f, 0.19f, 0.04f))
            ent.transform.setScaleVector(Vector3(0.88f))
        } else {
            ent.transform.setPosition(Vector3(0f, 0.21f, -0.46f))
            ent.transform.setScaleVector(Vector3(1.06f))
        }
    }

    /**
     * Register the floating 3D pad build/upgrade mini-panel that tracks directly above any clicked 3D pad/tower.
     * Uses full spherical LookAtComponent (yaw + pitch) toward viewer; enabled=true for stable ROM accessibility.
     */
    fun attachPadFloatMenu(entity: Entity) {
        entity.setName("PadFloatMenuOwner")
        entity.transform.setPosition(Vector3(0f, -0.05f, -0.10f))
        entity.transform.setEulerAngles(EulerAngles(0f, 0f, 0f))
        entity.transform.setScaleVector(Vector3(0.86f))
        entity.components.set(
            LookAtComponent().apply {
                setViewerAsTarget()
                alignLocalUpToWorldUp = false
                lookAtForwardDirection = LookAtForwardDirection.POSITIVE_Z
            }
        )
        entity.enabled = true
        padFloatMenuEntity = entity
    }

    fun adjustZoom(factor: Float) {
        targetZoom = (targetZoom * factor).coerceIn(0.70f, 1.85f)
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

    /** Convert an island-local point `(ix, iy, iz)` into `SpatialView` container meters. */
    private fun islandPointToContainerMeters(ix: Float, iy: Float, iz: Float, bobY: Float): Vector3 {
        // 1. Scale + Fixed Yaw = -90° around Y: (x', y', z') = (-z, y + bobY, x) * scale
        val sc = BASE_WORLD_SCALE * curZoom
        val sx = -iz * sc
        val sy = (iy + bobY) * sc
        val sz = ix * sc
        // 2. Pitch = +20° around X: y'' = y' cos(p) - z' sin(p), z'' = y' sin(p) + z' cos(p)
        val rad = FIXED_PITCH_DEG * (PI.toFloat() / 180f)
        val cp = cos(rad)
        val sp = sin(rad)
        val py = sy * cp - sz * sp
        val pz = sy * sp + sz * cp
        return Vector3(sx, py + ROOT_Y, pz)
    }

    private fun onBiomeSwapped(biome: BiomeSpec) {
        val seq = ++biomeLoadSeq

        // Per-biome cinematic 2-point directional + IBL lighting palette (locked 90 FPS stereo!)
        val (keyHex, keyInt, fillHex, fillInt) = when (biome.key) {
            "frost" -> LightingPreset(0xE8F3FF, 1.95f, 0x6DB8FF, 0.90f, 0, 0f)
            "fen"   -> LightingPreset(0xC8F5DC, 1.75f, 0x8E7EF0, 0.85f, 0, 0f)
            "ember" -> LightingPreset(0xFFBE74, 1.95f, 0xFF7028, 0.95f, 0, 0f)
            "dunes" -> LightingPreset(0xFFD998, 1.98f, 0x8E8AE0, 0.82f, 0, 0f)
            else    -> LightingPreset(0xFFE0B4, 1.88f, 0x88B2FF, 0.86f, 0, 0f)
        }
        moonLightEntity.components.set(DirectionalLightComponent(rgbColor(keyHex), keyInt, false))
        fillLightEntity.components.set(DirectionalLightComponent(rgbColor(fillHex), fillInt, false))
        val (wxColor, flColor) = when (biome.key) {
            "frost" -> 0xDCEEFF to 0x9AD2FF
            "fen" -> 0xA8FF68 to 0x62B892
            "ember" -> 0xFF7B28 to 0xFF6B1A
            "dunes" -> 0xF0CA86 to 0x88C8E0
            else -> 0xC8D4EE to 0x86B6E8
        }
        weatherMat.setBaseColor(rgbColor(wxColor))
        fallMat.setBaseColor(rgbColor(flColor))

        padColliders.forEach { runCatching { it.destroy() } }
        padColliders.clear()
        padMarkers.forEach { runCatching { it.destroy() } }
        padMarkers.clear()
        padEntityToId.clear()

        // Invisible ground-plane tap receiver (NO HoverEffect) so tapping any empty spot on the map dismisses the pad menu!
        val groundTap = createGroundDismissCollider(biome.key)
        padColliderLayer.addChild(groundTap)
        padColliders.add(groundTap)

        for (pad in biome.pads) {
            val hit = makeGroup("pad_${pad.id}").apply {
                transform.setPosition(Vector3(pad.x, pad.y + 0.55f, pad.z))
                components.set(
                    CollisionComponent(
                        collisionShape = listOf(ShapeResource.createSphere(1.85f)),
                        physicsMaterial = PhysicsMaterialResource(),
                    )
                )
                components.set(InteractableComponent())
                components.set(HoverEffectComponent())
            }
            padColliderLayer.addChild(hit)
            padColliders.add(hit)
            padEntityToId[hit] = pad.id

            val marker = makeGroup("pad_mark_${pad.id}").apply {
                transform.setPosition(Vector3(pad.x, pad.y + 0.65f, pad.z))
                components.set(ModelComponent(unitBoxMesh, padGoldMat))
                transform.setScaleVector(Vector3(0.24f, 0.42f, 0.24f))
            }
            vfxLayer.addChild(marker)
            padMarkers.add(marker)
        }

        currentBiomeEntity?.let { old -> runCatching { old.destroy() } }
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
        val visualLvl = tower.level.coerceAtMost(2)
        val mount = towerMounts[tower.kind]?.getOrNull(visualLvl)
        val flame = existing?.flame ?: makeGroup("tflame_${tower.id}").apply {
            components.set(ModelComponent(unitSphereMesh, if (tower.kind == TowerKind.SPIRE) boltMat else flameOuterMat))
            holder.addChild(this)
        }
        val fp = mount?.flame ?: mount?.lightAt ?: Vec3Data(0f, 2.3f, 0f)
        flame.transform.setPosition(Vector3(fp.x, fp.y + 0.12f, fp.z))
        flame.transform.setScaleVector(Vector3(mount?.flameSize ?: 0.35f))

        val extraBadgeY = when {
            tower.level >= 4 -> 1.35f
            tower.level == 3 -> 1.15f
            else -> 0.95f
        }
        val topY = (mount?.top ?: 2.8f) + extraBadgeY
        val lvMat = levelBadgeMats[tower.level.coerceIn(0, 4)]
        val badge = existing?.levelBadge ?: makeGroup("tlv_${tower.id}").apply {
            components.set(ModelComponent(badgeBoxMesh, lvMat))
            components.set(
                LookAtComponent().apply {
                    setViewerAsTarget()
                    alignLocalUpToWorldUp = false
                    lookAtForwardDirection = LookAtForwardDirection.POSITIVE_Z
                }
            )
            holder.addChild(this)
        }
        badge.transform.setPosition(Vector3(0f, topY, 0f))
        badge.components.set(ModelComponent(badgeBoxMesh, if (tower.frenzyT > 0f) frenzyBadgeMats[tower.level.coerceIn(0, 4)] else lvMat))

        val modelChanged = existing == null || existing.model == null || existing.levelLoaded.coerceAtMost(2) != visualLvl
        val baseSeq = existing?.loadSeq ?: 0
        val nextSeq = if (modelChanged) baseSeq + 1 else baseSeq
        val keptModel = if (modelChanged) {
            existing?.model?.let { old -> runCatching { old.destroy() } }
            null
        } else {
            existing?.model
        }
        val vis = TowerVisual(holder, keptModel, flame, badge, tower.level, tower.frenzyT > 0f, nextSeq)
        towerVisuals[tower.id] = vis

        if (!modelChanged) return

        val glbPath = mount?.glbAsset ?: "cinderwatch3d/towers/${tower.kind.key}_$visualLvl.glb"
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

        // 1. Smoothly damp two-hand pinch zoom (zero map shake for VR comfort!)
        val dampK = (1f - kotlin.math.exp(-dt * 10f)).coerceIn(0f, 1f)
        curZoom += (targetZoom - curZoom) * dampK

        pitchNode.transform.setPosition(Vector3(0f, 0f, 0f))
        turntable.transform.setScaleVector(Vector3(BASE_WORLD_SCALE * curZoom))

        // 2. Dramatic 3D island crumble & rise animation
        val bobY = when (sim.phase) {
            GamePhase.CRUMBLE -> {
                val u = (sim.phaseT / 1.5f).coerceIn(0f, 1f)
                val dropY = -18f * u * u
                islandPivot.transform.setPosition(Vector3(0f, dropY, 0f))
                islandPivot.transform.setEulerAngles(EulerAngles(u * 14f, u * 20f, u * -8f))
                dropY
            }
            GamePhase.RISE -> {
                val u = (sim.phaseT / 1.5f).coerceIn(0f, 1f)
                val inv = 1f - u
                val ease = inv * inv * inv
                val riseY = -16f * ease
                islandPivot.transform.setPosition(Vector3(0f, riseY, 0f))
                islandPivot.transform.setEulerAngles(EulerAngles(-10f * ease, -20f * ease, 6f * ease))
                riseY
            }
            else -> {
                val bob = sin(clockSec * 1.1f) * 0.10f
                islandPivot.transform.setPosition(Vector3(0f, bob, 0f))
                islandPivot.transform.setEulerAngles(EulerAngles(0f, 0f, 0f))
                bob
            }
        }

        // 3. Flickering Keep Beacon 3D fire
        val b = sim.biome.beacon
        val liveBeacon = if (sim.phase == GamePhase.DEFEAT) 0f else (0.45f + 0.55f * (sim.lives / 20f))
        val flick = 0.86f + 0.14f * sin(clockSec * 13.7f) + 0.08f * sin(clockSec * 29.3f)
        val bScale = (1.28f * liveBeacon * flick).coerceAtLeast(0.001f)
        beaconFlameOuter.transform.setPosition(Vector3(b.x, b.y + 0.62f * liveBeacon, b.z))
        beaconFlameOuter.transform.setScaleVector(Vector3(bScale * 0.85f, bScale * 1.65f, bScale * 0.85f))
        beaconFlameInner.transform.setPosition(Vector3(b.x, b.y + 0.48f * liveBeacon, b.z))
        beaconFlameInner.transform.setScaleVector(Vector3(bScale * 0.48f, bScale * 1.0f, bScale * 0.48f))

        for (i in 0 until BEACON_SPARKS) {
            val cyc = (clockSec * (0.45f + (i % 4) * 0.12f) + i * 0.19f) % 1f
            val ang = clockSec * 1.8f + i * 1.7f
            val r = 0.25f + cyc * 0.85f
            val s = (1f - cyc) * 0.18f * liveBeacon
            beaconSparks[i].transform.setPosition(Vector3(b.x + cos(ang) * r, b.y + 0.3f + cyc * 3.8f, b.z + sin(ang) * r))
            beaconSparks[i].transform.setScaleVector(Vector3(s.coerceAtLeast(0.001f)))
        }

        // 4. Empty pad floating beacons + selected pad ring + range ring + floating 3D PadFloatMenu directly above model!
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

            // Float PadFloatMenu tightly right above the tapped 3D pad or tower top (never overlapping TopFarHud!)
            padFloatMenuEntity?.let { menuEnt ->
                val towerTop = if (selTower != null) {
                    (towerMounts[selTower.kind]?.getOrNull(selTower.level.coerceAtMost(2))?.top ?: 2.8f) + 2.2f
                } else {
                    2.4f
                }
                val worldPos = islandPointToContainerMeters(selPad.x, selPad.y + towerTop, selPad.z, bobY)
                // Clamp gently inside tight 1.16x0.82x1.16 Volume bounds and cleanly below TopFarHud
                val cx = worldPos.x.coerceIn(-0.40f, 0.40f)
                val cy = (worldPos.y + 0.06f).coerceIn(-0.16f, 0.14f)
                val cz = (worldPos.z + 0.05f).coerceIn(-0.36f, 0.44f)
                menuEnt.transform.setPosition(Vector3(cx, cy, cz))
                menuEnt.enabled = true
            }
        } else {
            if (prevSelVisible) {
                prevSelVisible = false
                for (seg in selSegments) seg.transform.setScaleVector(Vector3(0.0001f))
                for (seg in rangeSegments) seg.transform.setScaleVector(Vector3(0.0001f))
                padFloatMenuEntity?.transform?.setPosition(Vector3(0f, -0.05f, -0.10f))
            }
        }

        // 5. Update 3D Towers (Lv.4/Lv.5 heroic scale + Frenzy flame pulse + live frenzy badge toggle)
        for (t in sim.towers) {
            val vis = towerVisuals[t.id] ?: continue
            val p = t.buildProgress.coerceIn(0.05f, 1f)
            val ease = 1f - (1f - p) * (1f - p)
            val tierScale = when {
                t.level >= 4 -> 1.16f
                t.level == 3 -> 1.08f
                else -> 1.0f
            }
            vis.holder.transform.setScaleVector(
                Vector3((0.75f + 0.25f * ease) * tierScale, ease * tierScale, (0.75f + 0.25f * ease) * tierScale)
            )
            val isFrenzy = t.frenzyT > 0f
            if (vis.frenzyBadgeActive != isFrenzy) {
                vis.frenzyBadgeActive = isFrenzy
                val idx = t.level.coerceIn(0, 4)
                vis.levelBadge.components.set(ModelComponent(badgeBoxMesh, if (isFrenzy) frenzyBadgeMats[idx] else levelBadgeMats[idx]))
            }
            vis.flame?.let { fl ->
                val fScale = if (p > 0.85f && t.frozenT <= 0f) {
                    if (isFrenzy) {
                        0.58f + 0.20f * sin(clockSec * 36f + t.id)
                    } else {
                        (0.34f + 0.09f * sin(clockSec * 16f + t.id)) * tierScale
                    }
                } else {
                    0.001f
                }
                fl.transform.setScaleVector(Vector3(fScale, fScale * 1.6f, fScale))
            }
        }

        // 6. Update 3D Monsters, Body-Matched 3D Red Health Bars, & Footmen
        var hpIdx = 0
        for (m in sim.monsters) {
            val ent = monsterVisuals[m.id]
            val bob = if (m.def.fly) 0f else abs(sin(m.animPhase)) * 0.14f * m.def.scale
            if (ent != null) {
                val roll = if (m.def.fly) sin(m.animPhase) * 9f else sin(m.animPhase) * 6.5f
                val hitScale = if (m.hitFlashT > 0f) 1.15f else 1.0f
                ent.transform.setPosition(Vector3(m.x, m.y + bob, m.z))
                ent.transform.setEulerAngles(EulerAngles(0f, m.yaw * RAD_TO_DEG, roll))
                ent.transform.setScaleVector(Vector3(m.def.scale * hitScale))
            }
            if (hpIdx < HP_BAR_POOL && !m.dead && m.maxHp > 0f && sim.phase == GamePhase.PLAY) {
                val slot = hpBarPool[hpIdx]
                hpIdx += 1
                val ratio = (m.hp / m.maxHp).coerceIn(0.02f, 1f)
                val spec = hpBarMetrics(m.def)
                val barW = spec.width
                val barH = spec.height
                val headH = spec.headOffsetY
                slot.root.transform.setPosition(Vector3(m.x, m.y + bob + headH, m.z))
                slot.root.transform.setScaleVector(Vector3(1f, 1f, 1f))
                slot.bg.transform.setScaleVector(Vector3(barW + 0.08f, barH + 0.06f, 0.03f))
                val fillW = (barW * ratio).coerceAtLeast(0.04f)
                slot.fill.transform.setPosition(Vector3(-(barW - fillW) * 0.5f, 0f, 0.025f))
                slot.fill.transform.setScaleVector(Vector3(fillW, barH, 0.03f))
            }
        }
        for (i in hpIdx until prevHpBarCount) {
            hpBarPool[i].root.transform.setScaleVector(Vector3(0.0001f))
        }
        prevHpBarCount = hpIdx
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

        // 8. Update 3D Biome Weather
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

        // 9. Update 3D Projectiles, Chain Lightning Bolts, and Particles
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
            unitBoxMesh, unitSphereMesh, badgeBoxMesh, padGoldMat, selGoldMat, rangeRingMat,
            flameOuterMat, flameInnerMat, arrowMat, shellMat, boltMat,
            weatherMat, fallMat, sparkMat, debrisWarmMat, debrisGoldMat, debrisStoneMat,
            hpBgMat, hpFillMat,
        ).forEach { runCatching { it.close() } }
        levelBadgeMats.forEach { runCatching { it.close() } }
        frenzyBadgeMats.forEach { runCatching { it.close() } }
        badgeTextures.forEach { runCatching { it.close() } }
        badgeTextures.clear()
    }
}

private data class LightingPreset(
    val keyHex: Int,
    val keyInt: Float,
    val fillHex: Int,
    val fillInt: Float,
    val rimHex: Int,
    val rimInt: Float,
)

private fun enableShadowsRecursive(entity: Entity, casts: Boolean, receives: Boolean) {
    if (entity.components[ModelComponent::class.java] != null) {
        entity.components.set(DynamicShadowComponent(casts, receives, false))
    }
    for (child in entity.getChildren()) {
        enableShadowsRecursive(child, casts, receives)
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
