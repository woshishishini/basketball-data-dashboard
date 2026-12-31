package com.example.cbalive.data

import com.example.cbalive.domain.BeitaiMatch
import com.example.cbalive.domain.BeitaiParser
import com.example.cbalive.domain.PreviewParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 双库数据仓储：
 *  - CBA 官网（AES 加密响应）：实时事件流 / 赛程 / 技术统计
 *  - 贝泰资源库（明文 XML/HTML）：轮次赛程 / 场馆教练 / 权威花名册
 * 交叉主键 scheduleId，两库一致（实测 PlayerID 也一致）。
 */
class Repository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    companion object {
        private const val CBA_ORIGIN = "https://data-server.cbaleague.com"
        private const val CBA_REFERER = "https://www.cbaleague.com/data/"
        private const val MIS_ORIGIN = "https://sportsdata.misports.cn"
        // 新闻在 portal-server，明文 JSON，绝不能走 AES 解密
        private const val PORTAL_ORIGIN = "https://portal-server.cbaleague.com"
        // 赛前上场球员名单（官网「查看上场球员名单」弹窗同源），明文 JSON
        private const val LINEUP_ORIGIN = "https://cba-task.reee.cn"
        private const val JSON = "application/json;charset=UTF-8"
    }

    private fun get(url: String, referer: String, decrypt: Boolean = true): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .header("Referer", referer)
            .header("isEncrypt", "encrypt")
            .header("Cache-Control", "no-cache")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} $url")
            val body = resp.body?.string() ?: ""
            if (decrypt) Crypto.decrypt(body) else body
        }
    }

    /** 官网接口 2026-12 起全部改为 GET + query 参数，旧的 POST 会返回 500。 */
    /** 明文 JSON 接口（如 cba-task.reee.cn 上场球员名单），不带 isEncrypt 头 */
    private fun getPlain(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .header("Referer", CBA_REFERER)
            .header("Cache-Control", "no-cache")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} $url")
            resp.body?.string().orEmpty()
        }
    }

    private fun getParams(path: String, params: Map<String, Any>): String {
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
        val query = params.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v.toString())}" }
        val sep = if (path.contains("?")) "&" else "?"
        return get("$CBA_ORIGIN$path$sep$query", CBA_REFERER)
    }

    /** CBA 官网：按日期拿赛程 */
    suspend fun schedules(day: String): List<ScheduleGame> = withContext(Dispatchers.IO) {
        val arr = JSONArray(get("$CBA_ORIGIN/api/schedules/day?day=$day&auto=1", CBA_REFERER))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ScheduleGame(
                scheduleId = o.optLong("scheduleId"),
                home = o.optString("homeTeamName"),
                away = o.optString("visitingTeamName"),
                time = o.optString("scheduleTime"),
                round = o.optInt("round"),
                status = o.optInt("status"),
                homeScore = o.optInt("homeTeamScore"),
                awayScore = o.optInt("visitingTeamScore"),
                quarter = o.optInt("quarter", 1),
                minutes = o.optInt("minutes"),
                seconds = o.optInt("seconds"),
            )
        }
    }

    /** 按 id 取当日赛程里的实时比分/状态/节次（比赛详情轮询用；比 baseInfo 更实时） */
    suspend fun liveGame(scheduleId: Long, day: String): ScheduleGame? = withContext(Dispatchers.IO) {
        schedules(day).firstOrNull { it.scheduleId == scheduleId }
    }

    /** CBA 官网：某节事件流（startNum 增量） */
    suspend fun events(scheduleId: Long, quarter: Int, startNum: Int = 0): List<JSONObject> =
        withContext(Dispatchers.IO) {
            val obj = JSONObject(getParams(
                "/api/schedule-eventses/filterPage?startNum=$startNum",
                mapOf("scheduleId" to scheduleId.toString(), "quarterNum" to quarter)
            ))
            val arr = obj.optJSONArray("records") ?: JSONArray()
            (0 until arr.length()).map { arr.getJSONObject(it) }
        }

    /** CBA 官网：球员名单 + 技术统计（含首发标记、号码） */
    suspend fun boxscore(scheduleId: Long): JSONObject = withContext(Dispatchers.IO) {
        JSONObject(getParams("/api/player-match-datas/data-count",
            mapOf("scheduleId" to scheduleId.toString())))
    }

    /** CBA 官网：球员高阶数据 */
    suspend fun advancedStats(scheduleId: Long): JSONArray = withContext(Dispatchers.IO) {
        val r = getParams("/api/player-match-datas/advance-count",
            mapOf("scheduleId" to scheduleId.toString()))
        runCatching { JSONArray(r) }.getOrDefault(JSONArray())
    }

    /** CBA 官网：比赛基础信息（比分、节次、状态） */
    suspend fun baseInfo(scheduleId: Long): JSONObject = withContext(Dispatchers.IO) {
        runCatching {
            JSONObject(get("$CBA_ORIGIN/api/team-match-datas/getMatchDataReport/baseInfo/$scheduleId", CBA_REFERER))
        }.getOrDefault(JSONObject())
    }

    /** CBA 官网：球队四要素对比 */
    suspend fun fourElements(scheduleId: Long): JSONArray = withContext(Dispatchers.IO) {
        val r = getParams("/api/teams/four-elements",
            mapOf("scheduleId" to scheduleId.toString()))
        runCatching { JSONArray(r) }.getOrDefault(JSONArray())
    }

    /** CBA 官网：球队投篮统计 */
    suspend fun teamShoot(scheduleId: Long): JSONArray = withContext(Dispatchers.IO) {
        val r = getParams("/api/team-match-datas/schedule-shoot-list",
            mapOf("pageNumber" to "1", "pageSize" to "20",
                  "scheduleId" to scheduleId.toString()))
        runCatching { JSONArray(r) }.getOrDefault(JSONArray())
    }

    // ---------- 贝泰公网实时接口（ApiDownload.dll 写死，明文 JSON，必带 source=CDV） ----------

    private val beitaiLive = "$MIS_ORIGIN/beitai/api/live"

    /** 明文请求，绝不能带 isEncrypt 头 */
    private fun beitaiGet(path: String): String {
        val req = Request.Builder()
            .url("$beitaiLive/$path")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .header("Referer", "$MIS_ORIGIN/")
            .header("Cache-Control", "no-cache")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} $path")
            val body = resp.body?.string() ?: ""
            // 不带 source=CDV 时接口照样 200，但只返回 {"CONTEXT_PATH":"/beitai"}，必须识别
            if (body.contains("CONTEXT_PATH")) throw Exception("贝泰接口缺少 source=CDV")
            body
        }
    }

    @Volatile private var matchsCachedAt = 0L
    @Volatile private var matchsCache: List<BeitaiMatch> = emptyList()
    private val matchsMutex = Mutex()

    /** 全赛季赛程（490 场，265KB）：Mutex 单飞合并并发请求，600ms 内复用缓存防一轮内重复下载 */
    suspend fun beitaiMatchs(): List<BeitaiMatch> = withContext(Dispatchers.IO) {
        if (System.currentTimeMillis() - matchsCachedAt < 600L && matchsCache.isNotEmpty()) return@withContext matchsCache
        matchsMutex.withLock {
            val now = System.currentTimeMillis()
            if (now - matchsCachedAt < 600L && matchsCache.isNotEmpty()) return@withLock matchsCache
            val obj = JSONObject(beitaiGet("get_cba_matchs?source=CDV"))
            val arr = obj.optJSONArray("list") ?: throw Exception("贝泰赛程为空")
            val list = (0 until arr.length()).mapNotNull { i ->
                runCatching { BeitaiParser.parseMatch(arr.getJSONObject(i)) }.getOrNull()
            }
            if (list.isEmpty()) throw Exception("贝泰赛程解析为空")
            matchsCache = list
            matchsCachedAt = System.currentTimeMillis()
            list
        }
    }

    /** 按日期取赛程（替代官网 schedules/day） */
    suspend fun beitaiSchedules(day: String): List<ScheduleGame> = withContext(Dispatchers.IO) {
        beitaiMatchs().filter { it.time.startsWith(day) }
            .map { BeitaiParser.toScheduleGame(it) }
            .sortedBy { it.time }
    }

    /** 按 scheduleId 取实时比分/状态（替代官网 liveGame + schedules/day） */
    suspend fun beitaiLiveGame(scheduleId: Long): BeitaiMatch? = withContext(Dispatchers.IO) {
        beitaiMatchs().firstOrNull { it.scheduleId == scheduleId }
    }

    /** 单场球员统计 + 场上五人真值 + 球队对比（替代官网 boxscore + 7 个 events 推导） */
    suspend fun beitaiSummary(scheduleId: Long): BeitaiParser.SummaryResult = withContext(Dispatchers.IO) {
        BeitaiParser.parseSummary(JSONObject(beitaiGet("summary?scheduleid=$scheduleId&source=CDV")))
    }

    /** 单场投篮/罚球事件（不含换人/犯规/暂停，仅作官网事件流兜底） */
    suspend fun beitaiPlayByPlay(scheduleId: Long): List<JSONObject> = withContext(Dispatchers.IO) {
        val arr = JSONObject(beitaiGet("playbyplay?scheduleid=$scheduleId&source=CDV"))
            .optJSONArray("events") ?: JSONArray()
        (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    /** 贝泰资源库：按轮次拿赛程（HTML 表格） */
    suspend fun roundSchedule(round: Int): List<RoundGame> = withContext(Dispatchers.IO) {
        val html = get(
            "$MIS_ORIGIN/beitai/api/schedule/getroundschedule?round=$round&leagueid=401",
            "$MIS_ORIGIN/", decrypt = false
        )
        val rows = Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAll(html)
        rows.mapNotNull { row ->
            val cells = Regex("<td.*?>(.*?)</td>", RegexOption.DOT_MATCHES_ALL)
                .findAll(row.value).map { strip(it.value) }.toList()
            if (cells.size < 4 || cells[0] != "CBA") return@mapNotNull null
            val sid = Regex("scheduleid=(\\d+)").find(row.value)?.groupValues?.get(1)?.toLongOrNull()
                ?: return@mapNotNull null
            RoundGame(sid, cells[1], cells[2], cells[3])
        }.toList()
    }

    /**
     * 贝泰资源库：赛前背景卡（prematch XML，实测 235KB）。
     * 所有字段都是标签属性，不是子元素；请求必须带 isEncrypt 头（明文不解密），否则 404。
     *  - MatchInfo: Venue / RoundCN / Phase / MatchDate
     *  - Team(TeamOrder=1/2): CoachName / CocahName_ENG(原站拼写) / TeamName_Flag
     *  - HomeRecord / AwayRecord: TotalWins/TotalLoss/HomeWins/HomeLoss/AwayWins/AwayLoss
     *  - HeadToHead: SeasonHomeWins / SeasonHomeLoss / HistoryHomeWins / HistoryHomeLoss
     *  - TeamRank > Team(Team_Flag): Place
     *  - Schedules > Previous5Games / Next5Games > Home|Away > Schedule
     */
    suspend fun background(scheduleId: Long): BackgroundCard = withContext(Dispatchers.IO) {
        val xml = get(
            "$MIS_ORIGIN/beitai/api/live/prematch?scheduleid=$scheduleId",
            "$MIS_ORIGIN/", decrypt = false
        )
        fun attrOf(attrs: String, key: String): String =
            Regex("$key\\s*=\\s*\"([^\"]*)\"").find(attrs)?.groupValues?.get(1)?.trim() ?: ""
        fun tagAttrs(tag: String): String =
            Regex("<$tag\\b([^>]*)>").find(xml)?.groupValues?.get(1) ?: ""
        fun block(tag: String): String =
            Regex("(?is)<$tag\\b[^>]*>(.*?)</$tag>").find(xml)?.groupValues?.get(1) ?: ""

        val matchInfo = tagAttrs("MatchInfo")
        val teamTags = Regex("<Team\\b([^>]*)>").findAll(xml).map { it.groupValues[1] }.toList()
        fun teamAttr(order: String, key: String): String =
            teamTags.firstOrNull { Regex("TeamOrder\\s*=\\s*\"$order\"").containsMatchIn(it) }
                ?.let { attrOf(it, key) } ?: ""
        val homeFlag = teamAttr("1", "TeamName_Flag")
        val awayFlag = teamAttr("2", "TeamName_Flag")

        val rankBlock = block("TeamRank")
        val rankOf: (String) -> String = { flag ->
            if (flag.isBlank()) ""
            else Regex("<Team\\b([^>]*)>").findAll(rankBlock).mapNotNull { m ->
                val a = m.groupValues[1]
                if (attrOf(a, "Team_Flag") == flag) attrOf(a, "Place") else null
            }.firstOrNull()?.let { "第${it}名" } ?: ""
        }

        val recordOf: (String) -> String = { tag ->
            val a = tagAttrs(tag)
            if (a.isBlank()) ""
            else "${attrOf(a, "TotalWins")}胜${attrOf(a, "TotalLoss")}负 · " +
                "主${attrOf(a, "HomeWins")}胜${attrOf(a, "HomeLoss")}负 / " +
                "客${attrOf(a, "AwayWins")}胜${attrOf(a, "AwayLoss")}负"
        }

        val h2hAttrs = tagAttrs("HeadToHead")
        // 注：XML 的 SeasonHomeWins/Loss 口径不可靠（含季前赛/错值），本赛季交手由前瞻页按常规赛逐场统计展示
        val h2h = if (h2hAttrs.isBlank()) "" else
            "历史 ${attrOf(h2hAttrs, "HistoryHomeWins")}胜${attrOf(h2hAttrs, "HistoryHomeLoss")}负"

        /** 解析近 5 场 / 未来 5 场：side="Home"|"Away" 对应 XML 内层，flag 为该队简称 */
        fun schedulesOf(outer: String, side: String, flag: String, withScore: Boolean): List<String> {
            val outerBlock = block(outer)
            if (outerBlock.isBlank()) return emptyList()
            val sideBlock = Regex("(?is)<$side\\b[^>]*>(.*?)</$side>").find(outerBlock)
                ?.groupValues?.get(1) ?: return emptyList()
            return Regex("<Schedule\\b([^>]*)>").findAll(sideBlock).mapNotNull { m ->
                val a = m.groupValues[1]
                val date = attrOf(a, "MatchDate").takeLast(5).replace(".", "-")
                val hFlag = attrOf(a, "HomeTeamName_Flag")
                val aFlag = attrOf(a, "AwayTeamName_Flag")
                val isHome = hFlag == flag
                val opp = if (isHome) aFlag else hFlag
                if (date.isBlank() || opp.isBlank()) return@mapNotNull null
                if (withScore) {
                    val homePts = attrOf(a, "HomeTeamScore")
                    val awayPts = attrOf(a, "AwayTeamScore")
                    val (mine, theirs) = if (isHome) homePts to awayPts else awayPts to homePts
                    val wl = if (attrOf(a, "WinOrLoss").equals("Win", true)) "胜" else "负"
                    "$date $wl $mine:$theirs $opp"
                } else {
                    "$date ${if (isHome) "vs" else "@"} $opp"
                }
            }.toList()
        }

        BackgroundCard(
            venue = attrOf(matchInfo, "Venue"),
            roundCn = attrOf(matchInfo, "RoundCN"),
            phase = attrOf(matchInfo, "Phase"),
            matchDate = attrOf(matchInfo, "MatchDate"),
            homeCoach = teamAttr("1", "CoachName"),
            awayCoach = teamAttr("2", "CoachName"),
            homeCoachEn = teamAttr("1", "CocahName_ENG"),
            awayCoachEn = teamAttr("2", "CocahName_ENG"),
            h2h = h2h,
            homeRank = rankOf(homeFlag),
            awayRank = rankOf(awayFlag),
            homeRecord = recordOf("HomeRecord"),
            awayRecord = recordOf("AwayRecord"),
            homeRecent = schedulesOf("Previous5Games", "Home", homeFlag, true),
            awayRecent = schedulesOf("Previous5Games", "Away", awayFlag, true),
            homeNext = schedulesOf("Next5Games", "Home", homeFlag, false),
            awayNext = schedulesOf("Next5Games", "Away", awayFlag, false),
        )
    }

    /** CBA 官网：某队某赛季教练信息（主教练/助教/英文名；官网与贝泰均无教练照片） */
    suspend fun coach(teamId: Long, season: String = ""): CoachInfo = withContext(Dispatchers.IO) {
        val path = if (season.isBlank()) "/api/teams/$teamId"
                    else "/api/team-child/getTeamCoach?teamId=$teamId&season=$season"
        val o = runCatching {
            JSONObject(get("$CBA_ORIGIN$path", CBA_REFERER))
        }.getOrDefault(JSONObject())
        CoachInfo(
            name = o.optString("coachCnName").ifBlank { o.optString("coach") },
            enName = o.optString("coachEnName"),
            assistants = o.optString("assCoachNames"),
            coachId = o.optLong("coachId"),
            picUrl = "",
        )
    }

    /** CBA 官网：全部球队列表 */
    @Volatile
    private var teamsCache: List<TeamInfo>? = null

    suspend fun teams(): List<TeamInfo> = withContext(Dispatchers.IO) {
        val cached = teamsCache
        if (!cached.isNullOrEmpty()) return@withContext cached
        val arr = JSONArray(get("$CBA_ORIGIN/api/teams/teamList", CBA_REFERER))
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            TeamInfo(
                teamId = o.optLong("teamId"),
                name = o.optString("teamCnAlias"),
                logo = o.optString("teamLogo"),
            )
        }
        if (list.isNotEmpty()) teamsCache = list
        list
    }

    /** 官网当前赛季值：getSeason 里 isDefault=1 的 value（如 2026），兜底取第一条 */
    suspend fun currentSeason(): String = withContext(Dispatchers.IO) {
        val arr = JSONArray(get("$CBA_ORIGIN/api/com-code-tables/getSeason", CBA_REFERER))
        val items = (0 until arr.length()).map { arr.getJSONObject(it) }
        items.firstOrNull { it.optInt("isDefault") == 1 }?.optString("value")
            ?: items.firstOrNull()?.optString("value") ?: ""
    }

    /** 官网：某赛季战绩排名（2026-12-21 实测 20 队，字段与官网战绩排行页一致） */
    suspend fun standings(season: String): List<TeamStanding> = withContext(Dispatchers.IO) {
        val obj = JSONObject(get("$CBA_ORIGIN/api/teams/seasons/$season/standings", CBA_REFERER))
        val arr = obj.optJSONArray("list") ?: JSONArray()
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            TeamStanding(
                rank = o.optInt("rank"),
                teamId = o.optLong("teamId"),
                name = o.optString("teamName"),
                games = o.optInt("scheduleNumber"),
                wins = o.optInt("winNum"),
                losses = o.optInt("lossNum"),
                winRate = o.optString("winRate"),
                points = o.optInt("integral"),
                avgPoints = o.optString("avgPoints"),
                avgLossPoints = o.optString("avgLossPoints"),
                winLossRate = o.optString("winLossRate"),
                hostRecord = "${o.optInt("hostWinNum")}胜${o.optInt("hostLossNum")}负",
                guestRecord = "${o.optInt("guestWinNum")}胜${o.optInt("guestLossNum")}负",
                last10 = "${o.optInt("latestWinNum")}胜${o.optInt("latestLossNum")}负",
                streak = o.optInt("continuous"),
                streakType = o.optInt("continuousType"),
            )
        }.sortedBy { it.rank }
    }

    /** CBA 官网：某队的赛季列表（2014 至今，isDefault=1 为当前赛季） */
    suspend fun seasons(teamId: Long): List<SeasonOption> = withContext(Dispatchers.IO) {
        val arr = JSONArray(get("$CBA_ORIGIN/api/com-code-tables/getPlayerSeason?teamId=$teamId", CBA_REFERER))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SeasonOption(
                key = o.optString("key"),
                value = o.optString("value"),
                isDefault = o.optInt("isDefault"),
            )
        }
    }

    /** CBA 官网：某队主色（#RRGGBB），用于球员资料卡顶部色条；失败返回空串 */
    suspend fun teamColor(teamId: Long): String = withContext(Dispatchers.IO) {
        runCatching {
            val o = JSONObject(get("$CBA_ORIGIN/api/team-color/$teamId", CBA_REFERER))
            val c = o.optString("color").ifBlank { o.optString("teamColor") }
            if (c.startsWith("#")) c else ""
        }.getOrDefault("")
    }

    /** CBA 官网：某队某赛季的球员花名册（含照片/身高/体重/位置/队长/伤停/外援） */
    suspend fun roster(teamId: Long, season: String): List<RosterPlayer> = withContext(Dispatchers.IO) {
        val arr = JSONArray(get("$CBA_ORIGIN/api/teams/$teamId/seasons/$season/players", CBA_REFERER))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val pid = o.optLong("playerId")
            val name = o.optString("cnAliasShow").ifBlank { o.optString("cnAlias") }
            if (pid == 0L || name.isBlank()) return@mapNotNull null
            RosterPlayer(
                playerId = pid,
                name = name,
                number = o.optString("number"),
                position = o.optString("position").ifBlank { o.optString("positionDescription") },
                height = o.optInt("height"),
                weight = o.optInt("weight"),
                age = o.optInt("age"),
                birthday = o.optString("birthDate"),
                nationality = o.optString("nationality"),
                isCaptain = o.optBoolean("isCaptain"),
                isInjury = o.optBoolean("isInjury"),
                isForeign = o.optInt("isThree") == 1,
                picUrl = o.opt("playerPic")?.takeIf { it != JSONObject.NULL }?.toString().orEmpty(),
                rowId = o.optLong("id"),
            )
        }
    }

    /**
     * 某场比赛两队大名单（/api/schedules/getPlayersByScheduleId/{sid}）。
     * 含官网雪花 id，用于从 player-play 上场名单关联完整资料与生涯数据。
     */
    suspend fun scheduleRoster(scheduleId: Long): Pair<List<RosterPlayer>, List<RosterPlayer>> =
        withContext(Dispatchers.IO) {
            val obj = runCatching {
                JSONObject(get("$CBA_ORIGIN/api/schedules/getPlayersByScheduleId/$scheduleId", CBA_REFERER))
            }.getOrNull()
            fun side(key: String): List<RosterPlayer> {
                val arr = obj?.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).mapNotNull { i ->
                    runCatching {
                        val o = arr.getJSONObject(i)
                        val name = o.optString("cnAliasShow").ifBlank { o.optString("cnAlias") }
                        if (name.isBlank()) return@runCatching null
                        RosterPlayer(
                            playerId = o.optLong("playerId"),
                            name = name,
                            number = o.optString("number"),
                            position = o.optString("position").ifBlank { o.optString("positionDescription") },
                            height = o.optInt("height"),
                            weight = o.optInt("weight"),
                            age = o.optInt("age"),
                            birthday = o.optString("birthDate"),
                            nationality = o.optString("nationality"),
                            isCaptain = o.optBoolean("isCaptain"),
                            isInjury = o.optBoolean("isInjury"),
                            isForeign = o.optInt("isThree") == 1,
                            picUrl = o.opt("playerPic")?.takeIf { it != JSONObject.NULL }?.toString().orEmpty(),
                            rowId = o.optLong("id"),
                        )
                    }.getOrNull()
                }
            }
            side("hostPlayers") to side("guestPlayers")
        }

    /** 官网：某球员生涯赛季数据（player-base-list，countRanger=0 为赛季总计） */
    suspend fun playerSeasonStats(playerId: Long, matchTypeId: Int = 1): List<PlayerSeasonStat> =
        withContext(Dispatchers.IO) {
            val r = JSONObject(getParams("/api/player-base-list", mapOf(
                "matchTypeId" to matchTypeId,
                "countRanger" to 0,
                "playerId" to playerId,
                "pageNumber" to 1,
                "pageSize" to 300,
            )))
            val arr = r.optJSONArray("records") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val games = runCatching { o.optString("playerTimes").toDoubleOrNull()?.toInt() ?: 0 }.getOrDefault(0)
                val season = o.optInt("season")
                if (season == 0 || games <= 0) return@mapNotNull null
                fun d(k: String) = runCatching { o.optString(k).toDoubleOrNull() ?: 0.0 }.getOrDefault(0.0)
                PlayerSeasonStat(
                    season = season,
                    team = o.optString("teamCnAlias"),
                    games = games,
                    starts = o.optInt("gameStartNum"),
                    points = d("points") / games,
                    rebounds = d("rebounds") / games,
                    assists = d("assists") / games,
                    steals = d("steals") / games,
                    blocks = d("blocked") / games,
                    fgPct = o.optString("fieldGoalsPercentage"),
                    tpPct = o.optString("threePointPercentage"),
                    ftPct = o.optString("freeThrowsPercentage"),
                    minutes = d("minutes") / games,
                )
            }
        }

    // ---------- 赛前前瞻（portal-server 明文） ----------

    /** portal 明文请求：返回 data 节点，不做 AES 解密 */
    private fun portalGet(path: String, params: Map<String, Any>): JSONObject {
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
        val query = params.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v.toString())}" }
        val req = Request.Builder()
            .url("$PORTAL_ORIGIN$path?$query")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .header("Referer", "https://www.cbaleague.com/")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code} $path")
            val obj = JSONObject(resp.body?.string() ?: "{}")
            if (obj.optInt("code", -1) != 200) throw Exception("portal 异常: ${obj.optString("message")}")
            obj.optJSONObject("data") ?: JSONObject()
        }
    }

    /**
     * 查某场比赛的「CBA常规赛数据前瞻」文章。
     * 标题格式：CBA常规赛数据前瞻：主队VS客队（M月D日）
     * 找不到返回 null（官网偶尔不发，属正常，不抛错）。
     */
    suspend fun findPreview(home: String, away: String, day: String, maxPages: Int = 4): MatchPreview? =
        withContext(Dispatchers.IO) {
            val dt = try {
                java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).parse(day)
            } catch (e: Exception) { null } ?: return@withContext null
            val cal = Calendar.getInstance().apply { time = dt }
            val dateTag = "${cal.get(Calendar.MONTH) + 1}月${cal.get(Calendar.DAY_OF_MONTH)}日"

            var best: JSONObject? = null
            var bestScore = 0
            for (page in 1..maxPages) {
                val items = try {
                    portalGet("/news/list", mapOf("page" to page, "publishTime" to -1))
                        .optJSONArray("data") ?: break
                } catch (e: Exception) { break }
                if (items.length() == 0) break
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val title = (item.optString("title")).replace("[br]", " ")
                    // 标题形如「CBA常规赛数据前瞻：浙江浙商证券VS青岛崂山啤酒（12月28日）」，必须命中当天日期，
                    // 否则会把两队上一次交手（数月前）的前瞻当本场前瞻展示，宁可返回 null 走 XML 兜底
                    if (!title.contains("数据前瞻") || !title.contains(home) || !title.contains(away)) continue
                    if (!title.contains(dateTag)) continue
                    if (bestScore < 2) { bestScore = 2; best = item }
                }
                if (bestScore == 2) break   // 精确命中日期，停止翻页
            }
            val matched: JSONObject = best?.takeIf { bestScore == 2 } ?: return@withContext null
            val detail = try {
                portalGet("/news/detail", mapOf("id" to matched.optString("id")))
            } catch (e: Exception) { return@withContext null }
            val html = detail.optString("detail_content")
            MatchPreview(
                id = matched.optString("id"),
                title = matched.optString("title").replace("[br]", " "),
                publishDate = detail.optString("publish_date").ifBlank { matched.optString("publish_date") },
                origin = detail.optString("origin").ifBlank { matched.optString("origin") },
                url = "https://www.cbaleague.com/#/news/detail/${matched.optString("id")}",
                text = htmlToText(html),
                blocks = parsePreviewBlocks(html),
            )
        }

    /**
     * 结构化解析前瞻正文：按文档顺序扫 <p> 和 <table>。
     * - <p> → Paragraph
     * - <table> → 三列对比表（主队值 | 指标 | 客队值），首行为表头
     * 这样 App 端能把表格渲染成对齐的三列表，而不是被拍成一维文本。
     */
    private fun parsePreviewBlocks(html: String): List<PreviewBlock> {
        if (html.isBlank()) return emptyList()
        var s = Regex("(?is)<(script|style)[^>]*>.*?</\\1>").replace(html, " ")

        val token = Regex(
            """(?is)<p[^>]*>(.*?)</p>|<table[^>]*>(.*?)</table>"""
        )
        val blocks = mutableListOf<PreviewBlock>()
        for (m in token.findAll(s)) {
            val pBody = m.groupValues[1]
            val tableBody = m.groupValues[2]
            if (pBody.isNotEmpty()) {
                val text = cleanInline(pBody)
                if (text.isNotBlank()) blocks.add(PreviewBlock.Paragraph(text))
            } else if (tableBody.isNotEmpty()) {
                val rows = tableBody.findTableRows()
                if (rows.size >= 2) {
                    val head = rows[0]
                    val title = head.getOrElse(1) { "" }
                    val home = head.getOrElse(0) { "" }
                    val away = head.getOrElse(2) { "" }
                    val data = rows.drop(1).mapNotNull { r ->
                        if (r.size < 3) null else PreviewBlock.CompareTable.Row(
                            homeValue = r[0], label = r[1], awayValue = r[2]
                        )
                    }
                    if (data.isNotEmpty()) {
                        blocks.add(PreviewBlock.CompareTable(title, home, away, data))
                    }
                }
            }
        }
        return blocks
    }

    /** 从一个 <table> 片段里抽出每行 td 的纯文本 */
    private fun String.findTableRows(): List<List<String>> =
        Regex("""(?is)<tr[^>]*>(.*?)</tr>""").findAll(this).map { tr ->
            Regex("""(?is)<t[dh][^>]*>(.*?)</t[dh]>""").findAll(tr.groupValues[1]).map { td ->
                cleanInline(td.groupValues[1])
            }.toList()
        }.toList()

    /** 去标签 + 解常见 HTML 实体 + 合并空白（单元格/段落内联文本用） */
    private fun cleanInline(raw: String): String {
        var s = Regex("<[^>]+>").replace(raw, "")
        s = s.replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&middot;", "·").replace("&hellip;", "…")
            .replace("&quot;", "\"").replace("&#39;", "'")
        return Regex("\\s+").replace(s, " ").trim()
    }

    /** 新闻正文 HTML → 纯文本（去 script/style，块级标签换行，td 用 | 分隔） */
    private fun htmlToText(html: String): String {
        if (html.isBlank()) return ""
        var s = Regex("(?is)<(script|style)[^>]*>.*?</\\1>").replace(html, " ")
        s = Regex("(?i)<br\\s*/?>").replace(s, "\n")
        s = Regex("(?i)</(p|div|tr|h[1-6]|li|section)>").replace(s, "\n")
        s = Regex("(?i)</td>").replace(s, " | ")
        s = Regex("<[^>]+>").replace(s, "")
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        return s.lines().map { it.trim().trim('|').trim() }.filter { it.isNotBlank() }.joinToString("\n")
    }

    // ---------- 赛前前瞻 · 结构化版面（XML + 前瞻文章 + 近期 summary） ----------

    /** 贝泰 prematch XML 原文 */
    private fun prematchXml(scheduleId: Long): String =
        get("$MIS_ORIGIN/beitai/api/live/prematch?scheduleid=$scheduleId", "$MIS_ORIGIN/", decrypt = false)

    private fun sameTeamName(a: String, b: String): Boolean {
        if (a.length < 2 || b.length < 2) return false
        return a == b || a.contains(b) || b.contains(a)
    }

    /** 某队在 [before] 之前最近 [limit] 场已结束比赛（时间倒序；只算常规赛，季前赛/杯赛不算） */
    private fun prevFinished(
        all: List<BeitaiMatch>, team: String, before: String, sid: Long, limit: Int
    ): List<BeitaiMatch> =
        all.filter {
            it.scheduleId != sid && it.scheduleTypeId == 1 && (it.home == team || it.away == team) &&
                it.time.isNotBlank() && it.time < before && BeitaiParser.normalizeStatus(it) == 4
        }.sortedByDescending { it.time }.take(limit)

    /** 官网焦点球员：/api/player/focus?scheduleId=...（AES 加密；赛前赛季场均、赛后单场） */
    suspend fun playerFocus(scheduleId: Long): PlayerFocus? = withContext(Dispatchers.IO) {
        runCatching {
            val obj = JSONObject(get("$CBA_ORIGIN/api/player/focus?scheduleId=$scheduleId", CBA_REFERER))
            fun parse(key: String): FocusPlayer? {
                val p = obj.optJSONObject(key) ?: return null
                val name = p.optString("cnAlias").ifBlank { p.optString("name") }
                if (name.isBlank()) return null
                fun s(field: String) = p.optString(field).ifBlank { "—" }
                return FocusPlayer(
                    name = name,
                    number = p.optString("number"),
                    position = p.optString("position"),
                    logo = p.optString("playerLogo"),
                    points = s("points"),
                    rebounds = s("rebounds"),
                    assists = s("assists"),
                    steals = s("steals"),
                    blocks = s("blocked"),
                )
            }
            PlayerFocus(parse("homePlayer"), parse("visitingPlayer"))
        }.getOrNull()
    }

    /** 赛前 60 分钟才开放上场球员名单；与官网弹窗口径一致 */
    private fun earlyLineupTip(scheduleTime: String): String? {
        val start = runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(scheduleTime)
        }.getOrNull() ?: return null
        return if ((start.time - System.currentTimeMillis()) / 60000L > 60)
            "赛前60分钟可以查看上场球员名单" else null
    }

    private fun parseLineupPlayer(o: JSONObject): LineupPlayer {
        val raw = o.optString("name")
        val first = raw.substringBefore(" ", "")
        val number = first.removeSuffix("号").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }.orEmpty()
        return LineupPlayer(
            id = o.optLong("id"),
            name = raw,
            number = number,
            img = o.optString("img"),
            status = o.optString("status"),
            illness = o.optString("illness"),
            isHomeMarker = o.optBoolean("hj"),
        )
    }

    /**
     * 官网「上场球员名单」：GET /server/open/api/matches/{sid}/player-play（明文）。
     * 两队大名单赛前 60 分钟发布后逐人补齐头像；未开放或未上传时返回官网同款提醒。
     */
    suspend fun playerLineup(game: ScheduleGame): PlayerLineup = withContext(Dispatchers.IO) {
        val earlyTip = earlyLineupTip(game.time)
        val obj = runCatching {
            JSONObject(getPlain("$LINEUP_ORIGIN/server/open/api/matches/${game.scheduleId}/player-play"))
        }.getOrNull()
        if (obj == null) {
            val failed = earlyTip == null
            return@withContext PlayerLineup(
                scheduleId = game.scheduleId,
                state = if (failed) LineupState.FAILED else LineupState.TOO_EARLY,
                tip = earlyTip ?: "球员名单加载失败，下拉刷新重试",
            )
        }
        fun side(key: String): TeamLineup {
            val o = obj.optJSONObject(key) ?: return TeamLineup()
            fun list(field: String): List<LineupPlayer> {
                val arr = o.optJSONArray(field) ?: return emptyList()
                return (0 until arr.length()).mapNotNull { i ->
                    runCatching { parseLineupPlayer(arr.getJSONObject(i)) }.getOrNull()
                }.filter { it.name.isNotBlank() }
            }
            return TeamLineup(
                teamFullName = o.optString("teamFullName"),
                players = list("playList"),
                unplayPlayers = list("unPlayList"),
            )
        }
        val home = side("host")
        val away = side("guest")
        if (home.players.isEmpty() && away.players.isEmpty()) {
            return@withContext PlayerLineup(
                scheduleId = game.scheduleId,
                state = if (earlyTip != null) LineupState.TOO_EARLY else LineupState.NOT_UPLOADED,
                tip = earlyTip ?: "球员名单未上传",
            )
        }
        PlayerLineup(game.scheduleId, LineupState.READY, home, away)
    }

    /**
     * 组装赛前前瞻：prematch XML + 前瞻文章 + 官网焦点球员 + 两队最近 3 场 summary。
     * 仅在用户打开前瞻页时触发一次（6 次并发 summary 约 100KB gzip），不占实时轮询带宽。
     */
    suspend fun previewInsight(game: ScheduleGame, article: MatchPreview?): PreviewInsight = withContext(Dispatchers.IO) {
        val sid = game.scheduleId
        val before = game.time
        val xmlInfo = runCatching { PreviewParser.parseXml(prematchXml(sid)) }.getOrNull()
        val artInfo = article?.let { runCatching { PreviewParser.parseArticle(it, game.home, game.away) }.getOrNull() }

        // 队徽：官网 teamList（失败不影响其余区块）
        val allTeams = runCatching { teams() }.getOrDefault(emptyList())
        fun logoOf(name: String): String {
            val t = allTeams.firstOrNull { it.name == name } ?: allTeams.firstOrNull { sameTeamName(it.name, name) }
            val raw = t?.logo.orEmpty()
            return if (raw.startsWith("//")) "https:$raw" else raw
        }

        // 两队最近 3 场已结束比赛：第 1 场 = 上一场表现；全部 = 近期缺阵判定
        val all = runCatching { beitaiMatchs() }.getOrDefault(emptyList())
        val homePrev = prevFinished(all, game.home, before, sid, 3)
        val awayPrev = prevFinished(all, game.away, before, sid, 3)

        val (focus, rosterPair, loaded) = coroutineScope {
                val focusDeferred = async(Dispatchers.IO) { runCatching { playerFocus(sid) }.getOrNull() }
                val rosterDeferred = async(Dispatchers.IO) { runCatching { scheduleRoster(sid) }.getOrNull() }
                val rows = (homePrev.map { it to game.home } + awayPrev.map { it to game.away }).map { (m, team) ->
                    async(Dispatchers.IO) {
                        Triple(m, team, runCatching { beitaiSummary(m.scheduleId) }.getOrNull())
                    }
                }.awaitAll()
                Triple(focusDeferred.await(), rosterDeferred.await(), rows)
            }

        // 官网本场大名单：为「上一场表现」的重点球员补齐头像与 playerId，点击可进入大头像资料卡
        fun normPlayerName(s: String) = s.replace("·", "").replace("•", "")
            .replace(" ", "").replace("\u00A0", "").trim()
        val rosterPlayers = rosterPair?.let { it.first + it.second }.orEmpty()
        fun matchRoster(name: String): RosterPlayer? {
            val target = normPlayerName(name)
            if (target.isBlank()) return null
            return rosterPlayers.firstOrNull { normPlayerName(it.name) == target }
                ?: rosterPlayers.firstOrNull {
                    val n = normPlayerName(it.name)
                    n.length >= 2 && target.length >= 2 && (n.contains(target) || target.contains(n))
                }
        }

        fun rowsOf(m: BeitaiMatch, team: String, sum: BeitaiParser.SummaryResult?): List<PlayerStat> {
            if (sum == null) return emptyList()
            val side = if (m.home == team) 1 else 2
            return sum.playerStats.filter { it.side == side }
        }

        fun buildLast(team: String, list: List<BeitaiMatch>): PreviewLastGame? {
            val first = list.firstOrNull() ?: return null
            val sum = loaded.firstOrNull { it.first.scheduleId == first.scheduleId && it.second == team }?.third
                ?: return null
            val mins = { s: String ->
                s.split(":").let { p ->
                    (p.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (p.getOrNull(1)?.toIntOrNull() ?: 0)
                }
            }
            val top = rowsOf(first, team, sum).filter { it.minutes.isNotBlank() }
                .sortedWith(compareByDescending<PlayerStat> { it.points }.thenByDescending { mins(it.minutes) })
                .take(3)
                .map { st ->
                    val hit = matchRoster(st.name)
                    PreviewLastPlayer(
                        st.name, st.number, st.minutes, st.points, st.rebounds,
                        st.assists, st.steals, st.blocks, st.fgMade, st.fgAttempt,
                        picUrl = hit?.picUrl.orEmpty(),
                        playerId = hit?.playerId ?: 0L,
                    )
                }
            val isAway = first.home != team
            return PreviewLastGame(
                team = team,
                date = first.time.drop(5).take(5),
                isAway = isAway,
                opponent = if (isAway) first.home else first.away,
                scoreFor = if (isAway) first.awayScore else first.homeScore,
                scoreAgainst = if (isAway) first.homeScore else first.awayScore,
                players = top,
            )
        }

        val homeLast = buildLast(game.home, homePrev)
        val awayLast = buildLast(game.away, awayPrev)
        val focusWithIds = focus?.let {
            PlayerFocus(
                home = it.home?.let { p -> p.copy(playerId = matchRoster(p.name)?.playerId ?: 0L) },
                away = it.away?.let { p -> p.copy(playerId = matchRoster(p.name)?.playerId ?: 0L) },
            )
        }

        fun loadedRows(team: String, list: List<BeitaiMatch>): List<List<PlayerStat>> =
            list.mapNotNull { m ->
                val item = loaded.firstOrNull { it.first.scheduleId == m.scheduleId && it.second == team }
                    ?: return@mapNotNull null
                item.third?.let { rowsOf(m, team, it) }
            }
        val homeAbsent = PreviewParser.findAbsent(xmlInfo?.home, loadedRows(game.home, homePrev))
        val awayAbsent = PreviewParser.findAbsent(xmlInfo?.away, loadedRows(game.away, awayPrev))

        // 本赛季已结束的全部交手 = 常规赛(ScheduleTypeID=1) + 季后赛(ScheduleTypeID=2)，不含季前赛(3)/全明星(4)
        // 注意：prematch XML 的 SeasonHomeWins/SeasonHomeLoss 口径不可靠，不用；逐场统计并携带 typeId 供前端拆分展示
        val seasonStart = xmlInfo?.seasonLabel?.substringBefore("-")?.toIntOrNull()?.let { "$it-07-01" }.orEmpty()
        val seasonMeetings = all.filter { m ->
            m.scheduleId != sid && (m.scheduleTypeId == 1 || m.scheduleTypeId == 2) && BeitaiParser.normalizeStatus(m) == 4 &&
                m.time.isNotBlank() && m.time < before &&
                (seasonStart.isBlank() || m.time >= seasonStart) &&
                ((sameTeamName(m.home, game.home) && sameTeamName(m.away, game.away)) ||
                    (sameTeamName(m.home, game.away) && sameTeamName(m.away, game.home)))
        }.sortedBy { it.time }.map { m ->
            val homeIsHome = sameTeamName(m.home, game.home)
            PreviewH2HGame(
                date = m.time.drop(5).take(5),
                isHome = homeIsHome,
                opponent = if (homeIsHome) m.away else m.home,
                scoreFor = if (homeIsHome) m.homeScore else m.awayScore,
                scoreAgainst = if (homeIsHome) m.awayScore else m.homeScore,
                typeId = m.scheduleTypeId,
            )
        }

        // 连胜/连败：本场之前同赛季最近连续同结果的场次（纯赛程数据，不需要 summary）
        fun winOf(m: BeitaiMatch, team: String) =
            if (m.home == team) m.homeScore > m.awayScore else m.awayScore > m.homeScore
        fun streakText(team: String): String {
            val results = all.filter {
                (it.home == team || it.away == team) && it.scheduleTypeId == 1 &&
                    BeitaiParser.normalizeStatus(it) == 4 &&
                    it.time.isNotBlank() && it.time < before &&
                    (seasonStart.isBlank() || it.time >= seasonStart)
            }.sortedByDescending { it.time }
            val first = results.firstOrNull() ?: return ""
            val isWin = winOf(first, team)
            var n = 0
            for (m in results) { if (winOf(m, team) == isWin) n++ else break }
            return if (isWin) "$n 连胜" else "$n 连败"
        }

        PreviewParser.build(
            game = game, article = article, xml = xmlInfo, art = artInfo,
            homeLast = homeLast, awayLast = awayLast,
            homeAbsent = homeAbsent, awayAbsent = awayAbsent,
            homeLogo = logoOf(game.home), awayLogo = logoOf(game.away),
            h2hSeasonGames = seasonMeetings,
            seasonScheduleLoaded = all.isNotEmpty(),
            homeStreak = streakText(game.home),
            awayStreak = streakText(game.away),
            focus = focusWithIds,
            roster = rosterPlayers,
        )
    }

    private fun strip(s: String) = Regex("<[^>]+>").replace(s, "").trim()
}
