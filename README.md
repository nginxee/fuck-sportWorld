# fuck-sportWorld

一个以 运动世界校园APP 为样本进行研究，制作的一个用于 Android Hook 机制与位置/传感器模拟的 Xposed 实验模块，聚焦于界面精简、路线数据模拟、本地状态缓存与插件化兼容性探索。

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
![Xposed API 82+](https://img.shields.io/badge/Xposed%20API-82%2B-7B61FF?style=flat-square)
[![License PolyForm NC 1.0](https://img.shields.io/badge/License-PolyForm%20NC%201.0-blue?style=flat-square)](https://github.com/nginxee/fuck-sportWorld/blob/main/LICENSE)

## 目录

- [环境说明](#环境说明)
- [功能概览](#功能概览)
- [使用说明](#使用说明)
- [从源码构建](#从源码构建)
- [代码结构](#代码结构)
- [免责声明](#免责声明)
- [致谢](#致谢)

## 环境说明

- **系统版本**：Android 8.0+
- **运行框架**：支持 Xposed API 82+ 的框架（建议 LSPosed）
- **兼容性**：仅在特定历史版本环境下完成验证；由于模块依赖目标运行时的内部结构，其他版本需自行验证兼容性

## 功能概览

- **界面与启动流程优化**
  - 减少部分非核心弹窗与展示组件的干扰，优化冷启动时的等待体验
- **路径与坐标处理实验**
  - 基于公开道路网络数据（OSM/OSRM）进行步行路线拼接，并处理 `GCJ-02` 与 `WGS-84` 坐标系转换
  - 支持基础路线平滑与路径补全逻辑，处理过程提供状态遮罩提示
- **位置与传感器数据模拟**
  - 在地图视图上以自定义方向标记展示实时状态（含速度信息），并在退出相关页面后自动清理
  - 探索定位时间戳对齐、速率变化曲线与虚拟传感器数据注入的实现方式
- **运行时适配与流程调试**
  - 针对多 ClassLoader 与动态加载场景做延迟注入处理
  - 对部分本地校验回调与状态判断逻辑进行了调试性适配，用于观察业务流程在异常/模拟环境下的表现
- **本地状态持久化**
  - 支持定期将当前模拟状态写入应用私有目录以便中断后恢复，流程结束或重置后自动清理

## 使用说明

1. 从 [Releases](https://github.com/nginxee/fuck-sportWorld/releases) 获取安装包，或自行从源码编译。
2. 在 **LSPosed** 中启用本模块，并按需勾选目标作用域。
3. 强行停止并重新启动目标应用以使模块生效。
4. 进入对应页面后，模块会按内置策略自动运行。

> 本模块未提供独立设置界面，相关参数会依据目标环境的运行时信息自动匹配。

## 从源码构建

环境需要 **JDK 17** 和 **Android SDK**（`platform 34`、`build-tools 34.x`）。仓库已包含 Gradle Wrapper（Gradle 8.7 / AGP 8.5.2），无需额外安装 Gradle。

配置 `JAVA_HOME`，并设置 `ANDROID_HOME` 或在根目录创建 `local.properties`：

```properties
sdk.dir=<你的 Android SDK 路径>
```

执行构建：

```bash
# Linux / macOS
./gradlew :app:assembleDebug

# Windows
gradlew.bat :app:assembleDebug
```

编译产物：`app/build/outputs/apk/debug/app-debug.apk`。

## 代码结构

```text
app/src/main/
├── AndroidManifest.xml                   # 模块声明（xposedminversion=82）
├── assets/xposed_init                    # 框架入口配置
└── java/com/runmod/xposed/
    ├── HookEntry.java                    # 延迟注入与入口初始化
    ├── Hooks.java                        # 界面、回调与运行时适配相关逻辑
    ├── FootRouter.java                   # 坐标转换与路线规划工具
    └── SpoofEngine.java                  # 路线模拟、数据生成与本地状态管理
```

## 免责声明

- 本项目仅用于个人学习、技术研究与非商业用途，采用 [PolyForm Noncommercial 1.0.0 协议](https://github.com/nginxee/fuck-sportWorld/blob/main/LICENSE)。禁止任何形式的商业使用、付费分发或商业集成，转载请注明出处与仓库链接。
- 仓库不包含任何第三方应用的源码、资源文件或安装包。
- 请使用者遵守当地法律法规及目标平台的服务条款，因使用本项目产生的任何后果由使用者自行承担。
- 如本仓库内容涉及您的合法权益，请通过 GitHub Issue 或公开联系方式告知，作者在核实后会第一时间配合修改或删除。

## 致谢

如果觉得项目对学习 Android Hook 或相关技术有帮助，欢迎点个 Star 支持，谢谢！
