package com.growtharchive.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.growtharchive.app.DayByDayUiState
import com.growtharchive.data.*
import com.growtharchive.design.ArchivePageMargin
import com.growtharchive.design.LocalTheme
import com.growtharchive.domain.DateRange
import com.growtharchive.domain.hoursText
import com.growtharchive.feature.records.Chip
import com.growtharchive.feature.records.Panel
import com.growtharchive.feature.records.RecordsUiState
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class TimelineFilter(val label: String) {
    ALL("全部"),
    GROWTH("成长"),
    FINANCE("消费"),
    HEALTH("健康"),
    WORK("作品")
}

private data class TimelineItem(
    val id: String,
    val filter: TimelineFilter,
    val sortMillis: Long,
    val timeLabel: String,
    val categoryBadge: String,
    val title: String,
    val subtitle: String,
    val trailingText: String,
    val isExpense: Boolean = false,
    val onClick: () -> Unit
)

@Composable
fun HomeScreen(
    recordsState: RecordsUiState,
    dayByDayState: DayByDayUiState,
    healthEntries: List<HealthEntry>,
    selectedDate: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    onQuickFinanceAdd: () -> Unit,
    onQuickGrowthAdd: () -> Unit,
    onOpenHealth: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenRecord: (String) -> Unit,
    onOpenFinanceTx: (FinanceTx) -> Unit,
    onOpenJournal: (String) -> Unit
) {
    val t = LocalTheme.current
    val snap = recordsState.snapshot
    val fSnap = dayByDayState.finance
    val ledgerId = dayByDayState.currentLedgerId
    val dateStr = selectedDate.toString()
    val ym = YearMonth.from(selectedDate)
    var filter by remember { mutableStateOf(TimelineFilter.ALL) }

    val weekStart = selectedDate.minusDays(6)
    val growth = remember(snap, selectedDate) {
        val daily = snap.analysis().daily(DateRange(weekStart, selectedDate.plusDays(1)))
        List(7) { daily[weekStart.plusDays(it.toLong())].orEmpty().sum() }
    }
    val expenses = remember(fSnap, ledgerId, selectedDate) {
        fSnap.dailyCents(ledgerId, FinanceConsts.TX_EXPENSE, weekStart, 7)
    }
    val monthRemainingBudget = remember(fSnap, ledgerId, ym) {
        fSnap.monthRemainingBudgetCents(ledgerId, ym)
    }

    val categoriesById = remember(fSnap.categories) { fSnap.categories.associateBy { it.id } }
    val accountsById = remember(fSnap.accounts) { fSnap.accounts.associateBy { it.id } }
    val projectsById = remember(snap.growth.projects) { snap.growth.projects.associateBy { it.id } }

    val timelineItems = remember(snap, fSnap, healthEntries, ledgerId, dateStr, filter) {
        val zone = ZoneId.systemDefault()
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
        val list = mutableListOf<TimelineItem>()

        // Growth records for selected date
        snap.records.filter { it.deletedAt == null && it.localDate == dateStr }.forEach { r ->
            val dur = snap.duration(r.id)
            val photos = snap.photos(r.id)
            val itemFilter = if (photos.isNotEmpty() && r.galleryIncluded) TimelineFilter.WORK else TimelineFilter.GROWTH
            val catName = snap.tree.path(r.categoryId)
            val timeLabel = Instant.ofEpochMilli(r.createdAt).atZone(zone).format(timeFmt)
            list.add(
                TimelineItem(
                    id = "rec:${r.id}",
                    filter = itemFilter,
                    sortMillis = r.createdAt,
                    timeLabel = timeLabel,
                    categoryBadge = if (itemFilter == TimelineFilter.WORK) "作品 · $catName" else "成长 · $catName",
                    title = r.title.ifBlank { r.kind },
                    subtitle = r.body.lines().firstOrNull { it.isNotBlank() }.orEmpty().ifBlank {
                        if (photos.isNotEmpty()) "${photos.size} 张图片" else r.kind
                    },
                    trailingText = if (dur > 0L) "${hoursText(dur)} h" else "已记录",
                    onClick = { onOpenRecord(r.id) }
                )
            )
        }

        // Finance transactions for selected date
        fSnap.activeTransactions(ledgerId).filter { it.localDate == dateStr }.forEach { tx ->
            val catName = when (tx.type) {
                FinanceConsts.TX_TRANSFER -> "转账"
                else -> categoriesById[tx.categoryId]?.name ?: "未分类"
            }
            val accName = accountsById[tx.accountId]?.name.orEmpty()
            val projName = tx.growthProjectId?.let { projectsById[it]?.name }
            val timeLabel = Instant.ofEpochMilli(tx.occurredAtMillis).atZone(zone).format(timeFmt)
            val signPrefix = when (tx.type) {
                FinanceConsts.TX_EXPENSE -> "− "
                FinanceConsts.TX_INCOME -> "+ "
                else -> ""
            }
            list.add(
                TimelineItem(
                    id = "tx:${tx.id}",
                    filter = TimelineFilter.FINANCE,
                    sortMillis = tx.occurredAtMillis,
                    timeLabel = timeLabel,
                    categoryBadge = "记账 · $catName",
                    title = tx.note.ifBlank { catName },
                    subtitle = listOfNotNull(accName.takeIf { it.isNotBlank() }, projName?.let { "关联：$it" })
                        .joinToString(" · "),
                    trailingText = "$signPrefix${formatCents(tx.amountCents)}",
                    isExpense = tx.type == FinanceConsts.TX_EXPENSE,
                    onClick = { onOpenFinanceTx(tx) }
                )
            )
        }

        // Saved journals for selected date
        snap.journals.journals.filter { it.state == "SAVED" && it.localDate == dateStr }.forEach { j ->
            list.add(
                TimelineItem(
                    id = "jrn:${j.id}",
                    filter = TimelineFilter.GROWTH,
                    sortMillis = j.updatedAt,
                    timeLabel = Instant.ofEpochMilli(j.updatedAt).atZone(zone).format(timeFmt),
                    categoryBadge = j.kind,
                    title = j.title.ifBlank { "${j.localDate} ${j.kind}" },
                    subtitle = "点击查看或编辑${j.kind}",
                    trailingText = j.kind,
                    onClick = { onOpenJournal(j.id) }
                )
            )
        }

        // Health entries for selected date
        healthEntries.filter { it.localDate == dateStr }.forEach { h ->
            val sectionTitle = runCatching { HealthSection.valueOf(h.section).title }.getOrDefault(h.section)
            val summary = h.values().filterKeys { it != "zone" }.entries.joinToString(" · ") { "${it.key}:${it.value}" }
            val dayNoon = selectedDate.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            list.add(
                TimelineItem(
                    id = "hlth:${h.localDate}:${h.section}",
                    filter = TimelineFilter.HEALTH,
                    sortMillis = dayNoon,
                    timeLabel = "健康",
                    categoryBadge = "健康 · $sectionTitle",
                    title = sectionTitle,
                    subtitle = summary,
                    trailingText = "已记录",
                    onClick = onOpenHealth
                )
            )
        }

        list.filter { filter == TimelineFilter.ALL || it.filter == filter }
            .sortedWith(compareByDescending<TimelineItem> { it.sortMillis }.thenBy { it.id })
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = ArchivePageMargin).testTag("home_timeline_list"),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "home_date") {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    if (selectedDate == LocalDate.now()) "今天 · ${selectedDate.monthValue}月${selectedDate.dayOfMonth}日"
                    else "${selectedDate.year}年${selectedDate.monthValue}月${selectedDate.dayOfMonth}日",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = t.ink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { onDateChange(selectedDate.minusDays(1)) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.ChevronLeft, "前一天", tint = t.sub)
                    }
                    if (selectedDate != LocalDate.now()) {
                        TextButton(onClick = { onDateChange(LocalDate.now()) }) { Text("今天", fontSize = 12.sp) }
                    }
                    IconButton(onClick = { onDateChange(selectedDate.plusDays(1)) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.ChevronRight, "后一天", tint = t.sub)
                    }
                }
            }
        }

        item(key = "home_overview") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OverviewCard(
                    modifier = Modifier.weight(1f),
                    title = "成长",
                    trend = growth,
                    format = { "${hoursText(it)} h" },
                    color = t.chart[0],
                    footnote = "累计 ${snap.records.count { it.deletedAt == null && it.localDate == dateStr }} 条成长记录",
                    onClick = onQuickGrowthAdd
                )
                OverviewCard(
                    modifier = Modifier.weight(1f),
                    title = "支出",
                    trend = expenses,
                    format = { formatCents(it) },
                    color = t.chart[2],
                    footnote = if (monthRemainingBudget == null) {
                        "本月预算：未设置"
                    } else if (monthRemainingBudget >= 0) {
                        "本月剩余预算 ${formatCents(monthRemainingBudget)}"
                    } else {
                        "本月已超支 ${formatCents(-monthRemainingBudget)}"
                    },
                    onClick = onQuickFinanceAdd
                )
            }
        }

        item(key = "home_actions") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickActionPill("记一笔", Icons.Outlined.Payments, Modifier.weight(1f), onQuickFinanceAdd)
                QuickActionPill("记成长", Icons.Outlined.EditNote, Modifier.weight(1f), onQuickGrowthAdd)
                QuickActionPill("记健康", Icons.Outlined.FavoriteBorder, Modifier.weight(1f), onOpenHealth)
                QuickActionPill("AI 助手", Icons.Outlined.AutoAwesome, Modifier.weight(1f), onOpenAi)
            }
        }

        item(key = "home_filters") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TimelineFilter.entries.forEach { f ->
                    Chip(text = f.label, active = filter == f) { filter = f }
                }
            }
        }

        if (timelineItems.isEmpty()) {
            item {
                Panel {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.EventNote, null, tint = t.muted, modifier = Modifier.size(28.dp))
                        Text("这一天暂无${if (filter == TimelineFilter.ALL) "" else filter.label}记录", color = t.sub, fontSize = 14.sp)
                        Text("可通过上方快捷按钮或「AI 助手」一句话同时记录成长与花销", color = t.muted, fontSize = 12.sp)
                    }
                }
            }
        } else {
            items(timelineItems, key = { it.id }) { item ->
                Surface(
                    onClick = item.onClick,
                    shape = RoundedCornerShape(14.dp),
                    color = t.paper,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(item.timeLabel, fontSize = 11.sp, color = t.muted)
                                Text(
                                    item.categoryBadge,
                                    fontSize = 11.sp,
                                    color = t.emphasis,
                                    modifier = Modifier
                                        .background(t.soft, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                item.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = t.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (item.subtitle.isNotBlank()) {
                                Text(
                                    item.subtitle,
                                    fontSize = 12.sp,
                                    color = t.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            item.trailingText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (item.isExpense) t.accent else t.emphasis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewCard(
    modifier: Modifier,
    title: String,
    format: (Long) -> String,
    trend: List<Long>,
    color: Color,
    footnote: String,
    onClick: () -> Unit
) {
    val t = LocalTheme.current
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = color.copy(alpha = 0.11f).compositeOver(t.paper)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("当日$title", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
                Text("近7天", fontSize = 11.sp, color = t.sub)
            }
            Text(format(trend.last()), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = t.ink)
            val description = trend.joinToString("、", transform = format)
            Canvas(Modifier.fillMaxWidth().height(46.dp).semantics { contentDescription = description }) {
                val gap = size.width / 7
                val peak = trend.max().coerceAtLeast(1)
                trend.forEachIndexed { i, v ->
                    val x = gap * (i + .5f)
                    val bottom = size.height - 5.dp.toPx()
                    if (v == 0L) drawCircle(color.copy(alpha = .24f), 2.dp.toPx(), Offset(x, bottom))
                    if (v > 0) drawLine(
                        if (i == 6) color else color.copy(alpha = .56f),
                        Offset(x, bottom), Offset(x, bottom - (bottom - 5.dp.toPx()) * v / peak),
                        gap * .48f, StrokeCap.Round
                    )
                }
            }
            Text(footnote, fontSize = 11.sp, color = t.sub)
        }
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    icon: ImageVector,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val t = LocalTheme.current
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(18.dp),
        color = t.paper
    ) {
        Column(
            Modifier.padding(vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = t.accent)
            Text(label, fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.Medium)
        }
    }
}
