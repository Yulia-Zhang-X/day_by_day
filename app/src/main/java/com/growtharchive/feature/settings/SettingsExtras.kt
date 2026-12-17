package com.growtharchive.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.growtharchive.data.*
import com.growtharchive.domain.*
import com.growtharchive.design.LocalTheme
import com.growtharchive.feature.records.*
import org.json.JSONObject
import java.time.LocalDate

@Composable fun SettingsExtras(page:String,s:RecordsUiState,vm:RecordsViewModel,navigate:(String)->Unit,close:()->Unit){
    val t=LocalTheme.current;val snap=s.snapshot;var rename by remember{mutableStateOf<Triple<String,String,Boolean>?>(null)};var name by remember{mutableStateOf("")};var pendingDelete by remember{mutableStateOf<Pair<String,()->Unit>?>(null)};var format by remember{mutableStateOf("JSON")};var editingPlanTemplate by remember{mutableStateOf<PlanTemplate?>(null)}
    val backup=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){it?.let(vm::exportBackup)}
    val rollback=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){it?.let(vm::exportRollback)}
    val import=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(vm::inspectBackup)}
    val json=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){it?.let{u->vm.exportReadable(u,"JSON")}}
    val csv=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")){it?.let{u->vm.exportReadable(u,"CSV")}}
    val md=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")){it?.let{u->vm.exportReadable(u,"Markdown")}}
    val preview by vm.restorePreview.collectAsStateWithLifecycle();val message by vm.backupMessage.collectAsStateWithLifecycle()
    when(page){
      "backup"->AlertDialog(onDismissRequest={if(!s.busy)close()},title={Text("备份与恢复")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){Text("完整备份",fontWeight=FontWeight.Bold);Text("记录、计划、日记、草稿、设置及原始照片",color=t.sub);Button(enabled=!s.busy,onClick={backup.launch("成长档案-${LocalDate.now()}.zip")},modifier=Modifier.fillMaxWidth()){Text("导出 ZIP 备份")};OutlinedButton(enabled=!s.busy,onClick={import.launch(arrayOf("application/zip","application/octet-stream"))},modifier=Modifier.fillMaxWidth()){Text("选择备份恢复")};TextButton(enabled=!s.busy,onClick={rollback.launch("成长档案-恢复前备份.zip")}){Text("导出最近一次恢复前备份")};HorizontalDivider();Text("导出可读记录",fontWeight=FontWeight.Bold);Segment(listOf("JSON","CSV","Markdown"),format){format=it};OutlinedButton(enabled=!s.busy,onClick={when(format){"CSV"->csv.launch("成长记录.csv");"Markdown"->md.launch("成长记录.md");else->json.launch("成长记录.json")}},modifier=Modifier.fillMaxWidth()){Text("导出 $format")};if(s.busy)LinearProgressIndicator(Modifier.fillMaxWidth())}},confirmButton={TextButton(enabled=!s.busy,onClick=close){Text("关闭")}})
      "export"->AlertDialog(onDismissRequest={if(!s.busy)close()},title={Text("导出记录")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){Text("选择导出格式（不含应用密钥）",color=t.sub);Segment(listOf("JSON","CSV","Markdown"),format){format=it};Button(enabled=!s.busy,onClick={when(format){"CSV"->csv.launch("成长记录.csv");"Markdown"->md.launch("成长记录.md");else->json.launch("成长记录.json")}},modifier=Modifier.fillMaxWidth()){Text("导出 $format 文件")};if(s.busy)LinearProgressIndicator(Modifier.fillMaxWidth())}},confirmButton={TextButton(enabled=!s.busy,onClick=close){Text("关闭")}})
      "projects"->AlertDialog(onDismissRequest=close,title={Text("项目归档与排序")},text={Column(Modifier.verticalScroll(rememberScrollState())){snap.growth.projects.forEachIndexed{i,p->key(p.id){Text(p.name+(if(p.archivedAt!=null)" · 已归档" else ""),fontWeight=FontWeight.Bold);Row(verticalAlignment=Alignment.CenterVertically){DragReorderHandle(i,snap.growth.projects.size,!s.busy){from,to->vm.action{vm.growth.reorderProject(snap.growth.projects[from].id,to-from)}};TextButton(enabled=i>0&&!s.busy,onClick={vm.action{vm.growth.reorderProject(p.id,-1)}}){Text("↑")};TextButton(enabled=i<snap.growth.projects.lastIndex&&!s.busy,onClick={vm.action{vm.growth.reorderProject(p.id,1)}}){Text("↓")};TextButton(enabled=!s.busy,onClick={vm.action{vm.growth.archiveProject(p.id,p.archivedAt==null)}}){Text(if(p.archivedAt==null)"归档" else "恢复")}};HorizontalDivider()}}}},confirmButton={TextButton(onClick=close){Text("完成")}})
      "templates"->AlertDialog(onDismissRequest=close,title={Text("模板管理")},text={Column(Modifier.verticalScroll(rememberScrollState())){Text("计划模板",fontWeight=FontWeight.Bold);if(snap.growth.templates.isEmpty())Text("暂无计划模板",color=t.sub);snap.growth.templates.forEach{p->Text(p.title+" · "+p.kind,fontWeight=FontWeight.Medium);Row{TextButton(onClick={editingPlanTemplate=p}){Text("编辑")};TextButton(onClick={rename=Triple(p.id,p.title,false);name=p.title}){Text("重命名")};TextButton(onClick={pendingDelete=p.title to {vm.action{vm.growth.deleteTemplate(p.id)}}}){Text("删除")}}};HorizontalDivider();Text("日记模板",fontWeight=FontWeight.Bold);val jTemplates=snap.journals.journals.filter{it.state=="TEMPLATE"};if(jTemplates.isEmpty())Text("暂无日记模板",color=t.sub);jTemplates.forEach{j->Text(j.title,fontWeight=FontWeight.Medium);Row{TextButton(onClick={close();navigate("journal");vm.openJournalTemplate(j.id)}){Text("编辑内容")};TextButton(onClick={rename=Triple(j.id,j.title,true);name=j.title}){Text("重命名")};TextButton(onClick={pendingDelete=j.title to {vm.action{vm.journals.remove(j.id)}}}){Text("删除")}}}}},confirmButton={TextButton(onClick=close){Text("完成")}})
      "drafts"->AlertDialog(onDismissRequest=close,title={Text("恢复草稿")},text={Column(Modifier.verticalScroll(rememberScrollState())){snap.drafts.filter{it.entityType in listOf("record","plan")}.forEach{d->val title=runCatching{org.json.JSONObject(d.payload).optString("title")}.getOrDefault("");Text(title.ifBlank{if(d.entityType=="plan")"未命名计划" else "未命名记录"},fontWeight=FontWeight.Bold);Row{TextButton(onClick={close();if(d.entityType=="plan"){navigate("plan");vm.recoverPlan(PlanDraft.decode(d))}else{navigate(if(d.isQuickNote())"journal" else "records");vm.recover(d.id)}}){Text("继续编辑")};TextButton(onClick={pendingDelete=title.ifBlank{"草稿"} to {vm.discardStoredDraft(d.id,d.entityType)}}){Text("放弃")}};HorizontalDivider()};snap.journals.journals.filter{it.state=="DRAFT"}.forEach{j->Text(j.title.ifBlank{"未命名${j.kind}"});Row{TextButton(onClick={close();navigate("journal");vm.recoverJournal(j.id)}){Text("继续编辑")};TextButton(onClick={pendingDelete=j.title.ifBlank{"草稿"} to {vm.discardStoredDraft(j.id,"journal")}}){Text("放弃")}}}}},confirmButton={TextButton(onClick=close){Text("完成")}})
    }
    editingPlanTemplate?.let{tpl->
        val parsed=remember(tpl.id){runCatching{JSONObject(tpl.content)}.getOrElse{JSONObject()}}
        var tplTitle by remember(tpl.id){mutableStateOf(tpl.title)}
        var tplKind by remember(tpl.id){mutableStateOf(tpl.kind)}
        var tplDays by remember(tpl.id){mutableStateOf(parsed.optString("days","7").ifBlank{"7"})}
        val tplTasks=remember(tpl.id){mutableStateListOf<PlanTask>().apply{repeat(parsed.optString("count","0").toIntOrNull()?:0){i->val o=runCatching{JSONObject(parsed.optString("task$i"))}.getOrElse{JSONObject()};add(PlanTask(newId(),"",o.optString("title"),o.optString("priority","REQUIRED"),"TODO",o.optString("due").takeIf{it.isNotBlank()},null,i,o.optString("project").takeIf{it.isNotBlank()},o.optString("metric").takeIf{it.isNotBlank()}))}}}
        val valid=tplTitle.isNotBlank()&&tplDays.toLongOrNull()?.let{it in 1..36500}==true&&tplTasks.all{it.title.isNotBlank()}
        AlertDialog(onDismissRequest={editingPlanTemplate=null},title={Text("编辑计划模板")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(tplTitle,{tplTitle=it},label={Text("模板名称")},modifier=Modifier.fillMaxWidth())
            ChoiceField("周期",tplKind,cycleKinds.dropLast(1)){tplKind=it}
            OutlinedTextField(tplDays,{tplDays=it},label={Text("周期天数")},modifier=Modifier.fillMaxWidth())
            Text("模板任务",fontWeight=FontWeight.Bold)
            tplTasks.forEachIndexed{idx,task->Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){OutlinedTextField(task.title,{v->tplTasks[idx]=task.copy(title=v)},label={Text("任务 ${idx+1}")},modifier=Modifier.weight(1f));TextButton(onClick={tplTasks[idx]=task.copy(priority=if(task.priority=="REQUIRED")"OPTIONAL" else "REQUIRED")}){Text(if(task.priority=="REQUIRED")"必做" else "选做")};TextButton(onClick={tplTasks.removeAt(idx)}){Text("×")}}}
            TextButton(onClick={tplTasks.add(PlanTask(newId(),"","","REQUIRED","TODO",null,null,tplTasks.size,null,null))}){Text("＋ 添加任务")}
        }},confirmButton={TextButton(enabled=valid&&!s.busy,onClick={vm.updatePlanTemplate(tpl.id,tplKind,tplTitle,tplDays.toLong(),tplTasks.toList());editingPlanTemplate=null}){Text("保存")}},dismissButton={TextButton(onClick={editingPlanTemplate=null}){Text("取消")}})
    }
    rename?.let{r->AlertDialog(onDismissRequest={rename=null},title={Text("重命名模板")},text={OutlinedTextField(name,{name=it})},confirmButton={TextButton(enabled=name.isNotBlank()&&!s.busy,onClick={vm.renameTemplate(r.first,name,r.third);rename=null}){Text("保存")}},dismissButton={TextButton(onClick={rename=null}){Text("取消")}})}
    pendingDelete?.let{p->AlertDialog(onDismissRequest={pendingDelete=null},title={Text("删除 ${p.first}？")},confirmButton={TextButton(onClick={p.second();pendingDelete=null}){Text("确认删除")}},dismissButton={TextButton(onClick={pendingDelete=null}){Text("取消")}})}
    preview?.let{p->AlertDialog(onDismissRequest={if(!s.busy)vm.cancelRestore()},title={Text("恢复预览")},text={Column(verticalArrangement=Arrangement.spacedBy(7.dp)){Text("${p.counts["record"]?:0} 条记录 · ${p.counts["asset"]?:0} 张媒体");Text("${p.counts["journal"]?:0} 个日记/草稿/模板 · ${p.counts["cycle_plan"]?:0} 份计划");Text("${p.firstDate?:"—"} 至 ${p.lastDate?:"—"}");Text("媒体 ${p.mediaBytes/1024/1024} MB");Text("恢复将替换当前档案。",color=MaterialTheme.colorScheme.error);if(s.busy)LinearProgressIndicator(Modifier.fillMaxWidth())}},confirmButton={TextButton(enabled=!s.busy,onClick=vm::confirmRestore){Text("确认替换")}},dismissButton={TextButton(enabled=!s.busy,onClick=vm::cancelRestore){Text("取消")}})}
    message?.let{AlertDialog(onDismissRequest=vm::clearBackupMessage,title={Text(it)},confirmButton={TextButton(onClick=vm::clearBackupMessage){Text("完成")}})}
}
