package com.growtharchive.domain

import java.time.*
import java.math.BigDecimal

const val TEN_THOUSAND_SECONDS = 36_000_000L
val metricKinds = listOf("duration","count","value","frequency","milestone")
val cycleKinds = listOf("日计划","周计划","月计划","自定义周期","36个10天")
val taskStates = listOf("TODO","DONE","PAUSED","DEFERRED","CANCELED")
fun cycleRange(kind:String,anchor:LocalDate):DateRange = when(kind){"日计划"->DateRange.day(anchor);"周计划"->DateRange.week(anchor);"月计划"->DateRange.month(anchor);else->DateRange(anchor,anchor.plusDays(10))}
fun chapterRanges(start:LocalDate)= (0 until 36).map { DateRange(start.plusDays(it*10L),start.plusDays((it+1)*10L)) }
fun planCompletion(states:List<String>):Pair<Int,Int> = states.count{it=="DONE"} to states.count{it!="CANCELED"}
fun copiedTaskState()="TODO"
data class TimeSegment(val start:Long,val end:Long){init{require(start<=end)}}
data class DaySlice(val date:LocalDate,val start:Long,val end:Long,val seconds:Long)
// Timer endpoints are whole seconds; elapsed clock prevents wall-clock jumps changing duration.
fun splitDays(segments:List<TimeSegment>,zone:ZoneId):List<DaySlice>{
    val ordered=segments.sortedBy{it.start};require(ordered.zipWithNext().all{(a,b)->a.end<=b.start}){"计时区间重叠"}
    return ordered.flatMap { seg->buildList {var start=seg.start;while(start<seg.end){val date=Instant.ofEpochSecond(start).atZone(zone).toLocalDate();val end=minOf(seg.end,date.plusDays(1).atStartOfDay(zone).toEpochSecond());add(DaySlice(date,start,end,end-start));start=end}} }
}
fun timerElapsed(start:Long,now:Long,sameBoot:Boolean):Long {require(sameBoot&&now>=start){"设备已重启，请确认计时区间"};return (now-start)/1000}
data class MetricPoint(val date:LocalDate,val timestamp:Long,val id:String,val value:BigDecimal)
fun aggregateMetric(kind:String,initial:BigDecimal,points:List<MetricPoint>,range:DateRange?=null):BigDecimal { val p=points.filter{range==null||it.date in range}.distinctBy{it.id};return when(kind){"value"->p.maxWithOrNull(compareBy<MetricPoint>{it.date}.thenBy{it.timestamp}.thenBy{it.id})?.value?:initial;"frequency","milestone"->BigDecimal.valueOf(p.size.toLong());else->initial+p.fold(BigDecimal.ZERO){a,v->a+v.value}} }
fun goalProgress(value:BigDecimal,initial:BigDecimal,target:BigDecimal,direction:String):Float { if(direction=="DOWN" && value<=target || direction!="DOWN" && value>=target)return 1f; val d=(target-initial).toDouble();return if(d==0.0)0f else ((value-initial).toDouble()/d).coerceIn(0.0,1.0).toFloat() }
