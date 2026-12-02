# CinderwatchXR 迭代日志（ITERATION_LOG.md）

> 完整记录与用户的每一次交互反馈、架构迭代、真机踩坑排查与验收证据。

---

## Iteration 0 — 需求立项与上游分析（2026-12-01 20:04–20:09）
- **用户需求**：参考 `kevintngo/cinderwatch` 拉到本地，初始化 Git 与工程经验文档并持续记录迭代过程；自主决策原生放进 PICO Volume 或全功能移植，重点将 HTML 鼠标交互改为眼手交互，借助已连接真机调试并交付 APK。
- **动作**：克隆 `kevintngo/cinderwatch` 至 `reference-cinderwatch/`；使用 `pico-cli project create --template volumetric --sdk 6.2.8` 初始化 `CinderwatchXR`（包名 `com.allenxr.cinderwatchxr`）；初始化 Git（`main` 分支，commit `a9125ed`）。

---

## Iteration 1–3（v1.0 WebView 方案，已归档为标签 `v1.0-webview-archive`）（2026-12-01 20:09–20:26）
- **实现**：基于 Chromium WebView `138.70.18-rc` 原生承载原版 9-pass WebGL2 引擎，外围搭建 3D 黑曜石黄铜画框与漂浮余烬，改造 `web-src/72-ui.js` 眼手防抖与像素准星，并定制专属 3D 分层像素烽火启动图标（`tools/make_icons.py`）。
- **真机排查**：定位并修复 Volumetric 容器 Compose背板 Z 轴原点偏移（通过 `LocalPhysicalLengthConverter` 对齐至中心），通过无障碍审计并产出 `CinderwatchXR-v1.0.0-PICO-Volume.apk`（commit `a7f3a20`）。

---

## Iteration 4 — 用户真机佩戴反馈与彻底重构决策（2026-12-01 20:29–20:43）

### 用户真机反馈
> 「能眼手交互，但分辨率太低了，也太卡了。而且有个最大的问题，你这虽然是 volume，但也就外面多几个方块，本质还是在 2D 操作这个游戏啊，我是想你在 3D 的 volume 中，或者 Portal 传送门形态中，实现有 3D 深度感的真 3D 应用。重构！仔细思考如何最低成本移植改造。」

### 架构重构决策
1. **先打安全标签**：`git tag v1.0-webview-archive`，完整保留 v1.0 记录方便回溯。
2. **最低成本真 3D 移植方案**：
   - 编写无头 Node.js 导出管线 [tools/export_cinderwatch_3d.mjs](tools/export_cinderwatch_3d.mjs)，直接运行原工程 `buildBoard`、`blueprint` 与 `RIG_CAPTURE` 钩子，将 **5 大地貌浮空岛、12 个防御塔等级模型、26 个怪物/Boss/步兵模型** 连同程序化细节纹理、地貌积雪/青苔/岩浆覆盖与自发光通道全部烘焙为标准 glTF 2.0 `.glb` + 精确路网/塔基/高度场 JSON。
   - **彻底删除 WebView**，改用纯原生 Kotlin Spatial ECS：
     - [BiomeData.kt](app/src/main/java/com/allenxr/cinderwatchxr/content/BiomeData.kt)：加载 5 地貌 JSON、73×73 双线性高度场与 12 塔挂载点。
     - [CinderwatchAudio.kt](app/src/main/java/com/allenxr/cinderwatchxr/content/CinderwatchAudio.kt)：原生 `AudioTrack` 22.05 kHz 程序化音效与篝火风声合成器。
     - [CinderwatchSim.kt](app/src/main/java/com/allenxr/cinderwatchxr/content/CinderwatchSim.kt)：完整原生塔防仿真（AI 托管、4 塔×3 级、20 怪物+5 Boss、波次推进、3D 崩塌重组切换地貌）。
     - [CinderwatchScene.kt](app/src/main/java/com/allenxr/cinderwatchxr/content/CinderwatchScene.kt)：纯 3D 浮空微缩沙盘（`1.32m × 0.86m × 1.32m` Volume）、11 座带原生碰撞与眼动高亮的 3D 石塔基、单位 GLB 对象池、3D 贴地射程圈、3D 火箭/重炮/连锁闪电/瀑布/天气特效。
     - [HomeVolume.kt](app/src/main/java/com/allenxr/cinderwatchxr/content/HomeVolume.kt)：直连 3D 塔基的 `detectSpatialTapGesture` + 360° 沙盘旋转/倾角 `detectSpatialDragGesture` + 双手缩放 `detectSpatialScaleGesture` + 顶部/底部外部 SpatialUI `Augment`。
3. **首跑踩坑与修复**：
   - 发现 `Entity.setParent(null)` 编译不通过 → 直接用 `entity.destroy()`。
   - 真机首跑报错 `You can't construct ModelComponent with a closed UnlitMaterial` → 将 `CinderwatchScene` 所有跨帧共享 Mesh/Material 调用 `.toGlobal()` 并在 `destroy()` 统一 `.close()`，立刻 0 崩溃点亮真 3D 浮空沙盘（`shots/v2_ashen.png`）。

---

## Iteration 5 — 水平转盘轴修复、精致空塔基信标与 90 FPS 深度性能攻坚（2026-12-01 20:44–20:53）

### 问题排查与专项优化
1. **修复沙盘侧倾（`v2_ashen.png`）**：将单一 `EulerAngles(pitch, yaw, 0)` 拆分为外层 `pitchNode`（X 俯仰）+ 内层 `turntable`（Y 水平旋转），地平线立刻完全水平（`shots/v2b_pad_sel.png`、`v2b_frost.png`、`v2b_ember.png`）。
2. **视觉精修**：将空塔基上偏厚的方形亮块替换为精致旋转悬浮暗金水晶信标，不遮挡原生石塔基雕花。
3. **90 FPS 性能攻坚（从 38 FPS → 88–89 FPS！）**：
   - 消除每帧 `PointLightComponent` 重建并给全部特效池增加脏标记跳过空闲写入；
   - 在导出脚本中增加顶点去重索引与不可见底部/细碎草屑剔除，5 大地貌由 75k–96k 面压缩至 **47k–58k 面**；
   - 撤除高像素着色开销的大半径点光源，改用「冷月光 + 暖橙烽火补光」双 `DirectionalLight` 配合发光 3D 火焰网格。

### 最终真机实测验收（设备 `PB3310PGL7200055B`）
- **帧率与硬件耗时**：
  - 实测日志连续稳定 **`87–89 FPS`**（Wave 3、5 座活跃防御塔、14–17 名同屏 3D 怪物激战）；
  - `SPR-FrameLatencyMetrics`：Server GPU **`8.25–8.60ms`**（较优化前 `17.4ms` 下降 **52%**，远低于 90Hz 的 `11.11ms` 预算），Client CPU **`5.04–5.79ms`**（较优化前 `22.0ms` 下降 **75%**），帧号连续无掉帧。
- **视觉与交互实拍证据**：
  - 真 3D 灰烬关隘 + 3D 塔基选中圈 & 贴地射程圈 + 4 种防御塔同屏激战（88 FPS）：[v2d_clean.png](shots/v2d_clean.png) / [v2b_pad_sel.png](shots/v2b_pad_sel.png)
  - 真 3D 霜落雪原（积雪松树 + 飘落 3D 雪花）：[v2b_frost.png](shots/v2b_frost.png)
  - 真 3D 熔痕裂谷（发光熔岩河 + 熔岩瀑布 + 漂浮火星）：[v2b_ember.png](shots/v2b_ember.png)
- **审计与稳定性**：
  - `check_experimental_api_opt_in.py`：PASS
  - `pico-cli accessibility project-audit`：PASSED（0 error / 0 warning）
  - `pico-cli accessibility runtime-audit`：PASSED（`nodeCount=93`, `windowCount=3`, 0 error / 0 warning）
  - `logcat -b crash`：空（0 崩溃）。
- **交付产物**：`C:\VibeCodingXR\CinderwatchXR-v2.0.0-True3D-90FPS.apk`。

---

### Iteration 6 & 7（2026-12-01 ~ 2026-12-02）：v3.0 空间 UI 重构、5 图递进解锁、画质 PBR 跃升与 `3D趣味塔防` 品牌升级
- **用户两轮核心反馈**：
  1. 保留双手缩放、移除单手拖拽旋转，沙盘始终水平朝向自己且出怪口在最远端；精简工具栏（移除旋转/缩放/复位/音效与内联选图），改为可展开的 5 地图菜单（前图达 Wave 10 解锁下关、右侧展示最佳 Wave、前 4 图达 Wave 20 后失败或打通 Wave 50 自动切下一关、第 5 图无限流）；信息栏+控制栏组合置于最远端上方；点击塔基的建造/升级小面板直接悬浮于对应 3D 模型正上方。
  2. 正式定名为 **3D趣味塔防**，重做高质感 3D 图标；消除像素感与生硬 lowpoly 感，在保持 90 帧的前提下大幅提升画面质感与光影；面板恢复垂直并调研接入「始终朝向用户」。
- **关键工程实现与踩坑实录**：
  1. **SDK 6.2.8 原生 `LookAtComponent` 调研与落地**：反查 `core-6.2.8.aar` 确认稳定 API `LookAtComponent`（无 `@Experimental*` 标记），通过 `setViewerAsTarget()` + `alignLocalUpToWorldUp = true` + `LookAtForwardDirection.POSITIVE_Z` 实现两块 3D `AttachmentPanel` 保持垂直且自动平滑转向面向玩家视角。
  2. **真 PBR 纹理 + 切线空间法线贴图 + 42° 折痕角法线平滑**：重写 `tools/export_cinderwatch_3d.mjs`，将 11 层程序化细节与水纹升级为 128×128 双线性平滑 Albedo + Sobel 切线空间 Normal Map（附 `TANGENT VEC4`），保留逐顶点 `COLOR_0` 与地貌覆盖渐变及高度/缝隙 AO，采用 `LINEAR_MIPMAP_LINEAR` + `REPEAT` 采样彻底消除像素块感，石砖、鹅卵石、木纹、峭壁岩层与水面质感实现跨越式提升。
  3. **90 FPS 立体渲染光影权衡实测**：真机实测 `castsShadowEnabled = true` 的立体阴影贴图会将 GPU 耗时从 `8.5ms` 推高到 `11.5–12.8ms`（跌至 55 FPS）；切换为 `EnvironmentLightingSettingsComponent(1.08f)` IBL 环境光反射 + 5 地貌定制冷暖双 `DirectionalLightComponent` + 烘焙高度/缝隙 AO 后，在保持全部 128×128 法线贴图 PBR 画质的前提下，真机实测稳跑 **87 FPS**（`wave=2, 5 towers, 12 monsters`）。
  4. **Spatial Accessibility 静态/动态双审计踩坑与修复**：
     - 拆分 `CinderwatchSpatialView.kt` 与 `CinderwatchHud.kt`，避免 `HomeVolume.kt` 中 `try/catch/while` 触发 `accessibility inventory` 的 `SOURCE_PARSE_FAILED`；
     - `PadFloatMenu` 未选中时保持 `enabled = true`（渲染 1dp 空白占位）解决 `RUNTIME_COMPONENT_NOT_FOUND`，`project-audit` 与 `runtime-audit` 均以 **0 error / 0 warning** 通过；
     - 调整 `TopFarHud` 展开态位置（`y=0.26m, z=-0.22m`）与 `PadFloatMenu` 悬浮高度，彻底解决展开 5 图菜单顶边裁剪与后排塔浮卡贴近主控栏问题。
- **真机实测验证（`PB3310PGL7200055B`）**：
  - 实测稳态帧率 **87 FPS**，0 崩溃（`logcat -b crash` 为空），`check_experimental_api_opt_in.py` 通过（0 处实验 API），3D 图标在 PICO OS Dock 与 `3D趣味塔防` 名称显示清晰完美。
  - **交付产物**：`C:\VibeCodingXR\3D趣味塔防-V1.0.0-True3D-PBR-90FPS.apk`。

---

### Iteration 8（2026-12-02）：v3.1 真机佩戴细节精修（紧贴 CaptionBar、绝对水平沙盘、全向俯仰 LookAt、怪物红血条、零遮挡前移选图）
- **用户真机实测 5 项精准反馈**：
  1. Volume 偏大，底部与 CaptionBar 之间存在大片空白；
  2. 面板仅左右跟头旋转，俯仰未随视角调整；
  3. 沙盘仍有倾角，未与地面绝对水平；
  4. 怪物头顶缺少与体型匹配的红色血条，策略反馈不够直观；
  5. 展开地图选择菜单时仍可能被战场高大模型（如 Boss）遮挡。
- **全部 5 项落地与真机验证**：
  1. **紧贴 CaptionBar 的紧凑 Volume**：`defaultsize` 收紧至 `1.16x0.82x1.16` 米并配合 `ROOT_Y = -0.22f`，沙盘底缘紧贴 CaptionBar 上方约 3.5cm，消除底部大片空白。
  2. **沙盘绝对水平**：`FIXED_PITCH_DEG` 由 `20f` 归零为 `0f`，整座微缩沙盘与现实地面完全平行。
  3. **全向俯仰 + 左右跟踪（Spherical LookAt）**：`TopFarHud`、`PadFloatMenu` 及怪物血条的 `LookAtComponent` 均将 `alignLocalUpToWorldUp` 改为 `false`，无论俯视、平视还是仰视、侧移，面板都完整垂直于玩家视线。
  4. **按体型匹配的 3D 红色血条池（`HP_BAR_POOL = 28`）**：按小型爬虫/飞行怪/人形怪/重装怪/5 大地貌 Boss 分级匹配宽度、厚度与悬停高度（如 Boss 宽 `2.70` 悬停头顶 `4.35`），受击时由右向左平滑缩减，且采用脏标记隐藏闲置槽位。
  5. **100% 零遮挡选图菜单**：展开 5 图菜单时自动移至 Volume 最前方 `z = +0.36m, y = +0.07m`（缩放 `0.76f`），完全位于全部防御塔、山崖与 Boss 之前，零遮挡。
- **真机验收结果**：稳态帧率 **85 FPS**（13 只在场怪物 + 13 条实时全向 3D 红血条 + 全量法线贴图 PBR），0 崩溃，静态/动态 A11Y 审计 0 错误；已安装至真机 `PB3310PGL7200055B` 并推送至私有仓库 `Allen-GX/cinderwatch-xr` 等待用户佩戴终验后再同步更新 VibeLab。


---

## 迭代 9（v3.2）：11 项战斗深度、操作舒适度与视觉可读性全面打磨（锁定 90 FPS）

- **核心反馈与改动清单**：
  1. **去除轰炮塔全图抖动 + 落地火花特效**：彻底移除 `islandShake` 对沙盘 `pitchNode` 的位移抖动，根除 VR 眩晕；炮弹落地触发小范围金橙色火花四溅特效（`spawnShellSparks`）。
  2. **点击地图空白处关闭塔基面板**：新增无悬停高亮的透明底面点击接收层（`GroundDismissCollider.kt`），在 `CinderwatchSpatialView` 中点击空地（`padId < 0`）即同时收起塔基面板与地图菜单。
  3. **随时提前召下波 +30 金币**：控制栏新增金色 `召下波 +30g` 按钮，支持任意波次提前召唤下一波（1.6s 防连点冷却，无缝追加出兵），每次奖励 `+30g`。
  4. **Boss 红血条精准抬高至头顶/犄角上方**：基于全部 25 个怪物/Boss GLB 网格实测 `maxY`（如 `giant=4.57`、`king=4.57`、`colossus=4.07`、`jotun=3.38`、`queen=1.68`），在 `SceneVisualHelpers.kt` 中按 `localTop * scale + margin` 精确计算血条悬空高度，彻底解决 Boss 血条插在胸口的问题。
  5. **塔基面板升级属性预览 + 7~8 字功能介绍**：建造卡片每个塔型下附 7~8 字功能说明（`高速连射·对空对地` / `范围爆炸·破甲清群` / `连锁闪电·减速控场` / `派出步兵·拦路肉搏`）；已建塔卡片新增下一级增量预览条（伤害、射程、溅射、减速或步兵属性变化）。
  6. **3000 金币「狂暴」10 秒 5 倍攻速**：针对 30 波后金币溢出痛点，在已建塔面板新增 `⚡ 狂暴（5倍攻速 · 10秒） 3000g`，激活后塔攻速（含哨卫营步兵攻速）提升 5 倍持续 10 秒，同时顶部等级牌切换为橙红 `⚡Lv.x` 与高频火焰脉冲。
  7. **全防御塔新增 Lv.4（1000g）与 Lv.5（5000g）终极升级**：4 种防御塔全面扩展至 5 级（Lv.4 1000g、Lv.5 5000g），提供后期高阶数值成长与 `1.08× / 1.16×` 史诗体量缩放。
  8. **切换下一张地图预留 5 秒布阵时间**：切图进入新关卡时不再立即刷怪，倒计时 `5.0s` 并提示「5秒后出兵，抓紧布阵！」。
  9. **全塔悬空 3D 等级牌（`Lv.1`–`Lv.5` / `⚡Lv.x`）**：预烘焙 10 张透明圆角胶囊 Canvas 纹理（按等级区分灰金/翠绿/鎏金/冰蓝/传说金及狂暴橙红配色），通过全向 `LookAtComponent` 悬浮在每座塔顶上方，升级进度一目了然。
  10. **选图面板定位到地图正中上方**：展开 5 地图菜单时面板定位于沙盘中段上方（`Vector3(0f, 0.19f, 0.04f)`、`scale = 0.88f`），既不飞得过近贴脸，也完全避开后崖与巨型 Boss 遮挡。
  11. **「缺钱」状态强区分按钮 UI**：可购买/可升级按钮采用亮金描边与高亮白金文字；缺钱按钮切换为低饱和暗灰底 + 灰暗标签 + 醒目绯红 `缺钱` 标识，一眼分辨是否买得起。
- **工程化与审计经验**：
  - 将 `hpBarMetrics` / `createLevelBadgeMaterial` 拆入 `SceneVisualHelpers.kt`，并将无悬停底面点击体拆入 `GroundDismissCollider.kt`，使 `pico-cli accessibility project-audit` 与 `runtime-audit` 双双 **0 错误（2/2 组件 `stable: true`）**，`check_experimental_api_opt_in.py` **PASS**。
- **真机验收结果**：
  - 真机 `PB3310PGL7200055B` 实测稳态帧率 **89–90 FPS**（`Spatial FPS: 89/90`），0 崩溃；
  - 实拍验证全部 11 项：`Lv.1`–`Lv.3` 悬浮等级牌正向清晰、Wave 5 巨型骸骨 Boss 血条高悬于犄角上方、建造/升级/狂暴卡片与绯红 `缺钱` 区分明显、5 地图菜单精准居中于沙盘上方且无遮挡。已安装至真机并推送至私有仓库 `Allen-GX/cinderwatch-xr`，待用户佩戴验收后同步更新 VibeLab。
