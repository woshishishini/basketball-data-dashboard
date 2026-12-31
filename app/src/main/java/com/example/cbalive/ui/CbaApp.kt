package com.example.cbalive.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import com.example.cbalive.data.*
import com.example.cbalive.domain.LogParser
import java.text.SimpleDateFormat
import java.util.*

/** 缺省主客色：球衣色数据缺失时回退「主红客蓝」（用户规则）；统一取 Design.kt 语义色 */
private val DefaultHomeColor = AppHomeFallback
private val DefaultAwayColor = AppAwayFallback
/** 球员头像统一圆角方形 + Fit，避免圆形 Crop 裁掉头部/肩膀 */
private val PlayerAvatarShape = RoundedCornerShape(8.dp)
private val WarnColor: Color @Composable get() = AppWarn
private const val TAB_RESET_MATCH_LOG = 100
private const val TAB_RESET_MATCH_STATS = 101
private const val TAB_RESET_MATCH_COURT = 102

/** 无底色卡片统一去 elevation：透明卡片带阴影会多一层绘制，滑动时是明显开销 */
@Composable
private fun noElevation() = CardDefaults.cardElevation(defaultElevation = 0.dp)

/** 解析 #RRGGBB；空或非法返回 fallback */
private fun parseTeamColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank() || !hex.startsWith("#")) return fallback
    return runCatching {
        val h = hex.removePrefix("#")
        if (h.length != 6) return fallback
        Color(0xFF000000.toInt() or h.toLong(16).toInt())
    }.getOrDefault(fallback)
}

/** 按当前比赛取主客色：有球衣色用球衣色，否则主红客蓝 */
private fun homeColorOf(s: MatchState) = parseTeamColor(s.homeColor, DefaultHomeColor)
private fun awayColorOf(s: MatchState) = parseTeamColor(s.awayColor, DefaultAwayColor)

/** 重复点击 tab 时把对应列表滚回起始位；首次组合不触发，避免覆盖花名册返回时的位置恢复 */
@Composable
private fun ScrollToTopOnTick(resetTick: Int, state: LazyListState) {
    var lastTick by remember { mutableIntStateOf(resetTick) }
    LaunchedEffect(resetTick) {
        if (resetTick != lastTick) {
            lastTick = resetTick
            state.scrollToItem(0)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterialApi::class)
@Composable
fun CbaApp(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    val schedules by vm.schedules.collectAsState()
    val previews by vm.previews.collectAsState()
    val lineups by vm.lineups.collectAsState()
    val tab by vm.tab.collectAsState()
    val loading by vm.loading.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val error by vm.error.collectAsState()
    val sideFilter by vm.sideFilter.collectAsState()
    val catFilter by vm.categoryFilter.collectAsState()
    val screen by vm.screen.collectAsState()
    val selectedTeam by vm.selectedTeam.collectAsState()
    val dataSource by vm.dataSource.collectAsState()
    val keepScreenOn by vm.keepScreenOn.collectAsState()
    val pollMs by vm.pollMs.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val topScore by vm.topScore.collectAsState()
    val topOther by vm.topOther.collectAsState()
    val previewInsight by vm.previewInsight.collectAsState()
    val teamLogos by vm.teamLogos.collectAsState()
    val lineupGame by vm.lineupGame.collectAsState()
    val today = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    }
    LaunchedEffect(Unit) { vm.loadSchedules(today) }
    // 横竖屏切换时重建 UI 组合树，清除 HorizontalPager / 横向滚动状态中残留的旧尺寸偏移；
    // ViewModel 中的 screen/tab/比赛数据保留，旋转后仍停留在当前页面。
    val orientation = LocalConfiguration.current.orientation
    key(orientation) {
        var showSettings by remember { mutableStateOf(false) }
        // 每个 tab 的「回到起始位」信号：重复点击同一个 tab 时递增
        var resetTicks by remember { mutableStateOf(emptyMap<Int, Int>()) }
        fun tapTab(key: Int) {
            resetTicks = resetTicks + (key to (resetTicks[key] ?: 0) + 1)
        }
        fun matchTabResetKey(page: Int) = when (page) {
            0 -> TAB_RESET_MATCH_LOG
            1 -> TAB_RESET_MATCH_COURT
            else -> TAB_RESET_MATCH_STATS
        }

        // 主界面底部 3 Tab 与比赛详情 3 Tab 均支持左右滑动切换：
        // 点击 Tab 只改 ViewModel 的 screen/tab，由 LaunchedEffect 驱动 Pager 动画；
        // 滑动结束后 settledPage 同步回 ViewModel，双向不抖动。
        val rootPager = rememberPagerState(initialPage = screen.coerceIn(0, 2), pageCount = { 3 })
        val matchPager = rememberPagerState(initialPage = tab.coerceIn(0, 2), pageCount = { 3 })
        LaunchedEffect(screen) {
            if (screen in 0..2 && rootPager.currentPage != screen) rootPager.animateScrollToPage(screen)
        }
        LaunchedEffect(rootPager.settledPage) {
            val p = rootPager.settledPage
            if (screen in 0..2 && p != screen) {
                vm.navigate(p)
                tapTab(p)
            }
        }
        LaunchedEffect(tab) {
            if (matchPager.currentPage != tab) matchPager.animateScrollToPage(tab)
        }
        LaunchedEffect(matchPager.settledPage) {
            val p = matchPager.settledPage
            if (p != tab) {
                vm.setTab(p)
                tapTab(matchTabResetKey(p))
            }
        }

        // 手势/物理返回：前瞻/名单回来源页、子页面回上一层，顶层 tab 交给系统退出
        BackHandler(enabled = screen == SCREEN_PREVIEW || screen == SCREEN_LINEUP || screen == SCREEN_MATCH
            || screen == SCREEN_PLAYER || (screen == SCREEN_TEAMS && selectedTeam != null)) {
            vm.onBack()
        }

        Scaffold(
            topBar = {
                if (screen == SCREEN_PREVIEW) {
                    // 前瞻页独立顶栏：左上角返回与系统返回手势共用 closePreview()
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                        title = { Text("赛前前瞻", fontSize = 20.sp, fontWeight = FontWeight.Bold) },
                        navigationIcon = {
                            IconButton(onClick = { vm.closePreview() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                            }
                        },
                        actions = {
                            val rc = previewInsight?.roundCn.orEmpty()
                            if (rc.isNotBlank()) {
                                Box(
                                    Modifier.padding(end = 12.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.11f))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(rc, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        },
                    )
                } else if (screen == SCREEN_LINEUP) {
                    // 两队12人名单页独立顶栏：左上角返回与系统返回手势共用 closeLineup()
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                        title = {
                            Column {
                                Text("上场球员名单", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                if (lineupGame != null) {
                                    Text("${lineupGame!!.home} vs ${lineupGame!!.away}",
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { vm.closeLineup() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                            }
                        },
                        actions = {
                            IconButton(onClick = { vm.reloadLineup() }) {
                                Icon(Icons.Default.Refresh, contentDescription = "刷新名单")
                            }
                        },
                    )
                } else if (screen != SCREEN_PLAYER) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                        title = {
                            Column {
                                Text("CBA 赛场数据", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                if (screen == SCREEN_MATCH && state.homeTeam.isNotBlank()) {
                                    Text("${state.homeTeam} vs ${state.awayTeam}",
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        },
                        actions = {
                            IconButton(onClick = { vm.refreshCurrent() }) {
                                Icon(Icons.Default.Refresh, contentDescription = "刷新")
                            }
                            IconButton(onClick = { showSettings = true }) {
                                Icon(Icons.Default.Settings, contentDescription = "设置")
                            }
                            if (screen == SCREEN_MATCH) {
                                TextButton(onClick = { vm.backToPicker() }) { Text("返回") }
                            }
                        },
                    )
                }
            },
            bottomBar = {
                if (screen != SCREEN_MATCH && screen != SCREEN_PLAYER && screen != SCREEN_PREVIEW
                    && screen != SCREEN_LINEUP) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        val itemColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        NavigationBarItem(
                            selected = rootPager.currentPage == SCREEN_TODAY,
                            onClick = { vm.navigate(SCREEN_TODAY); tapTab(SCREEN_TODAY) },
                            icon = { Icon(Icons.Outlined.Event, null, Modifier.size(22.dp)) },
                            label = { Text("今日", fontSize = 11.sp) },
                            colors = itemColors,
                        )
                        NavigationBarItem(
                            selected = rootPager.currentPage == SCREEN_HISTORY,
                            onClick = { vm.navigate(SCREEN_HISTORY); tapTab(SCREEN_HISTORY) },
                            icon = { Icon(Icons.Outlined.History, null, Modifier.size(22.dp)) },
                            label = { Text("历史", fontSize = 11.sp) },
                            colors = itemColors,
                        )
                        NavigationBarItem(
                            selected = rootPager.currentPage == SCREEN_TEAMS,
                            onClick = { vm.onTeamsTabClick(); tapTab(SCREEN_TEAMS) },
                            icon = { Icon(Icons.Outlined.Groups, null, Modifier.size(22.dp)) },
                            label = { Text("球队", fontSize = 11.sp) },
                            colors = itemColors,
                        )
                    }
                }
            },
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                error?.let { msg ->
                    Snackbar(modifier = Modifier.padding(8.dp), action = {
                        TextButton(onClick = { vm.clearError() }) { Text("知道了") }
                    }) { Text(msg) }
                }

                val pullState = rememberPullRefreshState(
                    refreshing = refreshing,
                    onRefresh = { vm.refreshCurrent() },
                )
                Box(Modifier.fillMaxSize().pullRefresh(pullState, enabled = screen != SCREEN_PLAYER && screen != SCREEN_PREVIEW)) {
                    when (screen) {
                        SCREEN_TODAY, SCREEN_HISTORY, SCREEN_TEAMS -> {
                            HorizontalPager(state = rootPager, modifier = Modifier.fillMaxSize()) { page ->
                                when (page) {
                                    SCREEN_TODAY -> GamePicker(schedules, previews, loading,
                                        lineups = lineups,
                                        teamLogos = teamLogos,
                                        resetTick = resetTicks[SCREEN_TODAY] ?: 0,
                                        onPick = { vm.loadMatch(it) },
                                        onPreview = { vm.openPreview(it) },
                                        onLineup = { vm.openLineup(it) })
                                    SCREEN_HISTORY -> HistoryScreen(vm, resetTicks[SCREEN_HISTORY] ?: 0)
                                    SCREEN_TEAMS -> TeamsScreen(vm, resetTicks[SCREEN_TEAMS] ?: 0)
                                }
                            }
                        }
                        SCREEN_LINEUP -> LineupDetailScreen(vm, teamLogos)
                        SCREEN_PLAYER -> PlayerCardScreen(vm)
                        SCREEN_PREVIEW -> PreviewInsightScreen(vm)
                        SCREEN_MATCH -> Column(Modifier.fillMaxSize()) {
                            ScoreBar(state, teamLogos)
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shadowElevation = 0.dp,
                            ) {
                                Row(Modifier.fillMaxWidth().padding(3.dp)) {
                                    listOf(0 to "实时日志", 1 to "场上五人", 2 to "数据统计").forEach { (idx, label) ->
                                        val selected = matchPager.currentPage == idx
                                        Box(
                                            Modifier.weight(1f).height(36.dp)
                                                .clip(RoundedCornerShape(11.dp))
                                                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                                                .clickable {
                                                    vm.setTab(idx)
                                                    tapTab(matchTabResetKey(idx))
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                            HorizontalPager(
                                state = matchPager,
                                modifier = Modifier.fillMaxSize().weight(1f),
                            ) { page ->
                                when (page) {
                                    0 -> Column(Modifier.fillMaxSize()) {
                                        FilterBar(sideFilter, catFilter, vm)
                                        LogList(vm, state, resetTicks[TAB_RESET_MATCH_LOG] ?: 0)
                                    }
                                    1 -> OnCourtScreen(state, vm, resetTicks[TAB_RESET_MATCH_COURT] ?: 0)
                                    else -> StatsScreen(state, vm, resetTicks[TAB_RESET_MATCH_STATS] ?: 0)
                                }
                            }
                        }
                    }
                    PullRefreshIndicator(
                        refreshing = refreshing,
                        state = pullState,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }

        if (showSettings) {
            SettingsDialog(
                current = dataSource,
                keepScreenOn = keepScreenOn,
                pollMs = pollMs,
                themeMode = themeMode,
                topScore = topScore,
                topOther = topOther,
                onSelect = { vm.setDataSource(it) },
                onKeepScreenOn = { vm.setKeepScreenOn(it) },
                onPollMs = { vm.setPollMs(it) },
                onThemeMode = { vm.setThemeMode(it) },
                onTopScore = { vm.setTopScore(it) },
                onTopOther = { vm.setTopOther(it) },
                onDismiss = { showSettings = false },
            )
        }
    }
}

@Composable
private fun SettingsDialog(
    current: String,
    keepScreenOn: Boolean,
    pollMs: Long,
    themeMode: String,
    topScore: Int,
    topOther: Int,
    onSelect: (String) -> Unit,
    onKeepScreenOn: (Boolean) -> Unit,
    onPollMs: (Long) -> Unit,
    onThemeMode: (String) -> Unit,
    onTopScore: (Int) -> Unit,
    onTopOther: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf(
        SOURCE_BEITAI to "贝泰公网接口（默认）",
        SOURCE_OFFICIAL to "CBA 官网接口",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("实时数据源", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("选择赛程 / 比分 / 统计 / 场上五人的取数来源。切换后立即刷新当前页，设置会保存。",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                options.forEach { (key, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(key) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == key, onClick = { onSelect(key) })
                        Spacer(Modifier.width(6.dp))
                        Column {
                            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                if (key == SOURCE_BEITAI)
                                    "明文 JSON，赛程/统计/场上五人真值一次拉齐；实时日志换人仍由官网补齐，统计页换上换下按场上五人差分"
                                else
                                    "AES 加密，官网全量动作流与换人推导；请求较多、刷新略慢",
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Text("外观主题", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("浅色适合白天，深色夜场适合转播暗环境，设置会保存。", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色夜场").forEach { (key, label) ->
                        val selected = themeMode == key
                        Box(
                            Modifier.weight(1f).height(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { onThemeMode(key) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Text("单项 Top", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                TopSettingRow("得分 Top", topScore, 1..5, onTopScore)
                Spacer(Modifier.height(8.dp))
                TopSettingRow("其他 Top", topOther, 1..3, onTopOther)
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Text("实时数据轮询间隔", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                Text("比赛详情页与当日有进行中比赛时的取数频率，默认 1 秒；1 秒请求量较大，网络不稳可调大。设置会保存。",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1000L, 2000L, 3000L, 5000L, 10000L).forEach { ms ->
                        val selected = pollMs == ms
                        Box(
                            Modifier.weight(1f).height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surface
                                )
                                .border(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(8.dp),
                                )
                                .clickable { onPollMs(ms) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${ms / 1000}秒",
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Row(
                    Modifier.fillMaxWidth().clickable { onKeepScreenOn(!keepScreenOn) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("屏幕常亮（不息屏）", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(2.dp))
                        Text("开启后查看比赛 / 直播期间屏幕不自动熄灭，设置会保存",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = keepScreenOn, onCheckedChange = onKeepScreenOn)
                }
                UpdateSection(onClose = onDismiss)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

/** 设置弹层中的 Top 条数选择行：标签 + 数字选项，无冗余说明 */
@Composable
private fun TopSettingRow(label: String, value: Int, range: IntRange, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(88.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            range.forEach { n ->
                val selected = value == n
                Box(
                    Modifier.weight(1f).height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                        .border(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(8.dp),
                        )
                        .clickable { onSelect(n) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "$n", fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

/** 按队名解析队徽 URL：先精确匹配，再按简称互相包含匹配（如“浙江稠州金租”与“浙江稠州”） */
private fun resolveTeamLogo(logos: Map<String, String>, name: String): String {
    if (name.isBlank() || logos.isEmpty()) return ""
    logos[name]?.let { return it }
    val hit = logos.entries.firstOrNull { (k, _) -> k.length >= 2 && name.length >= 2 && (k.contains(name) || name.contains(k)) }
    return hit?.value.orEmpty()
}

/**
 * 主客队徽徽章：优先展示队徽（浅底托保证深色模式下清晰），加载中或失败回退原主/客文字色块。
 */
@Composable
private fun TeamBadge(
    logoUrl: String,
    tag: String,
    color: Color,
    size: androidx.compose.ui.unit.Dp,
    corner: androidx.compose.ui.unit.Dp = 8.dp,
    fallbackBg: Color = color,
) {
    val full = if (logoUrl.startsWith("//")) "https:$logoUrl" else logoUrl
    val fallback: @Composable () -> Unit = {
        Box(Modifier.size(size).clip(RoundedCornerShape(corner)).background(fallbackBg), contentAlignment = Alignment.Center) {
            Text(tag, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (full.isBlank()) {
        fallback()
    } else {
        Box(Modifier.size(size).clip(RoundedCornerShape(corner)).background(Color(0xFFF5F6FA)), contentAlignment = Alignment.Center) {
            SubcomposeAsyncImage(
                model = full,
                contentDescription = tag,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size).padding(size * 0.07f),
                loading = {
                    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
                        Text(tag, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                },
                error = { fallback() },
            )
        }
    }
}

/** 比赛选择页 */
@Composable
private fun GamePicker(
    schedules: List<ScheduleGame>,
    previews: Map<Long, MatchPreview>,
    loading: Boolean,
    lineups: Map<Long, PlayerLineup> = emptyMap(),
    teamLogos: Map<String, String> = emptyMap(),
    resetTick: Int,
    onPick: (ScheduleGame) -> Unit,
    onPreview: (ScheduleGame) -> Unit,
    onLineup: (ScheduleGame) -> Unit,
) {
    val listState = rememberLazyListState()
    ScrollToTopOnTick(resetTick, listState)
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("今日赛程", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("点击比赛看实时数据 · 前瞻与名单入口在卡片下方", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        if (loading && schedules.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (schedules.isEmpty()) {
            Text("今日无赛程或加载失败，下拉刷新重试",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(schedules, key = { it.scheduleId }) { g ->
                    val pv = previews[g.scheduleId]
                    AppCard(Modifier.fillMaxWidth(), onClick = { onPick(g) }) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    (if (g.round > 0) "第${g.round}轮 · " else "") + g.time.drop(11).take(5).ifBlank { g.time },
                                    fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                StatusPill(
                                    when (g.status) { 2 -> "直播中"; 4 -> "已结束"; else -> "未开始" },
                                    when (g.status) {
                                        2 -> AppLiveRed
                                        4 -> MaterialTheme.colorScheme.outline
                                        else -> MaterialTheme.colorScheme.primary
                                    },
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            GameTeamLine(g.home, g.homeScore, g.status, homeTeam = true, win = g.status != 1 && g.homeScore > g.awayScore, logoUrl = resolveTeamLogo(teamLogos, g.home))
                            Spacer(Modifier.height(8.dp))
                            GameTeamLine(g.away, g.awayScore, g.status, homeTeam = false, win = g.status != 1 && g.awayScore > g.homeScore, logoUrl = resolveTeamLogo(teamLogos, g.away))
                            if (pv != null) {
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                        .clickable { onPreview(g) }
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Outlined.Description, null,
                                        Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("赛前前瞻", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(8.dp))
                                    Text("场均对比 · 核心球员 · 近期缺阵",
                                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f))
                                    Icon(
                                        Icons.Outlined.ChevronRight, null,
                                        Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            LineupBlock(
                                lineup = lineups[g.scheduleId],
                                onClick = { onLineup(g) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 首页「上场球员」入口链接：点击进入两队12人名单页；未发布时按官网口径提醒 */
@Composable
private fun LineupBlock(lineup: PlayerLineup?, onClick: () -> Unit) {
    val isWarn = lineup != null && !lineup.isReady
    val tip = when {
        lineup == null -> "正在获取上场球员名单…"
        lineup.isReady -> "主${lineup.home.players.size} · 客${lineup.away.players.size} · 两队12人名单"
        else -> lineup.tip.ifBlank { "球员名单未上传" }
    }
    val tint = if (isWarn) WarnColor else MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Groups, null, Modifier.size(15.dp), tint = tint)
        Spacer(Modifier.width(6.dp))
        Text("上场球员", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = tint)
        Spacer(Modifier.width(8.dp))
        Text(tip, fontSize = 11.sp, color = if (isWarn) WarnColor else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(15.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 两队12人名单页：官网赛前名单发布后展示主客各12人头像、号码与姓名 */
@Composable
private fun LineupDetailScreen(vm: MainViewModel, teamLogos: Map<String, String>) {
    val game by vm.lineupGame.collectAsState()
    val lineups by vm.lineups.collectAsState()
    var showUnplay by remember { mutableStateOf(false) }
    val g = game ?: return
    val lineup = lineups[g.scheduleId]
    val homeLogo = resolveTeamLogo(teamLogos, g.home)
    val awayLogo = resolveTeamLogo(teamLogos, g.away)
    // 横屏（或宽屏平板）每排 6 人；竖屏保持每排 3 人
    val cfg = LocalConfiguration.current
    val landscape = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE || cfg.screenWidthDp >= 720
    val gridColumns = if (landscape) 6 else 3
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        item(key = "head") {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${g.time.take(10)} ${g.time.drop(11).take(5)}" +
                            if (g.round > 0) " · 第${g.round}轮" else "",
                            fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        StatusPill(
                            when (g.status) { 2 -> "直播中"; 4 -> "已结束"; else -> "未开始" },
                            when (g.status) {
                                2 -> AppLiveRed
                                4 -> MaterialTheme.colorScheme.outline
                                else -> MaterialTheme.colorScheme.primary
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TeamBadge(homeLogo, "主", DefaultHomeColor, size = 34.dp, corner = 10.dp,
                            fallbackBg = DefaultHomeColor)
                        Spacer(Modifier.width(8.dp))
                        Text(g.home, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${g.homeScore} : ${g.awayScore}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(g.away, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        TeamBadge(awayLogo, "客", DefaultAwayColor, size = 34.dp, corner = 10.dp,
                            fallbackBg = DefaultAwayColor)
                    }
                }
            }
        }
        if (lineup == null) {
            item(key = "loading") {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text("正在获取上场球员名单…", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else if (!lineup.isReady) {
            item(key = "tip") {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.WarningAmber, null, Modifier.size(28.dp), tint = WarnColor)
                        Spacer(Modifier.height(8.dp))
                        Text(lineup.tip.ifBlank { "球员名单未上传" }, fontSize = 13.sp,
                            color = WarnColor, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { vm.reloadLineup() }) { Text("刷新名单") }
                    }
                }
            }
        } else {
            item(key = "note") {
                Text("官网赛前上场名单 · 主客 ${lineup.home.players.size} / ${lineup.away.players.size} 人 · 点头像看大图与资料",
                    fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp))
            }
            item(key = "home") {
                LineupTeamCard(g.home, homeLogo, lineup.home.players, DefaultHomeColor, gridColumns) { p ->
                    vm.openLineupPlayer(p, g.home, true)
                }
            }
            item(key = "away") {
                LineupTeamCard(g.away, awayLogo, lineup.away.players, DefaultAwayColor, gridColumns) { p ->
                    vm.openLineupPlayer(p, g.away, false)
                }
            }
            val unplay = lineup.home.unplayPlayers + lineup.away.unplayPlayers
            if (unplay.isNotEmpty()) {
                item(key = "unplay") {
                    AppCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Row(Modifier.fillMaxWidth().clickable { showUnplay = !showUnplay },
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("未进入上场名单（${unplay.size}）", fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text(if (showUnplay) "收起" else "展开", fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                            if (showUnplay) {
                                Spacer(Modifier.height(8.dp))
                                unplay.chunked(if (landscape) 4 else 2).forEach { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { p ->
                                            Column(Modifier.weight(1f)) {
                                                Text(if (p.number.isNotBlank()) "${p.number} ${p.displayName}" else p.displayName,
                                                    fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                if (p.illness.isNotBlank()) Text(p.illness, fontSize = 10.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LineupTeamCard(
    title: String, logo: String, players: List<LineupPlayer>, accent: Color,
    columns: Int = 3,
    onPlayerClick: (LineupPlayer) -> Unit,
) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(accent))
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TeamBadge(logo, if (accent == DefaultHomeColor) "主" else "客", accent,
                    size = 20.dp, corner = 7.dp, fallbackBg = accent)
                Spacer(Modifier.width(8.dp))
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("${players.size} 人", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (players.isEmpty()) {
                Text("该队名单未上传", fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 14.dp, bottom = 14.dp))
            } else {
                players.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                        row.forEach { p ->
                            LineupPlayerCell(p, accent, Modifier.weight(1f), onClick = { onPlayerClick(p) })
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun LineupPlayerCell(
    p: LineupPlayer, accent: Color, modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (p.img.isNotBlank()) {
            SubcomposeAsyncImage(
                model = p.img, contentDescription = p.displayName,
                modifier = Modifier.size(56.dp).clip(PlayerAvatarShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentScale = ContentScale.Fit,
                loading = { LineupAvatarFallback(p, accent, 56.dp) },
                error = { LineupAvatarFallback(p, accent, 56.dp) },
            )
        } else {
            Box(Modifier.size(56.dp).clip(PlayerAvatarShape).background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center) { LineupAvatarFallbackText(p, accent) }
        }
        Spacer(Modifier.height(4.dp))
        if (p.number.isNotBlank()) {
            Text("${p.number}号", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
        }
        Text(p.displayName, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LineupAvatarFallback(p: LineupPlayer, accent: Color, size: Dp = 56.dp) {
    Box(Modifier.size(size).clip(PlayerAvatarShape).background(accent.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center) { LineupAvatarFallbackText(p, accent) }
}

@Composable
private fun LineupAvatarFallbackText(p: LineupPlayer, accent: Color) {
    Text(p.displayName.takeLast(2), fontSize = 12.sp,
        fontWeight = FontWeight.Bold, color = accent)
}

/** 今日赛程卡单行：色点 + 队名 + 右侧 21sp 等宽比分（未开赛显示 —） */
@Composable
private fun GameTeamLine(name: String, score: Int, status: Int, homeTeam: Boolean, win: Boolean, logoUrl: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val baseColor = if (homeTeam) DefaultHomeColor else DefaultAwayColor
        if (logoUrl.isNotBlank()) {
            TeamBadge(logoUrl, if (homeTeam) "主" else "客", baseColor, size = 28.dp, corner = 9.dp,
                fallbackBg = baseColor)
        } else {
            Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(baseColor.copy(alpha = 0.11f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (homeTeam) "主" else "客", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = baseColor)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(name, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        if (status == 1 || status == 0) {
            Text("—", fontSize = 19.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.outline)
        } else {
            Text(score.toString(), style = TnumStyle.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold,
                color = if (win) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant))
        }
    }
}

/** 比分卡：左主队右客队，中央 44sp 等宽比分，未开赛显示 — : — */
@Composable
private fun ScoreBar(s: MatchState, logos: Map<String, String> = emptyMap()) {
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ScoreTeamSide(s.homeTeam, homeColorOf(s), "主", Modifier.weight(1f), Alignment.Start, resolveTeamLogo(logos, s.homeTeam))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (s.status == 2 || s.status == 4) "${s.homeScore} : ${s.awayScore}" else "— : —",
                        style = ScoreDisplayStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (s.status == 2) {
                        StatusPill("直播中 · ${quarterShortLabel(s.quarter)} ${s.clock}", AppLiveRed)
                    } else if (s.status == 4) {
                        StatusPill("已结束 · 终场", MaterialTheme.colorScheme.outline)
                    } else {
                        StatusPill("未开始", MaterialTheme.colorScheme.primary)
                    }
                }
                ScoreTeamSide(s.awayTeam, awayColorOf(s), "客", Modifier.weight(1f), Alignment.End, resolveTeamLogo(logos, s.awayTeam))
            }
            if (s.venue.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(s.venue, fontSize = 11.sp, color = MaterialTheme.colorScheme.outline, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ScoreTeamSide(name: String, color: Color, tag: String, modifier: Modifier, align: Alignment.Horizontal, logoUrl: String = "") {
    Column(modifier, horizontalAlignment = align) {
        if (logoUrl.isNotBlank()) {
            TeamBadge(logoUrl, tag, color, size = 48.dp, corner = 14.dp)
        } else {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center) {
                Text(tag, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = if (align == Alignment.End) TextAlign.End else TextAlign.Start)
    }
}

/** 筛选栏：主客 + 事件类型 */
@Composable
private fun FilterBar(side: Int?, cat: LogCategory?, vm: MainViewModel) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip("全部", side == null) { vm.setSideFilter(null) }
            FilterChip("主队", side == 1) { vm.setSideFilter(1) }
            FilterChip("客队", side == 2) { vm.setSideFilter(2) }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(null, LogCategory.SCORE, LogCategory.SUBSTITUTION, LogCategory.FOUL, LogCategory.TIMEOUT)
                .forEach { c ->
                    FilterChip(
                        when (c) {
                            null -> "全部"; LogCategory.SCORE -> "得分"
                            LogCategory.SUBSTITUTION -> "换人"; LogCategory.FOUL -> "犯规"
                            LogCategory.TIMEOUT -> "暂停"; else -> "其他"
                        },
                        cat == c
                    ) { vm.setCategoryFilter(c) }
                }
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(label, fontSize = 12.sp) },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface,
            labelColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurface,
        ),
    )
}

/** 日志流：时间倒序；有新事件时自动跳到最新一条 */
@Composable
private fun LogList(vm: MainViewModel, s: MatchState, resetTick: Int) {
    val logs = vm.visibleLogs()
    val listState = rememberLazyListState()
    ScrollToTopOnTick(resetTick, listState)
    // 最新一条的 id 变化时（有新事件/切换筛选），自动滚到顶部 = 最新事件处
    val newestId = logs.firstOrNull()?.id ?: ""
    LaunchedEffect(newestId) {
        if (newestId.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }
    val logos by vm.teamLogos.collectAsState()
    val hLogo = remember(logos, s.homeTeam) { resolveTeamLogo(logos, s.homeTeam) }
    val aLogo = remember(logos, s.awayTeam) { resolveTeamLogo(logos, s.awayTeam) }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val hc = homeColorOf(s)
        val ac = awayColorOf(s)
        items(logs.distinctBy { it.id }, key = { it.id }) { e ->
            LogItem(e, hc, ac, logoUrl = when (e.side) { 1 -> hLogo; 2 -> aLogo; else -> "" })
        }
        if (logs.isEmpty()) {
            item { Text("暂无日志，开赛后自动更新", Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun LogItem(e: LogEntry, home: Color = DefaultHomeColor, away: Color = DefaultAwayColor, logoUrl: String = "") {
    val color = when (e.side) { 1 -> home; 2 -> away; else -> Color.Gray }
    val catLabel = when (e.category) {
        LogCategory.SCORE -> "得分"
        LogCategory.SUBSTITUTION -> "换人"
        LogCategory.FOUL -> "犯规"
        LogCategory.TIMEOUT -> "暂停"
        LogCategory.TIPOFF -> "跳球"
        LogCategory.OTHER -> "其他"
    }
    AppCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            TeamBadge(logoUrl, if (e.side == 1) "主" else "客", color, size = 26.dp, corner = 7.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${quarterShortLabel(e.quarter)} ${e.clock}", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(catLabel, fontSize = 12.sp, color = color, fontWeight = FontWeight.Medium)
                }
                Text(LogParser.displayText(e), fontSize = 13.sp)
                if (e.category == LogCategory.SCORE) {
                    Text("比分 ${e.homeScore}-${e.awayScore}（主-客）", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (e.warning != null) {
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.WarningAmber, null, Modifier.size(13.dp), tint = WarnColor)
                        Spacer(Modifier.width(4.dp))
                        Text(e.warning, fontSize = 11.sp, color = WarnColor)
                    }
                }
            }
        }
    }
}

/** 数据统计页：全场/单节技术统计（严格按表头排序）+ 球队对比 + 分节统计 + 投篮分布 + 背景卡 */
@Composable
private fun StatsScreen(s: MatchState, vm: MainViewModel, resetTick: Int) {
    val listState = rememberLazyListState()
    ScrollToTopOnTick(resetTick, listState)
    val sortKey by vm.statSortKey.collectAsState()
    val sortAsc by vm.statSortAsc.collectAsState()
    val dataSource by vm.dataSource.collectAsState()
    val previews by vm.previews.collectAsState()
    val topScore by vm.topScore.collectAsState()
    val topOther by vm.topOther.collectAsState()
    // 排序结果必须在 Composable 作用域派生：以 sortKey/sortAsc 为 remember key，
    // 保证点击表头后状态一变就立即重算列表（放在 LazyColumn content lambda 里读 StateFlow.value 不会重组）
    // 统计范围：0 = 本场，>0 = 指定节次（单节数据来自贝泰 summary 分节数组）
    var statQuarter by remember(s.scheduleId) { mutableStateOf(0) }
    val availableQuarters = remember(s.quarterTeamStats, s.quarterPlayerStats) {
        (s.quarterTeamStats.map { it.quarter } + s.quarterPlayerStats.map { it.quarter }).distinct().sorted()
    }
    val activeQuarter = if (statQuarter == 0 || statQuarter in availableQuarters) statQuarter else 0
    val quarterPlayers = remember(s.quarterPlayerStats, activeQuarter) {
        if (activeQuarter == 0) emptyList()
        else s.quarterPlayerStats.filter { it.quarter == activeQuarter }.map { it.toPlayerStat() }
    }
    val homeRaw = remember(s.playerStats, activeQuarter, quarterPlayers) {
        if (activeQuarter == 0) s.playerStats.filter { it.side == 1 }
        else quarterPlayers.filter { it.side == 1 }
    }
    val awayRaw = remember(s.playerStats, activeQuarter, quarterPlayers) {
        if (activeQuarter == 0) s.playerStats.filter { it.side == 2 }
        else quarterPlayers.filter { it.side == 2 }
    }
    val homePlayers = remember(sortKey, sortAsc, homeRaw) { vm.sortedStats(homeRaw) }
    val awayPlayers = remember(sortKey, sortAsc, awayRaw) { vm.sortedStats(awayRaw) }
    val teamCompareRows = remember(s.teamCompare, s.quarterTeamStats, activeQuarter) {
        if (activeQuarter == 0) s.teamCompare else quarterTeamCompare(s.quarterTeamStats, activeQuarter)
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "t_scope") {
            SectionTitle("球员与球队统计范围")
        }
        item(key = "scope") {
            AppCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip("本场", activeQuarter == 0) { statQuarter = 0 }
                        availableQuarters.forEach { q ->
                            FilterChip(quarterShortLabel(q), activeQuarter == q) { statQuarter = q }
                        }
                    }
                    if (availableQuarters.isEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (dataSource == SOURCE_BEITAI) "开赛后即可按单节查看球员与球队统计"
                            else "单节明细来自贝泰 summary，切换「贝泰」数据源后可按节查看",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (homePlayers.isNotEmpty() || awayPlayers.isNotEmpty()) {
            item(key = "top2_compare") {
                StatTop2CompareCard(
                    homeRaw, awayRaw, s.homeTeam, s.awayTeam,
                    homeColorOf(s), awayColorOf(s), topScore, topOther, sortKey, vm,
                )
            }
        }
        item(key = "t_home") { SectionTitle("球员数据 · 主队 ${s.homeTeam}") }
        if (homePlayers.isEmpty()) {
            item(key = "home_empty") {
                EmptyHint(if (activeQuarter == 0) "开赛后显示球员数据" else "${quarterShortLabel(activeQuarter)} 暂无球员单节数据")
            }
        } else {
            item(key = "home_table") { PlayerStatTable(homePlayers, homeColorOf(s), sortKey, sortAsc, vm) }
        }
        item(key = "t_away") { SectionTitle("球员数据 · 客队 ${s.awayTeam}") }
        if (awayPlayers.isEmpty()) {
            item(key = "away_empty") {
                EmptyHint(if (activeQuarter == 0) "开赛后显示球员数据" else "${quarterShortLabel(activeQuarter)} 暂无球员单节数据")
            }
        } else {
            item(key = "away_table") { PlayerStatTable(awayPlayers, awayColorOf(s), sortKey, sortAsc, vm) }
        }
        item(key = "t_compare") {
            SectionTitle(if (activeQuarter == 0) "球队数据对比（左主 / 右客）" else "球队数据对比（${quarterShortLabel(activeQuarter)} · 左主 / 右客）")
        }
        if (teamCompareRows.isEmpty()) item(key = "compare_empty") { EmptyHint("${quarterShortLabel(activeQuarter)} 暂无球队分节统计") }
        else item(key = "compare") { TeamCompareCard(teamCompareRows) }
        if (dataSource == SOURCE_BEITAI && s.quarterTeamStats.isNotEmpty()) {
            item(key = "t_quarter") { SectionTitle("分节统计（贝泰）") }
            item(key = "quarter") { QuarterStatsCard(s) }
        }
        if (dataSource == SOURCE_BEITAI && s.shotPoints.isNotEmpty()) {
            item(key = "t_shot") { SectionTitle("投篮分布（贝泰坐标）") }
            item(key = "shot") { ShotChartCard(s) }
        }
        if (previews.containsKey(s.scheduleId)) {
            item(key = "pv_entry") {
                Card(Modifier.fillMaxWidth().clickable { vm.openPreviewById(s.scheduleId) }) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("赛前前瞻 · 完整版面", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(2.dp))
                            Text("场均对比 · 核心球员 · 上一场表现 · 近期缺阵 · 里程碑",
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.Outlined.ChevronRight, null,
                            Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        item(key = "t_bg") { SectionTitle("赛前背景") }
        item(key = "bg") { BackgroundCardView(s.background) }
    }
}

/** 场上五人页：场上五人 + 换上换下 + 场上五人本场累计技术统计（行序与场上卡一致） */
@Composable
private fun OnCourtScreen(s: MatchState, vm: MainViewModel, resetTick: Int) {
    val listState = rememberLazyListState()
    ScrollToTopOnTick(resetTick, listState)
    val dataSource by vm.dataSource.collectAsState()
    val teamLogos by vm.teamLogos.collectAsState()
    val sortKey by vm.statSortKey.collectAsState()
    val sortAsc by vm.statSortAsc.collectAsState()
    // 换上换下：贝泰模式直播中用 OnCourt 连续快照差分（与场上五人真值一致）；
    // 已结束场次没有快照序列，或官网模式，仍从官网 events 日志过滤。
    // 篮球是倒计时——时钟数字越小越晚发生（越"刚换"），故「节次降序 + 时钟升序」排
    val fromOnCourt = dataSource == SOURCE_BEITAI && s.courtSubstitutions.isNotEmpty()
    val substitutions = remember(s.logs, s.courtSubstitutions, fromOnCourt) {
        if (fromOnCourt) s.courtSubstitutions.asReversed()
        else s.logs.filter { it.category == LogCategory.SUBSTITUTION }
            .sortedWith(compareByDescending<LogEntry> { it.quarter }.thenBy { it.clock })
    }
    val homeOnCourt = remember(s.playerStats, s.onCourtHome) {
        onCourtPlayerStats(s.playerStats.filter { it.side == 1 }, s.onCourtHome)
    }
    val awayOnCourt = remember(s.playerStats, s.onCourtAway) {
        onCourtPlayerStats(s.playerStats.filter { it.side == 2 }, s.onCourtAway)
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "t_court") {
            SectionTitle(if (dataSource == SOURCE_BEITAI) "场上五人（贝泰实时）" else "场上五人（官网推导）")
        }
        item(key = "court") { OnCourtCard(s, teamLogos) }
        if (substitutions.isNotEmpty()) {
            item(key = "t_subs") { SectionTitle("换上换下", note = "最新在上 · 共 ${substitutions.size} 次") }
            item(key = "subs") { SubstitutionCard(substitutions, s, fromOnCourt, teamLogos) }
        }
        item(key = "t_home_court") { SectionTitle("场上五人数据 · 主队 ${s.homeTeam}") }
        if (homeOnCourt.isEmpty()) item(key = "hc_empty") { EmptyHint("开赛后显示场上球员数据") }
        else item(key = "hc_table") { PlayerStatTable(homeOnCourt, homeColorOf(s), sortKey, sortAsc, vm, sortable = false) }
        item(key = "t_away_court") { SectionTitle("场上五人数据 · 客队 ${s.awayTeam}") }
        if (awayOnCourt.isEmpty()) item(key = "ac_empty") { EmptyHint("开赛后显示场上球员数据") }
        else item(key = "ac_table") { PlayerStatTable(awayOnCourt, awayColorOf(s), sortKey, sortAsc, vm, sortable = false) }
        item(key = "hint") {
            Text("球员行序与上方「场上五人」一致 · 全场技术统计请切到「数据统计」",
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

/** 按场上名单顺序取这 5 人的本场累计技术统计（playerId 优先，姓名兜底） */
private fun onCourtPlayerStats(players: List<PlayerStat>, court: List<CourtPlayer>): List<PlayerStat> =
    court.mapNotNull { cp ->
        players.firstOrNull { p ->
            (cp.playerId != null && p.playerId == cp.playerId) || p.name == cp.name
        }
    }

@Composable
private fun SectionTitle(text: String, note: String? = null, barColor: Color = MaterialTheme.colorScheme.primary) {
    SectionHeader(text, note, barColor)
}

/** 场上五人卡：主客分组，存疑球员加标记 */
@Composable
private fun OnCourtCard(s: MatchState, logos: Map<String, String> = emptyMap()) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            OnCourtRow(s.homeTeam, s.onCourtHome, homeColorOf(s), "主", resolveTeamLogo(logos, s.homeTeam))
            Spacer(Modifier.height(10.dp))
            OnCourtRow(s.awayTeam, s.onCourtAway, awayColorOf(s), "客", resolveTeamLogo(logos, s.awayTeam))
        }
    }
}

@Composable
private fun OnCourtRow(label: String, players: List<CourtPlayer>, color: Color, tag: String, logoUrl: String = "") {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TeamBadge(logoUrl, tag, color, size = 20.dp, corner = 5.dp)
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = color)
        }
        Spacer(Modifier.height(6.dp))
        if (players.isEmpty()) {
            Text("暂无首发数据（比赛未开始或接口未更新）", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                players.forEach { p ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)) {
                        Box(
                            Modifier.size(38.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(p.number.ifBlank { "—" }, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (p.uncertain) WarnColor else MaterialTheme.colorScheme.onSurface)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(p.name, fontSize = 10.sp, maxLines = 1,
                            color = if (p.uncertain) WarnColor else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

/** 换人事件本身不带号码，按「主客 side + 姓名」从技术统计球员名单里查号码 */
private fun subNumber(name: String?, side: Int, s: MatchState): String {
    if (name.isNullOrBlank()) return ""
    return s.playerStats.firstOrNull {
        it.side == side && it.name.trim() == name.trim()
    }?.number ?: ""
}

/** 换上/换下球员格：号码（淡）+ 姓名；号码右对齐紧贴名字，各行名字左边缘对齐 */
@Composable
private fun SubPlayerCell(name: String?, number: String, tint: Color) {
    Row(Modifier.width(78.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(number, fontSize = 12.sp, color = tint.copy(alpha = 0.75f),
            textAlign = TextAlign.End, modifier = Modifier.width(18.dp))
        Text(name ?: "?", fontSize = 12.sp, color = tint, fontWeight = FontWeight.Medium,
            maxLines = 1)
    }
}

/** 换上换下卡：最新在上，标注主客与节次时间；直播贝泰模式按场上五人差分 */
@Composable
private fun SubstitutionCard(subs: List<LogEntry>, s: MatchState, fromOnCourt: Boolean = false, logos: Map<String, String> = emptyMap()) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()) {
                Text("换上换下", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("共 ${subs.size} 次${if (fromOnCourt) " · 场上五人差分" else ""}", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            subs.take(8).forEach { e ->
                val sideColor = if (e.side == 1) homeColorOf(s) else awayColorOf(s)
                val sideTag = if (e.side == 1) "主" else "客"
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    TeamBadge(
                        resolveTeamLogo(logos, if (e.side == 1) s.homeTeam else s.awayTeam),
                        sideTag, sideColor, size = 20.dp, corner = 5.dp,
                    )
                    Text("${quarterShortLabel(e.quarter)} ${e.clock}", fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(58.dp))
                    Spacer(Modifier.width(6.dp))
                    SubPlayerCell(e.substitutionOut, subNumber(e.substitutionOut, e.side, s), WarnColor)
                    Text("↓", fontSize = 12.sp, color = WarnColor)
                    Text("↑", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    SubPlayerCell(e.substitutionIn, subNumber(e.substitutionIn, e.side, s),
                        MaterialTheme.colorScheme.primary)
                }
            }
            if (subs.size > 8) Text("… 另有 ${subs.size - 8} 次（更早）", fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** 单项 Top 统计口径：与球员数据表列一一对应，投篮/三分/罚球按命中数排 */
private data class StatTopMetric(
    val label: String,
    val sortKey: String,
    val num: (PlayerStat) -> Int,
    val text: (PlayerStat) -> String,
)

private val StatTopMetrics = listOf(
    StatTopMetric("得分", "points", { it.points }, { it.points.toString() }),
    StatTopMetric("篮板", "rebounds", { it.rebounds }, { it.rebounds.toString() }),
    StatTopMetric("助攻", "assists", { it.assists }, { it.assists.toString() }),
    StatTopMetric("抢断", "steals", { it.steals }, { it.steals.toString() }),
    StatTopMetric("盖帽", "blocks", { it.blocks }, { it.blocks.toString() }),
    StatTopMetric("失误", "turnovers", { it.turnovers }, { it.turnovers.toString() }),
    StatTopMetric("投篮", "fg", { it.fgMade }, { if (it.fgAttempt > 0) "${it.fgMade}/${it.fgAttempt}" else "—" }),
    StatTopMetric("三分", "tp", { it.tpMade }, { if (it.tpAttempt > 0) "${it.tpMade}/${it.tpAttempt}" else "—" }),
    StatTopMetric("罚球", "ft", { it.ftMade }, { if (it.ftAttempt > 0) "${it.ftMade}/${it.ftAttempt}" else "—" }),
    StatTopMetric("正负", "plusMinus", { it.plusMinus },
        { if (it.plusMinus > 0) "+${it.plusMinus}" else it.plusMinus.toString() }),
)

/**
 * 单项 Top 主客分列卡（无小卡片）：左列主队、右列客队，姓名统一居左、数值右对齐；
 * 得分默认 Top3、其他单项默认 Top1，条数可在设置中调整；点任一行按该项降序排表。
 */
@Composable
private fun StatTop2CompareCard(
    homePlayers: List<PlayerStat>, awayPlayers: List<PlayerStat>,
    homeTeam: String, awayTeam: String, homeColor: Color, awayColor: Color,
    topScore: Int, topOther: Int, sortKey: String, vm: MainViewModel,
) {
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    AppCard(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().height(3.dp)) {
                Box(Modifier.weight(1f).height(3.dp).background(homeColor))
                Box(Modifier.weight(1f).height(3.dp).background(awayColor))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(homeColor))
                    Spacer(Modifier.width(6.dp))
                    Text("主队 $homeTeam", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        color = homeColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("单项", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = muted,
                    textAlign = TextAlign.Center, modifier = Modifier.width(56.dp))
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(awayColor))
                    Spacer(Modifier.width(6.dp))
                    Text("客队 $awayTeam", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        color = awayColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = lineColor)
            StatTopMetrics.forEach { m ->
                val n = if (m.sortKey == "points") topScore else topOther
                val homeTop = homePlayers.sortedWith(compareByDescending<PlayerStat>(m.num).thenBy { it.name }).take(n)
                val awayTop = awayPlayers.sortedWith(compareByDescending<PlayerStat>(m.num).thenBy { it.name }).take(n)
                if ((homeTop + awayTop).any { m.num(it) != 0 }) {
                    val active = sortKey == m.sortKey
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .clickable { vm.sortByStatDesc(m.sortKey) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            homeTop.forEachIndexed { idx, p ->
                                StatTopPersonLine(p.number, p.name, m.text(p), homeColor, idx == 0)
                            }
                        }
                        Text(
                            m.label,
                            fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(56.dp).border(1.dp, lineColor).padding(vertical = 4.dp),
                        )
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            awayTop.forEachIndexed { idx, p ->
                                StatTopPersonLine(p.number, p.name, m.text(p), awayColor, idx == 0)
                            }
                        }
                    }
                    HorizontalDivider(color = lineColor)
                }
            }
        }
    }
}

/** Top 榜单行：球衣号 + 姓名居左，数值右对齐；Top1 用队色，其余灰阶弱化 */
@Composable
private fun StatTopPersonLine(number: String, name: String, value: String, accent: Color, isFirst: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(number.ifBlank { "—" }, style = TnumStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold,
            color = if (isFirst) accent else muted), modifier = Modifier.width(24.dp))
        Spacer(Modifier.width(2.dp))
        Text(name, fontSize = 11.5.sp,
            fontWeight = if (isFirst) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isFirst) MaterialTheme.colorScheme.onSurface else muted,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(4.dp))
        Text(value, style = TnumStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
            color = if (isFirst) accent else muted))
    }
}

/** 球员数据表：号码+姓名固定列，其余数据可横向滚动；表头吸顶在表格顶部 */
@Composable
private fun PlayerStatTable(
    players: List<PlayerStat>, teamColor: Color,
    sortKey: String, sortAsc: Boolean, vm: MainViewModel,
    sortable: Boolean = true,
) {
    val cellW = 52.dp
    val nameW = 84.dp
    val numW = 34.dp

    AppCard(Modifier.fillMaxWidth()) {
        Column {
            // 球队色顶部细条
            Box(Modifier.fillMaxWidth().height(3.dp).background(teamColor))
            Row {
                // 固定区：号码 + 姓名（不随数据列横滑）
                Column {
                    Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                        TableHeadCell("号", "number", numW, sortKey, sortAsc, sortable) { vm.sortByStat("number") }
                        TableHeadCell("球员", "name", nameW, sortKey, sortAsc, sortable) { vm.sortByStat("name") }
                    }
                    players.forEach { p -> PlayerFixedCells(p, numW, nameW) }
                }
                // 滚动区：数据列（表头与数据行共享同一横向滚动状态，列始终对齐）
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                        TableHeadCell("得分", "points", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("points") }
                        TableHeadCell("篮板", "rebounds", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("rebounds") }
                        TableHeadCell("助攻", "assists", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("assists") }
                        TableHeadCell("抢断", "steals", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("steals") }
                        TableHeadCell("盖帽", "blocks", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("blocks") }
                        TableHeadCell("失误", "turnovers", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("turnovers") }
                        TableHeadCell("投篮", "fg", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("fg") }
                        TableHeadCell("三分", "tp", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("tp") }
                        TableHeadCell("罚球", "ft", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("ft") }
                        TableHeadCell("正负", "plusMinus", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("plusMinus") }
                        TableHeadCell("时间", "minutes", cellW, sortKey, sortAsc, sortable) { vm.sortByStat("minutes") }
                    }
                    players.forEach { p -> PlayerDataCells(p, cellW) }
                }
            }
        }
    }
}

/** 固定区单元格：号码 + 姓名 */
@Composable
private fun PlayerFixedCells(p: PlayerStat, numW: androidx.compose.ui.unit.Dp, nameW: androidx.compose.ui.unit.Dp) {
    Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(p.number.ifBlank { "—" }, fontSize = 12.sp, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(numW))
        Text(p.name, fontSize = 12.sp, maxLines = 1, modifier = Modifier.width(nameW))
    }
}

/** 滚动区数据单元格：11 列 */
@Composable
private fun PlayerDataCells(p: PlayerStat, w: androidx.compose.ui.unit.Dp) {
    fun shoot(made: Int, att: Int) = if (att > 0) "$made/$att" else "—"
    Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        TableDataCell(p.points.toString(), w)
        TableDataCell(p.rebounds.toString(), w)
        TableDataCell(p.assists.toString(), w)
        TableDataCell(p.steals.toString(), w)
        TableDataCell(p.blocks.toString(), w)
        TableDataCell(p.turnovers.toString(), w)
        TableDataCell(shoot(p.fgMade, p.fgAttempt), w)
        TableDataCell(shoot(p.tpMade, p.tpAttempt), w)
        TableDataCell(shoot(p.ftMade, p.ftAttempt), w)
        TableDataCell(if (p.plusMinus > 0) "+${p.plusMinus}" else p.plusMinus.toString(), w)
        TableDataCell(p.minutes.ifBlank { "—" }, w)
    }
}

@Composable
private fun TableHeadCell(
    text: String, key: String, w: androidx.compose.ui.unit.Dp,
    sortKey: String, sortAsc: Boolean, sortable: Boolean = true, onClick: () -> Unit,
) {
    val active = sortable && key == sortKey
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val modifier = Modifier
        .width(w)
        .height(30.dp)
        .clip(RoundedCornerShape(4.dp))
        .let { if (sortable) it.clickable(onClick = onClick) else it }
    Box(modifier, contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = tint)
            if (active) {
                Spacer(Modifier.width(1.dp))
                Text(if (sortAsc) "▲" else "▼", fontSize = 8.sp, color = tint)
            }
        }
    }
}

@Composable
private fun TableDataCell(text: String, w: androidx.compose.ui.unit.Dp) {
    // 单层 Text 居中：省掉 Box 容器，20 行 × 11 列 = 少 220 个 composable 节点
    Text(text, style = TnumStyle.copy(fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface),
        textAlign = TextAlign.Center, modifier = Modifier.width(w))
}

@Composable
private fun TeamCompareCard(rows: List<TeamCompare>) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            rows.forEachIndexed { idx, r ->
                if (idx > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                val hv = r.home.replace("%", "").trim().toFloatOrNull()
                val av = r.away.replace("%", "").trim().toFloatOrNull()
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(r.home, style = TnumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            color = if (hv != null && av != null && hv > av) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface))
                        Text(r.label, fontSize = 12.sp, color = muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                        Text(r.away, style = TnumStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            color = if (hv != null && av != null && av > hv) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface))
                    }
                    if (hv != null && av != null && hv + av > 0f) {
                        Spacer(Modifier.height(5.dp))
                        Row(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Box(Modifier.weight(hv.coerceAtLeast(0.5f)).fillMaxSize().background(DefaultHomeColor))
                            Box(Modifier.weight(av.coerceAtLeast(0.5f)).fillMaxSize().background(DefaultAwayColor))
                        }
                    }
                }
            }
        }
    }
}

private fun quarterShortLabel(q: Int): String = if (q <= 4) "Q$q" else "OT${q - 4}"

/** 指定节次的球队 14 项对比（与贝泰本场 liveTeamStats 指标行保持一致） */
private fun quarterTeamCompare(list: List<QuarterTeamStat>, q: Int): List<TeamCompare> {
    val h = list.firstOrNull { it.quarter == q && it.side == 1 } ?: return emptyList()
    val a = list.firstOrNull { it.quarter == q && it.side == 2 } ?: return emptyList()
    fun pct(m: Int, at: Int) = if (at > 0) "${m * 100 / at}%" else "—"
    fun row(label: String, hv: Int, av: Int) = TeamCompare(label, hv.toString(), av.toString())
    return listOf(
        TeamCompare("得分", h.points.toString(), a.points.toString()),
        TeamCompare("投篮命中率", pct(h.fgMade, h.fgAttempt), pct(a.fgMade, a.fgAttempt)),
        TeamCompare("三分命中率", pct(h.tpMade, h.tpAttempt), pct(a.tpMade, a.tpAttempt)),
        TeamCompare("罚球命中率", pct(h.ftMade, h.ftAttempt), pct(a.ftMade, a.ftAttempt)),
        row("篮板", h.rebounds, a.rebounds),
        row("助攻", h.assists, a.assists),
        row("失误", h.turnovers, a.turnovers),
        row("抢断", h.steals, a.steals),
        row("盖帽", h.blocks, a.blocks),
        row("犯规", h.fouls, a.fouls),
        row("快攻得分", h.fastBreakPoints, a.fastBreakPoints),
        row("二次进攻", h.secondChancePoints, a.secondChancePoints),
        row("失误得分", h.pointsOffTurnovers, a.pointsOffTurnovers),
        row("最大领先", h.biggestLead, a.biggestLead),
    )
}

/** 分节统计卡：球队每节指标对比 + 球员单节得分 TOP3（贝泰 summary 分节数组） */
@Composable
private fun QuarterStatsCard(s: MatchState) {
    val teamMetrics = listOf(
        "得分" to { q: QuarterTeamStat -> q.points },
        "篮板" to { q: QuarterTeamStat -> q.rebounds },
        "助攻" to { q: QuarterTeamStat -> q.assists },
        "三分" to { q: QuarterTeamStat -> q.tpMade },
        "投篮命中" to { q: QuarterTeamStat -> q.fgMade },
    )
    var metricIdx by remember { mutableStateOf(0) }
    var selectedQ by remember { mutableStateOf(0) } // 0=自动取首节
    val quarters = remember(s.quarterTeamStats) {
        s.quarterTeamStats.map { it.quarter }.distinct().sorted()
    }
    val pick = teamMetrics[metricIdx].second
    val homeByQ = remember(s.quarterTeamStats, metricIdx) {
        s.quarterTeamStats.filter { it.side == 1 }.associate { it.quarter to pick(it) }
    }
    val awayByQ = remember(s.quarterTeamStats, metricIdx) {
        s.quarterTeamStats.filter { it.side == 2 }.associate { it.quarter to pick(it) }
    }
    val diffByQ = remember(homeByQ, awayByQ) {
        quarters.associate { q -> q to (homeByQ[q] ?: 0) - (awayByQ[q] ?: 0) }
    }
    val playerQ = if (selectedQ == 0) (quarters.firstOrNull() ?: 1) else selectedQ
    val playerTop = remember(s.quarterPlayerStats, playerQ) {
        fun top(side: Int) = s.quarterPlayerStats
            .filter { it.quarter == playerQ && it.side == side }
            .sortedByDescending { it.points }.take(3)
            .joinToString(" · ") { "${it.name} ${it.points}" }
        top(1) to top(2)
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                teamMetrics.forEachIndexed { i, (label, _) ->
                    FilterChip(label, metricIdx == i) { metricIdx = i }
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("节次", fontSize = 11.sp, color = muted, modifier = Modifier.width(44.dp))
                    quarters.forEach { q ->
                        Text(quarterShortLabel(q), fontSize = 11.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.width(52.dp), textAlign = TextAlign.Center)
                    }
                    Text("合计", fontSize = 11.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.width(52.dp), textAlign = TextAlign.Center)
                }
                QuarterStatLine("主队", homeColorOf(s), homeByQ, quarters)
                QuarterStatLine("客队", awayColorOf(s), awayByQ, quarters)
                QuarterStatLine("分差", muted, diffByQ, quarters, diff = true)
            }
            if (s.quarterPlayerStats.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(6.dp))
                Text("球员单节得分 TOP3", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = muted)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quarters.forEach { q ->
                        FilterChip(quarterShortLabel(q), playerQ == q) { selectedQ = q }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("主 ${s.homeTeam}：${playerTop.first.ifBlank { "—" }}",
                    fontSize = 11.sp, color = homeColorOf(s), maxLines = 2)
                Text("客 ${s.awayTeam}：${playerTop.second.ifBlank { "—" }}",
                    fontSize = 11.sp, color = awayColorOf(s), maxLines = 2)
            }
        }
    }
}

@Composable
private fun QuarterStatLine(
    label: String, color: Color, byQ: Map<Int, Int>, quarters: List<Int>, diff: Boolean = false
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = color,
            modifier = Modifier.width(44.dp))
        quarters.forEach { q ->
            val v = byQ[q] ?: 0
            Text(if (diff && v > 0) "+$v" else v.toString(), fontSize = 12.sp,
                modifier = Modifier.width(52.dp), textAlign = TextAlign.Center)
        }
        val total = quarters.sumOf { byQ[it] ?: 0 }
        Text(if (diff && total > 0) "+$total" else total.toString(), fontSize = 12.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp), textAlign = TextAlign.Center)
    }
}

/** 投篮分布卡：贝泰 playbyplay ShotCoordX/Y，原点=篮筐，实心=命中，空心=不中 */
@Composable
private fun ShotChartCard(s: MatchState) {
    var sideFilter by remember { mutableStateOf(0) }
    var qFilter by remember { mutableStateOf(0) }
    val points = remember(s.shotPoints, sideFilter, qFilter) {
        s.shotPoints.filter {
            (sideFilter == 0 || it.side == sideFilter) && (qFilter == 0 || it.quarter == qFilter)
        }
    }
    val fg = points.size
    val made = points.count { it.made }
    val tp = points.filter { it.pointsType == 3 }
    val tpMade = tp.count { it.made }
    val pct = if (fg > 0) "${made * 100 / fg}%" else "—"
    val tpPct = if (tp.isNotEmpty()) "${tpMade * 100 / tp.size}%" else "—"
    val homeC = homeColorOf(s)
    val awayC = awayColorOf(s)
    val courtLine = MaterialTheme.colorScheme.outlineVariant
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip("全部", sideFilter == 0) { sideFilter = 0 }
                FilterChip("主队", sideFilter == 1) { sideFilter = 1 }
                FilterChip("客队", sideFilter == 2) { sideFilter = 2 }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val shotQuarters = remember(s.shotPoints) {
                    s.shotPoints.map { it.quarter }.filter { it > 0 }.distinct().sorted()
                }
                (listOf(0) + shotQuarters).forEach { q ->
                    FilterChip(if (q == 0) "全部节" else quarterShortLabel(q), qFilter == q) { qFilter = q }
                }
            }
            Spacer(Modifier.height(8.dp))
            Canvas(Modifier.fillMaxWidth().height(300.dp)) {
                val pad = 10.dp.toPx()
                // 坐标范围 X[-25,25] / Y[-3,40]，等比缩放保证超远三分也不出框
                val scale = minOf((size.width - 2 * pad) / 50f, (size.height - 2 * pad) / 43f)
                val cx = size.width / 2f
                val cy = pad + 3f * scale
                fun px(x: Double) = cx + x.toFloat() * scale
                fun py(y: Double) = cy + y.toFloat() * scale
                // 半场边界与底线
                drawRect(
                    color = courtLine,
                    topLeft = Offset(px(-25.0), py(-3.0)),
                    size = androidx.compose.ui.geometry.Size(50f * scale, 43f * scale),
                    style = Stroke(1.dp.toPx()),
                )
                drawLine(color = courtLine, start = Offset(px(-25.0), py(-1.6)),
                    end = Offset(px(25.0), py(-1.6)), strokeWidth = 1.dp.toPx())
                // 三分弧（半径约 22.5 米制单位）
                val r3 = 22.5f * scale
                drawArc(color = courtLine, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                    topLeft = Offset(cx - r3, cy - r3),
                    size = androidx.compose.ui.geometry.Size(2 * r3, 2 * r3),
                    style = Stroke(1.2.dp.toPx()))
                drawLine(color = courtLine, start = Offset(cx - r3, cy),
                    end = Offset(cx - r3, py(-1.6)), strokeWidth = 1.2.dp.toPx())
                drawLine(color = courtLine, start = Offset(cx + r3, cy),
                    end = Offset(cx + r3, py(-1.6)), strokeWidth = 1.2.dp.toPx())
                // 限制区、罚球圈、篮筐
                drawRect(color = courtLine, topLeft = Offset(px(-2.45), cy),
                    size = androidx.compose.ui.geometry.Size(4.9f * scale, 5.8f * scale),
                    style = Stroke(1.dp.toPx()))
                drawCircle(color = courtLine, center = Offset(cx, py(5.8)),
                    radius = 1.8f * scale, style = Stroke(1.dp.toPx()))
                drawCircle(color = courtLine, center = Offset(cx, cy),
                    radius = 0.45f * scale, style = Stroke(1.6.dp.toPx()))
                val r = 4.2.dp.toPx()
                points.forEach { p ->
                    val c = if (p.side == 1) homeC else awayC
                    val o = Offset(px(p.x), py(p.y))
                    if (p.made) {
                        drawCircle(color = c, center = o, radius = r)
                        drawCircle(color = Color.White, center = o, radius = r,
                            style = Stroke(1.dp.toPx()))
                    } else {
                        drawCircle(color = c, center = o, radius = r,
                            style = Stroke(1.6.dp.toPx()))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("● 命中  ○ 不中", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("■ 主 ${s.homeTeam}", fontSize = 11.sp, color = homeC)
                    Text("■ 客 ${s.awayTeam}", fontSize = 11.sp, color = awayC)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("投篮 $made/$fg（$pct） · 三分 $tpMade/${tp.size}（$tpPct）",
                fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun BackgroundCardView(b: BackgroundCard) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            InfoRow("比赛日期", b.matchDate)
            InfoRow("场馆", b.venue)
            InfoRow("轮次 / 阶段", listOf(b.roundCn, b.phase).filter { it.isNotBlank() }.joinToString(" · "))
            InfoRow("主队教练", listOf(b.homeCoach, b.homeCoachEn).filter { it.isNotBlank() }.joinToString(" "))
            InfoRow("客队教练", listOf(b.awayCoach, b.awayCoachEn).filter { it.isNotBlank() }.joinToString(" "))
            InfoRow("排名", listOf("主 ${b.homeRank}", "客 ${b.awayRank}")
                .filter { it.isNotBlank() }.joinToString(" / "))
            InfoRow("主队战绩", b.homeRecord)
            InfoRow("客队战绩", b.awayRecord)
            InfoRow("历史交锋", b.h2h)
            if (b.homeRecent.isNotEmpty() || b.awayRecent.isNotEmpty()) {
                Text("近 5 场", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TwoColumnLines("主队", b.homeRecent, "客队", b.awayRecent)
            }
            if (b.homeNext.isNotEmpty() || b.awayNext.isNotEmpty()) {
                Text("未来 5 场", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TwoColumnLines("主队", b.homeNext, "客队", b.awayNext)
            }
        }
    }
}

@Composable
private fun TwoColumnLines(hTitle: String, hLines: List<String>, aTitle: String, aLines: List<String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(hTitle, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            hLines.forEach { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        }
        Column(Modifier.weight(1f)) {
            Text(aTitle, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            aLines.forEach { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.ifBlank { "—" }, fontSize = 12.sp, textAlign = TextAlign.End,
            modifier = Modifier.weight(1f).padding(start = 12.dp))
    }
}

/* ==================== 历史比赛查询 ==================== */

@Composable
private fun HistoryScreen(vm: MainViewModel, resetTick: Int) {
    val listState = rememberLazyListState()
    ScrollToTopOnTick(resetTick, listState)
    val games by vm.historyGames.collectAsState()
    val label by vm.historyLabel.collectAsState()
    val loading by vm.loading.collectAsState()
    var dateText by remember { mutableStateOf(
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(System.currentTimeMillis() - 86400000))
    ) }
    var round by remember { mutableIntStateOf(13) }
    var mode by remember { mutableIntStateOf(0) } // 0=按日期 1=按轮次

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("历史比赛查询", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("支持全部赛季 · 进行中的比赛自动实时更新", fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip("按日期", mode == 0) { mode = 0 }
            FilterChip("按轮次", mode == 1) { mode = 1 }
        }
        Spacer(Modifier.height(10.dp))
        if (mode == 0) {
            OutlinedTextField(
                value = dateText,
                onValueChange = { dateText = it },
                label = { Text("日期 yyyy-MM-dd") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { vm.loadHistoryByDate(dateText) }, modifier = Modifier.fillMaxWidth()) {
                Text("查询该日比赛")
            }
            Spacer(Modifier.height(8.dp))
            Text("快捷：", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                listOf("昨天", "前天", "一周前").forEachIndexed { idx, t ->
                    val days = listOf(1L, 2L, 7L)[idx]
                    val d = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                        .format(Date(System.currentTimeMillis() - days * 86400000))
                    OutlinedButton(onClick = { dateText = d; vm.loadHistoryByDate(d) },
                        modifier = Modifier.padding(end = 6.dp)) { Text(t) }
                }
            }
        } else {
            Text("轮次：第 $round 轮（贝泰当前赛季）", fontSize = 14.sp)
            Slider(
                value = round.toFloat(),
                onValueChange = { round = it.toInt() },
                valueRange = 1f..34f,
                steps = 32,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { vm.loadHistoryByRound(round) }, modifier = Modifier.fillMaxWidth()) {
                Text("查询第 $round 轮")
            }
        }
        Spacer(Modifier.height(12.dp))
        if (label.isNotBlank()) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
        }
        if (loading && games.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (games.isEmpty()) {
            Text("选择条件后查询，结果显示在这里", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp))
        } else {
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize().padding(top = 8.dp)) {
                items(games) { g ->
                    AppCard(Modifier.fillMaxWidth(), onClick = { vm.openGame(g) }) {
                        Row(Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("${g.home}  vs  ${g.away}", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                Text("第${g.round}轮 · ${g.time}", fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (g.status == 4 || g.status == 2) {
                                    Text(
                                        "${g.homeScore}:${g.awayScore}  ",
                                        style = TnumStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface),
                                    )
                                }
                                Text(
                                    when (g.status) { 4 -> "回看"; 2 -> "直播"; else -> "未开赛" },
                                    fontSize = 12.sp, fontWeight = FontWeight.Medium,
                                    color = when (g.status) { 2 -> AppLiveRed; 4 -> MaterialTheme.colorScheme.outline; else -> MaterialTheme.colorScheme.primary },
                                )
                                Icon(
                                    Icons.Outlined.ChevronRight, null, Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.outline,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ==================== 球队 / 球员查询 ==================== */

@Composable
private fun TeamsScreen(vm: MainViewModel, resetTick: Int) {
    val teams by vm.teams.collectAsState()
    val standings by vm.standings.collectAsState()
    val standingsSeason by vm.standingsSeason.collectAsState()
    val seasons by vm.seasons.collectAsState()
    val selectedTeam by vm.selectedTeam.collectAsState()
    val selectedSeason by vm.selectedSeason.collectAsState()
    val roster by vm.roster.collectAsState()
    val coach by vm.coach.collectAsState()
    val loading by vm.loading.collectAsState()
    val scrollRestore by vm.rosterScrollRestore.collectAsState()

    when {
        selectedTeam == null -> {
            // 球队列表：按官网当前赛季排名显示；排名失败时回退到原球队列表
            val rows = standings.ifEmpty {
                teams.map { TeamStanding(teamId = it.teamId, name = it.name, logo = it.logo) }
            }
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Text(
                    text = if (standings.isNotEmpty()) "球队排名 · $standingsSeason 赛季"
                    else "球队球员查询 · 选择球队",
                    fontSize = 16.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    text = "点击球队看花名册 · 排名/胜率/积分来自 CBA 官网",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                if (loading && rows.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    StandingHeader()
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    val standingListState = rememberLazyListState()
                    // 首次加载后嵌套滚动可能把列表起始位推到中间名次，首次出现非 0 立即归顶，
                    // 只纠正一次，不干扰后续手动滚动与重复点 tab 回顶
                    LaunchedEffect(rows.size) {
                        if (rows.isNotEmpty()) {
                            var corrected = false
                            snapshotFlow { standingListState.firstVisibleItemIndex }.collect { idx ->
                                if (!corrected && idx != 0) {
                                    corrected = true
                                    standingListState.scrollToItem(0)
                                }
                            }
                        }
                    }
                    ScrollToTopOnTick(resetTick, standingListState)
                    LazyColumn(state = standingListState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(rows, key = { it.teamId }) { st ->
                            StandingRow(st, onClick = {
                                vm.selectTeam(TeamInfo(st.teamId, st.name, st.logo))
                            })
                        }
                    }
                }
            }
        }
        else -> {
            // 花名册：整块（赛季栏 + 说明 + 球员行）在同一个滚动容器里一起动
            val team = selectedTeam!!
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    TextButton(onClick = { vm.backToTeamList() }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("换队")
                    }
                    TeamLogo(team.logo, 32.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("${team.name} · 球员名单", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                // 从大头像返回时，用进入前保存的精确滚动位置初始化，原封不动不跳
                val rosterListState = rememberLazyListState(
                    initialFirstVisibleItemIndex = scrollRestore?.first ?: 0,
                    initialFirstVisibleItemScrollOffset = scrollRestore?.second ?: 0,
                )
                LaunchedEffect(scrollRestore) {
                    if (scrollRestore != null) vm.consumeRosterScrollRestore()
                }
                ScrollToTopOnTick(resetTick, rosterListState)
                LazyColumn(state = rosterListState,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()) {
                    item(key = "roster_header") {
                        Column {
                            // 教练信息（官网与贝泰均无教练照片，用队徽占位）
                            CoachCard(coach, team.logo)
                            // 赛季横向选择
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                                seasons.forEach { s ->
                                    OutlinedButton(
                                        onClick = { if (s.value != selectedSeason) vm.selectSeason(s.value) },
                                        modifier = Modifier.padding(end = 6.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = if (s.value == selectedSeason) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surface,
                                        ),
                                    ) { Text(s.key) }
                                }
                            }
                            Text("共 ${roster.size} 人 · 头像 / 号码 / 位置 / 身高体重 / 年龄",
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                    if (loading && roster.isEmpty()) {
                        item(key = "roster_loading") {
                            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (roster.isEmpty()) {
                        item(key = "roster_empty") {
                            Text("该赛季暂无球员数据", fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp))
                        }
                    } else {
                        itemsIndexed(roster, key = { _, p -> p.playerId }) { idx, p ->
                            RosterRow(p, onClick = {
                                vm.openPlayer(
                                    idx,
                                    rosterListState.firstVisibleItemIndex,
                                    rosterListState.firstVisibleItemScrollOffset,
                                )
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StandingHeader() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("排名", fontSize = 11.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.width(30.dp))
        Text("球队", fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f))
        Text("胜/负", fontSize = 11.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.width(48.dp))
        Text("胜率", fontSize = 11.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.width(46.dp))
        Text("积分", fontSize = 11.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.width(34.dp))
        Text("近况", fontSize = 11.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.width(48.dp))
    }
}

@Composable
private fun StandingRow(st: TeamStanding, onClick: () -> Unit) {
    AppCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.padding(vertical = 7.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (st.rank > 0) st.rank.toString() else "-",
                fontSize = 12.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = Modifier.width(30.dp),
            )
            TeamLogo(st.logo, 26.dp)
            Spacer(Modifier.width(4.dp))
            Text(
                text = st.name, fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Text(
                text = "${st.wins}/${st.losses}", fontSize = 12.sp,
                textAlign = TextAlign.Center, modifier = Modifier.width(48.dp),
            )
            Text(
                text = st.winRate.ifBlank { "—" }, fontSize = 11.sp,
                textAlign = TextAlign.Center, modifier = Modifier.width(46.dp),
            )
            Text(
                text = if (st.points > 0) st.points.toString() else "—",
                fontSize = 12.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = Modifier.width(34.dp),
            )
            val isWinStreak = st.streakType == 1
            val form = if (st.streak > 0) "${st.streak}连${if (isWinStreak) "胜" else "负"}" else "—"
            Text(
                text = form, fontSize = 11.sp,
                color = if (isWinStreak) DefaultHomeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.width(48.dp),
            )
        }
    }
}

@Composable
private fun TeamLogo(url: String, size: androidx.compose.ui.unit.Dp = 40.dp) {
    if (url.isNotBlank()) {
        val full = if (url.startsWith("//")) "https:$url" else url
        AsyncImage(
            model = full,
            contentDescription = "队徽",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(size),
        )
    } else {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Text("队", fontSize = 12.sp)
        }
    }
}

/** 花名册顶部教练卡：官网/贝泰均无教练照片，用队徽作占位 */
@Composable
private fun CoachCard(coach: CoachInfo, teamLogo: String) {
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.BottomCenter,
            ) {
                TeamLogo(teamLogo, 48.dp)
                Text("教练", fontSize = 8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("主教练：${coach.name.ifBlank { "—" }}",
                    fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (coach.enName.isNotBlank()) {
                    Text(coach.enName, fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (coach.assistants.isNotBlank()) {
                    Text("助理教练：${coach.assistants}", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun RosterRow(p: RosterPlayer, onClick: () -> Unit = {}) {
    AppCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp), onClick = onClick) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            // 球员照片
            if (p.picUrl.isNotBlank()) {
                AsyncImage(
                    model = p.picUrl,
                    contentDescription = p.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .width(48.dp)
                        .height(64.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
                        .clip(RoundedCornerShape(6.dp)),
                )
            } else {
                Box(Modifier.size(48.dp, 64.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center) { Text("#" + p.number, fontSize = 14.sp) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    if (p.isCaptain) {
                        Spacer(Modifier.width(4.dp))
                        Text("C", fontSize = 10.sp, color = Color.White,
                            modifier = Modifier.background(DefaultHomeColor, RoundedCornerShape(3.dp)).padding(2.dp))
                    }
                    if (p.isForeign) {
                        Spacer(Modifier.width(4.dp))
                        Text("外援", fontSize = 10.sp, color = DefaultAwayColor)
                    }
                    if (p.isInjury) {
                        Spacer(Modifier.width(4.dp))
                        Text("伤停", fontSize = 10.sp, color = WarnColor)
                    }
                }
                val phys = listOfNotNull(
                    p.number.takeIf { it.isNotBlank() }?.let { "#$it" },
                    p.position.takeIf { it.isNotBlank() },
                    if (p.height > 0) "${p.height}cm" else null,
                    if (p.weight > 0) "${p.weight}kg" else null,
                    if (p.age > 0) "${p.age}岁" else null,
                ).joinToString(" · ")
                Text(phys, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (p.nationality.isNotBlank()) {
                    Text(p.nationality, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 球员资料卡：点花名册进入，大照片 + 小字详情，可左右切人 */
@Composable
private fun PlayerCardScreen(vm: MainViewModel) {
    val roster by vm.roster.collectAsState()
    val index by vm.selectedPlayerIndex.collectAsState()
    val teamColor by vm.teamColor.collectAsState()
    val selectedTeam by vm.selectedTeam.collectAsState()
    val playerCardTitle by vm.playerCardTitle.collectAsState()
    val season by vm.selectedSeason.collectAsState()
    val seasonStats by vm.playerSeasonStats.collectAsState()

    val player = roster.getOrNull(index)
    val cardColor = parseTeamColor(teamColor, DefaultAwayColor)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .background(MaterialTheme.colorScheme.background),
    ) {
        // 顶部返回 + 标题
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            TextButton(onClick = { vm.closePlayer() }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, Modifier.size(16.dp))
                Spacer(Modifier.width(2.dp))
                Text("返回")
            }
            val title = if (playerCardTitle.isNotBlank()) "$playerCardTitle · 球员资料"
            else "${selectedTeam?.name ?: ""} · 球员资料"
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Spacer(Modifier.width(48.dp))
        }

        if (player == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("球员数据已更新，请返回重试", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }

        AppCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            // 球队主色细条
            Box(Modifier.fillMaxWidth().height(5.dp).background(cardColor))

            Column(Modifier.padding(14.dp)) {
                // 大照片
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f),
                    contentAlignment = Alignment.Center,
                ) {
                    if (player.picUrl.isNotBlank()) {
                        AsyncImage(
                            model = player.picUrl,
                            contentDescription = player.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            Modifier.fillMaxSize()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (player.number.isNotBlank()) "#${player.number}" else "—",
                                fontSize = 72.sp, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text("该赛季无官方照片", fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                        }
                    }
                }

                // 姓名 + 队长标 + 号码
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(player.name, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    if (player.isCaptain) {
                        Spacer(Modifier.width(6.dp))
                        Text("C", fontSize = 11.sp, color = Color.White,
                            modifier = Modifier
                                .background(cardColor, RoundedCornerShape(10.dp))
                                .padding(horizontal = 6.dp, vertical = 1.dp))
                    }
                    if (player.isInjury) {
                        Spacer(Modifier.width(6.dp))
                        Text("伤停", fontSize = 10.sp, color = WarnColor,
                            modifier = Modifier
                                .background(WarnColor.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp))
                    }
                    if (player.isForeign) {
                        Spacer(Modifier.width(6.dp))
                        Text("外援", fontSize = 10.sp, color = cardColor,
                            modifier = Modifier
                                .background(cardColor.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (player.number.isNotBlank()) "#${player.number}" else "—",
                        fontSize = 19.sp, fontWeight = FontWeight.Bold, color = cardColor,
                    )
                }

                // 位置 · 国籍 · 年龄（位置附中文，如 SF 小前锋）
                val sub = listOfNotNull(
                    positionLabel(player.position).takeIf { it.isNotBlank() },
                    player.nationality.takeIf { it.isNotBlank() },
                    if (player.age > 0) "${player.age} 岁" else null,
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // 详细数据：身高 / 体重 / 出生
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    CardStat("身高", if (player.height > 0) "${player.height} cm" else "—", Modifier.weight(1f))
                    CardStat("体重", if (player.weight > 0) "${player.weight} kg" else "—", Modifier.weight(1f))
                    CardStat("出生", birthMonth(player.birthday), Modifier.weight(1f))
                }
            }
        }

        // 赛季说明
        if (season.isNotBlank()) {
            Text("${season} 赛季 · 球员资料", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
        }

        // 生涯数据（资料卡下滑查看）
        Spacer(Modifier.height(4.dp))
        Text("生涯数据 · 场均（下滑查看，左右滑动看全部列）", fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
        if (seasonStats.isEmpty()) {
            Text("暂无生涯数据", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
        } else {
            CareerStatsTable(seasonStats, cardColor)
        }

        // 上一个 / 下一个
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val prev = roster.getOrNull((index - 1 + roster.size) % roster.size)
            val next = roster.getOrNull((index + 1) % roster.size)
            TextButton(onClick = { vm.stepPlayer(-1) }, enabled = roster.size > 1) {
                Text("‹ ${prev?.name ?: "上一个"}")
            }
            Text("${index + 1} / ${roster.size}", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { vm.stepPlayer(1) }, enabled = roster.size > 1) {
                Text("${next?.name ?: "下一个"} ›")
            }
        }
    }
}

/** 球员生涯赛季数据表：整张表共享一个横向滚动容器，表头+所有数据行一起动、列始终对齐 */
@Composable
private fun CareerStatsTable(stats: List<PlayerSeasonStat>, cardColor: Color) {
    val yearW = 52.dp
    val teamW = 84.dp
    val cellW = 48.dp
    val columns = listOf("场", "分", "板", "助", "断", "帽", "投%", "三%", "罚%", "分钟")
    val totalW = yearW + teamW + cellW * columns.size
    val headStyle = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    val cellStyle = TextStyle(fontSize = 11.sp, textAlign = TextAlign.Center, fontFeatureSettings = "tnum")
    val maxSeason = stats.maxOfOrNull { it.season }

    Column(
        Modifier.padding(horizontal = 12.dp)
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        // 表头
        Row(Modifier.width(totalW)) {
            Text("赛季", style = headStyle, modifier = Modifier.width(yearW).padding(vertical = 6.dp))
            Text("球队", style = headStyle, modifier = Modifier.width(teamW).padding(vertical = 6.dp))
            columns.forEach {
                Text(it, style = headStyle, modifier = Modifier.width(cellW).padding(vertical = 6.dp))
            }
        }
        Box(Modifier.width(totalW).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        // 数据行（用普通 Column，行数少，避免嵌套 LazyColumn）
        stats.forEach { s ->
            val current = s.season == maxSeason
            Row(Modifier.width(totalW)) {
                Text("${s.season % 100}-${(s.season + 1) % 100}",
                    style = cellStyle.copy(color = cardColor, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal),
                    modifier = Modifier.width(yearW).padding(vertical = 5.dp))
                Text(s.team, style = cellStyle.copy(fontSize = 10.sp),
                    modifier = Modifier.width(teamW).padding(vertical = 5.dp), maxLines = 1)
                listOf(
                    s.games.toString(),
                    fmt1(s.points), fmt1(s.rebounds), fmt1(s.assists),
                    fmt1(s.steals), fmt1(s.blocks),
                    s.fgPct, s.tpPct, s.ftPct, fmt1(s.minutes),
                ).forEach { v ->
                    Text(v, style = cellStyle, modifier = Modifier.width(cellW).padding(vertical = 5.dp), maxLines = 1)
                }
            }
            Box(Modifier.width(totalW).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)))
        }
    }
}

/** 保留 1 位小数 */
private fun fmt1(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)

/** 资料卡里的单条小字数据 */
@Composable
private fun CardStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** 生日取 YYYY-MM；接口可能返回 YYYY-MM-DD 或带时间，缺则显示 — */
private fun birthMonth(birthday: String): String {
    val t = birthday.trim()
    if (t.length < 7) return "—"
    return runCatching { t.substring(0, 7) }.getOrDefault("—")
}
