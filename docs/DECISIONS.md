# 架构决策记录（ADR）

本文只记录**当前仍然有效**的决策，按编号顺序排列。新的决策追加在末尾；被替换的决策标 `Superseded by ADR-xxx`，不删除原文。

---

## ADR-001：UI 用 Kotlin + Jetpack Compose + Miuix

- Status: Accepted
- Date: 2026-08-09（2026-11-30 重写）

### Decision

界面全部用 Compose，组件库固定为 Miuix（HyperOS 设计语言），不引入 Material 3，不写布局 XML。全局只有一个主题入口 `GotifyTheme`，内部是 `MiuixTheme` + 少量应用语义色。

### Rationale

- Miuix 提供一致的 HyperOS 视觉与交互，和原生系统应用观感接近
- Compose 适合消息列表、Markdown、玻璃弹层这类动态界面；XML/ViewBinding 会显著增加样板代码
- 单一主题入口避免页面里散落颜色字面量和第二套 Design Token

### Consequences

- 生产依赖与 Miuix 版本强绑定，升级前要核对 AAR API
- 页面/卡片/文字取 `MiuixTheme.colorScheme`，连接状态与优先级取 `GotifyThemeTokens.colors`
- 新图标先查 `miuix-icons` / `miuix-glass-icons`，不自行画风格不一致的矢量图

---

## ADR-002：保活移植官方 gotify/android 的 WebSocket 生命周期

- Status: Accepted
- Date: 2026-08-09（2026-11-29 补丁）

### Decision

WebSocket 长连接与保活结构移植自 [`gotify/android`](https://github.com/gotify/android)：`readTimeout(0)`、`pingInterval(1 分钟)`、`AlarmManager.setExact(RTC_WAKEUP)` 调度重连、`ConnectivityManager.registerDefaultNetworkCallback` 网络恢复重连、指数退避、`START_STICKY`、开机自启、断线重连后分页补拉。

在其基础上补三处缺口：

- 握手加 30 秒 `callTimeout`（只约束握手；OkHttp 在升级成功后 `timeoutEarlyExit`），避免永久停在 CONNECTING
- `onClosing` 回一个 close，让服务端主动断开能被快速感知
- 默认网络切换时强制重建连接，并串行化建连，避免僵尸连接与并发建连

### Rationale

这 300 多行几乎每一行都在应对 Android 的后台限制，是平台税。单元测试覆盖不到，写错了要跑几天才暴露（漏消息、耗电异常），而官方实现已被大量 ROM 验证多年。自行发明的收益为负。

### Consequences

- 与官方共享同一套已知行为，遇到问题可参考官方 issue
- 前台服务通知无法避免，状态栏会有常驻图标
- 厂商 ROM 的激进杀进程仍然存在，需要用户关闭电池优化
- 上游是 MIT（Copyright (c) 2018 Gotify），许可与范围见 ADR-016 与 `NOTICE`

---

## ADR-003：系统通知是一等公民，按优先级分四档

- Status: Accepted
- Date: 2026-08-09

### Decision

消息到达后必须走系统通知，不依赖应用内页面。按 Gotify 优先级映射到四档渠道：

| 优先级 | 渠道重要性 | 表现 |
|---|---|---|
| 0 | `IMPORTANCE_MIN` | 无提示，仅通知栏 |
| 1-3 | `IMPORTANCE_LOW` | 仅状态栏图标 |
| 4-7 | `IMPORTANCE_DEFAULT` | 图标 + 声音 |
| 8-10 | `IMPORTANCE_HIGH` | 图标 + 声音 + 震动 |

验证码另走独立高优先级渠道；关闭声音时切换到静音验证码渠道（API 26+ 声音由渠道决定，单条通知压不住）。

### Rationale

Gotify 的优先级语义是服务端与客户端之间的公开约定，直接映射到 Android 渠道最直观。前台服务是长连接存活的硬性要求；把常驻通知声明为 `IMPORTANCE_MIN` 可以沉底且不发声。

### Consequences

- 系统会把前台服务通知强制提升到 `IMPORTANCE_LOW`（实测 importance=2），状态栏常驻图标无法绕过
- 用户可以在系统设置里单独调整每个渠道
- Android 13+ 必须申请 `POST_NOTIFICATIONS`；没有权限时消息照常入库，只是不弹通知

---

## ADR-004：配置用 DataStore，消息用 SQLite 全量缓存

- Status: Accepted
- Date: 2026-08-09（2026-11-29 扩展）

### Decision

- 配置（服务器地址、Client Token、通知开关、主题、已读状态）存 DataStore Preferences，逐字段容错解码
- 消息全量写入 SQLite（系统 `SQLiteOpenHelper`，不引第三方 ORM）
- 界面只持有 50 条一页的内存窗口：冷启动先读缓存第一页，滚到底再从库里翻；库里到底才向服务器补拉
- 搜索/来源筛选直接查库；导出也读全库
- 用 `cache_identity = serverURL|clientToken` 标记缓存归属；身份变化时清库并重置已读

### Rationale

Android 沙箱下用户无法手工编辑应用私有目录，配置文件方案不成立。消息如果只放内存，冷启动会白屏、切页会丢失历史；只放网络分页又无法做全库搜索与导出。SQLite 是系统自带能力，零新增依赖。

### Consequences

- 需要维护表结构与索引；升级时要考虑迁移
- 换服务器/Token 会丢弃本地缓存与已读状态，这是有意为之
- 内存窗口只是展示层，任何“全量”操作都必须以库为准

---

## ADR-005：单 Activity + NavDisplay，三 tab 用 HorizontalPager

- Status: Accepted
- Date: 2026-11-29

### Decision

- 只保留一个 `MainActivity`，路由用 `rememberNavBackStack<Route>` + `miuix-nav` 的 `NavDisplay` 渲染
- `Route` 是可序列化 `NavKey`：`Home` / `Detail(messageId)`
- `Home` 内部用 `HorizontalPager` 承载通知 / 应用 / 设置三个 tab；tab 切换不进返回栈
- 设置是 tab，不是路由；通知页不显示连接状态，状态只在设置页
- 页面级 `BackHandler` 与 `LocalIsTopRoute` 求与；Miuix 弹窗用 `DialogBackHandler`

### Rationale

`NavDisplay` 自带 HyperOS 的整页滑入、被覆盖页视差、屏幕圆角裁剪与系统预测式返回，手写 `when(screen)` 做不出这些，也保不住跨进程重建的返回栈。tab 是并列目的地，用 pager 才能同时得到点击切换、手势滑动与相邻页保活。

### Consequences

- 不要再退回 `var screen` + `when` 的手写导航
- 返回键要同时考虑 tab、搜索/筛选、多选、弹窗与路由的层级
- `LayerBackdrop` 每页一份；共用一层会在 pager 滑动时互相覆盖

---

## ADR-006：AGP 9 + 内置 Kotlin，本地镜像、CI 官方源

- Status: Accepted
- Date: 2026-11-29

### Decision

- 构建链：AGP 9.5 + 内置 Kotlin 2.4.21 + Gradle 9.6 + JDK 21
- `compileSdk` 用 `compileSdk { version = release(37) { minorApiLevel = 2 } }` 表达 37.2；`buildToolsVersion = "36.0.0"`
- app 模块不再应用 `org.jetbrains.kotlin.android`（AGP 9 自带 Kotlin，重复应用会直接失败）
- 开发机用阿里云镜像，且不保留 `google()` 兜底；CI 用纯官方源
- 所有构建通过 `scripts/*.sh`，由 `scripts/env.sh` 统一 JDK/SDK 与代理

### Rationale

Miuix 0.9.5-rc02 的 AAR 声明 `minCompileSdk=37`、`minCompileMinorSdk=2`，必须用 AGP 9 的 minor SDK 语法。本机代理是 TUN 透明模式，去 `dl.google.com` 的连接会被吞掉且 Gradle 没有超时，保留 `google()` 兜底会永久挂起而不是报错。

### Consequences

- 构建 JDK 必须是 21；换机器要重新核对 SDK/Build Tools
- 不要在 app 模块加 Kotlin Android 插件
- 本地不要直接跑 `./gradlew`，否则可能卡在依赖下载

---

## ADR-007：连接代际 + 通知基线 + Mutex

- Status: Accepted
- Date: 2026-08-09（2026-11-29 补丁）

### Decision

三件事必须同时成立：

1. `WebSocketConnection` 每代连接有自增 ID，回调经 `syncExec(id)` 校验；主动 close 也推进代际
2. `GotifyRepository` 维护 `notifyBaseline`：初始加载成功后的最大 id；补拉中大于基线的才通知
3. 基线未知（初始加载失败）时，补拉消息记入 `pendingStreamNotifyIDs`，只有随后又收到流事件的才补发通知，恰好一次

所有状态变更在 `Mutex` 内串行执行。

### Rationale

旧连接的延迟回调会串写新连接的状态；没有基线就无法区分“断线期间的新消息”和“本来就看过的历史消息”；没有补偿集合就会在初始加载失败时漏通知或重复通知。这些都是实际发生过的问题。

### Consequences

- `notifyBaseline` 只在 `onStreamConnected` 末尾推进，不能在 `onStreamMessage` 里更新
- 不要为了“简化”删掉 `pendingStreamNotifyIDs`
- 手动刷新与流事件并发时，以 Mutex 内的串行结果为准

---

## ADR-008：验证码识别宁缺毋滥，上岛两条路径

- Status: Accepted
- Date: 2026-11-29

### Decision

`data/VerificationCode.kt` 用关键词 + 邻近候选串识别，规则只收紧不放宽：排除金额、年份、订单号、URL 等常见误报。命中后：

- 能拿到小米焦点通知能力（`canShowFocus` + `notification_focus_protocol`）→ 挂 `miui.focus.param`，走超级岛
- 否则 Android 16+ 且允许实时通知 → Live Update 胶囊
- 都不行 → 普通高优先级通知 + 「复制验证码」动作

不申请短信权限、不读取短信；验证码通知 3 分钟后由系统回收。

### Rationale

验证码是高频真实场景，但误报会把订单号/金额做成岛上的“验证码”，代价比漏报高。HyperOS 的焦点通知字段没有公开文档，必须逐项对照短信模板；能力不足时退化为普通通知，不能阻塞消息投递。

### Consequences

- `XiaomiFocus` 的 JSON 键名、外层/`param_v2` 包装不能随意改
- 诊断日志只记录首字符与长度，不写验证码原文
- 上岛失败是正常路径，不报错给用户

---

## ADR-009：已读状态 = 水位线 + 单条已读集合

- Status: Accepted
- Date: 2026-11-29

### Decision

- `lastReadMessageID` 是水位线：id 大于它的消息视为未读
- `readMessageIds` 记录水位线以上被单独点开过的消息，最多保留 200 条
- 打开详情（列表点击或通知深链）即写入单条已读；「全部已读」把水位线推到当前最大 id 并清空集合

### Rationale

水位线只能表达“某个 id 以前全读了”，表达不了“最新两条里我读的是旧的那条”。两者组合才能同时支持“全部已读”和逐条已读，且消息被缓存淘汰不影响判断。

### Consequences

- 已读状态存配置层，不放 `MessageStore`
- 换服务器/Token 时重置，避免旧水位线污染新服务器
- `readMessageIds` 有上限，超出后只保留最近的记录

---

## ADR-010：Markdown 用 commonmark-java 解析 + Miuix 自绘

- Status: Accepted
- Date: 2026-11-29

### Decision

- 解析交给 commonmark-java + GFM 扩展（表格、删除线、任务列表、autolink）
- 解析结果转成 `MdBlock` / `MdInline`，渲染由 `MarkdownBody` 用 Miuix 组件与 Compose 绘制
- 行内代码的圆角底色用 `TextLayoutResult` + `drawBehind` 逐行画
- 图片用 Coil 3 加载，相对地址按服务器地址补全
- HTML 去标签后按纯文本渲染，不执行、不展示源码

### Rationale

手写 Markdown 解析在嵌套列表、链接括号、围栏代码块等边界上很容易出错。commonmark-java 是成熟的纯 JVM 解析器，可以单测；渲染层自己控制样式，避免 Markwon 带来的第二套主题与额外依赖。`SpanStyle.background` 只能画直角，圆角行内代码必须走绘制层。

### Consequences

- 解析与渲染分离，解析层不依赖 Android
- 代码块不做语法高亮（有意取舍）
- 表格列权重在表头与表体之间共享，改列宽逻辑时要同时看两边

---

## ADR-011：玻璃只用于 chrome 与弹层，且不能进入自己的 Backdrop

- Status: Accepted
- Date: 2026-11-29

### Decision

- 玻璃材质只用于顶栏、图标按钮、tab、FAB、浮动工具栏、对话框与对话框输入框；普通内容卡片保持普通 `Card`
- API 33+ 用 `GlassTopAppBar` / `GlassIconButton`；低于 33 回退普通顶栏
- `miuix-blur` 的 minSdk 33 通过 manifest `tools:overrideLibrary` 放行，运行时用 `Build.VERSION.SDK_INT` 隔离
- `Modifier.gotifyBackdrop` 只包内容；玻璃组件必须是它的兄弟或位于 Scaffold 槽位

### Rationale

玻璃组件需要采样背后的内容；如果玻璃面出现在自己的录制子树里，会形成采样反馈环，真机上是原生崩溃，Java 日志抓不到。统一边界也能让视觉层级稳定：chrome 玻璃、内容不玻璃。

### Consequences

- 新增玻璃组件时先确认它在 backdrop 外面
- 每个 pager 页各自持有一份 `LayerBackdrop`；固定 chrome（底部 tab 栏）采样单独的外壳层，见 ADR-020
- 低版本没有模糊，这是可接受的降级

---

## ADR-012：写操作服务器优先

- Status: Accepted
- Date: 2026-11-29

### Decision

删除消息、清空所有消息、清空某个应用的消息、创建/编辑应用，全部先请求服务器，成功后再改本地缓存与通知。404 视为已删除；网络失败保留本地内容并提示用户重试。删除应用在客户端 Token 下通常 403（需要 elevation），UI 明确提示去网页端处理。

### Rationale

如果先删本地，服务器删除失败后下次刷新消息会“复活”，用户会以为删除没生效；服务器优先能让本地状态始终是服务端的子集。404 表示目标已经不存在，按成功处理可以避免卡住。

### Consequences

- UI 操作要等待网络结果，失败要给出可理解的提示
- 清空消息同时撤销对应通知
- 不要在写操作里“先乐观更新再回滚”，这会制造闪烁与状态竞争

---

## ADR-013：应用管理页与 Token/排序规则

- Status: Accepted
- Date: 2026-11-29

### Decision

- 应用页支持新建、编辑、上传头像、拖拽排序；Token 只在创建响应里出现一次并弹窗展示
- 编辑、换头像不会重置 Token；服务端回包里的 Token 是公钥形式，丢弃不用
- 轮换 Token 必须先二次确认：Gotify 没有重新生成接口，实现是“新建同名应用 + 删旧应用”，appid 会变
- 排序前先取服务端全量应用列表，用临时 key 腾位，再写最终 key
- `sortKey` 的具体格式与自愈规则见 ADR-019（必须是 fracdex 合法键）
- 客户端 Token 无法删除应用（需要 elevation），UI 不做假删除

### Rationale

应用 Token 是 ED25519 密钥对：创建时返回私钥形式（能推送），之后回包是公钥形式（推送会 401）。如果误把回包 Token 当可推送值展示，用户会拿着一个 401 的 Token 去配脚本。`sort_key` 上有 `(user_id, sort_key)` 唯一索引，直接按目标顺序写必然撞车。

### Consequences

- 新建成功后要提示用户立刻复制 Token，之后拿不到
- 排序失败要回滚本地顺序并提示
- 删除应用只能引导到网页端，不假装支持

---

## ADR-014：release 开 R8，发布走 tag + CI 签名

- Status: Accepted
- Date: 2026-11-29

### Decision

- release 构建开启 R8（裁剪 + 优化 + 混淆 + 资源裁剪），自定义规则只保留必要 attributes
- 版本名来自 `v*` tag，`versionCode` 取提交时间戳；签名 keystore 与凭据来自 GitHub Secrets
- 发布物同时上传 APK 与 `mapping-<版本>.txt`
- 本地签名通过 `PULSE_KEYSTORE` / `PULSE_KEY_ALIAS` 等环境变量注入；本机 debug 包也走同一套签名，见 ADR-021

### Rationale

未开 R8 时 APK 约 10.9MB，开启后约 2.1MB，dex 从 3 个减到 1 个。Miuix/Compose/OkHttp/Coil/kotlinx-serialization 都自带 consumer rules，项目自身几乎没有反射入口。发布必须能还原崩溃栈，所以 mapping 与 APK 一起上传。

### Consequences

- 新增依赖若依赖反射/ServiceLoader/资源名，要先验证 keep 规则
- 排查线上崩溃必须用同版本 `mapping.txt`
- 签名密钥丢失后无法覆盖升级，只能换包名重发

---

## ADR-015：品牌与包名：Pulse / io.github.melos.pulse

- Status: Accepted
- Date: 2026-11-30

### Decision

- 应用名：**Pulse**
- 包名 / `applicationId` / `namespace`：`io.github.melos.pulse`
- 这是独立的第三方 Gotify 客户端，不在应用名里使用 “Gotify”，文档中明确说明兼容关系
- 旧 `com.lin.gotify` 构建与新应用不共享数据，可并存安装

### Rationale

原有项目名与 Gotify 官方客户端过于接近，容易让用户误以为是官方应用或官方分支。独立品牌能明确第三方身份，包名也避免与官方 `com.github.gotify` 冲突。应用名保留简洁的 “Pulse”，README/商店描述里再说明 “Gotify client”。

### Consequences

- 新包名意味着新安装身份，旧应用数据不迁移
- GitHub 仓库名可以继续用 `gotify-android`（旧链接会重定向），也可以后续改成 `pulse`
- 代码里的 `Gotify*` 类名表示 Gotify 领域对象/协议，不是品牌残留，不要为了改名批量重命名

---

## ADR-016：MIT 许可，保留上游保活代码的版权声明

- Status: Accepted
- Date: 2026-11-30

### Decision

- 项目整体以 MIT 发布，`Copyright (c) 2026 melosbot`
- `WebSocketConnection` / `WebSocketService` 的保活结构移植自 `gotify/android`（MIT，`Copyright (c) 2018 Gotify`），在 `LICENSE` 与 `NOTICE` 中保留上游版权与许可声明
- 原始上游 [`zuijiaosy/gotify-android`](https://github.com/zuijiaosy/gotify-android)（MIT，`Copyright (c) 2026 zuijiaosy`，作者与本项目不同）是本代码库的来源；数据模型、通知基线、已读状态与 Markdown 用例从这里延续，README/NOTICE 保留署名
- 新增/修改的代码仍以 MIT 发布，不引入 copyleft 依赖

### Rationale

MIT 的唯一硬性要求是保留版权声明与许可声明。即使界面与数据层已经重写，保活部分仍是衍生作品，不能因为“改得不一样”就省略署名。保留声明成本极低，也能让血统清晰。

### Consequences

- 分发 APK 或源码时要带上 `LICENSE` / `NOTICE`
- 修改保活代码不改变其 MIT 许可
- 不要把上游代码复制进项目却不更新 NOTICE

---

## ADR-017：不收集凭据；诊断日志只在 debug 包导出

- Status: Accepted
- Date: 2026-11-29

### Decision

- 不收集账号、遥测、崩溃上报；应用只连接用户配置的 Gotify 服务端
- Client Token 存在应用私有 DataStore，不写入日志、不写入导出文件
- `FocusLog` 仅在 `FLAG_DEBUGGABLE` 包生效，日志写到「下载/pulse-focus.txt」，release 包一个字节都不写
- 验证码日志只留首字符与长度；导出只含时间/来源/优先级/标题/正文

### Rationale

Gotify 是自托管工具，用户对隐私的预期很高。诊断日志对排查上岛/通知问题不可或缺，但 release 包不应该在用户不知情时写文件或收集设备信息。

### Consequences

- release 包出问题只能靠用户主动反馈，不能远程取证
- 新增日志前先确认它不会带出 Token/消息正文/验证码
- 导出功能不申请存储权限，只写 MediaStore 的「下载」目录

---

## ADR-018：双通道发布：continuous Pre-release + v* 正式 Release

- Status: Accepted
- Date: 2026-11-30

### Decision

- push 到 `main`：`check.yml` 构建并上传 Actions Artifacts，同时更新固定 tag `continuous` 的 **Pre-release**（debug APK + release APK）；只保留最新一次 `main` 构建，避免 Releases 页面被刷屏
- PR 和普通分支：只保留 Actions Artifacts，不发布 Pre-release
- push `v*` tag：`release.yml` 构建签名 release APK，创建正式 Release，并上传 APK + `mapping-<版本>.txt`
- 两条通道的版本名都从 tag/提交派生，`versionCode` 取提交时间戳，保证同一提交的包版本一致

### Rationale

开发包需要让非开发者也能直接下载，但每个 commit 都建一个 Release 会让版本页不可用。固定 `continuous` 通道保留了“点开就能下”的便利，同时把正式 Release 留在 `v*` tag 上；Artifacts 继续承担历史构建和 mapping 的归档。

### Consequences

- `continuous` 是滚动通道，tag 和资产会被下一次 `main` 构建替换，不适合引用为长期版本
- Pre-release 不进入 GitHub 的 latest release；正式版本必须打 `v*` tag
- `continuous` 的 mapping 只在 Actions Artifacts 中保留，不在 Release 资产里重复占用空间

---

## ADR-019：应用 `sortKey` 必须与 gotify 3.x 的 fracdex 对齐

- Status: Accepted
- Date: 2026-11-30

### Decision

- 客户端写 `sortKey` 时只使用 `data/SortKeys.kt`（`rocicorp/fracdex` 的逐条移植，CC0-1.0）：`between(a, b)` 求中间键，`sequence(n)` 生成整表递增键，`tempKeys(n)` 生成高位临时键
- 新建应用时客户端**显式**给出 `sortKey`（`POST /application` 接受该字段），不再让服务端自己算
- 新建前如果发现表里存在非法 `sortKey`（旧版本写下的 `0000`、`tmp-…`），按服务端同一排序（`sort_key, id`）重编号成 `a0、a1…`，顺序不变，然后继续本次新建
- 排序仍然两段式（先临时键、再最终键），因为 `(user_id, sort_key)` 有唯一索引

### Rationale

gotify 3.x 的 `sortKey` 是 fractional indexing 键：整数部分长度由首字符决定（`a`→2 位、`b`→3 位……），后接 base62 小数位，顺序就是字典序。

- `POST /application` 不带 `sortKey` 时，服务端取「当前最大的 sortKey」再调 `fracdex.KeyBetween(max, "")`。最大键解析失败直接 500（`invalid order key head: 0`），**整台服务器都建不了应用**，而且报错信息只在服务端日志/响应体里
- `PUT /application/{id}` 的 `sortKey` 服务端**不校验**，写什么都在 200 里默默接受。于是旧实现写下的 `0000`、`tmp-<nonce>-<i>` 全部入库，直到下一次新建应用才炸

旧实现（`position.toString().padStart(4, '0')`）看起来「顺序对了」，实际上把服务端的建应用接口彻底卡死；2026-11-30 线上实例即为此故障（9 个应用全是 `0000`…`0008`）。

### Consequences

- 键格式是跨端契约，改排序实现前先跑 `SortKeysTest`（用例直接抄服务端 `fracdex_test.go`）
- 客户端不再依赖服务端的自动键生成，历史坏键也不会再阻断新建
- 服务端返回 500 时，`GotifyError.Http` 带出 `errorDescription` 原文，不再只有 `HTTP 500`

---

## ADR-020：固定 chrome 采样外壳层，页面各自采样自己那层

- Status: Accepted
- Date: 2026-11-30

### Decision

- 三个 pager 页各自持有 `LayerBackdrop`（页面内的玻璃顶栏用），保持 ADR-011 的边界
- 底部玻璃 tab 栏是固定在屏幕上的 chrome，单独采样**外壳层**：一个 `Modifier.gotifyBackdrop` 包住 `HorizontalPager` 的录制层，与页面层互不共用
- 玻璃 tab 栏仍在 `Scaffold` 的 `bottomBar` 槽位，即外壳层的兄弟，不进入任何录制子树

### Rationale

翻页时两页同时在场上，任何一页自己的录制层都只含半屏真实内容，且该层整体在平移：

- 采样哪一页，胶囊里的磨砂就只有那一页的内容，换层的一瞬会跳变
- 换 `Backdrop` 实例会让 `drawBackdrop` 节点重建效果链（`invalidateDrawCache`），丢失降采样的底图，胶囊会闪一帧

外壳层记录的是屏幕坐标下的画面，与「哪一页在前台」无关，翻页过程中内容连续，实例也永远不变。

### Consequences

- 多一帧全屏录制（只在 API 33+ 玻璃路径上；低版本 `gotifyBackdrop` 是 no-op，无成本）
- 新增固定 chrome（例如未来把 tab 栏换成侧边轨）时复用同一个外壳层，不要回到「按页切换 backdrop」
- 页面内的玻璃顶栏仍然只能采样自己那页的层，否则会把自己的渲染结果录进去

---

## ADR-021：本地 debug 包也用正式签名

- Status: Accepted
- Date: 2026-11-30

### Decision

- `scripts/env.sh` 在 `PULSE_KEYSTORE` 未设置时自动加载 `~/.pulse-signing/pulse-signing-env.sh`（不存在则跳过，仓库里不放任何凭据）
- `build.gradle.kts` 在拿到 keystore 时，把 `debug` 与 `release` 都指向同一个 `signingConfig`
- 拿不到 keystore 时保持默认行为：debug 用 debug keystore、release 不签名

### Rationale

Android 只允许签名相同的 APK 覆盖安装。之前本地 debug 包用 debug keystore，装过 Release 或 CI 包的设备必须先卸载才能装开发包，本地数据（服务器地址、Token、缓存）一起丢。

### Consequences

- 本机能直接 `scripts/install.sh` 覆盖已安装的 Pulse
- 机器上不能有第二份同名 keystore；换机器要重新放 `~/.pulse-signing/`
- `apksigner verify --print-certs` 的输出应当始终是 `CN=Pulse Release`（排查签名不符时先看这个）
