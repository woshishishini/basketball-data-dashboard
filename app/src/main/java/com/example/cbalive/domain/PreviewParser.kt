package com.example.cbalive.domain

import com.example.cbalive.data.MatchPreview
import com.example.cbalive.data.PlayerStat
import com.example.cbalive.data.PreviewAbsent
import com.example.cbalive.data.PreviewBlock
import com.example.cbalive.data.PreviewCompareRow
import com.example.cbalive.data.PreviewH2H
import com.example.cbalive.data.PreviewH2HGame
import com.example.cbalive.data.PreviewInsight
import com.example.cbalive.data.PreviewLastGame
import com.example.cbalive.data.PreviewMilestone
import com.example.cbalive.data.PreviewStar
import com.example.cbalive.data.PlayerFocus
import com.example.cbalive.data.RosterPlayer
import com.example.cbalive.data.ScheduleGame
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil

/**
 * 赛前前瞻（结构化版面）解析：
 *  - 贝泰 prematch XML：赛季/轮次/场馆/排名/场均/球员赛季数据/历史交锋总数
 *  - 官网《CBA常规赛数据前瞻》文章：两张对比表、上赛季交锋、核心球员、里程碑
 *  - 贝泰近期 summary：上一场重点球员、近期缺阵（连续 0 出场推断，非官方伤情）
 */
object PreviewParser {

    data class SeasonPlayer(
        val name: String, val number: String, val games: Int,
        val minutesAvg: Double, val pointsAvg: Double, val reboundsAvg: Double,
        val assistsAvg: Double, val stealsAvg: Double, val blocksAvg: Double,
    )

    data class XmlTeam(
        val flag: String, val teamId: Long, val order: Int,
        val rank: Int = 0, val played: Int = 0, val wins: Int = 0, val losses: Int = 0,
        val pointsAvg: String = "", val reboundsAvg: String = "", val assistsAvg: String = "",
        val stealsAvg: String = "", val fgPct: String = "",
        val seasonPlayers: List<SeasonPlayer> = emptyList(),
    )

    data class XmlInfo(
        val seasonLabel: String, val phase: String, val roundNo: Int, val roundCn: String,
        val dateShort: String, val dateLong: String, val venue: String,
        val home: XmlTeam, val away: XmlTeam,
        val h2hHomeWins: Int, val h2hHomeLosses: Int,
    )

    data class ArticleInfo(
        val seasonCompare: List<PreviewCompareRow> = emptyList(),
        val last5Compare: List<PreviewCompareRow> = emptyList(),
        val h2hTotal: PreviewH2H? = null,
        val h2hLastSeason: PreviewH2H? = null,
        val h2hSeason: PreviewH2H? = null,
        val homeStars: List<PreviewStar> = emptyList(),
        val awayStars: List<PreviewStar> = emptyList(),
        val milestones: List<PreviewMilestone> = emptyList(),
    )

    // ---------------- 通用 ----------------

    /** 取 XML 标签属性；key 前必须是空白或开头，避免 Wins 命中 HomeWins */
    private fun attr(attrs: String, key: String): String =
        Regex("(?:^|\\s)" + Regex.escape(key) + "\\s*=\\s*\"([^\"]*)\"")
            .find(attrs)?.groupValues?.get(1)?.trim() ?: ""

    private fun d1(v: Double): String = String.format(Locale.CHINA, "%.1f", v)

    private fun pctText(raw: String): String {
        val v = raw.toDoubleOrNull() ?: return raw
        val s = if (v <= 1.0) v * 100 else v
        val t = String.format(Locale.CHINA, "%.1f", s)
        return (if (t.endsWith(".0")) t.dropLast(2) else t) + "%"
    }

    private fun normName(s: String): String =
        s.replace("·", "").replace("•", "").replace(" ", "").replace("\u00A0", "").trim()

    private fun sameName(a: String, b: String): Boolean {
        val x = normName(a); val y = normName(b)
        if (x.length < 2 || y.length < 2) return false
        return x.contains(y) || y.contains(x)
    }

    private fun sameTeam(a: String, b: String): Boolean {
        val x = a.trim(); val y = b.trim()
        if (x.length < 2 || y.length < 2) return false
        return x == y || x.contains(y) || y.contains(x)
    }

    // ---------------- 贝泰 prematch XML ----------------

    fun parseXml(xml: String): XmlInfo? {
        val miTag = Regex("<MatchInfo\\b([^>]*)>", RegexOption.DOT_MATCHES_ALL).find(xml) ?: return null
        val mi = miTag.groupValues[1]
        val miBody = Regex("<MatchInfo\\b[^>]*>(.*?)</MatchInfo>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1) ?: ""
        val teamAttrs = Regex("<Team\\b([^>]*)>").findAll(miBody).map { it.groupValues[1] }.toList()

        fun headerTeam(order: Int): Pair<String, Long> {
            val a = teamAttrs.firstOrNull { attr(it, "TeamOrder") == order.toString() } ?: return "" to 0L
            return attr(a, "TeamName_Flag").ifBlank { attr(a, "TeamName") } to (attr(a, "TeamID").toLongOrNull() ?: 0L)
        }
        val (homeFlag, homeId) = headerTeam(1)
        val (awayFlag, awayId) = headerTeam(2)

        // 排名
        val rankBlock = Regex("<TeamRank>(.*?)</TeamRank>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1) ?: ""
        val rankAttrs = Regex("<Team\\b([^>]*)>").findAll(rankBlock).map { it.groupValues[1] }.toList()
        fun rankOf(flag: String): String {
            if (flag.isBlank()) return ""
            return rankAttrs.firstOrNull { attr(it, "Team_Flag") == flag }
                ?: rankAttrs.firstOrNull {
                    val n = attr(it, "TeamName")
                    n.isNotBlank() && flag.isNotBlank() && n.contains(flag)
                } ?: ""
        }

        // 赛季场均
        val regBlock = Regex("<TeamRegularHistoryStat>(.*?)</TeamRegularHistoryStat>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1) ?: ""
        val regTeams: Map<Int, String> = Regex("<TeamHistoryStat\\b([^>]*)>(.*?)</TeamHistoryStat>", RegexOption.DOT_MATCHES_ALL)
            .findAll(regBlock).mapNotNull { m ->
                val order = attr(m.groupValues[1], "TeamOrder").toIntOrNull() ?: return@mapNotNull null
                val t = Regex("<Team\\b([^>]*)>").find(m.groupValues[2])?.groupValues?.get(1) ?: ""
                order to t
            }.toMap()

        // 球员赛季数据（近期缺阵候选池）
        val playerBlock = Regex("<PlayerRegularHistoryStat>(.*?)</PlayerRegularHistoryStat>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1) ?: ""
        val playersByOrder: Map<Int, List<SeasonPlayer>> = Regex(
            "<PlayerHistoryStat\\b([^>]*)>(.*?)</PlayerHistoryStat>", RegexOption.DOT_MATCHES_ALL
        ).findAll(playerBlock).mapNotNull { m ->
            val order = attr(m.groupValues[1], "TeamOrder").toIntOrNull() ?: return@mapNotNull null
            val list = Regex("<Player\\b([^>]*)>").findAll(m.groupValues[2]).mapNotNull { pm ->
                val a = pm.groupValues[1]
                val name = attr(a, "PlayerName")
                if (name.isBlank()) return@mapNotNull null
                SeasonPlayer(
                    name = name,
                    number = attr(a, "ShirtNo"),
                    games = attr(a, "Games").toIntOrNull() ?: 0,
                    minutesAvg = attr(a, "MinutesAverage").toDoubleOrNull() ?: 0.0,
                    pointsAvg = attr(a, "PointsAverage").toDoubleOrNull() ?: 0.0,
                    reboundsAvg = attr(a, "ReboundsAverage").toDoubleOrNull() ?: 0.0,
                    assistsAvg = attr(a, "AssistsAverage").toDoubleOrNull() ?: 0.0,
                    stealsAvg = attr(a, "StealsAverage").toDoubleOrNull() ?: 0.0,
                    blocksAvg = attr(a, "BlockedAverage").toDoubleOrNull() ?: 0.0,
                )
            }.toList()
            order to list
        }.toMap()

        fun buildTeam(order: Int, flag: String, id: Long): XmlTeam {
            val ra = rankOf(flag)
            val t = regTeams[order] ?: ""
            val tWins = attr(t, "Wins").toIntOrNull() ?: 0
            val tLosses = attr(t, "Losses").toIntOrNull() ?: 0
            return XmlTeam(
                flag = flag, teamId = id, order = order,
                rank = attr(ra, "Place").toIntOrNull() ?: 0,
                played = attr(ra, "MatchPlayed").toIntOrNull() ?: (tWins + tLosses),
                wins = attr(ra, "Wins").toIntOrNull() ?: tWins,
                losses = attr(ra, "Losses").toIntOrNull() ?: tLosses,
                pointsAvg = attr(t, "PointsAverage"),
                reboundsAvg = attr(t, "ReboundsAverage"),
                assistsAvg = attr(t, "AssistsAverage"),
                stealsAvg = attr(t, "StealsAverage"),
                fgPct = pctText(attr(t, "FG_Percentage")),
                seasonPlayers = playersByOrder[order].orEmpty(),
            )
        }

        // 历史交锋（历史总胜/负；XML 的 SeasonHomeWins 含未赛场次，不用）
        val h2hAttrs = Regex("<HeadToHead\\b([^>]*)>").find(xml)?.groupValues?.get(1) ?: ""

        // 日期：2026.12.28 → 12-28 / 12月28日 周一
        val iso = attr(mi, "MatchDate").replace('.', '-').let { if (it.length >= 10) it.take(10) else it }
        val short = if (iso.length >= 10) iso.substring(5) else iso
        var long = short
        runCatching {
            val cal = Calendar.getInstance().apply {
                time = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).parse(iso)!!
            }
            val dow = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")[cal.get(Calendar.DAY_OF_WEEK) - 1]
            long = "${cal.get(Calendar.MONTH) + 1}月${cal.get(Calendar.DAY_OF_MONTH)}日 $dow"
        }

        val comp = attr(mi, "CompInfo")
        val seasonLabel = comp.toIntOrNull()?.let { "$it-${it + 1}" } ?: comp

        return XmlInfo(
            seasonLabel = seasonLabel,
            phase = attr(mi, "Phase"),
            roundNo = attr(mi, "RoundNo").toIntOrNull() ?: 0,
            roundCn = attr(mi, "RoundCN"),
            dateShort = short,
            dateLong = long,
            venue = attr(mi, "Venue"),
            home = buildTeam(1, homeFlag, homeId),
            away = buildTeam(2, awayFlag, awayId),
            h2hHomeWins = attr(h2hAttrs, "HistoryHomeWins").toIntOrNull() ?: 0,
            h2hHomeLosses = attr(h2hAttrs, "HistoryHomeLoss").toIntOrNull() ?: 0,
        )
    }

    // ---------------- 官网前瞻文章 ----------------

    fun parseArticle(p: MatchPreview, home: String, away: String): ArticleInfo =
        parseArticle(p.blocks, home, away)

    /** 直接吃 blocks：段落 + 三列对比表 */
    fun parseArticle(blocks: List<PreviewBlock>, home: String, away: String): ArticleInfo {
        val paras = blocks.filterIsInstance<PreviewBlock.Paragraph>().map { it.text.trim() }.filter { it.isNotEmpty() }
        val tables = blocks.filterIsInstance<PreviewBlock.CompareTable>()

        fun rowsOf(t: PreviewBlock.CompareTable): List<PreviewCompareRow> =
            t.rows.mapNotNull { r ->
                val label = normalizeLabel(r.label)
                val hv = normalizeValue(r.homeValue, label)
                val av = normalizeValue(r.awayValue, label)
                if (label.isBlank() || (hv.isBlank() && av.isBlank())) null else PreviewCompareRow(label, hv, av)
            }

        val seasonTable = tables.firstOrNull { it.title.contains("本赛季") || it.title.contains("常规赛") }
        val last5Table = tables.firstOrNull { it.title.contains("近五") || it.title.contains("近5") || it.title.contains("近 5") }

        // 历史交锋文字
        val totalRe = Regex("一共交手\\s*(\\d+)\\s*次[，,]\\s*[^，。]*?(\\d+)\\s*胜\\s*(\\d+)\\s*负")
        val lastRe = Regex("上赛季[^，。]*?交手\\s*(\\d+)\\s*次[，,]\\s*[^，。]*?(\\d+)\\s*胜\\s*(\\d+)\\s*负")
        // 本赛季已交手的情况（文章原文；赛程缺失时的兜底）
        val seasonRe = Regex("本赛季[^，。]{0,8}?交手\\s*(\\d+)\\s*次[，,]\\s*[^，。]*?(\\d+)\\s*胜\\s*(\\d+)\\s*负")
        var h2hTotal: PreviewH2H? = null
        var h2hLast: PreviewH2H? = null
        var h2hSeason: PreviewH2H? = null
        for (t in paras) {
            val mt = totalRe.find(t)
            if (mt != null && h2hTotal == null) {
                val n = mt.groupValues[1].toIntOrNull() ?: 0
                val w = mt.groupValues[2].toIntOrNull() ?: 0
                val l = mt.groupValues[3].toIntOrNull() ?: 0
                h2hTotal = PreviewH2H("历史总计", "共 $n 次", w, l, n)
            }
            val ml = lastRe.find(t)
            if (ml != null && h2hLast == null) {
                val n = ml.groupValues[1].toIntOrNull() ?: 0
                val w = ml.groupValues[2].toIntOrNull() ?: 0
                val l = ml.groupValues[3].toIntOrNull() ?: 0
                h2hLast = PreviewH2H("上赛季", "共 $n 次", w, l, n)
            }
            val mseason = seasonRe.find(t)
            if (mseason != null && h2hSeason == null) {
                val n = mseason.groupValues[1].toIntOrNull() ?: 0
                val w = mseason.groupValues[2].toIntOrNull() ?: 0
                val l = mseason.groupValues[3].toIntOrNull() ?: 0
                h2hSeason = PreviewH2H("本赛季", "共 $n 次", w, l, n)
            }
        }

        // 核心球员 & 里程碑
        val starRe = Regex("^(.+?)：本赛季常规赛出战\\s*(\\d+)\\s*场，场均上场\\s*([\\d.]+)\\s*分钟，得到(.+?)。?$")
        val msRe = Regex("^(.+?)CBA生涯(.+?)总计为\\s*(\\d+)\\s*([^，,]+)[，,](.+)$")
        val homeStars = mutableListOf<PreviewStar>()
        val awayStars = mutableListOf<PreviewStar>()
        val milestones = mutableListOf<PreviewMilestone>()
        var section = 0 // 1=主队 2=客队（由“队名：”小节标题决定）
        for (p in paras) {
            if (p.endsWith("：") || p.endsWith(":")) {
                val name = p.dropLast(1).trim()
                section = when {
                    sameTeam(name, away) -> 2
                    sameTeam(name, home) -> 1
                    else -> 0
                }
                continue
            }
            val ms = starRe.find(p)
            if (ms != null) {
                if (section == 0) continue
                val (pts, reb, ast) = parseStarStats(ms.groupValues[4])
                val star = PreviewStar(
                    name = ms.groupValues[1].trim(),
                    games = ms.groupValues[2].toIntOrNull() ?: 0,
                    minutes = ms.groupValues[3],
                    points = pts, rebounds = reb, assists = ast,
                )
                if (section == 2) awayStars.add(star) else homeStars.add(star)
                continue
            }
            val mm = msRe.find(p)
            if (mm != null) {
                val who = mm.groupValues[1].trim()
                val stat = mm.groupValues[2].trim()
                val num = mm.groupValues[3]
                val unit = mm.groupValues[4].trim()
                val rest = mm.groupValues[5]
                val rank = Regex("第(\\d+)位").find(rest)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                val tied = rest.contains("并列")
                val gapM = Regex("还差\\s*(\\d+)\\s*([^。，,]+)").find(rest)
                val gap = if (gapM != null && rank > 1) "距第 ${rank - 1} 差 ${gapM.groupValues[1]} ${gapM.groupValues[2].trim()}" else ""
                milestones.add(PreviewMilestone(who, stat, "$num $unit", rank, tied, gap))
            }
        }

        return ArticleInfo(
            seasonCompare = seasonTable?.let { rowsOf(it) }.orEmpty(),
            last5Compare = last5Table?.let { rowsOf(it) }.orEmpty(),
            h2hTotal = h2hTotal,
            h2hLastSeason = h2hLast,
            h2hSeason = h2hSeason,
            homeStars = homeStars,
            awayStars = awayStars,
            milestones = milestones,
        )
    }

    /** "23.2分、4.6个篮板、3.1次助攻、1.3次抢断" → 分 / 板 / 助（版面只展示三项，避免折行） */
    private fun parseStarStats(raw: String): Triple<String, String, String> {
        var pts = ""; var reb = ""; var ast = ""
        for (s in raw.split("、")) {
            val num = Regex("([\\d.]+)").find(s)?.groupValues?.get(1) ?: continue
            when {
                s.contains("篮板") -> reb = num
                s.contains("助攻") -> ast = num
                s.contains("抢断") -> { /* 不展示 */ }
                s.contains("盖帽") -> { /* 不展示 */ }
                s.contains("分") -> pts = num
            }
        }
        return Triple(pts.ifBlank { "0" }, reb.ifBlank { "0" }, ast.ifBlank { "0" })
    }

    private fun normalizeLabel(raw: String): String {
        val s = raw.trim()
        return when {
            s.contains("胜") && s.contains("负") -> "胜 / 负"
            else -> s
        }
    }

    /** "13/5" → "13胜 5负"；其余原样 */
    private fun normalizeValue(raw: String, label: String): String {
        val s = raw.trim()
        if (label != "胜 / 负") return s
        val m = Regex("(\\d+)\\s*/\\s*(\\d+)").find(s)
        if (m != null) return "${m.groupValues[1]}胜 ${m.groupValues[2]}负"
        val m2 = Regex("(\\d+)\\s*胜\\s*(\\d+)\\s*负").find(s)
        if (m2 != null) return "${m2.groupValues[1]}胜 ${m2.groupValues[2]}负"
        return s
    }

    // ---------------- 近期缺阵（出场记录推断） ----------------

    /**
     * 赛季轮换球员（出场数 ≥ 球队场次 60% 且场均 ≥15 分钟）在最近 [lastGames] 场全部 0 出场。
     * lastGames 按时间倒序，每项为该场该队全部球员统计；只传成功拉到 summary 的场次。
     * 依据出场记录推断，不代表官方伤情（可能是伤病、轮休或注册原因）。
     */
    fun findAbsent(team: XmlTeam?, lastGames: List<List<PlayerStat>>): List<PreviewAbsent> {
        if (team == null || lastGames.isEmpty()) return emptyList()
        val seasonGames = if (team.played > 0) team.played else (team.seasonPlayers.maxOfOrNull { it.games } ?: 0)
        if (seasonGames <= 0) return emptyList()
        val minGames = maxOf(3, ceil(seasonGames * 0.6).toInt())
        return team.seasonPlayers
            .filter { it.games >= minGames && it.minutesAvg >= 15.0 }
            .filter { p ->
                lastGames.all { rows ->
                    val hit = rows.firstOrNull { sameName(it.name, p.name) }
                    hit == null || hit.minutes.isBlank()
                }
            }
            .sortedByDescending { it.minutesAvg }
            .map {
                PreviewAbsent(
                    name = it.name, number = it.number, games = it.games,
                    minutesAvg = it.minutesAvg, pointsAvg = it.pointsAvg,
                    reboundsAvg = it.reboundsAvg, assistsAvg = it.assistsAvg,
                    streak = lastGames.size,
                )
            }
    }

    // ---------------- 组装 ----------------

    fun build(
        game: ScheduleGame,
        article: MatchPreview?,
        xml: XmlInfo?,
        art: ArticleInfo?,
        homeLast: PreviewLastGame?,
        awayLast: PreviewLastGame?,
        homeAbsent: List<PreviewAbsent>,
        awayAbsent: List<PreviewAbsent>,
        homeLogo: String,
        awayLogo: String,
        h2hSeasonGames: List<PreviewH2HGame> = emptyList(),
        seasonScheduleLoaded: Boolean = true,
        homeStreak: String = "",
        awayStreak: String = "",
        focus: PlayerFocus? = null,
        roster: List<RosterPlayer> = emptyList(),
    ): PreviewInsight {
        val home = game.home.ifBlank { xml?.home?.flag.orEmpty() }
        val away = game.away.ifBlank { xml?.away?.flag.orEmpty() }
        val kickoff = game.time.drop(11).take(5).takeIf { it.length == 5 && it[2] == ':' } ?: ""
        val dateShort = xml?.dateShort?.takeIf { it.isNotBlank() } ?: game.time.drop(5).take(5)
        val seasonLabel = xml?.seasonLabel.orEmpty()
        val roundNo = xml?.roundNo ?: game.round
        val roundCn = xml?.roundCn.orEmpty().ifBlank { if (roundNo > 0) "第${roundNo}轮" else "" }
        val last5Note = seasonLabel.substringBefore("-").toIntOrNull()?.let { s ->
            "${s - 1}-${s % 100} 至 $s-${(s + 1) % 100}"
        } ?: ""

        val h2hTotal = art?.h2hTotal ?: xml?.let {
            val w = it.h2hHomeWins; val l = it.h2hHomeLosses
            if (w + l > 0) PreviewH2H("历史总计", "共 ${w + l} 次", w, l) else null
        }
        // 本赛季交手 = 常规赛 + 季后赛（h2hSeasonGames 已由赛程按 ScheduleTypeID 1/2 过滤）。
        // 赛程拉取成功时以赛程逐场结果为准（即使 0 场也不用文章口径冒充，防把季前赛算进来）；仅赛程缺失时才用文章原文兜底。
        val h2hSeason: PreviewH2H? = when {
            h2hSeasonGames.isNotEmpty() -> {
                val w = h2hSeasonGames.count { it.win }
                val l = h2hSeasonGames.size - w
                PreviewH2H("本赛季", "共 ${h2hSeasonGames.size} 次", w, l)
            }
            seasonScheduleLoaded -> null
            else -> art?.h2hSeason
        }
        val seasonCompare: List<PreviewCompareRow> = art?.seasonCompare?.takeIf { it.isNotEmpty() }
            ?: xml?.let { x ->
                listOf(
                    PreviewCompareRow("胜 / 负", "${x.home.wins}胜 ${x.home.losses}负", "${x.away.wins}胜 ${x.away.losses}负"),
                    PreviewCompareRow("得分", x.home.pointsAvg, x.away.pointsAvg),
                    PreviewCompareRow("篮板", x.home.reboundsAvg, x.away.reboundsAvg),
                    PreviewCompareRow("助攻", x.home.assistsAvg, x.away.assistsAvg),
                    PreviewCompareRow("抢断", x.home.stealsAvg, x.away.stealsAvg),
                    PreviewCompareRow("命中率", x.home.fgPct, x.away.fgPct),
                ).filter { it.home.isNotBlank() || it.away.isNotBlank() }
            }.orEmpty()

        fun xmlStars(team: XmlTeam?): List<PreviewStar> =
            team?.seasonPlayers.orEmpty().filter { it.games > 0 }
                .sortedByDescending { it.pointsAvg }.take(3).map {
                    PreviewStar(it.name, it.games, d1(it.minutesAvg), d1(it.pointsAvg), d1(it.reboundsAvg), d1(it.assistsAvg))
                }
        val homeStars = art?.homeStars?.takeIf { it.isNotEmpty() } ?: xmlStars(xml?.home)
        val awayStars = art?.awayStars?.takeIf { it.isNotEmpty() } ?: xmlStars(xml?.away)
        val starsFromXml = art?.homeStars.isNullOrEmpty() || art?.awayStars.isNullOrEmpty()

        return PreviewInsight(
            scheduleId = game.scheduleId,
            homeTeam = home, awayTeam = away,
            homeLogo = homeLogo, awayLogo = awayLogo,
            seasonLabel = seasonLabel,
            phase = xml?.phase.orEmpty().ifBlank { "常规赛" },
            roundCn = roundCn,
            roundNo = roundNo,
            homeStreak = homeStreak,
            awayStreak = awayStreak,
            dateShort = dateShort,
            dateLong = xml?.dateLong.orEmpty(),
            timeText = if (kickoff.isNotBlank()) "$kickoff 开赛" else "",
            venue = xml?.venue.orEmpty(),
            homeRank = xml?.home?.rank ?: 0,
            awayRank = xml?.away?.rank ?: 0,
            homeWins = xml?.home?.wins ?: 0,
            homeLosses = xml?.home?.losses ?: 0,
            awayWins = xml?.away?.wins ?: 0,
            awayLosses = xml?.away?.losses ?: 0,
            seasonGames = xml?.home?.played ?: 0,
            h2hTotal = h2hTotal,
            h2hLastSeason = art?.h2hLastSeason,
            h2hSeason = h2hSeason,
            h2hSeasonGames = h2hSeasonGames,
            seasonCompare = seasonCompare,
            last5Compare = art?.last5Compare.orEmpty(),
            last5Note = last5Note,
            homeStars = homeStars,
            awayStars = awayStars,
            starsFromXml = starsFromXml,
            homeLastGame = homeLast,
            awayLastGame = awayLast,
            homeAbsent = homeAbsent,
            awayAbsent = awayAbsent,
            milestones = art?.milestones.orEmpty(),
            focus = focus,
            roster = roster,
            articleTitle = article?.title.orEmpty(),
        )
    }
}
