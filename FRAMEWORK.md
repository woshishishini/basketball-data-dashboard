# Basketball Data Dashboard · 当前框架总览

> 以本机工作区（0.6.7(20)，对应线上 Release v0.6.7(20)）为准整理（2026-12-30 更新）。
> `DESIGN.md` 是按时间累加的变更流水账；本文只描述**现在**的架构，用于接手和改版。

---

## 1. 定位与技术栈

转播现场用的篮球实时数据 Android 单 Activity 应用：实时比分、事件日志、场上五人、数据统计、历史比赛、球队排名、花名册、球员大头像/生涯数据、赛前背景，可切换贝泰公网 / CBA 官网双数据源，支持 GitHub Release 应用内更新。

| 项 | 值 |
|---|---|
| 包名 | `com.example.cbalive` |
| 编译 / 最低 | compileSdk 36 / minSdk 26 / targetSdk 36 / Java 17 |
| 当前版本 | `versionCode = 20`，`versionName = 0.6.7`（线上最新 `v0.6.7(20)`） |
| UI | Jetpack Compose（Compose BOM 2024.09.03、Material3 + Material pullrefresh） |
| 架构 | 单 Activity + 单 ViewModel + StateFlow 单向数据流 |
| 网络 | OkHttp 4.12（官网 AES 解密 / 贝泰明文 JSON） |
| 图片 | Coil 2.6（队徽、球员照片） |
| 本地存储 | Room 2.7（离线日志事务 `replaceLogs`、赛前背景）+ SharedPreferences（`cba_settings.xml` 含 `theme_mode` 主题） |
| UI 设计规范 | v2.1「场边焦点 · 本色聚焦」（`UI_DESIGN_SYSTEM_V2.md`）：浅色 #F5F6FA 底+纯白卡，深色 #0B0C10 底+#151721 卡，品牌红 #C8102E 选中态，禁渐变/禁反色卡 |
| 构建 | Gradle 8.9 Wrapper，`./gradlew assembleDebug`；`gradle.properties` 已开配置缓存 + 构建缓存（无改动构建 15s） |

---

## 2. 分层与模块职责

```mermaid
flowchart TD
    A["MainActivity<br/>窗口常亮 Flag / onResume 触发刷新"] --> B["CbaApp.kt<br/>Compose 页面树 + 导航 + 下拉刷新"]
    B <--> C["MainViewModel.kt<br/>全部 StateFlow / 轮询 / 页面状态机"]
    C --> D["Repository.kt<br/>官网 + 贝泰 HTTP 层"]
    C --> E["domain/*<br/>Parser / OnCourtTracker / OnCourtDiff"]
    D --> F["data/Crypto.kt<br/>AES-128-ECB 解密"]
    D --> G["data/OfflineCache.kt<br/>Room CacheDao"]
    B --> H["ui/UpdateDialog.kt UpdateSection（设置内）<br/>update/UpdateChecker.kt + UpdateConfig.kt<br/>官方 + 镜像检查/下载/安装"]
    D --> I[("CBA 官网 data-server.cbaleague.com")]
    D --> J[("贝泰公网 sportsdata.misports.cn/beitai/api")]
```

| 文件 | 职责 |
|---|---|
| `MainActivity.kt` | 单 Activity；`repeatOnLifecycle(STARTED)` 跟随 `keepScreenOn` 增删 `FLAG_KEEP_SCREEN_ON`；`onResume` 调 `vm.onResumeRefresh()` |
| `ui/MainViewModel.kt` | 唯一状态中心。约 30 个 `MutableStateFlow`、页面状态机、默认 1 秒比赛轮询（设置可调）、首页赛程自刷、下拉/回前台刷新、导航与返回、排序/筛选 |
| `ui/CbaApp.kt` | 主页面树 Compose UI：顶栏（前瞻页独立顶栏）、可滚动设置弹窗、底部导航、今日/历史/球队/球员/比赛五个页面、统计页各卡片、下拉刷新 |
| `ui/Design.kt` | **统一设计语言**：`CbaLightColors/CbaShapes`（M3 扁平 tonal 风）、`AppCard`（浅色容器零阴影 14dp 圆角）、`SectionHeader`（色条标题）、`StatusPill`、`AppWin/AppLose/AppWarn`；前瞻页 `Pv*` 配色已全部并入本层（0.5.3） |
| `ui/PreviewScreen.kt` | **赛前前瞻整页**（`SCREEN_PREVIEW`）：渐变对阵头图、历史交锋（历史总计 / 上赛季 / 本赛季 + 逐场交手记录）、双向对比条（赛季场均 / 近五次交锋）、核心球员双列、上一场重点球员（虚线高亮卡）、近期缺阵（橙虚线卡）、里程碑 |
| `ui/UpdateDialog.kt` | 设置内的 `UpdateSection()`：打开设置自动检查、显示当前/最新版本号与是否更新、检查失败原因、下载进度与「镜像下载」 |
| `data/Repository.kt` | 官网 + 贝泰全部 HTTP 接口、XML/HTML 解析、赛前前瞻结构化、球队/球员/排名/教练查询 |
| `data/Crypto.kt` | 官网 AES-128-ECB/PKCS7 解密（key `uVayqL4ONKjFbVzQ`） |
| `data/Models.kt` | 全部数据模型 + 页面常量 `SCREEN_*` + 排序/筛选枚举；含 `PreviewInsight` 等前瞻模型 |
| `domain/PreviewParser.kt` | 前瞻解析与组装：贝泰 prematch XML（排名/场均/球员赛季数据/历史交锋）、前瞻文章 blocks（两张对比表/上赛季/本赛季交锋/核心球员/里程碑）、本赛季交手统计、连胜/连败（**常规赛口径 `ScheduleTypeID==1`**，赛程逐场连续同结果，`homeStreak/awayStreak`）（`build` 优先用赛程逐场结果，文章兜底）、近期缺阵推断（`findAbsent`） |
| `data/OfflineCache.kt` | Room `AppDatabase` / `CacheDao`：`logs`、`background` 两张表 |
| `domain/BeitaiParser.kt` | 贝泰 `get_cba_matchs` / `summary` / `playbyplay` 解析：`OnCourt` 真值、投篮坐标、分节统计、状态归一 |
| `domain/LogParser.kt` | 官网 `textualFormat` 中文播报 → `LogEntry` 结构化；JSON 序列化供 Room 缓存 |
| `domain/OnCourtTracker.kt` | 官网模式：从换人事件 + boxscore 推导场上五人与橙色存疑球员 |
| `domain/OnCourtDiff.kt` | 贝泰模式：连续 `OnCourt` 快照差分生成换上换下（首帧只建基线） |
| `update/UpdateConfig.kt` | `REPO_OWNER`、`REPO_NAME`、`ENABLED`；官方 API、2 个 API 镜像、3 个 APK 镜像前缀 |
| `update/UpdateChecker.kt` | 官方 API → 镜像 API 检查（`CheckResult` 区分最新/失败），tag 解析 versionCode，直连 → 镜像依次下载 APK（拒绝 <1MB 假 200），`FileProvider` 拉起安装器，日志 TAG `CBA_UPDATE` |

---

## 3. 页面层级与返回手势

层级是显式的，不靠直接改 screen 值跳过中间层：

```
SCREEN_TODAY（今日赛程，顶层 tab）──┐
SCREEN_HISTORY（历史查询，顶层 tab）─┼─→ SCREEN_MATCH（比赛详情）
SCREEN_TEAMS（排名，顶层 tab）──────┘        ├─ tab 0：实时日志
     └─ selectedTeam != null                 └─ tab 1：数据统计
          └─ SCREEN_PLAYER（球员大头像/生涯数据）

SCREEN_PREVIEW（赛前前瞻整页）← 今日赛程卡片「赛前前瞻」/ 比赛详情统计页「完整版面」
     └─ closePreview() 回到 previewFromScreen（进入前的 今日 / 历史 / 比赛详情）
```

- `CbaApp` 的 `BackHandler(enabled = screen == SCREEN_PREVIEW || screen == SCREEN_MATCH || screen == SCREEN_PLAYER || (screen == SCREEN_TEAMS && selectedTeam != null))` 统一调 `vm.onBack()`；顶层 tab 不拦截，交给系统退出。
- `vm.onBack()` 按层级分派：`SCREEN_PREVIEW → closePreview()`（回到 `previewFromScreen`）、`SCREEN_MATCH → backToPicker()`（回到 `matchFromScreen` 并停轮询）、`SCREEN_PLAYER → closePlayer()`、`SCREEN_TEAMS && selectedTeam != null → backToTeamList()`。
- 前瞻页左上角返回箭头与系统返回手势共用 `closePreview()`；从比赛详情进入前瞻时比赛轮询继续，关闭后回原比赛页。
- 「返回」按钮与系统手势走同一个 `onBack()`，不另写逻辑。
- 重复点当前 tab / 比赛详情 tab 递增 `resetTicks`，`ScrollToTopOnTick()` 把对应 `LazyListState` 归零；首次组合不触发，以保留花名册返回位置恢复。

---

## 4. 数据源与接口分工

设置里的「实时数据源」持久化在 `cba_settings.xml` 的 `data_source`，默认 `beitai`，可选 `official`。

| 业务 | 贝泰公网（默认） | CBA 官网 | 备注 |
|---|---|---|---|
| 赛程 / 实时比分 / 状态 | `live/get_cba_matchs?source=CDV`（全赛季 490 场，500ms 内存缓存） | `schedules/day`（AES GET） | 二分查找按 `scheduleId` 精确匹配 |
| 球员统计 / 球队对比 / 场上五人 | `live/summary?scheduleid=&source=CDV` 的 `OnCourt == 1` | `boxscore` + `OnCourtTracker` 从换人事件推导 | 贝泰是真值，官网有橙色存疑标记 |
| 投篮坐标 / 分节统计 | `playbyplay` 的 `ShotCoordX/Y`；`summary` 的 `liveTeamQuarterStats`、`livePlayerQuarterStatH/V` | 无 | 官网模式自动隐藏这两张卡 |
| 换人 / 犯规 / 暂停 / 跳球日志 | 直播中 `OnCourt` 连续快照差分（统计页）；日志仍由官网 `events` 全量补齐 | `schedule-eventses/filterPage?startNum=0`（Q1~Q7 并行 GET） | 贝泰公网 `playbyplay` 过滤了这些动作；已结束比赛一次性加载无快照序列，统计页回退官网 events |
| 赛前背景 | `getroundschedule` XML 属性 / `prematch` XML | `background(sid)` + 门户前瞻 `findPreview()` | `BackgroundCard` / `MatchPreview` |
| 赛前前瞻整页（`previewInsight`） | `prematch` XML（排名/场均/球员赛季数据/历史交锋总数/场馆）+ 近 3 场 `summary`（每队并发 3 次：上一场重点球员、近期缺阵） | 门户前瞻文章 `findPreview()`（两张对比表、上赛季/本赛季交锋、核心球员、里程碑）+ `get_cba_matchs` 筛本赛季已结束的同组对阵（逐场比分，主队视角）+ `teams/teamList`（队徽）+ `team-color` 不进前瞻（用内置球队色表） | 仅打开前瞻页时加载一次；单场 6 个 summary 并发，失败项降级不挡其余区块 |
| 球队排名 / 花名册 / 教练 / 生涯数据 | — | `standings` / `roster` / `teams/id` / `playerSeasonStats` | 恒走官网，与数据源开关无关 |
| 球衣主客色 | — | `baseInfo` 的 `hostColor` / `guestColor` | 缺省回退主红客蓝 |

**接口硬约束**：贝泰 JSON 三接口（`get_cba_matchs`、`summary`、`playbyplay`）必须带 `source=CDV`，否则只回 `{"CONTEXT_PATH":"/beitai"}`；明文接口绝不能带 `isEncrypt` 头。官网接口全部 GET（POST 会 HTTP 500），带 `isEncrypt: encrypt`。TLS 跳过证书校验（`network_security_config.xml`）。

详细端点字段见 `cba_out/贝泰接口全集.md`。

---

## 5. 状态流与刷新体系

### 5.1 刷新入口

| 入口 | 调用链 | 行为 |
|---|---|---|
| 比赛页实时轮询 | `loadMatch()` 内 `while(isActive)` | **默认 1 秒**（设置可调 1/2/3/5/10 秒）；并行请求 + 逐项容错，扣除请求耗时保证真实周期（下限 100ms）；`CancellationException` 直接抛出，不误报失败 |
| 下拉刷新 / 顶栏刷新 | `refreshCurrent()` | 按当前 `screen` 路由；比赛页调 `loadMatch(it, keepSession = true)` 重启轮询首轮立即取数；指示器至少显示 600ms |
| 回前台 | `MainActivity.onResume()` → `onResumeRefresh()` | 立即刷新当前页，比赛页同样 `keepSession = true` |
| 首页赛程自刷 | `startScheduleAutoRefresh()` | 有进行中比赛跟随 `pollMs`（默认 1 秒）、否则 15 秒；`queriedPreviewIds` 防重复查前瞻；静默失败，不弹错误条 |
| 打开赛前前瞻 | `openPreview(game)` → `repo.previewInsight(game, article)` | 每次进入重新拉 prematch XML + 两队近 3 场 summary（约 6 次并发），`previewLoading / previewError / previewInsight` 驱动页面；失败可点「重试」→ `reloadPreview()`；`refreshCurrent()` 在前瞻页也走 `reloadPreview()` |

**配套缓存**：`Repository.beitaiMatchs()` 的全赛季赛程内存缓存 TTL 从 2 秒降为 **500ms**，防止 1 秒轮询拿到旧缓存，同时避免同一轮并发请求重复下载 265KB 赛程。

### 5.2 比赛页状态写入约束（2026-12-28 修复）

`loadMatch(game, keepSession = false)`：

- **首次进入**：`OnCourtDiff.reset(sid)` + `_state.value = MatchState(...)` 显式初始化为赛程快照，防上一场残留；随后仅用 Room 缓存补 `logs`。
- **缓存只写 `logs`**：绝不写 `homeScore / awayScore / status`。`currentGame.homeScore` 是进场瞬间的旧比分，写回会导致每次下拉刷新比分闪回旧值（例如 18-21），随后下一轮轮询才纠正。比分权威来源只有轮询里的 `liveGame` / `beitaiLiveGame`。
- **下拉 / 回前台（`keepSession = true`）**：不重置 OnCourt 差分基线、不清空 `courtSubstitutions`，只重启轮询立即取新数。
- 每轮 `_state.value = newState` 后把 `logs` 写回 Room（`clearLogs` + `saveLogs`），供断网时补日志。

### 5.3 日志顺序与统计口径

- 日志按「节次降序 + 时钟升序」排，最新事件在最上；`LogList` 用 `LaunchedEffect(newestId)` 自动滚到顶部。
- 贝泰统计页「换上换下」：直播中由 `OnCourtDiff` 差分得到，显示顺序为**先下后上** `换下 ↓ ↑ 换上`，卡片标注「场上五人差分」；已结束比赛回退官网 events。
- 投篮分布：`playbyplay` 的 `EventTypeID 3/4` + `ShotCoordX/Y`，排除罚球固定坐标 `(1,1)`；Canvas 半场图，原点=篮筐，X∈[-25,25]、Y∈[-3,40] 等比缩放，实心命中 / 空心未中，可按主客队和节次筛选。
- 分节统计：`liveTeamQuarterStats` 球队 Q1~Q4 及合计（可切得分/篮板/助攻/三分/投篮命中），`livePlayerQuarterStatH/V` 球员单节得分 TOP3。

---

## 6. 设置、持久化与自动更新

- 设置弹窗可滚动，三项设置均存 `shared_prefs/cba_settings.xml`，切换立即生效：
  1. **实时数据源**（贝泰公网 / CBA 官网单选，`data_source`）
  2. **实时数据轮询间隔**（1 / 2 / 3 / 5 / 10 秒，默认 1 秒，`poll_ms`；限幅 1000~10000ms，下一轮轮询起生效）
  3. **屏幕常亮（不息屏）**开关（`keep_screen_on`）
- 设置弹窗底部是「版本与更新」区块（`UpdateSection`）：顶栏不再有更新图标；打开设置即静默检查一次，显示**当前版本**（`versionName (versionCode)`）与**最新版本**及「已是最新版本 / 发现新版本，是否更新？ / 检查失败（原因）」；有新版时提供「下载更新」与「镜像下载」，下载中显示百分比进度条；无新版或失败可点「检查更新」重试。检查失败不再误报「已是最新版本」。
- 自动更新源：`UpdateConfig.kt` 指向 `woshishishini/basketball-data-dashboard`，`ENABLED = true`。（线上最新 `v0.5.0(7)`；本地 0.5.4 待发）
  - **检查顺序**：官方 `api.github.com/repos/.../releases/latest` → `gh-proxy.com` → `cdn.gh-proxy.com`；返回 `CheckResult.NewVersion / UpToDate / Failed(reason)`。真机实测手机直连官方 API 可能 HTTP 403，镜像回退可正常拿到版本。
  - **版本判定**：从 tag 括号解析 versionCode（格式 **`vX.Y.Z(versionCode)`**，括号数字必须等于 `versionCode`），只有高于 `BuildConfig.VERSION_CODE` 才提示更新。
  - **下载顺序**：官方 `browser_download_url` → `gh-proxy.com` → `ghproxy.net` → `cdn.gh-proxy.com`；拒绝小于 1MB 的响应，防镜像返回 HTML 假 200。「镜像下载」按钮跳过直连直接走镜像。
  - **安装**：APK 下载到 `cacheDir/cba-update.apk`，经 `FileProvider` 拉起系统安装器，安装必须用户确认；日志 TAG `CBA_UPDATE` 记录每个源的成败与原因。
  - 当前 Release：`v0.4.2(6)`（apk asset `app-debug.apk`，18,098,080 B）。
- GitHub 对外描述已去 CBA 化，只保留 Basketball Data Dashboard。

---

## 7. 已知限制

1. 贝泰公网无换人事件流，`OnCourt` 差分拿不到精确换人秒表（时钟取轮询时刻），两次轮询间的多次换人只反映净变化；首帧只建基线。
2. 贝泰公网 `playbyplay` 过滤换人/犯规/暂停/跳球，动作日志仍依赖官网。
3. 官网与贝泰均无教练照片接口，花名册教练卡仅显示文字信息。
4. 内网 `172.16.8.x:7788` / UDP 1940 公网不可达，无法反推。
5. 自动更新依赖 GitHub 或镜像连通性；官方 API 与两镜像全失败时在设置内显示失败原因，不弹打断比赛的对话框。
6. 旧版（≤0.4.0）检查更新仍把网络失败当「已是最新版本」，且无镜像回退；需手动经镜像装一次 0.4.1+ 后才具备完整回退能力。
7. **伤停无官方数据**：官网花名册 `isInjury` 全联盟恒 false、贝泰 `prematch/summary/playbyplay` 均无伤停字段、无独立端点。前瞻页「近期缺阵」是**出场记录推断**（赛季出场 ≥ 球队场次 60% 且场均 ≥15 分钟的轮换球员，最近 3 场全部 0 出场），不代表官方伤情（可能伤病/轮休/注册原因）；页面已标注意见。
8. **前瞻文章依赖官网发布**：无文章的场次仍显示头图 + 赛季场均（XML）+ 核心球员（XML 兜底）+ 上一场表现 + 近期缺阵；上赛季交锋、近五次交锋、里程碑仅文章有，缺则隐藏。
9. 前瞻页 `last5Compare` 的胜/负条按胜率、其余按数值相对较大者归一；「胜/负」等文本解析失败时该行不显示对比条（仅显示数字）。
10. **本赛季交战以赛程统计为准（常规赛口径）**：只取 `get_cba_matchs` 中 `ScheduleTypeID=1`（常规赛）的双方已结束（`Status=4`）且开赛早于本场、开赛时间 ≥ 赛季起始年-07-01 的场次；`ScheduleTypeID=3` 为季前赛/杯赛（全季 30 场，集中在 10 月上旬），**不计入交手/连胜/上一场/缺阵推断**。修正记录：sid=100110597（浙江 vs 青岛 12-28）常规赛实际未交手，此前误把 10-09 季前赛（77-81）算成本赛季交手——XML 的 `SeasonHomeWins/SeasonHomeLoss=0/0` 本来就是对的。无交手记录时行内显示「常规赛尚未交手 · 本场为赛季首次对决」。
