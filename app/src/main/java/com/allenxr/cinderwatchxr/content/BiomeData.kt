package com.allenxr.cinderwatchxr.content

import android.content.res.AssetManager
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.hypot

internal const val LOG_TAG = "CinderwatchXR"

internal typealias TowerMountMap = Map<TowerKind, List<TowerMountInfo>>

internal data class Vec3Data(val x: Float, val y: Float, val z: Float)

internal data class PadSpec(
    val id: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val s: Float,
    val face: Float,
)

internal data class FireSpec(
    val x: Float,
    val y: Float,
    val z: Float,
    val size: Float,
)

internal data class FallSpec(
    val x: Float,
    val y: Float,
    val z: Float,
    val ox: Float,
    val oz: Float,
    val w: Float,
    val ext: Float,
    val v0: Float,
)

internal data class RoadPoint(
    val x: Float,
    val y: Float,
    val z: Float,
    val tx: Float,
    val tz: Float,
)

internal data class BiomeSpec(
    val index: Int,
    val key: String,
    val name: String,
    val zhName: String,
    val glbAsset: String,
    val bossType: String,
    val moonColor: Int,
    val moonIntensity: Float,
    val hemiSky: Int,
    val fillColor: Int,
    val spray: String,
    val wispHex: Int,
    val pathLength: Float,
    val beacon: Vec3Data,
    val cave: Vec3Data,
    val gate: Vec3Data,
    val fallAt: FallSpec?,
    val fires: List<FireSpec>,
    val pads: List<PadSpec>,
    val road: List<RoadPoint>,
    val heightGridN: Int,
    val heights: FloatArray,
) {
    fun heightAt(x: Float, z: Float): Float {
        val n = heightGridN
        val fx = ((x + 18f) * 2f).coerceIn(0f, (n - 1.001f))
        val fz = ((z + 18f) * 2f).coerceIn(0f, (n - 1.001f))
        val ix = floor(fx).toInt()
        val iz = floor(fz).toInt()
        val ux = fx - ix
        val uz = fz - iz
        val o00 = iz * n + ix
        val h00 = heights[o00]
        val h10 = heights[o00 + 1]
        val h01 = heights[o00 + n]
        val h11 = heights[o00 + n + 1]
        val top = h00 + (h10 - h00) * ux
        val bot = h01 + (h11 - h01) * ux
        return top + (bot - top) * uz
    }

    fun pathAt(s: Float, lat: Float = 0f): RoadPoint {
        val u = (s / pathLength).coerceIn(0f, 1f) * (road.size - 1)
        val i0 = floor(u).toInt().coerceIn(0, road.size - 1)
        val i1 = (i0 + 1).coerceAtMost(road.size - 1)
        val f = u - i0
        val a = road[i0]
        val b = road[i1]
        val rx = a.x + (b.x - a.x) * f
        val ry = a.y + (b.y - a.y) * f
        val rz = a.z + (b.z - a.z) * f
        var tx = a.tx + (b.tx - a.tx) * f
        var tz = a.tz + (b.tz - a.tz) * f
        val l = hypot(tx, tz).coerceAtLeast(1e-4f)
        tx /= l
        tz /= l
        val wx = rx - tz * lat
        val wz = rz + tx * lat
        val wy = if (lat == 0f) ry else heightAt(wx, wz).coerceAtLeast(ry - 0.35f)
        return RoadPoint(wx, wy, wz, tx, tz)
    }
}

internal enum class TowerKind(
    val key: String,
    val titleEn: String,
    val titleZh: String,
    val descZh: String,
    val cost: IntArray,
    val range: FloatArray,
    val dmg: FloatArray,
    val rate: FloatArray,
    val canHitAir: Boolean,
    val splash: FloatArray,
    val jumps: IntArray,
    val footmen: IntArray,
    val footHp: FloatArray,
) {
    ARCHER(
        key = "archer",
        titleEn = "Archer Tower",
        titleZh = "弓箭塔",
        descZh = "高速连射·对空对地",
        cost = intArrayOf(70, 90, 140, 1000, 5000),
        range = floatArrayOf(6.2f, 6.8f, 7.4f, 8.2f, 9.2f),
        dmg = floatArrayOf(11f, 15f, 21f, 48f, 130f),
        rate = floatArrayOf(0.82f, 0.68f, 0.54f, 0.36f, 0.22f),
        canHitAir = true,
        splash = floatArrayOf(0f, 0f, 0f, 0f, 0f),
        jumps = intArrayOf(1, 2, 2, 3, 4),
        footmen = intArrayOf(0, 0, 0, 0, 0),
        footHp = floatArrayOf(0f, 0f, 0f, 0f, 0f),
    ),
    BOMBARD(
        key = "bombard",
        titleEn = "Bombard",
        titleZh = "轰炮塔",
        descZh = "范围爆炸·破甲清群",
        cost = intArrayOf(120, 130, 190, 1000, 5000),
        range = floatArrayOf(7.4f, 8.0f, 8.6f, 9.5f, 10.6f),
        dmg = floatArrayOf(38f, 62f, 98f, 230f, 640f),
        rate = floatArrayOf(2.6f, 2.35f, 2.1f, 1.60f, 1.10f),
        canHitAir = false,
        splash = floatArrayOf(1.8f, 2.1f, 2.5f, 3.1f, 3.9f),
        jumps = intArrayOf(1, 1, 1, 1, 1),
        footmen = intArrayOf(0, 0, 0, 0, 0),
        footHp = floatArrayOf(0f, 0f, 0f, 0f, 0f),
    ),
    SPIRE(
        key = "spire",
        titleEn = "Storm Spire",
        titleZh = "雷电尖塔",
        descZh = "连锁闪电·减速控场",
        cost = intArrayOf(110, 120, 180, 1000, 5000),
        range = floatArrayOf(5.8f, 6.4f, 7.0f, 7.9f, 9.0f),
        dmg = floatArrayOf(19f, 28f, 40f, 92f, 260f),
        rate = floatArrayOf(2.0f, 1.8f, 1.6f, 1.15f, 0.72f),
        canHitAir = true,
        splash = floatArrayOf(0f, 0f, 0f, 0f, 0f),
        jumps = intArrayOf(3, 4, 6, 8, 12),
        footmen = intArrayOf(0, 0, 0, 0, 0),
        footHp = floatArrayOf(0f, 0f, 0f, 0f, 0f),
    ),
    GUARD(
        key = "guard",
        titleEn = "Guard Post",
        titleZh = "哨卫营",
        descZh = "派出步兵·拦路肉搏",
        cost = intArrayOf(80, 90, 150, 1000, 5000),
        range = floatArrayOf(3.8f, 4.2f, 4.6f, 5.2f, 5.8f),
        dmg = floatArrayOf(8f, 12f, 18f, 44f, 125f),
        rate = floatArrayOf(6.0f, 5.2f, 4.4f, 3.2f, 2.1f),
        canHitAir = false,
        splash = floatArrayOf(0f, 0f, 0f, 0f, 0f),
        jumps = intArrayOf(1, 1, 1, 1, 1),
        footmen = intArrayOf(2, 3, 3, 4, 5),
        footHp = floatArrayOf(68f, 102f, 150f, 380f, 1020f),
    );

    fun nextLevelPreviewZh(curLvl: Int): String {
        if (curLvl >= 4) return "已达最高等级 Lv.5（满级巅峰）"
        val nx = curLvl + 1
        val spdPct = (((rate[curLvl] / rate[nx]) - 1f) * 100f).toInt().coerceAtLeast(1)
        return when (this) {
            ARCHER -> "升至 Lv.${nx + 1}：伤害 ${dmg[curLvl].toInt()}→${dmg[nx].toInt()} · 射程 ${range[curLvl]}→${range[nx]} · 攻速+${spdPct}%"
            BOMBARD -> "升至 Lv.${nx + 1}：伤害 ${dmg[curLvl].toInt()}→${dmg[nx].toInt()} · 溅射 ${splash[curLvl]}→${splash[nx]} · 攻速+${spdPct}%"
            SPIRE -> "升至 Lv.${nx + 1}：伤害 ${dmg[curLvl].toInt()}→${dmg[nx].toInt()} · 连锁 ${jumps[curLvl]}→${jumps[nx]}体 · 攻速+${spdPct}%"
            GUARD -> "升至 Lv.${nx + 1}：步兵 ${footmen[curLvl]}→${footmen[nx]}名 · 血量 ${footHp[curLvl].toInt()}→${footHp[nx].toInt()} · 攻击 ${dmg[curLvl].toInt()}→${dmg[nx].toInt()}"
        }
    }
}

internal data class TowerMountInfo(
    val glbAsset: String,
    val flame: Vec3Data?,
    val flameSize: Float,
    val lightAt: Vec3Data?,
    val top: Float,
)

internal data class MonsterDef(
    val type: String,
    val name: String,
    val hp: Float,
    val speed: Float,
    val gold: Int,
    val scale: Float,
    val fly: Boolean = false,
    val boss: Boolean = false,
    val armor: Float = 0f,
    val splits: Boolean = false,
    val bomber: Boolean = false,
    val healer: Boolean = false,
    val spawnsType: String? = null,
    val freezeAura: Boolean = false,
)

internal val MONSTER_DEFS: Map<String, MonsterDef> = listOf(
    MonsterDef("skel", "Skeleton", 28f, 1.85f, 7, 1.0f),
    MonsterDef("rat", "Giant Rat", 16f, 2.75f, 4, 0.92f),
    MonsterDef("slime", "Bog Slime", 44f, 1.35f, 10, 1.05f, splits = true),
    MonsterDef("knight", "Iron Knight", 82f, 1.35f, 16, 1.12f, armor = 0.35f),
    MonsterDef("bat", "Cave Bat", 24f, 2.65f, 8, 1.0f, fly = true),
    MonsterDef("ghoul", "Ghoul", 38f, 2.35f, 9, 1.02f),
    MonsterDef("wolf", "Dire Wolf", 42f, 2.85f, 10, 1.08f),
    MonsterDef("spider", "Cave Spider", 22f, 2.6f, 6, 0.95f),
    MonsterDef("scarab", "Scarab", 14f, 2.95f, 4, 0.88f),
    MonsterDef("bomber", "Sapper", 36f, 1.95f, 11, 1.02f, bomber = true),
    MonsterDef("wraith", "Wraith", 52f, 1.9f, 14, 1.08f, armor = 0.25f),
    MonsterDef("toad", "Bog Toad", 64f, 1.45f, 13, 1.15f),
    MonsterDef("wisp", "Cinder Wisp", 22f, 2.7f, 7, 1.0f, fly = true),
    MonsterDef("drummer", "War Drummer", 78f, 1.55f, 16, 1.16f),
    MonsterDef("gargoyle", "Gargoyle", 72f, 2.0f, 16, 1.15f, fly = true, armor = 0.2f),
    MonsterDef("necro", "Necromancer", 90f, 1.35f, 22, 1.14f, spawnsType = "skel"),
    MonsterDef("mummy", "Mummy", 85f, 1.3f, 18, 1.12f, spawnsType = "scarab"),
    MonsterDef("brute", "Troll Brute", 175f, 1.25f, 30, 1.35f, healer = true),
    MonsterDef("golem", "Stone Golem", 230f, 1.05f, 36, 1.42f, armor = 0.5f),
    MonsterDef("brood", "Brood Mother", 160f, 1.15f, 30, 1.32f, spawnsType = "spider"),
    // 5 Biome Bosses
    MonsterDef("giant", "Bone Giant", 680f, 0.92f, 120, 1.55f, boss = true, armor = 0.2f),
    MonsterDef("jotun", "Frost Jotun", 780f, 0.88f, 140, 1.62f, boss = true, freezeAura = true, armor = 0.25f),
    MonsterDef("queen", "Brood Queen", 740f, 0.95f, 140, 1.58f, boss = true, spawnsType = "spider"),
    MonsterDef("colossus", "Magma Colossus", 920f, 0.82f, 160, 1.68f, boss = true, armor = 0.4f),
    MonsterDef("king", "Buried King", 860f, 0.9f, 160, 1.6f, boss = true, spawnsType = "scarab", armor = 0.25f),
).associateBy { it.type }

internal object CinderwatchAssetCatalog {
    private val BIOME_FILES = listOf(
        Triple(0, "灰烬关隘", "cinderwatch3d/biomes/biome_0_ashen.json"),
        Triple(1, "霜落雪原", "cinderwatch3d/biomes/biome_1_frost.json"),
        Triple(2, "幽光泥沼", "cinderwatch3d/biomes/biome_2_fen.json"),
        Triple(3, "熔痕裂谷", "cinderwatch3d/biomes/biome_3_ember.json"),
        Triple(4, "暮沙荒原", "cinderwatch3d/biomes/biome_4_dunes.json"),
    )

    val BIOME_SHORT_ZH = listOf("灰烬", "霜落", "泥沼", "熔痕", "暮沙")

    fun loadBiomes(assets: AssetManager): List<BiomeSpec> = BIOME_FILES.map { (_, zhName, path) ->
        val txt = assets.open(path).bufferedReader().use { it.readText() }
        val o = JSONObject(txt)
        fun vec(key: String): Vec3Data {
            val v = o.getJSONObject(key)
            return Vec3Data(v.getDouble("x").toFloat(), v.getDouble("y").toFloat(), v.getDouble("z").toFloat())
        }
        val fallObj = o.optJSONObject("fallAt")
        val fallAt = fallObj?.let {
            FallSpec(
                x = it.getDouble("x").toFloat(),
                y = it.getDouble("y").toFloat(),
                z = it.getDouble("z").toFloat(),
                ox = it.getDouble("ox").toFloat(),
                oz = it.getDouble("oz").toFloat(),
                w = it.getDouble("w").toFloat(),
                ext = it.getDouble("ext").toFloat(),
                v0 = it.getDouble("v0").toFloat(),
            )
        }
        val firesArr = o.getJSONArray("fires")
        val fires = List(firesArr.length()) { i ->
            val f = firesArr.getJSONObject(i)
            FireSpec(f.getDouble("x").toFloat(), f.getDouble("y").toFloat(), f.getDouble("z").toFloat(), f.getDouble("size").toFloat())
        }
        val padsArr = o.getJSONArray("pads")
        val pads = List(padsArr.length()) { i ->
            val p = padsArr.getJSONObject(i)
            PadSpec(
                id = p.getInt("id"),
                x = p.getDouble("x").toFloat(),
                y = p.getDouble("y").toFloat(),
                z = p.getDouble("z").toFloat(),
                s = p.getDouble("s").toFloat(),
                face = p.getDouble("face").toFloat(),
            )
        }
        val roadArr = o.getJSONArray("road")
        val road = List(roadArr.length()) { i ->
            val r = roadArr.getJSONArray(i)
            RoadPoint(
                x = r.getDouble(0).toFloat(),
                y = r.getDouble(1).toFloat(),
                z = r.getDouble(2).toFloat(),
                tx = r.getDouble(3).toFloat(),
                tz = r.getDouble(4).toFloat(),
            )
        }
        val hArr = o.getJSONArray("heights")
        val heights = FloatArray(hArr.length()) { i -> hArr.getDouble(i).toFloat() }
        BiomeSpec(
            index = o.getInt("index"),
            key = o.getString("key"),
            name = o.getString("name"),
            zhName = zhName,
            glbAsset = o.getString("glb"),
            bossType = o.getString("boss"),
            moonColor = o.getInt("moonColor"),
            moonIntensity = o.getDouble("moonIntensity").toFloat(),
            hemiSky = o.getInt("hemiSky"),
            fillColor = o.getInt("fillColor"),
            spray = o.getString("spray"),
            wispHex = o.getInt("wispHex"),
            pathLength = o.getDouble("pathLength").toFloat(),
            beacon = vec("beacon"),
            cave = vec("cave"),
            gate = vec("gate"),
            fallAt = fallAt,
            fires = fires,
            pads = pads,
            road = road,
            heightGridN = o.getInt("heightGridN"),
            heights = heights,
        )
    }

    fun loadTowerMounts(assets: AssetManager): Map<TowerKind, List<TowerMountInfo>> {
        val txt = assets.open("cinderwatch3d/towers/towers.json").bufferedReader().use { it.readText() }
        val root = JSONObject(txt)
        return TowerKind.entries.associateWith { kind ->
            val arr = root.getJSONArray(kind.key)
            List(arr.length()) { lvl ->
                val o = arr.getJSONObject(lvl)
                val fl = o.optJSONArray("flame")
                val la = o.optJSONArray("lightAt")
                TowerMountInfo(
                    glbAsset = o.getString("glb"),
                    flame = fl?.let { Vec3Data(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat()) },
                    flameSize = o.optDouble("flameSize", 0.4).toFloat(),
                    lightAt = la?.let { Vec3Data(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat()) },
                    top = o.optDouble("top", 2.5).toFloat(),
                )
            }
        }
    }
}

internal const val RAD_TO_DEG = (180.0 / PI).toFloat()
