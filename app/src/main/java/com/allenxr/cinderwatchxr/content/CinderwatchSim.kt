package com.allenxr.cinderwatchxr.content

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

internal enum class GamePhase { PLAY, CLEAR, DEFEAT, CRUMBLE, RISE }

internal class SimTower(
    val id: Int,
    val pad: PadSpec,
    val kind: TowerKind,
    var level: Int = 0,
    var spent: Int = kind.cost[0],
    var buildProgress: Float = 0f,
    var cool: Float = 0.25f,
    var frozenT: Float = 0f,
    var kills: Int = 0,
    var alive: Boolean = true,
) {
    val range: Float get() = kind.range[level]
    val dmg: Float get() = kind.dmg[level]
    val rate: Float get() = kind.rate[level]
    val canUpgrade: Boolean get() = level < 2 && buildProgress >= 0.99f
    val upgradeCost: Int get() = if (level < 2) kind.cost[level + 1] else 0
    val sellRefund: Int get() = (spent * 0.6f).toInt()
}

internal class SimMonster(
    val id: Int,
    val def: MonsterDef,
    var s: Float,
    var lat: Float,
    var maxHp: Float,
    var hp: Float = maxHp,
    var x: Float = 0f,
    var y: Float = 0f,
    var z: Float = 0f,
    var yaw: Float = 0f,
    var animPhase: Float = 0f,
    var chillT: Float = 0f,
    var hasteT: Float = 0f,
    var hitFlashT: Float = 0f,
    var summonCool: Float = 5.5f,
    var engagedByFootmanId: Int = -1,
    var dead: Boolean = false,
)

internal class SimFootman(
    val id: Int,
    val towerId: Int,
    val homeX: Float,
    val homeZ: Float,
    var x: Float,
    var y: Float,
    var z: Float,
    var yaw: Float = 0f,
    var maxHp: Float,
    var hp: Float = maxHp,
    var dmg: Float,
    var targetMonsterId: Int = -1,
    var atkCool: Float = 0.2f,
    var animPhase: Float = 0f,
    var dead: Boolean = false,
)

internal class SimArrow(
    var sx: Float, var sy: Float, var sz: Float,
    var tx: Float, var ty: Float, var tz: Float,
    var x: Float, var y: Float, var z: Float,
    var t: Float = 0f,
    val dur: Float = 0.34f,
    val targetId: Int,
    val dmg: Float,
    var done: Boolean = false,
)

internal class SimShell(
    var sx: Float, var sy: Float, var sz: Float,
    var tx: Float, var ty: Float, var tz: Float,
    var x: Float, var y: Float, var z: Float,
    var t: Float = 0f,
    val dur: Float = 0.62f,
    val dmg: Float,
    val splash: Float,
    var done: Boolean = false,
)

internal class SimBolt(
    val points: List<Vec3Data>,
    var life: Float = 0.24f,
)

internal class SimParticle(
    var x: Float, var y: Float, var z: Float,
    var vx: Float, var vy: Float, var vz: Float,
    var life: Float,
    val maxLife: Float,
    val size: Float,
    val colorRgb: Int,
    val grav: Float = 10f,
)

internal data class HudSnapshot(
    val biomeIndex: Int = 0,
    val biomeName: String = "Ashen Pass",
    val biomeZh: String = "灰烬关隘",
    val wave: Int = 1,
    val lives: Int = 20,
    val gold: Int = 300,
    val slain: Int = 0,
    val enemiesLeft: Int = 0,
    val phase: GamePhase = GamePhase.PLAY,
    val manual: Boolean = false,
    val paused: Boolean = false,
    val speed: Int = 1,
    val muted: Boolean = false,
    val callable: Boolean = false,
    val callBonus: Int = 0,
    val selectedPadId: Int = -1,
    val selectedTowerKind: TowerKind? = null,
    val selectedTowerLevel: Int = 0,
    val selectedUpgradeCost: Int = 0,
    val selectedSellRefund: Int = 0,
    val sellArmed: Boolean = false,
    val banner: String? = null,
    val towersBuilt: Int = 0,
)

/**
 * Pure Kotlin real-time Tower Defense engine ported from Cinderwatch's 60-towers/61-monsters/62-game.
 * Runs natively at 90Hz with zero WebView overhead.
 */
internal class CinderwatchSim(
    private val biomes: List<BiomeSpec>,
    private val audio: CinderwatchAudio,
) {
    private val rng = Random(20261201)
    private var nextEntityId = 1

    var biomeIndex: Int = 0
        private set
    var biome: BiomeSpec = biomes[0]
        private set
    private var pendingBiomeIndex: Int = 0

    var phase: GamePhase = GamePhase.PLAY
        private set
    var phaseT: Float = 0f
        private set
    var level: Int = 0
        private set
    var waveInBiome: Int = 0
        private set
    var lives: Int = 20
        private set
    var gold: Int = 320
        private set
    var slain: Int = 0
        private set
    var manual: Boolean = false
        private set
    var paused: Boolean = false
        private set
    var speed: Int = 1
        private set
    var selectedPadId: Int = -1
        private set
    var previewKind: TowerKind = TowerKind.ARCHER
        private set
    var sellArmed: Boolean = false
        private set

    var bannerText: String? = null
        private set
    private var bannerT: Float = 0f

    var battleFlashIntensity: Float = 0f
        private set
    var battleFlashColor: Int = 0xFF8C32
        private set
    var battleFlashPos: Vec3Data = Vec3Data(0f, 3f, 0f)
        private set
    var islandShake: Float = 0f
        private set

    val towers = mutableListOf<SimTower>()
    val monsters = mutableListOf<SimMonster>()
    val footmen = mutableListOf<SimFootman>()
    val arrows = mutableListOf<SimArrow>()
    val shells = mutableListOf<SimShell>()
    val bolts = mutableListOf<SimBolt>()
    val particles = mutableListOf<SimParticle>()

    // Callbacks for 3D scene synchronization
    var onBiomeSwapped: ((BiomeSpec) -> Unit)? = null
    var onTowerSpawnedOrUpgraded: ((SimTower) -> Unit)? = null
    var onTowerRemoved: ((Int) -> Unit)? = null
    var onMonsterSpawned: ((SimMonster) -> Unit)? = null
    var onMonsterRemoved: ((Int) -> Unit)? = null
    var onFootmanSpawned: ((SimFootman) -> Unit)? = null
    var onFootmanRemoved: ((Int) -> Unit)? = null

    private data class SpawnEntry(val t: Float, val type: String, val hpMul: Float)
    private val spawnQueue = ArrayDeque<SpawnEntry>()
    private var waveT: Float = 0f
    private var spawning: Boolean = false
    private var bossWave: Boolean = false
    private var nextWaveIn: Float = 2.0f
    private var aiThinkT: Float = 0.25f

    val totalWave: Int get() = level * 5 + waveInBiome.coerceAtLeast(1)

    fun startInitialBiome(startIndex: Int = 0) {
        biomeIndex = startIndex.coerceIn(0, biomes.lastIndex)
        biome = biomes[biomeIndex]
        onBiomeSwapped?.invoke(biome)
        beginBattle(first = true)
    }

    private fun beginBattle(first: Boolean) {
        clearCombatEntities()
        lives = 20
        gold = 310 + level * 70
        waveInBiome = 0
        spawning = false
        bossWave = false
        nextWaveIn = if (first) 1.2f else 1.8f
        aiThinkT = 0.2f
        phase = GamePhase.PLAY
        phaseT = 0f
        selectedPadId = -1
        sellArmed = false

        // Spawn an immediate vanguard squad so the 3D battlefield is alive from second 0!
        val vanguard = 4 + level.coerceAtMost(3)
        for (i in 0 until vanguard) {
            val type = if (i == vanguard - 1 && level > 0) "knight" else "skel"
            spawnMonster(type, hpMul = 1f + 0.18f * level, startS = 1.6f + i * 1.15f)
        }
        showBanner("${biome.zhName} · ${biome.name}", 3.0f)
    }

    private fun clearCombatEntities() {
        towers.forEach { onTowerRemoved?.invoke(it.id) }
        towers.clear()
        monsters.forEach { onMonsterRemoved?.invoke(it.id) }
        monsters.clear()
        footmen.forEach { onFootmanRemoved?.invoke(it.id) }
        footmen.clear()
        arrows.clear()
        shells.clear()
        bolts.clear()
        particles.clear()
        spawnQueue.clear()
    }

    fun selectPad(padId: Int) {
        if (phase != GamePhase.PLAY) return
        if (padId < 0 || padId >= biome.pads.size) {
            selectedPadId = -1
            sellArmed = false
            return
        }
        manual = true
        if (selectedPadId == padId) {
            selectedPadId = -1
            sellArmed = false
        } else {
            selectedPadId = padId
            sellArmed = false
            audio.play(SfxKind.CLICK, 0.7f)
        }
    }

    fun clearSelection() {
        selectedPadId = -1
        sellArmed = false
    }

    fun setPreviewTower(kind: TowerKind) {
        previewKind = kind
    }

    fun buildOnSelected(kind: TowerKind): Boolean {
        val pad = biome.pads.getOrNull(selectedPadId) ?: return false
        manual = true
        previewKind = kind
        return buildTower(pad, kind, byPlayer = true)
    }

    fun upgradeSelected(): Boolean {
        val tower = towers.firstOrNull { it.pad.id == selectedPadId && it.alive } ?: return false
        manual = true
        return upgradeTower(tower, byPlayer = true)
    }

    fun sellSelected(): Boolean {
        val tower = towers.firstOrNull { it.pad.id == selectedPadId && it.alive } ?: return false
        manual = true
        if (!sellArmed) {
            sellArmed = true
            audio.play(SfxKind.CLICK, 0.7f)
            return false
        }
        gold += tower.sellRefund
        tower.alive = false
        towers.remove(tower)
        onTowerRemoved?.invoke(tower.id)
        // Remove tower's footmen
        val it = footmen.iterator()
        while (it.hasNext()) {
            val f = it.next()
            if (f.towerId == tower.id) {
                f.dead = true
                onFootmanRemoved?.invoke(f.id)
                it.remove()
            }
        }
        spawnBurst(tower.pad.x, tower.pad.y + 0.6f, tower.pad.z, 10, 0xE8B04A, 3.2f)
        audio.play(SfxKind.COIN, 0.8f)
        selectedPadId = -1
        sellArmed = false
        return true
    }

    fun toggleCommand() {
        manual = !manual
        if (!manual) {
            selectedPadId = -1
            sellArmed = false
        }
        audio.play(SfxKind.CLICK, 0.7f)
    }

    fun togglePause() {
        paused = !paused
        audio.play(SfxKind.CLICK, 0.6f)
    }

    fun cycleSpeed() {
        speed = (speed % 3) + 1
        if (paused) paused = false
        audio.play(SfxKind.CLICK, 0.6f)
    }

    fun callWaveEarly(): Boolean {
        if (phase != GamePhase.PLAY || spawning || bossWave || nextWaveIn <= 0.4f) {
            audio.play(SfxKind.DENY, 0.5f)
            return false
        }
        manual = true
        val bonus = (nextWaveIn * 3f).toInt().coerceAtLeast(1)
        gold += bonus
        nextWaveIn = 0.05f
        audio.play(SfxKind.COIN, 0.7f)
        return true
    }

    fun requestBiomeSwitch(targetIndex: Int) {
        val idx = ((targetIndex % biomes.size) + biomes.size) % biomes.size
        if (phase == GamePhase.CRUMBLE || phase == GamePhase.RISE) return
        paused = false
        pendingBiomeIndex = idx
        selectedPadId = -1
        sellArmed = false
        enterPhase(GamePhase.CRUMBLE)
    }

    private fun enterPhase(next: GamePhase) {
        phase = next
        phaseT = 0f
        when (next) {
            GamePhase.CLEAR -> {
                showBanner("关卡守住了！", 2.4f)
                pendingBiomeIndex = (biomeIndex + 1) % biomes.size
            }
            GamePhase.DEFEAT -> {
                showBanner("烽火熄灭 · 重燃战局", 3.0f)
                audio.play(SfxKind.CRUMBLE, 0.9f)
                pendingBiomeIndex = (biomeIndex + 1) % biomes.size
            }
            GamePhase.CRUMBLE -> {
                selectedPadId = -1
                sellArmed = false
                audio.play(SfxKind.CRUMBLE, 0.9f)
                islandShake = 1.0f
                spawnBurst(0f, 1.5f, 0f, 24, 0x9A8E7C, 5.5f)
            }
            GamePhase.RISE -> {
                clearCombatEntities()
                biomeIndex = pendingBiomeIndex
                biome = biomes[biomeIndex]
                onBiomeSwapped?.invoke(biome)
                audio.play(SfxKind.BUILD, 0.95f)
                showBanner("${biome.zhName} · ${biome.name}", 3.0f)
            }
            GamePhase.PLAY -> {}
        }
    }

    private fun showBanner(text: String, dur: Float) {
        bannerText = text
        bannerT = dur
    }

    fun update(rawDt: Float) {
        val rdt = rawDt.coerceIn(0.001f, 0.04f)
        if (bannerT > 0f) {
            bannerT -= rdt
            if (bannerT <= 0f) bannerText = null
        }
        battleFlashIntensity = (battleFlashIntensity - rdt * 3.8f).coerceAtLeast(0f)
        islandShake = (islandShake - rdt * 2.4f).coerceAtLeast(0f)

        if (paused) return
        repeat(speed) { step(rdt) }
    }

    private fun step(dt: Float) {
        phaseT += dt
        when (phase) {
            GamePhase.PLAY -> {
                updateWaves(dt)
                updateAiCommander(dt)
                updateTowers(dt)
                updateFootmen(dt)
                updateMonsters(dt)
                updateProjectiles(dt)
                updateBoltsAndParticles(dt)
            }
            GamePhase.CLEAR -> {
                updateProjectiles(dt)
                updateBoltsAndParticles(dt)
                if (phaseT > 2.2f) {
                    level++
                    enterPhase(GamePhase.CRUMBLE)
                }
            }
            GamePhase.DEFEAT -> {
                updateBoltsAndParticles(dt)
                if (phaseT > 3.0f) {
                    level = 0
                    enterPhase(GamePhase.CRUMBLE)
                }
            }
            GamePhase.CRUMBLE -> {
                updateBoltsAndParticles(dt)
                if (phaseT > 1.55f) enterPhase(GamePhase.RISE)
            }
            GamePhase.RISE -> {
                updateBoltsAndParticles(dt)
                if (phaseT > 1.55f) {
                    triggerFlash(biome.beacon.x, biome.beacon.y + 1.2f, biome.beacon.z, 0xFFA040, 2.5f)
                    spawnBurst(biome.beacon.x, biome.beacon.y + 0.8f, biome.beacon.z, 18, 0xFF9A3C, 4.5f)
                    beginBattle(first = false)
                }
            }
        }
    }

    private fun startWave() {
        waveInBiome = (waveInBiome % 5) + 1
        bossWave = waveInBiome == 5
        spawning = true
        waveT = 0f
        spawnQueue.clear()

        val hpMul = (1f + 0.16f * (waveInBiome - 1)) * (1f + 0.28f * level)
        val pool = when (biome.key) {
            "frost" -> listOf("skel", "wolf", "golem", "wraith", "gargoyle", "brute")
            "fen" -> listOf("toad", "slime", "spider", "wisp", "brood", "skel")
            "ember" -> listOf("bomber", "gargoyle", "golem", "wisp", "knight", "ghoul")
            "dunes" -> listOf("mummy", "scarab", "ghoul", "bomber", "knight", "bat")
            else -> listOf("skel", "rat", "slime", "ghoul", "knight", "bat", "necro", "drummer")
        }

        var t = 0.4f
        if (bossWave) {
            spawnQueue.add(SpawnEntry(1.4f, biome.bossType, 1f + 0.35f * level))
            audio.play(SfxKind.BOSS_HORN, 0.9f)
            val bossName = MONSTER_DEFS[biome.bossType]?.name ?: "Boss"
            showBanner("Wave $totalWave · BOSS $bossName", 3.4f)
        } else {
            audio.play(SfxKind.HORN, 0.75f)
            showBanner("Wave $totalWave", 2.0f)
        }

        val groups = 3 + waveInBiome + level.coerceAtMost(3)
        for (g in 0 until groups) {
            val type = pool[rng.nextInt(pool.size.coerceAtMost(2 + waveInBiome + level))]
            val count = when (type) {
                "rat", "scarab", "spider", "wisp" -> rng.nextInt(4, 7)
                "golem", "brute", "brood", "necro" -> 1
                else -> rng.nextInt(2, 5)
            }
            for (k in 0 until count) {
                spawnQueue.add(SpawnEntry(t, type, hpMul))
                t += 0.42f + rng.nextFloat() * 0.25f
            }
            t += 1.0f + rng.nextFloat() * 0.8f
        }
        val sorted = spawnQueue.sortedBy { it.t }
        spawnQueue.clear()
        spawnQueue.addAll(sorted)
    }

    private fun updateWaves(dt: Float) {
        if (spawning) {
            waveT += dt
            while (spawnQueue.isNotEmpty() && spawnQueue.first().t <= waveT) {
                if (monsters.size >= 42) break
                val e = spawnQueue.removeFirst()
                spawnMonster(e.type, e.hpMul)
            }
            if (spawnQueue.isEmpty()) {
                spawning = false
                if (!bossWave) {
                    gold += 26 + waveInBiome * 9 + level * 10
                    nextWaveIn = 6.5f
                }
            }
        } else if (bossWave) {
            if (monsters.none { !it.dead }) {
                enterPhase(GamePhase.CLEAR)
            }
        } else {
            nextWaveIn -= dt
            if (nextWaveIn <= 0f) startWave()
        }
        if (lives <= 0 && phase == GamePhase.PLAY) {
            enterPhase(GamePhase.DEFEAT)
        }
    }

    private fun spawnMonster(type: String, hpMul: Float, startS: Float = 0.6f, latOverride: Float? = null) {
        val def = MONSTER_DEFS[type] ?: MONSTER_DEFS.getValue("skel")
        val lat = latOverride ?: ((rng.nextFloat() * 2f - 1f) * 0.72f)
        val pt = biome.pathAt(startS, lat)
        val y = pt.y + if (def.fly) 2.35f else 0f
        val m = SimMonster(
            id = nextEntityId++,
            def = def,
            s = startS,
            lat = lat,
            maxHp = def.hp * hpMul,
            x = pt.x,
            y = y,
            z = pt.z,
            yaw = atan2(pt.tx, pt.tz),
            animPhase = rng.nextFloat() * 6.28f,
        )
        monsters.add(m)
        onMonsterSpawned?.invoke(m)
    }

    private fun buildTower(pad: PadSpec, kind: TowerKind, byPlayer: Boolean): Boolean {
        if (phase != GamePhase.PLAY) return false
        if (towers.any { it.pad.id == pad.id && it.alive }) return false
        val cost = kind.cost[0]
        if (gold < cost) {
            if (byPlayer) audio.play(SfxKind.DENY, 0.6f)
            return false
        }
        gold -= cost
        val tower = SimTower(id = nextEntityId++, pad = pad, kind = kind, level = 0, spent = cost)
        towers.add(tower)
        onTowerSpawnedOrUpgraded?.invoke(tower)
        spawnBurst(pad.x, pad.y + 0.35f, pad.z, 12, 0xD8A860, 2.8f)
        audio.play(SfxKind.BUILD, 0.85f)
        if (byPlayer) {
            selectedPadId = -1
            sellArmed = false
        }
        return true
    }

    private fun upgradeTower(tower: SimTower, byPlayer: Boolean): Boolean {
        if (phase != GamePhase.PLAY || !tower.canUpgrade) return false
        val cost = tower.upgradeCost
        if (gold < cost) {
            if (byPlayer) audio.play(SfxKind.DENY, 0.6f)
            return false
        }
        gold -= cost
        tower.level++
        tower.spent += cost
        tower.buildProgress = 0.25f
        onTowerSpawnedOrUpgraded?.invoke(tower)
        spawnBurst(tower.pad.x, tower.pad.y + 1.1f, tower.pad.z, 14, 0xFFD27A, 3.4f)
        audio.play(SfxKind.BUILD, 0.9f)
        if (byPlayer) {
            selectedPadId = -1
            sellArmed = false
        }
        return true
    }

    private fun updateAiCommander(dt: Float) {
        if (manual || phase != GamePhase.PLAY) return
        aiThinkT -= dt
        if (aiThinkT > 0f) return
        aiThinkT = if (towers.size < 3) 0.35f else 0.9f

        val occupied = towers.map { it.pad.id }.toSet()
        val emptyPads = biome.pads.filter { it.id !in occupied }

        // Prefer building balanced 4-tower mix first, then upgrading
        if (emptyPads.isNotEmpty() && (towers.size < 6 || rng.nextFloat() < 0.65f)) {
            val counts = TowerKind.entries.associateWith { k -> towers.count { it.kind == k } }
            val desired = when {
                counts.getValue(TowerKind.ARCHER) == 0 -> TowerKind.ARCHER
                counts.getValue(TowerKind.GUARD) == 0 && towers.size >= 1 -> TowerKind.GUARD
                counts.getValue(TowerKind.BOMBARD) == 0 && towers.size >= 2 -> TowerKind.BOMBARD
                counts.getValue(TowerKind.SPIRE) == 0 && towers.size >= 3 -> TowerKind.SPIRE
                else -> TowerKind.entries.minByOrNull { counts.getValue(it) } ?: TowerKind.ARCHER
            }
            if (gold >= desired.cost[0]) {
                // Pick pad near middle of road for best coverage
                val targetS = biome.pathLength * (0.35f + rng.nextFloat() * 0.4f)
                val pad = emptyPads.minByOrNull { kotlin.math.abs(it.s - targetS) } ?: emptyPads.first()
                buildTower(pad, desired, byPlayer = false)
                return
            }
        }
        val upCandidate = towers.filter { it.canUpgrade && gold >= it.upgradeCost }.maxByOrNull { it.kills }
        if (upCandidate != null) {
            upgradeTower(upCandidate, byPlayer = false)
        }
    }

    private fun updateTowers(dt: Float) {
        for (t in towers) {
            if (!t.alive) continue
            if (t.buildProgress < 1f) {
                t.buildProgress = (t.buildProgress + dt * 1.45f).coerceAtMost(1f)
                continue
            }
            if (t.frozenT > 0f) {
                t.frozenT -= dt
                continue
            }
            t.cool -= dt
            if (t.cool > 0f) continue

            if (t.kind == TowerKind.GUARD) {
                val desiredCount = t.kind.footmen[t.level]
                val current = footmen.count { it.towerId == t.id && !it.dead }
                if (current < desiredCount) {
                    val rp = biome.pathAt(t.pad.s, ((current - 1) * 0.55f))
                    val f = SimFootman(
                        id = nextEntityId++,
                        towerId = t.id,
                        homeX = rp.x,
                        homeZ = rp.z,
                        x = t.pad.x,
                        y = t.pad.y,
                        z = t.pad.z,
                        maxHp = t.kind.footHp[t.level],
                        dmg = t.dmg,
                    )
                    footmen.add(f)
                    onFootmanSpawned?.invoke(f)
                    t.cool = t.rate
                } else {
                    t.cool = 1.0f
                }
                continue
            }

            // Acquire furthest-along enemy in range
            val r2 = t.range * t.range
            val target = monsters
                .filter { !it.dead && (t.kind.canHitAir || !it.def.fly) }
                .filter {
                    val dx = it.x - t.pad.x
                    val dz = it.z - t.pad.z
                    dx * dx + dz * dz <= r2
                }
                .maxByOrNull { it.s }
                ?: continue

            val fireY = t.pad.y + when (t.kind) {
                TowerKind.ARCHER -> 2.4f + t.level * 0.5f
                TowerKind.BOMBARD -> 1.9f + t.level * 0.35f
                TowerKind.SPIRE -> 3.0f + t.level * 0.6f
                TowerKind.GUARD -> 1.5f
            }

            when (t.kind) {
                TowerKind.ARCHER -> {
                    val shots = (t.level + 1).coerceAtMost(2)
                    repeat(shots) { si ->
                        val ox = (si - 0.5f) * 0.3f
                        arrows.add(
                            SimArrow(
                                sx = t.pad.x + ox, sy = fireY, sz = t.pad.z,
                                tx = target.x, ty = target.y + 0.65f, tz = target.z,
                                x = t.pad.x + ox, y = fireY, z = t.pad.z,
                                targetId = target.id,
                                dmg = t.dmg,
                            )
                        )
                    }
                    audio.play(SfxKind.BOW, 0.45f)
                }
                TowerKind.BOMBARD -> {
                    shells.add(
                        SimShell(
                            sx = t.pad.x, sy = fireY, sz = t.pad.z,
                            tx = target.x, ty = target.y + 0.25f, tz = target.z,
                            x = t.pad.x, y = fireY, z = t.pad.z,
                            dmg = t.dmg,
                            splash = t.kind.splash[t.level],
                        )
                    )
                    triggerFlash(t.pad.x, fireY, t.pad.z, 0xFF9030, 1.4f)
                    audio.play(SfxKind.CANNON, 0.72f)
                }
                TowerKind.SPIRE -> {
                    val maxJumps = t.kind.jumps[t.level]
                    val hitSet = HashSet<Int>()
                    val pts = mutableListOf(Vec3Data(t.pad.x, fireY, t.pad.z))
                    var cur: SimMonster? = target
                    var curDmg = t.dmg
                    var jump = 0
                    while (cur != null && jump < maxJumps) {
                        hitSet.add(cur.id)
                        pts.add(Vec3Data(cur.x, cur.y + 0.7f, cur.z))
                        cur.chillT = 1.6f
                        damageMonster(cur, curDmg, ignoreArmor = true, killerTower = t)
                        curDmg *= 0.84f
                        val cx = cur.x
                        val cz = cur.z
                        cur = monsters
                            .filter { !it.dead && it.id !in hitSet }
                            .minByOrNull { hypot(it.x - cx, it.z - cz) }
                            ?.takeIf { hypot(it.x - cx, it.z - cz) <= 4.4f }
                        jump++
                    }
                    bolts.add(SimBolt(pts))
                    triggerFlash(target.x, target.y + 1.0f, target.z, 0x70D0FF, 1.7f)
                    audio.play(SfxKind.ZAP, 0.62f)
                }
                TowerKind.GUARD -> {}
            }
            t.cool = t.rate
        }
    }

    private fun updateFootmen(dt: Float) {
        val it = footmen.iterator()
        while (it.hasNext()) {
            val f = it.next()
            if (f.dead) {
                onFootmanRemoved?.invoke(f.id)
                it.remove()
                continue
            }
            f.animPhase += dt * 7f
            f.atkCool -= dt
            var foe = monsters.firstOrNull { it.id == f.targetMonsterId && !it.dead && !it.def.fly }
            if (foe == null || hypot(foe.x - f.homeX, foe.z - f.homeZ) > 4.2f) {
                foe?.let { if (it.engagedByFootmanId == f.id) it.engagedByFootmanId = -1 }
                foe = monsters
                    .filter { !it.dead && !it.def.fly && (it.engagedByFootmanId == -1 || it.engagedByFootmanId == f.id) }
                    .minByOrNull { hypot(it.x - f.homeX, it.z - f.homeZ) }
                    ?.takeIf { hypot(it.x - f.homeX, it.z - f.homeZ) <= 3.6f }
                f.targetMonsterId = foe?.id ?: -1
                foe?.engagedByFootmanId = f.id
            }

            val gx = foe?.x ?: f.homeX
            val gz = foe?.z ?: f.homeZ
            val dx = gx - f.x
            val dz = gz - f.z
            val d = hypot(dx, dz)
            if (d > 0.62f) {
                val step = (3.0f * dt).coerceAtMost(d)
                f.x += dx / d * step
                f.z += dz / d * step
                f.yaw = atan2(dx, dz)
            } else if (foe != null && f.atkCool <= 0f) {
                f.atkCool = 0.85f
                damageMonster(foe, f.dmg, ignoreArmor = false, killerTower = towers.firstOrNull { it.id == f.towerId })
                f.hp -= (if (foe.def.boss) 24f else 9f)
                audio.play(SfxKind.SWORD, 0.35f)
                if (f.hp <= 0f) {
                    foe.engagedByFootmanId = -1
                    f.dead = true
                    spawnBurst(f.x, f.y + 0.4f, f.z, 6, 0x7FB6EA, 2.2f)
                    onFootmanRemoved?.invoke(f.id)
                    it.remove()
                    continue
                }
            }
            f.y = biome.heightAt(f.x, f.z)
        }
    }

    private fun updateMonsters(dt: Float) {
        // War drummer haste aura
        val drummers = monsters.filter { !it.dead && it.def.type == "drummer" }
        val it = monsters.iterator()
        val newlySpawned = mutableListOf<Triple<String, Float, Float>>()

        while (it.hasNext()) {
            val m = it.next()
            if (m.dead) {
                onMonsterRemoved?.invoke(m.id)
                it.remove()
                continue
            }
            if (m.chillT > 0f) m.chillT -= dt
            if (m.hasteT > 0f) m.hasteT -= dt
            if (m.hitFlashT > 0f) m.hitFlashT -= dt
            if (drummers.any { d -> d.id != m.id && hypot(d.x - m.x, d.z - m.z) < 4.5f }) {
                m.hasteT = 0.5f
            }
            if (m.def.healer && m.hp < m.maxHp) {
                m.hp = (m.hp + m.maxHp * 0.045f * dt).coerceAtMost(m.maxHp)
            }
            if (m.def.freezeAura) {
                for (t in towers) {
                    if (t.alive && hypot(t.pad.x - m.x, t.pad.z - m.z) < 4.2f) {
                        t.frozenT = 0.6f
                    }
                }
            }
            if (m.def.spawnsType != null) {
                m.summonCool -= dt
                if (m.summonCool <= 0f && monsters.size + newlySpawned.size < 42) {
                    m.summonCool = 6.2f
                    newlySpawned.add(Triple(m.def.spawnsType, m.s, m.lat))
                }
            }

            val blocked = !m.def.fly && m.engagedByFootmanId != -1 &&
                footmen.any { f -> f.id == m.engagedByFootmanId && !f.dead && hypot(f.x - m.x, f.z - m.z) < 1.15f }

            if (!blocked) {
                var spd = m.def.speed
                if (m.chillT > 0f) spd *= 0.58f
                if (m.hasteT > 0f) spd *= 1.32f
                if (m.def.type == "ghoul" && m.hp < m.maxHp * 0.65f) spd *= 1.35f
                m.s += spd * dt
            }
            m.animPhase += dt * (if (m.def.fly) 11f else 8.5f)

            val pt = biome.pathAt(m.s, m.lat)
            m.x = pt.x
            m.z = pt.z
            m.y = pt.y + if (m.def.fly) (2.35f + sin(m.animPhase * 0.7f) * 0.25f) else 0f
            m.yaw = atan2(pt.tx, pt.tz)

            if (m.s >= biome.pathLength - 0.8f) {
                // Reached keep beacon!
                lives = (lives - (if (m.def.boss) 5 else 1)).coerceAtLeast(0)
                m.dead = true
                spawnBurst(biome.gate.x, biome.gate.y + 0.9f, biome.gate.z, 10, 0xFF4528, 3.8f)
                islandShake = (islandShake + 0.45f).coerceAtMost(1f)
                audio.play(SfxKind.DENY, 0.75f)
                onMonsterRemoved?.invoke(m.id)
                it.remove()
            }
        }

        for ((spType, spS, spLat) in newlySpawned) {
            spawnMonster(spType, hpMul = 0.85f + 0.2f * level, startS = (spS - 0.4f).coerceAtLeast(0.5f), latOverride = spLat)
        }
    }

    private fun damageMonster(m: SimMonster, rawDmg: Float, ignoreArmor: Boolean, killerTower: SimTower?) {
        if (m.dead) return
        val dmg = if (ignoreArmor) rawDmg else rawDmg * (1f - m.def.armor)
        m.hp -= dmg
        m.hitFlashT = 0.14f
        if (m.hp <= 0f) {
            m.dead = true
            slain++
            gold += m.def.gold
            killerTower?.let { it.kills++ }
            spawnBurst(m.x, m.y + 0.55f, m.z, if (m.def.boss) 28 else 8, if (m.def.boss) 0xFFAA44 else 0xE8C884, if (m.def.boss) 5.5f else 3.0f)
            // Golden coin pop!
            particles.add(SimParticle(m.x, m.y + 0.9f, m.z, 0f, 3.6f, 0f, 0.75f, 0.75f, 0.22f, 0xFFD84A, grav = 7f))
            audio.play(SfxKind.COIN, if (m.def.boss) 0.9f else 0.35f)

            if (m.def.splits && m.def.scale > 0.8f && monsters.size < 40) {
                spawnMonster("scarab", hpMul = 1.0f, startS = (m.s - 0.3f).coerceAtLeast(0.5f), latOverride = m.lat - 0.35f)
                spawnMonster("scarab", hpMul = 1.0f, startS = (m.s + 0.2f).coerceAtLeast(0.5f), latOverride = m.lat + 0.35f)
            }
            if (m.def.bomber) {
                triggerFlash(m.x, m.y + 0.8f, m.z, 0xFF7028, 1.8f)
                spawnBurst(m.x, m.y + 0.6f, m.z, 16, 0xFF8833, 4.5f)
                audio.play(SfxKind.CANNON, 0.65f)
            }
        }
    }

    private fun updateProjectiles(dt: Float) {
        val ai = arrows.iterator()
        while (ai.hasNext()) {
            val a = ai.next()
            a.t += dt
            val target = monsters.firstOrNull { it.id == a.targetId && !it.dead }
            if (target != null) {
                a.tx = target.x
                a.ty = target.y + 0.65f
                a.tz = target.z
            }
            val u = (a.t / a.dur).coerceIn(0f, 1f)
            a.x = a.sx + (a.tx - a.sx) * u
            a.z = a.sz + (a.tz - a.sz) * u
            a.y = a.sy + (a.ty - a.sy) * u + sin(u * PI.toFloat()) * 1.45f
            if (u >= 1f) {
                target?.let { damageMonster(it, a.dmg, ignoreArmor = false, killerTower = null) }
                spawnBurst(a.tx, a.ty, a.tz, 4, 0xFF9A3C, 2.0f)
                ai.remove()
            }
        }

        val si = shells.iterator()
        while (si.hasNext()) {
            val s = si.next()
            s.t += dt
            val u = (s.t / s.dur).coerceIn(0f, 1f)
            s.x = s.sx + (s.tx - s.sx) * u
            s.z = s.sz + (s.tz - s.sz) * u
            s.y = s.sy + (s.ty - s.sy) * u + sin(u * PI.toFloat()) * 3.8f
            if (u >= 1f) {
                val sr2 = s.splash * s.splash
                for (m in monsters.toList()) {
                    if (!m.dead && !m.def.fly) {
                        val dx = m.x - s.tx
                        val dz = m.z - s.tz
                        val d2 = dx * dx + dz * dz
                        if (d2 <= sr2) {
                            val falloff = 1f - 0.45f * (d2 / sr2)
                            damageMonster(m, s.dmg * falloff, ignoreArmor = true, killerTower = null)
                        }
                    }
                }
                triggerFlash(s.tx, s.ty + 0.8f, s.tz, 0xFF7B28, 2.2f)
                spawnBurst(s.tx, s.ty + 0.3f, s.tz, 14, 0xFF8C32, 4.8f)
                islandShake = (islandShake + 0.25f).coerceAtMost(0.8f)
                si.remove()
            }
        }
    }

    private fun updateBoltsAndParticles(dt: Float) {
        val bi = bolts.iterator()
        while (bi.hasNext()) {
            val b = bi.next()
            b.life -= dt
            if (b.life <= 0f) bi.remove()
        }
        val pi = particles.iterator()
        while (pi.hasNext()) {
            val p = pi.next()
            p.life -= dt
            if (p.life <= 0f) {
                pi.remove()
                continue
            }
            p.vy -= p.grav * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.z += p.vz * dt
        }
    }

    private fun triggerFlash(x: Float, y: Float, z: Float, color: Int, intensity: Float) {
        battleFlashPos = Vec3Data(x, y, z)
        battleFlashColor = color
        battleFlashIntensity = intensity
    }

    private fun spawnBurst(x: Float, y: Float, z: Float, count: Int, color: Int, speed: Float) {
        val cap = (56 - particles.size).coerceAtLeast(0)
        val n = count.coerceAtMost(cap)
        for (i in 0 until n) {
            val ang = rng.nextFloat() * (2f * PI.toFloat())
            val sp = speed * (0.35f + rng.nextFloat() * 0.75f)
            val life = 0.35f + rng.nextFloat() * 0.42f
            particles.add(
                SimParticle(
                    x = x, y = y, z = z,
                    vx = cos(ang) * sp,
                    vy = speed * (0.45f + rng.nextFloat() * 0.8f),
                    vz = sin(ang) * sp,
                    life = life,
                    maxLife = life,
                    size = 0.14f + rng.nextFloat() * 0.12f,
                    colorRgb = color,
                )
            )
        }
    }

    fun snapshot(): HudSnapshot {
        val selTower = towers.firstOrNull { it.pad.id == selectedPadId && it.alive }
        val callable = phase == GamePhase.PLAY && !spawning && !bossWave && nextWaveIn > 0.4f
        return HudSnapshot(
            biomeIndex = biomeIndex,
            biomeName = biome.name,
            biomeZh = biome.zhName,
            wave = totalWave,
            lives = lives,
            gold = gold,
            slain = slain,
            enemiesLeft = monsters.size + spawnQueue.size,
            phase = phase,
            manual = manual,
            paused = paused,
            speed = speed,
            muted = audio.muted,
            callable = callable,
            callBonus = if (callable) (nextWaveIn * 3f).toInt() else 0,
            selectedPadId = selectedPadId,
            selectedTowerKind = selTower?.kind,
            selectedTowerLevel = selTower?.level ?: 0,
            selectedUpgradeCost = selTower?.upgradeCost ?: 0,
            selectedSellRefund = selTower?.sellRefund ?: 0,
            sellArmed = sellArmed,
            banner = bannerText,
            towersBuilt = towers.size,
        )
    }
}
