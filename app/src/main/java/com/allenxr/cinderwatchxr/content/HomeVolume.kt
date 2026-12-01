package com.allenxr.cinderwatchxr.content

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HomeVolume() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var audio by remember { mutableStateOf<CinderwatchAudio?>(null) }
    var sim by remember { mutableStateOf<CinderwatchSim?>(null) }
    var scene by remember { mutableStateOf<CinderwatchScene?>(null) }
    var hud by remember { mutableStateOf(HudSnapshot()) }
    var towerMounts by remember { mutableStateOf<Map<TowerKind, List<TowerMountInfo>>?>(null) }
    var biomes by remember { mutableStateOf<List<BiomeSpec>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }

    // Load 5 biome layouts + 12 tower mount specs asynchronously on IO thread
    LaunchedEffect(Unit) {
        try {
            val (loadedBiomes, loadedMounts) = withContext(Dispatchers.IO) {
                CinderwatchAssetCatalog.loadBiomes(context.assets) to
                    CinderwatchAssetCatalog.loadTowerMounts(context.assets)
            }
            val synth = CinderwatchAudio().apply { start() }
            val simulation = CinderwatchSim(loadedBiomes, synth)
            biomes = loadedBiomes
            towerMounts = loadedMounts
            audio = synth
            sim = simulation
            Log.i(LOG_TAG, "Loaded ${loadedBiomes.size} 3D biomes and ${loadedMounts.size} tower families")
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Failed to initialize Cinderwatch 3D catalog", e)
            loadError = "3D 沙盘资源读取失败：${e.message}"
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            scene?.destroy()
            scene = null
            audio?.close()
            audio = null
        }
    }

    // Native 90Hz ECS simulation & 3D scene sync loop
    LaunchedEffect(sim, scene) {
        val activeSim = sim ?: return@LaunchedEffect
        val activeScene = scene ?: return@LaunchedEffect
        activeSim.startInitialBiome(0)
        hud = activeSim.snapshot()

        var lastNs = System.nanoTime()
        var hudTimer = 0f
        var telemetryTimer = 0f
        var frameCount = 0

        while (true) {
            withFrameNanos { nowNs ->
                val dt = ((nowNs - lastNs) * 1e-9f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs

                activeSim.update(dt)
                activeScene.syncFrame(dt)

                hudTimer += dt
                if (hudTimer >= 0.1f) {
                    hudTimer = 0f
                    hud = activeSim.snapshot()
                }
                telemetryTimer += dt
                frameCount++
                if (telemetryTimer >= 5.0f) {
                    val fps = (frameCount / telemetryTimer).toInt()
                    Log.i(
                        LOG_TAG,
                        "[3D] fps=$fps biome=${activeSim.biome.name} wave=${activeSim.totalWave} lives=${activeSim.lives} gold=${activeSim.gold} slain=${activeSim.slain} towers=${activeSim.towers.size} mons=${activeSim.monsters.size} manual=${activeSim.manual}"
                    )
                    telemetryTimer = 0f
                    frameCount = 0
                }
            }
        }
    }

    val activeSim = sim
    val activeMounts = towerMounts

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (loadError != null) {
            Text(text = loadError!!, color = Color(0xFFFFD9A8), fontSize = 22.sp)
        } else if (activeSim != null && activeMounts != null) {
            // Pure Native 3D Volumetric Tabletop Diorama with 3 separate spatial gesture recognizers
            SpatialView(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(activeSim) {
                        detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any()) { tap ->
                            val sc = scene ?: return@detectSpatialTapGesture
                            val padId = sc.resolveTappedPadId(tap.targetEntity)
                            if (padId >= 0) {
                                activeSim.selectPad(padId)
                            } else {
                                activeSim.clearSelection()
                            }
                            hud = activeSim.snapshot()
                        }
                    }
                    .pointerInput(Unit) {
                        detectSpatialDragGesture(context, targetedToEntity = TargetEntity.any()) { drag ->
                            val sc = scene ?: return@detectSpatialDragGesture
                            sc.targetYawDeg += drag.dragAmount.x * 0.24f
                            sc.targetPitchDeg = (sc.targetPitchDeg + drag.dragAmount.y * 0.14f).coerceIn(8f, 52f)
                        }
                    }
                    .pointerInput(Unit) {
                        detectSpatialScaleGesture(context) { scale ->
                            val sc = scene ?: return@detectSpatialScaleGesture
                            sc.adjustZoom(scale.scaleValue)
                        }
                    },
                initial = { content, _ ->
                    val created = CinderwatchScene(scope, activeMounts, activeSim)
                    scene = created
                    content.addEntity(created.root)
                },
            )
        }
    }

    // Top Floating SpatialUI Status Ribbon (cleanly above the floating 3D island)
    Augment(
        anchor = NormalizedPoint3D.TopFront,
        alignment = AugmentContentAlignment.BottomCenter,
        offset = DpOffset3D(0.dp, (-16).dp, 0.dp),
        enableMaterialBackground = false,
        focusable = false,
    ) {
        TopStatusRibbon(hud = hud)
    }

    // Bottom Floating SpatialUI Commander & 3D Pad Build/Upgrade Dock
    Augment(
        anchor = NormalizedPoint3D.BottomFront,
        alignment = AugmentContentAlignment.TopCenter,
        offset = DpOffset3D(0.dp, 18.dp, 0.dp),
        enableMaterialBackground = false,
        focusable = true,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hud.selectedPadId >= 0 && activeSim != null) {
                PadActionBar(
                    hud = hud,
                    onBuild = { kind ->
                        activeSim.buildOnSelected(kind)
                        hud = activeSim.snapshot()
                    },
                    onUpgrade = {
                        activeSim.upgradeSelected()
                        hud = activeSim.snapshot()
                    },
                    onSell = {
                        activeSim.sellSelected()
                        hud = activeSim.snapshot()
                    },
                    onClose = {
                        activeSim.clearSelection()
                        hud = activeSim.snapshot()
                    },
                )
            }

            CommanderDock(
                hud = hud,
                onToggleCommand = {
                    activeSim?.toggleCommand()
                    activeSim?.let { hud = it.snapshot() }
                },
                onTogglePause = {
                    activeSim?.togglePause()
                    activeSim?.let { hud = it.snapshot() }
                },
                onCycleSpeed = {
                    activeSim?.cycleSpeed()
                    activeSim?.let { hud = it.snapshot() }
                },
                onCallWave = {
                    activeSim?.callWaveEarly()
                    activeSim?.let { hud = it.snapshot() }
                },
                onSwitchBiome = { idx ->
                    activeSim?.requestBiomeSwitch(idx)
                    activeSim?.let { hud = it.snapshot() }
                },
                onRotateStep = { delta ->
                    scene?.let { it.targetYawDeg += delta }
                },
                onResetView = {
                    scene?.resetCameraView()
                },
                onZoom = { factor ->
                    scene?.adjustZoom(factor)
                },
                onToggleMute = {
                    audio?.let { it.muted = !it.muted }
                    activeSim?.let { hud = it.snapshot() }
                },
                onQuickSelectPad = {
                    val s = activeSim ?: return@CommanderDock
                    val occupied = s.towers.map { it.pad.id }.toSet()
                    val empty = s.biome.pads.firstOrNull { it.id !in occupied }
                        ?: s.biome.pads.firstOrNull()
                    if (empty != null) {
                        s.selectPad(empty.id)
                        hud = s.snapshot()
                    }
                },
            )
        }
    }
}

@Composable
private fun TopStatusRibbon(hud: HudSnapshot) {
    val pill = RoundedCornerShape(22.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .clip(pill)
                .backgroundMaterial()
                .background(Color(0xD80B0D14))
                .border(1.5.dp, Color(0xBB8A6A3A), pill)
                .padding(horizontal = 24.dp, vertical = 10.dp)
                .semantics { contentDescription = "Cinderwatch 3D Battle Status" }
                .testTag("status-ribbon"),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "🔥 ${hud.lives}",
                color = if (hud.lives <= 5) Color(0xFFE5553C) else Color(0xFFFFD9A8),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "🪙 ${hud.gold}",
                color = Color(0xFFE8B04A),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "💀 ${hud.slain}",
                color = Color(0xFFEFE4CD),
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Box(Modifier.width(1.5.dp).height(22.dp).background(Color(0x668A6A3A)))
            Text(
                text = "第 ${hud.wave} 波 · ${hud.biomeZh}",
                color = Color(0xFFE8B04A),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (hud.manual) "✋ 你已接管" else "🤖 AI 托管（凝视并捏合 3D 塔基即可建塔）",
                color = if (hud.manual) Color(0xFF9FD08A) else Color(0xFFA79E8A),
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        val banner = hud.banner
        if (banner != null) {
            val bShape = RoundedCornerShape(16.dp)
            Box(
                modifier = Modifier
                    .clip(bShape)
                    .background(Color(0xE0141722))
                    .border(1.5.dp, Color(0xFFE8B04A), bShape)
                    .padding(horizontal = 22.dp, vertical = 8.dp),
            ) {
                Text(
                    text = banner,
                    color = Color(0xFFFFE2A0),
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun PadActionBar(
    hud: HudSnapshot,
    onBuild: (TowerKind) -> Unit,
    onUpgrade: () -> Unit,
    onSell: () -> Unit,
    onClose: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .backgroundMaterial()
            .background(Color(0xE80C0F18))
            .border(1.8.dp, Color(0xFFE8B04A), shape)
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .semantics { contentDescription = "3D Tower Pad Build and Upgrade Menu" }
            .testTag("pad-action-bar"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val kind = hud.selectedTowerKind
        if (kind == null) {
            Text(
                text = "建造防御塔",
                color = Color(0xFFE8B04A),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            TowerKind.entries.forEach { k ->
                val cost = k.cost[0]
                val canAfford = hud.gold >= cost
                DockBtn(
                    label = "${k.titleZh} ${cost}g",
                    desc = "Build ${k.titleEn} for $cost gold",
                    tag = "build-${k.key}",
                    highlighted = canAfford,
                    widthDp = 126,
                    onClick = { onBuild(k) },
                )
            }
        } else {
            val stars = "★".repeat(hud.selectedTowerLevel + 1) + "☆".repeat(2 - hud.selectedTowerLevel)
            Text(
                text = "${kind.titleZh} $stars",
                color = Color(0xFFFFE2A0),
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
            )
            val maxed = hud.selectedTowerLevel >= 2
            val canUp = !maxed && hud.gold >= hud.selectedUpgradeCost
            DockBtn(
                label = if (maxed) "已满级" else "升级 ${hud.selectedUpgradeCost}g",
                desc = if (maxed) "Tower at max level" else "Upgrade tower for ${hud.selectedUpgradeCost} gold",
                tag = "upgrade-tower",
                highlighted = canUp,
                widthDp = 132,
                onClick = onUpgrade,
            )
            DockBtn(
                label = if (hud.sellArmed) "确认出售 +${hud.selectedSellRefund}g" else "出售 +${hud.selectedSellRefund}g",
                desc = "Sell tower for ${hud.selectedSellRefund} gold",
                tag = "sell-tower",
                highlighted = hud.sellArmed,
                widthDp = 156,
                onClick = onSell,
            )
        }
        DockBtn(
            label = "关闭",
            desc = "Close pad menu",
            tag = "close-pad-menu",
            highlighted = false,
            widthDp = 74,
            onClick = onClose,
        )
    }
}

@Composable
private fun CommanderDock(
    hud: HudSnapshot,
    onToggleCommand: () -> Unit,
    onTogglePause: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCallWave: () -> Unit,
    onSwitchBiome: (Int) -> Unit,
    onRotateStep: (Float) -> Unit,
    onResetView: () -> Unit,
    onZoom: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onQuickSelectPad: () -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .backgroundMaterial()
            .background(Color(0xDE0B0D14))
            .border(1.5.dp, Color(0xBB8A6A3A), shape)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { contentDescription = "Cinderwatch 3D Commander Dock" }
            .testTag("commander-dock"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DockBtn(
            label = if (hud.manual) "你已接管" else "AI 托管",
            desc = if (hud.manual) "Hand command back to AI commander" else "Take manual command",
            tag = "toggle-command",
            highlighted = hud.manual,
            widthDp = 106,
            onClick = onToggleCommand,
        )
        DockBtn(
            label = "选塔基",
            desc = "Select an available 3D tower pad",
            tag = "quick-pad",
            highlighted = hud.selectedPadId >= 0,
            widthDp = 82,
            onClick = onQuickSelectPad,
        )
        DockBtn(
            label = if (hud.paused) "继续" else "暂停",
            desc = if (hud.paused) "Resume battle" else "Pause battle",
            tag = "toggle-pause",
            highlighted = hud.paused,
            widthDp = 72,
            onClick = onTogglePause,
        )
        DockBtn(
            label = "${hud.speed}x",
            desc = "Cycle speed 1x 2x 3x",
            tag = "cycle-speed",
            highlighted = hud.speed > 1,
            widthDp = 62,
            onClick = onCycleSpeed,
        )
        DockBtn(
            label = if (hud.callable) "召波+${hud.callBonus}" else "召下波",
            desc = "Call next wave early",
            tag = "call-wave",
            highlighted = hud.callable,
            widthDp = 96,
            onClick = onCallWave,
        )

        Box(Modifier.width(1.5.dp).height(30.dp).background(Color(0x668A6A3A)))

        CinderwatchAssetCatalog.BIOME_SHORT_ZH.forEachIndexed { idx, label ->
            DockBtn(
                label = label,
                desc = "Switch 3D diorama biome to $label",
                tag = "biome-$idx",
                highlighted = hud.biomeIndex == idx,
                widthDp = 66,
                onClick = { onSwitchBiome(idx) },
            )
        }

        Box(Modifier.width(1.5.dp).height(30.dp).background(Color(0x668A6A3A)))

        DockBtn("⟲", "Rotate diorama left", "rot-left", false, 50) { onRotateStep(-45f) }
        DockBtn("⟳", "Rotate diorama right", "rot-right", false, 50) { onRotateStep(45f) }
        DockBtn("−", "Zoom out diorama", "zoom-out", false, 48) { onZoom(0.82f) }
        DockBtn("+", "Zoom in diorama", "zoom-in", false, 48) { onZoom(1.22f) }
        DockBtn("复位", "Reset 3D diorama view", "reset-view", false, 68, onResetView)
        DockBtn(
            label = if (hud.muted) "静音" else "音效",
            desc = if (hud.muted) "Unmute procedural audio" else "Mute procedural audio",
            tag = "toggle-mute",
            highlighted = !hud.muted,
            widthDp = 68,
            onClick = onToggleMute,
        )
    }
}

@Composable
private fun DockBtn(
    label: String,
    desc: String,
    tag: String,
    highlighted: Boolean,
    widthDp: Int,
    onClick: () -> Unit,
) {
    val borderColor = if (highlighted) Color(0xFFE8B04A) else Color(0x775D4C35)
    val textColor = if (highlighted) Color(0xFFFFE2A0) else Color(0xFFEFE4CD)
    Button(
        modifier = Modifier
            .width(widthDp.dp)
            .height(46.dp)
            .border(1.2.dp, borderColor, RoundedCornerShape(16.dp))
            .semantics { contentDescription = desc }
            .testTag(tag),
        onClick = onClick,
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 16.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
        )
    }
}
