package com.allenxr.cinderwatchxr.content

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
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
    var towerMounts by remember { mutableStateOf<TowerMountMap?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var mapMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val loadedBiomes = withContext(Dispatchers.IO) {
                CinderwatchAssetCatalog.loadBiomes(context.assets)
            }
            val loadedMounts = withContext(Dispatchers.IO) {
                CinderwatchAssetCatalog.loadTowerMounts(context.assets)
            }
            val synth = CinderwatchAudio().apply { start() }
            val simulation = CinderwatchSim(context, loadedBiomes, synth)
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

    LaunchedEffect(sim, scene) {
        val activeSim = sim
        val activeScene = scene
        if (activeSim != null && activeScene != null) {
            activeSim.startInitialBiome(0)
            hud = activeSim.snapshot()

            var lastNs = System.nanoTime()
            var hudTimer = 0f
            var telemetryTimer = 0f
            var frameCount = 0

            while (true) {
                withFrameNanos { nowNs ->
                    val dt = ((nowNs - lastNs) * 0.000000001f).coerceIn(0.001f, 0.05f)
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
                            "[3D] fps=$fps biome=${activeSim.biome.name} wave=${activeSim.currentWaveDisplay} lives=${activeSim.lives} gold=${activeSim.gold} slain=${activeSim.slain} towers=${activeSim.towers.size} mons=${activeSim.monsters.size} manual=${activeSim.manual}",
                        )
                        telemetryTimer = 0f
                        frameCount = 0
                    }
                }
            }
        }
    }

    val activeSim = sim
    val activeMounts = towerMounts
    val errMsg = loadError

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (errMsg != null) {
            Text(text = errMsg, color = Color(0xFFFFD9A8), fontSize = 22.sp)
        } else if (activeSim != null && activeMounts != null) {
            CinderwatchSpatialView(
                scope = scope,
                activeMounts = activeMounts,
                activeSim = activeSim,
                hud = hud,
                mapMenuOpen = mapMenuOpen,
                getScene = { scene },
                onSceneCreated = { scene = it },
                onMapMenuChanged = { open ->
                    mapMenuOpen = open
                    scene?.setMapMenuOpen(open)
                },
                onHudRefresh = { hud = activeSim.snapshot() },
            )
        }
    }
}
