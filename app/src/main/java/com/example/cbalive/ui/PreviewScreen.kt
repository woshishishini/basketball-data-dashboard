package com.example.cbalive.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.cbalive.data.PreviewAbsent
import com.example.cbalive.data.PreviewCompareRow
import com.example.cbalive.data.PreviewH2H
import com.example.cbalive.data.PreviewH2HGame
import com.example.cbalive.data.PreviewInsight
import com.example.cbalive.data.PreviewLastGame
import com.example.cbalive.data.PreviewLastPlayer
import com.example.cbalive.data.PreviewMilestone
import com.example.cbalive.data.PreviewStar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

// 赛前前瞻版面配色（浅色，与 App 整体浅色主题一致）

/** 球队主色（保证浅底可读、主客可区分）；未收录的球队用主红客蓝兜底 */
private val PvTeamColors = mapOf(
    "浙江浙商证券" to Color(0xFFC62828),
    "浙江稠州金租" to Color(0xFFD32F2F),
    "青岛崂山啤酒" to Color(0xFF1565C0),
    "山东高速" to Color(0xFF3949AB),
    "辽宁本钢" to Color(0xFF2E7D32),
    "北京首钢" to Color(0xFF1A237E),
    "北京控股" to Color(0xFF6A1B9A),
    "上海久事" to Color(0xFF00838F),
    "山西汾酒" to Color(0xFFBF360C),
    "深圳马可波罗" to Color(0xFFAD1457),
    "广州智都集团" to Color(0xFFEF6C00),
    "广东东阳光" to Color(0xFFB71C1C),
    "福建晋江文旅" to Color(0xFF00897B),
    "新疆广汇能源" to Color(0xFF283593),
    "长白山恩都里" to Color(0xFF5D4037),
    "江苏肯帝亚" to Color(0xFF0277BD),
    "天津先行者" to Color(0xFF4527A0),
    "南京同曦宙光" to Color(0xFF2E7D32),
    "宁波町渥" to Color(0xFFC2185B),
    "四川锦城" to Color(0xFF00695C),
)

private fun pvColors(home: String, away: String): Pair<Color, Color> {
    val h = PvTeamColors[home] ?: AppHomeFallback
    var a = PvTeamColors[away] ?: AppAwayFallback
    val dist = abs(h.red - a.red) + abs(h.green - a.green) + abs(h.blue - a.blue)
    if (dist < 0.45f) a = if (h.blue > h.red) AppHomeFallback else AppAwayFallback
    return h to a
}

private fun fmt1(v: Double): String = String.format(Locale.CHINA, "%.1f", v)

/** 赛前前瞻整页（由 CbaApp 的 SCREEN_PREVIEW 分支渲染） */
@Composable
fun PreviewInsightScreen(vm: MainViewModel) {
    val insight by vm.previewInsight.collectAsState()
    val loading by vm.previewLoading.collectAsState()
    val error by vm.previewError.collectAsState()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val data = insight
        when {
            data != null -> PreviewContent(data)
            loading -> Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(10.dp))
                Text("正在整理赛前数据…", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
            }
            else -> Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("赛前前瞻加载失败", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(error ?: "", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { vm.reloadPreview() }) { Text("重试") }
            }
        }
    }
}

@Composable
private fun PreviewContent(d: PreviewInsight) {
    val (homeC, awayC) = remember(d.homeTeam, d.awayTeam) { pvColors(d.homeTeam, d.awayTeam) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        HeroCard(d, homeC, awayC)

        // 1. 历史交锋
        d.h2hTotal?.let { h2h ->
            val note = when {
                h2h.homeWins > h2h.homeLosses -> "${d.homeTeam} 占优"
                h2h.homeWins < h2h.homeLosses -> "${d.awayTeam} 占优"
                else -> "双方平分秋色"
            }
            PvSectionTitle("历史交锋", note, barColor = homeC)
            PvCard {
                H2HRow("历史总计", h2h, homeC, awayC)
                d.h2hLastSeason?.let {
                    PvDivider()
                    H2HRow("上赛季", it, homeC, awayC)
                }
                PvDivider()
                val seasonH2H = d.h2hSeason
                if (seasonH2H != null) {
                    H2HRow("本赛季", seasonH2H, homeC, awayC)
                    if (d.h2hSeasonGames.isNotEmpty()) SeasonMeetings(d.h2hSeasonGames, homeC, awayC)
                } else {
                    SeasonNoMeeting()
                }
            }
        }

        // 2. 本赛季场均对比
        if (d.seasonCompare.isNotEmpty()) {
            PvSectionTitle("本赛季场均对比", if (d.seasonGames > 0) "常规赛 ${d.seasonGames} 场" else "")
            PvCard {
                d.seasonCompare.forEachIndexed { i, row ->
                    if (i > 0) PvDivider()
                    CompareRowView(row, homeC, awayC)
                }
            }
        }

        // 3. 近五次交锋
        if (d.last5Compare.isNotEmpty()) {
            PvSectionTitle("近五次交锋", d.last5Note)
            PvCard {
                d.last5Compare.forEachIndexed { i, row ->
                    if (i > 0) PvDivider()
                    CompareRowView(row, homeC, awayC)
                }
            }
        }

        // 4. 核心球员 · 本赛季场均
        if (d.homeStars.isNotEmpty() || d.awayStars.isNotEmpty()) {
            val perTeam = max(d.homeStars.size, d.awayStars.size)
            PvSectionTitle("核心球员 · 本赛季场均", if (d.starsFromXml) "每队 $perTeam 人 · 贝泰赛季数据" else "每队 $perTeam 人")
            PvCard {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 10.dp)) {
                    StarColumn(d.homeTeam, d.homeStars, homeC, Modifier.weight(1f).padding(end = 10.dp))
                    Box(Modifier.fillMaxHeight().width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    StarColumn(d.awayTeam, d.awayStars, awayC, Modifier.weight(1f).padding(start = 12.dp))
                }
            }
        }

        // 5. 上一场表现 · 重点球员
        if (d.homeLastGame != null || d.awayLastGame != null) {
            PvSectionTitle("上一场表现 · 重点球员", "每队 3 人")
            PvCard(border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.42f))) {
                var first = true
                d.homeLastGame?.let { g ->
                    if (!first) PvDivider()
                    first = false
                    LastGameBlock(g, homeC)
                }
                d.awayLastGame?.let { g ->
                    if (!first) PvDivider()
                    first = false
                    LastGameBlock(g, awayC)
                }
            }
        }

        // 6. 近期缺阵（出场记录推断）
        val absentGroups = listOf(
            Triple(d.homeTeam, homeC, d.homeAbsent),
            Triple(d.awayTeam, awayC, d.awayAbsent),
        ).filter { it.third.isNotEmpty() }
        if (absentGroups.isNotEmpty()) {
            val streak = absentGroups.maxOf { g -> g.third.maxOf { it.streak } }
            PvSectionTitle("近期缺阵", "近 $streak 场未出场 · 赛季场均 ≥15 分钟")
            PvCard(border = BorderStroke(1.5.dp, AppWarn.copy(alpha = 0.38f))) {
                absentGroups.forEachIndexed { idx, g ->
                    if (idx > 0) PvDivider()
                    AbsenceBlock(g.first, g.third, g.second)
                }
                Text(
                    "依据最近出场记录推断（0 出场），可能是伤病、轮休或注册原因，以球队官方为准",
                    fontSize = 10.sp, color = MaterialTheme.colorScheme.outline, lineHeight = 14.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                )
            }
        }

        // 7. 里程碑
        if (d.milestones.isNotEmpty()) {
            PvSectionTitle("里程碑", "现役球员生涯数据")
            PvCard {
                d.milestones.forEachIndexed { i, m ->
                    if (i > 0) PvDivider()
                    MilestoneRow(m)
                }
            }
        }

        Spacer(Modifier.height(26.dp))
    }
}

// ---------------- 头图 ----------------

@Composable
private fun HeroCard(d: PreviewInsight, homeC: Color, awayC: Color) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(homeC, Color(0xFF2E1B3A), awayC)))
            .padding(start = 14.dp, end = 14.dp, top = 15.dp, bottom = 13.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildAnnotatedString {
                    if (d.seasonLabel.isNotBlank()) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color.White)) { append(d.seasonLabel) }
                        append(" 赛季")
                    }
                    if (d.phase.isNotBlank()) append(" · ${d.phase}")
                },
                fontSize = 11.sp, color = Color.White.copy(alpha = 0.74f), letterSpacing = 0.6.sp,
            )
            if (d.timeText.isNotBlank()) {
                Text(d.timeText, fontSize = 11.sp, color = Color.White.copy(alpha = 0.74f))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            HeroTeam(d.homeTeam, d.homeLogo, d.homeRank, d.homeWins, d.homeLosses, d.homeStreak, Modifier.weight(1f))
            Column(Modifier.width(64.dp).padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "VS", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold,
                    fontStyle = FontStyle.Italic, color = Color.White, letterSpacing = 1.sp,
                )
                Spacer(Modifier.height(5.dp))
                Text(d.dateShort, fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f))
            }
            HeroTeam(d.awayTeam, d.awayLogo, d.awayRank, d.awayWins, d.awayLosses, d.awayStreak, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.16f))
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(d.dateLong, d.venue).filter { it.isNotBlank() }.forEachIndexed { i, t ->
                if (i > 0) {
                    Box(
                        Modifier.padding(horizontal = 8.dp).size(3.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.45f))
                    )
                }
                Text(t, fontSize = 11.5.sp, color = Color.White.copy(alpha = 0.82f), maxLines = 1)
            }
        }
    }
}

@Composable
private fun HeroTeam(
    name: String, logo: String, rank: Int, wins: Int, losses: Int,
    streak: String = "", modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(58.dp).clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f))
                .border(1.5.dp, Color.White.copy(alpha = 0.36f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (logo.isNotBlank()) {
                AsyncImage(
                    model = logo, contentDescription = name,
                    contentScale = ContentScale.Fit, modifier = Modifier.size(42.dp),
                )
            } else {
                Text(name.take(1), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White,
            maxLines = 1, overflow = TextOverflow.Ellipsis, letterSpacing = 0.4.sp,
        )
        Spacer(Modifier.height(3.dp))
        val meta = buildList {
            if (rank > 0) add("第 $rank 名")
            if (wins + losses > 0) add("$wins 胜 $losses 负")
        }.joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(meta, fontSize = 11.sp, color = Color.White.copy(alpha = 0.72f), maxLines = 1)
        }
        if (streak.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.22f))
                    .padding(horizontal = 9.dp, vertical = 2.5.dp)
            ) {
                Text(streak, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

// ---------------- 通用容器 ----------------

@Composable
private fun PvSectionTitle(title: String, note: String = "", barColor: Color = MaterialTheme.colorScheme.primary) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 3.dp, height = 14.dp).clip(RoundedCornerShape(2.dp)).background(barColor))
        Spacer(Modifier.width(7.dp))
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, letterSpacing = 0.3.sp)
        if (note.isNotBlank()) {
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(note, fontSize = 11.sp, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PvCard(border: BorderStroke? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = border,
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp), content = content)
    }
}

@Composable
private fun PvDivider() {
    HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

// ---------------- 历史交锋 ----------------

@Composable
private fun H2HRow(label: String, h: PreviewH2H, homeC: Color, awayC: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(84.dp)) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(h.note, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.outline)
        }
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${h.homeWins}", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = homeC)
            Spacer(Modifier.width(2.dp))
            Text("胜", fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
            Box(
                Modifier.padding(horizontal = 6.dp).size(width = 16.dp, height = 1.5.dp)
                    .background(Color(0xFFD5D1E0))
            )
            Text("${h.homeLosses}", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = awayC)
            Spacer(Modifier.width(2.dp))
            Text("负", fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** 本赛季尚未交手 */
@Composable
private fun SeasonNoMeeting() {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("本赛季", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.width(84.dp))
        Text(
            "常规赛尚未交手 · 本场为赛季首次对决", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.outline,
            textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
        )
    }
}

/** 本赛季逐场交手记录（主队视角：比分在前，胜负胶囊在右） */
@Composable
private fun SeasonMeetings(games: List<PreviewH2HGame>, homeC: Color, awayC: Color) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 11.dp)
            .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 1.dp)
    ) {
        games.forEachIndexed { i, g ->
            if (i > 0) PvDivider()
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${g.date} ${if (g.isHome) "主场" else "客场"}",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.outline, modifier = Modifier.width(84.dp), maxLines = 1,
                )
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = if (g.win) homeC else awayC)) {
                            append("${g.scoreFor}-${g.scoreAgainst}")
                        }
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append("  ${g.opponent}") }
                    },
                    fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                val rc = if (g.win) AppWin else AppLose
                Box(
                    Modifier.clip(RoundedCornerShape(4.dp)).background(rc.copy(alpha = 0.10f))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(if (g.win) "胜" else "负", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = rc)
                }
            }
        }
    }
}

// ---------------- 对比条 ----------------

/** 胜/负 取胜率，其余取数值（去 %） */
private fun compareValue(label: String, raw: String): Double? {
    val s = raw.trim()
    if (label.contains("胜")) {
        val m = Regex("(\\d+)\\s*胜\\s*(\\d+)\\s*负").find(s)
        if (m != null) {
            val w = m.groupValues[1].toDoubleOrNull() ?: return null
            val l = m.groupValues[2].toDoubleOrNull() ?: return null
            return if (w + l > 0) w / (w + l) else null
        }
        val m2 = Regex("(\\d+)\\s*/\\s*(\\d+)").find(s)
        if (m2 != null) {
            val w = m2.groupValues[1].toDoubleOrNull() ?: return null
            val l = m2.groupValues[2].toDoubleOrNull() ?: return null
            return if (w + l > 0) w / (w + l) else null
        }
        return null
    }
    return s.replace("%", "").trim().toDoubleOrNull()
}

@Composable
private fun CompareRowView(row: PreviewCompareRow, homeC: Color, awayC: Color) {
    val hv = compareValue(row.label, row.home)
    val av = compareValue(row.label, row.away)
    val homeLead = hv != null && av != null && hv > av + 1e-6
    val awayLead = hv != null && av != null && av > hv + 1e-6
    val maxV = max(hv ?: 0.0, av ?: 0.0)
    val hFrac = if (maxV > 0 && hv != null) (hv / maxV).toFloat().coerceIn(0.03f, 1f) else 0f
    val aFrac = if (maxV > 0 && av != null) (av / maxV).toFloat().coerceIn(0.03f, 1f) else 0f
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.home, modifier = Modifier.width(82.dp), textAlign = TextAlign.End,
                fontSize = if (homeLead) 16.sp else 15.sp,
                fontWeight = if (homeLead) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (homeLead) homeC else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            )
            Text(
                row.label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                fontSize = 12.sp, color = MaterialTheme.colorScheme.outline, maxLines = 1,
            )
            Text(
                row.away, modifier = Modifier.width(82.dp), textAlign = TextAlign.Start,
                fontSize = if (awayLead) 16.sp else 15.sp,
                fontWeight = if (awayLead) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (awayLead) awayC else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            )
        }
        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            // 领先一侧全色，落后一侧淡显；打平两侧都全色
            TrackBar(hFrac, homeC, if (awayLead) 0.52f else 1f, alignEnd = true, modifier = Modifier.weight(1f))
            TrackBar(aFrac, awayC, if (homeLead) 0.52f else 1f, alignEnd = false, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun TrackBar(fraction: Float, color: Color, alpha: Float, alignEnd: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.height(5.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (fraction > 0f) {
            Box(
                Modifier.align(if (alignEnd) Alignment.CenterEnd else Alignment.CenterStart)
                    .fillMaxWidth(fraction).fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(color.copy(alpha = alpha))
            )
        }
    }
}

// ---------------- 核心球员 ----------------

@Composable
private fun StarColumn(team: String, stars: List<PreviewStar>, color: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.dp)).background(color))
            Spacer(Modifier.width(5.dp))
            Text(
                team, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(2.dp))
        if (stars.isEmpty()) {
            Text("暂无数据", fontSize = 11.sp, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(vertical = 8.dp))
        }
        stars.forEachIndexed { i, p ->
            if (i > 0) PvDivider()
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        p.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("${p.games} 场 · ${p.minutes} 分钟", fontSize = 10.sp, color = MaterialTheme.colorScheme.outline, maxLines = 1)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) {
                            append(p.points)
                        }
                        append(" 分 · ${p.rebounds} 板 · ${p.assists} 助")
                    },
                    fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
    }
}

// ---------------- 上一场表现 ----------------

@Composable
private fun LastGameBlock(g: PreviewLastGame, color: Color) {
    Column(Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text(g.team, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Text(
                buildAnnotatedString {
                    append("${g.date} ${if (g.isAway) "客场" else "主场"} ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) {
                        append("${g.scoreFor}-${g.scoreAgainst}")
                    }
                    append(" ${g.opponent}")
                },
                fontSize = 11.sp, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            val rc = if (g.win) AppWin else AppLose
            Box(
                Modifier.clip(RoundedCornerShape(4.dp)).background(rc.copy(alpha = 0.10f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            ) {
                Text(if (g.win) "胜" else "负", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = rc)
            }
        }
        Spacer(Modifier.height(2.dp))
        g.players.forEachIndexed { i, p ->
            if (i > 0) PvDivider()
            LastPlayerRow(p, color)
        }
        val foot = "${g.date} ${if (g.isAway) "客场" else "主场"} ${g.margin} 分" +
            (if (g.win) (if (g.margin <= 5) "险胜" else "取胜") else "不敌") +
            "，全队 ${g.scoreFor} 分"
        Text(
            foot, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(start = 2.dp, top = 2.dp, bottom = 6.dp),
        )
    }
}

@Composable
private fun LastPlayerRow(p: PreviewLastPlayer, color: Color) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(p.number.ifBlank { "-" }, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = color)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    p.name, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                Text(p.minutes.ifBlank { "—" }, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.outline)
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)) {
                            append(p.points.toString())
                        }
                        withStyle(SpanStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) {
                            append(" 分")
                        }
                    },
                    maxLines = 1,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    otherStats(p), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                Text("投篮 ${p.fgMade}/${p.fgAttempt}", fontSize = 10.5.sp, color = MaterialTheme.colorScheme.outline, maxLines = 1)
            }
        }
    }
}

private fun otherStats(p: PreviewLastPlayer): String {
    val parts = mutableListOf<String>()
    if (p.rebounds > 0) parts.add("${p.rebounds} 板")
    if (p.assists > 0) parts.add("${p.assists} 助")
    if (p.steals > 0) parts.add("${p.steals} 断")
    if (p.blocks > 0) parts.add("${p.blocks} 帽")
    return if (parts.isEmpty()) "0 板 · 0 助" else parts.joinToString(" · ")
}

// ---------------- 近期缺阵 ----------------

@Composable
private fun AbsenceBlock(team: String, list: List<PreviewAbsent>, color: Color) {
    Column(Modifier.fillMaxWidth().padding(top = 11.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text(team, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            Text("${list.size} 人", fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
        }
        Spacer(Modifier.height(4.dp))
        list.forEachIndexed { i, p ->
            if (i > 0) PvDivider()
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(AppWarn.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(p.number.ifBlank { "-" }, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = AppLose)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "赛季 ${p.games} 场 · ${fmt1(p.minutesAvg)} 分钟 · ${fmt1(p.pointsAvg)} 分 ${fmt1(p.reboundsAvg)} 板 ${fmt1(p.assistsAvg)} 助",
                        fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(5.dp)).background(AppWarn.copy(alpha = 0.10f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("近 ${p.streak} 场未出场", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = AppLose, maxLines = 1)
                }
            }
        }
    }
}

// ---------------- 里程碑 ----------------

@Composable
private fun MilestoneRow(m: PreviewMilestone) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            m.who, modifier = Modifier.width(56.dp), fontSize = 12.sp,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            buildAnnotatedString {
                append("生涯 ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) { append("${m.stat} ${m.value}") }
                append(" · 历史第 ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) { append(m.rank.toString()) }
                append(" 位")
                if (m.tied) append("（并列）")
            },
            modifier = Modifier.weight(1f), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 17.sp,
        )
        if (m.gap.isNotBlank()) {
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(m.gap, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            }
        }
    }
}
