package com.example.cbalive.domain

import com.example.cbalive.data.CourtPlayer
import com.example.cbalive.data.LogEntry
import com.example.cbalive.data.PlayerStat
import org.json.JSONArray
import org.json.JSONObject

/**
 * 场上五人重放 + 球员统计解析。
 * 移植自 Python 版 core/parser.py build_on_court，并修正其 bug（Python 版 line145 误用循环变量 arr）。
 *
 * 开局五人来自 gameStart==1 首发标记；换人事件重放；匹配不到记 warning 不硬塞人。
 * 最终同队按 playerId 去重，重复时用板凳席补位，保证导播看到的五人不重复。
 */
object OnCourtTracker {

    data class OnCourtResult(
        val home: List<CourtPlayer>,
        val away: List<CourtPlayer>,
        val warnings: List<String>,
    )

    /** 名字匹配：精确 → 尾两字相同 → 包含 */
    private fun findPlayer(players: List<CourtPlayer>, name: String): CourtPlayer? {
        if (name.isBlank()) return null
        val n = name.trim()
        players.firstOrNull { it.name == n }?.let { return it }
        players.firstOrNull { p ->
            p.name.length >= 2 && n.length >= 2 &&
                (p.name.takeLast(2) == n.takeLast(2) || n.takeLast(2) == p.name.takeLast(2))
        }?.let { return it }
        players.firstOrNull { p ->
            p.name.length >= 2 && n.length >= 2 && (p.name in n || n in p.name)
        }?.let { return it }
        return null
    }

    /** 从技术统计数组构建 CourtPlayer 列表（全队） */
    private fun rosterOf(arr: JSONArray?): List<CourtPlayer> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val rawAlias = o.optString("cnAlias")
            val name = (if (rawAlias.isBlank() || rawAlias.equals("null", true)) o.optString("cnName") else rawAlias).trim()
            // 官网会返回字面量 "null" 和「团队篮板/失误」汇总行，均不是球员
            if (name.isBlank() || name.equals("null", true) || name.contains("团队")) return@mapNotNull null
            CourtPlayer(
                name = name,
                number = o.optString("number"),
                playerId = o.optLong("playerId", 0).takeIf { it != 0L },
                points = o.optInt("points"),
                fouls = o.optInt("fouls"),
            )
        }
    }

    /** 重放换人，推算最终场上五人 */
    fun buildOnCourt(boxscore: JSONObject, logs: List<LogEntry>): OnCourtResult {
        val warnings = mutableListOf<String>()
        val homeRoster = rosterOf(boxscore.optJSONArray("homeCounts"))
        val awayRoster = rosterOf(boxscore.optJSONArray("visitingCounts"))
        val namebook = mapOf(
            1 to homeRoster.associateBy { it.name }.filterKeys { it.isNotBlank() },
            2 to awayRoster.associateBy { it.name }.filterKeys { it.isNotBlank() },
        )
        val rosters = mapOf(1 to homeRoster, 2 to awayRoster)

        // 开局五人：gameStart==1
        fun starters(arr: JSONArray?): MutableList<CourtPlayer> {
            if (arr == null) return mutableListOf()
            return (0 until arr.length())
                .filter { arr.getJSONObject(it).optInt("gameStart") == 1 }
                .mapNotNull { i ->
                    val o = arr.getJSONObject(i)
                    val rawAlias = o.optString("cnAlias")
                    val name = (if (rawAlias.isBlank() || rawAlias.equals("null", true)) o.optString("cnName") else rawAlias).trim()
                    if (name.isBlank() || name.equals("null", true) || name.contains("团队")) return@mapNotNull null
                    CourtPlayer(
                        name = name,
                        number = o.optString("number"),
                        playerId = o.optLong("playerId", 0).takeIf { it != 0L },
                    )
                }.take(5).toMutableList()
        }
        val onCourt = mapOf(
            1 to starters(boxscore.optJSONArray("homeCounts")),
            2 to starters(boxscore.optJSONArray("visitingCounts")),
        )

        val subs = logs.filter { it.category == com.example.cbalive.data.LogCategory.SUBSTITUTION }
        for (e in subs) {
            val inn = e.substitutionIn ?: continue
            val out = e.substitutionOut ?: continue
            val side = if (e.side == 1) 1 else 2
            val target = onCourt.getValue(side)
            val roster = rosters.getValue(side)

            var idx = target.indexOfFirst { findPlayer(listOf(it), out) != null }
            if (idx < 0) {
                // 上场球员已在场 → 连续换人顺序倒置，跳过
                if (target.any { it.name == inn }) {
                    warnings.add("Q${e.quarter} ${e.clock} $inn 已在场，疑似连续换人顺序倒置，跳过")
                    continue
                }
                // 保底：从板凳席挑一人换下
                val onNames = target.map { it.name }
                val bench = roster.firstOrNull { it.name !in onNames }
                if (bench != null) idx = target.indexOfFirst { it.name == bench.name }
                if (idx < 0) {
                    warnings.add("Q${e.quarter} ${e.clock} $out 不在场上且无替补可换，跳过")
                    continue
                }
            }
            val incoming = namebook.getValue(side)[inn]
                ?: roster.firstOrNull { it.name == inn || findPlayer(listOf(it), inn) != null }
            target[idx] = CourtPlayer(
                name = incoming?.name ?: inn,
                number = incoming?.number ?: "",
                playerId = incoming?.playerId,
                points = incoming?.points ?: 0,
                fouls = incoming?.fouls ?: 0,
                uncertain = incoming == null,
            )
        }

        // 最终保底：按 playerId 去重，重复用板凳补位
        for ((side, target) in onCourt) {
            val seen = mutableSetOf<String>()
            val dupIdx = mutableListOf<Int>()
            target.forEachIndexed { i, p ->
                val key = (p.playerId?.toString() ?: p.name).ifBlank { "blank$i" }
                if (key in seen) dupIdx.add(i)
                seen.add(key)
            }
            if (dupIdx.isNotEmpty()) {
                val roster = rosters.getValue(side)
                val onNames = target.map { it.name }
                val bench = roster.filter { p ->
                    (p.playerId?.toString() ?: p.name) !in seen && p.name !in onNames
                }
                dupIdx.forEachIndexed { j, i ->
                    if (j < bench.size) {
                        val bp = bench[j]
                        target[i] = CourtPlayer(
                            name = bp.name, number = bp.number, playerId = bp.playerId,
                            uncertain = true,
                        )
                        warnings.add("${if (side == 1) "主" else "客"}队出现重复球员，已用替补 ${bp.name} 补位（需人工核对）")
                    }
                }
            }
        }

        return OnCourtResult(
            home = onCourt.getValue(1).take(5),
            away = onCourt.getValue(2).take(5),
            warnings = warnings,
        )
    }

    /** 解析球员技术统计（统计页用），按得分降序 */
    fun parsePlayerStats(boxscore: JSONObject): List<PlayerStat> {
        val out = mutableListOf<PlayerStat>()
        fun add(arr: JSONArray?, side: Int) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                var name = o.optString("cnAlias").ifBlank { o.optString("cnName") }
                // 官网 data-count 有「团队篮板/失误」汇总行：cnAlias 是字面量 "null"，cnName="团队篮板/失误"。
                // 不是球员，必须过滤，否则统计页出现 "null 团队篮板/失误"。
                if (name.isBlank() || name.equals("null", true) || name.contains("团队")) continue
                if (o.optLong("playerId", 0) == 0L) continue // 无 playerId 的汇总行
                out.add(PlayerStat(
                    side = side,
                    name = name,
                    number = o.optString("number"),
                    playerId = o.optLong("playerId", 0).takeIf { it != 0L },
                    points = o.optInt("points"),
                    rebounds = o.optInt("rebounds"),
                    assists = o.optInt("assists"),
                    steals = o.optInt("steals"),
                    blocks = o.optInt("blocked"),
                    turnovers = o.optInt("turnovers"),
                    fgMade = o.optInt("fieldGoals"),
                    fgAttempt = o.optInt("fieldGoalsAttempted"),
                    tpMade = o.optInt("threePointGoals"),
                    tpAttempt = o.optInt("threePointAttempted"),
                    ftMade = o.optInt("freeThrows"),
                    ftAttempt = o.optInt("freeThrowsAttempted"),
                    plusMinus = o.optInt("plusMinus"),
                ))
            }
        }
        add(boxscore.optJSONArray("homeCounts"), 1)
        add(boxscore.optJSONArray("visitingCounts"), 2)
        return out.sortedByDescending { it.points }
    }
}
