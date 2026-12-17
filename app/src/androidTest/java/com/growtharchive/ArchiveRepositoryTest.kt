package com.growtharchive

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.room.testing.MigrationTestHelper
import com.growtharchive.data.*
import com.growtharchive.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ArchiveRepositoryTest {
 private lateinit var context:Context
 private lateinit var db:ArchiveDatabase
 private lateinit var repo:ArchiveRepository
 private lateinit var mediaDir:File
 @Before fun setup(){context=ApplicationProvider.getApplicationContext();db=Room.inMemoryDatabaseBuilder(context,ArchiveDatabase::class.java).build();mediaDir=File(context.cacheDir,"repo-test-${newId()}");repo=ArchiveRepository(db,MediaRepository(context,mediaDir));runBlocking{repo.initialize()}}
 @After fun close(){db.close();mediaDir.deleteRecursively()}
 @Test fun crudAndMergeKeepOriginalEfforts()=runBlocking {
  val cats=repo.snapshot().categories;val a=cats[0].id;val b=cats[1].id
  val x=repo.openDraft(date=LocalDate.of(2026,12,31)).copy(title="Java 中文",categoryId=a,hours="2",tags="笔记")
  val id=repo.save(x);assertTrue(runCatching{repo.save(x)}.isFailure)
  val y=repo.openDraft(date=LocalDate.of(2027,1,1)).copy(title="绘画",categoryId=b,hours="0.5");val other=repo.save(y)
  val before=repo.snapshot().efforts.map{it.id}.toSet();assertEquals(9000L,repo.snapshot().total())
  repo.merge(setOf(id,other),id);val s=repo.snapshot();assertEquals(before,s.efforts.map{it.id}.toSet());assertEquals(9000L,s.total());assertEquals(1800L,s.total(DateRange.day(LocalDate.of(2027,1,1)),setOf(b)));assertTrue(runCatching{repo.restore(other)}.isFailure)
  repo.softDelete(setOf(id));assertEquals(0L,repo.snapshot().total());repo.restore(id);assertEquals(9000L,repo.snapshot().total());Unit
 }
 @Test fun treeFiltersMoveAndTagRename()=runBlocking {
  val a=repo.snapshot().categories.first();repo.saveCategory(null,"Java",a.id,0xff888888L);val child=repo.snapshot().categories.first{it.name=="Java"};assertTrue(runCatching{repo.saveCategory(a.id,a.name,child.id,a.color)}.isFailure)
  val d=repo.openDraft().copy(title="算法中文",categoryId=child.id,hours="1",tags="学习笔记");val id=repo.save(d);repo.createFolder("专题");val folder=repo.snapshot().folders.single();repo.collect(setOf(id),folder.id)
  assertEquals(listOf(id),repo.snapshot().visible(Filter(cats=setOf(a.id,child.id),query="中文",folderId=folder.id)).map{it.id});assertEquals(3600L,repo.snapshot().total(categories=setOf(a.id,child.id)))
  val tag=repo.snapshot().tags.single();repo.renameTag(tag.id,"算法笔记");assertEquals(id,repo.snapshot().visible(Filter(query="算法笔记")).single().id)
  repo.moveCategory(setOf(id),a.id);assertEquals(a.id,repo.snapshot().efforts.single().categoryId);repo.deleteFolder(folder.id);assertEquals(1,repo.snapshot().visible(Filter()).size);Unit
 }
 @Test fun importCancellationHashDraftAndRestore()=runBlocking {
  val f=File(context.cacheDir,"test-${newId()}.png");Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888).apply{try{f.outputStream().use{compress(Bitmap.CompressFormat.PNG,100,it)}}finally{recycle()}}
  try{val d=repo.openDraft().copy(title="手写笔记");repo.persistDraft(d);assertEquals(d,repo.importPhotos(d,emptyList()));val imported=repo.importPhotos(d,listOf(Uri.fromFile(f),Uri.fromFile(f)));assertEquals(1,imported.assetIds.size);assertEquals(1,repo.snapshot().assets.size);assertEquals(0L,repo.snapshot().total());assertEquals(imported.assetIds,repo.getDraft(d.id)!!.assetIds)
   val asset=repo.snapshot().assets.single();assertArrayEquals(f.readBytes(),repo.media.file(asset.relativePath).readBytes());assertTrue(repo.media.file(asset.thumbPath).exists());val id=repo.save(imported);assertNull(repo.getDraft(d.id));repo.softDelete(setOf(id));repo.restore(id);assertEquals(1,repo.snapshot().photos(id).size)
   val edit=repo.openDraft(id);repo.softDelete(setOf(id));repo.restore(id);assertTrue(runCatching{repo.save(edit.copy(title="冲突"))}.isFailure);assertNotNull(repo.getDraft(edit.id));repo.discardDraft(edit.id);repo.softDelete(setOf(id));repo.purge(id);assertFalse(repo.media.file(asset.relativePath).exists())
  }finally{f.delete()};Unit
 }
 @Test fun durableDraftAfterDatabaseReopen()=runBlocking {
  val name="draft-test-${newId()}.db";val b1=Room.databaseBuilder(context,ArchiveDatabase::class.java,name).build();val r1=ArchiveRepository(b1,MediaRepository(context,File(mediaDir,"reopen")));val id=try{r1.initialize();val d=r1.openDraft().copy(title="进程重建",body="待恢复内容");r1.persistDraft(d);d.id}finally{b1.close()};val b2=Room.databaseBuilder(context,ArchiveDatabase::class.java,name).build();try{val r2=ArchiveRepository(b2,MediaRepository(context,File(mediaDir,"reopen")));assertEquals("待恢复内容",r2.getDraft(id)!!.body);assertTrue(r2.snapshot().records.isEmpty())}finally{b2.close();context.deleteDatabase(name)};Unit
 }
 @Test fun changingFavoritesUpdatesExistingDraftAndKeepsOtherFolders() = runBlocking {
  val id = repo.save(repo.openDraft().copy(title = "待收藏的记录"))
  val otherId = repo.save(repo.openDraft().copy(title = "另一条记录"))
  val draft = repo.openDraft(id)
  val default = requireNotNull(repo.toggleFavorite(id))
  assertEquals(DEFAULT_FAVORITES_NAME, default.name)
  assertEquals(default.id, repo.toggleFavorite(otherId)?.id)
  repo.createFolder("自选收藏")
  repo.createFolder("同时收藏")
  val folders = repo.snapshot().folders.associateBy { it.name }
  val chosen = folders.getValue("自选收藏").id
  val extra = folders.getValue("同时收藏").id
  repo.collect(setOf(id), extra)
  repo.moveFavorite(id, default.id, chosen)
  val recovered = requireNotNull(repo.getDraft(draft.id))
  assertEquals(setOf(chosen, extra), recovered.folderIds)
  repo.save(recovered.copy(body = "已更新"))
  assertEquals(setOf(chosen, extra), repo.snapshot().folderLinks.filter { it.recordId == id }.map { it.folderId }.toSet())
  assertNull(repo.toggleFavorite(id))
  assertFalse(repo.snapshot().isFavorite(id))
  assertTrue(repo.snapshot().isFavorite(otherId))
 }
 @Test fun milestoneZeroEffortAndIndependentVisibilitySwitches()=runBlocking {
  val cat=repo.snapshot().categories.first().id
  val g=GrowthRepository(db)
  val project=Project(newId(),cat,"核心项目")
  g.saveProject(project)
  val milestoneId=repo.save(repo.openDraft().copy(title="首次里程碑",kind="里程碑",categoryId=cat,hours="0",projectIds=setOf(project.id)))
  val snap1=repo.snapshot()
  assertEquals(0L,snap1.total())
  assertEquals(1,snap1.growth.milestones.count{it.recordId==milestoneId})
  assertTrue(snap1.records.single{it.id==milestoneId}.galleryIncluded)
  assertTrue(snap1.records.single{it.id==milestoneId}.reviewIncluded)
  repo.setVisibility(milestoneId,gallery=false,review=true)
  val snap2=repo.snapshot()
  assertFalse(snap2.records.single{it.id==milestoneId}.galleryIncluded)
  assertTrue(snap2.records.single{it.id==milestoneId}.reviewIncluded)
  assertEquals(0L,snap2.total())
  Unit
 }
 @Test fun durationOnlyQuickUpdateAndPlanFolderDraft()=runBlocking {
  val cats=repo.snapshot().categories
  val catA=cats[0].id
  val catB=cats[1].id
  repo.createFolder("常用收藏")
  val folder=repo.snapshot().folders.single()
  val growth=GrowthRepository(db)
  val planDraft=growth.openPlanDraft("周计划").copy(title="本周目标")
  growth.persistPlanDraft(planDraft)
  val planId=growth.commitPlan(planDraft)
  val id=repo.save(repo.openDraft().copy(title="",body="",categoryId=catA,hours="1.5",planIds=setOf(planId),folderIds=setOf(folder.id)))
  val s1=repo.snapshot()
  assertEquals(5400L,s1.duration(id))
  assertTrue(s1.growth.planLinks.any{it.planId==planId&&it.recordId==id})
  assertTrue(s1.folderLinks.any{it.folderId==folder.id&&it.recordId==id})
  repo.quickUpdate(id,catB,"2026-12-08","0.5")
  val s2=repo.snapshot()
  val updated=s2.records.single{it.id==id}
  assertEquals(catB,updated.categoryId)
  assertEquals("2026-12-08",updated.localDate)
  assertEquals(1800L,s2.duration(id))
  Unit
 }
}
@RunWith(AndroidJUnit4::class)
class SchemaV1Test {
 @get:Rule val helper=MigrationTestHelper(InstrumentationRegistry.getInstrumentation(),ArchiveDatabase::class.java)
 @Test fun allPublishedSchemasMigrateWithoutLosingRows() {
  val context = InstrumentationRegistry.getInstrumentation().targetContext
  for (version in 1..4) {
   val name = "schema-$version-${newId()}.db"
   try {
    helper.createDatabase(name, version).use { old ->
     old.execSQL("INSERT INTO category (id, name, color, sortOrder, createdAt, updatedAt) VALUES ('old-category', '历史分类', 0, 0, 1, 1)")
    }
    helper.runMigrationsAndValidate(name, 5, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).use { upgraded ->
     upgraded.query("SELECT name FROM category WHERE id='old-category'").use {
      assertTrue(it.moveToFirst())
      assertEquals("历史分类", it.getString(0))
     }
     upgraded.query("SELECT * FROM health_entry").use { assertFalse(it.moveToFirst()) }
     upgraded.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
    }
   } finally {
    context.deleteDatabase(name)
   }
  }
 }
}
