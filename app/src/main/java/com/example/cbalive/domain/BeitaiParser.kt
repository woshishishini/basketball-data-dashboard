package com.example.cbalive.domain

import com.example.cbalive.data.CourtPlayer
import com.example.cbalive.data.LogCategory
import com.example.cbalive.data.LogEntry
import com.example.cbalive.data.PlayerStat
import com.example.cbalive.data.QuarterPlayerStat
import com.example.cbalive.data.QuarterTeamStat
import com.example.cbalive.data.ScheduleGame
import com.example.cbalive.data.ShotPoint
import com.example.cbalive.data.TeamCompare
import org.json.JSONArray
import org.json.JSONObject

/** 贝泰 get_cba_matchs 单场（全赛季一份 JSON，明文） */
data class BeitaiMatch(
    val scheduleId: Long,
    val home: String,
    val away: String,
    val homeId: Long,
    val awayId: Long,
    val time: String,
    val round: Int,
    val status: Int,
    val homeScore: Int,
    val awayScore: Int,
    /** 赛事类型：1=常规赛（默认），2=季后赛，3=季前赛/杯赛，4=全明星（DLL SQL 实证）。场均/连胜按常规赛口径 */
    val scheduleTypeId: Int = 1,
)

/**
 * 贝泰公网数据解析。
 * 接口来自 BasketballController 的 ApiDownload.dll 写死地址，实测全部 HTTP 200：
 *  - get_cba_matchs?source=CDV      全赛季 490 场赛程 + 比分 + 状态
 *  - summary?scheduleid={id}&source=CDV  球员统计 + OnCourt 真值 + 球队统计
 *  - playbyplay?scheduleid={id}&source=CDV  投篮/罚球事件（仅此 4 类，不含换人/犯规/暂停）
 * 注意：source=CDV 必带，否则只返回 {"CONTEXT_PATH":"/beitai"}。
 */
object BeitaiParser {

    fun parseMatch(o: JSONObject): BeitaiMatch {
        fun scoreOrZero(k: String) = if (o.isNull(k)) 0 else o.optInt(k)
        return BeitaiMatch(
            scheduleId = o.optLong("ScheduleID"),
            home = o.optString("HomeTeamName"),
            away = o.optString("VisitingTeamName"),
            homeId = o.optLong("HomeTeamID"),
            awayId = o.optLong("VisitingTeamID"),
            time = o.optString("MatchGTM8Time"),
            round = o.optInt("Round"),
            status = o.optInt("Status"),
            homeScore = scoreOrZero("HomeTeamScore"),
            awayScore = scoreOrZero("VisitingTeamScore"),
            scheduleTypeId = if (o.isNull("ScheduleTypeID")) 1 else o.optInt("ScheduleTypeID", 1),
        )
    }

    /** 贝泰状态码归一到 App 口径：1=未开始 2=进行中 4=已结束 */
    fun normalizeStatus(m: BeitaiMatch): Int = when {
        m.status == 4 -> 4
        m.status == 2 || m.status == 3 -> 2
        m.homeScore > 0 || m.awayScore > 0 -> 2
        else -> 1
    }

    fun toScheduleGame(m: BeitaiMatch) = ScheduleGame(
        scheduleId = m.scheduleId,
        home = m.home, away = m.away,
        time = m.time, round = m.round, status = normalizeStatus(m),
        homeScore = m.homeScore, awayScore = m.awayScore,
    )

    data class SummaryResult(
        val playerStats: List<PlayerStat>,
        val onCourtHome: List<CourtPlayer>,
        val onCourtAway: List<CourtPlayer>,
        val teamCompare: List<TeamCompare>,
        val quarterTeamStats: List<QuarterTeamStat> = emptyList(),
        val quarterPlayerStats: List<QuarterPlayerStat> = emptyList(),
    )

    private data class ParsedPlayer(val stat: PlayerStat, val onCourt: Boolean, val fouls: Int)

    fun parseSummary(s: JSONObject): SummaryResult {
        fun arr(k: String): JSONArray = s.optJSONArray(k) ?: JSONArray()
        val home = parsePlayers(arr("livePlayerStatH"), 1)
        val away = parsePlayers(arr("livePlayerStatV"), 2)
        return SummaryResult(
            playerStats = home.map { it.stat } + away.map { it.stat },
            // OnCourt 是贝泰直接给出的场上真值，无需再从换人事件推导，也不再有"存疑橙色球员"
            onCourtHome = home.filter { it.onCourt }.map {
                CourtPlayer(it.stat.name, it.stat.number, it.stat.playerId, it.stat.points, it.fouls)
            },
            onCourtAway = away.filter { it.onCourt }.map {
                CourtPlayer(it.stat.name, it.stat.number, it.stat.playerId, it.stat.points, it.fouls)
            },
            teamCompare = parseTeamCompare(arr("liveTeamStats")),
            quarterTeamStats = parseQuarterTeamStats(arr("liveTeamQuarterStats")),
            quarterPlayerStats = parseQuarterPlayerStats(arr("livePlayerQuarterStatH"), 1) +
                parseQuarterPlayerStats(arr("livePlayerQuarterStatV"), 2),
        )
    }

    /** liveTeamQuarterStats：每队每节一条，Type=1 主 / 2 客 */
    private fun parseQuarterTeamStats(arr: JSONArray): List<QuarterTeamStat> =
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val q = o.optInt("Quarter")
            val side = when (o.optInt("Type")) { 1 -> 1; 2 -> 2; else -> return@mapNotNull null }
            if (q <= 0) return@mapNotNull null
            QuarterTeamStat(
                quarter = q,
                side = side,
                points = o.optInt("Points"),
                rebounds = o.optInt("Rebounds"),
                assists = o.optInt("Assists"),
                fgMade = o.optInt("FieldGoals"),
                fgAttempt = o.optInt("FieldGoalsAttempted"),
                tpMade = o.optInt("ThreePointGoals"),
                tpAttempt = o.optInt("ThreePointAttempted"),
                ftMade = o.optInt("FreeThrows"),
                ftAttempt = o.optInt("FreeThrowsAttempted"),
                steals = o.optInt("Steals"),
                blocks = o.optInt("Blocked"),
                turnovers = o.optInt("Turnovers"),
                fouls = o.optInt("PersonalFouls"),
                fastBreakPoints = o.optInt("FastBreakPoints"),
                secondChancePoints = o.optInt("SecondChancePoints"),
                pointsOffTurnovers = o.optInt("PointsOffTurnovers"),
                biggestLead = o.optInt("BiggestLead"),
            )
        }

    /** livePlayerQuarterStatH/V：每人每节一条 */
    private fun parseQuarterPlayerStats(arr: JSONArray, side: Int): List<QuarterPlayerStat> =
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("CNAlias").ifBlank { o.optString("CNName") }
            val q = o.optInt("Quarter")
            if (name.isBlank() || name.equals("null", true) || name.contains("团队") || q <= 0) return@mapNotNull null
            val totalSec = o.optInt("Seconds")
            val mm = totalSec / 60
            val ss = totalSec % 60
            QuarterPlayerStat(
                quarter = q,
                side = side,
                name = name,
                number = o.optString("Number"),
                playerId = o.optLong("PlayerID", 0L).takeIf { it != 0L },
                minutes = if (totalSec > 0) "%02d:%02d".format(mm, ss) else "",
                points = o.optInt("Points"),
                rebounds = o.optInt("Rebounds"),
                assists = o.optInt("Assists"),
                steals = o.optInt("Steals"),
                blocks = o.optInt("Blocked"),
                turnovers = o.optInt("Turnovers"),
                fgMade = o.optInt("FieldGoals"),
                fgAttempt = o.optInt("FieldGoalsAttempted"),
                tpMade = o.optInt("ThreePointGoals"),
                tpAttempt = o.optInt("ThreePointAttempted"),
                ftMade = o.optInt("FreeThrows"),
                ftAttempt = o.optInt("FreeThrowsAttempted"),
                plusMinus = o.optInt("PlusMinus"),
            )
        }

    /**
     * playbyplay 投篮坐标 → 投篮点位图数据。
     * 只取 EventTypeID 3/4（投篮命中/不中）；EventTypeID 1/2 为罚球，坐标恒为 (1,1)，必须排除。
     * 坐标系：原点=篮筐中心，X 左右（约 -25..25），Y 向前（0..38），三分线半径约 22.5。
     */
    fun parseShotPoints(events: List<JSONObject>, homeName: String): List<ShotPoint> =
        events.mapNotNull { o ->
            val type = o.optInt("EventTypeID")
            if (type != 3 && type != 4) return@mapNotNull null
            val x = o.optDouble("ShotCoordX", Double.NaN)
            val y = o.optDouble("ShotCoordY", Double.NaN)
            if (x.isNaN() || y.isNaN() || x == 1.0 && y == 1.0) return@mapNotNull null
            val name = o.optString("CNAlias").ifBlank { o.optString("FirstName") }
            ShotPoint(
                side = if (o.optString("TeamCNAlias") == homeName) 1 else 2,
                quarter = o.optInt("QuarterNum", 1),
                x = x,
                y = y,
                made = type == 3,
                pointsType = o.optInt("PointsType"),
                player = name,
            )
        }

    /** 解析球员整场统计 */
    private fun parsePlayers(arr: JSONArray, side: Int): List<ParsedPlayer> =
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("CNAlias").ifBlank { o.optString("CNName") }
            val pid = o.optLong("PlayerID", 0L).takeIf { it != 0L }
            if (name.isBlank() || name.equals("null", true) || pid == null) return@mapNotNull null
            val totalSec = o.optInt("Seconds")
            val mm = totalSec / 60
            val ss = totalSec % 60
            ParsedPlayer(
                stat = PlayerStat(
                    side = side,
                    name = name,
                    number = o.optString("Number"),
                    playerId = pid,
                    points = o.optInt("Points"),
                    rebounds = o.optInt("Rebounds"),
                    assists = o.optInt("Assists"),
                    steals = o.optInt("Steals"),
                    blocks = o.optInt("Blocked"),
                    turnovers = o.optInt("Turnovers"),
                    fgMade = o.optInt("FieldGoals"),
                    fgAttempt = o.optInt("FieldGoalsAttempted"),
                    tpMade = o.optInt("ThreePointGoals"),
                    tpAttempt = o.optInt("ThreePointAttempted"),
                    ftMade = o.optInt("FreeThrows"),
                    ftAttempt = o.optInt("FreeThrowsAttempted"),
                    plusMinus = o.optInt("PlusMinus"),
                    minutes = if (totalSec > 0) "%02d:%02d".format(mm, ss) else "",
                ),
                onCourt = o.optInt("OnCourt") == 1,
                fouls = o.optInt("PersonalFouls"),
            )
        }

    private fun parseTeamCompare(arr: JSONArray): List<TeamCompare> {
        val byType = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .associateBy { it.optInt("Type") }
        val h = byType[1] ?: return emptyList()
        val a = byType[2] ?: return emptyList()
        fun pct(o: JSONObject, k: String): String {
            val v = o.optDouble(k, -1.0)
            return if (v >= 0) "${(v * 100).toInt()}%" else "—"
        }
        fun row(label: String, key: String) = TeamCompare(
            label, h.optInt(key).toString(), a.optInt(key).toString()
        )
        return listOf(
            TeamCompare("得分", h.optInt("Points").toString(), a.optInt("Points").toString()),
            TeamCompare("投篮命中率", pct(h, "FieldGoalsPercentage"), pct(a, "FieldGoalsPercentage")),
            TeamCompare("三分命中率", pct(h, "ThreePointPercentage"), pct(a, "ThreePointPercentage")),
            TeamCompare("罚球命中率", pct(h, "FreeThrowsPercentage"), pct(a, "FreeThrowsPercentage")),
            row("篮板", "Rebounds"),
            row("助攻", "Assists"),
            row("失误", "Turnovers"),
            row("抢断", "Steals"),
            row("盖帽", "Blocked"),
            row("犯规", "PersonalFouls"),
            row("快攻得分", "FastBreakPoints"),
            row("二次进攻", "SecondChancePoints"),
            row("失误得分", "PointsOffTurnovers"),
            row("最大领先", "BiggestLead"),
        )
    }

    /**
     * 贝泰 playbyplay 事件 → 日志。
     * EventTypeID：1=罚球命中 2=罚球不中 3=投篮命中 4=投篮不中；PointsType=1/2/3 分。
     * 只覆盖投篮/罚球，换人/犯规/暂停/跳球仍由官网 events 提供（见 MainViewModel）。
     */
    fun parsePlayByPlay(events: List<JSONObject>, homeName: String): List<LogEntry> =
        events.mapNotNull { o ->
            val q = o.optInt("QuarterNum", 1)
            val mm = o.optDouble("Minutes").toInt()
            val ss = o.optDouble("Seconds").toInt()
            val clock = "%02d:%02d".format(mm, ss)
            val type = o.optInt("EventTypeID")
            val ptsType = o.optInt("PointsType")
            val side = if (o.optString("TeamCNAlias") == homeName) 1 else 2
            val name = o.optString("CNAlias").ifBlank { o.optString("FirstName") }
            val desc = o.optString("CNDescription")
            val made = type == 1 || type == 3
            val kind = when {
                type == 1 || type == 2 -> "罚球"
                ptsType == 3 -> "三分"
                else -> "投篮"
            }
            val text = listOf(name, "$kind${desc}").filter { it.isNotBlank() }.joinToString(" ")
            val seq = o.optInt("SequenceNum")
            LogEntry(
                id = "bt-$q-$mm-$ss-$seq",
                quarter = q,
                clock = clock,
                category = if (made) LogCategory.SCORE else LogCategory.OTHER,
                text = text,
                homeScore = o.optInt("HomeScore"),
                awayScore = o.optInt("VisitorScore"),
                points = if (made) ptsType.coerceIn(1, 3) else null,
                side = side,
            )
        }
}
