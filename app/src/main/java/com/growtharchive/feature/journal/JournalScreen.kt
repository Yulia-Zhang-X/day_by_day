package com.growtharchive.feature.journal

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.growtharchive.data.*
import com.growtharchive.domain.*
import com.growtharchive.design.LocalTheme
import com.growtharchive.design.ArchivePageMargin
import com.growtharchive.feature.records.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.time.LocalDate
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

val journalKinds = listOf("日记", "周记", "复盘", "月记")

private data class HistoryEntry(
    val id: String, val kind: String, val date: String, val updatedAt: Long,
    val title: String, val body: String, val photos: List<Asset>
)
private suspend fun recognize(context:android.content.Context,file:java.io.File):String=suspendCancellableCoroutine{continuation->
    val engine=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    try{engine.process(InputImage.fromFilePath(context,Uri.fromFile(file))).addOnSuccessListener{if(continuation.isActive)continuation.resume(it.text)}.addOnFailureListener{if(continuation.isActive)continuation.resumeWithException(it)}.addOnCompleteListener{engine.close()}}catch(e:Exception){engine.close();if(continuation.isActive)continuation.resumeWithException(e)}
}
@Composable
fun JournalScreen(s: RecordsUiState, vm: RecordsViewModel) {
    val t = LocalTheme.current
    val current by vm.journal.collectAsStateWithLifecycle()
    var dismissedDrafts by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val content = current
    if (content != null) {
        key(content.row.id) {
            val scroll = rememberScrollState()
            var viewport by remember { mutableStateOf(Rect.Zero) }
            BackHandler { if (!s.busy) vm.closeJournal() }
            Column(
                Modifier.fillMaxSize().onGloballyPositioned { viewport = it.boundsInRoot() }
                    .verticalScroll(scroll).padding(horizontal = ArchivePageMargin),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextButton(enabled = !s.busy, onClick = { vm.closeJournal() }) { Text("返回日记列表") }
                JournalEditor(s, vm, content, scroll, viewport)
            }
        }
        return
    }

    val snap = s.snapshot
    val library = snap.journals
    val saved = remember(snap) {
        val assets = snap.assets.associateBy { it.id }
        val blocks = library.blocks.groupBy { it.journalId }
        val journals = library.journals.filter { it.state == "SAVED" }.map { row ->
            val ordered = blocks[row.id].orEmpty().sortedBy { it.position }
            HistoryEntry(row.id, row.kind, row.localDate, row.updatedAt, row.title,
                ordered.filter { it.kind == "text" }.joinToString("\n") { it.text },
                ordered.filter { it.kind == "image" }.mapNotNull { assets[it.assetId] })
        }
        val notes = snap.records.filter { it.kind == QUICK_NOTE_KIND && it.deletedAt == null }.map { row ->
            HistoryEntry(row.id, row.kind, row.localDate, row.updatedAt, row.title, row.body, snap.photos(row.id))
        }
        (journals + notes).sortedWith(compareByDescending<HistoryEntry> { it.date }.thenByDescending { it.updatedAt })
    }
    val journalDrafts = remember(library) {
        library.journals.filter { it.state == "DRAFT" }.sortedByDescending { it.updatedAt }
    }
    val noteDrafts = remember(snap.drafts) { snap.drafts.filter { it.isQuickNote() } }
    val draftIds = remember(journalDrafts, noteDrafts) {
        (journalDrafts.map { it.id } + noteDrafts.map { it.id }).sorted().joinToString(",")
    }
    var showDrafts by remember { mutableStateOf(false) }
    val thisYear = LocalDate.now().year
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = ArchivePageMargin, top = 12.dp, end = ArchivePageMargin, bottom = 22.dp)
    ) {
        if (draftIds.isNotEmpty() && dismissedDrafts != draftIds) {
            item {
                DraftReminder("未完成的草稿", journalDrafts.size + noteDrafts.size,
                    open = { showDrafts = true }, dismiss = { dismissedDrafts = draftIds })
                Spacer(Modifier.height(16.dp))
            }
        }
        if (saved.isEmpty()) item { Text("暂无日记或随手记", color = t.sub) }
        itemsIndexed(saved, key = { _, entry -> "${entry.kind}:${entry.id}" }) { index, entry ->
            if (index > 0) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = t.line)
                Spacer(Modifier.height(16.dp))
            }
            Column(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !s.busy) {
                    if (entry.kind == QUICK_NOTE_KIND) vm.start(id = entry.id)
                    else vm.openJournal(entry.kind, entry.id)
                },
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(displayEntryDate(entry.date, thisYear), color = t.sub, fontSize = 12.sp)
                    Text(
                        entry.kind, Modifier.background(t.soft, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                        fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.emphasis
                    )
                }
                val title = entry.title.ifBlank { if (entry.body.isBlank() && entry.photos.isEmpty()) "未命名" else "" }
                if (title.isNotEmpty()) {
                    Text(title, color = t.ink, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (entry.body.isNotBlank() && (entry.kind != QUICK_NOTE_KIND || entry.body != entry.title)) {
                    Text(entry.body, maxLines = 2, overflow = TextOverflow.Ellipsis, color = t.sub, fontSize = 15.sp, lineHeight = 23.sp)
                }
                if (entry.photos.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    RecordPhotos(entry.photos, vm, feedPreview = true)
                }
            }
        }
    }
    if (showDrafts) AlertDialog(
        onDismissRequest = { showDrafts = false },
        title = { Text("未完成的草稿") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                journalDrafts.forEach { row ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !s.busy, modifier = Modifier.weight(1f), onClick = {
                            showDrafts = false
                            vm.recoverJournal(row.id)
                        }) { Text("${row.kind} · ${row.title.ifBlank { "未命名" }}") }
                        TextButton(enabled = !s.busy, onClick = { vm.discardStoredDraft(row.id, "journal") }) { Text("放弃") }
                    }
                }
                noteDrafts.forEach { row ->
                    val title = remember(row) {
                        val fields = org.json.JSONObject(row.payload)
                        fields.optString("title").ifBlank {
                            fields.optString("body").lineSequence().firstOrNull().orEmpty().ifBlank { "未命名" }
                        }
                    }
                    TextButton(enabled = !s.busy, onClick = { showDrafts = false; vm.recover(row.id) }) {
                        Text("随手记 · $title")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showDrafts = false }) { Text("关闭") } }
    )
}

@Composable
fun JournalTemplatesDialog(s: RecordsUiState, vm: RecordsViewModel, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("日记模板") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val rows = s.snapshot.journals.journals.filter { it.state == "TEMPLATE" }
                if (rows.isEmpty()) Text("可将正在编辑的日记存为模板")
                rows.forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        TextButton(enabled = !s.busy, modifier = Modifier.weight(1f), onClick = {
                            vm.openJournal(row.kind, template = row.id)
                            close()
                        }) { Text(row.title) }
                        TextButton(enabled = !s.busy, onClick = { vm.action { vm.journals.remove(row.id) } }) { Text("删除") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("完成") } }
    )
}
@Composable private fun JournalEditor(s:RecordsUiState,vm:RecordsViewModel,c:JournalContent,scroll:ScrollState,viewport:Rect){
    val t=LocalTheme.current;val r=c.row;val snap=s.snapshot;val analysis=remember(snap){snap.analysis(snap.categories.map{it.id}.toSet())};val range=runCatching{r.range()}.getOrNull();val ctx=LocalContext.current
    var image by remember{mutableStateOf<JournalBlock?>(null)};var template by remember{mutableStateOf(false)};var materials by remember{mutableStateOf(false)};var discard by remember{mutableStateOf(false)};var ocr by remember{mutableStateOf<String?>(null)};var raw by remember{mutableStateOf("")};var ocrBusy by remember{mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()){vm.journalPhotos(it)}
    fun change(v:JournalContent)=vm.changeJournal(v)
    fun block(b:JournalBlock)=change(c.copy(blocks=c.blocks.map{if(it.id==b.id)b else it}))
    fun add(kind:String){val b=JournalBlock(newId(),r.id,kind,c.blocks.size);change(c.copy(blocks=c.blocks+b,checks=if(kind=="check")c.checks+JournalCheck(newId(),b.id,0) else c.checks))}
    fun remove(b:JournalBlock){
        val filtered=c.blocks.filter{it.id!=b.id}
        val merged=mutableListOf<JournalBlock>()
        for(item in filtered){
            val prev=merged.lastOrNull()
            if(prev!=null&&prev.kind=="text"&&item.kind=="text"){
                val joined=listOf(prev.text,item.text).filter{it.isNotEmpty()}.joinToString("\n")
                merged[merged.lastIndex]=prev.copy(text=joined)
            }else merged+=item
        }
        if(merged.isEmpty())merged+=JournalBlock(newId(),r.id,"text",0,"")
        change(c.copy(blocks=merged,checks=c.checks.filter{it.blockId!=b.id},amounts=c.amounts.filter{it.blockId!=b.id}))
    }
    val centers = remember(r.id) { mutableMapOf<String, Float>() }
    val latest by rememberUpdatedState(c)
    val visibleArea by rememberUpdatedState(viewport)
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    var drag by remember { mutableStateOf<String?>(null) }
    var drop by remember { mutableStateOf<String?>(null) }
    var y by remember { mutableFloatStateOf(0f) }
    fun nearest() = latest.blocks.filter { it.id in centers }.minByOrNull {
        kotlin.math.abs(centers.getValue(it.id) - y)
    }?.id
    LaunchedEffect(drag) {
        if (drag == null) return@LaunchedEffect
        while (drag != null) {
            withFrameNanos { }
            val area = visibleArea
            val distance = when {
                y < area.top + edge -> (y - area.top - edge).coerceAtLeast(-edge)
                y > area.bottom - edge -> (y - area.bottom + edge).coerceAtMost(edge)
                else -> 0f
            }
            if (distance != 0f) scroll.scrollBy(distance * .28f)
            drop = nearest()
        }
    }
    Panel{
        Row(verticalAlignment=Alignment.CenterVertically){Text(if(r.state=="TEMPLATE")"模板 · ${r.kind}" else r.kind,color=t.accent,fontSize=12.sp,modifier=Modifier.weight(1f));if(r.state!="TEMPLATE")Box(Modifier.width(170.dp)){DateField("日期",r.localDate,!s.busy){change(c.copy(row=r.copy(localDate=it)))}}}
        if(r.kind=="复盘"&&r.chapterId==null){Row(Modifier.horizontalScroll(rememberScrollState())){listOf("日","周","月","自定义").forEach{mode->FilterChip(selected=r.scope==mode,onClick={change(c.copy(row=r.copy(scope=mode,rangeStart=r.rangeStart?:r.localDate,rangeEnd=r.rangeEnd?:LocalDate.parse(r.localDate).plusDays(1).toString())))},label={Text(mode)})}};if(r.scope=="自定义"){DateField("起始日",r.rangeStart?:r.localDate){change(c.copy(row=r.copy(rangeStart=it)))};DateField("结束日（含）",LocalDate.parse(r.rangeEnd?:LocalDate.parse(r.localDate).plusDays(1).toString()).minusDays(1).toString()){change(c.copy(row=r.copy(rangeEnd=LocalDate.parse(it).plusDays(1).toString())))}}}
        BasicTextField(r.title,{change(c.copy(row=r.copy(title=it)))},modifier=Modifier.fillMaxWidth().padding(vertical=8.dp),enabled=!s.busy,textStyle=MaterialTheme.typography.titleMedium.copy(color=t.ink,fontSize=20.sp),cursorBrush=SolidColor(t.accent),decorationBox={inner->Box{if(r.title.isEmpty())Text(if(r.state=="TEMPLATE")"模板名称" else "标题",color=t.muted,fontSize=20.sp);inner()}})
        c.blocks.forEach{b->key(b.id){Column(Modifier.fillMaxWidth().onGloballyPositioned{centers[b.id]=it.positionInRoot().y+it.size.height/2f}.then(if(drop==b.id&&drag!=b.id)Modifier.border(1.dp,t.accent,RoundedCornerShape(6.dp))else Modifier)){
            if(b.kind=="text")BasicTextField(b.text,{block(b.copy(text=it))},modifier=Modifier.fillMaxWidth().padding(vertical=8.dp),enabled=!s.busy,textStyle=MaterialTheme.typography.bodyLarge.copy(color=t.ink,lineHeight=26.sp),maxLines=Int.MAX_VALUE,cursorBrush=SolidColor(t.accent),decorationBox={inner->Box(Modifier.fillMaxWidth()){if(b.text.isEmpty())Text("写点什么…",color=t.muted);inner()}})
            else {HorizontalDivider(color=t.line);Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically){
                Box(
                    Modifier.size(48.dp).onGloballyPositioned {
                        if (drag == null) centers["handle-${b.id}"] = it.positionInRoot().y + it.size.height / 2f
                    }.pointerInput(b.id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { drag=b.id; drop=b.id; y=centers["handle-${b.id}"] ?: centers[b.id] ?: 0f },
                            onDragCancel = { drag=null; drop=null },
                            onDragEnd = {
                                val value = latest
                                val from = value.blocks.indexOfFirst { it.id == b.id }
                                val to = value.blocks.indexOfFirst { it.id == drop }
                                vm.changeJournal(value.copy(blocks=moveNonText(value.blocks,from,to) { it.kind == "text" }))
                                drag=null
                                drop=null
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                y += amount.y
                                drop = nearest()
                            }
                        )
                    },
                    contentAlignment=Alignment.Center
                ) { Icon(Icons.Outlined.DragIndicator,"长按拖动",tint=t.muted) }
                IconButton(onClick={remove(b)},enabled=!s.busy){Icon(Icons.Outlined.Close,"删除内容块",tint=t.muted)}}
                when(b.kind){"image"->{val a=snap.assets.find{it.id==b.assetId};if(a!=null)AsyncImage(model=vm.file(a.thumbPath),contentDescription="图片，点击查看",contentScale=ContentScale.FillWidth,modifier=Modifier.fillMaxWidth().heightIn(max=420.dp).clip(RoundedCornerShape(10.dp)).clickable{image=b;ocr=null;raw=""})else Text("图片文件不可用",color=t.muted)}
                "data"->{val frozen=b.dataMode=="SNAPSHOT";val rows=if(frozen)c.amounts.filter{it.blockId==b.id}else range?.let{rg->analysis.overview(rg).amounts.map{a->JournalSnapshotLine(b.id,a.id,snap.tree.path(a.id),a.seconds)}}.orEmpty();val shownRows=nonZeroOrAll(rows){it.seconds};val total=rows.sumOf{it.seconds};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(when(r.kind){"周记"->"本周投入";"月记"->"本月投入";else->if(r.scope=="日")"当日投入" else "周期投入"},fontWeight=FontWeight.Bold);Text("${hoursText(total)} h",fontWeight=FontWeight.Bold)};Text(if(frozen)"${b.snapshotStart} — ${b.snapshotEnd?.let{LocalDate.parse(it).minusDays(1)}}" else range?.let{"${it.start} — ${it.endExclusive.minusDays(1)}"}?:"请选择有效日期",fontSize=11.sp,color=t.sub);shownRows.chunked(3).forEach{chunk->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){chunk.forEach{a->Column(Modifier.weight(1f).border(1.dp,t.line,RoundedCornerShape(9.dp)).padding(8.dp)){Text(a.label,color=t.sub,fontSize=11.sp);Text("${hoursText(a.seconds)} h",fontWeight=FontWeight.Bold)}};repeat(3-chunk.size){Spacer(Modifier.weight(1f))}}};Row{TextButton(enabled=range!=null,onClick={if(frozen){change(c.copy(blocks=c.blocks.map{if(it.id==b.id)it.copy(dataMode="LIVE",capturedAt=null,snapshotStart=null,snapshotEnd=null)else it},amounts=c.amounts.filter{it.blockId!=b.id}))}else range?.let{rg->change(c.copy(blocks=c.blocks.map{if(it.id==b.id)it.copy(dataMode="SNAPSHOT",snapshotStart=rg.start.toString(),snapshotEnd=rg.endExclusive.toString(),capturedAt=now())else it},amounts=c.amounts.filter{it.blockId!=b.id}+rows))}}){Text(if(frozen)"固定快照 · 切换实时" else "实时引用 · 保存快照")}}}
                "check"->{val items=c.checks.filter{it.blockId==b.id}.sortedBy{it.position};items.forEach{item->key(item.id){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Checkbox(item.done,{done->change(c.copy(checks=c.checks.map{if(it.id==item.id)it.copy(done=done)else it}))});BasicTextField(item.text,{v->change(c.copy(checks=c.checks.map{if(it.id==item.id)it.copy(text=v)else it}))},modifier=Modifier.weight(1f).padding(vertical=8.dp),singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next),keyboardActions=KeyboardActions(onNext={change(c.copy(checks=c.checks+JournalCheck(newId(),b.id,(items.maxOfOrNull{it.position}?:-1)+1)))}),textStyle=MaterialTheme.typography.bodyLarge.copy(color=if(item.done)t.muted else t.ink,textDecoration=if(item.done)TextDecoration.LineThrough else TextDecoration.None),cursorBrush=SolidColor(t.accent),decorationBox={inner->Box{if(item.text.isEmpty())Text("待办事项",color=t.muted);inner()}});IconButton(onClick={change(c.copy(checks=c.checks.filter{it.id!=item.id}))}){Icon(Icons.Outlined.Close,"删除事项",tint=t.muted)}}}};TextButton(onClick={change(c.copy(checks=c.checks+JournalCheck(newId(),b.id,(items.maxOfOrNull{it.position}?:-1)+1)))}){Text("＋ 添加事项")}}
                };Spacer(Modifier.height(8.dp))}
        }}}
        HorizontalDivider(color=t.line);Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){listOf(Triple("text","文字",Icons.Outlined.Edit),Triple("image","图片",Icons.Outlined.Image),Triple("data","数据",Icons.Outlined.BarChart),Triple("check","清单",Icons.Outlined.Checklist)).forEach{(type,label,icon)->Column(Modifier.weight(1f).clickable(enabled=!s.busy){if(type=="image")picker.launch("image/*")else add(type)}.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally){Icon(icon,label);Text(label,fontSize=11.sp)}}}
    }
    if(r.state=="TEMPLATE"){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={vm.closeJournal()},enabled=!s.busy,modifier=Modifier.weight(1f)){Text("取消")};Button(onClick={vm.closeJournal(save=true)},enabled=!s.busy&&r.title.isNotBlank(),modifier=Modifier.weight(1f)){Text("保存模板")}}}else{
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){TextButton(onClick={materials=true}){Text("引用记录")};TextButton(onClick={template=true}){Text("存为模板")};TextButton(onClick={discard=true}){Text("放弃草稿")}}
        Button(onClick={vm.closeJournal(save=true)},enabled=!s.busy&&range!=null,modifier=Modifier.fillMaxWidth()){Text("保存${r.kind}")}
    }
    if(discard)AlertDialog(onDismissRequest={discard=false},title={Text("放弃这份草稿？")},confirmButton={TextButton(onClick={discard=false;vm.closeJournal(discard=true)}){Text("放弃")}},dismissButton={TextButton(onClick={discard=false}){Text("取消")}})
    if(template){var name by remember{mutableStateOf(r.title)};AlertDialog(onDismissRequest={template=false},title={Text("模板名称")},text={OutlinedTextField(name,{name=it})},confirmButton={TextButton(enabled=name.isNotBlank(),onClick={vm.action{vm.journals.template(c,name)};template=false}){Text("保存")}},dismissButton={TextButton(onClick={template=false}){Text("取消")}})}
    if(materials)AlertDialog(onDismissRequest={materials=false},title={Text("周期内的记录")},text={Column(Modifier.verticalScroll(rememberScrollState())){snap.records.filter{it.deletedAt==null&&range?.contains(LocalDate.parse(it.localDate))==true}.forEach{record->TextButton(onClick={val b=JournalBlock(newId(),r.id,"text",c.blocks.size,"${record.localDate} · ${record.title}\n${record.body}");val photos=snap.photos(record.id).map{JournalBlock(newId(),r.id,"image",0,assetId=it.id)};change(c.copy(blocks=c.blocks+b+photos));materials=false}){Text(record.localDate+" · "+record.title)}}}},confirmButton={TextButton(onClick={materials=false}){Text("关闭")}})
    image?.let{b->val a=snap.assets.find{it.id==b.assetId};if(a!=null)AlertDialog(onDismissRequest={if(!ocrBusy)image=null},title={Text("原图")},text={Column(Modifier.verticalScroll(rememberScrollState())){AsyncImage(vm.file(a.relativePath),"原图",modifier=Modifier.fillMaxWidth().heightIn(max=320.dp),contentScale=ContentScale.Fit);if(ocrBusy)LinearProgressIndicator(Modifier.fillMaxWidth());if(ocr!=null)OutlinedTextField(ocr.orEmpty(),{ocr=it},label={Text("识别结果")},modifier=Modifier.fillMaxWidth());TextButton(enabled=!ocrBusy&&!s.busy,onClick={ocrBusy=true;vm.action{try{raw=recognize(ctx,vm.file(a.relativePath));ocr=raw}catch(e:Exception){throw IllegalStateException("本地文字识别暂不可用：${e.message?:"请检查识别模型或图片"}")}finally{ocrBusy=false}}}){Text("提取文字")}}},confirmButton={TextButton(enabled=!ocr.isNullOrBlank()&&!ocrBusy&&!s.busy,onClick={vm.confirmJournalOcr(b.id,raw,ocr.orEmpty());image=null}){Text("插入文字")}},dismissButton={TextButton(enabled=!ocrBusy,onClick={image=null}){Text("关闭")}})}
}
