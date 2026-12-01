# CinderwatchXR 工程经验与架构决策（PROJECT.md）

> 上游参考：`kevintngo/cinderwatch`（MIT 许可，含 Three.js r170）
> 工程路径：`C:\claude-ai-project\CinderwatchXR`
> 包名：`com.allenxr.cinderwatchxr`
> 目标平台：PICO OS 6（Spatial SDK BOM `6.2.8`，`Volumetric` 容器，真机 `PB3310PGL7200055B` / Swan）

---

## 1. 核心架构选型：为什么选择「PICO Volume 原生承载原版 WebGL2 引擎 + 3D 体积雕花画框 + 眼手交互桥接」

在开工前对 `kevintngo/cinderwatch` 源码（`src/00-util.js` ~ `src/90-main.js`，共 20 个模块约 420 KB 纯程序化 JS）做了深度技术审查，重点分析了 `src/20-post.js`、`src/10-gfx.js`、`src/72-ui.js` 与 `src/90-main.js`。

### 方案对比

| 维度 | 方案 A：Kotlin / Spatial ECS 全量重写 | 方案 B（采用）：PICO Volumetric 原生承载原版 WebGL2 引擎 + 3D 体积外框 + 眼手交互改造 |
|---|---|---|
| 原工程质感还原度 | **约 30%**。Spatial SDK ECS 不支持自定义多 Pass HDR RenderTarget 管线，原版的灵魂（深度重建 10-tap SSAO、12 动态光源体积地雾、40-tap 深度移轴景深散景、双尺度 6-pass 高斯 HDR Bloom、8×8 Bayer 有序抖动量化、像素级锐利上采样 + 胶片颗粒）全部无法在 ECS 中无损复现 | **100% 无损还原**。完整保留 Three.js r170 + 全部 9 Pass 自定义 GLSL 后处理管线 + 全部 5 大地貌 + 20 种怪物 + 6 大 Boss + 4 种防御塔×3 级脚手架建造 + 战场崩塌重组 + 像素字体 HUD + Web Audio 程序化合成音效 |
| 空间体积感（PICO Volume） | 原生 3D 实体，但画质退化为普通低模 PBR | 使用 `Form.Volumetric` 体积容器（`style=2`）：外层由 `SpatialView` 程序化构建 **3D 黑曜石暗金立体微缩沙盘框体（含深度凹槽、黄铜角徽、漂浮 3D 火星余烬粒子）**，内嵌高清无拉伸 WebGL2 战场视口，底部挂载外部原生 SpatialUI `Augment(BottomFront)` 快捷指挥坞，空间纵深与沉浸感拉满 |
| 眼手交互（Eye+Hand） | 原生手势 | 深度改造 `src/72-ui.js` 与 Android `CinderwatchWebView`：彻底修复原版把 `touch` 事件当作纯触屏而关闭 Hover 预览的缺陷，实现 **眼动凝视高亮塔基/射程圈 + 28dp 防捏合抖动死区 + 单捏建造/升级 + 捏合拖拽平移 + 双捏/摇杆缩放 + 空间像素准星** |
| 真机兼容性 | 需大量手写兼容 | 真机 `PB3310PGL7200055B` 实测内置 **Chromium WebView `138.70.18-rc`**，完整支持 WebGL2、`HalfFloatType`、`DepthTexture`、Web Audio API 与 Pointer Events v3 |

**最终决策**：采用 **方案 B**。既保证 100% 还原原工程微缩移轴+火光抖动质感与全功能玩法，又成为真正符合 PICO OS 6 规范的 Volumetric 空间应用。

---

## 2. 眼手交互改造要点（HTML 鼠标事件 → PICO 眼手交互）

通过逐行排查 `src/72-ui.js`（L41–L231），发现直接把原版 HTML 放进 XR WebView 会出现 **5 个致命体验问题**，全部在本工程中根治：

1. **首次捏合后 Hover 彻底失效（`U.touch` 锁死）**
   - 原版逻辑：`pointerdown` 时 `U.touch = e.pointerType !== 'mouse'`，而 `update()` 中 `U.hover = (U.inside && !U.touch ...) ? pickPad(...) : null`。
   - PICO 真机眼手捏合常以 `touch` 类型下发 `ACTION_DOWN`，导致第一次捏合后永久进入触屏模式，凝视塔基/按钮不再高亮、射程圈消失。
   - **解法**：新增 `XR 模式`（`window.__CW_XR = true`），将 **凝视悬停（Gaze Hover）** 与 **捏合点击（Pinch Tap）** 解耦：无论 `pointerType` 是 `mouse`/`touch`/`pen`，始终保留 Hover 追踪、塔基脉冲圈与射程圈预览，同时保持单次捏合建塔/升级的直觉操作。
2. **捏合瞬间手部微抖误触发拖动地图（Pan 阈值过小）**
   - 原版阈值：`6px`（鼠标）或 `10px`（触屏）。PICO 眼手捏合释放瞬间常有 `12–28dp` 偏移，极易误判为平移视角导致「点塔点不到」。
   - **解法**：XR 模式下将 Tap→Pan 死区提升至 **28dp**（仅在空白地面生效），并对塔基和按钮按下瞬间启用锚点锁定；同时放大 `pickPad` 容差（`slop`）与按钮磁吸热区（`+28dp`）。
3. **Hover 事件桥接与空间像素准星**
   - 在 Android 侧自定义 `CinderwatchWebView` 覆写 `onGenericMotionEvent`，捕获 `ACTION_HOVER_ENTER` / `ACTION_HOVER_MOVE` / `ACTION_HOVER_EXIT` 及 `ACTION_SCROLL`（手柄摇杆/滚轮缩放），统一注入 `window.__cwXR.hover(x, y)` / `leave()` / `zoom(delta)`，确保无论是眼动凝视、手部射线还是手柄射线，都能实时驱动 WebGL 内的塔基高亮与像素金边准星。
4. **音频自动解锁**
   - WebView 配置 `mediaPlaybackRequiresUserGesture = false`，配合首次渲染/交互自动 `AU.unlock()`，打开 Volume 即可听到篝火噼啪、风声与战斗合成音效，无需额外“点击开启声音”。
5. **HUD 提示文案与控制闭环**
   - 将原版桌面鼠标文案（`Click a pad to take over`、`Click a pad to build`）自然适配为 XR 眼手文案（`Pinch a pad to take over`、`Look & pinch a pad to build · Drag to pan`），并在底部原生 PICO `Augment` 指挥坞提供一键 **接管/AI托管、暂停、1x/2x/3x、召下一波、缩放、自动追焦、5 大地貌直切、静音**。

---

## 3. 工程经验库（踩坑与规则）

> 每次调试、编译、真机验证的新发现持续追加于此。

- **[环境与 WebView 源策略]** 不要用 `file:///android_asset/` 直接加载 `index.html`，某些 WebGL / `localStorage` / `AudioContext` 特性在 `file://` 源下会受限。应通过自定义 `WebViewClient.shouldInterceptRequest` 将 `https://cinderwatch.local/` 映射到 APK `assets/cinderwatch/`，零额外依赖即可获得标准 HTTPS 安全上下文。
- **[禁止 Material3]** 遵循 PICO Spatial SDK 规范，严禁引入 `androidx.compose.material3` / `androidx.compose.material`，所有原生 UI 统一使用 `com.pico.spatial.ui.design.*` 与 `androidx.compose.foundation.*`。
- **[3D 框体不得遮挡射线]** `SpatialView` 中绘制的 3D 体积沙盘框体与漂浮余烬粒子仅作视觉呈现，不添加 `CollisionComponent` / `InteractableComponent`，避免拦截本应穿透到中央 `WebView` 的眼手射线。
- **[构建同步机制]** 修改 `web-src/` 下的 JS 源码后，通过 `tools/build_web.py` 一键重新打包为 `app/src/main/assets/cinderwatch/index.html`，保证与上游 `tools/build.py` 机制一致、可复现、可回溯。
- **[真机截图规范]** 真机（`PB3310PGL7200055B` / Swan）必须使用 `pico-cli capture screenshot --device PB3310PGL7200055B --spatial --size 1920x1080 --out <path>`，严禁使用普通 2D 截屏。
