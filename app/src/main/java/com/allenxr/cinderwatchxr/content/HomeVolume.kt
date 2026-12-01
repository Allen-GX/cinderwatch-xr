package com.allenxr.cinderwatchxr.content

import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.layout.zOffset
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter

private val BIOME_LABELS = listOf("灰烬", "霜落", "泥沼", "熔痕", "暮沙")
private val BIOME_ENGLISH = listOf("Ashen Pass", "Frostfall", "Mirefen", "Emberscar", "Duskmesa")

@Composable
fun HomeVolume() {
    var gameState by remember { mutableStateOf(CinderwatchState()) }
    var webViewRef by remember { mutableStateOf<CinderwatchWebView?>(null) }
    var frameScene by remember { mutableStateOf<DioramaFrameScene?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            frameScene?.destroy()
            frameScene = null
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    // Drive gentle 3D volumetric ember animation & biome trim sync on the diorama frame
    LaunchedEffect(frameScene) {
        val scene = frameScene ?: return@LaunchedEffect
        val startNs = System.nanoTime()
        while (true) {
            withFrameNanos { nowNs ->
                val sec = (nowNs - startNs) * 1e-9f
                scene.update(sec)
            }
        }
    }

    LaunchedEffect(frameScene, gameState.biomeIndex) {
        frameScene?.setBiome(gameState.biomeIndex)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Sculpted 3D obsidian-brass volumetric shadow box & floating 3D embers
        SpatialView(
            modifier = Modifier.fillMaxSize(),
            initial = { content, _ ->
                try {
                    val created = DioramaFrameScene()
                    frameScene = created
                    content.addEntity(created.root)
                } catch (e: Exception) {
                    Log.e(LOG_TAG, "Failed to initialize 3D diorama frame", e)
                }
            },
        )

        // 2. Native WebGL2 Cinderwatch battlefield seated at Volume center Z (0.15m from back plane),
        //    recessed 3.6cm inside the sculpted 3D obsidian-brass bezel front lip and 5.2cm in front of rear_backing.
        val converter = LocalPhysicalLengthConverter.current
        val centerZOffsetDp = converter.lengthToDp(0.15f, LengthUnit.Meters)
        val bezelInsetDp = converter.lengthToDp(0.062f, LengthUnit.Meters)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bezelInsetDp)
                .zOffset { centerZOffsetDp.toPx() }
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF020308))
                .semantics { contentDescription = "Cinderwatch 3D Battlefield Diorama" }
                .testTag("cinderwatch-viewport"),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    CinderwatchWebView(ctx) { updated ->
                        gameState = updated
                    }.apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        webViewRef = this
                    }
                },
                onRelease = { view ->
                    view.onPause()
                    view.destroy()
                    if (webViewRef === view) webViewRef = null
                },
            )
        }
    }

    // 3. External bottom PICO SpatialUI Augment Commander Dock (floats below frame, never occludes battlefield)
    Augment(
        anchor = NormalizedPoint3D.BottomFront,
        alignment = AugmentContentAlignment.TopCenter,
        offset = DpOffset3D(0.dp, 22.dp, 0.dp),
        enableMaterialBackground = false,
        focusable = true,
    ) {
        CommanderAugmentDock(
            state = gameState,
            onToggleCommand = { webViewRef?.runCommand("toggleCommand()") },
            onTogglePause = { webViewRef?.runCommand("togglePause()") },
            onCycleSpeed = { webViewRef?.runCommand("cycleSpeed()") },
            onCallWave = { webViewRef?.runCommand("callWave()") },
            onZoomIn = { webViewRef?.runCommand("zoomIn()") },
            onZoomOut = { webViewRef?.runCommand("zoomOut()") },
            onFollowFight = { webViewRef?.runCommand("followFight()") },
            onToggleMute = { webViewRef?.runCommand("toggleMute()") },
            onSwitchBiome = { idx -> webViewRef?.runCommand("switchBiome($idx)") },
        )
    }
}

@Composable
private fun CommanderAugmentDock(
    state: CinderwatchState,
    onToggleCommand: () -> Unit,
    onTogglePause: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCallWave: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onFollowFight: () -> Unit,
    onToggleMute: () -> Unit,
    onSwitchBiome: (Int) -> Unit,
) {
    val dockShape = RoundedCornerShape(26.dp)
    Row(
        modifier = Modifier
            .clip(dockShape)
            .backgroundMaterial()
            .background(Color(0xDE0B0D14))
            .border(1.5.dp, Color(0xBB8A6A3A), dockShape)
            .padding(horizontal = 16.dp, vertical = 11.dp)
            .semantics { contentDescription = "Cinderwatch XR Commander Dock" }
            .testTag("commander-dock"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DockButton(
            label = if (state.manual) "你已接管" else "AI 托管",
            desc = if (state.manual) "Hand command back to AI commander" else "Take manual command of towers",
            tag = "toggle-command",
            highlighted = state.manual,
            widthDp = 112,
            onClick = onToggleCommand,
        )
        DockButton(
            label = if (state.paused) "继续" else "暂停",
            desc = if (state.paused) "Resume battle" else "Pause battle",
            tag = "toggle-pause",
            highlighted = state.paused,
            widthDp = 76,
            onClick = onTogglePause,
        )
        DockButton(
            label = "${state.speed}x",
            desc = "Cycle game speed 1x 2x 3x",
            tag = "cycle-speed",
            highlighted = state.speed > 1,
            widthDp = 64,
            onClick = onCycleSpeed,
        )
        DockButton(
            label = "召下波",
            desc = "Call next wave early for bonus gold",
            tag = "call-wave",
            highlighted = state.callable,
            widthDp = 90,
            onClick = onCallWave,
        )

        // Subtle vertical divider
        Box(
            modifier = Modifier
                .width(1.5.dp)
                .height(32.dp)
                .background(Color(0x668A6A3A)),
        )

        // 5 Biome switcher pills — trigger real Cinderwatch crumble & rise into any land
        BIOME_LABELS.forEachIndexed { idx, label ->
            val selected = state.biomeIndex == idx
            DockButton(
                label = label,
                desc = "Switch battlefield biome to ${BIOME_ENGLISH[idx]}",
                tag = "biome-$idx",
                highlighted = selected,
                widthDp = 70,
                onClick = { onSwitchBiome(idx) },
            )
        }

        Box(
            modifier = Modifier
                .width(1.5.dp)
                .height(32.dp)
                .background(Color(0x668A6A3A)),
        )

        DockButton(
            label = "−",
            desc = "Zoom out battlefield camera",
            tag = "zoom-out",
            highlighted = false,
            widthDp = 52,
            onClick = onZoomOut,
        )
        DockButton(
            label = "+",
            desc = "Zoom in battlefield camera",
            tag = "zoom-in",
            highlighted = false,
            widthDp = 52,
            onClick = onZoomIn,
        )
        if (state.camManual) {
            DockButton(
                label = "追焦",
                desc = "Return camera to follow the fight",
                tag = "follow-fight",
                highlighted = true,
                widthDp = 74,
                onClick = onFollowFight,
            )
        }
        DockButton(
            label = if (state.muted) "静音" else "音效",
            desc = if (state.muted) "Unmute audio" else "Mute audio",
            tag = "toggle-mute",
            highlighted = !state.muted,
            widthDp = 74,
            onClick = onToggleMute,
        )
    }
}

@Composable
private fun DockButton(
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
            fontSize = 17.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
        )
    }
}
