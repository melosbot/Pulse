# Pulse

[![Check](https://github.com/melosbot/Pulse/actions/workflows/check.yml/badge.svg)](https://github.com/melosbot/Pulse/actions/workflows/check.yml)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-brightgreen)](#构建与运行)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-purple)](app/build.gradle.kts)
[![License: MIT](https://img.shields.io/badge/license-MIT-green)](LICENSE)

Pulse 是一个第三方 Android Gotify 客户端：连接你自己的 Gotify 服务端，实时接收消息、查看历史、发出系统通知。界面使用 Jetpack Compose + Miuix（HyperOS 设计语言），没有账号体系，也不经过任何第三方服务器。

> Pulse 不是 Gotify 官方客户端，与 Gotify 项目没有隶属关系。名字里的 Gotify 只表示协议兼容；服务端仍然是你的 Gotify。

## 功能

- **实时接收**：WebSocket 长连接，断线自动重连，重连后补拉遗漏消息；前台服务保证息屏后仍能收到
- **本地全量缓存**：消息写入 SQLite，冷启动先用缓存上屏，滚动分页加载；搜索与来源筛选查全库，不只查当前页
- **三 tab + 左右滑动**：通知 / 应用 / 设置，底部玻璃导航栏，tab 切换不打断页面状态
- **消息列表**：未读圆点、优先级色条、来源徽标、下拉刷新、搜索、来源筛选、多选批量已读/删除、全部已读
- **消息详情**：完整 Markdown（标题、列表、表格、代码块、图片、链接），验证码大号卡片与一键复制，长按/菜单删除
- **应用管理**：新建、编辑、上传头像、拖拽排序；应用 Token 只在创建响应里出现一次，可复制保存
- **通知**：按 Gotify 优先级分四档（0 无提示 / 1-3 仅图标 / 4-7 加声音 / 8-10 加震动）；验证码命中有独立高优先级渠道
- **验证码上岛**：识别消息里的验证码，按系统能力走小米焦点通知或 Android 16 Live Update；不可用时退化为普通通知，不读取短信
- **设置**：服务器地址与 Client Token、测试连接、服务器版本/健康状态、通知开关与声音、主题模式、导出全部消息为 txt、清空消息、发送测试通知
- **隐私**：无账号、无遥测、无广告、无第三方推送服务；只连接你填写的 Gotify 服务端

## 安装

从 [Releases](https://github.com/melosbot/Pulse/releases) 下载最新的 `Pulse-*.apk` 安装，需要 Android 8.0（API 26）或更高版本。系统会提示「来自未知来源」，按提示允许即可。

首次启动后进入「设置」页填写：

- **服务器地址**：例如 `https://gotify.example.com`
- **Client Token**：在 Gotify 网页端 **CLIENTS** 页创建，不是 App Token

保存后前台服务会自动启动。应用包名是 `io.github.melos.pulse`。原始上游使用的 `com.lin.gotify` 与它不是同一个安装身份，数据不迁移，可并存安装。

## 界面

界面按 HyperOS 的分组卡片与玻璃材质设计：底部三 tab、可收起的大标题、通知列表卡片、设置页卡片分组。以下截图来自真机（Xiaomi HyperOS，1440 × 3200），使用 demo 数据；截图中的验证码均已失效。

| 通知 | 消息详情 |
| :---: | :---: |
| <img src="docs/screenshots/01-notifications.jpg" width="300" alt="通知列表与来源筛选"><br>**通知列表**：未读圆点、优先级色条与来源筛选 | <img src="docs/screenshots/02-message-detail-code.jpg" width="300" alt="Markdown 消息详情：代码块"><br>**消息详情**：Markdown 代码块与一键复制 |
| <img src="docs/screenshots/03-message-detail-tasklist.jpg" width="300" alt="Markdown 消息详情：任务列表"><br>**消息详情**：任务列表、链接与来源 | <img src="docs/screenshots/04-applications.jpg" width="300" alt="应用管理"><br>**应用管理**：头像、描述与拖拽排序 |
| <img src="docs/screenshots/05-settings.jpg" width="300" alt="设置页"><br>**设置**：连接状态、通知与主题 | <img src="docs/screenshots/06-super-island.jpg" width="300" alt="验证码超级岛"><br>**超级岛**：验证码以焦点通知呈现 |

## 构建与运行

需要 JDK 21 + Android SDK：`minSdk 26`，`compileSdk 37.2`，`build-tools 36.0.0`。

```bash
scripts/build.sh      # 构建 debug APK
scripts/test.sh       # JVM 单元测试（不需要设备）
scripts/emulator.sh   # 启动无头模拟器
scripts/install.sh    # 构建并安装到已连接设备
scripts/e2e.sh        # 打真实 Gotify 服务端的集成测试
```

> 请通过 `scripts/` 调用，不要直接跑 `./gradlew`：脚本封装了本机的 JDK/SDK 路径与代理处理（见 ADR-006）。

本地起一个 Gotify 服务端：

```bash
docker run -d --name gotify -p 18080:80 gotify/server
```

模拟器访问宿主机必须用 `10.0.2.2:18080`，`127.0.0.1` 指向模拟器自己。集成测试默认使用
`GOTIFY_URL=http://127.0.0.1:18080`；从模拟器里连宿主机时改成局域网地址。

release 走 R8（裁剪 + 混淆 + 资源裁剪），APK 约 2MB。崩溃栈需要同目录的
`app/build/outputs/mapping/release/mapping.txt` 还原，CI 发布时会一并上传。

## 关于常驻通知

Android 8+ 要求：想让长连接在息屏后不被杀，就必须跑前台服务，而前台服务必须在通知栏常驻一条通知。Pulse 把它声明为 `IMPORTANCE_MIN`，让它排在通知栏底部且不发声。

但系统会把前台服务通知强制提升到 `IMPORTANCE_LOW`（实测 `dumpsys notification` 显示 importance=2），所以状态栏仍会有一个常驻图标。这是 Android 的硬性要求，应用无法绕过。可以在系统设置 → 应用 → Pulse → 通知 → 连接状态里进一步调整显示方式。

如果收不到消息，请关闭系统对本应用的电池优化（参考 [dontkillmyapp.com](https://dontkillmyapp.com)）。

## 发布

### 每次 push 的构建物

每次 push 或 PR 都会触发 [`.github/workflows/check.yml`](.github/workflows/check.yml)：跑单元测试与 lint 的同时，构建并上传两个 Artifact：

- `Pulse-debug-<短 SHA>`：debug 签名，可直接安装
- `Pulse-release-<短 SHA>-signed/unsigned`：R8 release 包；配置完整签名 Secrets 时为 signed，否则为 unsigned，并附带 `mapping-<短 SHA>.txt`

到 Actions 对应 run 的 Artifacts 区下载即可。

push 到 `main` 时还会更新固定 tag [`continuous`](https://github.com/melosbot/Pulse/releases/tag/continuous) 的 **Pre-release**，只保留 `main` 最新一次构建的 debug 与 release APK；PR 和普通分支只保留 Artifacts，不发布 Pre-release。正式版本走下面的 tag 发布。

### 打 tag 发布

推送 `v` 开头的标签会触发 [`.github/workflows/release.yml`](.github/workflows/release.yml)：跑单元测试 → 构建签名 release APK → 校验签名 → 创建正式 GitHub Release，并上传 APK 与 `mapping-<版本>.txt`。

```bash
git tag v1.0.0 && git push origin v1.0.0
```

workflow 也可以在 Actions 页手动触发，只产出构建物、不创建 Release。

### 配置签名密钥（首次发布前做一次）

签名密钥不进仓库，由 GitHub Secrets 注入：

```bash
keytool -genkeypair -v -keystore release.jks -alias pulse \
  -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks
```

到仓库 **Settings → Secrets and variables → Actions** 添加：

| Secret | 值 |
|---|---|
| `KEYSTORE_BASE64` | 上一步输出的 base64 内容 |
| `KEYSTORE_PASSWORD` | keystore 密码 |
| `KEY_ALIAS` | 密钥别名（上例是 `pulse`） |
| `KEY_PASSWORD` | 密钥密码 |

**务必备份 `release.jks` 和密码**：Android 要求同一应用的所有版本用同一密钥签名，密钥丢失后老用户无法覆盖升级。

本地也可以出签名包：

```bash
PULSE_KEYSTORE=/path/to/release.jks PULSE_KEYSTORE_PASSWORD=... \
PULSE_KEY_ALIAS=pulse PULSE_KEY_PASSWORD=... \
  scripts/build.sh assembleRelease
```

不设这些变量时 release 包不签名，日常开发用 debug 包即可。

## 文档

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — 数据流、模块边界与关键设计
- [`docs/DECISIONS.md`](docs/DECISIONS.md) — 架构决策记录（ADR）
- [`docs/CURRENT_STATE.md`](docs/CURRENT_STATE.md) — 当前进度、已知限制与下一步
- [`CLAUDE.md`](CLAUDE.md) — 面向 Coding Agent 的协作与文档同步规则

## 参与贡献

欢迎 Issue 和 PR。提交代码前请：

1. 先读上述文档，遵守模块边界与 Miuix 的使用规则。
2. 跑通 `scripts/test.sh`；行为变化请补测试。
3. 不要「优化」保活相关代码（`service/`）与通知基线逻辑，原因见 ARCHITECTURE.md 与 ADR-002。
4. 不提交服务器地址、Token、签名密钥；测试夹具不包含真实消息内容。

## 许可与致谢

本项目以 [MIT](LICENSE) 许可发布，© 2026 melosbot。

Pulse 的骨架来自两个上游，界面与基础设施也建立在开源项目之上，感谢它们：

- **[zuijiaosy/gotify-android](https://github.com/zuijiaosy/gotify-android)** — 原始上游（作者是 zuijiaosy，不是本项目作者）。Pulse 的代码库从它演化而来；消息状态机、通知基线、已读水位线、内存窗口与 Markdown 用例都源自这里。按 MIT 保留署名。
- **[gotify/android](https://github.com/gotify/android)** — Gotify 官方 Android 客户端。WebSocket 保活结构、重连策略、Alarm 调度、前台服务与开机自启移植自它（MIT，Copyright (c) 2018 Gotify）；Pulse 补了握手超时、close 回应与网络切换重建，具体范围见 [NOTICE](NOTICE)。
- **[Miuix](https://github.com/compose-miuix-ui/miuix)** — HyperOS 风格的 Compose Multiplatform UI 库。Pulse 的界面、玻璃材质、图标与动效都建立在它之上；感谢 Miuix 的作者与贡献者。
- **其他开源依赖** — Jetpack Compose、OkHttp、kotlinx-serialization、DataStore、commonmark-java、Coil，以及它们各自的贡献者。

Gotify 是 Gotify 项目的名称；Pulse 是一个第三方客户端，与 Gotify 项目没有隶属关系。
