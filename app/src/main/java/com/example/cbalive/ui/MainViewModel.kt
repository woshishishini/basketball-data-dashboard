package com.example.cbalive.ui

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.cbalive.data.BackgroundCard
import com.example.cbalive.data.CacheDao
import com.example.cbalive.data.CoachInfo
import com.example.cbalive.data.CourtPlayer
import com.example.cbalive.data.LogCategory
import com.example.cbalive.data.LineupPlayer
import com.example.cbalive.data.LogEntry
import com.example.cbalive.data.MatchState
import com.example.cbalive.data.MatchPreview
import com.example.cbalive.data.PlayerLineup
import com.example.cbalive.data.PlayerStat
import com.example.cbalive.data.PreviewInsight
import com.example.cbalive.data.PlayerSeasonStat
import com.example.cbalive.data.RosterPlayer
import com.example.cbalive.data.SeasonOption
import com.example.cbalive.data.TeamInfo
import com.example.cbalive.data.TeamStanding
import com.example.cbalive.data.SCREEN_HISTORY
import com.example.cbalive.data.SCREEN_LINEUP
import com.example.cbalive.data.SCREEN_MATCH
import com.example.cbalive.data.SCREEN_PLAYER
import com.example.cbalive.data.SCREEN_PREVIEW
import com.example.cbalive.data.SCREEN_TEAMS
import com.example.cbalive.data.SCREEN_TODAY
import com.example.cbalive.data.AppDatabase
import com.example.cbalive.data.BackgroundEntity
import com.example.cbalive.data.LogEntity
import com.example.cbalive.data.Repository
import com.example.cbalive.data.ScheduleGame
import com.example.cbalive.data.TeamCompare
import com.example.cbalive.domain.BeitaiParser
import com.example.cbalive.domain.LogParser
import com.example.cbalive.domain.OnCourtDiff
import com.example.cbalive.domain.OnCourtTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

const val SOURCE_BEITAI = "beitai"
const val SOURCE_OFFICIAL = "official"

/** 由日期推断所属赛季标签：月份>=10 算当年-次年，否则算上年-当年（CBA 赛季跨年） */
private fun seasonLabelOf(day: String): String {
    val parts = day.split("-")
    val y = parts.getOrNull(0)?.toIntOrNull() ?: return ""
    val m = parts.getOrNull(1)?.toIntOrNull() ?: return ""
    val start = if (m >= 10) y else y - 1
    return "$start-${start + 1}"
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository()
    private val dao: CacheDao = AppDatabase.get(app).dao()
    private val prefs = app.getSharedPreferences("cba_settings", Context.MODE_PRIVATE)

    /** 实时数据源：贝泰（明文 JSON，秒级）或 CBA 官网（AES 加密，含完整动作流） */
    private val _dataSource = MutableStateFlow(
        prefs.getString("data_source", SOURCE_BEITAI) ?: SOURCE_BEITAI
    )
    val dataSource: StateFlow<String> = _dataSource.asStateFlow()

    fun setDataSource(source: String) {
        if (source != SOURCE_BEITAI && source != SOURCE_OFFICIAL) return
        if (_dataSource.value == source) return
        _dataSource.value = source
        prefs.edit().putString("data_source", source).apply()
        OnCourtDiff.resetAll()
        _state.value = _state.value.copy(
            shotPoints = emptyList(), quarterTeamStats = emptyList(), quarterPlayerStats = emptyList()
        )
        Log.d("CBA_SOURCE", "切换实时数据源 -> $source")
        refreshCurrent()
    }

    /** 屏幕常亮：现场看实时数据时防止自动息屏，默认关闭由系统管理 */
    private val _keepScreenOn = MutableStateFlow(
        prefs.getBoolean("keep_screen_on", false)
    )
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    fun setKeepScreenOn(enabled: Boolean) {
        if (_keepScreenOn.value == enabled) return
        _keepScreenOn.value = enabled
        prefs.edit().putBoolean("keep_screen_on", enabled).apply()
        Log.d("CBA_SETTINGS", "屏幕常亮 -> $enabled")
    }

    /** 外观主题：system=跟随系统 / light=浅色 / dark=深色夜场，持久化 */
    private val _themeMode = MutableStateFlow(
        prefs.getString("theme_mode", "system") ?: "system"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    fun setThemeMode(mode: String) {
        if (mode !in listOf("system", "light", "dark") || _themeMode.value == mode) return
        _themeMode.value = mode
        prefs.edit().putString("theme_mode", mode).apply()
        Log.d("CBA_SETTINGS", "外观主题 -> $mode")
    }

    /** 实时数据轮询间隔（毫秒）：默认 1 秒，设置可调 1/2/3/5/10 秒，持久化 */
    private val _pollMs = MutableStateFlow(
        prefs.getLong("poll_ms", 1000L).coerceIn(1000L, 10000L)
    )
    val pollMs: StateFlow<Long> = _pollMs.asStateFlow()

    fun setPollMs(ms: Long) {
        val clamped = ms.coerceIn(1000L, 10000L)
        if (_pollMs.value == clamped) return
        _pollMs.value = clamped
        prefs.edit().putLong("poll_ms", clamped).apply()
        Log.d("CBA_SETTINGS", "实时轮询间隔 -> ${clamped}ms")
    }

    /** 单项 Top 榜：得分默认显示前 3，其他单项默认显示前 1，设置可调并持久化 */
    private val _topScore = MutableStateFlow(prefs.getInt("top_score", 3).coerceIn(1, 5))
    val topScore: StateFlow<Int> = _topScore.asStateFlow()

    fun setTopScore(n: Int) {
        val clamped = n.coerceIn(1, 5)
        if (_topScore.value == clamped) return
        _topScore.value = clamped
        prefs.edit().putInt("top_score", clamped).apply()
        Log.d("CBA_SETTINGS", "得分 Top -> $clamped")
    }

    private val _topOther = MutableStateFlow(prefs.getInt("top_other", 1).coerceIn(1, 3))
    val topOther: StateFlow<Int> = _topOther.asStateFlow()

    fun setTopOther(n: Int) {
        val clamped = n.coerceIn(1, 3)
        if (_topOther.value == clamped) return
        _topOther.value = clamped
        prefs.edit().putInt("top_other", clamped).apply()
        Log.d("CBA_SETTINGS", "其他 Top -> $clamped")
    }

    private fun useBeitai() = _dataSource.value == SOURCE_BEITAI

    /** 按当前数据源取某日赛程；主源异常时静默回退到另一源，避免整页空白 */
    private suspend fun daySchedules(day: String): List<ScheduleGame> =
        if (useBeitai()) {
            runCatching { repo.beitaiSchedules(day) }.getOrElse { repo.schedules(day) }
        } else {
            runCatching { repo.schedules(day) }.getOrElse { repo.beitaiSchedules(day) }
        }

    private val _state = MutableStateFlow(MatchState())
    val state: StateFlow<MatchState> = _state.asStateFlow()

    private val _categoryFilter = MutableStateFlow<LogCategory?>(null)
    val categoryFilter: StateFlow<LogCategory?> = _categoryFilter.asStateFlow()

    /** 主客筛选：null=全部 1=主 2=客 */
    private val _sideFilter = MutableStateFlow<Int?>(null)
    val sideFilter: StateFlow<Int?> = _sideFilter.asStateFlow()

    private val _schedules = MutableStateFlow<List<ScheduleGame>>(emptyList())
    val schedules: StateFlow<List<ScheduleGame>> = _schedules.asStateFlow()

    /** 赛前前瞻：scheduleId -> 文章。查不到为 null（官网不发属正常） */
    private val _previews = MutableStateFlow<Map<Long, MatchPreview>>(emptyMap())
    val previews: StateFlow<Map<Long, MatchPreview>> = _previews.asStateFlow()

    /** 首页「上场球员」名单：scheduleId -> 两队上线名单（赛前60分钟开放，未就绪自动重试） */
    private val _lineups = MutableStateFlow<Map<Long, PlayerLineup>>(emptyMap())
    val lineups: StateFlow<Map<Long, PlayerLineup>> = _lineups.asStateFlow()
    private var lineupDay = ""
    /** 当前打开「两队12人名单」页对应的比赛，供顶栏与刷新复用 */
    private val _lineupGame = MutableStateFlow<ScheduleGame?>(null)
    val lineupGame: StateFlow<ScheduleGame?> = _lineupGame.asStateFlow()
    private var lineupFromScreen = SCREEN_TODAY

    /** 球队简称/全称 -> 队徽完整 URL（官网 teamList 内存缓存，供比分卡/日志/五人等替换“主/客”文字） */
    private val _teamLogos = MutableStateFlow<Map<String, String>>(emptyMap())
    val teamLogos: StateFlow<Map<String, String>> = _teamLogos.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repo.teams() }.getOrDefault(emptyList()).forEach { t ->
                val raw = t.logo.trim()
                val full = when {
                    raw.isBlank() -> ""
                    raw.startsWith("//") -> "https:$raw"
                    else -> raw
                }
                if (full.isNotBlank() && t.name.isNotBlank()) _teamLogos.value += (t.name to full)
            }
        }
    }

    /** 赛前前瞻 · 结构化版面数据（进入前瞻页时加载） */
    private val _previewInsight = MutableStateFlow<PreviewInsight?>(null)
    val previewInsight: StateFlow<PreviewInsight?> = _previewInsight.asStateFlow()
    private val _previewLoading = MutableStateFlow(false)
    val previewLoading: StateFlow<Boolean> = _previewLoading.asStateFlow()
    private val _previewError = MutableStateFlow<String?>(null)
    val previewError: StateFlow<String?> = _previewError.asStateFlow()

    /** 0=实时日志 1=数据统计 */
    private val _tab = MutableStateFlow(0)
    val tab: StateFlow<Int> = _tab.asStateFlow()

    /** 球员数据表排序：列 key + 是否升序（跨 Tab 保留） */
    private val _statSortKey = MutableStateFlow("points")
    val statSortKey: StateFlow<String> = _statSortKey.asStateFlow()
    private val _statSortAsc = MutableStateFlow(false)
    val statSortAsc: StateFlow<Boolean> = _statSortAsc.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** 下拉刷新指示：只由手动下拉/顶栏刷新触发，5 秒自动轮询不打扰用户 */
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** 页面导航：见 SCREEN_* 常量 */
    private val _screen = MutableStateFlow(SCREEN_TODAY)
    val screen: StateFlow<Int> = _screen.asStateFlow()

    /** 进入比赛详情前的来源页，用于返回上一层（今日进回今日、历史进回历史） */
    private var matchFromScreen = SCREEN_TODAY

    /** 历史查询用的赛程（按日期或轮次） */
    private val _historyGames = MutableStateFlow<List<ScheduleGame>>(emptyList())
    val historyGames: StateFlow<List<ScheduleGame>> = _historyGames.asStateFlow()
    private val _historyLabel = MutableStateFlow("")
    val historyLabel: StateFlow<String> = _historyLabel.asStateFlow()

    /** 球队查询 */
    private val _teams = MutableStateFlow<List<TeamInfo>>(emptyList())
    val teams: StateFlow<List<TeamInfo>> = _teams.asStateFlow()
    /** 球队 tab：按官网当前赛季排名显示的战绩榜 */
    private val _standings = MutableStateFlow<List<TeamStanding>>(emptyList())
    val standings: StateFlow<List<TeamStanding>> = _standings.asStateFlow()
    private val _standingsSeason = MutableStateFlow("")
    val standingsSeason: StateFlow<String> = _standingsSeason.asStateFlow()
    private val _seasons = MutableStateFlow<List<SeasonOption>>(emptyList())
    val seasons: StateFlow<List<SeasonOption>> = _seasons.asStateFlow()
    private val _selectedTeam = MutableStateFlow<TeamInfo?>(null)
    val selectedTeam: StateFlow<TeamInfo?> = _selectedTeam.asStateFlow()
    private val _selectedSeason = MutableStateFlow("")
    val selectedSeason: StateFlow<String> = _selectedSeason.asStateFlow()
    private val _roster = MutableStateFlow<List<RosterPlayer>>(emptyList())
    val roster: StateFlow<List<RosterPlayer>> = _roster.asStateFlow()
    /** 当前球队当前赛季教练信息（主教练/英文名/助理教练；无照片） */
    private val _coach = MutableStateFlow(CoachInfo())
    val coach: StateFlow<CoachInfo> = _coach.asStateFlow()
    /** 球队主色，用于球员资料卡顶部色条（取不到则用缺省蓝） */
    private val _teamColor = MutableStateFlow("")
    val teamColor: StateFlow<String> = _teamColor.asStateFlow()
    /** 当前查看的球员在花名册中的下标，-1 表示未打开资料卡 */
    private val _selectedPlayerIndex = MutableStateFlow(-1)
    val selectedPlayerIndex: StateFlow<Int> = _selectedPlayerIndex.asStateFlow()
    /** 球员大头像页标题：从名单页进入时显示该队队名，避免复用球队页选中队名 */
    private val _playerCardTitle = MutableStateFlow("")
    val playerCardTitle: StateFlow<String> = _playerCardTitle.asStateFlow()
    /** 进入球员资料卡前的页面（花名册 / 两队12人名单） */
    private var playerFromScreen = SCREEN_TEAMS
    /** 返回花名册时要滚动到的球员下标：-1 表示不滚动（首次进入/换队后） */
    private val _rosterScrollTarget = MutableStateFlow(-1)
    val rosterScrollTarget: StateFlow<Int> = _rosterScrollTarget.asStateFlow()
    /** 进入大头像前花名册的精确滚动位置（firstVisibleItemIndex, firstVisibleItemScrollOffset） */
    private val _rosterScrollRestore = MutableStateFlow<Pair<Int, Int>?>(null)
    val rosterScrollRestore: StateFlow<Pair<Int, Int>?> = _rosterScrollRestore.asStateFlow()
    /** 当前球员生涯赛季数据 */
    private val _playerSeasonStats = MutableStateFlow<List<PlayerSeasonStat>>(emptyList())
    val playerSeasonStats: StateFlow<List<PlayerSeasonStat>> = _playerSeasonStats.asStateFlow()
    private var seasonStatsJob: Job? = null
    private var teamJob: Job? = null
    private var historyJob: Job? = null
    private var scheduleLoadJob: Job? = null
    private var finishedJob: Job? = null

    private var pollJob: Job? = null
    private var previewJob: Job? = null
    private var lineupJob: Job? = null
    private var previewDetailJob: Job? = null
    /** 进入前瞻页前的页面（今日 / 历史 / 比赛详情），返回时逐层回退 */
    private var previewFromScreen = SCREEN_TODAY
    /** 当前前瞻页对应的比赛，供重试/刷新复用 */
    private var previewGame: ScheduleGame? = null
    /** 首页赛程自动刷新（今日列表的状态/比分也要跟着走） */
    private var schedulePollJob: Job? = null
    /** 当前打开的比赛，供下拉刷新/回前台立即重拉 */
    private var currentGame: ScheduleGame? = null
    /** 已查过前瞻的比赛 id，避免每次刷新都翻 10 页新闻 */
    private val queriedPreviewIds = mutableSetOf<Long>()
    /** 最近一次历史查询条件，供下拉刷新复用 */
    private var historyQuery: Pair<Int, String> = Pair(0, "")
    private var todayDay = ""

    fun setTab(t: Int) { _tab.value = t }

    /** 球员表点击表头：同一列切换升/降序，换列则默认降序（数值列）或升序（姓名/号码/时间） */
    fun sortByStat(key: String) {
        if (_statSortKey.value == key) {
            _statSortAsc.value = !_statSortAsc.value
        } else {
            _statSortKey.value = key
            _statSortAsc.value = key == "name" || key == "number" || key == "minutes"
        }
        Log.d("CBA_SORT", "sortByStat key=$key -> key=${_statSortKey.value} asc=${_statSortAsc.value}")
    }

    /**
     * 按当前排序键对全表严格排序；投篮/三分/罚球按命中数排，时间按秒数排。
     * 场上五人已在上方「场上五人」卡片单独展示，统计表不再置顶，保证表头箭头与行序完全一致。
     */
    /** Top2 单项卡片点击：固定按该项降序，不来回切换升序 */
    fun sortByStatDesc(key: String) {
        if (_statSortKey.value != key || _statSortAsc.value) {
            _statSortKey.value = key
            _statSortAsc.value = false
        }
    }

    fun sortedStats(list: List<PlayerStat>): List<PlayerStat> {
        val key = _statSortKey.value
        val asc = _statSortAsc.value
        fun minutesToSec(s: String): Int {
            val parts = s.split(":")
            return when (parts.size) {
                1 -> (parts[0].toIntOrNull() ?: 0) * 60
                2 -> (parts[0].toIntOrNull() ?: 0) * 60 + (parts[1].toIntOrNull() ?: 0)
                else -> 0
            }
        }
        fun valueOf(p: PlayerStat): Comparable<*> = when (key) {
            "number" -> p.number.toIntOrNull() ?: Int.MAX_VALUE
            "name" -> p.name
            "points" -> p.points
            "rebounds" -> p.rebounds
            "assists" -> p.assists
            "steals" -> p.steals
            "blocks" -> p.blocks
            "turnovers" -> p.turnovers
            "fg" -> p.fgMade
            "tp" -> p.tpMade
            "ft" -> p.ftMade
            "plusMinus" -> p.plusMinus
            "minutes" -> minutesToSec(p.minutes)
            else -> p.points
        }
        val cmp = compareBy<PlayerStat> { valueOf(it) }
        return if (asc) list.sortedWith(cmp) else list.sortedWith(cmp.reversed())
    }

    fun setCategoryFilter(c: LogCategory?) { _categoryFilter.value = c }
    fun setSideFilter(s: Int?) { _sideFilter.value = s }
    fun navigate(s: Int) { _screen.value = s }
    fun clearError() { _error.value = null }

    /** 打开某球员资料卡（index 为花名册下标） */
    fun openPlayer(index: Int, scrollIndex: Int = 0, scrollOffset: Int = 0) {
        if (index !in _roster.value.indices) return
        playerFromScreen = SCREEN_TEAMS
        _playerCardTitle.value = ""
        _rosterScrollRestore.value = scrollIndex to scrollOffset
        _selectedPlayerIndex.value = index
        _screen.value = SCREEN_PLAYER
        loadSeasonStats(_roster.value[index].playerId)
    }

    /**
     * 从「两队12人名单」点头像进入球员大头像资料卡：
     * 先用 player-play 的姓名/号码/照片立即上屏，再按官网雪花 id 关联该场大名单补齐
     * 身高/体重/位置/生日与生涯数据；返回时回到名单页而不是球队页。
     */
    fun openLineupPlayer(player: LineupPlayer, teamName: String, isHome: Boolean) {
        playerFromScreen = SCREEN_LINEUP
        _playerCardTitle.value = teamName
        val fallback = RosterPlayer(
            playerId = 0L,
            name = player.displayName,
            number = player.number,
            picUrl = player.img,
            rowId = player.id,
        )
        _rosterScrollRestore.value = 0 to 0
        _roster.value = listOf(fallback)
        _selectedPlayerIndex.value = 0
        _playerSeasonStats.value = emptyList()
        _screen.value = SCREEN_PLAYER
        val sid = _lineupGame.value?.scheduleId ?: return
        viewModelScope.launch {
            val (home, away) = runCatching { repo.scheduleRoster(sid) }.getOrNull() ?: return@launch
            val side = if (isHome) home else away
            if (side.isEmpty()) return@launch
            val matched = side.firstOrNull { it.rowId != 0L && it.rowId == player.id }
                ?: side.firstOrNull { it.name == player.displayName || it.name == player.name }
            if (_screen.value != SCREEN_PLAYER || playerFromScreen != SCREEN_LINEUP) return@launch
            val list = if (matched != null) side else listOf(fallback)
            _roster.value = list
            _selectedPlayerIndex.value = if (matched != null) list.indexOf(matched).coerceAtLeast(0) else 0
            if (matched != null && matched.playerId != 0L) loadSeasonStats(matched.playerId)
        }
    }

    /** 从赛前前瞻（焦点球员 / 上一场重点球员）进入大头像资料卡，直接用本场大名单的完整资料 */
    fun openPreviewPlayer(player: RosterPlayer, teamName: String) {
        playerFromScreen = SCREEN_PREVIEW
        _playerCardTitle.value = teamName
        _rosterScrollRestore.value = 0 to 0
        _roster.value = listOf(player)
        _selectedPlayerIndex.value = 0
        _playerSeasonStats.value = emptyList()
        _screen.value = SCREEN_PLAYER
        if (player.playerId != 0L) loadSeasonStats(player.playerId)
    }

    /** 拉球员生涯赛季数据；切人时取消上一次请求 */
    private fun loadSeasonStats(playerId: Long) {
        seasonStatsJob?.cancel()
        _playerSeasonStats.value = emptyList()
        seasonStatsJob = viewModelScope.launch {
            try {
                _playerSeasonStats.value = repo.playerSeasonStats(playerId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("CBA", "生涯数据加载失败: ${e.message}")
            }
        }
    }

    /** 返回：从名单页进入的回名单页，从赛前前瞻进入的回前瞻页，从花名册进入的回花名册并记住最后查看的球员 */
    fun closePlayer() {
        if (playerFromScreen == SCREEN_LINEUP || playerFromScreen == SCREEN_PREVIEW) {
            val backTo = playerFromScreen
            seasonStatsJob?.cancel()
            _playerSeasonStats.value = emptyList()
            _playerCardTitle.value = ""
            _selectedPlayerIndex.value = -1
            _roster.value = emptyList()
            playerFromScreen = SCREEN_TEAMS
            _screen.value = backTo
            return
        }
        val lastIdx = _selectedPlayerIndex.value
        if (lastIdx in _roster.value.indices) _rosterScrollTarget.value = lastIdx
        _selectedPlayerIndex.value = -1
        _playerCardTitle.value = ""
        _screen.value = SCREEN_TEAMS
    }

    /** 花名册返回球队列表（清空选中队，停在 SCREEN_TEAMS 的列表分支） */
    fun backToTeamList() {
        _selectedTeam.value = null
        _roster.value = emptyList()
        _coach.value = CoachInfo()
        _seasons.value = emptyList()
        _selectedSeason.value = ""
        _selectedPlayerIndex.value = -1
        _rosterScrollTarget.value = -1
        _rosterScrollRestore.value = null
    }

    /** 花名册已消费滚动目标，清零避免重复滚动干扰手动滑动 */
    fun consumeRosterScrollTarget() { _rosterScrollTarget.value = -1 }
    /** 花名册已按保存的位置恢复，清零避免下次换队带入旧位置 */
    fun consumeRosterScrollRestore() { _rosterScrollRestore.value = null }

    /** 切换上一个/下一个球员，循环；花名册为空或单人时不动 */
    fun stepPlayer(delta: Int) {
        val size = _roster.value.size
        if (size <= 1) return
        val cur = _selectedPlayerIndex.value
        val next = ((cur + delta) % size + size) % size
        _selectedPlayerIndex.value = next
        _roster.value.getOrNull(next)?.playerId?.let { loadSeasonStats(it) }
    }

    /** 加载历史比赛（按日期，覆盖全部赛季；连点取消旧请求防串数据） */
    fun loadHistoryByDate(day: String) {
        historyJob?.cancel()
        historyQuery = Pair(0, day)
        historyJob = viewModelScope.launch {
            try {
                _loading.value = true
                val list = daySchedules(day)
                _historyGames.value = list
                val season = seasonLabelOf(day)
                _historyLabel.value = "${day} · ${list.size} 场" + if (season.isNotBlank()) " · $season 赛季" else ""
                _error.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "历史赛程加载失败: ${e.message}"
            } finally {
                if (isActive) _loading.value = false
            }
        }
    }

    /** 加载历史比赛（按轮次，走贝泰资源库；状态与比分对齐 get_cba_matchs 真实状态，不硬编码已结束） */
    fun loadHistoryByRound(round: Int) {
        historyJob?.cancel()
        historyQuery = Pair(1, round.toString())
        historyJob = viewModelScope.launch {
            try {
                _loading.value = true
                val rows = repo.roundSchedule(round)
                val metaMap = runCatching { repo.beitaiMatchs().associateBy { it.scheduleId } }.getOrDefault(emptyMap())
                val nowText = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
                    .format(java.util.Date())
                _historyGames.value = rows.map {
                    val m = metaMap[it.scheduleId]
                    if (m != null) {
                        ScheduleGame(it.scheduleId, it.home, it.away, m.time.ifBlank { it.time }, round,
                            BeitaiParser.normalizeStatus(m), m.homeScore, m.awayScore)
                    } else {
                        // 非本赛季轮次资源查不到 meta：时间早于当前且非空则按已结束处理，否则未开赛
                        val past = it.time.length >= 16 && it.time.take(16) < nowText
                        ScheduleGame(it.scheduleId, it.home, it.away, it.time, round, if (past) 4 else 1)
                    }
                }
                _historyLabel.value = "第${round}轮 · ${rows.size} 场"
                _error.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "轮次赛程加载失败: ${e.message}"
            } finally {
                if (isActive) _loading.value = false
            }
        }
    }

    /** 加载球队列表 + 当前赛季排名（排名失败不影响球队列表） */
    fun loadTeams() {
        teamJob?.cancel()
        teamJob = viewModelScope.launch {
            try {
                _loading.value = true
                val ts = repo.teams()
                _teams.value = ts
                _selectedTeam.value = null
                _roster.value = emptyList()
                _coach.value = CoachInfo()
                _teamColor.value = ""
                _selectedPlayerIndex.value = -1
                _error.value = null

                // 排名单独兜底：官网偶尔抽风时仍保留原球队列表可点
                val st = runCatching {
                    val season = repo.currentSeason()
                    if (season.isBlank()) return@runCatching emptyList<TeamStanding>()
                    val rows = repo.standings(season)
                    val logoMap = ts.associate { it.teamId to it.logo }
                    _standingsSeason.value = season
                    rows.map { it.copy(logo = logoMap[it.teamId] ?: "") }
                }.getOrElse { e ->
                    Log.w("CBA", "排名加载失败: ${e.message}")
                    emptyList()
                }
                _standings.value = st
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "球队列表加载失败: ${e.message}"
            } finally {
                if (isActive) _loading.value = false
            }
        }
    }

    /** 底部「球队」tab 点击：首次/从别的页切来时进球队页；不粗暴清空正在看的花名册（当前页重点由 UI 负责滚回顶部） */
    fun onTeamsTabClick() {
        if (_screen.value != SCREEN_TEAMS) {
            _screen.value = SCREEN_TEAMS
            if (_teams.value.isEmpty()) loadTeams()
        }
    }

    /** 选球队：拉它的赛季列表，默认选中当前赛季，并加载花名册（取消上一次选队/选赛季防串数据） */
    fun selectTeam(team: TeamInfo) {
        teamJob?.cancel()
        _selectedTeam.value = team
        _roster.value = emptyList()
        _coach.value = CoachInfo()
        _teamColor.value = ""
        _selectedPlayerIndex.value = -1
        _rosterScrollTarget.value = -1
        _rosterScrollRestore.value = null
        teamJob = viewModelScope.launch {
            try {
                _loading.value = true
                val ss = repo.seasons(team.teamId)
                _seasons.value = ss
                val cur = ss.firstOrNull { it.isDefault == 1 }?.value ?: ss.firstOrNull()?.value ?: ""
                _selectedSeason.value = cur
                if (cur.isNotBlank()) {
                    val rosterJob = async(Dispatchers.IO) { runCatching { repo.roster(team.teamId, cur) }.getOrDefault(emptyList()) }
                    val coachJob = async(Dispatchers.IO) { runCatching { repo.coach(team.teamId, cur) }.getOrDefault(CoachInfo()) }
                    val r = rosterJob.await()
                    val c = coachJob.await()
                    if (isActive) {
                        _roster.value = r
                        _coach.value = c
                    }
                }
                _teamColor.value = runCatching { repo.teamColor(team.teamId) }.getOrDefault("")
                _error.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "球员名单加载失败: ${e.message}"
            } finally {
                if (isActive) _loading.value = false
            }
        }
    }

    /** 切换赛季：重新拉该队该赛季花名册（与选队共享 teamJob，取消旧赛季响应） */
    fun selectSeason(season: String) {
        val team = _selectedTeam.value ?: return
        teamJob?.cancel()
        _selectedSeason.value = season
        _roster.value = emptyList()
        _rosterScrollTarget.value = -1
        _rosterScrollRestore.value = null
        teamJob = viewModelScope.launch {
            try {
                _loading.value = true
                val rosterJob = async(Dispatchers.IO) { runCatching { repo.roster(team.teamId, season) }.getOrDefault(emptyList()) }
                val coachJob = async(Dispatchers.IO) { runCatching { repo.coach(team.teamId, season) }.getOrDefault(CoachInfo()) }
                val r = rosterJob.await()
                val c = coachJob.await()
                if (isActive) {
                    _roster.value = r
                    _coach.value = c
                    _error.value = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "球员名单加载失败: ${e.message}"
            } finally {
                if (isActive) _loading.value = false
            }
        }
    }

    /** 从历史查询进入比赛：进行中走实时轮询，已结束一次性加载 */
    fun openGame(game: ScheduleGame) {
        if (game.status == 4) loadFinishedMatch(game) else loadMatch(game)
    }

    /** 从历史查询进入比赛详情（比赛已结束，拉一次即可，无需轮询） */
    fun loadFinishedMatch(game: ScheduleGame) {
        pollJob?.cancel()
        finishedJob?.cancel()
        currentGame = game
        if (_screen.value != SCREEN_MATCH) matchFromScreen = _screen.value
        _screen.value = SCREEN_MATCH
        OnCourtDiff.reset(game.scheduleId)
        _state.value = MatchState(
            scheduleId = game.scheduleId,
            homeTeam = game.home, awayTeam = game.away,
            status = 4, homeScore = game.homeScore, awayScore = game.awayScore,
            quarter = 4, clock = "00:00",
        )
        finishedJob = viewModelScope.launch {
            try {
                _loading.value = true
                val sid = game.scheduleId
                coroutineScope {
                    val evJob = async(Dispatchers.IO) {
                        (1..7).flatMap { q -> runCatching { repo.events(sid, q) }.getOrDefault(emptyList()) }
                    }
                    val bgJob = async(Dispatchers.IO) { runCatching { repo.background(sid) }.getOrNull() }
                    val infoJob = async(Dispatchers.IO) { runCatching { repo.baseInfo(sid) }.getOrDefault(JSONObject()) }
                    val official = LogParser.parseAll(evJob.await()).first
                    val bg = bgJob.await()
                    val info = infoJob.await()
                    val hc = info.optString("hostColor")
                    val ac = info.optString("guestColor")

                    var onCourtHome = emptyList<CourtPlayer>()
                    var onCourtAway = emptyList<CourtPlayer>()
                    var playerStats = emptyList<PlayerStat>()
                    var teamCompare = emptyList<TeamCompare>()
                    var shotPoints = emptyList<com.example.cbalive.data.ShotPoint>()
                    var quarterTeamStats = emptyList<com.example.cbalive.data.QuarterTeamStat>()
                    var quarterPlayerStats = emptyList<com.example.cbalive.data.QuarterPlayerStat>()
                    var warnings = emptyList<String>()
                    var logs = official
                    var homeScore = game.homeScore
                    var awayScore = game.awayScore

                    if (useBeitai()) {
                        val sumJob = async(Dispatchers.IO) { runCatching { repo.beitaiSummary(sid) }.getOrNull() }
                        val pbpJob = async(Dispatchers.IO) { runCatching { repo.beitaiPlayByPlay(sid) }.getOrDefault(emptyList()) }
                        val sum = sumJob.await()
                        val pbp = pbpJob.await()
                        val pbpLogs = BeitaiParser.parsePlayByPlay(pbp, game.home)
                        logs = if (official.isNotEmpty()) official else pbpLogs
                        onCourtHome = sum?.onCourtHome ?: emptyList()
                        onCourtAway = sum?.onCourtAway ?: emptyList()
                        playerStats = sum?.playerStats ?: emptyList()
                        teamCompare = sum?.teamCompare ?: emptyList()
                        shotPoints = BeitaiParser.parseShotPoints(pbp, game.home)
                        quarterTeamStats = sum?.quarterTeamStats ?: emptyList()
                        quarterPlayerStats = sum?.quarterPlayerStats ?: emptyList()
                        val score = sum?.teamCompare?.firstOrNull()
                        homeScore = score?.home?.toIntOrNull() ?: game.homeScore
                        awayScore = score?.away?.toIntOrNull() ?: game.awayScore
                    } else {
                        val boxJob = async(Dispatchers.IO) { runCatching { repo.boxscore(sid) }.getOrNull() }
                        val box = boxJob.await()
                        if (box != null) {
                            val oc = OnCourtTracker.buildOnCourt(box, official)
                            onCourtHome = oc.home
                            onCourtAway = oc.away
                            warnings = oc.warnings
                            playerStats = OnCourtTracker.parsePlayerStats(box)
                            teamCompare = buildTeamCompare(box)
                        }
                        val hs = info.optInt("hostScore", -1)
                        val guestPts = info.optInt("guestScore", -1)
                        if (hs >= 0) homeScore = hs
                        if (guestPts >= 0) awayScore = guestPts
                    }

                    ensureActive()
                    _state.value = _state.value.copy(
                        scheduleId = sid,
                        homeTeam = game.home, awayTeam = game.away,
                        status = 4,
                        homeScore = homeScore, awayScore = awayScore,
                        homeColor = if (hc.startsWith("#")) hc else "",
                        awayColor = if (ac.startsWith("#")) ac else "",
                        logs = logs.sortedWith(compareByDescending<LogEntry> { it.quarter }.thenBy { it.clock }),
                        quarter = 4, clock = "00:00",
                        onCourtHome = onCourtHome,
                        onCourtAway = onCourtAway,
                        warnings = warnings,
                        playerStats = playerStats,
                        teamCompare = teamCompare,
                        shotPoints = shotPoints,
                        quarterTeamStats = quarterTeamStats,
                        quarterPlayerStats = quarterPlayerStats,
                        background = bg ?: BackgroundCard(),
                        venue = bg?.venue ?: "", roundCn = bg?.roundCn ?: "",
                        updatedAt = System.currentTimeMillis(),
                    )
                }
                _error.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "历史比赛加载失败: ${e.message}"
            } finally {
                if (isActive) _loading.value = false
            }
        }
    }

    /** 返回进入比赛前的来源页（今日进回今日、历史进回历史），停止轮询与未完成的历史比赛请求 */
    fun backToPicker() {
        pollJob?.cancel()
        finishedJob?.cancel()
        _loading.value = false
        OnCourtDiff.reset(_state.value.scheduleId)
        _screen.value = matchFromScreen
        _state.value = MatchState()
    }

    /** 打开两队12人名单页（复用首页已缓存名单，未就绪时立即补查一场） */
    fun openLineup(game: ScheduleGame) {
        if (_screen.value != SCREEN_LINEUP) lineupFromScreen = _screen.value
        _lineupGame.value = game
        _screen.value = SCREEN_LINEUP
        Log.d("CBA_LINEUP", "open scheduleId=${game.scheduleId} ${game.home} vs ${game.away} from=$lineupFromScreen")
        if (_lineups.value[game.scheduleId]?.isReady != true) loadLineups(listOf(game), force = true)
    }

    fun closeLineup() {
        _lineupGame.value = null
        _screen.value = lineupFromScreen
    }

    /** 名单页下拉/顶栏刷新：强制重查当前场次 */
    fun reloadLineup() {
        _lineupGame.value?.let { loadLineups(listOf(it), force = true) }
    }

    /** 系统返回键/手势：前瞻/名单回来源页，比赛详情回来源列表，球员卡回花名册，花名册回球队列表；顶层交给系统退出 */
    fun onBack() {
        when {
            _screen.value == SCREEN_LINEUP -> closeLineup()
            _screen.value == SCREEN_PREVIEW -> closePreview()
            _screen.value == SCREEN_MATCH -> backToPicker()
            _screen.value == SCREEN_PLAYER -> closePlayer()
            _screen.value == SCREEN_TEAMS && _selectedTeam.value != null -> backToTeamList()
        }
    }

    /**
     * 打开赛前前瞻版面（新一层页面）：记录来源页用于返回，清空上一场数据后加载。
     * 从今日/历史列表或比赛详情的数据统计页都可进入。
     */
    fun openPreview(game: ScheduleGame) {
        previewDetailJob?.cancel()
        if (_screen.value != SCREEN_PREVIEW) previewFromScreen = _screen.value
        previewGame = game
        _screen.value = SCREEN_PREVIEW
        _previewInsight.value = null
        _previewError.value = null
        _previewLoading.value = true
        Log.d("CBA_PREVIEW", "open scheduleId=${game.scheduleId} ${game.home} vs ${game.away} from=$previewFromScreen")
        previewDetailJob = viewModelScope.launch {
            try {
                val day = game.time.take(10)
                val article = _previews.value[game.scheduleId]
                    ?: runCatching { repo.findPreview(game.home, game.away, day) }.getOrNull()?.also { p ->
                        _previews.value = _previews.value + (game.scheduleId to p)
                    }
                val insight = repo.previewInsight(game, article)
                _previewInsight.value = insight
                _previewError.value = null
                Log.d("CBA_PREVIEW", "loaded scheduleId=${game.scheduleId} article=${article != null} " +
                    "season=${insight.seasonCompare.size} last5=${insight.last5Compare.size} " +
                    "stars=${insight.homeStars.size}/${insight.awayStars.size} " +
                    "last=${insight.homeLastGame != null}/${insight.awayLastGame != null} " +
                    "absent=${insight.homeAbsent.size}/${insight.awayAbsent.size} ms=${insight.milestones.size} " +
                    "focus=${insight.focus?.home?.name.orEmpty()}/${insight.focus?.away?.name.orEmpty()}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("CBA_PREVIEW", "load failed: ${e.message}")
                _previewError.value = e.message ?: "赛前前瞻加载失败"
            } finally {
                if (isActive) _previewLoading.value = false
            }
        }
    }

    /** 按 scheduleId 打开前瞻（比赛详情统计页用：取当前比赛或列表里的赛程信息） */
    fun openPreviewById(scheduleId: Long) {
        val g = currentGame?.takeIf { it.scheduleId == scheduleId }
            ?: _schedules.value.firstOrNull { it.scheduleId == scheduleId }
            ?: historyGameOf(scheduleId)
            ?: return
        openPreview(g)
    }

    private fun historyGameOf(scheduleId: Long): ScheduleGame? =
        _historyGames.value.firstOrNull { it.scheduleId == scheduleId }

    /** 前瞻加载失败后重试 */
    fun reloadPreview() {
        previewGame?.let { openPreview(it) }
    }

    /** 关闭前瞻页，回到进入前的页面（与页面左上角返回、系统返回手势共用） */
    fun closePreview() {
        previewDetailJob?.cancel()
        previewDetailJob = null
        _previewLoading.value = false
        _previewInsight.value = null
        _previewError.value = null
        _screen.value = previewFromScreen
    }

    /** 先拿当日赛程（选比赛用）；同时启动首页自动刷新，解决列表状态/比分不动 */
    fun loadSchedules(day: String) {
        scheduleLoadJob?.cancel()
        todayDay = day
        previewJob?.cancel()
        scheduleLoadJob = viewModelScope.launch {
            try {
                _loading.value = true
                val games = daySchedules(day)
                _schedules.value = games
                _error.value = null
                // 换比赛日时清空上场球员缓存；同日手动刷新/下拉强制重查（名单可能刚更新）
                if (lineupDay != day) {
                    _lineups.value = emptyMap()
                    lineupDay = day
                }
                loadLineups(games, force = true)
                // 前瞻只查未查过的场次，刷新时不再重复翻 10 页新闻
                val fresh = games.filter { it.scheduleId !in queriedPreviewIds }
                fresh.forEach { queriedPreviewIds.add(it.scheduleId) }
                if (fresh.isNotEmpty()) {
                    previewJob = launch {
                        val map = _previews.value.toMutableMap()
                        for (g in fresh) {
                            val p = runCatching { repo.findPreview(g.home, g.away, day) }.getOrNull()
                            if (p != null) {
                                map[g.scheduleId] = p
                                _previews.value = map.toMap()
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = "赛程加载失败: ${e.message}"
            } finally {
                if (isActive) _loading.value = false
            }
        }
        startScheduleAutoRefresh(day)
    }

    /** 并发拉取当日各场上场球员名单；force=true 全量重查，否则仅补未就绪场次 */
    private fun loadLineups(games: List<ScheduleGame>, force: Boolean = false) {
        lineupJob?.cancel()
        val targets = games.filter { force || _lineups.value[it.scheduleId]?.isReady != true }
        if (targets.isEmpty()) return
        lineupJob = viewModelScope.launch {
            val rows = targets.map { g ->
                async(Dispatchers.IO) { g to runCatching { repo.playerLineup(g) }.getOrNull() }
            }.awaitAll()
            val map = _lineups.value.toMutableMap()
            rows.forEach { (g, lu) -> if (lu != null) map[g.scheduleId] = lu }
            _lineups.value = map.toMap()
        }
    }

    /** 首页赛程低频自刷：有进行中比赛 5 秒，否则 15 秒；只在首页可见时刷新 */
    private fun startScheduleAutoRefresh(day: String) {
        schedulePollJob?.cancel()
        schedulePollJob = viewModelScope.launch {
            var lineupRound = 0
            while (isActive) {
                val hasLive = _schedules.value.any { it.status == 2 }
                delay(if (hasLive) _pollMs.value else 15000L)
                if (_screen.value != SCREEN_TODAY) continue
                try {
                    val games = runCatching { daySchedules(day) }.getOrNull()
                    if (games != null && games != _schedules.value) _schedules.value = games
                    // 名单赛前 60 分钟才开放：每 2 轮补查尚未发布的场次，已全部就绪则零请求
                    if (games != null && (++lineupRound % 2 == 0)) loadLineups(games)
                    // 新出现的比赛也补查前瞻
                    val fresh = games?.filter { it.scheduleId !in queriedPreviewIds }.orEmpty()
                    if (fresh.isNotEmpty()) {
                        fresh.forEach { queriedPreviewIds.add(it.scheduleId) }
                        launch {
                            val map = _previews.value.toMutableMap()
                            for (g in fresh) {
                                val p = runCatching { repo.findPreview(g.home, g.away, day) }.getOrNull()
                                if (p != null) {
                                    map[g.scheduleId] = p
                                    _previews.value = map.toMap()
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 自动刷新静默失败，保留上一份赛程，不弹错误条
                    Log.w("CBA", "首页赛程自动刷新失败: ${e.message}")
                }
            }
        }
    }

    /** 下拉刷新 / 顶栏刷新：按当前页面重新拉数据 */
    fun refreshCurrent() {
        if (_refreshing.value) return
        Log.d("CBA_REFRESH", "手动刷新 screen=${_screen.value}")
        _refreshing.value = true
        viewModelScope.launch {
            try {
                when (_screen.value) {
                    SCREEN_TODAY -> loadSchedules(todayDay)
                    SCREEN_HISTORY -> when (historyQuery.first) {
                        1 -> loadHistoryByRound(historyQuery.second.toIntOrNull() ?: 13)
                        else -> if (historyQuery.second.isNotBlank()) loadHistoryByDate(historyQuery.second)
                    }
                    SCREEN_TEAMS -> {
                        // 花名册页刷新只重拉当前队当前赛季，不踢回排名页
                        if (_selectedTeam.value != null && _selectedSeason.value.isNotBlank()) {
                            selectSeason(_selectedSeason.value)
                        } else loadTeams()
                    }
                    SCREEN_MATCH -> currentGame?.let { loadMatch(it, keepSession = true) }
                    SCREEN_PREVIEW -> reloadPreview()
                    SCREEN_LINEUP -> reloadLineup()
                }
            } finally {
                delay(600) // 让刷新指示器可见一下，避免一闪而过
                _refreshing.value = false
            }
        }
    }

    /** 从后台回到前台：立即刷新当前页，不等 5 秒轮询的下一轮 */
    fun onResumeRefresh() {
        viewModelScope.launch {
            try {
                when (_screen.value) {
                    SCREEN_TODAY -> {
                        runCatching { daySchedules(todayDay) }.getOrNull()?.let { _schedules.value = it }
                    }
                    SCREEN_HISTORY -> when (historyQuery.first) {
                        1 -> loadHistoryByRound(historyQuery.second.toIntOrNull() ?: 13)
                        else -> if (historyQuery.second.isNotBlank()) loadHistoryByDate(historyQuery.second)
                    }
                    SCREEN_TEAMS -> {
                        if (_selectedTeam.value != null && _selectedSeason.value.isNotBlank()) {
                            selectSeason(_selectedSeason.value)
                        } else loadTeams()
                    }
                    SCREEN_MATCH -> currentGame?.let { loadMatch(it, keepSession = true) }
                    SCREEN_LINEUP -> reloadLineup()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("CBA", "回前台刷新失败: ${e.message}")
            }
        }
    }

    /**
     * @param keepSession true = 下拉/回前台刷新当前比赛：重启轮询立刻取数，但不清空差分换人记录
     *                    也不回灌离线缓存；false = 首次进入比赛，重建状态与快照基线
     */
    fun loadMatch(game: ScheduleGame, keepSession: Boolean = false) {
        pollJob?.cancel()
        currentGame = game
        if (_screen.value != SCREEN_MATCH) matchFromScreen = _screen.value
        _screen.value = SCREEN_MATCH
        if (!keepSession) {
            // 进入新比赛：显式初始化为赛程快照，避免残留上一场比分/队名；
            // 清空上一场的 OnCourt 快照基线，首帧只建基线
            OnCourtDiff.reset(game.scheduleId)
            _state.value = MatchState(
                scheduleId = game.scheduleId,
                homeTeam = game.home, awayTeam = game.away,
                status = game.status,
                homeScore = game.homeScore, awayScore = game.awayScore,
            )
        }
        pollJob = viewModelScope.launch {
            if (!keepSession) {
                // 先灌入离线缓存的日志，断网也有内容。
                // 只写 logs：game.homeScore/awayScore 是进场瞬间的旧快照，
                // 写回比分会让下拉刷新时比分闪回旧值（如 18-21），比分只由轮询中的实时结果权威更新。
                val cached = withContext(Dispatchers.IO) {
                    runCatching { dao.logs(game.scheduleId) }.getOrDefault(emptyList())
                }.mapNotNull { runCatching {
                    LogParser.fromJson(JSONObject(it.json))
                }.getOrNull() }
                if (cached.isNotEmpty()) {
                    _state.value = _state.value.copy(
                        logs = cached.sortedWith(compareByDescending<LogEntry> { it.quarter }.thenBy { it.clock }),
                    )
                }
            }
            var bgLoaded = false
            var colorLoaded = false
            var firstRound = true
            // 官网事件流本地缓存：拉不到时保留上一份非空结果，避免日志在全量动作流与贝泰投篮流之间来回跳变
            var officialLogsCache = emptyList<LogEntry>()
            var lastEventsAt = 0L
            var finishedRounds = 0
            val newestFirst = compareByDescending<LogEntry> { it.quarter }.thenBy { it.clock }
            while (isActive) {
                val startedAt = System.currentTimeMillis()
                var roundOk = false
                try {
                    if (firstRound) _loading.value = true
                    val sid = game.scheduleId
                    coroutineScope {
                        // 官网 7 节事件单独节流：首次或距上次拉取超过 max(3s, 3倍轮询间隔) 才拉，绝不阻塞贝泰比分刷新
                        val needEvents = officialLogsCache.isEmpty() ||
                            startedAt - lastEventsAt >= maxOf(3000L, _pollMs.value * 3)
                        val eventJobs: List<kotlinx.coroutines.Deferred<List<JSONObject>>>? = if (needEvents) (1..7).map { q ->
                            async(Dispatchers.IO) {
                                runCatching { repo.events(sid, q) }.getOrDefault(emptyList<JSONObject>())
                            }
                        } else null

                        val colorJob = if (!colorLoaded) async(Dispatchers.IO) {
                            runCatching { repo.baseInfo(sid) }.getOrDefault(JSONObject())
                        } else null
                        val bgJob = if (!bgLoaded) async(Dispatchers.IO) {
                            runCatching { repo.background(sid) }.getOrNull()
                        } else null

                        // 比赛背景/颜色不阻塞比分：先发起，后面统一收尾 await
                        var newState = _state.value.copy(
                            scheduleId = sid,
                            homeTeam = game.home, awayTeam = game.away,
                            updatedAt = System.currentTimeMillis(),
                        )
                        var ok = false

                        if (useBeitai()) {
                            // 贝泰主数据立即并发拉取并优先写回比分/场上五人，不等官网 events
                            val sumJob = async(Dispatchers.IO) {
                                runCatching { repo.beitaiSummary(sid) }.getOrNull()
                            }
                            val liveJob = async(Dispatchers.IO) {
                                runCatching { repo.beitaiLiveGame(sid) }.getOrNull()
                            }
                            val pbpJob = async(Dispatchers.IO) {
                                runCatching { repo.beitaiPlayByPlay(sid) }.getOrDefault(emptyList())
                            }
                            val sum = sumJob.await()
                            val live = liveJob.await()
                            val pbp = pbpJob.await()
                            val pbpLogs = BeitaiParser.parsePlayByPlay(pbp, game.home)
                            val lastPbp = pbp.lastOrNull()
                            val pbpClock = lastPbp?.let {
                                it.optInt("QuarterNum", 1) to
                                    "%02d:%02d".format(it.optDouble("Minutes").toInt(), it.optDouble("Seconds").toInt())
                            }

                            // 第一阶段：先更新比分/状态/五人/统计（不等官网 events）
                            var s1 = newState
                            if (live != null) {
                                var st = BeitaiParser.normalizeStatus(live)
                                if (st == 1 && (pbp.isNotEmpty() || officialLogsCache.isNotEmpty())) st = 2
                                var q = pbpClock?.first ?: s1.quarter
                                var clk = pbpClock?.second ?: s1.clock
                                if (st == 4) { q = 4; clk = "00:00" }
                                s1 = s1.copy(
                                    status = st, homeScore = live.homeScore, awayScore = live.awayScore,
                                    quarter = q, clock = clk,
                                )
                            } else if (pbpClock != null) {
                                s1 = s1.copy(quarter = pbpClock.first, clock = pbpClock.second)
                            }
                            if (sum != null) {
                                val diffSubs = OnCourtDiff.diff(
                                    sid, sum.onCourtHome, sum.onCourtAway, s1.quarter, s1.clock,
                                )
                                val accSubs = (s1.courtSubstitutions + diffSubs).takeLast(120)
                                s1 = s1.copy(
                                    onCourtHome = sum.onCourtHome,
                                    onCourtAway = sum.onCourtAway,
                                    warnings = emptyList(),
                                    playerStats = sum.playerStats,
                                    teamCompare = sum.teamCompare,
                                    courtSubstitutions = accSubs,
                                    shotPoints = BeitaiParser.parseShotPoints(pbp, game.home),
                                    quarterTeamStats = sum.quarterTeamStats,
                                    quarterPlayerStats = sum.quarterPlayerStats,
                                )
                                if (diffSubs.isNotEmpty()) {
                                    Log.d("CBA_ONCOURT_DIFF", "sid=$sid 差分换人 ${diffSubs.size} 条: " +
                                        diffSubs.joinToString("; ") { "${it.text} Q${it.quarter} ${it.clock}" })
                                }
                            }
                            ok = sum != null || live != null
                            // 立即把比分/状态/五人/统计推到 UI，不等官网 events 与背景/队色
                            _state.value = s1

                            // 第二阶段：拉官网 events（若本轮需要）后补全全量动作流日志；拉不到沿用缓存或 pbp
                            val officialNow: List<LogEntry> = if (eventJobs != null) {
                                val all = eventJobs.flatMap { it.await() }
                                lastEventsAt = startedAt
                                LogParser.parseAll(all).first.also {
                                    if (it.isNotEmpty()) officialLogsCache = it
                                }
                            } else emptyList()
                            val effOfficial = officialNow.ifEmpty { officialLogsCache }
                            val logs = if (effOfficial.isNotEmpty()) effOfficial else pbpLogs
                            val merged = logs.sortedWith(newestFirst)
                            val qClock = when {
                                pbpClock != null -> pbpClock
                                effOfficial.isNotEmpty() -> effOfficial.last().let { it.quarter to it.clock }
                                else -> null
                            }
                            // 若贝泰 live 缺失，用最新日志时钟补节次；live 存在且 qClock 更新则优先 live/pbp 时间
                            newState = s1.copy(logs = merged)
                            if (live == null && qClock != null && s1.quarter <= qClock.first) {
                                newState = newState.copy(quarter = qClock.first, clock = qClock.second)
                            }
                            ok = ok || logs.isNotEmpty()
                        } else {
                            // 官网模式：boxscore 与 live 并发先回，events 节流拉取
                            val day = game.time.take(10)
                            val liveJob = async(Dispatchers.IO) {
                                runCatching { repo.liveGame(sid, day) }.getOrNull()
                            }
                            val boxJob = async(Dispatchers.IO) {
                                runCatching { repo.boxscore(sid) }.getOrNull()
                            }
                            val live = liveJob.await()
                            val box = boxJob.await()
                            // 第一阶段：官网比分与统计先回写，不等 7 节 events
                            var s1 = newState.copy(
                                shotPoints = emptyList(),
                                quarterTeamStats = emptyList(),
                                quarterPlayerStats = emptyList(),
                            )
                            if (live != null) {
                                s1 = s1.copy(
                                    status = live.status,
                                    homeScore = live.homeScore, awayScore = live.awayScore,
                                    quarter = live.quarter,
                                    clock = "%02d:%02d".format(live.minutes, live.seconds),
                                )
                            }
                            if (box != null) {
                                val oc0 = OnCourtTracker.buildOnCourt(box, officialLogsCache)
                                s1 = s1.copy(
                                    onCourtHome = oc0.home,
                                    onCourtAway = oc0.away,
                                    warnings = oc0.warnings,
                                    playerStats = OnCourtTracker.parsePlayerStats(box),
                                    teamCompare = buildTeamCompare(box),
                                )
                            }
                            _state.value = s1

                            // 第二阶段：合并官网 events 日志并基于全量日志重放五人
                            val officialNow: List<LogEntry> = if (eventJobs != null) {
                                val all = eventJobs.flatMap { it.await() }
                                lastEventsAt = startedAt
                                LogParser.parseAll(all).first.also {
                                    if (it.isNotEmpty()) officialLogsCache = it
                                }
                            } else emptyList()
                            val effOfficial = officialNow.ifEmpty { officialLogsCache }
                            val merged = effOfficial.sortedWith(newestFirst)
                            newState = s1.copy(
                                logs = merged,
                                quarter = if (live != null) s1.quarter else (effOfficial.lastOrNull()?.quarter ?: s1.quarter),
                                clock = if (live != null) s1.clock else (effOfficial.lastOrNull()?.clock ?: s1.clock),
                            )
                            if (box != null && effOfficial.isNotEmpty()) {
                                val oc = OnCourtTracker.buildOnCourt(box, effOfficial)
                                newState = newState.copy(
                                    onCourtHome = oc.home,
                                    onCourtAway = oc.away,
                                    warnings = oc.warnings,
                                )
                            }
                            ok = live != null || box != null || effOfficial.isNotEmpty()
                        }

                        if (colorJob != null) {
                            val info = colorJob.await()
                            val hc = info.optString("hostColor")
                            val ac = info.optString("guestColor")
                            if (hc.startsWith("#") || ac.startsWith("#")) {
                                newState = newState.copy(
                                    homeColor = if (hc.startsWith("#")) hc else newState.homeColor,
                                    awayColor = if (ac.startsWith("#")) ac else newState.awayColor,
                                )
                                colorLoaded = true
                            }
                        }

                        if (bgJob != null) {
                            val bg = bgJob.await()
                            if (bg != null) {
                                newState = newState.copy(
                                    background = bg,
                                    venue = bg.venue, roundCn = bg.roundCn,
                                )
                                withContext(Dispatchers.IO) {
                                    runCatching { dao.saveBackground(BackgroundEntity(sid, backgroundToJson(bg), System.currentTimeMillis())) }
                                }
                                bgLoaded = true
                            }
                        }

                        ensureActive()
                        _state.value = newState
                        roundOk = ok
                        if (newState.logs.isNotEmpty()) {
                            val entities = newState.logs.map { LogEntity(it.id, sid, LogParser.toJson(it).toString()) }
                            withContext(Dispatchers.IO) {
                                runCatching { dao.replaceLogs(sid, entities) }
                            }
                        }
                        // 三个关键源全失败才报错；平时偶发单接口抖动静默保留上一帧
                        _error.value = if (!ok) "刷新失败：网络异常" else null
                    }
                    firstRound = false
                } catch (e: CancellationException) {
                    // 切换比赛/退出时 cancel() 轮询属于正常控制流，不是故障
                    throw e
                } catch (e: Exception) {
                    _error.value = "刷新失败: ${e.message}"
                } finally {
                    if (firstRound && isActive) _loading.value = false
                }
                // 已结束比赛不做永久轮询（下拉刷新/回前台刷新已结束场次时会走到这里）：
                // 连续 2 轮确认 status==4 后退出循环，避免每 1~2s 空拉 200KB+ 的 summary
                finishedRounds = if (_state.value.status == 4 && roundOk) finishedRounds + 1 else 0
                if (finishedRounds >= 2) {
                    Log.d("CBA_POLL", "sid=${game.scheduleId} 连续两轮确认已结束，停止轮询")
                    break
                }
                // 扣除请求耗时，保证真实轮询周期（1 秒档也允许短间隔，不再有 500ms 硬下限）
                delay((_pollMs.value - (System.currentTimeMillis() - startedAt)).coerceAtLeast(100L))
            }
        }
    }

    /** 官网模式球队对比：从双方技术统计汇总 */
    private fun buildTeamCompare(box: JSONObject): List<TeamCompare> {
        fun sum(arr: JSONArray?, key: String): Int {
            if (arr == null) return 0
            var t = 0
            for (i in 0 until arr.length()) t += arr.getJSONObject(i).optInt(key)
            return t
        }
        val h = box.optJSONArray("homeCounts")
        val a = box.optJSONArray("visitingCounts")
        fun pct(made: Int, att: Int) = if (att > 0) "${(made * 100f / att).toInt()}%" else "—"
        val hfg = sum(h, "fieldGoals") to sum(h, "fieldGoalsAttempted")
        val afg = sum(a, "fieldGoals") to sum(a, "fieldGoalsAttempted")
        val htp = sum(h, "threePointGoals") to sum(h, "threePointAttempted")
        val atp = sum(a, "threePointGoals") to sum(a, "threePointAttempted")
        return listOf(
            TeamCompare("得分", sum(h, "points").toString(), sum(a, "points").toString()),
            TeamCompare("投篮命中率", pct(hfg.first, hfg.second), pct(afg.first, afg.second)),
            TeamCompare("三分命中率", pct(htp.first, htp.second), pct(atp.first, atp.second)),
            TeamCompare("篮板", sum(h, "rebounds").toString(), sum(a, "rebounds").toString()),
            TeamCompare("助攻", sum(h, "assists").toString(), sum(a, "assists").toString()),
            TeamCompare("失误", sum(h, "turnovers").toString(), sum(a, "turnovers").toString()),
        )
    }

    fun visibleLogs(): List<LogEntry> {
        val c = _categoryFilter.value
        val s = _sideFilter.value
        return _state.value.logs.filter {
            (c == null || it.category == c) && (s == null || it.side == s)
        }
    }

    override fun onCleared() {
        pollJob?.cancel()
        schedulePollJob?.cancel()
        previewJob?.cancel()
        previewDetailJob?.cancel()
        super.onCleared()
    }
}

/** BackgroundCard 的 JSON 序列化（Room 缓存用） */
private fun backgroundToJson(b: BackgroundCard): String = JSONObject().apply {
    put("venue", b.venue); put("roundCn", b.roundCn); put("phase", b.phase); put("matchDate", b.matchDate)
    put("homeCoach", b.homeCoach); put("awayCoach", b.awayCoach)
    put("homeCoachEn", b.homeCoachEn); put("awayCoachEn", b.awayCoachEn)
    put("h2h", b.h2h); put("homeRank", b.homeRank); put("awayRank", b.awayRank)
    put("homeRecord", b.homeRecord); put("awayRecord", b.awayRecord)
    put("homeRecent", JSONArray(b.homeRecent)); put("awayRecent", JSONArray(b.awayRecent))
    put("homeNext", JSONArray(b.homeNext)); put("awayNext", JSONArray(b.awayNext))
}.toString()
