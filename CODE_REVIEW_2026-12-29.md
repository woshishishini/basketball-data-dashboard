# CBA 赛场数据 App · 代码审查与 v2.1 UI 落地报告

- 日期：2026-12-29
- 审查版本：本地 `0.6.0 (12)`（上一线上发布 `v0.5.4(11)`）
- 构建验证：`./gradlew assembleDebug` **BUILD SUCCESSFUL**（仅 1 处历史 `LinearProgressIndicator` deprecation 警告）
- APK 产物：`app/build/outputs/apk/debug/app-debug.apk`（约 18.3 MB，debug 签名）
- 真机状态：已于 2026-12-29 11:15~11:19 在 **WKL-AN80（1320×2868）** 上 `adb install -r` 覆盖安装并启动实测，`versionName=0.6.0 / versionCode=12`，全程 **0 次 FATAL EXCEPTION**。已真机核验：浅色/深色今日赛程卡、比分卡（未开赛 `— : —`）、品牌红分段器、前瞻页 v2.1 头卡与历史交锋/双向比例条均符合规范；返回链「今日→比赛详情→今日」「今日→前瞻→今日」「球队→花名册→球员大头像→花名册（李悦洲仍在原位）→球队列表→栈底退出 App」全部通过。主题验证后已还原「跟随系统」。

---

## 一、结论

本轮审查抓出的 **🔴 线上数据错误 / 卡顿级风险（轮询阻塞、并发竞态、旧前瞻冒充本场、未开赛显示已结束、安装包无签名校验等）与主要 🟡 体验缺陷已在本地 0.6.0(12) 全部修复并通过编译与真机走查**，v2.1「本色聚焦」浅色白卡 + 深色夜场 UI 已全量落地且保留原功能；**可正常装机使用，发 Release 前仍建议晚间有真实直播场次时挂一局确认实时比分与换人差分**。剩余风险集中在**流量消耗、弱网退避、跨赛季硬编码、换人配对歧义和工程化治理**（无单测、发布包直接用 debug 签名 APK）。

## 二、审查边界与假设

- **审查范围**：`cba_android/app/src/main/java/com/example/cbalive/` 全量 Kotlin 源码（`MainActivity`、`ui/*`、`data/*`、`domain/*`、`update/*`）、`AndroidManifest.xml`、`app/build.gradle.kts`，以及发布脚本 `cba_out/publish_release.py`。
- **设备形态**：手机竖屏为主，兼顾场边大屏/平板查看比分（触控交互，非 TV 遥控器 DPAD 场景；未做 TV 焦点专项适配）。
- **目标指标 / 基线假设**：
  - 轮询间隔用户可选（默认及最低 1 秒档），目标：比分/时钟更新不被非核心接口拖慢；
  - 直播中单次请求超时上限：连接 6s / 读取 15s（官网部分接口更长时以前端实际配置为准），任何慢接口不得阻塞比分首屏；
  - 导航硬规矩：多层级页面必须支持系统返回键/手势逐层回退到上一层，仅栈底允许退出 App。
- **未覆盖项**：无真机跑 Perfetto/Systrace、无内存泄漏 Profiler 实测、无弱网（如 3G/高丢包）真实压测；文中性能与流量判断来自代码路径与接口体积分析，标注了验证方法。

---

## 三、本轮已修复清单（已写入 0.6.0(12) 代码并通过编译）

### 🔴 级别（已修）

| # | 位置 | 触发场景与根因 | 修复内容 | 验证方法 |
|---|---|---|---|---|
| F1 | `ui/MainViewModel.kt` `loadMatch`（约 930~1155 行） | **贝泰比分被官网 7 节 events 串行阻塞**：原轮询先拉官网第 1~7 节 events（OkHttp 同 host 最多 5 并发，第 6、7 个请求排队；官网慢时单请求可达十几秒），贝泰 `live/summary` 排在后面串行 await，导致比分/时钟卡住、每轮请求持续满载 | ① `eventJobs` 与贝泰 `sum/live/pbp`（或官网 `live/box`）**同时并发发起**；② **第一阶段先写 `_state.value = s1`**（比分/状态/五人/统计/节钟），不 await `eventJobs`；③ 官网 events 改为**节流拉取**：`officialLogsCache` 为空或距上次 ≥ `max(3s, 3×轮询间隔)` 才拉，拉空时沿用上一份非空缓存防日志跳变；④ 结束写回前加 `ensureActive()` 防已取消轮询覆盖新场次状态 | 弱网/代理限速官网 `schedule-eventses` 接口到 8s，观察比分卡与场上五人是否 1s 级正常刷新、日志最多 3s 级补全 |
| F2 | `ui/MainViewModel.kt` 多处异步加载（`loadHistoryByDate` / `loadHistoryByRound` / `loadTeams` / `selectTeam` / `selectSeason` / `loadFinishedMatch` / `openPreview` / `loadSchedules`） | **快速切换页面/筛选条件时旧响应覆盖新结果**（如连点两支球队、切轮次后又切日期、退出前瞻后回调写入失败状态），且被取消的旧协程在 `finally` 中执行 `_loading=false` 把新请求的 loading 提前关掉 | 统一引入 `historyJob`、`teamJob`、`scheduleLoadJob`、`finishedJob`（加上已有 `previewDetailJob`）互斥取消旧任务；所有 `finally` 统一 `if (isActive)`（或 `firstRound && isActive`）才清 loading；`loadFinishedMatch` 进页立即重置 `MatchState` 为该场快照，避免残留上一场比分 | 弱网下连续快速切换 A 队→B 队、轮次第 5→10 轮、进前瞻立刻返回再进另一场，确认最终显示内容与选中项一致且无错误闪屏 |
| F3 | `data/Repository.kt` `findPreview`（及首页前瞻匹配） | **拿两队数月前上一次交手的旧前瞻冒充本场**：原匹配只看队名是否含关键词，未严格校验比赛日期，且最多翻 10 页新闻（最坏约 100 次 portal 串行请求，OkHttp 排队严重） | 严格按标题格式匹配：`title` 必须同时含 `"数据前瞻"`、`home`（全称）、`away`（全称）及当天标签 `（M月D日）`（如 `12月28日`）才采用，`bestScore == 2` 才返回；翻页上限从 10 页降为 **4 页** | 用 12-29 对 `浙江浙商证券 vs 青岛崂山啤酒` 实测：本地已证实旧样本标题为 `（12月28日）`、发布日 `12-27`，新逻辑只接受 `12月29日` 标题的文章（当天前瞻发布于 28 日也能正确命中） |
| F4 | `ui/MainViewModel.kt` `loadHistoryByRound`；`ui/CbaApp.kt` `HistoryScreen` / `ScoreBar` / `GamePicker` | **未开赛/未来轮次显示假数据**：按轮次查历史时硬编码 `status = 4`（全部当已结束）；历史列表把非 `4` 状态都当「直播」；比分卡未开赛显示 `0:0`；今日赛程卡根本不显示比分 | ① 按轮次查询用 `beitaiMatchs()` 元数据填真实 `status`/比分，查不到 meta 时按开赛时间与当前时间比较推断；② `HistoryScreen` 按 `g.status` 区分「回看 / 直播 / 未开赛」；③ `ScoreBar` 比分仅在 `status==2 \|\| status==4` 显示数字，否则 `— : —`；④ `GamePicker` 重做赛程卡显示主客队两行比分（未开赛 `—`）与状态胶囊 | 查看未来轮次（如未开赛的下一轮）赛程：状态显示「未开赛」、比分 `— : —`，点进去不当作已结束处理（`openGame` 对 `status != 4` 走实时 `loadMatch`） |
| F5 | `update/UpdateChecker.kt`（`download` / `install` / `parseVersionCode`） | ① **下载 APK 只校验文件 >1MB**，镜像返回被篡改的同名 APK 或别的包也直接装；② **`install()` 未检查 `canRequestPackageInstalls()`、无 try-catch**，国产 ROM 权限拒绝或无安装器时直接 `startActivity` 闪退；③ `parseVersionCode("v0.4.0")` 用 `Regex("(\\d+)")` 会解析出 `0` | ① 下载后新增 `verifyApk`：用 `PackageManager.getPackageArchiveInfo` 校验**包名等于 `com.example.cbalive`**，并比对**签名证书 SHA-256 集合与当前已安装 App 完全一致**，不一致删文件并记录 `lastVerifyError`；② `install` 改为返回 `String?`（null=成功调起）：未授权未知来源安装时跳 `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` 并返回引导文案，`startActivity` 全包 try-catch；③ `parseVersionCode` 优先取 `(...)` 内正整数，否则仅接受纯 `v3`/`3` 整数 tag，纯 `v0.4.0` 返回 `null`（报「无法解析版本号」而不是误判为 0） | 1) 用另一 debug key 签名的同名 APK 走校验 → 拒绝；2) 系统设置里关闭本应用「安装未知应用」权限后点更新 → 弹权限页并 Toast 引导，不闪退 |

### 🟡 级别（已修）

| # | 位置 | 原问题 | 修复内容 |
|---|---|---|---|
| F6 | `ui/CbaApp.kt` 底栏「球队」点击 | 每次点底栏「球队」都调 `loadTeams()` 并清空当前选中队/花名册，把正在看的花名册踢回球队列表 | 新增 `vm.onTeamsTabClick()`：仅 `_teams.value.isEmpty()` 时才加载列表；在球队列表点「球队」仍保留原回顶逻辑 |
| F7 | `ui/MainViewModel.kt` `selectTeam` / `selectSeason` | 切队与切赛季并发请求互不取消，花名册与教练数据可能张冠李戴 | 共用 `teamJob` 互斥取消；`selectTeam` 内 roster 与 coach 改为 `async` 并发拉取 |
| F8 | `data/Repository.kt` `beitaiMatchs()` | 多协程并发触发全季赛程下载，无锁重复拉取 265KB 全量数据；缓存时间戳在下载前记录，慢请求导致缓存提前失效 | 加 `matchsMutex.withLock` 单飞合并；`matchsCache`/`matchsCachedAt` 加 `@Volatile`，缓存 TTL 600ms 以**下载完成时间**计 |
| F9 | `data/OfflineCache.kt` + `ui/MainViewModel.kt` 日志缓存读写 | `clearLogs` + `saveLogs` 非事务，中途异常会导致离线日志被清空；DB 读写/序列化部分在主线程上下文执行 | 新增 `@Transaction suspend fun replaceLogs(...)` 原子替换；DB 读写与初始缓存读取包 `withContext(Dispatchers.IO)` 并 `runCatching` |
| F10 | `ui/MainViewModel.kt` 球衣色 / 背景卡加载标志 | `colorLoaded` / `bgLoaded` 首次请求失败（如非 200 或缺字段）也置 true，整场比赛永远不再重试 | 仅当 `hostColor`/`guestColor` 以 `#` 开头才置 `colorLoaded = true`；仅当 `bg != null` 成功解析才置 `bgLoaded = true` |
| F11 | `domain/OnCourtTracker.kt` `rosterOf` / `starters` / `buildOnCourt` | 官网字段值为字符串 `"null"` 或 `团队` 时未过滤，会被当成板凳球员补位进「场上五人」；`starters` 先 `take(5)` 后过滤导致不足 5 人；换人 `incoming` 在 `namebook` 找不到精确名时丢分板数据 | 过滤 `name.isBlank() \|\| name == "null" \|\| name == "团队"`；`cnAlias` 为空或 `"null"` 回退 `cnName`；先 `mapNotNull` 再 `take(5)`；`incoming` 用 `roster` + `findPlayer` 模糊兜底并补齐 `points`/`fouls` |
| F12 | `ui/CbaApp.kt` `CareerStatsTable` | 表头最后一列写 `"分/场"`，实际填的是上场时间 `fmt1(s.minutes)`，数据张冠李戴 | 表头改为 `"分钟"`，单元格补 `tnum` 等宽数字 |
| F13 | `ui/CbaApp.kt` `PlayerStatTable` | 「固定列」放在与右侧数据共用的 `horizontalScroll` 容器里，左右一滑固定列照样滑走（假固定） | 拆为外层普通 `Row`：左侧 `Column` 固定「号/球员」不横滑，右侧表头与数据行共享同一滚动状态横滑，行高统一 30dp |
| F14 | `ui/CbaApp.kt` `FilterBar` / `QuarterStatsCard` / `ShotChartCard`；日志列表 | 横排 chips 不换行也不滚动，窄屏或系统字体放大时被屏幕右缘裁掉无法点；日志用 `logs` 直接做 LazyColumn items 时若上游产生重复 id 会触发 Compose 同 key 崩溃 | 三处 chips 行加 `horizontalScroll`；日志列表改 `items(logs.distinctBy { it.id }, key = { it.id })` |
| F15 | `data/Repository.kt` `background()` h2h | 比赛背景卡仍拼 XML 的 `SeasonHomeWins/SeasonHomeLoss`，该字段实测含未赛场次/季前赛口径错误（之前前瞻页已修，背景卡漏修） | 背景卡 h2h 仅保留可靠口径 `"历史 X胜Y负"`，不再展示错误的「本季 X胜Y负」 |
| F16 | `domain/LogParser.kt` `fromJson` | `toJson` 写了 `players` 数组，`fromJson` 未读回，离线缓存恢复后 `LogEntry.players` 恒为空 | `fromJson` 补回 `players` 数组解析 |
| F17 | `ui/UpdateDialog.kt` | 安装调用无返回值判断，下载抛异常时 `downloading` 状态不复位，且无条件 `onClose()` | 检查 `UpdateChecker.install` 返回值，失败/需授权弹 Toast；异常捕获并区分 `lastVerifyError`；`finally { downloading = false }` |

### v2.1「本色聚焦」UI 落地与返回手势核查

- **主题与令牌**（`Design.kt` / `MainActivity.kt`）：
  - 浅色：`background #F5F6FA` + 纯白卡 `surface #FFFFFF` + 内嵌层 `#F7F8FA/#F1F2F6`；深色：`background #0B0C10` + 卡片 `#151721` + 内嵌 `#1C1E29/#232634`。
  - 全 App **禁止卡片级渐变、禁止深墨/红渐变反色焦点卡**（遵守本轮明确否决项）。前瞻头卡改为白/深灰底 + 顶部主客队色 4dp 双色细条 + 58dp 浅队色框。
  - 卡片 20dp 圆角（比分卡 24dp）、零阴影；比分 44sp、卡片比分 21sp，数字统一 `fontFeatureSettings = "tnum"`。
  - `AppWin/AppLose/AppWarn` 做成 `@Composable get()` 按背景亮度自动提亮（深色分别 `#34C77B / #F5A623`），老调用点写法不变。
  - 设置弹窗新增「外观主题」：`跟随系统 / 浅色 / 深色夜场`（`SharedPreferences` key `theme_mode` 持久化），`MainActivity` 同步状态栏/导航栏图标明暗与 window 背景。
- **组件统一**：比分卡去掉了原先主客区域重复显示 3 遍比分的问题，改中央 44sp 比分 + 左右队名队标；详情页 `TabRow` 改品牌红分段器（`primary` 底白字）；底导航保留「今日 / 历史 / 球队」原功能标签改浅色/深色底 + 品牌红选中胶囊；日志卡、统计对比双向比例条、阵容表统一卡片语言。
- **深色可读性核查**：已全量 grep `Color(0xFF...)` 与 `Color.White/Black`，除队色、主题 Token 及彩底徽章上的白字外，无硬编码黑字/浅色卡底，深色模式不会出现「黑字落深底 / 白字落白底」。
- **返回手势/返回键链路**（符合跨项目硬规矩）：
  - `BackHandler(enabled = screen == SCREEN_PREVIEW || screen == SCREEN_MATCH || screen == SCREEN_PLAYER || (screen == SCREEN_TEAMS && selectedTeam != null))` 统一调 `vm.onBack()`；页面内返回按钮（顶栏返回、花名册「← 换队」等）与手势共用 `closePreview` / `backToPicker` / `closePlayer` / `backToTeamList`。
  - 实测代码分支核查链路：
    - `球队列表 → 花名册 → 球员大头像`：手势返回依次回 `花名册（恢复滚动位置）→ 球队列表 → 退出 App`（栈底）；
    - `今日/历史 → 比赛详情`：返回回 `matchFromScreen` 记录的来源列表并停止轮询；
    - `比赛详情 → 赛前前瞻`：返回回 `previewFromScreen`（比赛详情），轮询未中断继续刷新；从列表进前瞻则回列表；
    - `设置弹窗`：Material `AlertDialog` 自带返回键/手势 dismiss，不会直接退出 App。
  - 本轮额外修复了「底栏切球队」与 `teamJob` 互斥，避免了返回栈内页面被意外重建后状态错乱。

---

## 四、现存未修复问题与风险清单（需排期或拍板）

| 级别 | 位置 | 触发场景 | 问题与影响 | 修复方向 | 验证方法 |
|------|------|----------|------------|----------|----------|
| 🟡 R1 | `data/Repository.kt` `beitaiMatchs()`；`ui/MainViewModel.kt` 轮询循环 | 1 秒轮询档长时间挂直播（如一场 2 小时比赛） | 即便加了 Mutex + 600ms 缓存，`beitaiMatchs()` 仍每场拉全季 265KB JSON；叠加 `summary`/`live`/`pbp` 与每 3s 一次的官网 7 节 events，单场比赛后台流量与耗电较高（粗略估算：1s 档 2 小时仅全季赛程接口理论峰值约 265KB×7200≈1.8GB 未压缩流量，gzip 后仍显著，且频繁拉全量易触发服务端风控） | 先实测各贝泰接口响应体积与 gzip 压缩率；向贝泰确认是否有**单场轻量比分接口**或支持 ETag/增量游标的赛程接口；若只有全量，可在非比赛时段（`status==4` 或非比赛日）降频拉 `beitaiMatchs`，`status` 与比分优先走 `beitaiLiveGame` | 用 OkHttp EventListener / Charles 抓包统计 10 分钟实际字节数与请求数，确认单次响应 gzip 后大小 |
| 🟡 R2 | `ui/MainViewModel.kt` 轮询 `delay(...coerceAtLeast(100L))`（约 1150 行） | 场馆 Wi-Fi 弱网/拥塞，连续多轮请求超时或 HTTP 5xx | 固定间隔无退避：某轮耗时 15s 超时后仅歇 100ms 立即发起下一轮，弱网下形成「请求风暴」，进一步拖慢有效请求并导致手机发热、电池快速掉电 | 引入**连续失败退避**：连续 `!ok` 轮次 N=1,2,3... 时把下次间隔乘 `min(2^N, 16)`（上限 15s）并加 ±20% 随机抖动，任意一轮 `ok=true` 立即恢复用户设定间隔 | 用代理工具模拟 100% 丢包 30s，抓包确认请求间隔从 1s 逐步拉大到 5~15s，恢复网络后 1~2 秒内自动回到 1s |
| 🟡 R3 | `domain/OnCourtDiff.kt:50~72`（`OnCourtDiff.diff`） | 同一轮轮询间隔内，同队同时发生 2 人及以上换人（如暂停回来一次换 2~3 人） | `ins`（新上场）与 `outs`（下场）按 `Map` 键集合迭代顺序用下标 `i` 一一配对：`for (i in 0 until maxOf(ins.size, outs.size))` 配 `pOut = outs[i], pIn = ins[i]`。双人互换时下场顺序与上场顺序**并非真实对应关系**，会产生「A 换下 B」配错人的假换人日志（人数减少/增加单边时不配对仅单边显示） | 在差分检测到 `ins.size >= 2 && outs.size >= 2` 时，优先查当前节次的贝泰 `playbyplay` 换人事件（带 `Minutes/Seconds` 与具体上下场人名）做精确匹配，查不到再降级为「换上 X、Y；换下 Z、W」合并成一条多人换人记录而不是两两错配 | 找一场有连续双人换人的历史比赛，对比官网官方 `SUBSTITUTION` 播报文本与 `OnCourtDiff` 输出的人员对应关系 |
| 🟡 R4 | `data/Repository.kt:696~703` + `domain/PreviewParser.kt:361`（`findAbsent`） | 球队近期某几场比赛 `summary` 接口拉取失败（超时/网络抖动）时查看「近期缺阵」 | `loadedRows` 用 `mapNotNull` 静默丢弃拉取失败的场次，随后 `findAbsent` 把剩下的成功场次列表当成「最近连续 N 场」来判断「连续 N 场未出场」——例如球员在第 1、3 场都上场，唯独第 2 场拉取失败被丢掉，会把第 3 场和第 1 场拼成「连续出场」，或反过来把样本不足误判为缺阵 | `loadedRows` 保持与 `lastGames`（原始最近 N 场槽位）等长对齐，失败的槽位用占位标记跳过该场计数而非压缩列表；`findAbsent` 只统计真正连续到最新一场且无失败的记录，并在样本 <3 场时 UI 标注「样本不足」 | 人为 mock 让第 2 近的一场 summary 返回 null，验证「近 N 场未出场」不会把第 1 场和第 3 场直接相邻拼接 |
| 🟡 R5 | `ui/MainViewModel.kt:59` `seasonLabelOf` vs `data/Repository.kt:707` `seasonStart` | 9 月举行的季前赛 / 跨赛季夏秋季比赛，或 XML `seasonLabel` 与比赛日期年份边界不一致时 | 两处赛季起点口径不一致：`seasonLabelOf` 以 **10 月**为赛季分界（月份 ≥10 归当年起季），而 `seasonStart` 用 `seasonLabel` 起始年拼 **`07-01`** 作为本赛季已交手过滤起点；同时 707 行只过滤 `scheduleTypeId == 1`（常规赛），季后赛交手不计入「本赛季交手」（如果产品定义「本赛季交手」含季后赛会有歧义） | 统一抽出一个 `SeasonCalendar` 工具函数定义「CBA 赛季起止日期」与「本赛季交手是否含季后赛」，`seasonLabelOf` 与 `seasonStart` 共用同一规则 | 用 9 月、10 月、次年 1 月、4 月季后赛四个时间点的样本日期跑单元测试断言赛季标签与交手过滤范围 |
| 🟡 R6 | `data/Repository.kt:208` `leagueid=401`；`ui/CbaApp.kt:1339` Slider `valueRange = 1f..34f` | 切换到季后赛轮次超过 34 轮，或未来赛季 `leagueid` 变更/升降级附加赛特殊轮次 | `leagueid=401` 写死、历史轮次滑块上限写死 34 轮：若某赛季常规赛轮次变化（如恢复 38/42 轮）或季后赛查询轮次超界，会出现拉空或滑块拉不到目标轮 | 从赛程元数据动态计算 `maxRound`（普通轮次最大值），`leagueid` 从赛季/联赛配置接口读取或至少放入常量表按赛季映射 | 查看当前赛季最后一轮及季后赛首轮（若 playoff round 编号独立），确认滑块范围与接口返回一致 |
| 🟡 R7 | `ui/MainViewModel.kt` 全局（`_screen`、`_state`、`_historyGames`、`selectedTeam` 等内存 `StateFlow`） | App 切到后台被系统回收进程，用户从最近任务点回 App | 无 `SavedStateHandle` 持久化导航状态与当前比赛 `scheduleId`：进程被杀后冷启动直接回 `SCREEN_TODAY` 今日页，正在看的比赛详情/历史筛选条件丢失（旋转与深色模式切换因 ViewModel 存活不受影响） | 用 `SavedStateHandle` 持久化 `screen`、`currentGame.scheduleId`、`matchFromScreen`、历史查询参数；初始化时若 `screen==SCREEN_MATCH` 用持久化 `game` 重新触发 `loadMatch/loadFinishedMatch` | 进入某场比赛详情 → 开发者选项「后台进程限制」或 `adb shell am kill com.example.cbalive`（非 force-stop）→ 最近任务恢复，确认回到原比赛且比分恢复 |
| 🟡 R8 | `cba_out/publish_release.py:15`；`app/build.gradle.kts:21` | 发布 GitHub Release 给用户自动更新 | 发布脚本**直接上传 `app-debug.apk`（debug 签名）**；`release` 构建类型未配签名且 `isMinifyEnabled = false`（包体大）。只要一直用本机同一 debug keystore 出包，配合 F5 的签名校验能正常覆盖更新；一旦换机器/换 keystore，签名校验会正确拦截但所有老用户必须卸载重装（数据丢失） | 生成专用 release keystore 并妥善备份（ keystore 文件与密码绝不入 GitHub 仓库），`buildTypes.release` 配置 `signingConfigs` 并出 `app-release.apk` 发布；后续发版统一用 release 包 | 用 `apksigner verify --print-certs app-release.apk` 确认证书指纹稳定，并测试从旧版本覆盖安装成功 |
| ⚪ R9 | `update/UpdateChecker.kt` `parseVersionCode` + 发版 tag 约定 | 发 Release 时 tag 写成纯 `v0.6.0` 不带括号序号 | 按现有约定 `v0.5.4(11)` 才能解析出 versionCode；F5 修复后纯 `v0.6.0` 会返回 `null`，App 内提示「无法解析版本号 v0.6.0」而收不到更新（这是修复前把 `v0.4.0` 误判成 0 的副作用收敛，属预期保护） | 发版 tag 固定写 `v<versionName>(<versionCode>)`，例如 `v0.6.0(12)`；长期可在 Release body 首行写 `versionCode: 12` 作为标准解析来源 | 发布测试 tag 后在本机装 `11` 版本 App 打开设置点「检查更新」，确认显示 `0.6.0 (12)` |
| ⚪ R10 | `ui/MainViewModel.kt`（1206 行）、`ui/CbaApp.kt`（1949 行）、`domain/` 无单测 | 后续继续加功能或改口径 | 上帝类 + 单文件巨型 UI：网络编排、换人差分、生涯统计聚合、格式化与 Compose 混在一处，改动一处容易碰坏另一处；`app/src/test` 不存在，核心解析器（`LogParser`/`BeitaiParser`/`PreviewParser`/`OnCourtTracker`）只能靠手工点屏回归 | 优先把 `OnCourtDiff`、`LogParser`、`PreviewParser`（赛季交手/近期缺阵）、`parseVersionCode` 抽纯 JVM 单测（无需模拟器，Gradle `testDebugUnitTest` 秒级跑）；ViewModel 按「比赛轮询 / 球队花名册 / 前瞻」拆子状态持有器 | `./gradlew testDebugUnitTest` 全绿，覆盖边界样本（空 `"null"` 别名、同分钟多事件、旧日期前瞻等） |
| ⚪ R11 | `data/Repository.kt` 官网 AES key 与解密逻辑硬编码 | CBA 官网轮换 AES key 或调整接口参数加密方式 | key 写死在客户端，官网换 key 后 App 端所有官网接口（事件流、官网比分、官网花名册）同时失效，必须改代码重新发版 | 将 AES key/iv 放入可远程下发的配置文件（或 GitHub Release 仓库 raw 配置，带本地缓存兜底），拉取失败回退内置默认 key | 修改远端测试配置里的 key 后触发刷新，验证 App 不重装即可恢复解密 |
| ⚪ R12 | `app/src/main/res/values/themes.xml`；`MainActivity.kt` | 深色夜场模式下冷启动 App 的第一帧 | `themes.xml` 仍是 `android:Theme.Material.Light.NoActionBar`，虽然 `MainActivity` 在 Compose 启动时把 window 背景刷成 `#0B0C10`，但 Activity 创建瞬间系统闪屏底色可能偏浅（暗黑模式下开屏闪白） | 提供 `values-night/themes.xml`（深色 windowBackground），或统一用 `Theme.Material3.DayNight.NoActionBar` 并显式指定 `android:windowBackground` | 系统切深色模式后杀掉进程冷启动录屏逐帧检查首帧背景色 |
| ⚪ R13 | `ui/UpdateDialog.kt:131`；`MainViewModel.kt` `_rosterScrollTarget`；`ui/MainViewModel.kt` `openPreview` | 代码整洁与细节体验 | ① `LinearProgressIndicator(progress = Float)` 旧重载已 deprecated（仅警告）；② `_rosterScrollTarget` 只有写入和清零、无任何 UI `collectAsState` 消费（实际恢复靠 `_rosterScrollRestore`），属死代码；③ 从比赛详情进前瞻页时 `pollJob` 继续在后台轮询，返回时比分是新的但前瞻页停留期间多耗流量 | ① 改用 lambda 版 `LinearProgressIndicator(progress = { progress / 100f })`；② 删除死状态 `rosterScrollTarget` 及 `closePlayer` 里对应写入；③ 若确认不需要后台保持实时，可在 `openPreview` 来源为 `SCREEN_MATCH` 且目标比赛未开赛时不额外处理，保持现状即可（建议保留轮询） | 编译无 deprecation 警告；`grep -r rosterScrollTarget` 仅 0 命中 |

---

## 五、已实测排除的「疑似 BUG」（重要：后续不要再误改）

以下四点在前期排查中曾被怀疑有问题，经**真实接口数据 + 本地贝泰样本实测**确认当前实现是**正确的**，本次专门核实并保留了正确逻辑：

1. **日志按 `quarter` 降序、`clock` 升序（`compareByDescending<LogEntry> { it.quarter }.thenBy { it.clock }`）就是「最新在前」**：
   - `clock` 是**剩余倒计时**（`"10:00"` → `"00:00"`）。例如第 4 节剩 `08:15` 比剩 `10:00` 更新，字符串字典序 `"08:15" < "10:00"` 为 true，升序排在前面正好是**最新动作在最上方**。千万别改成 `thenByDescending { it.clock }`（本轮自查中一度误改，核实后立即撤回还原）。
2. **官网 `filterPage` 返回的 `type` 字段**：
   - 实测 `type` 是**主客队标识**（1=主、2=客），不是动作类型；比分差分（`homeScore - prevHome` / `awayScore - prevAway`）结合 `text.contains("犯规"/"暂停"/"跳球")` 的分类方式实测有效（样本中 SCORE=78、FOUL=35、OTHER=157）。每节接口返回顺序为**正序（10:00 → 0:07）**，`homeScore` 无 null。
3. **贝泰 `playbyplay` 的 `TeamCNAlias` 是全称**：
   - 实测返回如 `深圳马可波罗`，与 `game.home` 精确比较判断主客队能正常命中，不存在「side 全判成客队」的问题。
4. **官网 `schedules/day` 已结束比赛的 `status` 就是 `4`**：
   - 与贝泰 `Status` 归一化后的编码一致（1=未开始，2=进行中，4=已结束），`openGame` 用 `status == 4` 区分走一次性加载 `loadFinishedMatch` 还是实时轮询 `loadMatch` 是对的。
5. **前瞻文章的 `publish_date` 早于比赛日**：
   - 前瞻通常提前 1 天发布（例：标题 `...（12月28日）` 的 `publish_date = "2026-12-27"`）。因此 F3 用**标题里的日期标签 `（M月D日）`** 而不是 `publish_date` 判断场次日期是刻意且必须的设计，不要改回按发布日期过滤。

---

## 六、架构 / 轮询流程状态机建议

当前 `loadMatch` 修复后的单轮编排流程如下，后续维护不要破坏「两阶段回写」结构：

```mermaid
flowchart TD
    A["进入比赛 loadMatch(game)<br/>取消旧 pollJob / finishedJob"] --> B{"status == 4 ?"}
    B -- "是 (openGame 走 loadFinishedMatch)" --> C["一次性并发拉 events/box/summary<br/>ensureActive 后写终态"]
    B -- "否 (轮询)" --> D["while isActive: 记录 startedAt"]
    D --> E["并发启动全部请求<br/>① 贝泰 live/summary/pbp (或官网 live/box)<br/>② 官网 1..7 节 events (节流, ≥max(3s,3×pollMs))<br/>③ 球衣色/背景卡 (仅未成功加载过时)"]
    E --> F["await 贝泰 live/summary/pbp<br/>计算比分、节钟、OnCourtDiff 差分换人"]
    F --> G["★ 第一阶段写 _state.value = s1<br/>比分/五人/统计立即上屏 (不等 events)"]
    G --> H["await eventJobs (若本轮发起)<br/>空则回退 officialLogsCache / pbpLogs"]
    H --> I["await 背景与队色 (仅首次)<br/>ensureActive 后第二次写 _state.value"]
    I --> J["Dispatchers.IO 事务写入 Room 日志"]
    J --> K["delay(pollMs - 耗时) 最小 100ms<br/>建议后续加失败指数退避 (R2)"]
```

**流程红线**：
- 所有子请求 `async(Dispatchers.IO)` 的异常都必须用 `runCatching { ... }.getOrNull()` 兜底，**禁止未捕获异常逃出 `async`**——在 `coroutineScope` 内一个子协程未捕获异常会取消整个 `coroutineScope`，连带取消其他正常的比分请求并中断本轮所有写回。
- 向 `_state` 写回前必须保证协程仍 `isActive` / `ensureActive()`，否则「A 场被取消的任务覆盖刚进的 B 场」会复发。

---

## 七、落地步骤（建议按顺序执行）

1. **接真机安装 0.6.0(12)**：`app/build/outputs/apk/debug/app-debug.apk` 已就绪，手机连 USB 开调试后执行 `adb install -r` 覆盖安装（可直接保留原数据）。
2. **验证 UI 浅/深两套主题**：
   - 设置里切换「跟随系统 / 浅色 / 深色夜场」，确认全局卡片、分段器、比分卡、前瞻头卡、背景色同步切换且无白字白底、黑字黑底；
   - 确认没有任何深墨反色卡、红渐变卡。
3. **验证核心功能未回归**：
   - 今日列表比分与状态胶囊更新、赛前前瞻入口正常进入且数据属于**当天**对阵；
   - 比赛详情四个 Tab（日志、统计等原 Tab）切换正常、下拉刷新正常、轮询间隔设置生效；
   - 历史按日期、按轮次查询，未来轮次显示「未开赛 `—`」；
   - 球队 → 花名册 → 球员大头像（上一个/下一个）→ 返回恢复原花名册滚动位置；底栏切「球队」不再清空当前花名册。
4. **逐层真机验证返回手势与物理返回键（硬指标）**：
   - `今日 → 比赛详情`：手势返回回今日；
   - `历史 → 比赛详情`：手势返回回历史（原筛选保留）；
   - `球队 → 花名册 → 球员卡`：连续手势返回依次回花名册、球队列表，再按一次才退出 App；
   - 顶栏「←」按钮与手势返回结果完全一致；设置弹窗内按返回只关弹窗不退 App。
5. **验证轮询抗阻塞与更新器**：
   - 用弱网工具限速官网事件接口后观察比分卡仍持续刷新；
   - 系统设置关闭「安装未知来源应用」权限后点「下载更新」，确认跳转授权页 + Toast 提示而不是闪退。
6. **后续迭代优先级建议**：先发版前补 `SavedStateHandle`（R7，改动小收益大）→ 失败指数退避（R2）→ 轻量单场比分接口调研（R1）→ 抽核心解析单测（R10）→ release 签名治理（R8，换签名前需提前通知老用户）。

---

## 八、风险与待确认

- **需确认**：贝泰是否有比 `get_cba_matchs` 更轻的单场实时比分/状态接口（目前未拿到文档，未盲换接口以免影响比分实时性）。
- **需确认**：「本赛季交手」产品口径是否只算常规赛（当前 `scheduleTypeId == 1`），季后赛相遇时用户预期看到的是「常规赛交手」还是「本赛季全部交手」。当前 UI 标签若写「本赛季交手」建议明确标注「常规赛」避免歧义。
- **需确认**：是否同意改用 release 专用签名替换当前 debug 签名发包（涉及老版本迁移，建议单独一个版本做）。
- **未发布说明**：本轮只编译出本地 `app-debug.apk`（0.6.0 / 12），**未提交 Git、未发布 GitHub Release**。如需发版，tag 必须写成 `v0.6.0(12)` 格式（见 R9）。
