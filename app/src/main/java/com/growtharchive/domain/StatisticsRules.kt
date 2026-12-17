package com.growtharchive.domain

import java.time.*
import java.time.temporal.ChronoUnit

/** Mutually exclusive category ownership: the deepest selected ancestor owns each fact. */
data class ActivityRecord(val id:String,val categoryId:String,val date:LocalDate)
data class ActivityInterval(val effortId:String,val startMillis:Long,val endMillis:Long,val zone:String)
data class CategoryAmount(val id:String,val seconds:Long)
data class Overview(val seconds:Long,val records:Int,val days:Int,val amounts:List<CategoryAmount>)
data class TimeBucket(val range:DateRange,val label:String,val values:List<Long>)
class ActivityAnalysis(nodes:List<CategoryNode>, records:List<ActivityRecord>, efforts:List<EffortFact>, selected:Set<String> = emptySet()) {
    private val tree=CategoryTree(nodes)
    private val byId=nodes.associateBy{it.id}
    val groups=nodes.filter{if(selected.isEmpty())it.parentId==null else it.id in selected}.map{it.id}
    private val selectedSet=groups.toSet()
    private val owners=nodes.associate{n->var cursor:CategoryNode?=n;while(cursor!=null&&cursor.id !in selectedSet)cursor=byId[cursor.parentId];n.id to cursor?.id}
    fun owner(id:String)=owners[id]
    private val active=records.distinctBy{it.id}
    private val activeIds=active.map{it.id}.toSet()
    val facts=efforts.filter{!it.deleted&&it.recordId in activeIds&&owner(it.categoryId)!=null}.distinctBy{it.id}
    private val visibleRecords=active.filter{owner(it.categoryId)!=null}
    private val factsByDate by lazy { facts.groupBy { it.date } }
    private val recordsByDate by lazy { visibleRecords.groupBy { it.date } }
    private fun sliceFacts(range:DateRange?):List<EffortFact> = when {
        range==null -> facts
        ChronoUnit.DAYS.between(range.start, range.endExclusive) <= 400 -> buildList {
            var d = range.start
            while (d < range.endExclusive) { factsByDate[d]?.let(::addAll); d = d.plusDays(1) }
        }
        else -> facts.filter { it.date in range }
    }
    private fun sliceRecords(range:DateRange?):List<ActivityRecord> = when {
        range==null -> visibleRecords
        ChronoUnit.DAYS.between(range.start, range.endExclusive) <= 400 -> buildList {
            var d = range.start
            while (d < range.endExclusive) { recordsByDate[d]?.let(::addAll); d = d.plusDays(1) }
        }
        else -> visibleRecords.filter { it.date in range }
    }
    fun overview(range:DateRange?=null):Overview {
        val fs=sliceFacts(range);val rs=sliceRecords(range)
        val sums=fs.groupBy{owner(it.categoryId)}.mapValues{(_,v)->v.sumOf{it.seconds}}
        return Overview(fs.sumOf{it.seconds},(rs.map{it.id}+fs.map{it.recordId}).toSet().size,(rs.map{it.date}+fs.map{it.date}).toSet().size,groups.map{CategoryAmount(it,sums[it]?:0)})
    }
    fun daily(range:DateRange):Map<LocalDate,List<Long>> = sliceFacts(range).groupBy{it.date}.mapValues{(_,fs)->val sums=fs.groupBy{owner(it.categoryId)}.mapValues{(_,v)->v.sumOf{it.seconds}};groups.map{sums[it]?:0}}
    fun trend(ranges:List<Pair<DateRange,String>>):List<TimeBucket> = ranges.map{(r,label)->TimeBucket(r,label,overview(r).amounts.map{it.seconds})}
    fun dominant(date:LocalDate):String? {val a=overview(DateRange.day(date)).amounts.maxByOrNull{it.seconds};if(a!=null&&a.seconds>0)return a.id;return recordsByDate[date].orEmpty().groupingBy{owner(it.categoryId)}.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String?,Int>>{it.value}.thenBy{it.key}).firstOrNull()?.key}
    fun hourly(intervals:List<ActivityInterval>,range:DateRange?):Pair<List<Long>,Long> {
        val eligible=facts.filter{range==null||it.date in range}.associateBy{it.id};val bins=LongArray(168);var known=0L
        intervals.distinct().groupBy{it.effortId}.forEach{(id,parts)->val fact=eligible[id]?:return@forEach;var remaining=fact.seconds
            // Actual instants, including repeated/skipped DST hours. Never infer missing intervals.
            var lastEnd=Long.MIN_VALUE
            parts.sortedBy{it.startMillis}.forEach{p->var at=maxOf(p.startMillis,lastEnd);val end=p.endMillis;val zone=ZoneId.of(p.zone)
                while (at < end && remaining > 0) {
                    val instant = Instant.ofEpochMilli(at)
                    val local = instant.atZone(zone)
                    val nextHour = local.toLocalDateTime().truncatedTo(ChronoUnit.HOURS).plusHours(1)
                        .toInstant(local.offset).toEpochMilli()
                    val transition = zone.rules.nextTransition(instant)?.instant?.toEpochMilli() ?: Long.MAX_VALUE
                    val stop = minOf(end, nextHour, transition)
                    val seconds = minOf(remaining, (stop - at) / 1000)
                    if (range == null || local.toLocalDate() in range) {
                        bins[(local.dayOfWeek.value - 1) * 24 + local.hour] += seconds
                        known += seconds
                    }
                    remaining -= seconds
                    at = stop
                }
                lastEnd = maxOf(lastEnd, end)
            }
        }
        return bins.toList() to (eligible.values.sumOf{it.seconds}-known).coerceAtLeast(0)
    }
}
fun journalRange(kind:String,anchor:LocalDate,scope:String="日",customStart:LocalDate?=null,customEnd:LocalDate?=null):DateRange=when {kind=="周记"||kind=="复盘"&&scope=="周"->DateRange.week(anchor);kind=="月记"||kind=="复盘"&&scope=="月"->DateRange.month(anchor);kind=="复盘"&&scope=="自定义"->DateRange(requireNotNull(customStart),requireNotNull(customEnd));else->DateRange.day(anchor)}
fun analysisRange(period:String,anchor:LocalDate):DateRange?=when(period){"本周"->DateRange.week(anchor);"本月"->DateRange.month(anchor);"本年"->DateRange.year(anchor);else->null}
fun trendRanges(range:DateRange?,dates:List<LocalDate>):List<Pair<DateRange,String>> {
    val r=range?:dates.minOrNull()?.let{DateRange(it.withDayOfYear(1),dates.maxOrNull()!!.withDayOfYear(1).plusYears(1))}?:return emptyList()
    val days=ChronoUnit.DAYS.between(r.start,r.endExclusive);val mode=if(days<=31)0 else if(days<=366)1 else 2
    return buildList {var start=r.start;while(start<r.endExclusive){val end=minOf(r.endExclusive,when(mode){0->start.plusDays(1);1->start.withDayOfMonth(1).plusMonths(1);else->start.withDayOfYear(1).plusYears(1)});add(DateRange(start,end) to when(mode){0->"${start.monthValue}/${start.dayOfMonth}";1->"${start.monthValue}月";else->start.year.toString()});start=end}}
}
/** Moving only non-text blocks preserves the relative order of text blocks. */
fun <T> moveNonText(items:List<T>,from:Int,to:Int,isText:(T)->Boolean):List<T>{if(from !in items.indices||to !in items.indices||isText(items[from]))return items;return items.toMutableList().apply{add(to,removeAt(from))}}

/** Rolling frequency is a count within the configured inclusive calendar-day window. */
fun rollingFrequency(points:List<MetricPoint>,days:Int,dates:List<LocalDate>):List<Long>{
    require(days>0)
    val ordered=points.distinctBy{it.id}.map{it.date}.sorted()
    fun lowerBound(date:LocalDate):Int{var lo=0;var hi=ordered.size;while(lo<hi){val m=(lo+hi)/2;if(ordered[m]<date)lo=m+1 else hi=m};return lo}
    return dates.map{(lowerBound(it.plusDays(1))-lowerBound(it.minusDays(days.toLong()-1))).toLong()}
}
