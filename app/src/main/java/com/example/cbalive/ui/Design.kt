package com.example.cbalive.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 统一设计语言（2026-12-28 UI 统一改版）：
 *  - 全 App 一套 lightColorScheme + Shapes，Material 3 扁平风：卡片用浅色调容器、零阴影、圆角 14dp
 *  - 区块标题统一「色条 + 标题 + 右侧注记」（与赛前前瞻页同款）
 *  - 状态/标签统一胶囊（Pill），少用 emoji，图标用 Material Outlined 线条图标
 */

// ---------------- 语义色（全局共用；前瞻页 Pv* 与此对应） ----------------

/** 胜（绿） */
val AppWin = Color(0xFF0E7A46)
/** 负 / 险（暖橙） */
val AppLose = Color(0xFF9A5A00)
/** 警示（推断、伤停、存疑） */
val AppWarn = Color(0xFFB26A00)
/** 缺省主客色：球衣色数据缺失时回退「主红客蓝」（用户规则） */
val AppHomeFallback = Color(0xFFC62828)
val AppAwayFallback = Color(0xFF1565C0)

// ---------------- 主题 ----------------

val CbaLightColors = lightColorScheme(
    primary = Color(0xFF6750A4),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEADDFF),
    onPrimaryContainer = Color(0xFF21005D),
    secondary = Color(0xFF625B71),
    secondaryContainer = Color(0xFFE8DEF8),
    onSecondaryContainer = Color(0xFF1D192B),
    tertiary = Color(0xFF7D5260),
    background = Color(0xFFFBF9FE),
    onBackground = Color(0xFF1C1B1F),
    surface = Color(0xFFFEF7FF),
    onSurface = Color(0xFF1C1B1F),
    surfaceVariant = Color(0xFFE7E0EC),
    onSurfaceVariant = Color(0xFF49454F),
    surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    outline = Color(0xFF79747E),
    outlineVariant = Color(0xFFCAC4D0),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

val CbaShapes = androidx.compose.material3.Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

// ---------------- 卡片 ----------------

/** 统一卡片：浅色调容器 + 零阴影，圆角走主题 medium(14dp)；onClick 时为可点击卡片 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors: CardColors = CardDefaults.cardColors(containerColor = containerColor)
    if (onClick != null) {
        Card(modifier = modifier, onClick = onClick, colors = colors,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp), content = content)
    } else {
        Card(modifier = modifier, colors = colors,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp), content = content)
    }
}

// ---------------- 区块标题 ----------------

/** 区块标题：左侧色条 + 标题 +（可选）右侧注记，与赛前前瞻页同一语言 */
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
                .width(3.5.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(barColor)
        )
        Spacer(Modifier.width(7.dp))
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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

/** 统一状态胶囊：浅色底 + 同色文字（胜负、进行中、伤停、并列等） */
@Composable
fun StatusPill(
    text: String,
    color: Color,
    containerAlpha: Float = 0.12f,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = containerAlpha))
            .padding(horizontal = 8.dp, vertical = 2.5.dp)
    ) {
        Text(text, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = color)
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
