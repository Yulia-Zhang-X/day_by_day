package com.growtharchive

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.growtharchive.data.*
import com.growtharchive.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.time.*
import java.io.File

@RunWith(AndroidJUnit4::class)
class GrowthPlanRepositoryTest {
 @Test fun recordSavesTwoMetricObservationsWithoutDuplicatingEffort() = runBlocking {
  val category = records.snapshot().categories.first().id
  val project = Project(newId(), category, "练习")
  growth.saveProject(project)
  val count = Metric(newId(), project.id, "完成量", "count", "次", "UP", "SUM", "0", "20", 7)
  val value = Metric(newId(), project.id, "速度", "value", "字每分", "UP", "LATEST", "0", "100", 7)
  growth.saveMetric(count)
  growth.saveMetric(value)
  val draft = records.openDraft().copy(title="一次练习", hours="0.5", projectIds=setOf(project.id),
      metricInputs=mapOf(count.id to "2", value.id to "15.5"))
  records.persistDraft(draft)
  val id = records.save(requireNotNull(records.getDraft(draft.id)))
  val edit = records.openDraft(id)
  assertEquals(draft.metricInputs, edit.metricInputs)
  val original = growth.snapshot().observations.first { it.metricId == value.id }.id
  records.save(edit.copy(metricInputs=mapOf(count.id to "", value.id to "20")))
  val snapshot = records.snapshot()
  assertEquals(1800L, snapshot.total())
  assertEquals(original, snapshot.growth.observations.single().id)
  assertEquals("20", snapshot.growth.observations.single().numericValue)
 }
 @Test fun independentGoalTargetsSurviveModeChanges() = runBlocking {
  val categories = records.snapshot().categories
  val (first, second) = categories
  val ids = setOf(first.id, second.id)
  val original = Goal(newId(), "一万小时", "INDEPENDENT", 3600)
  growth.saveGoal(original, ids)
  assertEquals(3600L, growth.snapshot().categoryTarget(original, first.id))
  growth.saveGoal(original, ids, mapOf(first.id to 7200L, second.id to 10800L))
  growth.saveGoal(original.copy(mode="COMBINED",targetSec=18000), ids)
  val snapshot = growth.snapshot()
  val goal = requireNotNull(snapshot.timeGoal())
  assertEquals("COMBINED", goal.mode)
  assertEquals(18000L, goal.targetSec)
  assertEquals(7200L, snapshot.categoryTarget(goal, first.id))
  assertEquals(10800L, snapshot.categoryTarget(goal, second.id))
 }
 private lateinit var db:ArchiveDatabase
 private lateinit var records:ArchiveRepository
 private lateinit var growth:GrowthRepository
 private lateinit var dir:File
 @Before fun setup(){val context=ApplicationProvider.getApplicationContext<Context>();dir=File(context.cacheDir,"growth-test-${newId()}");db=Room.inMemoryDatabaseBuilder(context,ArchiveDatabase::class.java).build();records=ArchiveRepository(db,MediaRepository(context,dir));growth=GrowthRepository(db);runBlocking{records.initialize()}}
 @After fun close(){db.close();dir.deleteRecursively()}
 @Test fun projectMergePreservesPhysicalAttribution()=runBlocking{val cat=records.snapshot().categories.first().id;val p=Project(newId(),cat,"Java");val q=Project(newId(),cat,"算法");growth.saveProject(p);growth.saveProject(q);val r=records.openDraft().copy(title="Java",hours="2",projectIds=setOf(p.id,q.id));val id=records.save(r);val other=records.openDraft().copy(title="独立记录",hours="1",projectIds=setOf(q.id));val otherId=records.save(other);records.merge(setOf(id,otherId),id);var s=records.snapshot();assertEquals(10800L,s.total());assertEquals(7200L,s.growth.projectSeconds(p.id,s));assertEquals(10800L,s.growth.projectSeconds(q.id,s));growth.archiveProject(p.id,true);s=records.snapshot();assertEquals(7200L,s.growth.projectSeconds(p.id,s));records.softDelete(setOf(id));s=records.snapshot();assertEquals(0L,s.growth.projectSeconds(p.id,s));records.restore(id);assertEquals(10800L,records.snapshot().total());Unit}
 @Test fun timerAcrossMidnightIsIdempotent()=runBlocking{val cat=records.snapshot().categories.first().id;val start=LocalDateTime.of(2027,12,31,23,30).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();growth.startTimer(cat,emptySet(),"专注",start,1000,1,"Asia/Shanghai");val timer=growth.snapshot().currentTimer()!!;growth.timerAction(timer.id,"PAUSE",start+1800000,1801000,1);growth.timerAction(timer.id,"RESUME",start+3600000,3601000,1);growth.timerAction(timer.id,"FINISH",start+9000000,9001000,1);val id=growth.saveTimer(timer.id);assertEquals(id,growth.saveTimer(timer.id));val s=records.snapshot();assertEquals(7200L,s.total());assertEquals(1800L,s.total(DateRange.day(LocalDate.of(2027,12,31))));assertEquals(5400L,s.total(DateRange.day(LocalDate.of(2028,1,1))));val edit=records.openDraft(id);records.save(edit.copy(title="更新标题"));assertEquals(7200L,records.snapshot().total());Unit}
 @Test fun independentCyclesCopyAndChapterBounds()=runBlocking{val raw=growth.openPlanDraft("周计划");val p=raw.copy(title="周",start="2027-12-28",days="7");growth.persistPlanDraft(p);val id=growth.commitPlan(p);growth.saveTask(PlanTask(newId(),id,"完成","REQUIRED","DONE",null,null,0,null,null));val copied=growth.copyPlan(id,LocalDate.of(2028,1,7));growth.saveTemplate(id,"模板");val template=growth.snapshot().templates.single();val from=growth.fromTemplate(template.id,LocalDate.of(2028,2,1));val series=growth.createSeries("360天",LocalDate.of(2027,12,28));val g=growth.snapshot();assertEquals("DONE",g.tasks.single{it.planId==id}.status);assertEquals("TODO",g.tasks.single{it.planId==copied}.status);assertEquals("TODO",g.tasks.single{it.planId==from}.status);val chapters=g.chapters.filter{it.seriesId==series};assertEquals(36,chapters.size);assertEquals(LocalDate.of(2027,12,28).plusDays(360).toString(),g.plans.single{it.id==chapters.last().planId}.endExclusive);assertEquals("2027-12-28",g.plans.single{it.id==id}.startDate);Unit}
 @Test fun draftDoesNotOverwriteSavedPlan()=runBlocking{val d=growth.openPlanDraft("日计划").copy(title="未保存");growth.persistPlanDraft(d);assertTrue(growth.snapshot().plans.isEmpty());val row=records.snapshot().drafts.single{it.id==d.id};assertEquals("未保存",PlanDraft.decode(row).title);val id=growth.commitPlan(d);assertEquals("未保存",growth.snapshot().plans.single{it.id==id}.title);assertTrue(runCatching{growth.commitPlan(d)}.isFailure);Unit}
 @Test fun updatePlanTemplateContentAppliesToNewPlan()=runBlocking{val raw=growth.openPlanDraft("周计划").copy(title="原计划",days="7");growth.persistPlanDraft(raw);val pid=growth.commitPlan(raw);growth.saveTask(PlanTask(newId(),pid,"旧任务","REQUIRED","DONE",null,null,0,null,null));growth.saveTemplate(pid,"原模板");val tpl=growth.snapshot().templates.single();growth.updateTemplateContent(tpl.id,"自定义周期","更新模板",10L,listOf(PlanTask(newId(),"","新任务A","OPTIONAL","TODO",null,null,0,null,null),PlanTask(newId(),"","新任务B","REQUIRED","TODO",null,null,1,null,null)));val created=growth.fromTemplate(tpl.id,LocalDate.of(2028,3,1));val g=growth.snapshot();assertEquals("更新模板",g.plans.single{it.id==created}.title);assertEquals("2028-03-11",g.plans.single{it.id==created}.endExclusive);assertEquals(listOf("新任务A","新任务B"),g.tasks.filter{it.planId==created}.map{it.title});Unit}
}
