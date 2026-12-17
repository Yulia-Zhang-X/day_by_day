package com.growtharchive.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

fun newId() = UUID.randomUUID().toString()
data class DateRange(val start: LocalDate, val endExclusive: LocalDate) {
    init { require(start < endExclusive) }
    operator fun contains(date: LocalDate) = date >= start && date < endExclusive
    companion object {
        fun day(d: LocalDate) = DateRange(d, d.plusDays(1))
        fun week(d: LocalDate): DateRange { val s = d.minusDays((d.dayOfWeek.value - 1).toLong()); return DateRange(s,s.plusDays(7)) }
        fun month(d: LocalDate): DateRange { val s = d.withDayOfMonth(1); return DateRange(s,s.plusMonths(1)) }
        fun year(d: LocalDate): DateRange { val s = d.withDayOfYear(1); return DateRange(s,s.plusYears(1)) }
    }
}
data class CategoryNode(val id: String, val parentId: String?, val name: String)
class CategoryTree(private val nodes: List<CategoryNode>) {
    private val byId = nodes.associateBy { it.id }
    init {
        require(byId.size == nodes.size)
        nodes.forEach { n ->
            val seen = mutableSetOf(n.id); var p = n.parentId
            while(p != null) { require(seen.add(p)) { "分类不能形成循环" }; p = requireNotNull(byId[p]) { "父分类不存在" }.parentId }
        }
        require(nodes.groupBy { it.parentId to it.name.trim().lowercase() }.values.all { it.size == 1 }) { "同级分类名称重复" }
    }
    fun descendants(ids: Set<String>): Set<String> {
        val result = ids.toMutableSet(); val children = nodes.groupBy { it.parentId }; val q = ArrayDeque(ids)
        while(q.isNotEmpty()) children[q.removeFirst()].orEmpty().forEach { if(result.add(it.id)) q.add(it.id) }
        return result
    }
    fun path(id: String): String { val p = mutableListOf<String>(); var n = byId[id]; while(n != null) { p.add(n.name); n = byId[n.parentId] }; return p.asReversed().joinToString(" / ") }
}
data class EffortFact(val id: String, val recordId: String, val categoryId: String, val date: LocalDate, val seconds: Long, val deleted: Boolean = false)
fun totalSeconds(efforts: List<EffortFact>, activeRecordIds: Set<String>, categoryIds: Set<String>? = null, range: DateRange? = null): Long = efforts.asSequence().filter { !it.deleted && it.recordId in activeRecordIds && (categoryIds == null || it.categoryId in categoryIds) && (range == null || it.date in range) }.distinctBy { it.id }.sumOf { it.seconds }
data class Filter(val cats: Set<String> = emptySet(), val range: DateRange? = null, val tagIds: Set<String> = emptySet(), val kind: String? = null, val query: String = "", val folderId: String? = null)
data class SearchRow(val id: String, val categoryId: String, val date: LocalDate, val kind: String, val text: String, val tags: Set<String>, val folders: Set<String>)
fun filterRows(rows: List<SearchRow>, filter: Filter, tree: CategoryTree): List<SearchRow> {
    val ids = tree.descendants(filter.cats)
    return rows.filter { (ids.isEmpty() || it.categoryId in ids) && (filter.range == null || it.date in filter.range) && (filter.tagIds.isEmpty() || it.tags.any(filter.tagIds::contains)) && (filter.kind == null || it.kind == filter.kind) && (filter.folderId == null || filter.folderId in it.folders) && it.text.contains(filter.query.trim(), ignoreCase = true) }
}
fun calendarCells(month: YearMonth): List<LocalDate?> = List(month.atDay(1).dayOfWeek.value - 1) { null } + (1..month.lengthOfMonth()).map(month::atDay)
fun hoursText(seconds: Long, precision: Int = 2) = java.math.BigDecimal.valueOf(seconds).divide(java.math.BigDecimal.valueOf(3600), precision, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
fun parseSeconds(hours: String): Long = hours.trim().ifEmpty { "0" }.toBigDecimal().also { require(it.signum() >= 0) { "时长不能为负" } }.multiply(java.math.BigDecimal.valueOf(3600)).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact()
fun splitHoursMinutes(hours: String): Pair<Int, Int> {
    val totalMinutes = runCatching { (parseSeconds(hours) + 30L) / 60L }.getOrDefault(0L).coerceAtLeast(0L)
    return (totalMinutes / 60L).toInt() to (totalMinutes % 60L).toInt()
}
fun hoursFromHm(hours: Int, minutes: Int): String {
    val secs = hours.coerceAtLeast(0).toLong() * 3600L + minutes.coerceAtLeast(0).toLong() * 60L
    return hoursText(secs, 6)
}
fun <T> nonZeroOrAll(items: List<T>, secondsOf: (T) -> Long): List<T> = items.filter { secondsOf(it) > 0 }.ifEmpty { items }
fun dateZone() = ZoneId.systemDefault().id
