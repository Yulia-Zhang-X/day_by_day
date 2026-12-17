package com.growtharchive.data
import android.net.Uri
import androidx.room.withTransaction
import com.growtharchive.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

internal suspend fun readJournalLibrary(d:ArchiveDao)=JournalLibrary(d.journalRows(),d.journalBlockRows(),d.journalCheckRows(),d.journalSnapshotLineRows())
fun Snapshot.analysis(selected:Set<String> = emptySet())=ActivityAnalysis(categories.map{CategoryNode(it.id,it.parentId,it.name)},records.filter{it.deletedAt==null}.map{ActivityRecord(it.id,it.categoryId,LocalDate.parse(it.localDate))},efforts.map{EffortFact(it.id,it.recordId,it.categoryId,LocalDate.parse(it.localDate),it.durationSec,it.deletedAt!=null)},selected)
fun Snapshot.intervals():List<ActivityInterval>{val byEffort=growth.intervals.groupBy{it.effortId};return efforts.flatMap{e->val parts=byEffort[e.id].orEmpty();if(parts.isNotEmpty())parts.map{ActivityInterval(e.id,it.startUtc,it.endUtc,e.zoneId)}else if(e.startUtc!=null&&e.endUtc!=null&&(e.endUtc-e.startUtc)/1000==e.durationSec)listOf(ActivityInterval(e.id,e.startUtc,e.endUtc,e.zoneId))else emptyList()}}
// Preserve stable IDs across saves; a working copy has independent block IDs and a base revision.
class JournalRepository(private val db:ArchiveDatabase,private val records:ArchiveRepository){
 private val d=db.dao()
 private suspend fun <T> tx(f:suspend ()->T):T=records.tx(f)
 private suspend fun clone(source:JournalContent,row:Journal):JournalContent{val map=source.blocks.associate{it.id to newId()};return JournalContent(row,source.blocks.map{it.copy(id=map.getValue(it.id),journalId=row.id)},source.checks.map{it.copy(id=newId(),blockId=map.getValue(it.blockId))},source.amounts.map{it.copy(blockId=map.getValue(it.blockId))})}
 private suspend fun insertContent(c:JournalContent){d.insert(c.row);c.blocks.forEach{d.insert(it)};c.checks.forEach{d.insert(it)};c.amounts.forEach{d.insert(it)}}
 suspend fun open(kind:String,target:String?=null,chapter:String?=null,template:String?=null):JournalContent=tx{
    require(kind in listOf("日记","周记","复盘","月记"));val lib=readJournalLibrary(d);val ch=chapter?.let{id->d.chapterRows().first{it.id==id}};val plan=ch?.let{c->d.cyclePlanRows().first{it.id==c.planId}}
    val targetId=target?:ch?.reflectionJournalId
    lib.journals.firstOrNull{it.state=="DRAFT"&&((targetId!=null&&it.targetId==targetId)||(chapter!=null&&it.chapterId==chapter))}?.let{return@tx requireNotNull(lib.content(it.id))}
    val source=targetId?.let{requireNotNull(lib.content(it))};require(source==null||source.row.state=="SAVED")
    val row=source?.row?.copy(id=newId(),state="DRAFT",targetId=source.row.id,baseRevision=source.row.revision,updatedAt=now())?:Journal(newId(),if(ch!=null)"复盘" else kind,ch?.title?.plus(" · 复盘")?:"",plan?.startDate?:LocalDate.now().toString(),dateZone(),scope=if(ch!=null)"自定义" else "日",rangeStart=plan?.startDate,rangeEnd=plan?.endExclusive,chapterId=chapter)
    val c=if(source!=null)clone(source,row)else if(template!=null){val t=requireNotNull(lib.content(template));require(t.row.state=="TEMPLATE");val copied=clone(t,row.copy(title=t.row.title));copied.copy(blocks=copied.blocks.map{it.copy(dataMode="LIVE",snapshotStart=null,snapshotEnd=null,capturedAt=null)},amounts=emptyList(),checks=copied.checks.map{it.copy(done=false)})}else JournalContent(row,listOf(JournalBlock(newId(),row.id,"text",0,ch?.reflection.orEmpty())))
    insertContent(c);c
 }
 suspend fun load(id:String)=tx{readJournalLibrary(d).content(id)}
 private suspend fun store(c:JournalContent){val old=d.journalRows().first{it.id==c.row.id};require(old.state=="DRAFT");require(c.row.state=="DRAFT");require(c.blocks.map{it.id}.toSet().size==c.blocks.size);require(c.blocks.all{it.journalId==c.row.id&&it.kind in listOf("text","image","data","check")});val ids=c.blocks.map{it.id}.toSet();require(c.checks.all{it.blockId in ids}&&c.amounts.all{it.blockId in ids});d.update(c.row.copy(updatedAt=now()));d.journalBlockRows().filter{it.journalId==c.row.id}.forEach{d.delete(it)};c.blocks.forEachIndexed{i,b->d.insert(b.copy(position=i))};c.checks.forEach{d.insert(it)};c.amounts.forEach{d.insert(it)}}
 suspend fun persist(c:JournalContent)=tx{store(c)}
 suspend fun import(c:JournalContent,uris:List<Uri>):JournalContent=withContext(Dispatchers.IO){records.lock.withLock{
    require(uris.size<=50);try{val assets=uris.map(records.media::prepare);db.withTransaction{val added=assets.map{a->val id=d.byHash(a.sha256)?.id?:a.id.also{d.insert(a)};JournalBlock(newId(),c.row.id,"image",0,assetId=id)};val next=c.copy(blocks=c.blocks+added);store(next);next}}finally{records.media.cleanOrphans(d.assetRows())}
 }}
 suspend fun save(c:JournalContent):String=tx{c.row.range();require(c.row.title.isNotBlank()||c.blocks.any{it.text.isNotBlank()||it.kind!="text"});store(c);val r=c.row;val target=r.targetId?.let{id->d.journalRows().first{it.id==id}};val savedId=if(target==null){d.update(r.copy(state="SAVED",targetId=null,baseRevision=null,revision=1,updatedAt=now()));r.id}else{require(target.revision==r.baseRevision){"原日记已修改，请保留草稿"};d.journalBlockRows().filter{it.journalId==target.id}.forEach{d.delete(it)};val copied=clone(c,r.copy(id=target.id,state="SAVED",targetId=null,baseRevision=null,revision=target.revision+1,updatedAt=now()));d.update(copied.row);copied.blocks.forEachIndexed{i,b->d.insert(b.copy(position=i))};copied.checks.forEach{d.insert(it)};copied.amounts.forEach{d.insert(it)};d.delete(r);target.id};r.chapterId?.let{id->d.chapterRows().find{it.id==id}?.let{d.update(it.copy(reflectionJournalId=savedId))}};savedId}
 suspend fun template(c:JournalContent,name:String)=tx{require(name.isNotBlank());val copy=clone(c,c.row.copy(id=newId(),title=name,state="TEMPLATE",targetId=null,baseRevision=null,chapterId=null,revision=0));insertContent(copy.copy(blocks=copy.blocks.map{it.copy(dataMode="LIVE",snapshotStart=null,snapshotEnd=null,capturedAt=null)},amounts=emptyList(),checks=copy.checks.map{it.copy(done=false)}));Unit}
 suspend fun saveTemplate(c:JournalContent)=tx{val old=d.journalRows().first{it.id==c.row.id};require(old.state=="TEMPLATE"&&c.row.state=="TEMPLATE");require(c.row.title.isNotBlank()){"请填写模板名称"};val clean=c.copy(blocks=c.blocks.map{it.copy(dataMode="LIVE",snapshotStart=null,snapshotEnd=null,capturedAt=null)},amounts=emptyList(),checks=c.checks.map{it.copy(done=false)});d.update(clean.row.copy(updatedAt=now()));d.journalBlockRows().filter{it.journalId==clean.row.id}.forEach{d.delete(it)};clean.blocks.forEachIndexed{i,b->d.insert(b.copy(position=i))};clean.checks.forEach{d.insert(it)};Unit}
 suspend fun discard(id:String)=tx{val r=d.journalRows().first{it.id==id};require(r.state=="DRAFT");d.delete(r);Unit}
 suspend fun renameTemplate(id:String,name:String)=tx{require(name.isNotBlank());val r=d.journalRows().first{it.id==id};require(r.state=="TEMPLATE");d.update(r.copy(title=name.trim(),updatedAt=now()));Unit}
 suspend fun remove(id:String)=tx{val r=d.journalRows().first{it.id==id};require(r.state!="DRAFT");require(d.journalRows().none{it.targetId==id}){"请先处理编辑草稿"};d.chapterRows().filter{it.reflectionJournalId==id}.forEach{d.update(it.copy(reflectionJournalId=null))};d.delete(r);Unit}
 suspend fun confirmOcr(c:JournalContent,blockId:String,raw:String,edited:String):JournalContent=tx{val index=c.blocks.indexOfFirst{it.id==blockId&&it.kind=="image"};require(index>=0);val assetId=requireNotNull(c.blocks[index].assetId);require(d.asset(assetId)!=null);require(edited.isNotBlank()){ "请输入文字" };val next=c.copy(blocks=c.blocks.toMutableList().apply{add(index+1,JournalBlock(newId(),c.row.id,"text",index+1,edited))});store(next);d.insert(OcrResult(newId(),assetId,"ML Kit Chinese",raw,edited,"SUCCESS"));next}
}
