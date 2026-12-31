package com.example.cbalive.data

/** 赛场日志条目 —— 整个 App 的核心数据单元 */
data class LogEntry(
    val id: String,              // 去重键：节-分-秒-文本前20字
    val quarter: Int,
    val clock: String,           // "09:42"
    val category: LogCategory,
    val text: String,            // 官网原始中文播报
    val homeScore: Int,
    val awayScore: Int,
    val points: Int? = null,     // 得分事件的 1/2/3
    val substitutionIn: String? = null,
    val substitutionOut: String? = null,
    val players: List<String> = emptyList(),
    val side: Int = 1,           // 1=主队 2=客队
    val warning: String? = null, // 需人工核对的标记
)

enum class LogCategory {
    SCORE, SUBSTITUTION, FOUL, TIMEOUT, TIPOFF, OTHER
}

/** 场上球员（五人卡用） */
data class CourtPlayer(
    val name: String,
    val number: String = "",
    val playerId: Long? = null,
    val points: Int = 0,
    val fouls: Int = 0,
    val uncertain: Boolean = false, // 推导存疑，需人工核对
)

/** 球员单场技术统计（统计页用） */
data class PlayerStat(
    val side: Int,               // 1=主 2=客
    val name: String,
    val number: String = "",
    val playerId: Long? = null,
    val points: Int = 0,
    val rebounds: Int = 0,
    val assists: Int = 0,
    val steals: Int = 0,
    val blocks: Int = 0,
    val turnovers: Int = 0,
    val fgMade: Int = 0,
    val fgAttempt: Int = 0,
    val tpMade: Int = 0,
    val tpAttempt: Int = 0,
    val ftMade: Int = 0,
    val ftAttempt: Int = 0,
    val plusMinus: Int = 0,
    val minutes: String = "",
)

/** 球队单场对比数据（统计页用） */
data class TeamCompare(
    val label: String,           // 指标名，如"投篮命中率"
    val home: String,
    val away: String,
)

/** 贝泰 playbyplay 投篮坐标点（原点=篮筐中心，X 左右，Y 向前，单位约米） */
data class ShotPoint(
    val side: Int,               // 1=主 2=客
    val quarter: Int,
    val x: Double,
    val y: Double,
    val made: Boolean,
    val pointsType: Int,         // 2 / 3 分
    val player: String = "",
)

/** 贝泰 summary 球队分节统计 */
data class QuarterTeamStat(
    val quarter: Int,
    val side: Int,               // 1=主 2=客
    val points: Int = 0,
    val rebounds: Int = 0,
    val assists: Int = 0,
    val fgMade: Int = 0,
    val fgAttempt: Int = 0,
    val tpMade: Int = 0,
    val tpAttempt: Int = 0,
    val ftMade: Int = 0,
    val ftAttempt: Int = 0,
    val steals: Int = 0,
    val blocks: Int = 0,
    val turnovers: Int = 0,
    val fouls: Int = 0,
    val fastBreakPoints: Int = 0,
    val secondChancePoints: Int = 0,
    val pointsOffTurnovers: Int = 0,
    val biggestLead: Int = 0,
)

/** 贝泰 summary 球员分节统计 */
data class QuarterPlayerStat(
    val quarter: Int,
    val side: Int,               // 1=主 2=客
    val name: String,
    val number: String = "",
    val playerId: Long? = null,
    val minutes: String = "",
    val points: Int = 0,
    val rebounds: Int = 0,
    val assists: Int = 0,
    val steals: Int = 0,
    val blocks: Int = 0,
    val turnovers: Int = 0,
    val fgMade: Int = 0,
    val fgAttempt: Int = 0,
    val tpMade: Int = 0,
    val tpAttempt: Int = 0,
    val ftMade: Int = 0,
    val ftAttempt: Int = 0,
    val plusMinus: Int = 0,
) {
    /** 转为单场统计结构，直接复用球员统计表与表头排序 */
    fun toPlayerStat() = PlayerStat(
        side = side, name = name, number = number, playerId = playerId,
        points = points, rebounds = rebounds, assists = assists,
        steals = steals, blocks = blocks, turnovers = turnovers,
        fgMade = fgMade, fgAttempt = fgAttempt, tpMade = tpMade, tpAttempt = tpAttempt,
        ftMade = ftMade, ftAttempt = ftAttempt, plusMinus = plusMinus, minutes = minutes,
    )
}

/** 赛前背景卡（贝泰资源库 prematch XML） */
data class BackgroundCard(
    val venue: String = "",
    val roundCn: String = "",
    val phase: String = "",
    val matchDate: String = "",
    val homeCoach: String = "",
    val awayCoach: String = "",
    val homeCoachEn: String = "",
    val awayCoachEn: String = "",
    val h2h: String = "",        // 历史交锋摘要
    val homeRank: String = "",
    val awayRank: String = "",
    val homeRecord: String = "", // 总/主/客战绩
    val awayRecord: String = "",
    val homeRecent: List<String> = emptyList(), // 近 5 场（含比分胜负）
    val awayRecent: List<String> = emptyList(),
    val homeNext: List<String> = emptyList(),   // 未来 5 场赛程
    val awayNext: List<String> = emptyList(),
)

/** 球队教练信息（官网 /api/teams/{teamId}） */
data class CoachInfo(
    val name: String = "",
    val enName: String = "",
    val assistants: String = "",
    val coachId: Long = 0L,
    val picUrl: String = "",     // 官网与贝泰均无教练照片，留空
)

/** 比赛状态：比分条 + 场上五人 + 日志流 + 统计 */
data class MatchState(
    val scheduleId: Long = 0,
    val homeTeam: String = "",
    val awayTeam: String = "",
    val homeScore: Int = 0,
    val awayScore: Int = 0,
    val homeColor: String = "",      // 球衣色 #RRGGBB，来自 baseInfo.hostColor；空则回退主红客蓝
    val awayColor: String = "",      // 球衣色 #RRGGBB，来自 baseInfo.guestColor
    val quarter: Int = 1,
    val clock: String = "10:00",
    val status: Int = 0,         // 0=未开始 2=进行中 4=结束
    val venue: String = "",
    val roundCn: String = "",
    val logs: List<LogEntry> = emptyList(),
    /** 贝泰模式：由 OnCourt 连续快照差分得到的换上换下（按产生顺序，最新在末尾） */
    val courtSubstitutions: List<LogEntry> = emptyList(),
    val onCourtHome: List<CourtPlayer> = emptyList(),
    val onCourtAway: List<CourtPlayer> = emptyList(),
    val playerStats: List<PlayerStat> = emptyList(),
    val teamCompare: List<TeamCompare> = emptyList(),
    /** 贝泰专属：投篮坐标点 / 分节统计（官网模式为空） */
    val shotPoints: List<ShotPoint> = emptyList(),
    val quarterTeamStats: List<QuarterTeamStat> = emptyList(),
    val quarterPlayerStats: List<QuarterPlayerStat> = emptyList(),
    val background: BackgroundCard = BackgroundCard(),
    val warnings: List<String> = emptyList(),
    val updatedAt: Long = 0L,
)

/** 按轮次的比赛索引（来自贝泰资源库） */
data class RoundGame(
    val scheduleId: Long,
    val home: String,
    val away: String,
    val time: String,
    val venue: String = "",
    val coaches: List<String> = emptyList(),
)

/** 赛程条目（官网 schedules/day） */
data class ScheduleGame(
    val scheduleId: Long,
    val home: String,
    val away: String,
    val time: String,
    val round: Int,
    val status: Int,
    val homeScore: Int = 0,
    val awayScore: Int = 0,
    val quarter: Int = 1,
    val minutes: Int = 0,
    val seconds: Int = 0,
)

/** 赛前前瞻内容块：段落 or 三列对比表 */
sealed class PreviewBlock {
    data class Paragraph(val text: String) : PreviewBlock()
    /** 三列表：主队值 | 指标 | 客队值 */
    data class CompareTable(
        val title: String,
        val homeName: String,
        val awayName: String,
        val rows: List<Row>,
    ) : PreviewBlock() {
        data class Row(val homeValue: String, val label: String, val awayValue: String)
    }
}

/** 赛前前瞻文章（官网 portal-server 新闻，明文） */
data class MatchPreview(
    val id: String,
    val title: String,
    val publishDate: String,
    val origin: String,
    val url: String,
    val text: String,                    // 纯文本，供卡片摘要用
    val blocks: List<PreviewBlock> = emptyList(),  // 结构化正文，供全文弹窗排版
)

/** 赛前前瞻 · 结构化版面（贝泰 prematch XML + 官网数据前瞻文章 + 贝泰近期 summary） */
data class PreviewInsight(
    val scheduleId: Long,
    val homeTeam: String,
    val awayTeam: String,
    val homeLogo: String = "",
    val awayLogo: String = "",
    val seasonLabel: String = "",       // 2026-2027
    val phase: String = "",             // 常规赛
    val roundCn: String = "",           // 第十九轮
    val roundNo: Int = 0,
    val dateShort: String = "",         // 12-28
    val dateLong: String = "",          // 12月28日 周一
    val timeText: String = "",          // 19:35 开赛
    val venue: String = "",
    val homeRank: Int = 0,
    val awayRank: Int = 0,
    val homeWins: Int = 0,
    val homeLosses: Int = 0,
    val awayWins: Int = 0,
    val awayLosses: Int = 0,
    val seasonGames: Int = 0,
    val homeStreak: String = "",        // "4 连胜" / "2 连败"，空=无已结束比赛
    val awayStreak: String = "",
    val h2hTotal: PreviewH2H? = null,
    val h2hLastSeason: PreviewH2H? = null,
    val h2hSeason: PreviewH2H? = null,               // 本赛季已结束的交手汇总（主队视角）
    val h2hSeasonGames: List<PreviewH2HGame> = emptyList(), // 本赛季逐场交手记录（时间正序）
    val seasonCompare: List<PreviewCompareRow> = emptyList(),
    val last5Compare: List<PreviewCompareRow> = emptyList(),
    val last5Note: String = "",
    val homeStars: List<PreviewStar> = emptyList(),
    val awayStars: List<PreviewStar> = emptyList(),
    val starsFromXml: Boolean = false,
    val homeLastGame: PreviewLastGame? = null,
    val awayLastGame: PreviewLastGame? = null,
    val homeAbsent: List<PreviewAbsent> = emptyList(),
    val awayAbsent: List<PreviewAbsent> = emptyList(),
    val milestones: List<PreviewMilestone> = emptyList(),
    val focus: PlayerFocus? = null,               // 官网 /api/player/focus 焦点球员
    val roster: List<RosterPlayer> = emptyList(), // 本场两队大名单，供球员资料卡显示完整资料
    val articleTitle: String = "",
)

/** 官网焦点球员（/api/player/focus；赛前=赛季场均，赛后=单场数据） */
data class FocusPlayer(
    val name: String,
    val number: String,
    val position: String,
    val logo: String = "",
    val points: String = "",
    val rebounds: String = "",
    val assists: String = "",
    val steals: String = "",
    val blocks: String = "",
    val playerId: Long = 0L,      // 官网大名单 playerId，用于进入球员资料卡加载生涯数据
)

data class PlayerFocus(
    val home: FocusPlayer? = null,
    val away: FocusPlayer? = null,
)

/** 官网「上场球员」名单状态（cba-task.reee.cn /player-play） */
enum class LineupState {
    READY,          // 两队上场名单已发布
    TOO_EARLY,      // 距开赛 > 60 分钟，官网不开放名单
    NOT_UPLOADED,   // 已开放但尚未上传
    FAILED,         // 请求失败
}

/** 名单中的球员条目：playList 为上场球员，unPlayList 为未进入名单球员 */
data class LineupPlayer(
    val id: Long = 0,            // 官网球员行 id（雪花，用于匹配大名单 RosterPlayer.rowId）
    val name: String = "",       // 官网原始字段，如 "4号 李均铸"
    val number: String = "",
    val img: String = "",
    val status: String = "",
    val illness: String = "",
    val isHomeMarker: Boolean = false, // 官网 hj 标记
) {
    /** 去掉号码前缀后的纯姓名 */
    val displayName: String get() = name.substringAfter(" ").ifBlank { name }
}

data class TeamLineup(
    val teamFullName: String = "",
    val players: List<LineupPlayer> = emptyList(),
    val unplayPlayers: List<LineupPlayer> = emptyList(),
)

/** 某场比赛两队的赛前上场球员名单 */
data class PlayerLineup(
    val scheduleId: Long,
    val state: LineupState = LineupState.NOT_UPLOADED,
    val home: TeamLineup = TeamLineup(),
    val away: TeamLineup = TeamLineup(),
    val tip: String = "",
) {
    val isReady: Boolean get() = state == LineupState.READY &&
        (home.players.isNotEmpty() || away.players.isNotEmpty())
}

/** 历史交锋一行：主队胜/负（负=客队胜） */
data class PreviewH2H(
    val label: String,
    val note: String,
    val homeWins: Int,
    val homeLosses: Int,
    val total: Int = homeWins + homeLosses,
)

/** 本赛季一次交手（胜负/比分均为前瞻主队视角；isHome=该场主队是否主场；typeId: 1=常规赛 2=季后赛） */
data class PreviewH2HGame(
    val date: String,            // 10-09
    val isHome: Boolean,
    val opponent: String,
    val scoreFor: Int,
    val scoreAgainst: Int,
    val typeId: Int = 1,
) {
    val win: Boolean get() = scoreFor > scoreAgainst
    val typeLabel: String get() = if (typeId == 2) "季后赛" else "常规赛"
    val margin: Int get() = kotlin.math.abs(scoreFor - scoreAgainst)
}

/** 对比行：主队值 | 指标 | 客队值（"13胜 5负" / "91.3" / "46.9%"） */
data class PreviewCompareRow(val label: String, val home: String, val away: String)

/** 核心球员赛季场均（来源：前瞻文章，缺失时用贝泰 XML 兜底） */
data class PreviewStar(
    val name: String,
    val games: Int,
    val minutes: String,
    val points: String,
    val rebounds: String,
    val assists: String,
)

/** 上一场表现 */
data class PreviewLastGame(
    val team: String,
    val date: String,            // 12-25
    val isAway: Boolean,
    val opponent: String,
    val scoreFor: Int,
    val scoreAgainst: Int,
    val players: List<PreviewLastPlayer> = emptyList(),
) {
    val win: Boolean get() = scoreFor > scoreAgainst
    val margin: Int get() = kotlin.math.abs(scoreFor - scoreAgainst)
}

data class PreviewLastPlayer(
    val name: String,
    val number: String,
    val minutes: String,
    val points: Int,
    val rebounds: Int,
    val assists: Int,
    val steals: Int,
    val blocks: Int,
    val fgMade: Int,
    val fgAttempt: Int,
    val picUrl: String = "",      // 官网大名单头像（/api/schedules/getPlayersByScheduleId）
    val playerId: Long = 0L,      // 官网 playerId，用于进入球员资料卡加载生涯数据
)

/** 近期缺阵：赛季轮换球员（场均 ≥15 分钟）连续 N 场 0 出场（出场记录推断，非官方伤情） */
data class PreviewAbsent(
    val name: String,
    val number: String,
    val games: Int,
    val minutesAvg: Double,
    val pointsAvg: Double,
    val reboundsAvg: Double,
    val assistsAvg: Double,
    val streak: Int,
)

/** 里程碑：生涯数据 + 历史排名 + 距前一名差距 */
data class PreviewMilestone(
    val who: String,
    val stat: String,       // 助攻 / 得分 / 篮板 / 抢断 / 盖帽
    val value: String,      // "2837 次"
    val rank: Int,
    val tied: Boolean,      // 并列
    val gap: String,        // "距第 2 差 177 次"，无则空
)

/** 球队条目（官网 teams/teamList） */
data class TeamInfo(
    val teamId: Long,
    val name: String,
    val logo: String = "",
)

/** 球队赛季排名（官网 /api/teams/seasons/{season}/standings） */
data class TeamStanding(
    val rank: Int = 0,
    val teamId: Long = 0,
    val name: String = "",
    val logo: String = "",
    val games: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val winRate: String = "",
    val points: Int = 0,          // 积分：胜 2 分 / 负 1 分
    val avgPoints: String = "",
    val avgLossPoints: String = "",
    val winLossRate: String = "",
    val hostRecord: String = "",
    val guestRecord: String = "",
    val last10: String = "",
    val streak: Int = 0,          // 连续场数
    val streakType: Int = 0,      // 1=连胜 2=连负
)

/** 赛季选项（官网 com-code-tables/getPlayerSeason） */
data class SeasonOption(
    val key: String,
    val value: String,
    val isDefault: Int = 0,
)

/** 球队球员花名册（官网 teams/{id}/seasons/{season}/players） */
data class RosterPlayer(
    val playerId: Long,
    val name: String,
    val number: String = "",
    val position: String = "",
    val height: Int = 0,
    val weight: Int = 0,
    val age: Int = 0,
    val birthday: String = "",
    val nationality: String = "",
    val isCaptain: Boolean = false,
    val isInjury: Boolean = false,
    val isForeign: Boolean = false,
    val picUrl: String = "",
    val rowId: Long = 0,          // 官网行 id（雪花，与 player-play 的 id 同源）
)

/** 球员生涯赛季数据（官网 player-base-list，countRanger=0 总计） */
data class PlayerSeasonStat(
    val season: Int = 0,
    val team: String = "",
    val games: Int = 0,
    val starts: Int = 0,
    val points: Double = 0.0,
    val rebounds: Double = 0.0,
    val assists: Double = 0.0,
    val steals: Double = 0.0,
    val blocks: Double = 0.0,
    val fgPct: String = "",
    val tpPct: String = "",
    val ftPct: String = "",
    val minutes: Double = 0.0,
)

/** 页面导航：0=今日比赛 1=历史查询 2=球队查询 3=比赛详情 4=球员资料卡 5=赛前前瞻 */
const val SCREEN_TODAY = 0
const val SCREEN_HISTORY = 1
const val SCREEN_TEAMS = 2
const val SCREEN_MATCH = 3
const val SCREEN_PLAYER = 4
const val SCREEN_PREVIEW = 5
const val SCREEN_LINEUP = 6
