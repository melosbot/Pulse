# CLAUDE.md

本文件为 Claude Code（以及其他 Coding Agent）在 Pulse 仓库工作时提供指引。

## 项目定位

Pulse 是一个独立的 Android Gotify 客户端：连接用户自己的 Gotify 服务端，负责收消息、看消息、发通知。它不是 Gotify 官方客户端，也不包含服务端；包名与 `applicationId` 都是 `io.github.melos.pulse`。

- 技术栈：Kotlin + Jetpack Compose + Miuix（HyperOS 设计语言）
- 零布局 XML，界面全部 Compose；单 Activity + `NavDisplay`
- 主代码约 8600 行 Kotlin / 31 个文件；单元测试 112 个 / 1437 行
- 生产依赖保持克制：Miuix、Compose、OkHttp、kotlinx-serialization、DataStore、commonmark-java、Coil
- 代码库源自 [`zuijiaosy/gotify-android`](https://github.com/zuijiaosy/gotify-android)（MIT，作者与本项目不同，见 `LICENSE` / `NOTICE`）；WebSocket 保活结构移植自官方 `gotify/android`（MIT，Copyright (c) 2018 Gotify）

实际进度以 `docs/CURRENT_STATE.md` 为准。

## 最高奥义：一切 UI 变动遵守 Miuix skills

**任何界面改动（新页面、组件替换、动画、间距、字重、配色、弹层）都必须先读并遵守
`~/.pi/agent/skills/miuix/`、`miuix-components`、`miuix-guidelines` 三个技能及其
`references/` 下的具体条目，再动手。**

- 只用 Miuix 组件，不混 Material 3，不手搓 Miuix 已有的控件
- API 以技能 references 与本地 AAR/源码核对为准，**不凭记忆猜参数**
- 布局/间距/字号/层级走 guidelines 的规则（`SmallTitle` + `Card`、12dp/16dp、语义 Token 等）
- 缺图标先查 `miuix-icons` 名单或 `MiuixIcons.Basic`，不要临时造一个风格不一致的矢量图
- 拿不准时先给方案，不要直接改代码

## 常用命令

**必须通过 `scripts/` 调用，不要直接跑 `./gradlew`**——本机代理环境变量会让 Gradle 下载 SDK 组件时 SSL 握手失败，脚本已封装环境（见 ADR-006）。

```bash
scripts/build.sh              # 构建 debug APK
scripts/test.sh               # JVM 单元测试（不需要设备）
scripts/emulator.sh           # 启动无头模拟器
scripts/install.sh            # 构建并安装到已连接设备
source scripts/env.sh         # 只引入环境（JAVA_HOME/ANDROID_HOME/清代理）

# 本地 Gotify 服务端
docker run -d --name gotify -p 18080:80 gotify/server
```

模拟器访问宿主机必须用 `10.0.2.2:18080`，不是 `127.0.0.1`（那是模拟器自己）。

## 必读文档

1. `docs/ARCHITECTURE.md` — 数据流、模块边界、缓存/通知/上岛的关键设计
2. `docs/DECISIONS.md` — ADR（当前有效决策的浓缩版）
3. `docs/CURRENT_STATE.md` — 当前进度、已知问题、下一步

代码与文档不一致时以代码为准，并在结果中说明差异。

## 关键约束

- **保活代码不要「优化」**（`service/WebSocketConnection.kt`、`WebSocketService.kt`）。
  `readTimeout(0)`、`pingInterval(1分钟)`、`AlarmManager.setExact(RTC_WAKEUP)`、
  `START_STICKY` 都是 Android 平台税，且单元测试覆盖不到，改错了要跑几天才暴露（ADR-002）。
- **通知基线逻辑不要简化**（`GotifyRepository` 的 `notifyBaseline` /
  `pendingStreamNotifyIDs`）。它解决的是真实发生过的漏通知/重复通知，见 ARCHITECTURE.md。
- **验证码识别规则不要放宽**（`data/VerificationCode.kt`）：误报会把订单号/金额做成岛上的
  验证码。`notify/XiaomiFocus.kt` 的 JSON 字段与键名是逐项对照 HyperOS 短信模板的，
  不要删改；上岛失败必须退化成普通通知（ADR-008）。
- UI 只观察 `GotifyRepository.state`，不直接发请求、不直接读 Token。
- 删除消息/应用、清空消息必须「先服务器、后本地」（ADR-012）：404 视为已删，
  网络失败保留本地内容并提示，不要改成先删本地。
- **UI 只用 Miuix 组件，不要重新引入 Material 3**（ADR-001）。颜色分两层：页面/卡片/文字
  取 `MiuixTheme.colorScheme`，连接状态与优先级取 `GotifyThemeTokens.colors`；主题只在
  `ui/GotifyTheme.kt` 定义一次。新图标先确认 `miuix-icons` / `miuix-glass-icons` 里存在。
- **Markdown 不要改回手写解析**（ADR-010）：语法由 commonmark-java 负责，渲染在
  `ui/markdown/MarkdownBody.kt`；行内代码的圆角底色靠 `TextLayoutResult` + `drawBehind`，
  不要换成 `SpanStyle.background`（只能画直角）。
- **玻璃顶栏必须保留 API 33 回退**（ADR-011）：`miuix-blur` 声明 minSdk 33，
  manifest 的 `tools:overrideLibrary` 不能删，运行时靠 `Build.VERSION.SDK_INT` 分支。
- **玻璃面不能出现在它自己的 Backdrop 录制子树里**：`Modifier.gotifyBackdrop(...)` 只包内容，
  玻璃组件（顶栏 / tab / 浮动工具栏 / FAB / 对话框）必须是它的兄弟或位于 Scaffold 槽位。
  放进录制层里会形成采样反馈环，真机上是原生崩溃，Java 日志抓不到（2026-11-29 设置页闪退即此因）。
- **顶栏右上角菜单要用 `GlassTransformPopup`**（`rememberGlassPopupAnchor()` +
  `Modifier.glassPopupAnchor(...)` + `anchorContent`），让按钮本体变形为面板；
  `GlassPopup` 只是锚点边缘展开，不要拿它做按钮弹出菜单。
- 新增第三方生产依赖前必须先征得用户确认。当前生产依赖只有：
  Miuix、Compose、OkHttp、kotlinx-serialization、DataStore、commonmark-java、Coil。
- 构建链是 AGP 9 + 内置 Kotlin：**不要在 app 模块再加 `org.jetbrains.kotlin.android` 插件**
  （会直接构建失败），compileSdk 必须用 `compileSdk { version = release(37) { minorApiLevel = 2 } }`
  表达 37.2，构建 JDK 需要 21（ADR-006）。
- 应用增删改必须服务器优先；删除应用在客户端 Token 下通常 403（需要 elevation），
  不要假装能删，提示用户去网页端（ADR-013）。
- **轮换应用 Token 必须先二次确认**：Gotify 没有重新生成接口，实现是「新建同名应用 + 删旧应用」，
  appid 会变、历史消息来源名会退化（ADR-013）。
- tab 切换只能用 `HorizontalPager` + 一个选择协调器（ADR-005），不要改回 `when(tab)` 整页替换；
  `LayerBackdrop` 只有一层 `GraphicsLayer`，**每页一份**，共用会互相覆盖。
- 页面级 `BackHandler` 必须与 `LocalIsTopRoute` 求与：Miuix 会把被覆盖的 entry 留在组合里，
  否则详情页上的返回会被首页抢走。Miuix 的弹窗画在 popup host 里，返回键要自己接
  （用 `DialogBackHandler`）。
- 弹窗状态只维护「一个身份 + 可见性」（`NotifDialog`/`AppDialog` + `dialogVisible`），
  不要再为每个弹窗加独立布尔。
- 消息导出只写「下载」目录（MediaStore，零权限），不要为了导出引入存储权限；
  导出内容只含时间/来源/优先级/标题/正文，不写 extras、Token、服务器地址（ADR-004/017）。
- `FocusLog` 只在可调试包导出日志（`FocusLog.isEnabled` = `FLAG_DEBUGGABLE`），
  release 包不写 `下载/pulse-focus.txt`，也不要在 release 里绕开这个门控（ADR-017）。
- release 开启了 R8（ADR-014）：排查线上崩溃要用 `mapping.txt` 还原，不要直接信混淆后的栈；
  新增依赖若依赖反射 / ServiceLoader / 资源名取值，先验证 keep 规则再发版。
- 设置是 tab 不是路由：不要再把它做成 `Route.Settings` 或顶栏按钮；通知页也不显示连接状态
  （状态只在设置页「当前状态」）。要加状态展示先回到设置页那一组（ADR-005）。
- 不要自己画图标：先查 Miuix extended/basic 字形；都没有时先确认系统应用的做法，
  再决定替代，别自创美术（ADR-011）。
- 设置卡片内不加分割线；纯状态行用 `BasicComponent`（`ArrowPreference` 自带箭头，只用于可跳转行）。
- **能用 Miuix 组件就不要手写**：状态点 `Badge`、多选 `Checkbox`、反馈 `Snackbar`、
  底部动作条 `FloatingToolbar`/`GlassFloatingToolbar`、玻璃弹层里的输入框 `GlassTextField`、
  搜索 `InputField`。手写圆形勾选/圆点/Toast 都属于回退（ADR-001）。
- Glass 覆盖范围固定为 chrome 与弹层（顶栏 / 图标按钮 / tab / FAB / 浮动工具栏 / 对话框 /
  对话框输入框）；普通页面的内容卡片保持普通 `Card`，卡片内独立图标动作用普通 `IconButton`。
- 应用包名是 `io.github.melos.pulse`，应用名是 **Pulse**。代码里的 `Gotify*` 类名表示
  Gotify 领域对象/协议（`GotifyRepository`、`GotifyClient`、`GotifyMessage` 等），不是品牌残留；
  不要为了「改名」批量重命名它们。

## 代码布局

- `app/src/main/kotlin/io/github/melos/pulse/`
  - `GotifyApp.kt` — Application，持有 settings/notifier/repository 单例
  - `model/GotifyModels.kt` — JSON 模型与派生属性；`extras` 必须是 `JsonElement` 而非 `JsonObject`
  - `data/` — `AppSettings`(DataStore)、`MessageStore`(内存窗口)、`MessageDb`/`MessageDao`(SQLite)、
    `GotifyRepository`(唯一数据源)、`MessageExporter`、`VerificationCode`
  - `net/GotifyClient.kt` — REST，含 `messagesNewer` 回翻分页补拉
  - `service/` — `WebSocketConnection`(长连接)、`WebSocketService`(前台服务)、`BootCompletedReceiver`
  - `notify/` — `NotificationService`(渠道与优先级)、`XiaomiFocus`(焦点通知/上岛)、
    `CodeActionReceiver`(复制验证码)、`FocusLog`(debug 诊断日志)
  - `ui/` — `MainActivity`、`GotifyHome`(三 tab 外壳)、`NotificationsScreen`、`ApplicationsScreen`、
    `SettingsScreen`、`MessageDetailScreen`、`GotifyTheme`、`Formatting`
  - `ui/markdown/` — 解析模型 + Miuix 渲染
  - `ui/components/` — `GotifyTopBar`（玻璃顶栏与回退）、`GotifyTabBar`、`GotifyDialogs`、`NavState`
- `app/src/test/kotlin/io/github/melos/pulse/` — JUnit4 单元测试
- `scripts/` — 构建/测试/模拟器脚本，全部先 `source env.sh`

## 安全约定

- 不提交 Gotify 服务器地址、Client Token、签名密钥。
- 日志、错误信息、测试夹具不得包含真实 Token 或真实消息内容。
- 导出文件不包含 extras、Token、服务器地址；验证码只用于通知展示，不写日志原文。
- 除非用户明确要求，不要 commit 或 push。

## 文档同步规则

- 架构/模块边界变化 → 更新 `docs/ARCHITECTURE.md`
- 新增或替换关键决策 → 在 `docs/DECISIONS.md` 追加 ADR；旧决策标 `Superseded` 不删除
- 完成有意义的任务 → 更新 `docs/CURRENT_STATE.md`（日期、完成项、已知问题、下一步）
- 纯格式/注释改动不要求更新 CURRENT_STATE
- 上游致谢与许可范围变化 → 同步 `NOTICE` 与 `docs/DECISIONS.md` 的许可条目
