package com.growtharchive.domain

import com.growtharchive.data.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

data class ProjectInvestmentSummary(
    val project: Project,
    val durationSeconds: Long,
    val linkedRecordCount: Int,
    val linkedExpenseCents: Long,
    val linkedTransactions: List<FinanceTx>,
    val budgetCents: Long?,
    val durationTargetHours: Double?,
    val outputTargetCount: Double?,
    val outputActualCount: Double
) {
    val budgetRemainingCents: Long? get() = budgetCents?.minus(linkedExpenseCents)
    val isOverBudget: Boolean get() = budgetCents != null && linkedExpenseCents > budgetCents
    val overBudgetCents: Long get() = if (budgetCents != null) (linkedExpenseCents - budgetCents).coerceAtLeast(0L) else 0L
}

data class CategoryBreakdownItem(
    val id: String,
    val name: String,
    val value: Long
)

data class MonthlyTrendPoint(
    val yearMonth: YearMonth,
    val label: String,
    val growthSeconds: Long,
    val growthRecordCount: Int,
    val expenseCents: Long,
    val incomeCents: Long
)

data class MonthlyReviewReport(
    val yearMonth: YearMonth,
    val totalGrowthSec: Long,
    val prevGrowthSec: Long,
    val growthRecordCount: Int,
    val totalExpenseCents: Long,
    val prevExpenseCents: Long,
    val totalIncomeCents: Long,
    val budgetRemainingCents: Long?,
    val timeByCategory: List<CategoryBreakdownItem>,
    val expenseByCategory: List<CategoryBreakdownItem>,
    val projectInvestments: List<ProjectInvestmentSummary>,
    val representativePhotos: List<Pair<Record, Asset>>,
    val hasData: Boolean
) {
    fun toJournalDraftText(): String = buildString {
        appendLine("【${yearMonth.year}年${yearMonth.monthValue}月生活复盘】")
        appendLine("• 成长投入：${hoursText(totalGrowthSec)} 小时（$growthRecordCount 条记录）")
        appendLine("• 支出合计：${formatCents(totalExpenseCents)}，收入合计：${formatCents(totalIncomeCents)}")
        budgetRemainingCents?.let { rem ->
            appendLine(if (rem >= 0) "• 本月预算结余：${formatCents(rem)}" else "• 本月预算超支：${formatCents(-rem)}")
        }
        val activeProjects = projectInvestments.filter { it.durationSeconds > 0L || it.linkedExpenseCents > 0L }
        if (activeProjects.isNotEmpty()) {
            appendLine("• 主要项目投入：")
            activeProjects.take(5).forEach { p ->
                appendLine("  - ${p.project.name}：${hoursText(p.durationSeconds)} 小时 / 关联支出 ${formatCents(p.linkedExpenseCents)}")
            }
        }
        appendLine("\n本月收获与下月调整：")
    }.trimEnd()
}

data class AnnualLifeReport(
    val year: Int,
    val totalGrowthSec: Long,
    val totalGrowthExpenseCents: Long,
    val totalExpenseCents: Long,
    val totalIncomeCents: Long,
    val workPhotoCount: Int,
    val recordCount: Int,
    val txCount: Int,
    val monthlyPoints: List<MonthlyTrendPoint>,
    val topProjects: List<ProjectInvestmentSummary>,
    val representativePhotos: List<Pair<Record, Asset>>,
    val hasData: Boolean
)

object UnifiedAnalyticsService {

    fun projectInvestment(
        project: Project,
        growthSnap: Snapshot,
        financeSnap: FinanceSnapshot,
        ledgerId: String,
        range: DateRange? = null,
        budgetMonth: YearMonth? = YearMonth.now()
    ): ProjectInvestmentSummary {
        val g = growthSnap.growth
        val activeRecordIds = growthSnap.records.filter {
            it.deletedAt == null && (range == null || LocalDate.parse(it.localDate) in range)
        }.map { it.id }.toSet()

        val linkedRecIds = g.links.filter { it.projectId == project.id && it.recordId in activeRecordIds }
            .map { it.recordId }.toSet()
        val durationSec = g.projectSeconds(project.id, growthSnap, range)

        val linkedTxs = financeSnap.activeTransactions(ledgerId).filter { tx ->
            tx.growthProjectId == project.id &&
                tx.type == FinanceConsts.TX_EXPENSE &&
                (range == null || LocalDate.parse(tx.localDate) in range)
        }
        val linkedExpenseCents = linkedTxs.sumOf { it.amountCents }

        val budgetCents = budgetMonth?.let { ym ->
            financeSnap.budgets.firstOrNull {
                it.ledgerId == ledgerId &&
                    it.yearMonth == ym.toString() &&
                    it.growthProjectId == project.id
            }?.amountCents
        }

        val projMetrics = g.metrics.filter { it.projectId == project.id && it.active }
        val durationMetric = projMetrics.firstOrNull { it.kind == "duration" }
        val countMetric = projMetrics.firstOrNull { it.kind in listOf("count", "milestone") }
        val outputActual = if (countMetric != null) {
            g.metricValue(countMetric, growthSnap, range).toDouble()
        } else {
            linkedRecIds.size.toDouble()
        }

        return ProjectInvestmentSummary(
            project = project,
            durationSeconds = durationSec,
            linkedRecordCount = linkedRecIds.size,
            linkedExpenseCents = linkedExpenseCents,
            linkedTransactions = linkedTxs,
            budgetCents = budgetCents,
            durationTargetHours = durationMetric?.targetValue?.toDoubleOrNull(),
            outputTargetCount = countMetric?.targetValue?.toDoubleOrNull(),
            outputActualCount = outputActual
        )
    }

    fun allProjectInvestments(
        growthSnap: Snapshot,
        financeSnap: FinanceSnapshot,
        ledgerId: String,
        range: DateRange? = null,
        budgetMonth: YearMonth? = YearMonth.now(),
        includeArchived: Boolean = false
    ): List<ProjectInvestmentSummary> {
        return growthSnap.growth.projects
            .filter { includeArchived || it.archivedAt == null }
            .map { projectInvestment(it, growthSnap, financeSnap, ledgerId, range, budgetMonth) }
            .sortedWith(compareByDescending<ProjectInvestmentSummary> { it.durationSeconds }.thenByDescending { it.linkedExpenseCents })
    }

    fun monthlyComparison(
        growthSnap: Snapshot,
        financeSnap: FinanceSnapshot,
        ledgerId: String,
        endMonth: YearMonth = YearMonth.now(),
        monthsCount: Int = 3
    ): List<MonthlyTrendPoint> {
        val count = monthsCount.coerceIn(1, 24)
        val activeRecIds = growthSnap.records.filter { it.deletedAt == null }.map { it.id }.toSet()
        val activeEfforts = growthSnap.efforts.filter { it.deletedAt == null && it.recordId in activeRecIds }
        val activeTxs = financeSnap.activeTransactions(ledgerId)

        return (count - 1 downTo 0).map { offset ->
            val ym = endMonth.minusMonths(offset.toLong())
            val prefix = ym.toString()
            val sec = activeEfforts.filter { it.localDate.startsWith(prefix) }.sumOf { it.durationSec }
            val recCount = growthSnap.records.count { it.deletedAt == null && it.localDate.startsWith(prefix) }
            val monthTxs = activeTxs.filter { it.localDate.startsWith(prefix) }
            val exp = monthTxs.filter { it.type == FinanceConsts.TX_EXPENSE }.sumOf { it.amountCents }
            val inc = monthTxs.filter { it.type == FinanceConsts.TX_INCOME }.sumOf { it.amountCents }
            MonthlyTrendPoint(
                yearMonth = ym,
                label = "${ym.monthValue}月",
                growthSeconds = sec,
                growthRecordCount = recCount,
                expenseCents = exp,
                incomeCents = inc
            )
        }
    }

    fun buildMonthlyReview(
        yearMonth: YearMonth,
        growthSnap: Snapshot,
        financeSnap: FinanceSnapshot,
        ledgerId: String
    ): MonthlyReviewReport {
        val range = DateRange(yearMonth.atDay(1), yearMonth.plusMonths(1).atDay(1))
        val prevYm = yearMonth.minusMonths(1)
        val prevRange = DateRange(prevYm.atDay(1), prevYm.plusMonths(1).atDay(1))
        val prefix = yearMonth.toString()

        val activeRecords = growthSnap.records.filter { it.deletedAt == null && it.localDate.startsWith(prefix) }
        val totalGrowthSec = growthSnap.total(range)
        val prevGrowthSec = growthSnap.total(prevRange)

        val monthTxs = financeSnap.activeTransactions(ledgerId).filter { it.localDate.startsWith(prefix) }
        val totalExpense = monthTxs.filter { it.type == FinanceConsts.TX_EXPENSE }.sumOf { it.amountCents }
        val prevExpense = financeSnap.monthExpenseCents(ledgerId, prevYm)
        val totalIncome = monthTxs.filter { it.type == FinanceConsts.TX_INCOME }.sumOf { it.amountCents }
        val budgetRem = financeSnap.monthRemainingBudgetCents(ledgerId, yearMonth)

        val activeRecIds = activeRecords.map { it.id }.toSet()
        val timeByCat = growthSnap.efforts
            .filter { it.deletedAt == null && it.recordId in activeRecIds && it.localDate.startsWith(prefix) }
            .groupBy { it.categoryId }
            .map { (catId, list) ->
                CategoryBreakdownItem(catId, growthSnap.tree.path(catId), list.sumOf { it.durationSec })
            }
            .sortedByDescending { it.value }

        val finCatsById = financeSnap.categories.associateBy { it.id }
        val expByCat = monthTxs.filter { it.type == FinanceConsts.TX_EXPENSE }
            .groupBy { it.categoryId ?: "uncat" }
            .map { (catId, list) ->
                CategoryBreakdownItem(catId, finCatsById[catId]?.name ?: "其他", list.sumOf { it.amountCents })
            }
            .sortedByDescending { it.value }

        val projectInvestments = allProjectInvestments(growthSnap, financeSnap, ledgerId, range, yearMonth)
        val photos = activeRecords.flatMap { r -> growthSnap.photos(r.id).map { r to it } }.take(12)
        val hasData = activeRecords.isNotEmpty() || monthTxs.isNotEmpty() || totalGrowthSec > 0L

        return MonthlyReviewReport(
            yearMonth = yearMonth,
            totalGrowthSec = totalGrowthSec,
            prevGrowthSec = prevGrowthSec,
            growthRecordCount = activeRecords.size,
            totalExpenseCents = totalExpense,
            prevExpenseCents = prevExpense,
            totalIncomeCents = totalIncome,
            budgetRemainingCents = budgetRem,
            timeByCategory = timeByCat,
            expenseByCategory = expByCat,
            projectInvestments = projectInvestments,
            representativePhotos = photos,
            hasData = hasData
        )
    }

    fun buildAnnualReport(
        year: Int,
        growthSnap: Snapshot,
        financeSnap: FinanceSnapshot,
        ledgerId: String
    ): AnnualLifeReport {
        val range = DateRange(LocalDate.of(year, 1, 1), LocalDate.of(year + 1, 1, 1))
        val prefix = "$year-"
        val activeRecords = growthSnap.records.filter { it.deletedAt == null && it.localDate.startsWith(prefix) }
        val totalGrowthSec = growthSnap.total(range)
        val yearTxs = financeSnap.activeTransactions(ledgerId).filter { it.localDate.startsWith(prefix) }
        val totalExp = yearTxs.filter { it.type == FinanceConsts.TX_EXPENSE }.sumOf { it.amountCents }
        val totalGrowthExp = yearTxs.filter { it.type == FinanceConsts.TX_EXPENSE && it.growthProjectId != null }.sumOf { it.amountCents }
        val totalInc = yearTxs.filter { it.type == FinanceConsts.TX_INCOME }.sumOf { it.amountCents }
        val photos = activeRecords.filter { it.reviewIncluded }.flatMap { r -> growthSnap.photos(r.id).map { r to it } }
        val monthlyPoints = monthlyComparison(growthSnap, financeSnap, ledgerId, YearMonth.of(year, 12), 12)
        val topProjects = allProjectInvestments(growthSnap, financeSnap, ledgerId, range, budgetMonth = null, includeArchived = true)
            .filter { it.durationSeconds > 0L || it.linkedExpenseCents > 0L || it.linkedRecordCount > 0 }

        val hasData = activeRecords.isNotEmpty() || yearTxs.isNotEmpty() || totalGrowthSec > 0L

        return AnnualLifeReport(
            year = year,
            totalGrowthSec = totalGrowthSec,
            totalGrowthExpenseCents = totalGrowthExp,
            totalExpenseCents = totalExp,
            totalIncomeCents = totalInc,
            workPhotoCount = photos.size,
            recordCount = activeRecords.size,
            txCount = yearTxs.size,
            monthlyPoints = monthlyPoints,
            topProjects = topProjects,
            representativePhotos = photos.take(16),
            hasData = hasData
        )
    }
}
