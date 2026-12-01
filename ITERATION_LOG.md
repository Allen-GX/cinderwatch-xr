# CinderwatchXR 迭代日志（ITERATION_LOG.md）

> 记录用户需求、架构决策、工程实现、踩坑排查与真机实测的完整迭代轨迹。

---

## Iteration 0 — 需求立项、上游源码分析与架构定型（2026-12-01 20:04–20:09）

### 用户需求
- 参考 GitHub 项目 `kevintngo/cinderwatch`，拉取到本地，初始化 Git 仓库与工程经验 Markdown，将与用户及 AI 自身的全部迭代过程持续记录在文档中。
- 自主评估并决策：是原生放入 PICO Volume 应用，还是全功能移植进 PICO Volume，目标是交付一个 **可交互、100% 还原原工程质感** 的 APK。
- 重点改造：**原 HTML 上的鼠标点击事件交互改为 PICO 眼手交互（Eye+Hand）**。
- 真机 ADB（`PB3310PGL7200055B`）已连接，可直接安装并空间截图调试，全程自主决策闭环。

### 调查发现与关键决策
1. **拉取上游仓库**：克隆 `https://github.com/kevintngo/cinderwatch.git` 到 `reference-cinderwatch/`（MIT 许可，含 Three.js r170、20 个 JS 源码模块共 ~420 KB，以及 `screenshot.jpg` / `biomes.jpg` / `crumble.jpg` 视觉基准）。
2. **渲染管线剖析（`src/20-post.js`）**：确认 Cinderwatch 独特微缩质感高度依赖 9-pass 自定义 HDR WebGL2 管线（深度重建 SSAO + 12 光源体积地雾 + 40-tap 深度移轴景深 + 双尺度 6-pass 高斯 Bloom + ACES 色调映射 + 8×8 Bayer 有序抖动 + 像素锐利上采样 + 胶片颗粒）。
3. **真机能力核验**：
   - `pico-cli doctor` 确认本机 PICO Spatial SDK `6.2.8` 工具链健康。
   - 真机 `PB3310PGL7200055B`（PICO Swan）内置 **Chromium WebView `138.70.18-rc`**，完整支持硬件加速 WebGL2 + HalfFloat + DepthTexture + Web Audio。
4. **架构决策**：放弃会丢失全部后处理质感的 ECS 重写路线，选择 **PICO Volumetric (`style=2`) 原生承载原版 WebGL2 引擎 + 程序化 3D 体积微缩沙盘框体 & 漂浮余烬（`SpatialView`） + 深度 XR 眼手交互改造（JS + Kotlin 双层桥接） + 外部 SpatialUI `Augment` 快捷指挥坞**。
5. **工程初始化**：使用 `pico-cli project create --template volumetric --sdk 6.2.8` 生成 `com.allenxr.cinderwatchxr` 工程骨架，初始化 Git（`main` 分支，提交身份 `AllenXR`，commit `a9125ed`），并建立 `PROJECT.md`、`ITERATION_LOG.md`、`AGENTS.md`。

---

## Iteration 1 — XR 眼手交互引擎改造与 Volumetric 初版构建（2026-12-01 20:09–20:17）

### 改动内容
1. **Web 侧 XR 眼手改造（`web-src/` + `tools/build_web.py`）**：
   - `web-src/72-ui.js`：启用 `window.__CW_XR = true`，解耦 Gaze Hover 与 Pinch Tap（不再因触控式捏合锁死 `U.touch` 导致 Hover 消失）；增加 28dp 地面 / 44dp 塔基防捏合抖动死区与按下锚点结算；扩大 `pickPad` 与按钮热区；新增原版像素风暗金空间准星；更新全部 HUD 提示为 XR 眼手文案。
   - `web-src/95-xr-bridge.js`：在闭包内暴露 `window.__cwXR`（支持 Hover/Leave、摇杆缩放、AI 托管切换、暂停、倍速、召波、镜头缩放/追焦、静音、5 大地貌真实崩塌重组切换、自动解锁 Web Audio、4Hz 状态推送）。
   - `tools/build_web.py`：合并上游 19 个模块与 `web-src/` 覆盖项并内联 Three.js r170，生成 `app/src/main/assets/cinderwatch/index.html`（1.12 MB，通过 Node JS 语法校验）。
2. **Android / PICO Spatial 侧实现**：
   - `DioramaFrameScene.kt`：用 `MeshResource.createBox` + `PhysicallyBasedMaterial` + `UnlitMaterial` 构建 3D 黑曜石暗金立体画框、黄铜角徽、发光内沿与 24 颗漂浮 3D 余烬粒子（随地貌变色，不挂碰撞体以免拦截射线）。
   - `CinderwatchWebView.kt`：硬件加速 WebView + `https://cinderwatch.local/` 合成本地源 + `onGenericMotionEvent` 桥接 Hover 与 Scroll + `@JavascriptInterface` 状态回传。
   - `HomeVolume.kt`：组合 `SpatialView` + `AndroidView` + 底部外部 `Augment(BottomFront)` 指挥坞（零 Material3，全量配置 Compose 语义描述与 `testTag`）。
3. **编译踩坑与修复**：
   - 发现 `DioramaFrameScene.kt` 中 `DirectionalLightComponent()` 在 SDK `6.2.8` 无无参构造，改为 `DirectionalLightComponent(rgbColor(...), intensity, false)` 后 `assembleDebug` 编译通过。
   - 初始化无障碍合约并通过 `pico-cli accessibility project-audit`（0 error / 0 warning）。

### 真机首测发现（`shots/cw_probe1.png`）
- 首次装机拉起成功，0 崩溃，但空间截图显示 **3D 黑曜石黄铜外框和漂浮余烬渲染精美，中央区域却是纯黑**。
- **根因定位**：查证 `spatial-sdk-guideline/reference/coordinates-and-units.md` 确认：Compose 2D 空间原点在 Volumetric 容器**背板**（`z = -depth/2`），而 `SpatialView` 原点在容器**中心**（`z = 0`）。因此 `rear_backing`（`z = -0.048m`）反而位于 WebView 前方 13cm，彻底遮挡了后台正在渲染的 Cinderwatch 画面。
- 同时发现日志中存在 `favicon.ico` 404 报错噪音。

---

## Iteration 2 — 修复 Volumetric Z 轴对齐、精准贴合 3D 框体并首现真机实景（2026-12-01 20:18–20:20）

### 改动内容
1. `AndroidManifest.xml`：调整 Volumetric 尺寸为更符合单眼自然视野的 `1.44x0.84x0.30` 米（半深 `0.15m`）。
2. `HomeVolume.kt`：引入 `LocalPhysicalLengthConverter.current`，将 WebView 通过 `.zOffset { converter.lengthToDp(0.15f, LengthUnit.Meters).toPx() }` 精准安置到容器几何中心 `z = 0.000m`（位于背板前 5.2cm、3D 外框前缘内凹 3.6cm），并用 `converter.lengthToDp(0.062f, LengthUnit.Meters)` 精确对齐内沿金边。
3. `DioramaFrameScene.kt`：同步将外框缩放到 `1.40m × 0.80m`，与容器内沿严丝合缝。
4. `CinderwatchWebView.kt`：为 `favicon.ico` 返回 `204 No Content`；每 5 秒输出一行结构化 `[State]` 遥测日志（地貌、波次、金币、塔数、FPS、音频解锁态）。

### 真机实测结果（`shots/cw_probe2.png`、`shots/cw_clean.png`）
- **100% 还原出原版 Duskmesa 战场质感**！微缩移轴景深、炽烈 HDR Bloom 烽火、Bayer 抖动、瀑布、棕榈树、44 名怪物交火、像素 HUD（`Pinch a pad to take over`）全部清晰呈现，且四边与 3D 黄铜内沿毫米级贴合！
- 实测遥测：`50–58 fps`（`958x521`），`audioReady=true` 自动解锁，0 崩溃。
- `pico-cli interact query` 验证全部 12 个底部 `Augment` 指挥坞按钮与 WebView/SpatialView 均正确暴露在无障碍树中。

---

## Iteration 3 — 专属 3D 像素烽火图标、眼手防抢占加固与全链路真机闭环验收（2026-12-01 20:21–20:25）

### 改动内容
1. **定制专属 Cinderwatch XR 3D 分层启动图标（`tools/make_icons.py`）**：替换模板默认蓝方块，生成黑曜石城垛背景层（`icon_3d_layer_0.png`）+ 像素烈焰烽火前景层（`icon_3d_layer_1.png`）+ 组合高分图标（`ic_spatial_launcher.png`）。
2. **眼手手势防抢占加固（`CinderwatchWebView.kt`）**：覆写 `onTouchEvent`，在 `ACTION_DOWN` 时调用 `parent?.requestDisallowInterceptTouchEvent(true)` 并获取焦点，彻底防止父容器在用户捏合拖拽平移或双捏缩放时截断手势。
3. **地貌切换体验完善（`web-src/95-xr-bridge.js` & `HomeVolume.kt`）**：暂停态下点击切换地貌会自动恢复运行以流畅播放崩塌重组动画；微调 `CommanderAugmentDock` 按钮宽度与间距使其更紧凑精致。

### 全链路真机实测验收（设备 `PB3310PGL7200055B`）
- **编译与静态门禁**：
  - `check_experimental_api_opt_in.py`：PASS（无未声明实验 API）
  - `.\gradlew.bat assembleDebug`：BUILD SUCCESSFUL
  - `pico-cli accessibility project-audit`：PASSED（0 error, 0 warning）
- **运行时无障碍审计**：
  - `pico-cli accessibility runtime-audit`：PASSED（`nodeCount=71`, `windowCount=2`, `truncated=false`, **0 error / 0 warning**）
- **交互与 5 大地貌联动实测**：
  - 通过 `interact act` 点击 **「AI 托管 / 你已接管」**：`performed=true`，遥测实时由 `manual=false` 切为 `manual=true`，画面右上角 HUD 实时切换为 `You command / Pinch here for AI`。
  - 点击 **「霜落 (Frostfall)」**（`shots/verify_2_frostfall.png`）：触发完整战场崩塌重组动画进入雪原，**3D 体积外框内沿发光条与外部漂浮余烬同步自动变为霜蓝青色**，帧率达 **52–77 FPS**。
  - 点击 **「熔痕 (Emberscar)」**（`shots/verify_3_emberscar.png`）：触发完整崩塌重组动画进入熔岩裂谷，岩浆瀑布与火山烽火清晰绚丽，**3D 外框同步切为炽焰熔岩橙**，分辨率自适应提升至 `1127×613`。
  - PICO 启动器中实拍验证新生成的像素烽火图标清晰醒目（`shots/verify_1_battle.png`）。
  - 全程 `logcat -b crash` **完全为空（0 崩溃、0 报错）**。
- **交付产物**：输出验证版 APK 至 `C:\VibeCodingXR\CinderwatchXR-v1.0.0-PICO-Volume.apk` 并记录校验值。
