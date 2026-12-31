package com.example.cbalive.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 统一设计语言 v2.1「本色聚焦」（2026-12-29）：
 *  - 品牌主色竞技红 #C8102E；浅色 = 冷灰白底 + 纯白卡，深色 = #0B0C10 底 + #151721 卡
 *  - 圆角：卡片 medium(20dp)、Hero/大容器 large(24dp)；卡片零阴影
 *  - 数字统一 tnum 等宽；禁止卡片级渐变与黑白反色块
 */

// ---------------- 语义色（支持 @Composable 读取时随深浅主题自动调整） ----------------

/** 判断当前主题是否深色（按背景亮度） */
private val isDarkSurface: Boolean
    @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** 胜（绿）：深色下提亮保证对比度 */
val AppWin: Color
    @Composable get() = if (isDarkSurface) Color(0xFF34C77B) else Color(0xFF0E7A46)
/** 负 / 险（暖橙） */
val AppLose: Color
    @Composable get() = if (isDarkSurface) Color(0xFFF5A623) else Color(0xFF9A5A00)
/** 警示（推断、伤停、存疑） */
val AppWarn: Color
    @Composable get() = if (isDarkSurface) Color(0xFFF5A623) else Color(0xFFB26A00)
/** 缺省主客色：球衣色数据缺失时回退「主红客蓝」（用户规则） */
val AppHomeFallback = Color(0xFFC62828)
val AppAwayFallback = Color(0xFF1565C0)
/** 直播中 / 错误红 */
val AppLiveRed = Color(0xFFD32F2F)

// ---------------- 字阶与数字等宽 ----------------

/** 等宽数字样式：统计表、比分、时间列强制使用，轮询刷新不跳动 */
val TnumStyle = TextStyle(fontFeatureSettings = "tnum")

val ScoreDisplayStyle = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
val MetricNumStyle = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")

// ---------------- 主题 ----------------

/** 品牌红浅色主题：背景 #F5F6FA，卡片纯白 #FFFFFF，内嵌层 #F7F8FA */
val CbaLightColors = lightColorScheme(
    primary = Color(0xFFC8102E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF5E6E8),
    onPrimaryContainer = Color(0xFFC8102E),
    secondary = Color(0xFF4A4E5A),
    secondaryContainer = Color(0xFFEDF0F7),
    onSecondaryContainer = Color(0xFF1C1F26),
    tertiary = Color(0xFF2B5BFF),
    background = Color(0xFFF5F6FA),
    onBackground = Color(0xFF111318),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111318),
    surfaceVariant = Color(0xFFF1F2F6),
    onSurfaceVariant = Color(0xFF6E7380),
    surfaceContainerLow = Color(0xFFF7F8FA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF1F2F6),
    outline = Color(0xFF8A8F9B),
    outlineVariant = Color(0xFFE8EAF0),
    error = Color(0xFFC8102E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF5E6E8),
    onErrorContainer = Color(0xFF8F0F24),
)

/** 夜场深色主题：背景 #0B0C10，卡片 #151721，内嵌层 #1C1E29（不做反色跳色块） */
val CbaDarkColors = darkColorScheme(
    primary = Color(0xFFC8102E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF3A141B),
    onPrimaryContainer = Color(0xFFFF8A95),
    secondary = Color(0xFFA6ABB8),
    secondaryContainer = Color(0xFF232634),
    onSecondaryContainer = Color(0xFFE6E8F0),
    tertiary = Color(0xFF7EA4FF),
    background = Color(0xFF0B0C10),
    onBackground = Color(0xFFF4F5F8),
    surface = Color(0xFF151721),
    onSurface = Color(0xFFF4F5F8),
    surfaceVariant = Color(0xFF232634),
    onSurfaceVariant = Color(0xFF9498A6),
    surfaceContainerLow = Color(0xFF1C1E29),
    surfaceContainerLowest = Color(0xFF151721),
    surfaceContainer = Color(0xFF151721),
    surfaceContainerHigh = Color(0xFF232634),
    outline = Color(0xFF8E93A2),
    outlineVariant = Color(0xFF262936),
    error = Color(0xFFFF6B7E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF3A141B),
    onErrorContainer = Color(0xFFFFB3BC),
)

val CbaShapes = androidx.compose.material3.Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// ---------------- 卡片 ----------------

/** 统一卡片：纯白（深色 #151721）+ 零阴影 + 20dp 圆角；onClick 时为可点击卡片 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors: CardColors = CardDefaults.cardColors(containerColor = containerColor)
    val shape = RoundedCornerShape(20.dp)
    if (onClick != null) {
        Card(modifier = modifier, onClick = onClick, shape = shape, colors = colors,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp), content = content)
    } else {
        Card(modifier = modifier, shape = shape, colors = colors,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp), content = content)
    }
}

// ---------------- 区块标题 ----------------

/** 区块标题：左侧色条 + 标题 +（可选）右侧注记 */
@Composable
fun SectionHeader(
    title: String,
    note: String? = null,
    barColor: Color = MaterialTheme.colorScheme.primary,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(15.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(barColor)
        )
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        if (!note.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                note, fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                maxLines = 1,
            )
        }
    }
}

// ---------------- 胶囊 ----------------

/** 统一状态胶囊：浅色底 + 同色文字（深色底 alpha 自动加大保证可辨） */
@Composable
fun StatusPill(
    text: String,
    color: Color,
    containerAlpha: Float = 0.12f,
) {
    val alpha = if (isDarkSurface) maxOf(containerAlpha, 0.20f) else containerAlpha
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = alpha))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

/** 空态提示 */
@Composable
fun EmptyHint(text: String) {
    Text(
        text, fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
    )
}

/** 列表/页面通用行间距 */
val ListGap = Arrangement.spacedBy(10.dp)

// ---------------- 位置简写中文对照 ----------------

/** CBA 官网球员位置简写 → 中文 */
private val PositionCnMap = mapOf(
    "PG" to "控球后卫",
    "SG" to "得分后卫",
    "SF" to "小前锋",
    "PF" to "大前锋",
    "C" to "中锋",
    "G" to "后卫",
    "F" to "前锋",
    "PG/SG" to "控球后卫/得分后卫",
    "SG/SF" to "得分后卫/小前锋",
    "SF/PF" to "小前锋/大前锋",
    "PF/C" to "大前锋/中锋",
    "F/C" to "前锋/中锋",
    "G/F" to "后卫/前锋",
)

/**
 * 球员详情位置展示：保留官网简写并附中文，例如 "SF" → "SF 小前锋"。
 * 已是中文、空值或未收录的写法原样返回，避免重复拼接或误译。
 */
fun positionLabel(raw: String): String {
    val s = raw.trim()
    if (s.isEmpty()) return s
    PositionCnMap[s.uppercase()]?.let { return "$s $it" }
    // 兼容 "PG/SG"、"SF-PF"、"G、F" 等复合位置写法
    if (s.any { it == '/' || it == '-' || it == '、' }) {
        val parts = s.split('/', '-', '、').map { it.trim() }
        val cn = parts.map { PositionCnMap[it.uppercase()] ?: it }
        if (cn != parts) return "$s ${cn.joinToString("/")}"
    }
    return s
}
