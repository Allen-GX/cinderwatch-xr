# CinderwatchXR 工程经验与架构决策（PROJECT.md）

> 上游参考：`kevintngo/cinderwatch`（MIT 许可，含 Three.js r170）
> 工程路径：`C:\claude-ai-project\CinderwatchXR`
> 包名：`com.allenxr.cinderwatchxr`
> 目标平台：PICO OS 6（Spatial SDK BOM `6.2.8`，`Form.Volumetric` 容器，真机 `PB3310PGL7200055B` / Swan）

---

## 1. 核心架构选型：为什么选择「PICO Volume 原生承载原版 WebGL2 引擎 + 3D 体积雕花画框 + 眼手交互桥接」

在开工前对 `kevintngo/cinderwatch` 源码（`src/00-util.js` ~ `src/90-main.js`，共 20 个模块约 420 KB 纯程序化 JS）做了深度技术审查，重点分析了 `src/20-post.js`、`src/10-gfx.js`、`src/72-ui.js` 与 `src/90-main.js`。

### 方案对比

| 维度 | 方案 A：Kotlin / Spatial ECS 全量重写 | 方案 B（采用）：PICO Volumetric 原生承载原版 WebGL2 引擎 + 3D 体积外框 + 眼手交互改造 |
|---|---|---|
| 原工程质感还原度 | **约 30%**。Spatial SDK ECS 不支持自定义多 Pass HDR RenderTarget 管线，原版的灵魂（深度重建 10-tap SSAO、12 动态光源体积地雾、40-tap 深度移轴景深散景、双尺度 6-pass 高斯 HDR Bloom、8×8 Bayer 有序抖动量化、像素级锐利上采样 + 胶片颗粒）全部无法在 ECS 中无损复现 | **100% 无损还原**。完整保留 Three.js r170 + 全部 9 Pass 自定义 GLSL 后处理管线 + 全部 5 大地貌 + 20 种怪物 + 6 大 Boss + 4 种防御塔×3 级脚手架建造 + 战场崩塌重组 + 像素字体 HUD + Web Audio 程序化合成音效 |
| 空间体积感（PICO Volume） | 原生 3D 实体，但画质退化为普通低模 PBR | 使用 `Form.Volumetric` 体积容器（`style=2`，`1.44m × 0.84m × 0.30m`）：外层由 `SpatialView` 程序化构建 **3D 黑曜石暗金立体微缩沙盘框体（含 8.8cm 深度凹槽、做旧黄铜角徽、随 5 大地貌动态变色的内沿发光条与 24 颗外部漂浮 3D 余烬粒子）**，中央内嵌高清无拉伸 WebGL2 战场视口，底部挂载外部原生 SpatialUI `Augment(BottomFront)` 快捷指挥坞 |
| 眼手交互（Eye+Hand） | 原生手势 | 深度改造 `web-src/72-ui.js` 与 Android `CinderwatchWebView`：彻底修复原版把 `touch` 事件当作纯触屏而关闭 Hover 预览的缺陷，实现 **眼动凝视高亮塔基/射程圈 + 28–44dp 防捏合抖动死区 + 捏合落点锚定 + 单捏建造/升级 + 捏合拖拽平移 + 双捏/摇杆缩放 + 像素风空间准星** |
| 真机实测表现 | 需大量重写兼容 | 真机 `PB3310PGL7200055B`（Chromium WebView `138.70.18-rc`）实测稳定运行 **44–77 FPS**（`788×429` ~ `1127×613` 动态分辨率，9-pass HDR 后处理全开），Web Audio 自动解锁，0 崩溃，无障碍项目审计与运行时审计均 **0 error / 0 warning** |

**最终决策**：采用 **方案 B**。既保证 100% 还原原工程微缩移轴+火光抖动质感与全功能玩法，又成为真正符合 PICO OS 6 规范的 Volumetric 空间应用。

---

## 2. 眼手交互改造要点（HTML 鼠标事件 → PICO 眼手交互）

通过逐行排查 `reference-cinderwatch/src/72-ui.js`（L41–L231），发现直接把原版 HTML 放进 XR WebView 会出现 **6 个关键体验问题**，全部在本工程中根治：

1. **首次捏合后 Hover 彻底失效（`U.touch` 锁死）**
   - 原版逻辑：`pointerdown` 时 `U.touch = e.pointerType !== 'mouse'`，而 `update()` 中 `U.hover = (U.inside && !U.touch ...) ? pickPad(...) : null`。
   - PICO 真机眼手捏合常以 `touch` 类型下发 `ACTION_DOWN`，导致第一次捏合后永久进入触屏模式，凝视塔基/按钮不再高亮、射程圈消失。
   - **解法**：新增 `XR 模式`（`window.__CW_XR = true`），将 **凝视悬停（Gaze Hover）** 与 **捏合点击（Pinch Tap）** 解耦：无论 `pointerType` 是 `mouse`/`touch`/`pen`，始终保留 Hover 追踪、塔基脉冲圈与射程圈预览，同时保持单次捏合建塔/升级的直觉操作。
2. **捏合瞬间手部微抖误触发拖动地图（Pan 阈值过小 + 释放偏移）**
   - 原版阈值：`6px`（鼠标）或 `10px`（触屏）。PICO 眼手捏合释放瞬间常有 `12–28dp` 偏移，极易误判为平移视角导致「点塔点不到」。
   - **解法**：XR 模式下将空白地面 Tap→Pan 死区提升至 **28dp**，塔基命中时提升至 **44dp**；且 `pointerup` 时若命中按钮或塔基且移动 ≤ 44dp，使用 **按下瞬间的稳定凝视锚点 `(x0, y0)`** 结算点击，彻底杜绝释放抖动脱靶。同时放大 `pickPad` 容差（`slop` 1.85–2.55）与按钮磁吸热区（`+34dp`）。
3. **父容器抢占捏合拖拽与双指缩放手势**
   - **解法**：在 `CinderwatchWebView.onTouchEvent` 中，收到 `ACTION_DOWN` 时调用 `parent?.requestDisallowInterceptTouchEvent(true)` 并请求焦点，`ACTION_UP/CANCEL` 时释放，避免 Compose / Volume 容器截胡平移与双捏缩放手势。
4. **Hover 与手柄滚轮事件桥接 + 像素风空间准星**
   - 在 `CinderwatchWebView` 覆写 `onGenericMotionEvent`，捕获 `ACTION_HOVER_ENTER/MOVE/EXIT` 及 `ACTION_SCROLL`，以 60Hz 节流注入 `window.__cwXR.hover(nx, ny)` / `leave()` / `zoomScroll(delta)`；并在 `72-ui.js` 中绘制与原版像素 HUD 同源的暗金/余烬色像素准星，悬停可交互塔基或按钮时自动点亮提示。
5. **音频自动解锁**
   - WebView 配置 `mediaPlaybackRequiresUserGesture = false`，配合 `95-xr-bridge.js` 启动后自动调用 `AU.unlock()`，真机实测 `audioReady=true` 无需额外点按开启。
6. **HUD 提示文案与底部 Augment 指挥坞闭环**
   - 将桌面鼠标文案适配为 XR 眼手文案（`Pinch a pad to take over`、`Look & pinch a pad to build · Pinch-drag to pan · Double-pinch to zoom`），并在外部底部 `Augment(BottomFront)` 提供一键 **AI托管/你已接管、暂停、1x/2x/3x、召下波、5 大地貌直切（触发真实崩塌重组动画）、缩放、追焦、静音**。

---

## 3. 工程经验库（已验证的踩坑与规范）

- **[Volumetric 容器 Z 轴原点陷阱 — 极其关键！]**
  - 在 PICO `Form.Volumetric` 容器中：**Compose / `AndroidView` 的 2D 平面默认位于容器背板（`z = -depth/2`）**，而 **`SpatialView` 实体空间的 `(0, 0, 0)` 位于容器几何中心（`z = 0`）**。
  - 踩坑实录：初版将 3D 外框背板 `rear_backing` 放在 `SpatialView` 的 `z = -0.048m`，而 `AndroidView(WebView)` 只给了 `4.dp` 的 `zOffset`，结果 `rear_backing` 反而挡在 WebView 前方 13cm，导致画面全黑。
  - **正确公式**：用 `LocalPhysicalLengthConverter.current` 将 `depth / 2`（本工程 `0.30m / 2 = 0.15m`）转换为 `dp` 赋给 `.zOffset`，并将 3D 外框内沿留白也用同一 `converter.lengthToDp(0.062f, LengthUnit.Meters)` 换算，即可与 3D 外框实现毫米级精准贴合。
- **[WebView 合成 HTTPS 源与 `favicon.ico`]**
  - 避免 `file:///android_asset/` 加载 HTML，应通过 `WebViewClient.shouldInterceptRequest` 将 `https://cinderwatch.local/` 映射到 `assets/cinderwatch/`；并对 `favicon.ico` 返回 `204 No Content`，避免产生无意义的 `FileNotFoundException` 日志噪音。
- **[DirectionalLightComponent 构造签名（SDK 6.2.8）]**
  - Spatial SDK `6.2.8` 中 `DirectionalLightComponent` 没有无参构造函数，必须使用 `DirectionalLightComponent(color: Color4, intensity: Float, castsShadowEnabled: Boolean)`。
- **[禁止 Material3]**
  - 遵循 PICO Spatial SDK 规范，严禁引入 `androidx.compose.material3` / `androidx.compose.material`，所有原生 UI 统一使用 `com.pico.spatial.ui.design.*` 与 `androidx.compose.foundation.*`。
- **[3D 框体不得遮挡射线]**
  - `DioramaFrameScene` 中的 3D 框体与 24 颗漂浮余烬仅用于视觉呈现，不挂 `CollisionComponent` / `InteractableComponent`，确保眼手射线无阻碍穿透到中央 `WebView`。
- **[本机 JDK 路径]**
  - 本机未全局设置 `JAVA_HOME`，Gradle 构建前需显式设置 `$env:JAVA_HOME = 'C:\Users\Admin\.pico\primer-cli\jdk\jdk-21.0.13+9'`。
- **[真机唤醒与截图]**
  - 真机 `PB3310PGL7200055B`（Swan）平放桌面约 45 秒会因距离传感器休眠导致截图全黑或 `TARGET_ROOT_TIMEOUT`；自动化验收前先执行 `adb -s PB3310PGL7200055B shell input keyevent KEYCODE_WAKEUP`，空间截图使用 `screencap --spatial --size 1920x1080` 或 `pico-cli capture screenshot --spatial`。
- **[Web 引擎零冗余覆盖构建]**
  - 保持 `reference-cinderwatch/src/` 原封不动，仅在 `web-src/` 存放需要改造/新增的文件（`shell.html`、`72-ui.js`、`95-xr-bridge.js`），通过 `python tools/build_web.py` 一键合成 `app/src/main/assets/cinderwatch/index.html`，方便后续跟踪上游更新。
