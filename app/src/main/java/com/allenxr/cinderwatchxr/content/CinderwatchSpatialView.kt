package com.allenxr.cinderwatchxr.content

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import kotlinx.coroutines.CoroutineScope

@Composable
internal fun CinderwatchSpatialView(
    scope: CoroutineScope,
    activeMounts: TowerMountMap,
    activeSim: CinderwatchSim,
    hud: HudSnapshot,
    mapMenuOpen: Boolean,
    getScene: () -> CinderwatchScene?,
    onSceneCreated: (CinderwatchScene) -> Unit,
    onMapMenuChanged: (Boolean) -> Unit,
    onHudRefresh: () -> Unit,
) {
    val context = LocalContext.current
    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(activeSim) {
                detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any()) { tap ->
                    val sc = getScene()
                    if (sc != null) {
                        val padId = sc.resolveTappedPadId(tap.targetEntity)
                        if (padId >= 0) {
                            onMapMenuChanged(false)
                            activeSim.selectPad(padId)
                        } else {
                            onMapMenuChanged(false)
                            activeSim.clearSelection()
                        }
                        onHudRefresh()
                    }
                }
            }
            .pointerInput(Unit) {
                detectSpatialScaleGesture(context) { scale ->
                    val sc = getScene()
                    if (sc != null) {
                        sc.adjustZoom(scale.scaleValue)
                    }
                }
            },
        initial = { content, attachments ->
            val created = CinderwatchScene(scope, activeMounts, activeSim)
            onSceneCreated(created)
            content.addEntity(created.root)

            attachments.entity("TopFarHud")?.let { hudEnt ->
                created.attachTopFarHud(hudEnt)
                content.addEntity(hudEnt)
                hudEnt.components.set(
                    AccessibilityComponent(label = "3D趣味塔防 状态与控制栏", value = "运行中").apply {
                        isAccessibilityElement = true
                    }
                )
                content.setAccessibilityActions(hudEnt, "cinderwatch.top_far_hud") {
                    customActions =
                        listOf(
                            CustomAccessibilityAction("切换地图菜单") {
                                onMapMenuChanged(!mapMenuOpen)
                                true
                            },
                            CustomAccessibilityAction("切换暂停状态") {
                                activeSim.togglePause()
                                onHudRefresh()
                                true
                            },
                            CustomAccessibilityAction("切换AI托管") {
                                activeSim.toggleCommand()
                                onHudRefresh()
                                true
                            },
                            CustomAccessibilityAction("提前召下波") {
                                activeSim.callWaveEarly()
                                onHudRefresh()
                                true
                            },
                        )
                }
            }
            attachments.entity("PadFloatMenu")?.let { padMenuEnt ->
                created.attachPadFloatMenu(padMenuEnt)
                content.addEntity(padMenuEnt)
                padMenuEnt.components.set(
                    AccessibilityComponent(label = "塔基悬浮建造面板", value = "待选中").apply {
                        isAccessibilityElement = true
                    }
                )
                content.setAccessibilityActions(padMenuEnt, "cinderwatch.pad_float_menu") {
                    customActions =
                        listOf(
                            CustomAccessibilityAction("选中首个塔基") {
                                val pads = activeSim.biome.pads
                                if (pads.isNotEmpty()) {
                                    onMapMenuChanged(false)
                                    activeSim.selectPad(pads[0].id)
                                    onHudRefresh()
                                }
                                true
                            },
                            CustomAccessibilityAction("关闭塔基面板") {
                                activeSim.clearSelection()
                                onHudRefresh()
                                true
                            },
                        )
                }
            }
        },
        attachments = {
            AttachmentPanel(id = "TopFarHud") {
                TopFarCombinedHud(
                    hud = hud,
                    mapMenuOpen = mapMenuOpen,
                    onToggleMapMenu = { onMapMenuChanged(!mapMenuOpen) },
                    onSelectMap = { idx ->
                        if (activeSim.requestBiomeSwitch(idx)) {
                            onMapMenuChanged(false)
                        }
                        onHudRefresh()
                    },
                    onToggleCommand = {
                        activeSim.toggleCommand()
                        onHudRefresh()
                    },
                    onTogglePause = {
                        activeSim.togglePause()
                        onHudRefresh()
                    },
                    onCycleSpeed = {
                        activeSim.cycleSpeed()
                        onHudRefresh()
                    },
                    onCallWave = {
                        activeSim.callWaveEarly()
                        onHudRefresh()
                    },
                )
            }
            AttachmentPanel(id = "PadFloatMenu") {
                FloatingPadMiniCard(
                    hud = hud,
                    onBuild = { kind ->
                        activeSim.buildOnSelected(kind)
                        onHudRefresh()
                    },
                    onUpgrade = {
                        activeSim.upgradeSelected()
                        onHudRefresh()
                    },
                    onFrenzy = {
                        activeSim.activateFrenzySelected()
                        onHudRefresh()
                    },
                    onSell = {
                        activeSim.sellSelected()
                        onHudRefresh()
                    },
                    onClose = {
                        activeSim.clearSelection()
                        onHudRefresh()
                    },
                )
            }
        },
    )
}
