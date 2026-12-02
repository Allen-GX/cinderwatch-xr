package com.allenxr.cinderwatchxr.content

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial

internal data class HpBarSpec(val width: Float, val height: Float, val headOffsetY: Float)

/** Exact GLB-measured local maxY per unit/Boss so red HP bars always float cleanly above their horns/heads. */
private val UNIT_LOCAL_MAX_Y: Map<String, Float> = mapOf(
    "bat" to 0.40f, "bomber" to 1.48f, "brood" to 0.92f, "brute" to 1.84f,
    "colossus" to 4.07f, "drummer" to 2.54f, "gargoyle" to 0.65f, "ghoul" to 0.78f,
    "giant" to 4.57f, "golem" to 2.04f, "jotun" to 3.38f, "king" to 4.57f,
    "knight" to 1.78f, "mummy" to 1.63f, "necro" to 2.13f, "queen" to 1.68f,
    "rat" to 0.40f, "scarab" to 0.25f, "skel" to 1.52f, "slime" to 0.48f,
    "spider" to 0.42f, "toad" to 0.52f, "wisp" to 0.28f, "wolf" to 0.85f, "wraith" to 1.48f,
)

private val SMALL_CREEP_TYPES: Set<String> = setOf("rat", "scarab", "spider", "slime", "toad", "wolf", "brood")

/** Body-matched 3D red HP bar dimensions & mathematically exact head hover height per monster/Boss. */
internal fun hpBarMetrics(def: MonsterDef): HpBarSpec {
    val localTop = UNIT_LOCAL_MAX_Y[def.type] ?: 1.4f
    val worldTop = localTop * def.scale
    return when {
        def.boss -> HpBarSpec(
            width = if (def.type == "queen") 2.65f else 2.90f,
            height = 0.30f,
            headOffsetY = worldTop + 0.95f,
        )
        def.type == "golem" || def.type == "brute" -> HpBarSpec(
            width = 1.50f,
            height = 0.20f,
            headOffsetY = worldTop + 0.55f,
        )
        SMALL_CREEP_TYPES.contains(def.type) -> HpBarSpec(
            width = 0.92f * def.scale,
            height = 0.14f,
            headOffsetY = worldTop + 0.48f,
        )
        def.fly -> HpBarSpec(
            width = 0.98f * def.scale,
            height = 0.14f,
            headOffsetY = worldTop + 0.52f,
        )
        else -> HpBarSpec(
            width = 1.05f * def.scale,
            height = 0.16f,
            headOffsetY = worldTop + 0.52f,
        )
    }
}

internal fun buildLevelBadgeMaterials(
    frenzy: Boolean,
    texturesOut: MutableList<TextureResource>,
): List<UnlitMaterial> = (1..5).map { lv ->
    val label = if (frenzy) "\u26A1Lv.$lv" else "Lv.$lv"
    createLevelBadgeMaterial(label, lv, frenzy, texturesOut)
}

/**
 * Renders a crisp transparent-pill 3D texture badge (`Lv.1`..`Lv.5` or `⚡Lv.x` Frenzy) for floating above towers.
 */
internal fun createLevelBadgeMaterial(
    text: String,
    lv: Int,
    frenzy: Boolean,
    texturesOut: MutableList<TextureResource>,
): UnlitMaterial {
    val w = 160
    val h = 66
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (frenzy) Color.argb(238, 92, 20, 8) else Color.argb(224, 12, 16, 26)
        style = Paint.Style.FILL
    }
    val borderColor = when {
        frenzy -> Color.rgb(255, 110, 36)
        lv >= 5 -> Color.rgb(255, 208, 84)
        lv == 4 -> Color.rgb(108, 230, 255)
        lv == 3 -> Color.rgb(232, 176, 74)
        lv == 2 -> Color.rgb(162, 214, 138)
        else -> Color.argb(204, 154, 132, 92)
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderColor
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    val rect = RectF(4f, 4f, w - 4f, h - 4f)
    c.drawRoundRect(rect, 24f, 24f, bgPaint)
    c.drawRoundRect(rect, 24f, 24f, strokePaint)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = when {
            frenzy -> Color.rgb(255, 224, 102)
            lv >= 5 -> Color.rgb(255, 229, 127)
            lv == 4 -> Color.rgb(157, 242, 255)
            else -> Color.rgb(255, 242, 212)
        }
        textSize = if (frenzy) 31f else 34f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val fm = textPaint.fontMetrics
    val cy = h * 0.5f - (fm.ascent + fm.descent) * 0.5f
    c.drawText(text, w * 0.5f, cy, textPaint)

    val tex = TextureResource.create(bmp).apply { toGlobal() }
    texturesOut.add(tex)
    bmp.recycle()
    return UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColorTexture(tex)
        setApplyToneMapping(false)
        toGlobal()
    }
}
