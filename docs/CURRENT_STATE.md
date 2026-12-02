# 当前进度

更新于 2026-12-02（Pulse 1.5.0：通知卡片布局与 Miuix 符号图标迁移）

## 状态

Pulse 已经是一个可用的独立 Android Gotify 客户端：实时接收、全量缓存、消息/应用/设置三 tab、通知与验证码上岛、发布流水线都已实现。本轮补齐通知卡片两行摘要布局、指定 Miuix tab 图标与符号字重；品牌与包名已统一为 `io.github.melos.pulse`。

- 主代码：33 个 Kotlin 文件 / 9360 行
- 测试：122 个用例 / 1588 行（其中 5 个集成测试默认跳过）
- 资源：0 个布局 XML，145 行资源 XML
- 生产依赖：Miuix、Compose、OkHttp、kotlinx-serialization、DataStore、commonmark-java、Coil

## 已完成

### 通知卡片与 Miuix 符号图标（2026-12-02）

- 通知卡片取消内容区贯穿整高的左右分栏：标题与来源图标同处上行，正文摘要分为两行，时间戳固定在右下角，摘要可延伸到时间戳左侧。
- 修复通知页启动闪退：移除 `IntrinsicSize.Min + fillMaxHeight` 与 `BoxWithConstraints` 的组合，改用内容列 `drawBehind` 绘制优先级竖条，避免 Compose intrinsic measurement 异常。
- Miuix 依赖统一升级到 `0.9.5-rc03`，以官方 `miuix-icons-symbol` 替换旧 extended/glass/basic 图标 API。
- 底部 tab 改用 `NotificationReminders`、`OuterScreenApps`、`AppSettings`；应用卡片的 ListView/Edit 与通知详情复制验证码使用 `Regular`（wght=330）符号字重。
- 所有现存旧图标引用已迁移，低版本顶栏、玻璃弹层和普通回退路径继续共用同一套符号图标。

### 品牌与工程身份（2026-11-30）

- 应用名改为 **Pulse**，包名 / `applicationId` / `namespace` 改为 `io.github.melos.pulse`
- Kotlin 包目录、全部 import、测试包、ProGuard 注释、manifest 主题名同步迁移
- 应用标签、前台通知标题、通知渠道 ID、日志 tag、导出文件标题、诊断文件名、DataStore / SQLite 名称统一到 Pulse
- 构建与发布环境变量改为 `PULSE_VERSION_*` / `PULSE_KEYSTORE*`；CI 产物名改为 `Pulse-*.apk`
- 新包名是新的安装身份：与旧 `com.lin.gotify` 不共享数据，可并存安装
- 应用图标换成 Pulse 自己的信封图形（自适应图标 + 单色层 + 通知小图标）
- `LICENSE` / `NOTICE` 区分 Pulse（melosbot）、原始上游（zuijiaosy/gotify-android）与官方保活代码（gotify/android）的 MIT 署名

### 核心功能（v1.x ~ v2.0 累积）

- **接收链路**：WebSocket 实时接收、断线指数退避重连、Alarm 唤醒、网络切换重建、开机自启、重连补拉
- **本地缓存**：SQLite 全量入库；首屏 50 条窗口；滚动分页；全库搜索与来源筛选；冷启动先读缓存
- **消息列表**：未读圆点/水位线、优先级色条、来源徽标、下拉刷新、多选批量已读/删除、全部已读、长按删除
- **消息详情**：commonmark + Miuix 自绘 Markdown（标题/列表/表格/代码块/图片/链接）、验证码大号卡片与复制
- **应用管理**：新建/编辑/头像/拖拽排序；Token 仅创建时展示；排序用临时 key 规避唯一索引冲突
- **通知**：四档优先级渠道；验证码独立渠道；前台服务常驻通知；通知点击深链到详情
- **验证码上岛**：小米焦点通知 / Android 16 Live Update 双路径，失败退普通通知；不读短信
- **设置**：服务器/Token/测试连接、服务器版本与健康、通知开关与声音、主题模式、导出、清空、测试推送
- **发布**：每次 push/PR 构建 debug + release artifact（配置签名 Secrets 时 release 为 signed，否则 unsigned）；push 到 `main` 更新固定 `continuous` Pre-release；tag 触发正式 Release + `mapping.txt`；R8 后 APK 约 2MB

### 页面与交互

- 三 tab（通知 / 应用 / 设置）+ `HorizontalPager` 左右滑动，玻璃 tab 胶囊按内容宽度居中
- 玻璃顶栏（API 33+ 模糊，低版本回退）、玻璃弹层、浮动工具栏、FAB
- `NavDisplay` 页面滑入/视差/预测式返回；列表项插入/位移/删除动画与按压反馈
- 双击当前 tab 或顶栏标题回到顶部（三个页面都接）
- 顶栏右上角菜单用 `GlassTransformPopup`，从按钮本体展开/收回；不再用 `GlassPopup` 的边缘展开 + 自定义锚点

### 应用消息列表（2026-12-01）

- 应用卡片头像可直接点击选择新图片；原头像上传按钮改为 ListView 消息入口
- 新增 `Route.ApplicationMessages(appId)`，改为 SQLite 首屏秒开 + 后台增量同步（`cachedApplicationMessages` + `applicationMessagePage` 在 `mutex` 外请求并回填增量，翻更旧页优先消费本地缓存再向服务器补拉）
- 消息页右上角 Delete 经确认后服务器优先清空该应用消息；成功后删除本地缓存并取消对应系统通知，编辑弹窗不再提供清空操作
- 消息详情可按 id 从 SQLite 回读，不依赖消息仍处于主内存窗口

### 设置页改版（2026-12-01）

- 所有设置分组卡片外统一加上 Miuix `SmallTitle`（服务器 / 通知 / 外观 / 数据 / 关于）
- 服务器管理改为「服务器列表 + Miuix Glass Half BottomSheet 编辑器（顶栏左右关闭/确认玻璃按钮 + `GlassTextField` + `GlassCard` 测试连接 + 破坏性删除按钮）」：支持多服务器保存、点击切换、编辑测试连接与长按/弹层删除，兼容旧版单服务器配置自动迁移；选中项仅靠主色标题标识，去掉「当前」标记与版本号展示，右侧编辑按钮改为玻璃样式（`backdrop = null` 无采样环）
- 复刻 `melox-music` 主题设置：新增 `Route.ThemeSettings`（`ThemeSettingsScreen`）含浅色/深色预览卡片、`跟随系统` 开关与 Android 12+ `动态取色`（Miuix Monet 模式）
- 外观卡片新增「来源徽标」切换（`文字` / `图标`），消息列表（通知页与应用消息页）右上角支持切换为同等高度（`22.dp`）的应用图标
- 通知设置精简并借鉴 `anand34577/gotify-plus`：声音与震动交给系统通知渠道调整；保留总开关、免打扰时段（含 Miuix `NumberPicker` 起止时间选择）、通知权限与渠道跳转、电池优化状态检测与系统跳转；焦点通知与超级岛合并为一行展示注册状态；点击「发送测试通知」直接返回桌面并在后台延迟发送含 6 位随机验证码的消息以便触发上岛，加入 `ON_RESUME` 自动刷新系统状态
- 消息详情正文支持自动匹配可点击 URL（`UrlMatcher`）：纯文本与 Markdown 均支持中文/标点紧邻的 `http`/`https` 链接、含 `#` 路由与查询参数的长链接，以及无协议头域名短链（如 `dw.cup.com.cn/mhSOEH`、`szacq.cn/je5WS/`）

### 应用排序键与 gotify 3.x 对齐（2026-11-30）

- 线上故障：新建应用一律 `HTTP 500`。根因是拖拽排序把 `sortKey` 写成了 `0000`/`tmp-…`，
  而 gotify 3.x 的 `POST /application` 会拿「最大 sortKey」调 `fracdex.KeyBetween`，
  解析失败直接 500；`PUT` 侧不校验，所以坏键能一路写进库
- 新增 `data/SortKeys.kt`：`rocicorp/fracdex` 的逐条移植（`between` / `sequence` / `tempKeys` / `isValid`），
  用例直接抄服务端 `fracdex_test.go`
- 排序改为写合法的 fracdex 键（`a0`、`a1`…），临时占位键也从高位 `z…` 序列生成
- 新建应用前先自愈：发现非法键就按服务端同一排序（`sort_key, id`）整表重编号，顺序不变，
  然后由客户端显式给出 `sortKey`（不再依赖服务端自动生成）
- `GotifyError.Http` 带上服务端 `errorDescription`，报错从 `HTTP 500` 变成
  `HTTP 500：invalid order key head: 0`
- 线上部署实例的 9 个应用已按原顺序重编号为 `a0`…`a8`，新建恢复

### 底部 tab 玻璃采样（2026-11-30）

- 底部 tab 栏改为采样「外壳层」（`gotifyBackdrop(chromeBackdrop)` 包住 pager），
  不再按 `pagerState.currentPage` 切页面的 backdrop：切页那一瞬磨砂内容会跳变（ADR-020）
- 页面内的玻璃顶栏仍各自采样自己那页的层

### 本地签名（2026-11-30）

- `scripts/env.sh` 自动加载 `~/.pulse-signing/pulse-signing-env.sh`，debug 与 release 同签名，
  可以直接覆盖安装已装过的包（ADR-021）；`apksigner verify` 显示 `CN=Pulse Release`

### 真机截图（2026-11-30）

- `docs/screenshots/` 更新为 Xiaomi HyperOS 真机截图：通知列表与来源筛选、Markdown 详情（代码块/任务列表）、应用管理、设置、超级岛
- README「界面」区引用这些截图；截图使用 demo 数据，验证码已失效

## 验证

本轮已执行：

- `scripts/test.sh`：JVM 单元测试构建与执行通过；5 个集成测试因未设 `GOTIFY_E2E` 默认跳过。
- `scripts/build.sh lintDebug`：debug APK 构建与 Android Lint 全部通过（`app/build/outputs/apk/debug/app-debug.apk`，22 MB）。
- 真机 Debug 日志确认崩溃根因：`IntrinsicSize.Min` 对包含 `BoxWithConstraints` 的卡片请求 intrinsic measurement，触发 `IllegalStateException`；已按日志堆栈修复。
- `git diff --check`：通过。

未执行：

- `scripts/e2e.sh`（需要本地或远端 Gotify 3.x 服务端）
- 真机 UI 交互与运行时视觉验收（服务器切换/底部弹层、主题预览/动态取色、图标来源徽标、电池优化与免打扰时段通知）

> 如果上面的命令结果与本节不一致，以实际输出为准，并更新本节。

## 已知限制

- **只支持 Client Token 登录**：没有 OIDC、账号密码登录、mTLS、自签 CA 配置
- **单活跃连接**：支持保存多个服务器配置并一键切换，但同一时刻只保持当前活跃服务器的 WebSocket 连接与本地缓存
- **删除应用**：客户端 Token 下通常 403（需要 elevation），UI 引导去网页端；轮换 Token 是“新建同名应用 + 删旧应用”，appid 会变
- **接口覆盖是客户端 Token 的子集**：`/user`、`/plugin` 与需要 elevation 的操作不做
- **Markdown**：代码块没有语法高亮；HTML 去标签后按纯文本显示
- **玻璃顶栏**：API < 33 没有模糊，回退普通顶栏
- **前台服务通知**：状态栏常驻图标是 Android 的硬性要求
- **界面语言**：目前只有中文
- **GitHub 仓库**：已切换到 [`melosbot/Pulse`](https://github.com/melosbot/Pulse)；`zuijiaosy/gotify-android` 是原始上游（不同作者），在 README/NOTICE 中保留 MIT 署名

## 尚未验证（需要真机）

- Doze / 厂商 ROM 下的长时间保活与开机自启
- pager 滑动手感、玻璃弹层动画、拖动排序手感（静态观感已由真机截图覆盖）
- SQLite 冷启动首屏与全库搜索耗时
- 新增应用消息列表的分页、详情返回与清空流程需真机确认
- 通知渠道声音/震动与 Android 16 Live Update；小米焦点通知/超级岛已由真机截图确认
- 点 tab 切页时底部胶囊的磨砂内容是否还会跳变（ADR-020 的改动未在真机上确认）
- 低版本（API 26-32）的普通顶栏回退路径
- release 包 R8 后的实际运行与 `mapping.txt` 还原

## 下一步

1. 真机确认底部 tab 磨砂不再跳变；若仍有问题，回退方向是把 tab 栏的 `backdrop` 置空（退化纯色）而不是回到按页切换
2. 真机验证 Doze 下的保活、开机自启与通知到达；必要时再评估 `setExactAndAllowWhileIdle`
2. 检查新图标在启动器、主题图标与通知栏中的实际显示
3. 验证 `v1.0.0` Release 与 `continuous` Pre-release 的下载、签名与安装，确认 tag 发布流程

## 环境备忘

本机网络有个坑（见 ADR-006，由 `scripts/env.sh` 处理）：`maven.google.com` 直连与代理均不通，走阿里云镜像；`dl.google.com` 相反，直连正常但走本地代理失败。因此**务必用 `scripts/*.sh` 而不是直接 `./gradlew`**。

模拟器访问宿主机用 `10.0.2.2:18080`；`127.0.0.1:18080` 是模拟器自己。本地起服务端：

```bash
docker run -d --name gotify -p 18080:80 gotify/server
```
