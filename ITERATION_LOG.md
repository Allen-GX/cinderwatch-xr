# CinderwatchXR 迭代日志（ITERATION_LOG.md）

> 记录用户需求、架构决策、工程实现、踩坑排查与真机实测的完整迭代轨迹。

---

## Iteration 0 — 需求立项、上游源码分析与架构定型（2026-12-01）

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
5. **工程初始化**：使用 `pico-cli project create --template volumetric --sdk 6.2.8` 生成 `com.allenxr.cinderwatchxr` 工程骨架，初始化 Git（`main` 分支，提交身份 `AllenXR`）并建立 `PROJECT.md`、`ITERATION_LOG.md`、`AGENTS.md`。
