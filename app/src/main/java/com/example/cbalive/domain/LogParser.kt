package com.example.cbalive.domain

import com.example.cbalive.data.LogCategory
import com.example.cbalive.data.LogEntry
import org.json.JSONObject

/** 把官网文字播报解析成结构化日志 —— 规则来自 Python 版实测 */
object LogParser {
    private val subRegex = Regex("(.+?队)?换人[，,]\\s*(.+?)换下了(.+?)$")

    fun parse(record: JSONObject, prevHome: Int, prevAway: Int): LogEntry {
        val text = record.optString("textualFormat", "")
        val side = record.optInt("type", 1)
        val q = record.optInt("quarterNum", 1)
        val home = record.optInt("homeScore", 0)
        val away = record.optInt("visitorScore", 0)
        val mm = record.optInt("minutes", 0)
        val ss = record.optInt("seconds", 0)
        val clock = "%02d:%02d".format(mm, ss)
        val names = mutableListOf<String>()
        record.optJSONArray("playerCNNames")?.let { arr ->
            for (i in 0 until arr.length()) names.add(arr.optString(i))
        }

        var category = LogCategory.OTHER
        var points: Int? = null
        var subIn: String? = null
        var subOut: String? = null

        subRegex.find(text)?.let { m ->
            category = LogCategory.SUBSTITUTION
            subIn = m.groupValues[2].trim()
            subOut = m.groupValues[3].trim()
        }

        if (category == LogCategory.OTHER) {
            val gained = if (side == 1) home - prevHome else away - prevAway
            if (gained in 1..3) {
                category = LogCategory.SCORE
                points = gained
            } else if (text.contains("犯规")) category = LogCategory.FOUL
            else if (text.contains("暂停")) category = LogCategory.TIMEOUT
            else if (text.contains("跳球")) category = LogCategory.TIPOFF
        }

        val key = "$q-$mm-$ss-${text.take(20)}"
        return LogEntry(
            id = key, quarter = q, clock = clock, category = category, text = text,
            homeScore = home, awayScore = away, points = points,
            substitutionIn = subIn, substitutionOut = subOut,
            players = names, side = side,
        )
    }

    /** 解析一批，返回 (日志列表, 末比分) */
    fun parseAll(records: List<JSONObject>): Pair<List<LogEntry>, Pair<Int, Int>> {
        val out = mutableListOf<LogEntry>()
        var ph = 0
        var pa = 0
        for (r in records) {
            val e = parse(r, ph, pa)
            out.add(e)
            ph = e.homeScore
            pa = e.awayScore
        }
        return out to (ph to pa)
    }

    fun displayText(e: LogEntry): String = when (e.category) {
        LogCategory.SUBSTITUTION ->
            "${e.substitutionIn ?: "?"} ↑ / ${e.substitutionOut ?: "?"} ↓"
        else -> e.text
    }

    /** JSON 序列化（Room 离线缓存用） */
    fun toJson(e: LogEntry): JSONObject = JSONObject().apply {
        put("id", e.id); put("quarter", e.quarter); put("clock", e.clock)
        put("category", e.category.name); put("text", e.text)
        put("homeScore", e.homeScore); put("awayScore", e.awayScore)
        put("side", e.side)
        e.points?.let { put("points", it) }
        e.substitutionIn?.let { put("subIn", it) }
        e.substitutionOut?.let { put("subOut", it) }
        put("players", org.json.JSONArray(e.players))
    }

    fun fromJson(o: JSONObject): LogEntry = LogEntry(
        id = o.optString("id"),
        quarter = o.optInt("quarter"),
        clock = o.optString("clock"),
        category = runCatching { LogCategory.valueOf(o.optString("category")) }
            .getOrDefault(LogCategory.OTHER),
        text = o.optString("text"),
        homeScore = o.optInt("homeScore"),
        awayScore = o.optInt("awayScore"),
        points = if (o.has("points")) o.optInt("points") else null,
        substitutionIn = if (o.has("subIn")) o.optString("subIn") else null,
        substitutionOut = if (o.has("subOut")) o.optString("subOut") else null,
        players = o.optJSONArray("players")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }
        } ?: emptyList(),
        side = o.optInt("side", 1),
    )
}
