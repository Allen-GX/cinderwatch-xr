# CinderwatchXR — Agent 接手指南

- **项目路径**：`C:\claude-ai-project\CinderwatchXR`
- **包名 / 启动 Activity**：`com.allenxr.cinderwatchxr` / `.platform.LaunchActivity`
- **SDK 与容器**：PICO Spatial SDK BOM `6.2.8`，`Form.Volumetric`（`style=2`）
- **必读文档**：
  - [PROJECT.md](PROJECT.md)：架构决策、眼手交互方案与工程经验库
  - [ITERATION_LOG.md](ITERATION_LOG.md)：完整迭代历史与真机验证证据
- **关键目录**：
  - `reference-cinderwatch/`：上游 `kevintngo/cinderwatch` 原始参考副本（只读基准）
  - `web-src/`：适配 PICO XR 眼手交互后的 Cinderwatch JS/HTML 源码
  - `tools/build_web.py`：将 `web-src/` + `reference-cinderwatch/vendor/three.module.min.js` 构建为 `app/src/main/assets/cinderwatch/index.html`
  - `app/src/main/java/com/allenxr/cinderwatchxr/`：Volumetric 容器、3D 沙盘体积框体、眼手 WebView 桥接、底部 SpatialUI Augment 指挥坞
- **常用命令**：
  - 重新构建内嵌 WebGL 引擎：`python tools/build_web.py`
  - 编译调试 APK：`.\gradlew.bat assembleDebug`
  - 安装到真机：`pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device PB3310PGL7200055B --replace`
  - 启动应用：`pico-cli app launch com.allenxr.cinderwatchxr --device PB3310PGL7200055B --activity .platform.LaunchActivity`
  - 真机空间截图：`pico-cli capture screenshot --device PB3310PGL7200055B --spatial --size 1920x1080 --out shots/check.png`
