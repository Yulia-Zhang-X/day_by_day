package com.growtharchive.feature.statistics

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.growtharchive.app.DayByDayUiState
import com.growtharchive.data.*
import com.growtharchive.design.ArchivePageMargin
import com.growtharchive.design.LocalTheme
import com.growtharchive.domain.*
import com.growtharchive.feature.records.*
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun LifeReviewScreen(
    recordsState: RecordsUiState,
    recordsVm: RecordsViewModel,
    dayByDayState: DayByDayUiState,
    initialMode: String = "月度复盘",
    onClose: () -> Unit,
    onOpenRecord: (String) -> Unit,
    onOpenMuseum: (String) -> Unit,
    onWriteMonthlyReflection: (String) -> Unit
) {
    val t = LocalTheme.current
    val snap = recordsState.snapshot
    val fSnap = dayByDayState.finance
    val ledgerId = dayByDayState.currentLedgerId

    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var selectedMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedYear by remember { mutableIntStateOf(LocalDate.now().year) }

    Column(Modifier.fillMaxSize().background(t.bg)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = ArchivePageMargin, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = t.ink)
            }
            Text("生活复盘与报告", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }

        Box(Modifier.padding(horizontal = ArchivePageMargin)) {
            Segment(listOf("月度复盘", "年度报告"), mode, compact = true) { mode = it }
        }
        Spacer(Modifier.height(10.dp))

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ArchivePageMargin),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (mode == "月度复盘") {
                val report = remember(snap, fSnap, ledgerId, selectedMonth) {
                    UnifiedAnalyticsService.buildMonthlyReview(selectedMonth, snap, fSnap, ledgerId)
                }
                Panel {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedMonth = selectedMonth.minusMonths(1) }) {
                            Icon(Icons.Outlined.ChevronLeft, "上月")
                        }
                        Text("${selectedMonth.year} 年 ${selectedMonth.monthValue} 月复盘", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        IconButton(onClick = { selectedMonth = selectedMonth.plusMonths(1) }) {
                            Icon(Icons.Outlined.ChevronRight, "下月")
                        }
                    }
                }

                if (!report.hasData) {
                    Panel {
                        Text("${selectedMonth} 暂无真实记录", fontWeight = FontWeight.SemiBold)
                        Text("本月还没有成长或收支记录，记录后将自动基于真实数据生成复盘。", fontSize = 13.sp, color = t.sub)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Panel(Modifier.weight(1f)) {
                            Text("本月成长", fontSize = 12.sp, color = t.sub)
                            Text("${hoursText(report.totalGrowthSec)} h", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            val delta = report.totalGrowthSec - report.prevGrowthSec
                            Text(
                                "较上月 ${if (delta >= 0) "+" else "−"}${hoursText(kotlin.math.abs(delta))} h",
                                fontSize = 11.sp,
                                color = t.accent
                            )
                        }
                        Panel(Modifier.weight(1f)) {
                            Text("本月支出", fontSize = 12.sp, color = t.sub)
                            Text(formatCents(report.totalExpenseCents), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = t.accent)
                            val expDelta = report.totalExpenseCents - report.prevExpenseCents
                            Text(
                                "较上月 ${if (expDelta >= 0) "+" else "−"}${formatCents(kotlin.math.abs(expDelta))}",
                                fontSize = 11.sp,
                                color = t.sub
                            )
                        }
                    }

                    Panel {
                        Text("成长项目投入（时间 × 花费）", fontWeight = FontWeight.Bold)
                        val activeInv = report.projectInvestments.filter { it.durationSeconds > 0L || it.linkedExpenseCents > 0L || it.linkedRecordCount > 0 }
                        if (activeInv.isEmpty()) {
                            Text("本月暂无项目关联投入", fontSize = 13.sp, color = t.sub)
                        } else {
                            activeInv.forEach { inv ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(inv.project.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    Text(
                                        "${hoursText(inv.durationSeconds)} h · ${formatCents(inv.linkedExpenseCents)}",
                                        fontSize = 13.sp,
                                        color = t.emphasis
                                    )
                                }
                            }
                        }
                    }

                    if (report.timeByCategory.isNotEmpty() || report.expenseByCategory.isNotEmpty()) {
                        Panel {
                            if (report.timeByCategory.isNotEmpty()) {
                                Text("时间分配", fontWeight = FontWeight.Bold)
                                val maxSec = report.timeByCategory.maxOf { it.value }.coerceAtLeast(1L)
                                report.timeByCategory.take(5).forEach { c ->
                                    Text("${c.name} · ${hoursText(c.value)} h", fontSize = 12.sp)
                                    LinearProgressIndicator(
                                        progress = { (c.value.toFloat() / maxSec).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(6.dp)
                                    )
                                }
                            }
                            if (report.expenseByCategory.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text("消费结构", fontWeight = FontWeight.Bold)
                                val maxAmt = report.expenseByCategory.maxOf { it.value }.coerceAtLeast(1L)
                                report.expenseByCategory.take(5).forEach { c ->
                                    Text("${c.name} · ${formatCents(c.value)}", fontSize = 12.sp)
                                    LinearProgressIndicator(
                                        progress = { (c.value.toFloat() / maxAmt).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(6.dp),
                                        color = t.accent,
                                        trackColor = t.soft
                                    )
                                }
                            }
                        }
                    }

                    if (report.representativePhotos.isNotEmpty()) {
                        Panel {
                            Text("代表记录与作品", fontWeight = FontWeight.Bold)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                report.representativePhotos.forEach { (rec, asset) ->
                                    Column(
                                        Modifier.width(96.dp).clickable { onOpenRecord(rec.id) },
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        AsyncImage(
                                            model = recordsVm.file(asset.thumbPath),
                                            contentDescription = rec.title,
                                            modifier = Modifier.size(96.dp).clip(RoundedCornerShape(10.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                        Text(rec.title, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { onWriteMonthlyReflection(report.toJournalDraftText()) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("把本月数据写入复盘日记")
                    }
                }
            } else {
                val annual = remember(snap, fSnap, ledgerId, selectedYear) {
                    UnifiedAnalyticsService.buildAnnualReport(selectedYear, snap, fSnap, ledgerId)
                }
                Panel {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedYear-- }) { Icon(Icons.Outlined.ChevronLeft, "上一年") }
                        Text("$selectedYear · 年度个人生活报告", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        IconButton(onClick = { selectedYear++ }) { Icon(Icons.Outlined.ChevronRight, "下一年") }
                    }
                }

                if (!annual.hasData) {
                    Panel {
                        Text("$selectedYear 年暂无真实记录", fontWeight = FontWeight.SemiBold)
                        Text("当存在真实的成长、作品或账单记录后，此处将呈现完整的年度统计与回溯。", fontSize = 13.sp, color = t.sub)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Panel(Modifier.weight(1f)) {
                            Text("累计成长", fontSize = 12.sp, color = t.sub)
                            Text("${hoursText(annual.totalGrowthSec)} h", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text("${annual.recordCount} 条成长记录", fontSize = 11.sp, color = t.muted)
                        }
                        Panel(Modifier.weight(1f)) {
                            Text("年度支出", fontSize = 12.sp, color = t.sub)
                            Text(formatCents(annual.totalExpenseCents), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = t.accent)
                            Text("成长关联 ${formatCents(annual.totalGrowthExpenseCents)}", fontSize = 11.sp, color = t.muted)
                        }
                    }

                    Panel {
                        Text("1–12 月投入与支出趋势", fontWeight = FontWeight.Bold)
                        val maxSec = annual.monthlyPoints.maxOf { it.growthSeconds }.coerceAtLeast(1L)
                        val maxExp = annual.monthlyPoints.maxOf { it.expenseCents }.coerceAtLeast(1L)
                        annual.monthlyPoints.filter { it.growthSeconds > 0L || it.expenseCents > 0L }.forEach { pt ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(pt.label, Modifier.width(34.dp), fontSize = 12.sp, color = t.sub)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    LinearProgressIndicator(
                                        progress = { (pt.growthSeconds.toFloat() / maxSec).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(5.dp),
                                        color = t.emphasis,
                                        trackColor = t.soft
                                    )
                                    LinearProgressIndicator(
                                        progress = { (pt.expenseCents.toFloat() / maxExp).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(5.dp),
                                        color = t.accent,
                                        trackColor = t.soft
                                    )
                                }
                                Text("${hoursText(pt.growthSeconds)}h / ${formatCents(pt.expenseCents)}", fontSize = 11.sp, color = t.sub)
                            }
                        }
                    }

                    if (annual.topProjects.isNotEmpty()) {
                        Panel {
                            Text("年度项目投入排行", fontWeight = FontWeight.Bold)
                            annual.topProjects.take(8).forEach { inv ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(inv.project.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    Text("${hoursText(inv.durationSeconds)} h · ${formatCents(inv.linkedExpenseCents)}", fontSize = 13.sp, color = t.emphasis)
                                }
                            }
                        }
                    }

                    if (annual.representativePhotos.isNotEmpty()) {
                        Panel {
                            Text("年度作品与瞬间 (${annual.workPhotoCount} 张)", fontWeight = FontWeight.Bold)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                annual.representativePhotos.forEach { (rec, asset) ->
                                    AsyncImage(
                                        model = recordsVm.file(asset.thumbPath),
                                        contentDescription = rec.title,
                                        modifier = Modifier.size(88.dp).clip(RoundedCornerShape(10.dp)).clickable { onOpenRecord(rec.id) },
                                        contentScale = ContentScale.Crop
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { onOpenMuseum("年度回顾") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("进入人生博物馆（沉浸展厅）")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
