package com.allenxr.cinderwatchxr.content

import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 3D Volumetric Shadow-Box Diorama Frame for Cinderwatch XR.
 *
 * Surrounds the recessed WebGL2 battlefield with genuine 3D obsidian iron depth,
 * aged-brass corner clasps, subtle inner amber trim, and 24 slowly drifting 3D volumetric
 * embers along the outer rim. No CollisionComponent / InteractableComponent is attached
 * so PICO Eye+Hand rays always pass unobstructed to the interactive diorama viewport.
 */
internal class DioramaFrameScene {
    companion object {
        private const val OUTER_W = 1.40f
        private const val OUTER_H = 0.80f
        private const val BEZEL = 0.040f
        private const val DEPTH = 0.088f
        private const val BACK_Z = -0.052f
        private const val FRAME_Z = -0.008f
        private const val FRONT_Z = 0.036f
        private const val EMBER_COUNT = 24

        // Biome accent colors matching Cinderwatch's 5 lands:
        // 0 Ashen Pass, 1 Frostfall, 2 Mirefen, 3 Emberscar, 4 Duskmesa
        private val BIOME_ACCENTS = intArrayOf(
            0xFF9A3C, // Ashen Pass: warm beacon ember
            0x8FC7FF, // Frostfall: frost moon cyan
            0x9FD08A, // Mirefen: firefly marsh glow
            0xFF6428, // Emberscar: molten magma orange
            0xE8B04A, // Duskmesa: desert dusk gold
        )
    }

    val root: Entity = createGroup("cinderwatch_diorama_frame")

    private val obsidianMat = pbr(0x11141E, metal = 0.55f, rough = 0.42f)
    private val backingMat = unlitOpaque(0x04060D)
    private val brassMat = pbr(0x8A6A3A, metal = 0.82f, rough = 0.28f)
    private val trimGlowMat = unlitOpaque(0xE8B04A)
    private val emberMat = unlitAdd(0xFF9A3C)

    private val embers = mutableListOf<Entity>()
    private val emberBaseX = FloatArray(EMBER_COUNT)
    private val emberBaseY = FloatArray(EMBER_COUNT)
    private val emberBaseZ = FloatArray(EMBER_COUNT)
    private val emberSpeed = FloatArray(EMBER_COUNT)
    private val emberPhase = FloatArray(EMBER_COUNT)
    private val emberSide = IntArray(EMBER_COUNT)

    private var currentBiome = -1

    init {
        // Gentle key & rim directional lights for the metallic brass clasps and obsidian bezel
        val keyLight = createGroup("frame_key_light").apply {
            transform.setEulerAngles(EulerAngles(-32f, 24f, 0f))
            components.set(DirectionalLightComponent(rgbColor(0xFFE0B2), 1.4f, false))
        }
        val rimLight = createGroup("frame_rim_light").apply {
            transform.setEulerAngles(EulerAngles(25f, -35f, 0f))
            components.set(DirectionalLightComponent(rgbColor(0x7EA4E0), 0.7f, false))
        }
        root.addChild(keyLight)
        root.addChild(rimLight)

        // Solid dark rear backing slab behind the WebView plane
        addBox(
            name = "rear_backing",
            w = OUTER_W - 0.01f,
            h = OUTER_H - 0.01f,
            d = 0.014f,
            x = 0f,
            y = 0f,
            z = BACK_Z,
            mat = backingMat,
        )

        val innerW = OUTER_W - BEZEL * 2f
        val innerH = OUTER_H - BEZEL * 2f

        // 4 deep 3D obsidian bezel walls forming the physical volumetric shadow box
        addBox("bezel_top", OUTER_W, BEZEL, DEPTH, 0f, (OUTER_H - BEZEL) * 0.5f, FRAME_Z, obsidianMat)
        addBox("bezel_bottom", OUTER_W, BEZEL, DEPTH, 0f, -(OUTER_H - BEZEL) * 0.5f, FRAME_Z, obsidianMat)
        addBox("bezel_left", BEZEL, innerH, DEPTH, -(OUTER_W - BEZEL) * 0.5f, 0f, FRAME_Z, obsidianMat)
        addBox("bezel_right", BEZEL, innerH, DEPTH, (OUTER_W - BEZEL) * 0.5f, 0f, FRAME_Z, obsidianMat)

        // Thin inner brass-gold accent strips seated along the recessed frame lip
        val lipT = 0.0055f
        val lipD = 0.010f
        val lipZ = FRONT_Z - 0.004f
        addBox("trim_top", innerW + lipT * 2f, lipT, lipD, 0f, innerH * 0.5f + lipT * 0.5f, lipZ, trimGlowMat)
        addBox("trim_bottom", innerW + lipT * 2f, lipT, lipD, 0f, -(innerH * 0.5f + lipT * 0.5f), lipZ, trimGlowMat)
        addBox("trim_left", lipT, innerH, lipD, -(innerW * 0.5f + lipT * 0.5f), 0f, lipZ, trimGlowMat)
        addBox("trim_right", lipT, innerH, lipD, innerW * 0.5f + lipT * 0.5f, 0f, lipZ, trimGlowMat)

        // 4 sculpted aged-brass L-shaped corner clasps protruding subtly in +Z
        val claspLen = 0.11f
        val claspThick = 0.022f
        val claspDepth = 0.024f
        val corners = arrayOf(
            floatArrayOf(-1f, 1f),
            floatArrayOf(1f, 1f),
            floatArrayOf(-1f, -1f),
            floatArrayOf(1f, -1f),
        )
        corners.forEachIndexed { idx, (sx, sy) ->
            val cx = sx * (OUTER_W * 0.5f - claspLen * 0.5f + 0.004f)
            val cy = sy * (OUTER_H * 0.5f - claspThick * 0.5f + 0.004f)
            addBox("clasp_h_$idx", claspLen, claspThick, claspDepth, cx, cy, FRONT_Z + 0.004f, brassMat)

            val vx = sx * (OUTER_W * 0.5f - claspThick * 0.5f + 0.004f)
            val vy = sy * (OUTER_H * 0.5f - claspLen * 0.5f + 0.004f)
            addBox("clasp_v_$idx", claspThick, claspLen, claspDepth, vx, vy, FRONT_Z + 0.004f, brassMat)

            // Warm glowing corner rivet
            val rx = sx * (OUTER_W * 0.5f - BEZEL * 0.5f)
            val ry = sy * (OUTER_H * 0.5f - BEZEL * 0.5f)
            addBox("rivet_$idx", 0.011f, 0.011f, 0.012f, rx, ry, FRONT_Z + 0.012f, trimGlowMat)
        }

        // 24 floating 3D volumetric ember motes drifting gently along the outer bezel perimeter
        val emberMesh = MeshResource.createBox(Vector3(0.0085f, 0.0085f, 0.0085f))
        for (i in 0 until EMBER_COUNT) {
            val side = i % 3 // 0 = left margin, 1 = right margin, 2 = top crown
            val frac = ((i * 37 + 11) % 100) / 100f
            emberSide[i] = side
            emberPhase[i] = frac * (2f * PI.toFloat())
            emberSpeed[i] = 0.22f + ((i * 19) % 10) * 0.025f

            when (side) {
                0 -> {
                    emberBaseX[i] = -OUTER_W * 0.5f - 0.015f - (frac * 0.045f)
                    emberBaseY[i] = -OUTER_H * 0.42f + frac * OUTER_H * 0.84f
                }
                1 -> {
                    emberBaseX[i] = OUTER_W * 0.5f + 0.015f + (frac * 0.045f)
                    emberBaseY[i] = -OUTER_H * 0.42f + frac * OUTER_H * 0.84f
                }
                else -> {
                    emberBaseX[i] = -OUTER_W * 0.44f + frac * OUTER_W * 0.88f
                    emberBaseY[i] = OUTER_H * 0.5f + 0.012f + (frac * 0.025f)
                }
            }
            emberBaseZ[i] = 0.022f + ((i * 13) % 7) * 0.012f

            val mote = createGroup("ember_$i").apply {
                transform.setPosition(Vector3(emberBaseX[i], emberBaseY[i], emberBaseZ[i]))
                components.set(ModelComponent(emberMesh, emberMat))
            }
            root.addChild(mote)
            embers.add(mote)
        }

        setBiome(0)
    }

    fun setBiome(biomeIndex: Int) {
        val idx = biomeIndex.coerceIn(0, BIOME_ACCENTS.lastIndex)
        if (idx == currentBiome) return
        currentBiome = idx
        val accent = BIOME_ACCENTS[idx]
        emberMat.setBaseColor(rgbColor(accent))
        trimGlowMat.setBaseColor(rgbColor(accent))
    }

    fun update(timeSec: Float) {
        for (i in 0 until EMBER_COUNT) {
            val p = emberPhase[i]
            val cyc = (timeSec * emberSpeed[i] + p / (2f * PI.toFloat())) % 1f
            val lift = cyc * 0.16f
            val swayX = sin(timeSec * 1.4f + p) * 0.014f
            val swayZ = cos(timeSec * 1.1f + p * 1.3f) * 0.016f
            val pulse = sin(cyc * PI.toFloat()).coerceAtLeast(0.08f)
            val s = 0.55f + 0.75f * pulse
            val e = embers[i]
            e.transform.setPosition(
                Vector3(
                    emberBaseX[i] + swayX,
                    emberBaseY[i] + lift,
                    emberBaseZ[i] + swayZ,
                )
            )
            e.transform.setScaleVector(Vector3(s, s, s))
        }
    }

    fun destroy() {
        runCatching { root.destroy() }
    }

    private fun addBox(
        name: String,
        w: Float,
        h: Float,
        d: Float,
        x: Float,
        y: Float,
        z: Float,
        mat: com.pico.spatial.core.ecs.resource.Material,
    ) {
        val box = createGroup(name).apply {
            transform.setPosition(Vector3(x, y, z))
            components.set(ModelComponent(MeshResource.createBox(Vector3(w, h, d)), mat))
        }
        root.addChild(box)
    }
}

private val Entity.transform: TransformComponent
    get() = checkNotNull(components[TransformComponent::class.java])

private fun createGroup(name: String) = Entity().apply {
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

private fun pbr(rgb: Int, metal: Float, rough: Float) =
    PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
        setBaseColor(rgbColor(rgb))
        setMetallic(metal)
        setRoughness(rough)
    }
