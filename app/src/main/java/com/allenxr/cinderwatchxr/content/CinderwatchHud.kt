package com.allenxr.cinderwatchxr.content

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.material.backgroundMaterial

private data class MapEntryInfo(
    val index: Int,
    val zhName: String,
    val enName: String,
    val endless: Boolean = false,
)

private val MAP_LIST = listOf(
    MapEntryInfo(0, "灰烬关隘", "Ashen Pass"),
    MapEntryInfo(1, "霜落雪原", "Frostfall"),
    MapEntryInfo(2, "幽光泥沼", "Mirefen"),
    MapEntryInfo(3, "熔痕裂谷", "Emberscar"),
    MapEntryInfo(4, "暮沙荒原", "Duskmesa", endless = true),
)

/**
 * Combined Info Bar + clean gap + Compact Control Toolbar + Expandable 5-Map Unlock Menu,
 * anchored at the farthest-back top edge of the Volume and tilted upward toward the viewer.
 */
@Composable
internal fun TopFarCombinedHud(
    hud: HudSnapshot,
    mapMenuOpen: Boolean,
    onToggleMapMenu: () -> Unit,
    onSelectMap: (Int) -> Unit,
    onToggleCommand: () -> Unit,
    onTogglePause: () -> Unit,
    onCycleSpeed: () -> Unit,
    onCallWave: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(860.dp)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Info Bar (信息栏)
        val infoShape = RoundedCornerShape(22.dp)
        Row(
            modifier = Modifier
                .clip(infoShape)
                .backgroundMaterial()
                .background(Color(0xDE0B0D14))
                .border(1.5.dp, Color(0xCC8A6A3A), infoShape)
                .padding(horizontal = 24.dp, vertical = 11.dp)
                .semantics { contentDescription = "Battle Info Bar" }
                .testTag("info-bar"),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "🔥 ${hud.lives}",
                color = if (hud.lives <= 5) Color(0xFFE5553C) else Color(0xFFFFD9A8),
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "🪙 ${hud.gold}",
                color = Color(0xFFE8B04A),
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "💀 ${hud.slain}",
                color = Color(0xFFEFE4CD),
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Box(Modifier.width(1.5.dp).height(22.dp).background(Color(0x668A6A3A)))
            Text(
                text = if (hud.isEndlessMap) "Wave ${hud.wave} · 无限流" else "Wave ${hud.wave} / 50",
                color = Color(0xFFFFD970),
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = hud.biomeZh,
                color = Color(0xFFEFE4CD),
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (hud.manual) "✋ 你已接管" else "🤖 AI 托管",
                color = if (hud.manual) Color(0xFF9FD08A) else Color(0xFFA79E8A),
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        // 2. Compact Control Toolbar (控制栏 — separated from Info Bar by a clean 12dp gap)
        val barShape = RoundedCornerShape(24.dp)
        Row(
            modifier = Modifier
                .clip(barShape)
                .backgroundMaterial()
                .background(Color(0xDE0B0D14))
                .border(1.5.dp, Color(0xCC8A6A3A), barShape)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .semantics { contentDescription = "Commander Control Toolbar" }
                .testTag("control-toolbar"),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarBtn(
                label = if (hud.manual) "你已接管" else "AI 托管",
                desc = if (hud.manual) "Switch to AI commander" else "Take manual command",
                tag = "toggle-command",
                highlighted = hud.manual,
                widthDp = 120,
                onClick = onToggleCommand,
            )
            ToolbarBtn(
                label = if (hud.paused) "继续" else "暂停",
                desc = if (hud.paused) "Resume battle" else "Pause battle",
                tag = "toggle-pause",
                highlighted = hud.paused,
                widthDp = 86,
                onClick = onTogglePause,
            )
            ToolbarBtn(
                label = "${hud.speed}x",
                desc = "Cycle game speed 1x 2x 3x",
                tag = "cycle-speed",
                highlighted = hud.speed > 1,
                widthDp = 74,
                onClick = onCycleSpeed,
            )
            ToolbarBtn(
                label = if (hud.callable) "召下波 +${hud.callBonus}g" else "召下波",
                desc = "Call next wave early for +30 gold",
                tag = "call-wave",
                highlighted = hud.callable,
                widthDp = 142,
                onClick = onCallWave,
            )
            Box(Modifier.width(1.5.dp).height(30.dp).background(Color(0x668A6A3A)))
            ToolbarBtn(
                label = if (mapMenuOpen) "地图：${hud.biomeZh} ▲" else "地图：${hud.biomeZh} ▾",
                desc = "Open 5-map selection menu with unlock progress",
                tag = "map-menu-toggle",
                highlighted = mapMenuOpen,
                widthDp = 216,
                onClick = onToggleMapMenu,
            )
        }

        // 3. Expandable 5-Map Menu with Unlock Progression & Best Wave per Map
        if (mapMenuOpen) {
            val menuShape = RoundedCornerShape(22.dp)
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .clip(menuShape)
                    .backgroundMaterial()
                    .background(Color(0xEC0C0F18))
                    .border(1.8.dp, Color(0xFFE8B04A), menuShape)
                    .padding(horizontal = 18.dp, vertical = 14.dp)
                    .semantics { contentDescription = "Five-Map Progression Menu" }
                    .testTag("map-menu-panel"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "选择地图（前一张地图达到 Wave 10 解锁下一关）",
                    color = Color(0xFFA79E8A),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                MAP_LIST.forEach { entry ->
                    val unlocked = hud.unlockedMaps.getOrElse(entry.index) { false }
                    val active = hud.biomeIndex == entry.index
                    val best = hud.bestWaves.getOrElse(entry.index) { 0 }
                    val bestLabel = when {
                        !unlocked -> "🔒 需上一关 W10"
                        best <= 0 -> "未挑战"
                        entry.endless -> "∞ 最佳 W$best"
                        else -> "最佳 W$best"
                    }
                    val leftLabel = buildString {
                        append("${entry.index + 1}. ${entry.zhName}")
                        if (entry.endless) append("（无限流）")
                        if (active) append(" · 当前")
                    }
                    val rowBorder = when {
                        active -> Color(0xFFE8B04A)
                        unlocked -> Color(0x885D4C35)
                        else -> Color(0x443A342C)
                    }
                    Button(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .border(1.3.dp, rowBorder, RoundedCornerShape(15.dp))
                            .semantics {
                                contentDescription = "Map ${entry.index + 1} ${entry.zhName}, $bestLabel"
                            }
                            .testTag("map-item-${entry.index}"),
                        onClick = { onSelectMap(entry.index) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = leftLabel,
                                color = when {
                                    active -> Color(0xFFFFE2A0)
                                    unlocked -> Color(0xFFEFE4CD)
                                    else -> Color(0xFF7D7568)
                                },
                                fontSize = 17.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            )
                            Text(
                                text = bestLabel,
                                color = when {
                                    !unlocked -> Color(0xFF9C7A52)
                                    best >= 10 -> Color(0xFF9FD08A)
                                    else -> Color(0xFFE8B04A)
                                },
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        // 4. Transient Wave / Unlock Banner (when map menu is closed)
        val banner = hud.banner
        if (banner != null && !mapMenuOpen) {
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
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * Compact 3D mini-card floating directly above the clicked 3D pad or tower model.
 * - Shows 7-8 char functional intro for every tower archetype.
 * - Displays exact next-level stat upgrades, Lv.4 (1000g) & Lv.5 (5000g), and 3000g 5x-speed 10s Frenzy.
 * - Clearly distinguishes affordable (gold glow) vs unaffordable (dimmed slate + crimson price/缺钱).
 */
@Composable
internal fun FloatingPadMiniCard(
    hud: HudSnapshot,
    onBuild: (TowerKind) -> Unit,
    onUpgrade: () -> Unit,
    onFrenzy: () -> Unit,
    onSell: () -> Unit,
    onClose: () -> Unit,
) {
    if (hud.selectedPadId < 0) {
        Box(Modifier.width(1.dp).height(1.dp))
        return
    }

    val cardShape = RoundedCornerShape(22.dp)
    val kind = hud.selectedTowerKind

    Column(
        modifier = Modifier
            .width(430.dp)
            .clip(cardShape)
            .backgroundMaterial()
            .background(Color(0xF00B0E17))
            .border(1.8.dp, Color(0xFFE8B04A), cardShape)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics { contentDescription = "3D Floating Tower Action Card" }
            .testTag("floating-pad-menu"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (kind == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "在此建造防御塔",
                        color = Color(0xFFFFD970),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "点击空地可随时关闭此面板",
                        color = Color(0xFF9E9688),
                        fontSize = 12.sp,
                    )
                }
                ToolbarBtn("✕", "Close build card", "pad-close", false, 46, onClose)
            }
            // 2x2 build grid with crisp 7-8 char functional intro & unmistakable affordability UI
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BuildMiniBtn(TowerKind.ARCHER, hud.gold, onBuild)
                BuildMiniBtn(TowerKind.BOMBARD, hud.gold, onBuild)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BuildMiniBtn(TowerKind.SPIRE, hud.gold, onBuild)
                BuildMiniBtn(TowerKind.GUARD, hud.gold, onBuild)
            }
        } else {
            val lvNum = hud.selectedTowerLevel + 1
            val frenzyActive = hud.selectedFrenzyLeft > 0.05f
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${kind.titleZh}  Lv.$lvNum / 5",
                            color = if (lvNum >= 5) Color(0xFFFFE57F) else if (lvNum == 4) Color(0xFF8BEFFF) else Color(0xFFFFE2A0),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (frenzyActive) {
                            Text(
                                text = "⚡狂暴 ${String.format("%.1f", hud.selectedFrenzyLeft)}s",
                                color = Color(0xFFFF9040),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Text(
                        text = kind.descZh,
                        color = Color(0xFFB4AA98),
                        fontSize = 13.sp,
                    )
                }
                ToolbarBtn("✕", "Close tower card", "pad-close", false, 46, onClose)
            }

            // Next-level stat preview pill
            if (hud.selectedUpgradePreview.isNotEmpty()) {
                val prevShape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(prevShape)
                        .background(Color(0xB8181D2B))
                        .border(1.dp, Color(0x668A6A3A), prevShape)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = hud.selectedUpgradePreview,
                        color = Color(0xFF9FD08A),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Row 1: Upgrade (Lv.2..Lv.5, clear 缺钱 indicator) + Sell
            val maxed = hud.selectedTowerLevel >= 4
            val canUp = !maxed && hud.gold >= hud.selectedUpgradeCost
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AffordActionBtn(
                    title = if (maxed) "已满级 Lv.5" else "升至 Lv.${lvNum + 1}",
                    priceOrNote = if (maxed) "最高等级" else if (canUp) "${hud.selectedUpgradeCost}g" else "${hud.selectedUpgradeCost}g 缺钱",
                    desc = if (maxed) "Tower maxed" else "Upgrade tower",
                    tag = "upgrade-tower",
                    affordable = canUp,
                    dimmedDisabled = maxed,
                    widthDp = 224,
                    onClick = onUpgrade,
                )
                ToolbarBtn(
                    label = if (hud.sellArmed) "确认 +${hud.selectedSellRefund}g" else "出售 +${hud.selectedSellRefund}g",
                    desc = "Sell tower",
                    tag = "sell-tower",
                    highlighted = hud.sellArmed,
                    widthDp = 166,
                    onClick = onSell,
                )
            }

            // Row 2: 3000g 5x Attack Speed Frenzy (10s)
            val canFrenzy = hud.gold >= CinderwatchSim.FRENZY_COST
            AffordActionBtn(
                title = if (frenzyActive) "⚡ 狂暴加速中（续时10秒）" else "⚡ 狂暴（5倍攻速 · 10秒）",
                priceOrNote = if (canFrenzy) "${CinderwatchSim.FRENZY_COST}g" else "${CinderwatchSim.FRENZY_COST}g 缺钱",
                desc = "Spend 3000 gold for 5x attack speed frenzy for 10 seconds",
                tag = "frenzy-tower",
                affordable = canFrenzy,
                dimmedDisabled = false,
                widthDp = 398,
                frenzyAccent = true,
                onClick = onFrenzy,
            )
        }
    }
}

@Composable
private fun BuildMiniBtn(kind: TowerKind, gold: Int, onBuild: (TowerKind) -> Unit) {
    val cost = kind.cost[0]
    val can = gold >= cost
    val shape = RoundedCornerShape(16.dp)
    val bgColor = if (can) Color(0xCC241C10) else Color(0xB8111319)
    val borderColor = if (can) Color(0xFFE8B04A) else Color(0x664A4240)
    val titleColor = if (can) Color(0xFFFFE6A8) else Color(0xFF706B66)
    val priceColor = if (can) Color(0xFFFFC95C) else Color(0xFFE8594F)
    val descColor = if (can) Color(0xFFC9BEA8) else Color(0xFF5D5956)

    Button(
        modifier = Modifier
            .width(195.dp)
            .height(64.dp)
            .clip(shape)
            .background(bgColor)
            .border(if (can) 1.5.dp else 1.dp, borderColor, shape)
            .semantics { contentDescription = "Build ${kind.titleEn} for $cost gold" }
            .testTag("build-${kind.key}"),
        onClick = { onBuild(kind) },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = kind.titleZh,
                    color = titleColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (can) "${cost}g" else "${cost}g 缺钱",
                    color = priceColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = kind.descZh,
                color = descColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun AffordActionBtn(
    title: String,
    priceOrNote: String,
    desc: String,
    tag: String,
    affordable: Boolean,
    dimmedDisabled: Boolean,
    widthDp: Int,
    frenzyAccent: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val bgColor = when {
        dimmedDisabled -> Color(0xAA161820)
        affordable && frenzyAccent -> Color(0xCC4A190C)
        affordable -> Color(0xCC241C10)
        else -> Color(0xB8111319)
    }
    val borderColor = when {
        dimmedDisabled -> Color(0x55524C44)
        affordable && frenzyAccent -> Color(0xFFFF7A2F)
        affordable -> Color(0xFFE8B04A)
        else -> Color(0x664A4240)
    }
    val titleColor = when {
        dimmedDisabled -> Color(0xFF9C9488)
        affordable && frenzyAccent -> Color(0xFFFFE082)
        affordable -> Color(0xFFFFE6A8)
        else -> Color(0xFF706B66)
    }
    val priceColor = when {
        dimmedDisabled -> Color(0xFF8B8478)
        affordable -> Color(0xFFFFC95C)
        else -> Color(0xFFE8594F)
    }
    Button(
        modifier = Modifier
            .width(widthDp.dp)
            .height(50.dp)
            .clip(shape)
            .background(bgColor)
            .border(if (affordable) 1.5.dp else 1.dp, borderColor, shape)
            .semantics { contentDescription = desc }
            .testTag(tag),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 15.sp,
                fontWeight = if (affordable) FontWeight.Bold else FontWeight.Medium,
            )
            Text(
                text = priceOrNote,
                color = priceColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ToolbarBtn(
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
            .height(48.dp)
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
