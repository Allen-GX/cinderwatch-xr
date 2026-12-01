# CinderwatchXR 工程经验与架构决策（PROJECT.md）

> 上游参考：`kevintngo/cinderwatch`（MIT 许可，含 Three.js r170）
> 工程路径：`C:\claude-ai-project\CinderwatchXR`
> 包名：`com.allenxr.cinderwatchxr`
> 目标平台：PICO OS 6（Spatial SDK BOM `6.2.8`，`Form.Volumetric` 真 3D 沙盘容器，真机 `PB3310PGL7200055B` / Swan）

---

## 1. 两代架构演进复盘（为什么从 v1.0 WebView 彻底重构为 v2.0 纯原生 3D ECS 沙盘）

### v1.0 踩坑复盘（已打标签 `v1.0-webview-archive`）
- v1.0 采用「PICO Volumetric 容器内嵌 Chromium WebView + 外围 3D 画框」方案，虽 100% 保留了原版 9-pass WebGL2 滤镜与眼手点击，但在真机佩戴实测后暴露出 **3 个根本缺陷**：
  1. **本质仍是 2D 平面窗口**：虽然放进了 Volume，但视野中央的战场是一块 2D 平面，没有双目立体 3D 纵深感；
  2. **分辨率偏低**：WebGL 为保帧率自适应降采样到 `788×429` ~ `958×521`，在 PICO 高分 OLED 上明显偏糊；
  3. **帧率偏卡**：WebView 合成 + 9-pass 后处理仅跑 44–58 FPS，达不到 XR 90 FPS 流畅标准。

### v2.0 破局架构（最低成本实现 100% 真 3D 立体纵深 + 满血原生分辨率 + 锁 90 FPS）
- **核心思路：「Node.js 离线直接运行原工程 Three.js 生成器提取全部真 3D GLB 资产 + 纯 Kotlin Spatial ECS 原生 3D 渲染与仿真 + 原生 AudioTrack 程序化音效」**（**彻底移除 WebView**）：
  1. **最低成本资产复用（[tools/export_cinderwatch_3d.mjs](tools/export_cinderwatch_3d.mjs)）**：
     - 无需美术重建模，直接在无头 Node.js VM 中执行上游原版 `00-util.js` ~ `61-monsters.js` 的真实 `buildBoard()`、`blueprint()` 与 `PartBatch.put()`（利用原代码自带的 `RIG_CAPTURE` 钩子！）。
     - 自动评估 Cinderwatch 的 11 层程序化细节纹理（`makeDetailTextures()`：石砖、鹅卵石、木纹、金属铆钉、瓦片等）+ 5 大地貌表层覆盖（霜落积雪、泥沼青苔、熔痕火山灰、暮沙黄沙）+ 岩浆/发光蘑菇/城堡灯窗/雷电水晶自发光，烘焙为标准 glTF 2.0 量化调色板纹理（避免依赖引擎 `COLOR_0` 顶点色支持），一次脚本即完整导出：
       - **全部 5 大地貌真 3D 浮空沙盘岛**（灰烬关隘、霜落雪原、幽光泥沼、熔痕裂谷、暮沙荒原 + 精确路网样条、11 座塔基坐标、73×73 高度场 JSON）
       - **全部 4 种防御塔 × 3 级升级模型（12 个真 3D GLB）**
       - **全部 26 种怪物 / 5 大 Boss / 守城步兵模型（26 个真 3D GLB，合计仅 1.76 MB）**
  2. **真正的 PICO 3D Volumetric 浮空微缩沙盘（[CinderwatchScene.kt](app/src/main/java/com/allenxr/cinderwatchxr/content/CinderwatchScene.kt)）**：
     - 容器尺寸 `1.32m × 0.86m × 1.32m`（无背景框、无底座），36×36 单位战场以 `1.04m × 1.04m` 物理尺度悬浮在真实空间眼前，倾斜 22°、自带完整双目 3D 视差。
     - 玩家可探头凑近端详箭塔、城垛、熔岩瀑布与交战骷髅，也可直接 **捏合拖拽 360° 水平旋转 + 俯仰倾角调节**、**双手捏合缩放**（`0.68x`–`1.85x`）。
  3. **真 3D 眼手直点交互（[HomeVolume.kt](app/src/main/java/com/allenxr/cinderwatchxr/content/HomeVolume.kt)）**：
     - 沙盘上全部 **11 座 3D 石塔基**各自挂载独立 `CollisionComponent` + `InteractableComponent` + `HoverEffectComponent`：眼动凝视即触发原生 3D 高亮，单次捏合直接点亮 **3D 金色脉冲选中圈 + 贴合 3D 山地起伏的攻击射程圈**，并在底部外部 `Augment` 弹出建造/升级/出售面板。
     - 严格遵守 PICO SDK 规范，将 `detectSpatialTapGesture`、`detectSpatialDragGesture`、`detectSpatialScaleGesture` 拆分为三个独立 `pointerInput` 块，互不阻塞。
  4. **纯原生 Kotlin 塔防引擎与程序化合成音效（[CinderwatchSim.kt](app/src/main/java/com/allenxr/cinderwatchxr/content/CinderwatchSim.kt) + [CinderwatchAudio.kt](app/src/main/java/com/allenxr/cinderwatchxr/content/CinderwatchAudio.kt)）**：
     - 保留 AI 指挥官自动开局、4 塔×3 级、20 种怪物 + 5 大地貌 Boss（白骨巨人/霜霜巨人冰冻光环/蛛后产卵/熔岩巨像/埋骨之王）、3D 箭矢/重炮溅射/连锁闪电/步兵上路肉搏、3D 崩塌重组切换地貌，以及 `AudioTrack` 22.05 kHz 实时合成篝火风声与战斗音效。

---

## 2. 真机 90 FPS 性能优化实录（`PB3310PGL7200055B` 实测）

| 阶段 | 关键指标（`SPR-FrameLatencyMetrics` & `[3D] fps`） | 瓶颈定位与优化手段 |
|---|---|---|
| v2.0 初版 | `38 FPS`；Server GPU `14.4ms`，Client CPU `21.6ms` | 每帧重复 `components.set(PointLightComponent)` 触发原生光源图重建；每帧遍历写 240+ 隐藏特效实体 Transform；81k 非索引三角形 + 双全图范围点光源 |
| v2.0 中版 | `45 FPS`；Server GPU `16.8ms`，Client CPU `21.5ms` | 去掉每帧重建光源并做脏标记，拆分 `pitchNode → turntable` 解决 3D 侧倾，但 2 个大半径 `PointLightComponent` 仍让像素着色超 11.11ms 锁在半频 45 FPS |
| **v2.0 最终版** | **稳跑 `87–89 FPS`（锁 90 帧！）**；Server GPU **`8.25–8.60ms`（-52%）**，Client CPU **`5.04–5.79ms`（-75%）**，0 掉帧 | ① 导出脚本增加顶点去重索引 + 剔除不可见底部与 `< 0.032` 细碎草屑/小石片三角面（地貌面数 `81k → 49k`，体积降 36%）；② 撤掉高开销全屏点光源，改用「冷月光 + 暖橙烽火补光」双 `DirectionalLight` + 发光 3D 火焰网格；③ 精简天气/瀑布粒子池并跳过无关旋转写入 |

---

## 3. 工程经验库（已验证的踩坑与硬规则）

- **[资源作用域陷阱：`toGlobal()` 必加！]**
  - 在 `SpatialView(initial = { ... })` 中创建的 `MeshResource`、`UnlitMaterial`、`PhysicallyBasedMaterial` 默认只在 `initial` 作用域内有效；一旦在后续 `LaunchedEffect` 或回调中再用它们构造 `ModelComponent`，会直接抛出 `IllegalArgumentException: You can't construct ModelComponent with a closed UnlitMaterial`。
  - **解法**：所有跨帧复用的共享 Mesh 与 Material 创建后立刻调用 `.toGlobal()`，并在 `Scene.destroy()` 中统一 `.close()` 释放。
- **[3D 沙盘防侧倾：Pitch 与 Yaw 必须拆成父子双节点]**
  - 把 `EulerAngles(pitch, yaw, 0f)` 写进同一个节点会导致旋转顺序耦合产生明显侧向滚转（roll）。正确做法是外层 `pitchNode` 只设 `EulerAngles(pitch, 0f, 0f)`，内层 `turntable` 子节点只设 `EulerAngles(0f, yaw, 0f)`，无论转到哪个角度地平线永远水平。
- **[90 FPS 光源红线：谨慎使用大半径 `PointLightComponent`]**
  - 在 PICO XR2 Gen 2 真机上，单个大半径 `PointLightComponent` 叠加 50k+ PBR 三角面会直接吃掉 3–5ms GPU 耗时并把帧率压进 45 FPS 半频锁；且严禁每帧 `components.set(PointLightComponent(...))`。用「冷暖双 `DirectionalLightComponent`（`castsShadowEnabled = false`）+ 自发光材质」即可在 **8.3ms GPU 内稳锁 90 FPS** 且保持极高立体光影对比度。
- **[禁止 `setParent(null)` 传空]**
  - SDK `6.2.8` 中 `Entity.setParent` 参数为非空 `Entity`，销毁并移除实体直接调用 `entity.destroy()` 即可。
- **[禁止 Material3]**
  - 全工程 0 处 `androidx.compose.material3` / `material` 引用，所有 SpatialUI 统一使用 `com.pico.spatial.ui.design.*` 与 `androidx.compose.foundation.*`。
- **[本机 JDK 路径与真机防休眠]**
  - 构建需设置 `$env:JAVA_HOME = 'C:\Users\Admin\.pico\primer-cli\jdk\jdk-21.0.13+9'`；真机平放桌面自动化验收前执行 `adb -s PB3310PGL7200055B shell input keyevent KEYCODE_WAKEUP`。
