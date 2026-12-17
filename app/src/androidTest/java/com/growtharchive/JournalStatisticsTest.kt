package com.growtharchive
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.growtharchive.data.*
import com.growtharchive.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class JournalStatisticsTest {
 @Test fun persistedDraftSnapshotAndOriginalMedia()=runBlocking {
  val ctx=ApplicationProvider.getApplicationContext<Context>();val name="journal-${newId()}.db";val root=File(ctx.cacheDir,newId());val f=File(ctx.cacheDir,"${newId()}.png");Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888).apply{try{f.outputStream().use{compress(Bitmap.CompressFormat.PNG,100,it)}}finally{recycle()}}
  var db=Room.databaseBuilder(ctx,ArchiveDatabase::class.java,name).build()
  try {
   var repo=ArchiveRepository(db,MediaRepository(ctx,root));repo.initialize();var jr=JournalRepository(db,repo)
   val date=LocalDate.of(2026,12,31);val cat=repo.snapshot().categories.first().id;val d=repo.openDraft(date=date).copy(title="投入",categoryId=cat,hours="2");val id=repo.save(d)
   val j=jr.open("周记");val b=JournalBlock(newId(),j.row.id,"data",1,dataMode="SNAPSHOT",snapshotStart="2026-12-28",snapshotEnd="2027-01-04",capturedAt=now());val check=JournalBlock(newId(),j.row.id,"check",2);val c=j.copy(row=j.row.copy(title="长文周记",localDate=date.toString()),blocks=j.blocks.map{it.copy(text="正文".repeat(800))}+b+check,checks=listOf(JournalCheck(newId(),check.id,0,"练习",true)),amounts=listOf(JournalSnapshotLine(b.id,cat,"学习",7200)))
   val imported=jr.import(c,listOf(Uri.fromFile(f)));val assetId=imported.blocks.last().assetId!!;db.close();db=Room.databaseBuilder(ctx,ArchiveDatabase::class.java,name).build();repo=ArchiveRepository(db,MediaRepository(ctx,root));repo.initialize();jr=JournalRepository(db,repo)
   val recovered=jr.load(j.row.id)!!;assertEquals(1600,recovered.blocks.first().text.length);assertTrue(recovered.checks.single().done);assertEquals(7200L,recovered.amounts.single().seconds);val asset=repo.snapshot().assets.first{it.id==assetId};assertArrayEquals(f.readBytes(),repo.media.file(asset.relativePath).readBytes());assertEquals(DateRange(LocalDate.of(2026,12,28),LocalDate.of(2027,1,4)),recovered.row.range())
   val saved=jr.save(recovered);assertEquals("SAVED",jr.load(saved)!!.row.state);val edit=jr.open("周记",saved);jr.persist(edit.copy(row=edit.row.copy(title="草稿标题")));assertEquals("长文周记",jr.load(saved)!!.row.title);jr.discard(edit.row.id);val next=jr.open("周记");assertNotEquals(saved,next.row.id);jr.discard(next.row.id)
   repo.softDelete(setOf(id));assertEquals(0L,repo.snapshot().analysis().overview(recovered.row.range()).seconds);assertEquals(7200L,jr.load(saved)!!.amounts.single().seconds);repo.restore(id);assertEquals(7200L,repo.snapshot().analysis().overview(recovered.row.range()).seconds)
  }finally{db.close();ctx.deleteDatabase(name);f.delete();root.deleteRecursively()};Unit
 }
 @Test fun chapterReflectionMigratesLegacyTextOnOpen()=runBlocking {
  val ctx=ApplicationProvider.getApplicationContext<Context>();val db=Room.inMemoryDatabaseBuilder(ctx,ArchiveDatabase::class.java).build();val root=File(ctx.cacheDir,newId())
  try{val repo=ArchiveRepository(db,MediaRepository(ctx,root));repo.initialize();val g=GrowthRepository(db);val j=JournalRepository(db,repo);val id=g.createSeries("十天",LocalDate.of(2028,2,25));val ch=g.snapshot().chapters.first{it.seriesId==id};g.saveChapter(ch.copy(reflection="旧阶段总结"));val draft=j.open("复盘",chapter=ch.id);assertEquals("旧阶段总结",draft.blocks.first().text);assertEquals(LocalDate.of(2028,3,6),draft.row.range().endExclusive);val saved=j.save(draft);assertEquals(saved,g.snapshot().chapters.first{it.id==ch.id}.reflectionJournalId);assertEquals(saved,j.open("复盘",chapter=ch.id).row.targetId)}finally{db.close();root.deleteRecursively()};Unit
 }
 @Test fun journalTemplateEditPersistsAndInstantiates()=runBlocking {
  val ctx=ApplicationProvider.getApplicationContext<Context>();val db=Room.inMemoryDatabaseBuilder(ctx,ArchiveDatabase::class.java).build();val root=File(ctx.cacheDir,newId())
  try{val repo=ArchiveRepository(db,MediaRepository(ctx,root));repo.initialize();val jr=JournalRepository(db,repo);val draft=jr.open("日记");val edited=draft.copy(row=draft.row.copy(title="复盘底稿"),blocks=draft.blocks.map{it.copy(text="初始段落")});jr.template(edited,"日记模板");val tplId=repo.snapshot().journals.journals.single{it.state=="TEMPLATE"}.id;val tpl=jr.load(tplId)!!;jr.saveTemplate(tpl.copy(row=tpl.row.copy(title="更新后模板"),blocks=tpl.blocks.map{it.copy(text="模板正文")}));val fromTpl=jr.open("日记",template=tplId);assertEquals("更新后模板",fromTpl.row.title);assertEquals("模板正文",fromTpl.blocks.single().text)}finally{db.close();root.deleteRecursively()};Unit
 }
}
