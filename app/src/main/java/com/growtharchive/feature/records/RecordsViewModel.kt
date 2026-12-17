package com.growtharchive.feature.records
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.growtharchive.app.GrowthApplication
import com.growtharchive.app.Preferences
import com.growtharchive.data.*
import com.growtharchive.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate
import java.time.YearMonth
import java.io.File

data class FavoriteNotice(val recordId: String, val folder: Folder?)

data class RecordsUiState(val fontPreview:Int?=null,val loading:Boolean=true,val snapshot:Snapshot=Snapshot(),val prefs:Preferences?=null,val appLock:Boolean=false,val filter:Filter=Filter(),val mode:String="时间轴",val month:YearMonth=YearMonth.now(),val day:LocalDate=LocalDate.now(),val selected:Set<String> = emptySet(),val managing:Boolean=false,val draft:RecordDraft?=null,val restoredDraft:Boolean=false,val launchEntry:String?=null,val launchMedia:String?=null,val busy:Boolean=false,val error:String?=null,val planDraft:PlanDraft?=null,val lastRecordSave:Long?=null,val favoriteNotice:FavoriteNotice?=null)
class RecordsViewModel(app:Application):AndroidViewModel(app) {
    private val c=(app as GrowthApplication).container
    private val repo=c.records
    val health=c.health
    fun waterTarget(ml:Int?){action{c.preferences.waterTarget(ml)}}
    fun exportHealth(uri:Uri,csv:String){action{withContext(Dispatchers.IO){
        requireNotNull(getApplication<Application>().contentResolver.openOutputStream(uri,"wt")).bufferedWriter(Charsets.UTF_8).use{it.write(csv)}
    }}}
    fun citeHealth(target:String?, date:String, summary:String){
        action {
            retainJournalChanges()
            val draft=journals.open("日记",target)
            val blocks=draft.blocks.toMutableList()
            val last=blocks.lastOrNull()
            if(last?.kind=="text") blocks[blocks.lastIndex]=last.copy(text=listOf(last.text,summary).filter{it.isNotBlank()}.joinToString("\n\n"))
            else blocks.add(JournalBlock(newId(),draft.row.id,"text",blocks.size,summary))
            val result=draft.copy(row=if(target==null)draft.row.copy(localDate=date) else draft.row,blocks=blocks)
            journals.persist(result)
            _journal.value=result
        }
    }
    val growth=c.growth
    val journals=c.journals
    private val _journal=MutableStateFlow<JournalContent?>(null); val journal=_journal.asStateFlow()
    private var journalFlush:Job?=null
    private var initialJournal: JournalContent? = null
    private suspend fun retainJournalChanges() {
        journalFlush?.cancelAndJoin()
        val draft = _journal.value?.takeIf { it.row.state == "DRAFT" }
        if (draft != null) {
            if (draft == initialJournal) journals.discard(draft.row.id) else journals.persist(draft)
        }
        initialJournal = null
        _journal.value = null
    }
    fun openJournal(kind: String, target: String? = null, chapter: String? = null, template: String? = null) = action {
        retainJournalChanges()
        val draft = journals.open(kind, target, chapter, template)
        initialJournal = draft.takeUnless { _ui.value.snapshot.journals.journals.any { row -> row.id == draft.row.id } }
        _journal.value = draft
    }
    fun openJournalTemplate(id:String){action{retainJournalChanges();_journal.value=journals.load(id)?.takeIf{it.row.state=="TEMPLATE"}}}
    fun recoverJournal(id:String){action{if (_journal.value?.row?.id != id) { retainJournalChanges();_journal.value=journals.load(id) }}}
    fun changeJournal(v:JournalContent){if(_ui.value.busy)return;_journal.value=v;if(v.row.state!="DRAFT")return;journalFlush?.cancel();journalFlush=viewModelScope.launch{try{delay(200);journals.persist(v)}catch(e:CancellationException){throw e}catch(e:Exception){report(e.message?:"日记保存失败")}}}
    fun flushJournal(){val v=_journal.value?:return;if(_ui.value.busy||v.row.state!="DRAFT")return;journalFlush?.cancel();journalFlush=viewModelScope.launch{try{journals.persist(v)}catch(e:CancellationException){throw e}catch(e:Exception){report(e.message?:"日记保存失败")}}}
    fun closeJournal(save:Boolean=false,discard:Boolean=false) = action {
        if (!save && !discard) {
            retainJournalChanges()
        } else {
            journalFlush?.cancelAndJoin()
            val draft = _journal.value ?: return@action
            if (draft.row.state == "TEMPLATE") {
                if (save) journals.saveTemplate(draft)
            } else if (save) journals.save(draft) else journals.discard(draft.row.id)
            initialJournal = null
            _journal.value = null
        }
    }
    fun journalPhotos(uris:List<Uri>){if(uris.isEmpty())return;action{journalFlush?.cancelAndJoin();val v=_journal.value?:return@action;_journal.value=journals.import(v,uris)}}
    fun confirmJournalOcr(blockId:String,raw:String,edited:String){action{journalFlush?.cancelAndJoin();val v=_journal.value?:return@action;_journal.value=journals.confirmOcr(v,blockId,raw,edited)}}
    fun chartLayout(order:List<String>,hidden:Set<String>){viewModelScope.launch{c.preferences.charts(order,hidden)}}
    private val _ui=MutableStateFlow(RecordsUiState()); val ui=_ui.asStateFlow()
    private var flush:Job?=null
    init { viewModelScope.launch { try { c.backups.finishPending();repo.initialize();refresh() } catch(e:Exception) { _ui.update { it.copy(error=e.message?:"初始化失败",loading=false) } } };viewModelScope.launch { c.preferences.flow.collect { p->_ui.update{it.copy(prefs=p)} } };viewModelScope.launch { c.preferences.appLockFlow.collect { v->_ui.update{it.copy(appLock=v)} } } }
    private suspend fun refresh(){val s=repo.snapshot();_ui.update{it.copy(snapshot=s,loading=false)}}
    fun file(path:String):File=c.media.file(path)
    fun report(message:String){_ui.update{it.copy(error=message)}}
    fun clearError(){_ui.update{it.copy(error=null)}}
    fun filter(f:Filter){_ui.update{it.copy(filter=f,selected=emptySet())}}
    fun mode(m:String){_ui.update{it.copy(mode=m,selected=emptySet())}}
    fun month(m:YearMonth){_ui.update{it.copy(month=m,day=m.atDay(1))}}
    fun day(d:LocalDate){_ui.update{it.copy(day=d)}}
    fun managing(v:Boolean){_ui.update{it.copy(managing=v,selected=emptySet())}}
    fun select(id:String){_ui.update{it.copy(managing=true,selected=if(id in it.selected)it.selected-id else it.selected+id)}}
    fun action(block:suspend ()->Unit){ if(_ui.value.busy)return;_ui.update{it.copy(busy=true)};viewModelScope.launch{try{flush?.join();block();refresh()}catch(e:CancellationException){throw e}catch(e:Exception){report(e.message?:"操作失败")}finally{_ui.update{it.copy(busy=false)}}} }
    private var initialDraft: RecordDraft? = null
    fun start(id:String?=null,kind:String=RECORD_DEFAULT_KIND,date:LocalDate=LocalDate.now(),launchMedia:String?=null,projectIds:Set<String> = emptySet(),categoryId:String?=null,launchEntry:String?=null){action{val existingDraft=id!=null&&_ui.value.snapshot.drafts.any{it.entityType=="record"&&it.targetId==id};val raw=repo.openDraft(id,kind,date);val d=if(id==null)raw.copy(projectIds=projectIds,categoryId=categoryId?:raw.categoryId)else raw;if(d!=raw)repo.persistDraft(d);initialDraft=d.takeUnless{existingDraft};_ui.update{it.copy(draft=d,restoredDraft=existingDraft,launchEntry=launchEntry?:launchMedia?:kind,launchMedia=launchMedia)}}}
    fun consumeMediaLaunch(){_ui.update{it.copy(launchMedia=null)}}
    fun recover(id:String){action{val d=repo.getDraft(id);initialDraft=null;_ui.update{it.copy(draft=d,restoredDraft=d!=null,launchEntry=d?.kind)}}}
    fun dismissRestoredDraft(){_ui.update{it.copy(restoredDraft=false)}}
    fun change(d:RecordDraft){if(_ui.value.busy)return;_ui.update{it.copy(draft=d)};flush?.cancel();flush=viewModelScope.launch{try{delay(350);repo.persistDraft(d)}catch(e:CancellationException){throw e}catch(e:Exception){report(e.message?:"草稿保存失败")}}}
    fun flushDraft(){flushJournal();flushPlanDraft();val d=_ui.value.draft?:return; if(_ui.value.busy)return;flush?.cancel();flush=viewModelScope.launch{try{repo.persistDraft(d)}catch(e:Exception){if(e !is CancellationException)report("草稿保存失败")}}}
    fun leave() = action {
        val draft = _ui.value.draft ?: return@action
        if (draft == initialDraft) repo.discardDraft(draft.id) else repo.persistDraft(draft)
        closeRecordEditor()
    }
    fun discard(){action{_ui.value.draft?.let{repo.discardDraft(it.id)};closeRecordEditor()}}
    fun toggleCat() {
        viewModelScope.launch {
            try { c.preferences.toggleCat() } catch (e:java.io.IOException) { report("小猫显示设置保存失败") }
        }
    }

    private fun closeRecordEditor(saved: Boolean = false) {
        initialDraft = null
        _ui.update { it.copy(draft=null, restoredDraft=false, launchEntry=null, launchMedia=null,
            lastRecordSave=if(saved) android.os.SystemClock.elapsedRealtime() else it.lastRecordSave) }
    }
    fun save(){action{val d=_ui.value.draft?:return@action;repo.save(d);closeRecordEditor(saved=true)}}
    fun saveCopy(){action{val d=_ui.value.draft?:return@action;val copy=d.copy(targetId=null,baseRevision=null,hours="0",projectIds=emptySet(),metricInputs=emptyMap(),planIds=emptySet());repo.persistDraft(copy);repo.save(copy);closeRecordEditor(saved=true)}}
    fun import(uris:List<Uri>,temporary:File?=null){if(uris.isEmpty())return;action{try{val d=_ui.value.draft?:repo.openDraft();val next=repo.importPhotos(d,uris);_ui.update{it.copy(draft=next)}}finally{temporary?.delete()}}}
    fun delete(ids:Set<String>){action{repo.softDelete(ids);_ui.update{it.copy(selected=emptySet(),managing=false,
        favoriteNotice=it.favoriteNotice?.takeUnless { notice -> notice.recordId in ids })}}}
    fun deleteEditedRecord() = action {
        val draft = _ui.value.draft ?: return@action
        repo.deleteEditedRecord(draft)
        _ui.update { it.copy(favoriteNotice = it.favoriteNotice?.takeUnless { notice -> notice.recordId == draft.targetId }) }
        closeRecordEditor()
    }
    fun restore(id:String){action{repo.restore(id)}}
    fun purge(id:String){action{repo.purge(id)}}
    fun merge(ids:Set<String>,target:String){action{repo.merge(ids,target);_ui.update{it.copy(selected=emptySet(),managing=false)}}}
    fun move(ids:Set<String>,cat:String){action{repo.moveCategory(ids,cat);_ui.update{it.copy(selected=emptySet(),managing=false)}}}
    fun folder(name:String){action{repo.createFolder(name)}}
    fun deleteFolder(id: String) = action {
        repo.deleteFolder(id)
        _ui.update {
            it.copy(filter = if (it.filter.folderId == id) it.filter.copy(folderId = null) else it.filter,
                favoriteNotice = it.favoriteNotice?.takeUnless { notice -> notice.folder?.id == id })
        }
    }
    fun collect(ids:Set<String>,folder:String){action{repo.collect(ids,folder)}}
    fun toggleFavorite(id: String) = action {
        val folder = repo.toggleFavorite(id)
        _ui.update { it.copy(favoriteNotice = FavoriteNotice(id, folder)) }
    }
    fun moveFavorite(id: String, from: String, to: Folder) = action {
        repo.moveFavorite(id, from, to.id)
        _ui.update { it.copy(favoriteNotice = FavoriteNotice(id, to)) }
    }
    fun dismissFavoriteNotice(){_ui.update{it.copy(favoriteNotice=null)}}
    fun category(id:String?,name:String,parent:String?,color:Long){action{repo.saveCategory(id,name,parent,color)}}
    fun archive(id:String,v:Boolean){action{repo.archiveCategory(id,v)}}
    fun reorder(ids:List<String>){action{repo.reorderCategories(ids)}}
    fun tag(id:String,name:String){action{repo.renameTag(id,name)}}
    private var planFlush:Job?=null
    fun openPlan(kind:String,id:String?=null){action{val p=growth.openPlanDraft(kind,id);_ui.update{it.copy(planDraft=p)}}}
    fun recoverPlan(p:PlanDraft){_ui.update{it.copy(planDraft=p)}}
    fun changePlan(p:PlanDraft){_ui.update{it.copy(planDraft=p)};planFlush?.cancel();planFlush=viewModelScope.launch{try{delay(250);growth.persistPlanDraft(p)}catch(e:CancellationException){throw e}catch(e:Exception){report(e.message?:"计划草稿保存失败")}}}
    private fun flushPlanDraft(){val p=_ui.value.planDraft?:return;planFlush?.cancel();planFlush=viewModelScope.launch{try{growth.persistPlanDraft(p)}catch(e:CancellationException){throw e}catch(e:Exception){report(e.message?:"计划草稿保存失败")}}}
    fun leavePlan(){action{planFlush?.cancelAndJoin();_ui.value.planDraft?.let{growth.persistPlanDraft(it)};_ui.update{it.copy(planDraft=null)}}}
    fun discardPlan(){action{planFlush?.cancelAndJoin();_ui.value.planDraft?.let{growth.discardPlanDraft(it.id)};_ui.update{it.copy(planDraft=null)}}}
    fun savePlan(done:(String)->Unit){action{planFlush?.cancelAndJoin();val p=_ui.value.planDraft?:return@action;growth.persistPlanDraft(p);val id=growth.commitPlan(p);_ui.update{it.copy(planDraft=null)};done(id)}}
    private val _restore=MutableStateFlow<com.growtharchive.feature.settings.RestorePreview?>(null);val restorePreview=_restore.asStateFlow()
    private val _backupMessage=MutableStateFlow<String?>(null);val backupMessage=_backupMessage.asStateFlow()
    fun clearBackupMessage(){_backupMessage.value=null}
    private suspend fun flushAll(){journalFlush?.cancelAndJoin();planFlush?.cancelAndJoin();_journal.value?.let{journals.persist(it)};_ui.value.planDraft?.let{growth.persistPlanDraft(it)};_ui.value.draft?.let{repo.persistDraft(it)}}
    fun exportBackup(uri:Uri){action{flushAll();c.backups.export(uri);_backupMessage.value="备份已导出"}}
    fun inspectBackup(uri:Uri){action{_restore.value?.let{c.backups.cancel(it)};_restore.value=null;_restore.value=c.backups.prepare(uri)}}
    fun cancelRestore(){_restore.value?.let{c.backups.cancel(it)};_restore.value=null}
    fun confirmRestore() = action {
        val preview = _restore.value ?: return@action
        val preferencesApplied = try {
            flushAll()
            c.backups.restore(preview)
        } finally {
            c.backups.cancel(preview)
            _restore.value = null
        }
        _journal.value = null
        initialJournal = null
        initialDraft = null
        _ui.update { it.copy(draft = null, planDraft = null, favoriteNotice = null, selected = emptySet(), filter = Filter()) }
        _backupMessage.value = if (preferencesApplied) "恢复完成" else "档案已恢复，设置将在下次启动时重试"
    }
    fun exportRollback(uri:Uri){action{c.backups.exportRollback(uri);_backupMessage.value="恢复前备份已导出"}}
    fun exportReadable(uri:Uri,format:String){action{c.backups.readable(uri,format);_backupMessage.value="记录已导出"}}
    fun discardStoredDraft(id:String,kind:String){action{when(kind){"record"->repo.discardDraft(id);"plan"->growth.discardPlanDraft(id);"journal"->journals.discard(id)}}}
    fun renameTemplate(id:String,name:String,journal:Boolean){action{if(journal)journals.renameTemplate(id,name)else growth.renameTemplate(id,name)}}
    fun updatePlanTemplate(id:String,kind:String,title:String,days:Long,tasks:List<PlanTask>){action{growth.updateTemplateContent(id,kind,title,days,tasks)}}
    fun saveFont(value:Int){
        _ui.update{it.copy(fontPreview=value)}
        viewModelScope.launch {
            try { c.preferences.font(value);c.preferences.flow.first{it.fontPercent==value} }
            catch(e:CancellationException){throw e}
            catch(e:Exception){report(e.message?:"字号保存失败")}
            finally {_ui.update{if(it.fontPreview==value) it.copy(fontPreview=null) else it}}
        }
    }
    fun theme(id:String){viewModelScope.launch{c.preferences.theme(id)}}
    fun home(id:String){viewModelScope.launch{c.preferences.home(id)}}
    fun setAppLock(enabled:Boolean){viewModelScope.launch{c.preferences.setAppLock(enabled)}}
}
