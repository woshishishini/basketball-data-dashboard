package com.example.cbalive.domain

import com.example.cbalive.data.CourtPlayer
import com.example.cbalive.data.LogCategory
import com.example.cbalive.data.LogEntry

/**
 * 贝泰 summary 的 OnCourt 是瞬时场上五人快照，公网没有换人事件流。
 * 本对象按 scheduleId 保存上一轮快照，连续轮询差分出「换上 / 换下」：
 *   - 新出现 = 换上，消失 = 换下，同队按名单顺序一一配对
 *   - 首帧只建基线不产事件；OnCourt 全空（未开赛/已结束）清基线
 *   - 时钟用轮询时刻，不是精确换人秒表；两次轮询间的多次换人只反映净变化
 */
object OnCourtDiff {

    data class Snap(
        val home: Map<Long, CourtPlayer> = emptyMap(),
        val away: Map<Long, CourtPlayer> = emptyMap(),
    )

    private val prev = mutableMapOf<Long, Snap>()
    private var seq = 0

    fun reset(scheduleId: Long) {
        prev.remove(scheduleId)
    }

    fun resetAll() {
        prev.clear()
    }

    fun diff(
        scheduleId: Long,
        home: List<CourtPlayer>,
        away: List<CourtPlayer>,
        quarter: Int,
        clock: String,
    ): List<LogEntry> {
        val curHome = home.mapNotNull { p -> p.playerId?.let { it to p } }.toMap()
        val curAway = away.mapNotNull { p -> p.playerId?.let { it to p } }.toMap()
        if (curHome.isEmpty() && curAway.isEmpty()) {
            prev.remove(scheduleId)
            return emptyList()
        }
        val last = prev[scheduleId]
        prev[scheduleId] = Snap(curHome, curAway)
        if (last == null) return emptyList()

        val result = mutableListOf<LogEntry>()
        fun emit(side: Int, before: Map<Long, CourtPlayer>, now: Map<Long, CourtPlayer>) {
            val ins = (now.keys - before.keys).mapNotNull { now[it] }
            val outs = (before.keys - now.keys).mapNotNull { before[it] }
            for (i in 0 until maxOf(ins.size, outs.size)) {
                val pIn = ins.getOrNull(i)
                val pOut = outs.getOrNull(i)
                seq++
                result += LogEntry(
                    id = "bt-sub-$scheduleId-$seq",
                    quarter = quarter,
                    clock = clock,
                    category = LogCategory.SUBSTITUTION,
                    text = listOfNotNull(
                        pOut?.let { "换下 ${it.name}" },
                        pIn?.let { "换上 ${it.name}" },
                    ).joinToString("，"),
                    homeScore = 0,
                    awayScore = 0,
                    substitutionIn = pIn?.name,
                    substitutionOut = pOut?.name,
                    side = side,
                )
            }
        }
        emit(1, last.home, curHome)
        emit(2, last.away, curAway)
        return result
    }
}
