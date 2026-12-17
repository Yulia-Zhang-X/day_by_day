package com.growtharchive.data

import androidx.room.withTransaction
import com.growtharchive.domain.*
import java.time.*
import java.math.BigDecimal
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** All facts come from the existing record/effort store, never from a separate counter. */
data class GrowthSnapshot(val projects:List<Project> = emptyList(),val metrics:List<Metric> = emptyList(),val links:List<RecordProject> = emptyList(),val effortLinks:List<EffortProject> = emptyList(),val observations:List<MetricObservation> = emptyList(),val milestones:List<Milestone> = emptyList(),val goals:List<Goal> = emptyList(),val goalCats:List<GoalCategory> = emptyList(),val sessions:List<TimerSession> = emptyList(),val plans:List<CyclePlan> = emptyList(),val tasks:List<PlanTask> = emptyList(),val series:List<ChapterSeries> = emptyList(),val chapters:List<Chapter> = emptyList(),val planLinks:List<PlanRecord> = emptyList(),val templates:List<PlanTemplate> = emptyList(),val intervals:List<EffortInterval> = emptyList()) {
    fun timeGoal() = goals.firstOrNull { it.archivedAt == null && '/' !in it.id }
    fun categoryTarget(goal: Goal, categoryId: String) =
        goals.firstOrNull { it.id == categoryGoalId(goal.id, categoryId) }?.targetSec ?: goal.targetSec
    fun currentTimer()=sessions.firstOrNull{it.state in listOf("RUNNING","PAUSED","FINISHED")}
    fun projectSeconds(projectId:String,s:Snapshot,range:DateRange?=null):Long {val ids=effortLinks.filter{it.projectId==projectId}.map{it.effortId}.toSet();return totalSeconds(s.efforts.filter{it.id in ids}.map{EffortFact(it.id,it.recordId,it.categoryId,LocalDate.parse(it.localDate),it.durationSec,it.deletedAt!=null)},s.records.filter{it.deletedAt==null}.map{it.id}.toSet(),range=range)}
    fun points(m:Metric,s:Snapshot):List<MetricPoint>{val active=s.records.filter{it.deletedAt==null}.map{it.id}.toSet();return observations.filter{it.metricId==m.id&&it.recordId in active}.map{MetricPoint(LocalDate.parse(it.localDate),it.observedAt,it.id,it.numericValue.toBigDecimal())}.sortedWith(compareBy<MetricPoint>{it.date}.thenBy{it.timestamp}.thenBy{it.id})}
    fun metricValue(m:Metric,s:Snapshot,range:DateRange?=null):BigDecimal {val initial=m.initialValue.toBigDecimal();val r=range?:if(m.kind=="frequency")DateRange(LocalDate.now().minusDays(m.periodDays.toLong()-1),LocalDate.now().plusDays(1))else null;return if(m.kind=="duration") (if(range==null)initial else BigDecimal.ZERO)+BigDecimal.valueOf(projectSeconds(m.projectId,s,r)).divide(BigDecimal(3600),8,java.math.RoundingMode.HALF_UP) else aggregateMetric(m.kind,if(range==null)initial else BigDecimal.ZERO,points(m,s),r)}
}
private fun categoryGoalId(goalId: String, categoryId: String) = "$goalId/$categoryId"
internal val editableObservationKinds = setOf("count", "value")
internal fun observationValue(metric: Metric, recordKind: String, input: String): String {
    require(metric.active && metric.kind != "duration")
    if (metric.kind == "milestone") require(recordKind == "里程碑")
    val value = if (metric.kind in editableObservationKinds) input.trim().toBigDecimal() else BigDecimal.ONE
    require(value.signum() >= 0 && value.precision() <= 30 && value.scale() in -30..30) { "请输入有效的非负数值" }
    return value.stripTrailingZeros().toPlainString()
}

// Draft metadata is independent from committed plan; editing does not mutate history.
data class PlanDraft(val id:String=newId(),val targetId:String?=null,val revision:Long?=null,val kind:String="周计划",val title:String="",val start:String=LocalDate.now().toString(),val days:String="7"){
    fun row()=EditorDraft(id,"plan",targetId,payload=JSONObject().put("kind",kind).put("title",title).put("start",start).put("days",days).toString(),baseRevision=revision)
    companion object{fun decode(r:EditorDraft):PlanDraft {val j=JSONObject(r.payload);return PlanDraft(r.id,r.targetId,r.baseRevision,j.optString("kind"),j.optString("title"),j.optString("start"),j.optString("days"))}}
}
class GrowthRepository(private val db:ArchiveDatabase){
    private val d=db.dao()
    private suspend fun <T> tx(f:suspend ()->T):T=withContext(Dispatchers.IO){db.withTransaction{f()}}
    suspend fun snapshot()=tx{readSnapshot()}
    internal suspend fun readSnapshot()=GrowthSnapshot(d.projectRows().sortedBy{it.sortOrder},d.metricRows(),d.recordProjectRows(),d.effortProjectRows(),d.metricObservationRows(),d.milestoneRows(),d.goalRows(),d.goalCategoryRows(),d.timerSessionRows(),d.cyclePlanRows(),d.planTaskRows().sortedBy{it.sortOrder},d.chapterSeriesRows(),d.chapterRows().sortedBy{it.ordinal},d.planRecordRows(),d.planTemplateRows(),d.effortIntervalRows())
    suspend fun saveProject(p:Project)=tx{require(p.name.isNotBlank());require(d.category(p.categoryId)!=null);val old=d.projectRows().find{it.id==p.id};require(old!=null||d.category(p.categoryId)?.archivedAt==null);if(old==null)d.insert(p.copy(name=p.name.trim(),sortOrder=(d.projectRows().maxOfOrNull{it.sortOrder}?:-1)+1))else d.update(p.copy(name=p.name.trim()));Unit}
    suspend fun archiveProject(id:String,archive:Boolean)=tx{val p=d.projectRows().first{it.id==id};d.update(p.copy(archivedAt=if(archive)now() else null));Unit}
    suspend fun reorderProject(id:String,delta:Int)=tx{val rows=d.projectRows().sortedBy{it.sortOrder}.toMutableList();val i=rows.indexOfFirst{it.id==id};val j=i+delta;if(i>=0&&j in rows.indices){java.util.Collections.swap(rows,i,j);rows.forEachIndexed{n,p->d.update(p.copy(sortOrder=n))}}}
    suspend fun saveMetric(m:Metric)=tx{require(m.name.isNotBlank()){"请填写指标名称"};require(m.unit.isNotBlank()){"请填写指标单位"};require(m.kind in metricKinds&&m.periodDays>0){"统计周期须大于0"};val initial=m.initialValue.toBigDecimal();val target=m.targetValue.toBigDecimal();require(initial>=BigDecimal.ZERO&&target>=BigDecimal.ZERO){"初始值和目标值不能为负"};require(m.direction in listOf("UP","DOWN"));require(m.kind!="duration"||m.unit=="h");require(m.kind !in listOf("frequency","milestone")||initial==BigDecimal.ZERO){"频率与里程碑指标初始值须为0"};require(if(m.direction=="DOWN")target<initial else target>initial){if(m.direction=="DOWN")"目标值须小于初始值" else "目标值须大于初始值"};require(d.projectRows().any{it.id==m.projectId});val old=d.metricRows().find{it.id==m.id};if(old!=null){require(old.kind==m.kind&&old.unit==m.unit&&old.projectId==m.projectId){"指标单位和类型固定，请新建指标"};d.update(m)}else d.insert(m);Unit}
    suspend fun observe(metricId:String,recordId:String,value:String)=tx{val m=d.metricRows().first{it.id==metricId};require(m.kind!="duration"&&m.active);val r=requireNotNull(d.record(recordId));require(d.mergeLogRows().none{it.targetId==recordId}){"合并记录保留独立历史观测，请选择新的原始记录"};require(r.deletedAt==null&&d.recordProjectRows().any{it.recordId==r.id&&it.projectId==m.projectId});val n=observationValue(m,r.kind,value);val old=d.metricObservationRows().find{it.metricId==m.id&&it.recordId==r.id};val row=MetricObservation(old?.id?:newId(),m.id,r.id,now(),r.localDate,n);if(old==null)d.insert(row)else d.update(row);Unit}
    suspend fun saveGoal(goal: Goal, cats: Set<String>, targets: Map<String, Long> = emptyMap()) = tx {
        require('/' !in goal.id && cats.isNotEmpty() && goal.targetSec > 0 && goal.mode in listOf("INDEPENDENT", "COMBINED"))
        require(d.categoryRows().map { it.id }.containsAll(cats))
        require(cats.containsAll(targets.keys) && targets.values.all { it > 0 })
        val existing = d.goalRows().associateBy { it.id }
        if (goal.id in existing) d.update(goal) else d.insert(goal)
        d.goalCategoryRows().filter { it.goalId == goal.id }.forEach { d.delete(it) }
        cats.forEach { d.insert(GoalCategory(goal.id, it)) }
        // Store each category's target as a goal so older v4 databases and backups keep working.
        targets.forEach { (categoryId, seconds) ->
            val id = categoryGoalId(goal.id, categoryId)
            val row = goal.copy(id = id, mode = "INDEPENDENT", targetSec = seconds)
            if (id in existing) d.update(row) else {
                d.insert(row)
                d.insert(GoalCategory(id, categoryId))
            }
        }
    }
    suspend fun startTimer(cat:String,projects:Set<String>,title:String,wall:Long,elapsed:Long,boot:Int,zone:String)=tx{require(d.timerSessionRows().none{it.state in listOf("RUNNING","PAUSED","FINISHED")});require(d.category(cat)?.let{it.archivedAt==null}==true);require(projects.all{id->d.projectRows().any{it.id==id&&it.archivedAt==null}});ZoneId.of(zone);d.insert(TimerSession(newId(),"RUNNING",cat,projects.joinToString(","),title.ifBlank{"专注记录"},wall/1000,elapsed,0,zone,boot));Unit}
    suspend fun timerAction(id:String,action:String,wall:Long,elapsed:Long,boot:Int)=tx{val s=d.timerSessionRows().first{it.id==id};require(s.state in listOf("RUNNING","PAUSED","FINISHED"));if(action=="DISCARD"){d.update(s.copy(state="DISCARDED",activeStartUtc=null,activeStartElapsed=null,revision=s.revision+1));return@tx};if(action=="RESUME"){require(s.state=="PAUSED");val start=maxOf(wall/1000,d.timerSegmentRows().filter{it.sessionId==id}.maxOfOrNull{it.endUtc}?:0L);d.update(s.copy(state="RUNNING",activeStartUtc=start,activeStartElapsed=elapsed,bootCount=boot,revision=s.revision+1));return@tx};require(action in listOf("PAUSE","FINISH","RECOVER")&&s.state!="FINISHED");var seconds=s.accumulatedSec;if(s.state=="RUNNING"){val start=requireNotNull(s.activeStartUtc);val n=if(action=="RECOVER")0L else timerElapsed(requireNotNull(s.activeStartElapsed),elapsed,s.bootCount==boot&&boot>=0);if(n>0)d.insert(TimerSegment(newId(),id,start,start+n));seconds+=n};d.update(s.copy(state=if(action=="FINISH")"FINISHED" else "PAUSED",activeStartUtc=null,activeStartElapsed=null,accumulatedSec=seconds,revision=s.revision+1));Unit}
    suspend fun saveTimer(id:String):String=tx{val s=d.timerSessionRows().first{it.id==id};if(s.state=="SAVED")return@tx requireNotNull(s.savedRecordId);require(s.state=="FINISHED"&&s.accumulatedSec>0){"请先结束有效计时"};val zone=ZoneId.of(s.zoneId);val slices=splitDays(d.timerSegmentRows().filter{it.sessionId==id}.map{TimeSegment(it.startUtc,it.endUtc)},zone);require(slices.sumOf{it.seconds}==s.accumulatedSec);val r=Record(newId(),"项目打卡",s.title,"",slices.first().date.toString(),s.zoneId,s.categoryId);d.insert(r);val projects=s.projectIds.split(',').filter{it.isNotBlank()}.toSet();projects.forEach{d.insert(RecordProject(r.id,it))};slices.groupBy{it.date}.entries.forEachIndexed{i,(date,parts)->val e=Effort(newId(),r.id,r.categoryId,date.toString(),s.zoneId,parts.sumOf{it.seconds},parts.first().start*1000,parts.last().end*1000,if(i==0)id else null);d.insert(e);parts.forEach{d.insert(EffortInterval(newId(),e.id,it.start*1000,it.end*1000))};projects.forEach{d.insert(EffortProject(e.id,it))}};d.update(s.copy(state="SAVED",savedRecordId=r.id,revision=s.revision+1));r.id}
    suspend fun openPlanDraft(kind:String,id:String?=null):PlanDraft=tx{val p=id?.let{d.cyclePlanRows().first{p->p.id==it}};require(p?.kind!="36个10天");val old=d.editorDraftRows().firstOrNull{it.entityType=="plan"&&id!=null&&it.targetId==id};if(old!=null)return@tx PlanDraft.decode(old);val range=p?.let{DateRange(LocalDate.parse(it.startDate),LocalDate.parse(it.endExclusive))}?:cycleRange(kind,LocalDate.now());val draft=PlanDraft(targetId=id,revision=p?.revision,kind=p?.kind?:kind,title=p?.title.orEmpty(),start=range.start.toString(),days=java.time.temporal.ChronoUnit.DAYS.between(range.start,range.endExclusive).toString());d.insert(draft.row());draft}
    suspend fun persistPlanDraft(p:PlanDraft)=tx{require(d.editorDraft(p.id)?.entityType=="plan");d.update(p.row());Unit}
    suspend fun discardPlanDraft(id:String)=tx{d.editorDraft(id)?.takeIf{it.entityType=="plan"}?.let{d.delete(it)};Unit}
    suspend fun commitPlan(p:PlanDraft):String=tx{require(p.kind in cycleKinds.dropLast(1)&&p.title.isNotBlank());val start=LocalDate.parse(p.start);val days=p.days.toLong();require(days in 1..36500);val old=p.targetId?.let{d.cyclePlanRows().first{a->a.id==it}};require(old==null||old.revision==p.revision){"计划已修改，请重新打开"};require(d.editorDraft(p.id)?.entityType=="plan");val row=CyclePlan(old?.id?:p.id,p.kind,p.title.trim(),p.start,start.plusDays(days).toString(),old?.templateId,old?.copiedFromId,old?.archivedAt,(old?.revision?:-1)+1);if(old==null)d.insert(row)else d.update(row);d.delete(requireNotNull(d.editorDraft(p.id)));row.id}
    suspend fun copyPlan(id:String,start:LocalDate):String=tx{val p=d.cyclePlanRows().first{it.id==id};require(p.kind!="36个10天");val n=p.copy(id=newId(),startDate=start.toString(),endExclusive=start.plusDays(java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(p.startDate),LocalDate.parse(p.endExclusive))).toString(),copiedFromId=p.id,archivedAt=null,revision=0);d.insert(n);d.planTaskRows().filter{it.planId==id}.forEach{d.insert(it.copy(id=newId(),planId=n.id,status="TODO",completedAt=null,dueDate=it.dueDate?.let{v->start.plusDays(java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(p.startDate),LocalDate.parse(v))).toString()}))};n.id}
    suspend fun archivePlan(id:String,archive:Boolean)=tx{val p=d.cyclePlanRows().first{it.id==id};require(p.kind!="36个10天");d.update(p.copy(archivedAt=if(archive)now()else null,revision=p.revision+1));Unit}
    suspend fun deletePlan(id:String)=tx{val p=d.cyclePlanRows().first{it.id==id};require(p.kind!="36个10天");d.delete(p);Unit}
    suspend fun saveTask(t:PlanTask)=tx{require(t.title.isNotBlank()&&t.status in taskStates&&t.priority in listOf("REQUIRED","OPTIONAL"));require(d.cyclePlanRows().any{it.id==t.planId});t.dueDate?.let{LocalDate.parse(it)};t.projectId?.let{id->require(d.projectRows().any{it.id==id})};t.metricId?.let{id->require(d.metricRows().any{it.id==id&&it.projectId==t.projectId})};val old=d.planTaskRows().firstOrNull{it.id==t.id};val row=t.copy(completedAt=if(t.status=="DONE")old?.completedAt?:now()else null);if(old==null)d.insert(row)else d.update(row);Unit}
    suspend fun deleteTask(id:String)=tx{d.planTaskRows().find{it.id==id}?.let{d.delete(it)};Unit}
    suspend fun createSeries(name:String,start:LocalDate):String=tx{require(name.isNotBlank());val s=ChapterSeries(newId(),name.trim(),start.toString());d.insert(s);chapterRanges(start).forEachIndexed{i,r->val title="第 ${i+1} 章";val p=CyclePlan(newId(),"36个10天",title,r.start.toString(),r.endExclusive.toString());d.insert(p);d.insert(Chapter(newId(),s.id,i+1,p.id,title,0))};s.id}
    suspend fun saveChapter(c:Chapter)=tx{require(c.title.isNotBlank()&&c.targetSec>=0);val old=d.chapterRows().first{it.id==c.id};require(c.seriesId==old.seriesId&&c.ordinal==old.ordinal&&c.planId==old.planId);d.update(c);val p=d.cyclePlanRows().first{it.id==c.planId};d.update(p.copy(title=c.title,revision=p.revision+1));Unit}
    suspend fun saveTemplate(planId:String,title:String)=tx{val p=d.cyclePlanRows().first{it.id==planId};require(title.isNotBlank()&&p.kind!="36个10天");val ts=d.planTaskRows().filter{it.planId==planId}.sortedBy{it.sortOrder};val j=JSONObject().put("days",java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(p.startDate),LocalDate.parse(p.endExclusive))).put("count",ts.size);ts.forEachIndexed{i,t->j.put("task$i",JSONObject().put("title",t.title).put("priority",t.priority).put("project",t.projectId.orEmpty()).put("metric",t.metricId.orEmpty()).put("due",t.dueDate?.let{java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(p.startDate),LocalDate.parse(it)).toString()}.orEmpty()).toString())};d.insert(PlanTemplate(newId(),p.kind,title.trim(),1,j.toString()));Unit}
    suspend fun fromTemplate(id:String,start:LocalDate):String=tx{val t=d.planTemplateRows().first{it.id==id};require(t.version==1);val j=JSONObject(t.content);val p=CyclePlan(newId(),t.kind,t.title,start.toString(),start.plusDays(j.optString("days").toLong()).toString(),templateId=t.id);d.insert(p);repeat(j.optString("count").toInt()){i->val a=JSONObject(j.optString("task$i"));d.insert(PlanTask(newId(),p.id,a.optString("title"),a.optString("priority"),"TODO",a.optString("due").takeIf{it.isNotBlank()}?.let{start.plusDays(it.toLong()).toString()},null,i,a.optString("project").takeIf{it.isNotBlank()},a.optString("metric").takeIf{it.isNotBlank()}))};p.id}
    suspend fun renameTemplate(id:String,name:String)=tx{require(name.isNotBlank());val t=d.planTemplateRows().first{it.id==id};d.update(t.copy(title=name.trim()));Unit}
    suspend fun updateTemplateContent(id:String,kind:String,title:String,days:Long,tasks:List<PlanTask>)=tx{
        require(title.isNotBlank()&&kind in cycleKinds.dropLast(1)&&days in 1..36500){"请填写有效的模板名称、周期和天数"}
        val old=d.planTemplateRows().first{it.id==id}
        val j=JSONObject().put("days",days).put("count",tasks.size)
        tasks.forEachIndexed{i,t->require(t.title.isNotBlank()){"任务名称不能为空"};j.put("task$i",JSONObject().put("title",t.title.trim()).put("priority",t.priority).put("project",t.projectId.orEmpty()).put("metric",t.metricId.orEmpty()).put("due",t.dueDate.orEmpty()).toString())}
        d.update(old.copy(kind=kind,title=title.trim(),content=j.toString()))
        Unit
    }
    suspend fun deleteTemplate(id:String)=tx{d.planTemplateRows().find{it.id==id}?.let{d.delete(it)};Unit}
    suspend fun linkRecord(plan:String,record:String,include:Boolean)=tx{require(d.cyclePlanRows().any{it.id==plan}&&d.record(record)?.let{it.deletedAt==null}==true);val row=PlanRecord(plan,record);val exists=d.planRecordRows().contains(row);if(include&&!exists)d.insert(row);if(!include&&exists)d.delete(row);Unit}
}
