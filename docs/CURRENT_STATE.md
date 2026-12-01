# 当前进度

更新于 2026-12-01（Pulse 1.0.0 + 应用消息列表）

## 状态

Pulse 已经是一个可用的独立 Android Gotify 客户端：实时接收、全量缓存、消息/应用/设置三 tab、通知与验证码上岛、发布流水线都已实现。本轮补齐应用卡片头像点击上传、应用消息分页列表与该应用消息清空入口；品牌与包名已统一为 `io.github.melos.pulse`。

- 主代码：33 个 Kotlin 文件 / 9360 行
- 测试：122 个用例 / 1588 行（其中 5 个集成测试默认跳过）
- 资源：0 个布局 XML，145 行资源 XML
- 生产依赖：Miuix、Compose、OkHttp、kotlinx-serialization、DataStore、commonmark-java、Coil

## 已完成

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
- 新增 `Route.ApplicationMessages(appId)`，调用 Gotify `GET /application/{id}/message` 分页，消息写入 SQLite，离线时使用本地缓存
- 消息页右上角 Delete 经确认后服务器优先清空该应用消息；成功后删除本地缓存并取消对应系统通知，编辑弹窗不再提供清空操作
- 消息详情可按 id 从 SQLite 回读，不依赖消息仍处于主内存窗口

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

- `scripts/test.sh`：122 个用例，117 通过，5 个集成测试跳过（未设 `GOTIFY_E2E`）；新增应用消息 endpoint 分页请求用例
- `scripts/build.sh`：debug APK 构建成功（`app/build/outputs/apk/debug/app-debug.apk`，22 MB）；`scripts/build.sh build --stacktrace` 完整构建通过（debug/release、lint、单测）
- 修复 CI lint 报错：应用消息页改用配置感知的 `LocalResources.current`，不再通过 `LocalContext.getString()` 读取资源
- 排序键复现与验证（本地 gotify 3.1.1 容器）：键全为 `0001`…`0004` 时 `POST /application`
  返回 `500 invalid order key head: 0`；改成 `a0`…`a3` 后新建成功并拿到 `a4`
- 显式 `sortKey` 链路（客户端现在的行为）：`POST /application {"name":…,"sortKey":"a5"}`
  返回 200 且 `sortKey=a5`

未执行：

- `scripts/e2e.sh`（需要本地或远端 Gotify 3.x 服务端）
- 长时间保活/Doze 等运行时验证（界面截图已由真机补充）
- 本轮未做 UI 运行时交互验证：`adb devices -l` 无连接设备，需真机确认头像选择、消息分页/详情、清空与返回流程

> 如果上面的命令结果与本节不一致，以实际输出为准，并更新本节。

## 已知限制

- **只支持 Client Token 登录**：没有 OIDC、账号密码登录、mTLS、自签 CA 配置
- **单服务器 / 单账号**：没有多服务器切换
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
