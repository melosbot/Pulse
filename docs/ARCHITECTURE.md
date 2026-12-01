# 架构

## 数据流

```
                    ┌─────────────────────────────┐
                    │   Gotify Server (REST + WS) │
                    └──────────┬──────────────────┘
                               │
              ┌────────────────┴─────────────────┐
              │                                  │
     GotifyClient (REST)              WebSocketConnection (长连接)
              │                                  │
              └────────────┬─────────────────────┘
                           │  由 WebSocketService（前台服务）驱动
                           ▼
                  ┌──────────────────┐
                  │ GotifyRepository │  ← Application 级单例，唯一数据源
                  │  · MessageStore  │     Mutex 串行化所有状态变更
                  │  · MessageDao    │     SQLite 全量缓存
                  │  · 连接状态      │
                  │  · 通知基线      │
                  └────────┬─────────┘
                           │ StateFlow<UiState>
                           ▼
                  MainActivity → NavDisplay → Compose UI
                           │
                  NotificationService（系统通知 / 验证码上岛）
```

## 为什么 Repository 必须是 Application 级

Android 的 Activity 会随转屏、退到后台、内存回收而销毁重建。如果把连接和消息放在 Activity 或其 ViewModel 里，每次重建都会断线重连并丢失已加载的消息。因此：

- **连接**活在 `WebSocketService`（前台服务）——只有前台服务能在息屏后继续跑
- **状态**活在 `GotifyRepository`（Application 单例）——Activity 重建后重新观察即可
- **UI** 只读 `StateFlow`，不直接发请求、不直接碰 Token

## 模块边界（改动时保持）

| 模块 | 文件 | 职责 | 禁止 |
|---|---|---|---|
| 配置 | `data/AppSettings.kt` | DataStore 读写，逐字段容错解码 | 不发网络请求 |
| 模型 | `model/GotifyModels.kt` | JSON 结构与派生属性 | 不做 IO |
| REST | `net/GotifyClient.kt` | 拉取用户/应用/消息与指定应用消息分页、回翻补拉、写操作 | 不碰 UI、不写状态 |
| 长连接 | `service/WebSocketConnection.kt` | WebSocket 生命周期、重连退避、Alarm 唤醒 | 不解释业务语义 |
| 服务 | `service/WebSocketService.kt` | 前台服务、网络回调、把流事件转发给 Repository | 不直接改 UI |
| 仓库 | `data/GotifyRepository.kt` | 合并/去重/排序、连接状态、通知基线、写操作 | 不认识 Compose |
| 内存窗口 | `data/MessageStore.kt` | 去重、降序、内存上限 | 无网络无 UI，必须可单测 |
| 持久化 | `data/MessageDb.kt` | SQLiteOpenHelper、消息表、分页/搜索 SQL | 不含业务判断 |
| 导出 | `data/MessageExporter.kt` | 纯文本格式、MediaStore 写入 | 不导出 Token/extras |
| 渲染 | `ui/markdown/` | commonmark 解析 → `MdBlock`/`MdInline` → Miuix 自绘 | 解析纯 JVM 可单测，渲染只管样式 |
| 通知 | `notify/NotificationService.kt` | 渠道创建、优先级映射、权限检查 | 不决定“要不要通知” |
| 上岛 | `notify/XiaomiFocus.kt` | 焦点通知能力探测与 extras、Live Update | 不读短信，不阻塞投递 |
| 诊断 | `notify/FocusLog.kt` | debug 包的过程日志与崩溃报告 | release 包必须静默 |
| 界面 | `ui/*Screen.kt` | Miuix 页面、展示与交互 | 不发请求、不读 Token |

「要不要通知」的判断集中在 `GotifyRepository.notifyIfEnabled`，这是唯一出口。

## 关键设计

### 1. 连接代际与状态串行化

`WebSocketConnection` 用自增 ID 标记每一代连接，回调经 `syncExec(id)` 检查后才执行，旧连接的延迟回调静默丢弃。否则重连过程中旧连接会串写状态。主动 `close()` 也会推进代际，避免被丢弃的连接对象因 `cancel()` 引发的异步 `onFailure` 自己排一个重连 Alarm。

重连入口：失败后的指数退避 Alarm、服务端关闭后 15 秒、默认网络切换时强制 `restart()`、打开应用时 `start()`（退避中立即重试）、手动刷新（整条重建）。握手有 30 秒 `callTimeout`，保证不会永久停在 CONNECTING。

`GotifyRepository` 用 `Mutex` 串行化所有状态变更，保证流事件与手动刷新不会交错。

### 2. 通知基线（notifyBaseline + pendingStreamNotifyIDs）

重连后要补拉断线期间的消息，但补拉回来的消息里既有“断线期间新到的”（该通知），也有“本来就看过的”（不该通知）。基线机制：

- 初始加载成功后，记下当时的最大 id 作为基线（空历史时为 0）
- 补拉回来 id **大于基线**的都是新消息，补发通知
- 若初始加载失败，基线未知，此时补拉内容新旧莫辨 → 不直接通知，而是记入 `pendingStreamNotifyIDs`；其中随后又收到 WebSocket 缓冲事件的（证明确实是刚到的新消息）由 `onStreamMessage` 补发通知，恰好一次

基线只在 `onStreamConnected` 末尾统一推进，不能在 `onStreamMessage` 里顺手更新——`null` 是补偿机制的开关。

### 3. SQLite 全量缓存与窗口分页

- 所有消息写入 SQLite（`MessageDb`，系统 `SQLiteOpenHelper`，零第三方依赖）
- 界面只持有 `MessageStore` 的一个窗口：首屏 50 条，滚到底从库里取更旧一页；库里到底再向服务器补拉一次
- 搜索/来源筛选直接查库（标题、正文、来源应用名），不是只过滤当前页
- 应用卡片的 ListView 页面通过 `GET /application/{id}/message` 独立分页并写入 SQLite，不改通知 tab 的筛选状态；离线时显示已缓存的该应用消息
- 冷启动先用缓存第一页上屏，再发网络请求
- `cache_identity` 记录缓存属于哪个 `serverURL|clientToken`；换服务器/Token 时清库并清空已读状态，避免旧数据串台

### 4. 验证码识别与上岛

`data/VerificationCode.kt` 是纯函数：关键词 + 邻近候选串，宁可漏报不误报。命中后 `NotificationService` 不直接用普通通知，而是按能力二选一：

- `notify/XiaomiFocus.kt` 探测 `canShowFocus` / `notification_focus_protocol`，放行时给 extras 挂 `miui.focus.param`（字段对照 HyperOS 短信的验证码模板）
- 否则用 Android 16 Live Update（`setShortCriticalText` + promoted ongoing），HyperOS 3.1+ 显示为超级岛胶囊

两者都是「能上就上、上不了退普通通知」，不阻塞消息投递。验证码通知 3 分钟后由 `setTimeoutAfter` 回收，与进程是否存活无关。验证码只用于通知展示，诊断日志只留首字符和长度。

### 5. 应用 Token 的语义

Gotify 的应用 Token 是一对 ED25519 密钥：

- 创建应用时返回的是**私钥形式**，能推送；这个值只在创建响应里出现一次
- 之后的 `GET` / `PUT` / 头像上传回包里带的是**公钥形式**，拿它推送会 401

因此 `GotifyRepository.knownTokens` 只缓存本机创建时拿到的值，其它路径不覆盖。UI 里的 Token 也只在创建成功弹窗里展示。编辑、换头像不会重置 Token，不要被服务端回包误导。

### 6. 写操作服务器优先

删除消息、清空消息、清空某个应用的消息、创建/编辑应用，全部先请求服务器，成功后再改本地缓存与通知；404 视为已删除；网络失败保留本地内容并提示用户重试。删除应用在客户端 Token 下通常 403（需要 elevation），UI 明确提示去网页端处理。

应用排序的 `sort_key` 上有 `(user_id, sort_key)` 唯一索引。直接按目标顺序写会撞车，所以先写一组临时 key 腾位，再写最终 key；写入前先取服务端全量应用列表，不能只重编号界面上这几张卡。

### 7. UI：Miuix、三 tab 与玻璃边界

- 单 Activity，`rememberNavBackStack<Route>` + `NavDisplay` 负责滑入、视差、预测式返回；`Home` / `ApplicationMessages(appId)` / `Detail(messageId)` 是可序列化 `NavKey`
- `Home` 是 tab 外壳：`HorizontalPager` 承载通知 / 应用 / 设置三页，一个选择协调器同步高亮与滑动；tab 不进返回栈
- 每页一份 `LayerBackdrop`（底层只有一层 `GraphicsLayer`，共用会互相覆盖）
- 玻璃组件（顶栏 / tab / 浮动工具栏 / FAB / 对话框）必须画在 backdrop 录制子树之外，否则会形成采样反馈环，真机原生崩溃
- API 33+ 用 `GlassTopAppBar` / `GlassIconButton`；低于 33 回退普通顶栏。`miuix-blur` 的 minSdk 33 靠 manifest `tools:overrideLibrary` + 运行时分支放行
- 页面级 `BackHandler` 与 `LocalIsTopRoute` 求与；Miuix 弹窗画在 popup host 里，返回键用 `DialogBackHandler`

Markdown 分两层：`ui/markdown/Markdown.kt` 只做解析（commonmark-java + GFM 扩展 → `MdBlock` / `MdInline`），`ui/markdown/MarkdownBody.kt` 只做渲染。行内代码的圆角底色靠 `TextLayoutResult` + `drawBehind` 逐行画，不能用 `SpanStyle.background`（只能画直角）。表格用同一组列权重贯穿表头与表体；代码块右上角提供复制；HTML 在解析层去标签后按纯文本渲染。

## 上游与许可

保活部分（`WebSocketConnection` / `WebSocketService` 的结构、重连策略、Alarm 调度、`START_STICKY`、开机自启）移植自官方 [`gotify/android`](https://github.com/gotify/android)（MIT，Copyright (c) 2018 Gotify），并在其基础上补了握手超时、close 回应、网络切换强制重连等缺口（ADR-002）。具体范围见根目录 `NOTICE`。

数据层与状态机的早期设计延续自原始上游 [`zuijiaosy/gotify-android`](https://github.com/zuijiaosy/gotify-android)（MIT，Copyright (c) 2026 zuijiaosy；作者与本项目不同）；Pulse 在原始上游基础上继续开发，主要改动是服务化连接、SQLite 缓存、通知、上岛与三 tab 界面。新增部分为本项目独立实现；原始上游与官方保活代码的 MIT 署名见 `NOTICE`。

## 规模

- 主代码约 8600 行 Kotlin / 31 个文件
- 单元测试 112 个 / 1437 行（5 个集成测试默认跳过）
- 0 个布局 XML；资源 XML 约 125 行
