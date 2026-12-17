package com.growtharchive.ai

import com.growtharchive.data.*
import com.growtharchive.domain.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

data class DeterministicQueryAnswer(
    val summaryText: String,
    val factJson: String,
    val hasData: Boolean
)

class AiQueryService(
    private val archiveRepo: ArchiveRepository,
    private val financeRepo: FinanceRepository
) {
    suspend fun evaluate(spec: AiQuerySpec, ledgerId: String): DeterministicQueryAnswer {
        val gSnap = archiveRepo.snapshot()
        val fSnap = financeRepo.snapshot()
        val ym = YearMonth.now()
        val topic = spec.topic

        // Detect multi-month trend / annual report queries
        val isAnnual = topic.contains("今年") || topic.contains("年度") || topic.contains("全年")
        val isThreeMonths = topic.contains("三个月") || topic.contains("3个月") || topic.contains("最近三月")
        if (isAnnual && spec.projectName == null) {
            val annual = UnifiedAnalyticsService.buildAnnualReport(LocalDate.now().year, gSnap, fSnap, ledgerId)
            val factObj = JSONObject()
                .put("year", annual.year)
                .put("hasData", annual.hasData)
                .put("totalGrowthHours", hoursText(annual.totalGrowthSec))
                .put("totalGrowthExpenseYuan", formatCents(annual.totalGrowthExpenseCents, false))
                .put("totalExpenseYuan", formatCents(annual.totalExpenseCents, false))
                .put("recordCount", annual.recordCount)
                .put("workPhotoCount", annual.workPhotoCount)
            val summary = if (!annual.hasData) {
                "${annual.year} 年暂无成长或消费记录。"
            } else {
                buildString {
                    appendLine("${annual.year} 年度个人生活报告（基于真实本地记录）：")
                    appendLine("• 累计成长：${hoursText(annual.totalGrowthSec)} 小时（${annual.recordCount} 条记录，${annual.workPhotoCount} 张作品图）")
                    appendLine("• 年度总支出：${formatCents(annual.totalExpenseCents)}（其中成长档案关联支出 ${formatCents(annual.totalGrowthExpenseCents)}）")
                    if (annual.topProjects.isNotEmpty()) {
                        appendLine("• 主要投入项目：")
                        annual.topProjects.take(5).forEach {
                            appendLine("  - ${it.project.name}：${hoursText(it.durationSeconds)} 小时 / ${formatCents(it.linkedExpenseCents)}")
                        }
                    }
                }.trim()
            }
            return DeterministicQueryAnswer(summary, factObj.toString(), annual.hasData)
        }

        if (isThreeMonths && spec.projectName == null && spec.categoryName == null) {
            val points = UnifiedAnalyticsService.monthlyComparison(gSnap, fSnap, ledgerId, ym, 3)
            val hasData = points.any { it.growthSeconds > 0L || it.expenseCents > 0L || it.growthRecordCount > 0 }
            val arr = JSONArray()
            points.forEach { pt ->
                arr.put(
                    JSONObject()
                        .put("month", pt.yearMonth.toString())
                        .put("growthHours", hoursText(pt.growthSeconds))
                        .put("recordCount", pt.growthRecordCount)
                        .put("expenseYuan", formatCents(pt.expenseCents, false))
                        .put("incomeYuan", formatCents(pt.incomeCents, false))
                )
            }
            val factObj = JSONObject().put("hasData", hasData).put("months", arr)
            val summary = if (!hasData) {
                "最近三个月暂无匹配的成长或消费记录。"
            } else {
                buildString {
                    appendLine("最近三个月成长与开支对比（真实本地数据）：")
                    points.forEach { pt ->
                        appendLine("• ${pt.yearMonth}：成长 ${hoursText(pt.growthSeconds)} 小时（${pt.growthRecordCount} 条） · 支出 ${formatCents(pt.expenseCents)}")
                    }
                }.trim()
            }
            return DeterministicQueryAnswer(summary, factObj.toString(), hasData)
        }

        val start = spec.startDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: if (isThreeMonths) ym.minusMonths(2).atDay(1) else ym.atDay(1)
        val end = spec.endDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: ym.atEndOfMonth()
        val range = DateRange(start, end.plusDays(1))

        val targetProject = spec.projectName?.let { pn ->
            gSnap.growth.projects.firstOrNull { it.name.contains(pn) || pn.contains(it.name) }
        }
        val targetGrowthCat = spec.categoryName?.let { cn ->
            gSnap.categories.firstOrNull { it.name.contains(cn) || cn.contains(it.name) }
        }

        if (targetProject != null) {
            val inv = UnifiedAnalyticsService.projectInvestment(targetProject, gSnap, fSnap, ledgerId, range, ym)
            val hasData = inv.durationSeconds > 0L || inv.linkedRecordCount > 0 || inv.linkedExpenseCents > 0L
            val factObj = JSONObject()
                .put("rangeStart", start.toString())
                .put("rangeEnd", end.toString())
                .put("hasData", hasData)
                .put("project", targetProject.name)
                .put("growthHours", hoursText(inv.durationSeconds))
                .put("growthRecordCount", inv.linkedRecordCount)
                .put("linkedExpenseYuan", formatCents(inv.linkedExpenseCents, false))
                .put("linkedTxCount", inv.linkedTransactions.size)
                .put("budgetYuan", inv.budgetCents?.let { formatCents(it, false) } ?: JSONObject.NULL)
            val summary = if (!hasData) {
                "统计区间 $start 至 $end，档案「${targetProject.name}」暂无成长或关联消费记录。"
            } else {
                buildString {
                    appendLine("统计区间：$start 至 $end · 档案「${targetProject.name}」")
                    appendLine("• 成长投入：${hoursText(inv.durationSeconds)} 小时（${inv.linkedRecordCount} 条记录）")
                    appendLine("• 关联支出：${formatCents(inv.linkedExpenseCents)}（${inv.linkedTransactions.size} 笔账单）")
                    inv.budgetCents?.let { b ->
                        val rem = b - inv.linkedExpenseCents
                        appendLine(if (rem >= 0) "• 本月档案预算剩余：${formatCents(rem)}" else "• 本月档案预算超支：${formatCents(-rem)}")
                    }
                }.trim()
            }
            return DeterministicQueryAnswer(summary, factObj.toString(), hasData)
        }

        val activeRecords = gSnap.records.filter {
            it.deletedAt == null && LocalDate.parse(it.localDate) in start..end
        }
        val activeEfforts = gSnap.efforts.filter {
            it.deletedAt == null && LocalDate.parse(it.localDate) in start..end
        }
        val activeTxs = fSnap.activeTransactions(ledgerId).filter {
            LocalDate.parse(it.localDate) in start..end
        }

        val totalGrowthSec = if (targetGrowthCat != null) {
            val ids = gSnap.tree.descendants(setOf(targetGrowthCat.id))
            activeEfforts.filter { it.categoryId in ids }.sumOf { it.durationSec }
        } else {
            activeEfforts.sumOf { it.durationSec }
        }

        val expenseCents = activeTxs.filter { it.type == FinanceConsts.TX_EXPENSE }.sumOf { it.amountCents }
        val incomeCents = activeTxs.filter { it.type == FinanceConsts.TX_INCOME }.sumOf { it.amountCents }

        val hasData = activeRecords.isNotEmpty() || activeTxs.isNotEmpty() || totalGrowthSec > 0L
        val factObj = JSONObject()
            .put("rangeStart", start.toString())
            .put("rangeEnd", end.toString())
            .put("hasData", hasData)
            .put("category", targetGrowthCat?.name ?: JSONObject.NULL)
            .put("growthRecordCount", activeRecords.size)
            .put("growthDurationMinutes", totalGrowthSec / 60L)
            .put("transactionCount", activeTxs.size)
            .put("expenseYuan", formatCents(expenseCents, showSymbol = false))
            .put("incomeYuan", formatCents(incomeCents, showSymbol = false))

        val catsById = fSnap.categories.associateBy { it.id }
        val catBreakdown = JSONArray()
        activeTxs.filter { it.type == FinanceConsts.TX_EXPENSE }
            .groupBy { catsById[it.categoryId]?.name ?: "未分类" }
            .entries.sortedByDescending { it.value.sumOf { tx -> tx.amountCents } }
            .take(5)
            .forEach { (name, list) ->
                catBreakdown.put(
                    JSONObject().put("category", name).put("yuan", formatCents(list.sumOf { it.amountCents }, showSymbol = false))
                )
            }
        factObj.put("topExpenseCategories", catBreakdown)

        val summary = if (!hasData) {
            "统计区间 $start 至 $end 暂无匹配的成长或消费记录。"
        } else {
            buildString {
                append("统计区间：$start 至 $end\n")
                targetGrowthCat?.let { append("关注分类：${it.name}\n") }
                append("• 成长投入：${hoursText(totalGrowthSec)} 小时（共 ${activeRecords.size} 条记录）\n")
                append("• 支出合计：${formatCents(expenseCents)}（${activeTxs.count { it.type == FinanceConsts.TX_EXPENSE }} 笔）\n")
                if (incomeCents > 0L) appendLine("• 收入合计：${formatCents(incomeCents)}")
                if (catBreakdown.length() > 0) {
                    append("• 支出分类：")
                    append((0 until catBreakdown.length()).joinToString("、") { i ->
                        val item = catBreakdown.getJSONObject(i)
                        "${item.getString("category")} ¥${item.getString("yuan")}"
                    })
                }
            }.trim()
        }
        return DeterministicQueryAnswer(summary, factObj.toString(), hasData)
    }
}

private val simpleAmount = Regex(
    "(?:查一下|看看|帮我查一下)?我?(今天|今日|昨天|本周|这周|上周|近7天|最近七天|本月|这个月|上月|上个月)" +
        "我?(?:一共|总共)?(花了|花|支出|收入|赚了)(?:了)?(?:多少(?:钱|元)?|总额)?[？?]?"
)

internal fun FinanceSnapshot.quickAmount(text: String, ledgerId: String, today: LocalDate): String? {
    val (period, action) = simpleAmount.matchEntire(text)?.destructured ?: return null
    val date = when (period) {
        "昨天" -> today.minusDays(1)
        "上个月", "上月" -> today.minusMonths(1)
        else -> today
    }
    val income = action == "收入" || action == "赚了"
    val cents = if (period.endsWith("周") || period == "近7天" || period == "最近七天") {
        val start = when (period) {
            "上周" -> DateRange.week(today).start.minusWeeks(1)
            "本周", "这周" -> DateRange.week(today).start
            else -> today.minusDays(6)
        }
        dailyCents(ledgerId, if (income) FinanceConsts.TX_INCOME else FinanceConsts.TX_EXPENSE, start, 7).sum()
    } else if (period.endsWith("月")) {
        val month = YearMonth.from(date)
        if (income) monthIncomeCents(ledgerId, month) else monthExpenseCents(ledgerId, month)
    } else {
        if (income) dayIncomeCents(ledgerId, date.toString()) else dayExpenseCents(ledgerId, date.toString())
    }
    val kind = if (income) "收入" else "支出"
    return if (cents == 0L) "${period}暂无${kind}记录。" else "$period$kind ${formatCents(cents)}。"
}

internal fun greetingReply(text: String, agent: AiAgent?): String? {
    val greeting = text.trimEnd { it.isWhitespace() || it in "！!？?。.~～，," }.lowercase()
    return when (greeting) {
        "你好", "你好呀", "你好啊", "您好", "嗨", "嗨嗨", "哈喽", "哈啰", "hello", "hi", "hey" ->
            agent?.greeting?.takeIf { it.isNotBlank() } ?: "你好呀，我在呢！"
        "在吗", "在嘛", "在不在", "在不在呀", "在吗呀" -> "在呢，耳朵竖好啦！"
        "早", "早安", "早上好" -> "早安呀，今天也一起加油！"
        "中午好", "下午好", "晚上好" -> "${greeting}呀！"
        "晚安" -> "晚安，做个好梦呀。"
        "谢谢", "谢谢你", "多谢", "thanks" -> "不客气，随时来找我呀！"
        else -> null
    }
}
