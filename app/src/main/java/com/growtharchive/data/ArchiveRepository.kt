package com.growtharchive.data

import android.net.Uri
import androidx.room.withTransaction
import com.growtharchive.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.channels.awaitClose
import androidx.room.InvalidationTracker
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate

const val RECORD_DEFAULT_KIND = "图文记录"
const val QUICK_NOTE_KIND = "随手记"
const val DEFAULT_FAVORITES_NAME = "默认收藏夹"
val recordKinds = listOf(RECORD_DEFAULT_KIND, QUICK_NOTE_KIND, "项目打卡", "里程碑")

fun EditorDraft.isQuickNote(): Boolean = entityType == "record" &&
    runCatching { JSONObject(payload).optString("kind") == QUICK_NOTE_KIND }.getOrDefault(false)

data class Snapshot(val categories: List<Category> = emptyList(), val records: List<Record> = emptyList(), val efforts: List<Effort> = emptyList(), val assets: List<Asset> = emptyList(), val links: List<RecordAsset> = emptyList(), val tags: List<Tag> = emptyList(), val tagLinks: List<RecordTag> = emptyList(), val folders: List<Folder> = emptyList(), val folderLinks: List<FolderRecord> = emptyList(), val drafts: List<EditorDraft> = emptyList(), val ocr: List<OcrResult> = emptyList(), val growth:GrowthSnapshot=GrowthSnapshot(), val journals:JournalLibrary=JournalLibrary()) {
    val tree by lazy { CategoryTree(categories.map { CategoryNode(it.id,it.parentId,it.name) }) }
    private val assetsById by lazy { assets.associateBy { it.id } }
    private val photosByRecord by lazy { links.groupBy { it.recordId } }
    private val effortByRecord by lazy { efforts.filter { it.deletedAt==null }.groupBy { it.recordId } }
    private val favoriteIds by lazy { folderLinks.mapTo(mutableSetOf()) { it.recordId } }
    fun isFavorite(id: String): Boolean = id in favoriteIds
    fun visible(filter: Filter): List<Record> {
        val tagById = tags.associateBy { it.id }; val linksByRecord = links.groupBy { it.recordId }; val ocrByAsset = ocr.filter { it.state == "SUCCESS" }.groupBy { it.assetId }; val tagsByRecord = tagLinks.groupBy { it.recordId }; val foldersByRecord = folderLinks.groupBy { it.recordId }
        val rows = records.filter { it.deletedAt == null }.map { r ->
            val ts = tagsByRecord[r.id].orEmpty().map { it.tagId }.toSet()
            val words = linksByRecord[r.id].orEmpty().flatMap { ocrByAsset[it.assetId].orEmpty() }.map { it.editedText ?: it.rawText }
            SearchRow(r.id,r.categoryId,LocalDate.parse(r.localDate),r.kind,listOf(r.title,r.body,tree.path(r.categoryId),ts.mapNotNull { tagById[it]?.name }.joinToString(" "),words.joinToString(" ")).joinToString("\n"),ts,foldersByRecord[r.id].orEmpty().map { it.folderId }.toSet())
        }
        val ids = filterRows(rows,filter,tree).map { it.id }.toSet()
        return records.filter { it.id in ids }.sortedWith(compareByDescending<Record> { it.localDate }.thenByDescending { it.createdAt })
    }
    fun photos(id: String): List<Asset> = photosByRecord[id].orEmpty().sortedBy { it.position }.mapNotNull { assetsById[it.assetId] }
    fun duration(id: String): Long = effortByRecord[id].orEmpty().sumOf { it.durationSec }
    fun total(range: DateRange? = null, categories: Set<String>? = null): Long = totalSeconds(efforts.map { EffortFact(it.id,it.recordId,it.categoryId,LocalDate.parse(it.localDate),it.durationSec,it.deletedAt!=null) },records.filter { it.deletedAt==null }.map { it.id }.toSet(),categories?.let(tree::descendants),range)
}
data class RecordDraft(val id: String = newId(), val targetId: String? = null, val baseRevision: Long? = null, val title: String = "", val body: String = "", val kind: String = RECORD_DEFAULT_KIND, val date: String = LocalDate.now().toString(), val categoryId: String = "", val hours: String = "", val tags: String = "", val gallery: Boolean = true, val review: Boolean = true, val assetIds: List<String> = emptyList(), val zone: String = dateZone(), val projectIds:Set<String> = emptySet(), val metricInputs: Map<String, String> = emptyMap(), val planIds: Set<String> = emptySet(), val folderIds: Set<String> = emptySet()) {
    fun payload(): String = JSONObject().apply { put("title",title);put("body",body);put("kind",kind);put("date",date);put("categoryId",categoryId);put("hours",hours);put("tags",tags);put("gallery",gallery);put("review",review);put("zone",zone);put("projects",projectIds.joinToString(","));put("metrics",JSONObject(metricInputs));put("plans",planIds.joinToString(","));put("folders",folderIds.joinToString(",")) }.toString()
    companion object { fun decode(row: EditorDraft, ids: List<String>): RecordDraft { require(row.payloadVersion==1); val j = JSONObject(row.payload); return RecordDraft(row.id,row.targetId,row.baseRevision,j.optString("title"),j.optString("body"),j.optString("kind",RECORD_DEFAULT_KIND),j.optString("date"),j.optString("categoryId"),j.optString("hours"),j.optString("tags"),j.optBoolean("gallery",true),j.optBoolean("review",true),ids,j.optString("zone",dateZone()),j.optString("projects").split(',').filter{it.isNotBlank()}.toSet(),j.optJSONObject("metrics")?.let{m->m.keys().asSequence().associateWith{m.getString(it)}}.orEmpty(),j.optString("plans").split(',').filter{it.isNotBlank()}.toSet(),j.optString("folders").split(',').filter{it.isNotBlank()}.toSet()) } }
}
interface RecordRepository {
    fun observeChanges(): Flow<Unit>
    suspend fun snapshot(): Snapshot
    suspend fun getDraft(id:String): RecordDraft?
    suspend fun openDraft(targetId:String?=null, kind:String=RECORD_DEFAULT_KIND, date:LocalDate=LocalDate.now()): RecordDraft
    suspend fun persistDraft(draft:RecordDraft)
    suspend fun importPhotos(draft:RecordDraft, uris:List<Uri>): RecordDraft
    suspend fun save(draft:RecordDraft): String
    suspend fun discardDraft(id:String)
    suspend fun merge(ids:Set<String>, targetId:String)
    suspend fun moveCategory(ids:Set<String>, categoryId:String)
    suspend fun softDelete(ids:Set<String>)
    suspend fun restore(id:String)
    suspend fun purge(id:String)
}
interface CategoryRepository { suspend fun saveCategory(id:String?, name:String, parentId:String?, color:Long); suspend fun archiveCategory(id:String, archive:Boolean); suspend fun reorderCategories(ids:List<String>); suspend fun renameTag(id:String,name:String) }
class ArchiveRepository(private val db: ArchiveDatabase, val media: MediaRepository) : RecordRepository, CategoryRepository {
    private val dao = db.dao(); internal val lock=Mutex()
    internal suspend fun <T> tx(block:suspend ()->T):T=withContext(Dispatchers.IO) { lock.withLock { db.withTransaction { block() } } }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun observeChanges():Flow<Unit> = callbackFlow {
        val observer=object:InvalidationTracker.Observer("record","effort","category","asset","record_asset","tag","record_tag","folder","folder_record","editor_draft","draft_asset","ocr_result","merge_log","journal","journal_block","journal_check","journal_snapshot","effort_interval") {
            override fun onInvalidated(tables:Set<String>) { trySend(Unit) }
        }
        db.invalidationTracker.addObserver(observer);trySend(Unit)
        awaitClose { db.invalidationTracker.removeObserver(observer) }
    }.flowOn(Dispatchers.IO)
    suspend fun initialize() = withContext(Dispatchers.IO) { lock.withLock {
        db.withTransaction {
            if(dao.categoryRows().isEmpty()) listOf("学习","绘画","阅读","运动","练字","生活").forEachIndexed { i,n -> dao.insert(Category(newId(),name=n,color=listOf(0xFF4E79A7L,0xFFE09B66L,0xFF9278ABL,0xFF659A8AL,0xFFC48191L,0xFF87929CL)[i],sortOrder=i)) }
            pruneUnusedAssets()
        }; media.cleanOrphans(dao.assetRows())
    } }
    override suspend fun snapshot()=tx { Snapshot(dao.categoryRows().sortedBy{it.sortOrder},dao.recordRows(),dao.effortRows(),dao.assetRows(),dao.recordAssetRows(),dao.tagRows(),dao.recordTagRows(),dao.folderRows().sortedBy{it.sortOrder},dao.folderRecordRows(),dao.editorDraftRows().sortedByDescending{it.updatedAt},dao.ocrResultRows(), GrowthRepository(db).readSnapshot(),readJournalLibrary(dao)) }
    private suspend fun pruneUnusedAssets() {
        // Journal drafts, saved journals and templates retain original media.
        val used=dao.recordAssetRows().map{it.assetId}.toSet()+dao.draftAssetRows().map{it.assetId}+dao.journalBlockRows().mapNotNull{it.assetId}
        dao.assetRows().filter{it.id !in used}.forEach{dao.delete(it)}
    }
    private suspend fun store(d:RecordDraft) {
        val row=EditorDraft(d.id,targetId=d.targetId,payload=d.payload(),baseRevision=d.baseRevision)
        if(dao.editorDraft(d.id)==null) dao.insert(row) else dao.update(row)
        dao.clearDraftAssets(d.id); d.assetIds.distinct().forEachIndexed { i,id -> dao.insert(DraftAsset(d.id,id,i)) }
    }
    override suspend fun getDraft(id:String)=tx { dao.editorDraft(id)?.takeIf{it.entityType=="record"}?.let { RecordDraft.decode(it,dao.draftAssetRows().filter { a->a.draftId==id }.sortedBy{a->a.position}.map{a->a.assetId}) } }
    override suspend fun openDraft(targetId:String?,kind:String,date:LocalDate)=tx {
        val previous=dao.editorDraftRows().firstOrNull { it.entityType=="record" && targetId!=null && it.targetId==targetId }
        if(previous!=null) return@tx RecordDraft.decode(previous,dao.draftAssetRows().filter { it.draftId==previous.id }.sortedBy{it.position}.map{it.assetId})
        val r=targetId?.let { requireNotNull(dao.record(it)).also { r->require(r.deletedAt==null) } }
        val d=if(r==null) {
            val quickNote = kind == QUICK_NOTE_KIND
            val categories = dao.categoryRows().sortedBy { it.sortOrder }
            val category = categories.firstOrNull { it.archivedAt == null } ?: categories.firstOrNull().takeIf { quickNote }
            RecordDraft(kind=kind,date=date.toString(),categoryId=category?.id.orEmpty(),gallery=!quickNote,review=!quickNote)
        } else {
            val tags=dao.recordTagRows().filter{it.recordId==r.id}.map{it.tagId}.toSet()
            val metrics = if (dao.mergeLogRows().any { it.targetId == r.id }) emptyMap() else {
                val editable = dao.metricRows().filter { it.active && it.kind in editableObservationKinds }.map { it.id }.toSet()
                dao.metricObservationRows().filter { it.recordId == r.id && it.metricId in editable }
                    .associate { it.metricId to it.numericValue }
            }
            RecordDraft(targetId=r.id,baseRevision=r.revision,title=r.title,body=r.body,kind=r.kind,date=r.localDate,categoryId=r.categoryId,hours=java.math.BigDecimal.valueOf(dao.effortRows().filter{it.recordId==r.id&&it.deletedAt==null}.sumOf{it.durationSec}).divide(java.math.BigDecimal.valueOf(3600),10,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString(),tags=dao.tagRows().filter{it.id in tags}.joinToString("，"){it.name},gallery=r.galleryIncluded,review=r.reviewIncluded,assetIds=dao.recordAssetRows().filter{it.recordId==r.id}.sortedBy{it.position}.map{it.assetId},zone=r.zoneId,projectIds=dao.recordProjectRows().filter{it.recordId==r.id}.map{it.projectId}.toSet(),metricInputs=metrics,planIds=dao.planRecordRows().filter{it.recordId==r.id}.map{it.planId}.toSet(),folderIds=dao.folderRecordRows().filter{it.recordId==r.id}.map{it.folderId}.toSet())
        };store(d);d
    }
    override suspend fun persistDraft(draft:RecordDraft)=tx { store(draft) }
    override suspend fun importPhotos(draft:RecordDraft,uris:List<Uri>):RecordDraft=withContext(Dispatchers.IO) { lock.withLock {
        if(uris.isEmpty()) return@withLock draft
        require(uris.size<=50) { "一次最多导入50张图片" }
        try {
            val prepared=uris.map(media::prepare)
            db.withTransaction {
                val ids=prepared.map { a->dao.byHash(a.sha256)?.id ?: a.id.also { dao.insert(a) } }
                val updated=draft.copy(assetIds=(draft.assetIds+ids).distinct()); store(updated);updated
            }
        } finally { media.cleanOrphans(dao.assetRows()) }
    } }
    override suspend fun save(draft:RecordDraft):String=tx {
        val secs=parseSeconds(draft.hours)
        require(draft.title.isNotBlank() || draft.body.isNotBlank() || draft.assetIds.isNotEmpty() || secs > 0L) { "请填写内容、添加图片或设置投入时长" }
        require(draft.kind in recordKinds); val date=LocalDate.parse(draft.date).toString(); java.time.ZoneId.of(draft.zone)
        val cat=requireNotNull(dao.category(draft.categoryId)) { "请选择分类" }; val old=draft.targetId?.let { requireNotNull(dao.record(it)) }
        require(old==null||old.deletedAt==null); require(old==null||old.revision==draft.baseRevision) { "记录已变化，请保留草稿或重新打开" }
        require(cat.archivedAt==null||old?.categoryId==cat.id) { "分类已归档" }
        val id=old?.id?:draft.id; require(dao.editorDraft(draft.id)!=null) { "草稿已提交或移除" }
        val fallbackTitle = draft.body.lineSequence().firstOrNull()?.trim()?.take(40)?.ifBlank { null }
            ?: if (draft.assetIds.isNotEmpty()) "照片记录" else "${cat.name}记录"
        val r=Record(id,draft.kind,draft.title.trim().ifBlank { fallbackTitle },draft.body,date,draft.zone,cat.id,draft.gallery,draft.review,revision=(old?.revision?:-1)+1,createdAt=old?.createdAt?:now())
        val es=dao.effortRows().filter{it.recordId==id&&it.deletedAt==null}
        val merged=dao.mergeLogRows().any{it.targetId==id};val timed=es.any{it.sourceSessionId!=null} || dao.effortIntervalRows().any{v->es.any{it.id==v.effortId}}
        if(merged||timed) require(secs==es.sumOf{it.durationSec} && old?.categoryId==r.categoryId && old.localDate==r.localDate) { "合并记录保留原投入；可编辑正文、图片与标签" }
        if(old==null) dao.insert(r) else dao.update(r.copy(sourceJournalId=old.sourceJournalId))
        if(!merged&&!timed) {
            require(es.size<=1 && es.none { it.sourceSessionId!=null }) { "计时记录需在计时编辑器中调整" }
            if(es.isEmpty() && secs>0) dao.insert(Effort(newId(),id,cat.id,date,draft.zone,secs))
            else es.firstOrNull()?.let { dao.update(it.copy(categoryId=cat.id,localDate=date,zoneId=draft.zone,durationSec=secs,updatedAt=now())) }
        }
        val existingMilestones=dao.milestoneRows().filter{it.recordId==id};if(!merged&&existingMilestones.isNotEmpty())require(r.kind=="里程碑"){"里程碑记录保留原类型"};
        val oldProjects=dao.recordProjectRows().filter{it.recordId==id}.map{it.projectId}.toSet()
        require(draft.projectIds.all{p->dao.projectRows().any{it.id==p&&(it.archivedAt==null||p in oldProjects)}})
        val observations = dao.metricObservationRows().filter { it.recordId == id }
        val metricDefinitions = dao.metricRows().associateBy { it.id }
        if (merged || timed) require(draft.projectIds == oldProjects) { "合并或计时记录的原项目归属保持不变" }
        if (!merged) {
            val values = draft.metricInputs.filterKeys { key ->
                metricDefinitions[key]?.let { it.active && it.kind in editableObservationKinds && it.projectId in draft.projectIds } == true
            }
            val byMetric = observations.associateBy { it.metricId }
            values.forEach { (metricId, input) ->
                val observation = byMetric[metricId]
                if (input.isBlank()) {
                    observation?.let { dao.delete(it) }
                } else {
                    val value = observationValue(metricDefinitions.getValue(metricId), r.kind, input)
                    val row = MetricObservation(observation?.id ?: newId(),metricId,id,observation?.observedAt ?: now(),date,value)
                    if (observation == null) dao.insert(row) else dao.update(row)
                }
            }
            val kept = observations.filter { it.metricId !in values }
            require(kept.all { metricDefinitions.getValue(it.metricId).projectId in draft.projectIds }) { "请先处理关联的指标记录" }
            if (!timed) kept.forEach { dao.update(it.copy(localDate = date)) }
        }
        if (!merged && !timed) {
            dao.recordProjectRows().filter{it.recordId==id}.forEach{dao.delete(it)};draft.projectIds.forEach{dao.insert(RecordProject(id,it))}
            dao.effortRows().filter{it.recordId==id}.forEach{e->dao.effortProjectRows().filter{it.effortId==e.id}.forEach{dao.delete(it)};draft.projectIds.forEach{dao.insert(EffortProject(e.id,it))}}
        }
        if(r.kind=="里程碑"&&!merged){val oldM=dao.milestoneRows().firstOrNull{it.recordId==id};val m=Milestone(oldM?.id?:newId(),id,draft.projectIds.singleOrNull(),oldM?.metricId,r.title,r.localDate);if(oldM==null)dao.insert(m)else dao.update(m)}
        val validPlanIds = dao.cyclePlanRows().map { it.id }.toSet()
        val oldPlanIds = dao.planRecordRows().filter { it.recordId == id }.map { it.planId }.toSet()
        (oldPlanIds - draft.planIds).forEach { dao.delete(PlanRecord(it, id)) }
        (draft.planIds - oldPlanIds).filter { it in validPlanIds }.forEach { dao.insert(PlanRecord(it, id)) }
        val validFolderIds = dao.folderRows().map { it.id }.toSet()
        val oldFolderIds = dao.folderRecordRows().filter { it.recordId == id }.map { it.folderId }.toSet()
        (oldFolderIds - draft.folderIds).forEach { dao.delete(FolderRecord(it, id)) }
        (draft.folderIds - oldFolderIds).filter { it in validFolderIds }.forEach { dao.insert(FolderRecord(it, id)) }
        dao.clearRecordAssets(id);draft.assetIds.distinct().forEachIndexed{i,a->dao.insert(RecordAsset(id,a,i))}
        dao.clearRecordTags(id);val existing=dao.tagRows().associateBy{it.name.lowercase()}.toMutableMap()
        draft.tags.split(',', '，','\n').map{it.trim()}.filter{it.isNotBlank()}.distinctBy{it.lowercase()}.forEach { name -> val t=existing[name.lowercase()]?:Tag(newId(),name).also { dao.insert(it);existing[name.lowercase()]=it }; dao.insert(RecordTag(id,t.id)) }
        dao.editorDraft(draft.id)?.let{dao.delete(it)};id
    }
    suspend fun quickUpdate(id: String, categoryId: String, date: String, hours: String) = tx {
        val parsedDate = LocalDate.parse(date).toString()
        val cat = requireNotNull(dao.category(categoryId)) { "请选择分类" }
        val old = requireNotNull(dao.record(id))
        require(old.deletedAt == null)
        require(cat.archivedAt == null || old.categoryId == cat.id) { "分类已归档" }
        val secs = parseSeconds(hours)
        val es = dao.effortRows().filter { it.recordId == id && it.deletedAt == null }
        val merged = dao.mergeLogRows().any { it.targetId == id }
        val timed = es.any { it.sourceSessionId != null } || dao.effortIntervalRows().any { v -> es.any { it.id == v.effortId } }
        require(!merged && !timed) { "合并或计时记录保留原投入日期与时长" }
        dao.update(old.copy(categoryId = cat.id, localDate = parsedDate, revision = old.revision + 1, updatedAt = now()))
        require(es.size <= 1) { "多笔投入请保留原分段" }
        if (es.isEmpty() && secs > 0) {
            val e = Effort(newId(), id, cat.id, parsedDate, old.zoneId, secs)
            dao.insert(e)
            dao.recordProjectRows().filter { it.recordId == id }.forEach { dao.insert(EffortProject(e.id, it.projectId)) }
        } else {
            es.firstOrNull()?.let { dao.update(it.copy(categoryId = cat.id, localDate = parsedDate, durationSec = secs, updatedAt = now())) }
        }
        dao.metricObservationRows().filter { it.recordId == id }.forEach { dao.update(it.copy(localDate = parsedDate)) }
        dao.milestoneRows().filter { it.recordId == id }.forEach { dao.update(it.copy(occurredDate = parsedDate)) }
    }
    override suspend fun discardDraft(id:String)=withContext(Dispatchers.IO) { lock.withLock { db.withTransaction { dao.editorDraft(id)?.let{dao.delete(it)};pruneUnusedAssets() }; media.cleanOrphans(dao.assetRows());Unit } }
    override suspend fun merge(ids:Set<String>,targetId:String)=tx {
        require(ids.size>=2 && targetId in ids);val records=ids.map{requireNotNull(dao.record(it)).also{r->require(r.deletedAt==null)}}; val target=records.first{it.id==targetId}
        val all=dao.recordAssetRows();val mediaIds=all.filter{it.recordId==targetId}.sortedBy{it.position}.map{it.assetId}+all.filter{it.recordId in ids-targetId}.sortedBy{it.position}.map{it.assetId}
        val tagIds=dao.recordTagRows().filter{it.recordId in ids}.map{it.tagId}.distinct();val folderIds=dao.folderRecordRows().filter{it.recordId in ids}.map{it.folderId}.distinct();val existingFolders=dao.folderRecordRows().filter{it.recordId==targetId}.map{it.folderId}.toSet()
        dao.clearRecordAssets(targetId);mediaIds.distinct().forEachIndexed{i,a->dao.insert(RecordAsset(targetId,a,i))};dao.clearRecordTags(targetId);tagIds.forEach{dao.insert(RecordTag(targetId,it))};(folderIds-existingFolders).forEach{dao.insert(FolderRecord(it,targetId))}
        dao.effortRows().filter{it.recordId in ids-targetId}.forEach{dao.update(it.copy(recordId=targetId,updatedAt=now()))}
        val projectIds=dao.recordProjectRows().filter{it.recordId in ids}.map{it.projectId}.toSet();val existingProjects=dao.recordProjectRows().filter{it.recordId==targetId}.map{it.projectId}.toSet();(projectIds-existingProjects).forEach{dao.insert(RecordProject(targetId,it))}
        dao.metricObservationRows().filter{it.recordId in ids-targetId}.forEach{dao.update(it.copy(recordId=targetId))}
        dao.milestoneRows().filter{it.recordId in ids-targetId}.forEach{dao.update(it.copy(recordId=targetId))}
        val planIds=dao.planRecordRows().filter{it.recordId in ids}.map{it.planId}.toSet();val existingPlans=dao.planRecordRows().filter{it.recordId==targetId}.map{it.planId}.toSet();(planIds-existingPlans).forEach{dao.insert(PlanRecord(it,targetId))}
        records.filter{it.id!=targetId}.forEach{r->dao.update(r.copy(deletedAt=now(),mergedIntoId=targetId,revision=r.revision+1,updatedAt=now()));dao.insert(MergeLog(r.id,targetId))}
        dao.update(target.copy(body=records.sortedBy{it.createdAt}.joinToString("\n\n"){it.title+"\n"+it.body},galleryIncluded=records.all{it.galleryIncluded},reviewIncluded=records.all{it.reviewIncluded},revision=target.revision+1,updatedAt=now()));Unit
    }
    override suspend fun moveCategory(ids:Set<String>,categoryId:String)=tx {
        require(dao.category(categoryId)?.archivedAt==null && dao.category(categoryId)!=null); val merged=dao.mergeLogRows().map{it.targetId}.toSet()
        ids.forEach{id->val r=requireNotNull(dao.record(id));require(r.deletedAt==null);dao.update(r.copy(categoryId=categoryId,revision=r.revision+1,updatedAt=now()))}
        // Explicit move affects ordinary efforts; merged records retain heterogeneous facts.
        dao.effortRows().filter{it.recordId in ids && it.recordId !in merged}.forEach{dao.update(it.copy(categoryId=categoryId,updatedAt=now()))};Unit
    }
    override suspend fun softDelete(ids:Set<String>)=tx { ids.forEach { markDeleted(it) } }
    suspend fun deleteEditedRecord(draft: RecordDraft) = tx {
        markDeleted(requireNotNull(draft.targetId))
        dao.editorDraft(draft.id)?.let { dao.delete(it) }
    }
    private suspend fun markDeleted(id: String) {
        val record = requireNotNull(dao.record(id))
        if (record.deletedAt == null) dao.update(record.copy(deletedAt = now(), revision = record.revision + 1, updatedAt = now()))
    }
    suspend fun setVisibility(id:String,gallery:Boolean,review:Boolean)=tx { val r=requireNotNull(dao.record(id));require(r.deletedAt==null);dao.update(r.copy(galleryIncluded=gallery,reviewIncluded=review,revision=r.revision+1,updatedAt=now()));Unit }
    override suspend fun restore(id:String)=tx { val r=requireNotNull(dao.record(id));require(r.mergedIntoId==null){"合并来源不能单独恢复"};dao.update(r.copy(deletedAt=null,revision=r.revision+1,updatedAt=now()));Unit }
    override suspend fun purge(id:String)=withContext(Dispatchers.IO){ lock.withLock {
        db.withTransaction {
            val r=requireNotNull(dao.record(id));require(r.deletedAt!=null&&r.mergedIntoId==null)
            // Permanently removing a merged record also removes the original, already soft-deleted sources.
            val rows=dao.recordRows();val children=rows.groupBy{it.mergedIntoId};val ordered=mutableListOf<Record>()
            fun visit(x:Record) { children[x.id].orEmpty().forEach(::visit);ordered.add(x) }
            visit(r);val ids=ordered.map{it.id}.toSet();dao.mergeLogRows().filter{it.sourceId in ids||it.targetId in ids}.forEach{dao.delete(it)}
            ordered.forEach{dao.delete(it)};pruneUnusedAssets()
        };media.cleanOrphans(dao.assetRows())
    } }
    override suspend fun saveCategory(id:String?,name:String,parentId:String?,color:Long)=tx { require(name.trim().isNotEmpty() && '/' !in name) { "分类名称不能为空或包含斜杠" };val rows=dao.categoryRows();val old=rows.firstOrNull{it.id==id};if(parentId!=null)require(rows.any{it.id==parentId&&it.archivedAt==null}) { "请选择有效的父分类" };val r=old?.copy(name=name.trim(),parentId=parentId,color=color,updatedAt=now())?:Category(newId(),parentId,name.trim(),color,(rows.maxOfOrNull{it.sortOrder}?:-1)+1);CategoryTree((rows.filter{it.id!=r.id}+r).map{CategoryNode(it.id,it.parentId,it.name)});if(old==null)dao.insert(r)else dao.update(r);Unit }
    override suspend fun archiveCategory(id:String,archive:Boolean)=tx { val r=requireNotNull(dao.category(id));val rows=dao.categoryRows();val tree=CategoryTree(rows.map{CategoryNode(it.id,it.parentId,it.name)});val ids=tree.descendants(setOf(id));if(!archive)require(r.parentId==null || rows.first{it.id==r.parentId}.archivedAt==null){"请先恢复父分类"};if(archive)require(rows.any{it.archivedAt==null&&it.id !in ids}){"至少保留一个分类"};rows.filter{it.id in ids}.forEach{dao.update(it.copy(archivedAt=if(archive)now()else null,updatedAt=now()))};Unit }
    override suspend fun reorderCategories(ids:List<String>)=tx { val rows=dao.categoryRows();require(ids.toSet()==rows.map{it.id}.toSet()&&ids.size==rows.size);ids.forEachIndexed{i,id->dao.update(rows.first{it.id==id}.copy(sortOrder=i,updatedAt=now()))};Unit }
    override suspend fun renameTag(id:String,name:String)=tx { require(name.isNotBlank());require(dao.tagRows().none{it.id!=id&&it.name.equals(name.trim(),true)});dao.update(requireNotNull(dao.tag(id)).copy(name=name.trim(),updatedAt=now()));Unit }
    suspend fun createFolder(name:String)=tx { require(name.isNotBlank());dao.insert(Folder(newId(),name.trim(),dao.folderRows().size));Unit }
    suspend fun deleteFolder(id:String)=tx { dao.folder(id)?.let{dao.delete(it)};Unit }
    suspend fun collect(ids:Set<String>,folderId:String)=tx {
        val existing=dao.folderRecordRows().filter{it.folderId==folderId}.map{it.recordId}.toSet()
        (ids-existing).forEach{dao.insert(FolderRecord(folderId,it))}
        updateDraftFolders(ids, added = setOf(folderId))
    }

    suspend fun toggleFavorite(id: String): Folder? = tx {
        require(dao.record(id)?.let { it.deletedAt == null } == true) { "记录已不存在" }
        val links = dao.folderRecordRows().filter { it.recordId == id }
        if (links.isNotEmpty()) {
            links.forEach { dao.delete(it) }
            updateDraftFolders(setOf(id), removed = links.map { it.folderId }.toSet())
            null
        } else {
            val folders = dao.folderRows()
            val folder = folders.firstOrNull { it.name == DEFAULT_FAVORITES_NAME }
                ?: Folder(newId(), DEFAULT_FAVORITES_NAME, folders.size).also { dao.insert(it) }
            dao.insert(FolderRecord(folder.id, id))
            updateDraftFolders(setOf(id), added = setOf(folder.id))
            folder
        }
    }

    suspend fun moveFavorite(id: String, from: String, to: String) = tx {
        if (from == to) return@tx
        require(dao.record(id)?.let { it.deletedAt == null } == true) { "记录已不存在" }
        val links = dao.folderRecordRows().filter { it.recordId == id }
        val source = requireNotNull(links.firstOrNull { it.folderId == from }) { "收藏已更改" }
        requireNotNull(dao.folder(to)) { "收藏夹已不存在" }
        if (links.none { it.folderId == to }) dao.insert(FolderRecord(to, id))
        dao.delete(source)
        updateDraftFolders(setOf(id), added = setOf(to), removed = setOf(from))
    }

    private suspend fun updateDraftFolders(ids: Set<String>, added: Set<String> = emptySet(), removed: Set<String> = emptySet()) {
        dao.editorDraftRows().filter { it.entityType == "record" && it.targetId in ids }.forEach { row ->
            val payload = JSONObject(row.payload)
            val existing = payload.optString("folders").split(',').filter { it.isNotBlank() }.toSet()
            val next = (existing - removed) + added
            if (next != existing) dao.update(row.copy(payload = payload.put("folders", next.joinToString(",")).toString()))
        }
    }
}
