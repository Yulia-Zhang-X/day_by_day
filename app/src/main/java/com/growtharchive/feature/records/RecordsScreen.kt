package com.growtharchive.feature.records

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.growtharchive.data.*
import com.growtharchive.design.*
import com.growtharchive.domain.*
import java.io.File
import java.time.*

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalTheme.current
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = t.paper) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
fun Chip(text: String, active: Boolean = false, onClick: () -> Unit) {
    val t = LocalTheme.current
    Surface(
        onClick = onClick,
        color = if (active) t.ink else t.paper,
        shape = RoundedCornerShape(50),
        border = if (active) null else BorderStroke(1.dp, t.line)
    ) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) t.paper else t.ink)
    }
}

@Composable
fun Segment(items: List<String>, selected: String, compact: Boolean = false, enabled: Boolean = true, change: (String) -> Unit) {
    val theme = LocalTheme.current
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.fillMaxWidth().background(theme.soft, shape)
            .padding(if (compact) 2.dp else 3.dp).selectableGroup()
    ) {
        items.forEach { label ->
            val active = label == selected
            Box(
                Modifier.weight(1f).clip(shape).background(if (active) theme.paper else theme.soft)
                    .selectable(active, enabled = enabled, role = Role.Tab) { change(label) }
                    .heightIn(min = if (compact) 32.dp else 0.dp)
                    .padding(horizontal = 2.dp, vertical = if (compact) 3.dp else 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun RecordTool(label: String, icon: ImageVector, active: Boolean, modifier: Modifier, click: () -> Unit) {
    val theme = LocalTheme.current
    Row(
        modifier.clip(RoundedCornerShape(9.dp)).background(if (active) theme.soft else Color.Transparent)
            .clickable(role = Role.Button, onClick = click).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = if (active) theme.emphasis else theme.sub)
        Text(label, fontSize = 12.sp, lineHeight = 16.sp, color = if (active) theme.emphasis else theme.sub)
    }
}

@Composable
private fun RecordCategory(label: String, active: Boolean, click: () -> Unit) {
    val theme = LocalTheme.current
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .selectable(active, role = Role.Checkbox, onClick = click),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            Modifier.background(if (active) theme.soft else Color.Transparent, CircleShape)
                .padding(horizontal = 11.dp, vertical = 5.dp),
            fontSize = 12.sp,
            color = if (active) theme.emphasis else theme.sub,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
internal fun RecordViewTab(label: String, active: Boolean, onClick: () -> Unit) {
    val theme = LocalTheme.current
    Column(
        Modifier.widthIn(min = 48.dp, max = 204.dp).width(IntrinsicSize.Max).heightIn(min = 48.dp)
            .selectable(selected = active, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.Start
    ) {
        Box(Modifier.heightIn(min = 46.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Text(
                label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (active) theme.ink else theme.sub,
                fontSize = 14.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
            )
        }
        Spacer(Modifier.width(24.dp).height(2.dp)
            .background(if (active) theme.accent else Color.Transparent, CircleShape))
    }
}

fun displayEntryDate(value: String, currentYear: Int = LocalDate.now().year): String {
    val date = LocalDate.parse(value)
    val year = if (date.year == currentYear) "" else "${date.year} 年 "
    return "$year${date.monthValue} 月 ${date.dayOfMonth} 日"
}

@Composable
private fun RecordOverview(snap: Snapshot, rows: List<Record>) {
    val theme = LocalTheme.current
    val statistics = listOf(
        "${hoursText(snap.total(DateRange.day(LocalDate.now())))} 小时" to "今日投入",
        "${rows.size} 条" to "当前记录",
        "${rows.count { it.kind == "里程碑" }}" to "里程碑"
    )
    Surface(color = theme.paper, shape = RoundedCornerShape(14.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            statistics.forEachIndexed { index, (value, label) ->
                if (index > 0) VerticalDivider(Modifier.height(27.dp), color = theme.line)
                Column(
                    Modifier.weight(1f).padding(start = if (index == 0) 0.dp else 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(value, fontSize = 19.sp, lineHeight = 24.sp, fontFamily = FontFamily.Serif, color = theme.ink)
                    Text(label, fontSize = 11.sp, color = theme.sub)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecordCard(
    r: Record, s: RecordsUiState, vm: RecordsViewModel, compact: Boolean = false,
    allowBatch: Boolean = true, showDivider: Boolean = true
) {
    val t = LocalTheme.current
    val snap = s.snapshot
    val chosen = allowBatch && r.id in s.selected
    val managing = allowBatch && s.managing
    val favorite = snap.isFavorite(r.id)
    val photos = snap.photos(r.id)
    Surface(
        shape = RoundedCornerShape(if (compact) 15.dp else 8.dp),
        color = when {
            compact -> t.paper
            chosen -> t.soft
            else -> t.bg
        },
        border = if (compact) BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) t.accent else t.line) else null,
        modifier = Modifier.fillMaxWidth().combinedClickable(
            enabled = !s.busy,
            onClick = { if (managing) vm.select(r.id) else vm.start(id = r.id) },
            onLongClick = if (allowBatch) ({ vm.select(r.id) }) else null
        )
    ) {
        Column {
            if (compact) RecordPhotos(photos, vm, compact = true, clickable = !managing)
            Column(if (compact) Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp) else Modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.title, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                        fontSize = if (compact) 14.sp else 18.sp, lineHeight = if (compact) 20.sp else 24.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (managing) {
                        Checkbox(chosen, { vm.select(r.id) }, enabled = !s.busy)
                    } else {
                        IconButton(onClick = { vm.toggleFavorite(r.id) }, enabled = !s.busy) {
                            Icon(
                                if (favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                if (favorite) "取消收藏" else "收藏记录",
                                modifier = Modifier.size(21.dp), tint = if (favorite) t.accent else t.sub
                            )
                        }
                    }
                }
                if (!compact && r.body.isNotBlank()) {
                    Text(r.body, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 21.sp, color = t.sub)
                }
                if (!compact && photos.isNotEmpty()) {
                    if (r.body.isNotBlank()) Spacer(Modifier.height(8.dp))
                    RecordPhotos(photos, vm, clickable = !managing, feedPreview = true)
                    Spacer(Modifier.height(8.dp))
                } else if (!compact && r.body.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                }
                if (r.kind == QUICK_NOTE_KIND) {
                    Text("${displayEntryDate(r.localDate)} · ${r.kind}", fontSize = 11.sp, color = t.sub)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(snap.tree.path(r.categoryId), color = t.emphasis, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        Text("${hoursText(snap.duration(r.id))} 小时", color = t.muted, fontSize = 11.sp)
                    }
                    if (compact || !allowBatch) Text(displayEntryDate(r.localDate), fontSize = 11.sp, color = t.sub)
                }
            }
        }
    }
    if (!compact) {
        Spacer(Modifier.height(if (showDivider) 12.dp else 6.dp))
        if (showDivider) HorizontalDivider(color = t.line)
    }
}

@Composable
fun DraftReminder(title: String, count: Int, open: () -> Unit, dismiss: () -> Unit) {
    val t = LocalTheme.current
    Surface(color = t.soft.copy(alpha = 0.55f), shape = RoundedCornerShape(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(title, color = t.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text("$count 份草稿", color = t.sub, fontSize = 11.sp)
            }
            TextButton(onClick = open) { Text("继续编辑") }
            IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, "关闭草稿提醒", Modifier.size(18.dp), tint = t.sub) }
        }
    }
}

@Composable fun RecordsScreen(s:RecordsUiState,vm:RecordsViewModel,openFavorites:()->Unit){val t=LocalTheme.current;val snap=s.snapshot;val rows=remember(snap,s.filter){snap.visible(s.filter).filterNot{it.kind==QUICK_NOTE_KIND}};var dialog by remember{mutableStateOf("")};var folderIds by remember{mutableStateOf(setOf<String>())};var pendingDelete by remember{mutableStateOf(setOf<String>())}
    val drafts = remember(snap.drafts) { snap.drafts.filter { it.entityType == "record" && !it.isQuickNote() } }
    val draftIds = remember(drafts) { drafts.map { it.id }.sorted().joinToString(",") }
    var dismissedDrafts by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        if (s.managing) {
            Surface(color = t.paper, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = ArchivePageMargin).padding(bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("已选择 ${s.selected.size} 条", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(enabled = !s.busy, onClick = { vm.managing(false) }) { Text("完成") }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            "移动分类" to { dialog = "move" },
                            "收藏" to { folderIds = s.selected; dialog = "collect" },
                            "合并" to { dialog = "merge" },
                            "删除" to { pendingDelete = s.selected; dialog = "delete" }
                        ).forEach { (label, open) ->
                            TextButton(
                                enabled = !s.busy && s.selected.size >= (if (label == "合并") 2 else 1),
                                onClick = open, contentPadding = PaddingValues(horizontal = 8.dp)
                            ) { Text(label, maxLines = 1) }
                        }
                    }
                }
            }
        } else {
            FavoriteFeedback(s, vm)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(start=ArchivePageMargin,end=ArchivePageMargin,bottom=18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        item {
            Column {
                if (!s.managing) RecordOverview(snap, rows)
                val openFilter = { dialog = "filter" }
                val startBatch = { vm.managing(true) }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val inlineTools = maxWidth >= 320.dp && LocalDensity.current.fontScale <= 1.3f
                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf("时间轴", "相册", "日历").forEach { mode ->
                                    RecordViewTab(mode, s.mode == mode) { vm.mode(mode) }
                                }
                            }
                            if (inlineTools && !s.managing) {
                                IconButton(onClick = openFilter) {
                                    val active = s.filter != Filter()
                                    Box(
                                        Modifier.size(32.dp).background(if (active) t.soft else Color.Transparent, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Outlined.FilterList, "筛选", Modifier.size(20.dp),
                                            tint = if (active) t.emphasis else t.sub)
                                    }
                                }
                                IconButton(onClick = openFavorites) {
                                    Icon(Icons.Outlined.FavoriteBorder, "收藏", Modifier.size(20.dp), tint = t.sub)
                                }
                                IconButton(onClick = startBatch) {
                                    Icon(Icons.Outlined.Checklist, "管理", Modifier.size(20.dp), tint = t.sub)
                                }
                            }
                        }
                        HorizontalDivider(color = t.line)
                        if (!inlineTools && !s.managing) Row(
                            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RecordTool("筛选", Icons.Outlined.FilterList, s.filter != Filter(), Modifier.weight(1f), openFilter)
                            RecordTool("收藏", Icons.Outlined.FavoriteBorder, false, Modifier.weight(1f), openFavorites)
                            RecordTool("管理", Icons.Outlined.Checklist, false, Modifier.weight(1f), startBatch)
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    RecordCategory("全部", s.filter.cats.isEmpty()) { vm.filter(s.filter.copy(cats = emptySet())) }
                    snap.categories.filter { it.parentId == null && it.archivedAt == null }.forEach { category ->
                        val id = category.id
                        RecordCategory(category.name, id in s.filter.cats) {
                            vm.filter(s.filter.copy(cats = if (id in s.filter.cats) s.filter.cats - id else s.filter.cats + id))
                        }
                    }
                }
                if (s.filter != Filter()) {
                    val summary = listOfNotNull(
                        s.filter.query.takeIf { it.isNotBlank() }, s.filter.kind,
                        s.filter.range?.let { "${it.start} – ${it.endExclusive.minusDays(1)}" },
                        s.filter.folderId?.let { id -> snap.folders.firstOrNull { it.id == id }?.name },
                        s.filter.tagIds.takeIf { it.isNotEmpty() }?.let { "${it.size} 个标签" }
                    ).joinToString(" · ").ifBlank { "已筛选分类" }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(summary, color = t.sub, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.filter(Filter()) }) { Text("清除") }
                    }
                }
                if (draftIds.isNotEmpty() && dismissedDrafts != draftIds) {
                    DraftReminder("未完成的记录", drafts.size, open = { dialog = "drafts" }, dismiss = { dismissedDrafts = draftIds })
                }
            }
        }
        if(s.mode=="日历")item{CalendarPanel(s,vm,rows)}
        val show=if(s.mode=="日历")rows.filter{r->r.localDate==s.day.toString()||snap.efforts.any{e->e.recordId==r.id&&e.deletedAt==null&&e.localDate==s.day.toString()}} else if(s.mode=="相册")rows.filter{snap.photos(it.id).isNotEmpty()}else rows
        if(show.isEmpty())item{Panel{Box(Modifier.fillMaxWidth().height(125.dp),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Outlined.FolderOpen,null,tint=t.muted);Text(if(s.loading)"正在读取记录" else "暂无记录",color=t.sub);if(!s.loading)TextButton(onClick={vm.start(date=if(s.mode=="日历")s.day else LocalDate.now())}){Text("添加记录")}}}}}
        else if(s.mode=="相册")items(show.chunked(2)){pair->Row(horizontalArrangement=Arrangement.spacedBy(9.dp)){pair.forEach{r->Box(Modifier.weight(1f)){RecordCard(r,s,vm,true)}};if(pair.size==1)Spacer(Modifier.weight(1f))}}
        else show.groupBy{it.localDate}.forEach{(date,group)->
            item(key="date$date"){
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(displayEntryDate(date), color = t.sub, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    HorizontalDivider(Modifier.weight(1f), color = t.line)
                }
            }
            itemsIndexed(group,key={_,r->r.id}){ index,r ->
                RecordCard(r,s,vm,showDivider = index < group.lastIndex)
            }
        }
        }
    }
    when(dialog){
        "filter"->FilterDialog(s,vm){dialog=""}
        "collect"->FavoriteFolderPicker(s, vm, "收藏到", close = { dialog = "" }) { vm.collect(folderIds, it.id) }
        "drafts"->AlertDialog(onDismissRequest={dialog=""},title={Text("继续编辑")},text={Column(Modifier.verticalScroll(rememberScrollState())){drafts.forEach{d->val title=runCatching{org.json.JSONObject(d.payload).optString("title")}.getOrDefault("").ifBlank{"未命名记录"};TextButton(onClick={dialog="";vm.recover(d.id)}){Text(title)}}}},confirmButton={TextButton(onClick={dialog=""}){Text("关闭")}})
        "move"->AlertDialog(onDismissRequest={dialog=""},title={Text("移动分类")},text={Column(Modifier.verticalScroll(rememberScrollState())){snap.categories.filter{it.archivedAt==null}.forEach{c->TextButton(onClick={vm.move(s.selected,c.id);dialog=""}){Text(snap.tree.path(c.id))}}}},confirmButton={TextButton(onClick={dialog=""}){Text("取消")}})
        "merge"->AlertDialog(onDismissRequest={dialog=""},title={Text("合并 ${s.selected.size} 条记录")},text={Column{Text("选择保留的主记录。原投入日期、分类和时长保持不变。",color=t.sub);snap.records.filter{it.id in s.selected}.forEach{r->TextButton(onClick={vm.merge(s.selected,r.id);dialog=""}){Text(r.title)}}}},confirmButton={TextButton(onClick={dialog=""}){Text("取消")}})
        "delete"->AlertDialog(onDismissRequest={dialog=""},title={Text("移至回收站")},text={Text("删除 ${pendingDelete.size} 条记录？可以在设置中恢复。")},confirmButton={TextButton(onClick={vm.delete(pendingDelete);dialog=""}){Text("删除")}},dismissButton={TextButton(onClick={dialog=""}){Text("取消")}})
    }
}
@Composable fun CalendarPanel(s:RecordsUiState,vm:RecordsViewModel,rows:List<Record>){val t=LocalTheme.current;val days=calendarCells(s.month);val rowIds=rows.map{it.id}.toSet();val recorded=(rows.map{it.localDate}+s.snapshot.efforts.filter{it.recordId in rowIds&&it.deletedAt==null}.map{it.localDate}).toSet();val dayCount=rows.count{r->r.localDate==s.day.toString()||s.snapshot.efforts.any{e->e.recordId==r.id&&e.deletedAt==null&&e.localDate==s.day.toString()}};Panel{Row(verticalAlignment=Alignment.CenterVertically){IconButton(onClick={vm.month(s.month.minusMonths(1))}){Icon(Icons.Outlined.ChevronLeft,"上个月")};Text("${s.month.year}年 ${s.month.monthValue}月",modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold);IconButton(onClick={vm.month(s.month.plusMonths(1))}){Icon(Icons.Outlined.ChevronRight,"下个月")}};Row{listOf("一","二","三","四","五","六","日").forEach{Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Text(it,fontSize=12.sp,color=t.muted)}}};days.chunked(7).forEach{week->Row{(week+List(7-week.size){null}).forEach{d->Box(Modifier.weight(1f).aspectRatio(1f),contentAlignment=Alignment.Center){if(d!=null)Column(Modifier.fillMaxSize().padding(2.dp).clip(RoundedCornerShape(8.dp)).background(if(d==s.day)t.soft else Color.Transparent).clickable{vm.day(d)},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){Text(d.dayOfMonth.toString(),fontSize=13.sp);if(d.toString() in recorded)Box(Modifier.size(4.dp).background(t.accent,RoundedCornerShape(4.dp)))}}}}};Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){Text("${s.day} · $dayCount 条记录",fontSize=12.sp,color=t.sub);TextButton(onClick={vm.start(date=s.day)}){Text("＋ 补录 ${s.day}")}}}}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecordEditor(s: RecordsUiState, vm: RecordsViewModel) {
    val d = s.draft ?: return
    val quickNote = d.kind == QUICK_NOTE_KIND
    val t = LocalTheme.current
    val ctx = LocalContext.current
    val snap = s.snapshot
    var discard by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var cameraPath by rememberSaveable(d.id) { mutableStateOf<String?>(null) }
    var catMenu by remember { mutableStateOf(false) }
    var datePickerOpen by remember { mutableStateOf(false) }
    var moreExpanded by rememberSaveable(d.id) {
        mutableStateOf(s.launchEntry in listOf("项目打卡", "里程碑") || d.projectIds.isNotEmpty() || d.planIds.isNotEmpty())
    }
    var nonMilestoneKind by rememberSaveable(d.id) {
        mutableStateOf(d.kind.takeIf { it != "里程碑" } ?: RECORD_DEFAULT_KIND)
    }
    val bodyFocus = remember { FocusRequester() }
    val (initH, initM) = remember(d.id) { splitHoursMinutes(d.hours) }
    var hourText by remember(d.id) { mutableStateOf(initH.toString()) }
    var minText by remember(d.id) { mutableStateOf(initM.toString()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNotEmpty()) vm.import(uris)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraPath?.let(::File)
        if (ok && f != null) vm.import(listOf(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)), f) else f?.delete()
        cameraPath = null
    }
    fun launchCamera() {
        try {
            val f = File(ctx.cacheDir, "camera/${newId()}.jpg")
            f.parentFile!!.mkdirs()
            cameraPath = f.path
            camera.launch(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f))
        } catch (_: Exception) {
            vm.report("无法启动相机")
        }
    }
    LaunchedEffect(s.launchMedia, s.busy) {
        if (!s.busy && s.launchMedia != null) {
            val mode = s.launchMedia
            vm.consumeMediaLaunch()
            if (mode == "拍照") launchCamera() else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
    LaunchedEffect(d.id) {
        if (quickNote && d.targetId == null && !s.restoredDraft) bodyFocus.requestFocus()
    }
    BackHandler { if (!s.busy) vm.leave() }

    val merged = snap.records.any { it.mergedIntoId == d.targetId && d.targetId != null } ||
        snap.efforts.any { it.recordId == d.targetId && it.sourceSessionId != null }
    val existingMilestone = d.targetId != null && snap.growth.milestones.any { it.recordId == d.targetId }
    val cats = snap.categories.filter { it.archivedAt == null || it.id == d.categoryId }
    val photos = remember(d.assetIds, snap.assets) {
        val byId = snap.assets.associateBy { it.id }
        d.assetIds.mapNotNull { byId[it] }
    }
    val presets = listOf(
        "15分钟" to (0 to 15),
        "30分钟" to (0 to 30),
        "1小时" to (1 to 0),
        "1.5小时" to (1 to 30),
        "2小时" to (2 to 0)
    )
    val currentH = hourText.toIntOrNull() ?: 0
    val currentM = minText.toIntOrNull() ?: 0

    Column(Modifier.fillMaxSize().background(t.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = vm::leave, enabled = !s.busy) {
                Text("取消", color = t.sub, fontSize = 15.sp)
            }
            Text(
                if (quickNote) QUICK_NOTE_KIND else if (d.targetId == null) "新建记录" else "编辑记录",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = vm::save,
                enabled = !s.busy,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text("保存", fontWeight = FontWeight.SemiBold)
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (s.restoredDraft) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("已恢复上次草稿", Modifier.weight(1f), fontSize = 12.sp, color = t.sub)
                    TextButton(onClick = { discard = true }, enabled = !s.busy) { Text("清除草稿", fontSize = 12.sp) }
                    IconButton(onClick = vm::dismissRestoredDraft) { Icon(Icons.Outlined.Close, "关闭草稿提醒") }
                }
            }
            // Card 1: Natural borderless title + auto-expanding body + inline photos
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = t.paper,
                border = BorderStroke(1.dp, t.line)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!quickNote || (d.title.isNotBlank() && !d.hasGeneratedNoteTitle())) BasicTextField(
                        value = d.title,
                        onValueChange = { if (!s.busy) vm.change(d.copy(title = it)) },
                        enabled = !s.busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = t.ink),
                        cursorBrush = SolidColor(t.accent),
                        decorationBox = { inner ->
                            Box {
                                if (d.title.isEmpty()) Text("标题（选填）", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = t.muted)
                                inner()
                            }
                        }
                    )
                    BasicTextField(
                        value = d.body,
                        onValueChange = {
                            if (!s.busy) vm.change(d.copy(body = it, title = if (quickNote && d.hasGeneratedNoteTitle()) "" else d.title))
                        },
                        enabled = !s.busy,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 72.dp).focusRequester(bodyFocus),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = t.ink),
                        cursorBrush = SolidColor(t.accent),
                        decorationBox = { inner ->
                            Box {
                                if (d.body.isEmpty()) Text("记录此刻的想法...", color = t.muted, fontSize = 15.sp)
                                inner()
                            }
                        }
                    )
                    if (photos.isNotEmpty()) {
                        RecordPhotos(
                            photos = photos,
                            vm = vm,
                            clickable = true,
                            onRemove = { asset -> vm.change(d.copy(assetIds = d.assetIds - asset.id)) },
                            onMove = if (quickNote) null else { from, to ->
                                val next = d.assetIds.toMutableList()
                                if (from in next.indices && to in next.indices) {
                                    java.util.Collections.swap(next, from, to)
                                    vm.change(d.copy(assetIds = next))
                                }
                            }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                        Surface(
                            onClick = { if (!s.busy) picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            shape = RoundedCornerShape(14.dp),
                            color = t.soft.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, t.line),
                            modifier = Modifier.size(92.dp)
                        ) {
                            Column(
                                Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Outlined.Image, null, tint = t.accent, modifier = Modifier.size(26.dp))
                                Spacer(Modifier.height(6.dp))
                                Text("添加图片", fontSize = 12.sp, color = t.sub)
                            }
                        }
                        if (!quickNote) Surface(
                            onClick = { if (!s.busy) launchCamera() },
                            shape = RoundedCornerShape(10.dp),
                            color = t.bg,
                            border = BorderStroke(1.dp, t.line)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Outlined.CameraAlt, null, tint = t.sub, modifier = Modifier.size(16.dp))
                                Text("拍照", fontSize = 12.sp, color = t.sub)
                            }
                        }
                    }
                }
            }

            if (!quickNote) {
            // Card 2: Category, Hours+Minutes & Presets, Date
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = t.paper,
                border = BorderStroke(1.dp, t.line)
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !merged && !s.busy) { catMenu = true }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Folder, null, tint = t.sub, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("分类", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Box {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(snap.tree.path(d.categoryId).ifBlank { "选择分类" }, color = t.sub, fontSize = 14.sp)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Outlined.ExpandMore, null, tint = t.muted, modifier = Modifier.size(18.dp))
                            }
                            DropdownMenu(expanded = catMenu, onDismissRequest = { catMenu = false }) {
                                cats.forEach { c ->
                                    DropdownMenuItem(
                                        text = { Text(snap.tree.path(c.id)) },
                                        onClick = { vm.change(d.copy(categoryId = c.id)); catMenu = false }
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = t.line.copy(alpha = 0.65f))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Schedule, null, tint = t.sub, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("投入时长", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            CompactDurationField(hourText, !merged && !s.busy) { v ->
                                val clean = v.filter(Char::isDigit).take(3)
                                hourText = clean
                                vm.change(d.copy(hours = hoursFromHm(clean.toIntOrNull() ?: 0, minText.toIntOrNull() ?: 0)))
                            }
                            Text(" 小时 ", fontSize = 13.sp, color = t.sub)
                            CompactDurationField(minText, !merged && !s.busy) { v ->
                                val clean = v.filter(Char::isDigit).take(2)
                                val clamped = (clean.toIntOrNull() ?: 0).coerceAtMost(59)
                                minText = if (clean.isEmpty()) "" else clamped.toString()
                                vm.change(d.copy(hours = hoursFromHm(hourText.toIntOrNull() ?: 0, clamped)))
                            }
                            Text(" 分钟", fontSize = 13.sp, color = t.sub)
                        }
                        if (!merged) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                presets.forEach { (label, hm) ->
                                    val active = currentH == hm.first && currentM == hm.second && (hm.first > 0 || hm.second > 0)
                                    Surface(
                                        onClick = {
                                            if (!s.busy) {
                                                hourText = hm.first.toString()
                                                minText = hm.second.toString()
                                                vm.change(d.copy(hours = hoursFromHm(hm.first, hm.second)))
                                            }
                                        },
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (active) t.soft else t.bg,
                                        border = BorderStroke(1.dp, if (active) t.accent else t.line)
                                    ) {
                                        Text(
                                            label,
                                            Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                            fontSize = 12.sp,
                                            color = if (active) t.emphasis else t.sub,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        } else {
                            Text("合并或计时记录保留原始时长与日期", color = t.sub, fontSize = 12.sp)
                        }
                    }
                    HorizontalDivider(color = t.line.copy(alpha = 0.65f))
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !merged && !s.busy) { datePickerOpen = true }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.CalendarToday, null, tint = t.sub, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("记录日期", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(d.date.replace('-', '/'), color = t.ink, fontSize = 14.sp)
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Outlined.DateRange, null, tint = t.sub, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Card 3: Collapsible 更多设置
            val moreSummary = remember(d) {
                val parts = mutableListOf<String>()
                if (d.projectIds.isNotEmpty()) parts += "${d.projectIds.size} 项目"
                if (d.planIds.isNotEmpty()) parts += "${d.planIds.size} 计划"
                if (d.tags.isNotBlank()) parts += "标签"
                if (d.folderIds.isNotEmpty()) parts += "${d.folderIds.size} 收藏"
                if (d.kind == "里程碑") parts += "里程碑"
                if (parts.isEmpty()) "项目、标签等" else parts.joinToString(" · ")
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = t.paper,
                border = BorderStroke(1.dp, t.line)
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { moreExpanded = !moreExpanded },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (moreExpanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                            null, tint = t.sub, modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("更多设置", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(moreSummary, fontSize = 12.sp, color = t.muted)
                    }
                    if (moreExpanded) {
                        HorizontalDivider(color = t.line.copy(alpha = 0.65f))
                        ChoiceField("记录类型", d.kind, recordKinds.filterNot { it == QUICK_NOTE_KIND }, enabled = !existingMilestone && !s.busy) {
                            if (it != "里程碑") nonMilestoneKind = it
                            vm.change(d.copy(kind = it))
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("设为里程碑", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                if (existingMilestone) Text("已有里程碑保留原类型", fontSize = 11.sp, color = t.sub)
                            }
                            Switch(
                                checked = d.kind == "里程碑",
                                onCheckedChange = { checked ->
                                    vm.change(d.copy(kind = if (checked) "里程碑" else nonMilestoneKind))
                                },
                                enabled = !existingMilestone && !merged && !s.busy
                            )
                        }
                        val availProjects = snap.growth.projects.filter { it.archivedAt == null || it.id in d.projectIds }
                        if (availProjects.isNotEmpty()) {
                            Text("关联成长项目", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            availProjects.forEach { p ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        p.id in d.projectIds,
                                        { checked -> vm.change(d.copy(projectIds = if (checked) d.projectIds + p.id else d.projectIds - p.id)) },
                                        enabled = !merged && !s.busy
                                    )
                                    Text(p.name, fontSize = 14.sp)
                                }
                            }
                        }
                        if (d.targetId == null || snap.records.none { it.mergedIntoId == d.targetId }) {
                            snap.growth.metrics.filter { it.active && it.kind in editableObservationKinds && it.projectId in d.projectIds }.forEach { metric ->
                                OutlinedTextField(
                                    d.metricInputs[metric.id].orEmpty(),
                                    { value -> vm.change(d.copy(metricInputs = d.metricInputs + (metric.id to value))) },
                                    label = { Text("${metric.name}（${metric.unit}）") },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !s.busy,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                            }
                        }
                        val availPlans = snap.growth.plans.filter { (it.archivedAt == null && it.kind != "36个10天") || it.id in d.planIds }
                        if (availPlans.isNotEmpty()) {
                            Text("关联计划", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                availPlans.forEach { plan ->
                                    val selected = plan.id in d.planIds
                                    Chip(plan.title, selected) {
                                        if (!s.busy) vm.change(d.copy(planIds = if (selected) d.planIds - plan.id else d.planIds + plan.id))
                                    }
                                }
                            }
                        }
                        if (snap.folders.isNotEmpty()) {
                            Text("收藏夹", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                snap.folders.forEach { folder ->
                                    val selected = folder.id in d.folderIds
                                    Chip(folder.name, selected) {
                                        if (!s.busy) vm.change(d.copy(folderIds = if (selected) d.folderIds - folder.id else d.folderIds + folder.id))
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            d.tags,
                            { vm.change(d.copy(tags = it)) },
                            label = { Text("标签（逗号分隔）") },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !s.busy
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("成长画廊", Modifier.weight(1f), fontSize = 14.sp)
                            Switch(d.gallery, { vm.change(d.copy(gallery = it)) }, enabled = !s.busy)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("年度回顾", Modifier.weight(1f), fontSize = 14.sp)
                            Switch(d.review, { vm.change(d.copy(review = it)) }, enabled = !s.busy)
                        }
                        if (d.targetId != null && !merged) {
                            OutlinedButton(onClick = vm::saveCopy, enabled = !s.busy, modifier = Modifier.fillMaxWidth()) {
                                Text("另存为新记录（不复制时长）")
                            }
                        }
                    }
                }
            }

            if (d.targetId != null) {
                TextButton(enabled = !s.busy, onClick = { delete = true }) {
                    Text("删除记录", color = MaterialTheme.colorScheme.error)
                }
            }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (datePickerOpen) {
        val start = runCatching { LocalDate.parse(d.date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
        val state = rememberDatePickerState(initialSelectedDateMillis = start)
        DatePickerDialog(
            onDismissRequest = { datePickerOpen = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        vm.change(d.copy(date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()))
                    }
                    datePickerOpen = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { datePickerOpen = false }) { Text("取消") } }
        ) { DatePicker(state) }
    }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("清除当前草稿？") },
            confirmButton = { TextButton(onClick = { discard = false; vm.discard() }) { Text("清除") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("继续编辑") } }
        )
    }
    if (delete) AlertDialog(
        onDismissRequest = { delete = false },
        title = { Text("移至回收站？") },
        confirmButton = { TextButton(onClick = { delete = false; vm.deleteEditedRecord() }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { delete = false }) { Text("取消") } }
    )
}

private fun RecordDraft.hasGeneratedNoteTitle(): Boolean =
    title == body.lineSequence().firstOrNull().orEmpty().trim().take(40) ||
        (body.isBlank() && title == "照片记录")

@Composable
private fun CompactDurationField(value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val t = LocalTheme.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = t.bg,
        border = BorderStroke(1.dp, t.line),
        modifier = Modifier.width(50.dp).height(34.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                enabled = enabled,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = t.ink,
                    textAlign = TextAlign.Center
                ),
                cursorBrush = SolidColor(t.accent),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable fun ChoiceField(label:String,value:String,choices:List<String>,enabled:Boolean=true,select:(String)->Unit){var open by remember{mutableStateOf(false)};Column{Text(label,fontSize=12.sp,color=LocalTheme.current.sub);Box{OutlinedButton(onClick={open=true},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text(value.ifBlank{"请选择"},Modifier.weight(1f));Icon(Icons.Outlined.ExpandMore,null)};DropdownMenu(expanded=open,onDismissRequest={open=false}){choices.forEach{c->DropdownMenuItem(text={Text(c)},onClick={select(c);open=false})}}}}}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun DateField(label:String,value:String,enabled:Boolean=true,onChange:(String)->Unit){var open by remember{mutableStateOf(false)};Column{Text(label,fontSize=12.sp,color=LocalTheme.current.sub);OutlinedButton(onClick={open=true},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text(value,Modifier.weight(1f));Icon(Icons.Outlined.CalendarToday,null)}};if(open){val start=runCatching{LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()}.getOrNull();val picker=rememberDatePickerState(initialSelectedDateMillis=start);DatePickerDialog(onDismissRequest={open=false},confirmButton={TextButton(onClick={picker.selectedDateMillis?.let{onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())};open=false}){Text("确定")}},dismissButton={TextButton(onClick={open=false}){Text("取消")}}){DatePicker(picker)}}}
@Composable fun FilterDialog(s:RecordsUiState,vm:RecordsViewModel,close:()->Unit){val snap=s.snapshot;var f by remember{mutableStateOf(s.filter)};var start by remember{mutableStateOf(f.range?.start?.toString().orEmpty())};var end by remember{mutableStateOf(f.range?.endExclusive?.minusDays(1)?.toString().orEmpty())};var err by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=close,title={Text("组合筛选")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("分类（可多选）",fontWeight=FontWeight.Bold);snap.categories.forEach{c->Row(verticalAlignment=Alignment.CenterVertically){Checkbox(c.id in f.cats,{f=f.copy(cats=if(it)f.cats+c.id else f.cats-c.id)});Text(snap.tree.path(c.id))}};Text("标签",fontWeight=FontWeight.Bold);snap.tags.forEach{tag->Row(verticalAlignment=Alignment.CenterVertically){Checkbox(tag.id in f.tagIds,{f=f.copy(tagIds=if(it)f.tagIds+tag.id else f.tagIds-tag.id)});Text(tag.name)}};ChoiceField("记录类型",f.kind?:"全部",listOf("全部")+recordKinds.filterNot{it==QUICK_NOTE_KIND}){f=f.copy(kind=it.takeUnless{it=="全部"})};
        if (snap.folders.isNotEmpty()) {
            val selected = snap.folders.firstOrNull { it.id == f.folderId }
            Box {
                var choosingFolder by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { choosingFolder = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(selected?.name ?: "全部收藏夹", Modifier.weight(1f))
                    Icon(Icons.Outlined.ExpandMore, null)
                }
                DropdownMenu(expanded = choosingFolder, onDismissRequest = { choosingFolder = false }) {
                    DropdownMenuItem(text = { Text("全部收藏夹") }, onClick = {
                        f = f.copy(folderId = null)
                        choosingFolder = false
                    })
                    snap.folders.forEach { folder ->
                        DropdownMenuItem(text = { Text(folder.name) }, onClick = {
                            f = f.copy(folderId = folder.id)
                            choosingFolder = false
                        })
                    }
                }
            }
        }
        DateField("起始日期",start.ifBlank{"不限"}){start=it};DateField("结束日期",end.ifBlank{"不限"}){end=it};TextButton(onClick={start="";end=""}){Text("清除日期")};OutlinedTextField(f.query,{f=f.copy(query=it)},label={Text("关键词")});if(err.isNotEmpty())Text(err,color=MaterialTheme.colorScheme.error)}},confirmButton={TextButton(onClick={try{val range=if(start.isBlank()&&end.isBlank())null else DateRange(LocalDate.parse(start),LocalDate.parse(end).plusDays(1));vm.filter(f.copy(range=range));close()}catch(e:Exception){err="请填写有效的起止日期"}}){Text("应用")}},dismissButton={TextButton(onClick={vm.filter(Filter());close()}){Text("清空")}})
}
@Composable fun DragReorderHandle(index:Int,size:Int,enabled:Boolean,onSwap:(Int,Int)->Unit){val idx by rememberUpdatedState(index);val count by rememberUpdatedState(size);val swap by rememberUpdatedState(onSwap);val stepPx=with(LocalDensity.current){44.dp.toPx()};var dragIdx by remember{mutableIntStateOf(-1)};var acc by remember{mutableFloatStateOf(0f)};Box(Modifier.size(48.dp).pointerInput(enabled){if(!enabled)return@pointerInput;detectDragGesturesAfterLongPress(onDragStart={dragIdx=idx;acc=0f},onDragCancel={dragIdx=-1;acc=0f},onDragEnd={dragIdx=-1;acc=0f},onDrag={c,amount->c.consume();if(dragIdx !in 0 until count)return@detectDragGesturesAfterLongPress;acc+=amount.y;if(acc>stepPx*0.6f&&dragIdx<count-1){swap(dragIdx,dragIdx+1);dragIdx++;acc-=stepPx}else if(acc<-stepPx*0.6f&&dragIdx>0){swap(dragIdx,dragIdx-1);dragIdx--;acc+=stepPx}})},contentAlignment=Alignment.Center){Icon(Icons.Outlined.DragIndicator,"长按拖动排序",tint=LocalTheme.current.muted)}}
@Composable fun SettingIconRow(icon: ImageVector, iconBg: Color, iconTint: Color, title: String, subtitle: String = "", trailing: String = "", onClick: () -> Unit) {
    val t = LocalTheme.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(19.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = t.ink)
            if (subtitle.isNotBlank()) {
                Text(subtitle, fontSize = 12.sp, color = t.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing.isNotBlank()) Text(trailing, fontSize = 12.sp, color = t.sub)
        Icon(Icons.Outlined.ChevronRight, null, tint = t.muted, modifier = Modifier.size(18.dp))
    }
}
@Composable fun SettingsScreen(s:RecordsUiState,vm:RecordsViewModel,navigate:(String)->Unit={},theme:()->Unit){
    val t=LocalTheme.current;val ctx=LocalContext.current;var page by remember{mutableStateOf("")};var lockHint by remember{mutableStateOf(false)};val snap=s.snapshot
    val activeRecords = remember(snap.records) { snap.records.filter { it.deletedAt == null } }
    val activeDays = remember(activeRecords) { activeRecords.map { it.localDate }.distinct().size }
    val coverAsset = remember(snap.assets) { snap.assets.lastOrNull() }
    val trashCount = snap.records.count { it.deletedAt != null && it.mergedIntoId == null }
    val draftCount = snap.drafts.size + snap.journals.journals.count { it.state == "DRAFT" }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        Surface(
            modifier = Modifier.fillMaxWidth().clickable { navigate("records") },
            shape = RoundedCornerShape(18.dp),
            color = t.paper,
            border = BorderStroke(1.dp, t.line)
        ) {
            Row(
                Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(t.paper, t.soft.copy(alpha = 0.45f)))).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    Modifier.size(54.dp).clip(CircleShape).background(Brush.linearGradient(listOf(t.soft, t.accent.copy(alpha = 0.55f)))),
                    contentAlignment = Alignment.Center
                ) {
                    if (coverAsset != null) AsyncImage(vm.file(coverAsset.thumbPath), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Outlined.AutoAwesome, null, tint = t.emphasis, modifier = Modifier.size(26.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("我的成长档案", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("始于记录 · 长于积累", fontSize = 12.sp, color = t.sub)
                    Text("$activeDays 天 · ${activeRecords.size} 条记录", fontSize = 12.sp, color = t.accent, fontWeight = FontWeight.Medium)
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = t.muted)
            }
        }
        Text("成长管理", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Panel {
            SettingIconRow(Icons.Outlined.Folder, t.soft, t.accent, "分类管理", "学习、练字、阅读、运动等") { page = "categories" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.LocalOffer, t.soft, t.chart.getOrElse(1) { t.accent }, "标签管理", "创建、修改、合并标签") { page = "tags" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.Tune, t.soft, t.chart.getOrElse(2) { t.accent }, "项目归档与排序", "调整成长项目顺序与归档") { page = "projects" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.Description, t.soft, t.chart.getOrElse(3) { t.accent }, "模板管理", "日记、复盘与打卡模板") { page = "templates" }
        }
        Text("数据与安全", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Panel {
            SettingIconRow(Icons.Outlined.CloudUpload, t.soft, t.accent, "数据备份", "本地数据与媒体文件") { page = "backup" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.Download, t.soft, t.chart.getOrElse(2) { t.accent }, "导出记录", "JSON / CSV / Markdown · 个人成长记录") { page = "export" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.Lock, t.soft, t.chart.getOrElse(3) { t.accent }, "隐私设置", if (s.appLock) "已开启系统锁屏保护" else "应用锁 · 权限管理") { page = "privacy" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.EditNote, t.soft, t.chart.getOrElse(4) { t.accent }, "草稿恢复", if (draftCount == 0) "暂无未完成草稿" else "$draftCount 份未完成草稿") { page = "drafts" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.DeleteOutline, t.soft, t.muted, "回收站", if (trashCount == 0) "暂无已删除记录" else "$trashCount 条可恢复记录") { page = "trash" }
        }
        Text("个性化", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Panel {
            SettingIconRow(Icons.Outlined.Palette, t.soft, t.accent, "外观主题", themes.firstOrNull { it.id == s.prefs?.theme }?.name.orEmpty(), onClick = theme)
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            AppIconSetting()
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            ChoiceField("默认首页", com.growtharchive.app.tabs.firstOrNull { it.route == s.prefs?.home }?.label ?: "展示", com.growtharchive.app.tabs.map { it.label }) { l ->
                vm.home(com.growtharchive.app.tabs.first { it.label == l }.route)
            }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            FontSizeSetting(s, vm)
        }
        Spacer(Modifier.height(14.dp))
    }
    if(lockHint)AlertDialog(onDismissRequest={lockHint=false},title={Text("无法启用系统锁屏保护")},text={Text("当前设备未设置锁屏密码、图案或生物识别，请先在 Android 系统设置中开启屏幕锁定。")},confirmButton={TextButton(onClick={lockHint=false}){Text("知道了")}})
    com.growtharchive.feature.settings.SettingsExtras(page,s,vm,navigate){page=""}
    when(page){
        "categories"->CategoryDialog(s,vm){page=""}
        "tags"->TagDialog(s,vm){page=""}
        "trash"->TrashDialog(s,vm){page=""}
        "privacy"->AlertDialog(
            onDismissRequest={page=""},
            title={Text("隐私设置")},
            text={Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("系统锁屏保护",fontWeight=FontWeight.Medium);Text("启动时使用设备 PIN / 生物识别验证",fontSize=12.sp,color=t.sub)};Switch(s.appLock,{want->if(!want)vm.setAppLock(false)else{val km=ctx.getSystemService(android.content.Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager;if(km?.isDeviceSecure==true)vm.setAppLock(true)else lockHint=true}})}},
            confirmButton={TextButton(onClick={page=""}){Text("完成")}}
        )
    }
}
@Composable internal fun AppIconSetting() {
    val t = LocalTheme.current
    val ctx = LocalContext.current
    val pm = ctx.packageManager
    val greenComp = remember(ctx) { android.content.ComponentName(ctx, "com.growtharchive.app.LauncherGreen") }
    val purpleComp = remember(ctx) { android.content.ComponentName(ctx, "com.growtharchive.app.LauncherPurple") }
    var usePurple by remember {
        mutableStateOf(pm.getComponentEnabledSetting(purpleComp) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
    }
    fun selectIcon(purple: Boolean) {
        val enable = if (purple) purpleComp else greenComp
        val disable = if (purple) greenComp else purpleComp
        pm.setComponentEnabledSetting(
            enable,
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            android.content.pm.PackageManager.DONT_KILL_APP
        )
        pm.setComponentEnabledSetting(
            disable,
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            android.content.pm.PackageManager.DONT_KILL_APP
        )
        usePurple = purple
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("桌面图标", fontWeight = FontWeight.Medium, fontSize = 15.sp, color = t.ink)
        Text("选择要显示在手机桌面的应用图标（切换后桌面稍等片刻刷新）", fontSize = 12.sp, color = t.sub)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(
                Triple(false, "清新绿", com.growtharchive.R.mipmap.growth_launcher),
                Triple(true, "星梦紫", com.growtharchive.R.mipmap.growth_shortcut)
            ).forEach { (isPurple, label, resId) ->
                val active = usePurple == isPurple
                val bmp = remember(resId) { android.graphics.BitmapFactory.decodeResource(ctx.resources, resId).asImageBitmap() }
                Surface(
                    onClick = { if (!active) selectIcon(isPurple) },
                    modifier = Modifier.weight(1f).heightIn(min = 66.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = if (active) t.soft else t.bg,
                    border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) t.accent else t.line)
                ) {
                    Row(
                        Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            bitmap = bmp,
                            contentDescription = label,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Column(Modifier.weight(1f)) {
                            Text(label, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = t.ink)
                            Text(if (active) "当前使用" else "点击切换", fontSize = 11.sp, color = if (active) t.accent else t.muted)
                        }
                    }
                }
            }
        }
    }
}
@Composable fun SettingRow(title:String,subtitle:String="",onClick:()->Unit){Row(Modifier.fillMaxWidth().clickable(onClick=onClick).padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title,fontWeight=FontWeight.Medium);if(subtitle.isNotBlank())Text(subtitle,fontSize=12.sp,color=LocalTheme.current.sub)};Icon(Icons.Outlined.ChevronRight,null)}}
@Composable fun CategoryDialog(s:RecordsUiState,vm:RecordsViewModel,close:()->Unit){val snap=s.snapshot;var editing by remember{mutableStateOf(false)};var target by remember{mutableStateOf<Category?>(null)};var name by remember{mutableStateOf("")};var parent by remember{mutableStateOf<String?>(null)};var sort by remember{mutableStateOf(false)};AlertDialog(onDismissRequest=close,title={Text("分类管理")},text={Column(Modifier.verticalScroll(rememberScrollState())){Row{TextButton(onClick={target=null;name="";parent=null;editing=true}){Text("＋ 新建")};TextButton(onClick={sort=!sort}){Text(if(sort)"完成排序" else "调整排序")}};snap.categories.forEachIndexed{i,c->key(c.id){Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick={target=c;name=c.name;parent=c.parentId;editing=true},modifier=Modifier.weight(1f)){Text(snap.tree.path(c.id)+(if(c.archivedAt!=null)"（已归档）" else ""))};if(sort){DragReorderHandle(i,snap.categories.size,!s.busy){from,to->val a=snap.categories.map{it.id}.toMutableList();java.util.Collections.swap(a,from,to);vm.reorder(a)};IconButton(enabled=i>0&&!s.busy,onClick={val a=snap.categories.map{it.id}.toMutableList();java.util.Collections.swap(a,i,i-1);vm.reorder(a)}){Icon(Icons.Outlined.KeyboardArrowUp,"上移")};IconButton(enabled=i<snap.categories.lastIndex&&!s.busy,onClick={val a=snap.categories.map{it.id}.toMutableList();java.util.Collections.swap(a,i,i+1);vm.reorder(a)}){Icon(Icons.Outlined.KeyboardArrowDown,"下移")}}else TextButton(enabled=!s.busy,onClick={vm.archive(c.id,c.archivedAt==null)}){Text(if(c.archivedAt==null)"归档" else "恢复")}}}}}},confirmButton={TextButton(onClick=close){Text("完成")}});if(editing){val blocked=target?.let{snap.tree.descendants(setOf(it.id))}.orEmpty();val options=snap.categories.filter{it.id !in blocked&&it.archivedAt==null};AlertDialog(onDismissRequest={editing=false},title={Text(if(target==null)"新建分类" else "编辑分类")},text={Column{OutlinedTextField(name,{name=it},label={Text("名称")});ChoiceField("父分类",parent?.let{snap.tree.path(it)}?:"无（一级分类）",listOf("无（一级分类）")+options.map{snap.tree.path(it.id)}){p->parent=options.firstOrNull{snap.tree.path(it.id)==p}?.id}}},confirmButton={TextButton(enabled=name.isNotBlank()&&!s.busy,onClick={vm.category(target?.id,name,parent,target?.color?:0xFF7596B3L);editing=false}){Text("保存")}},dismissButton={TextButton(onClick={editing=false}){Text("取消")}})}}
@Composable fun TagDialog(s:RecordsUiState,vm:RecordsViewModel,close:()->Unit){var tag by remember{mutableStateOf<Tag?>(null)};var name by remember{mutableStateOf("")};AlertDialog(onDismissRequest=close,title={Text("标签管理")},text={Column(Modifier.verticalScroll(rememberScrollState())){if(s.snapshot.tags.isEmpty())Text("暂无标签");s.snapshot.tags.forEach{t->TextButton(onClick={tag=t;name=t.name}){Text(t.name)}}}},confirmButton={TextButton(onClick=close){Text("完成")}});tag?.let{t->AlertDialog(onDismissRequest={tag=null},title={Text("重命名标签")},text={OutlinedTextField(name,{name=it})},confirmButton={TextButton(enabled=name.isNotBlank(),onClick={vm.tag(t.id,name);tag=null}){Text("保存")}})}}
@Composable fun TrashDialog(s:RecordsUiState,vm:RecordsViewModel,close:()->Unit){var purge by remember{mutableStateOf<Record?>(null)};AlertDialog(onDismissRequest=close,title={Text("回收站")},text={Column(Modifier.verticalScroll(rememberScrollState())){val records=s.snapshot.records.filter{it.deletedAt!=null&&it.mergedIntoId==null};if(records.isEmpty())Text("暂无已删除记录");records.forEach{r->Text(r.title,fontWeight=FontWeight.Bold);Row{TextButton(enabled=!s.busy,onClick={vm.restore(r.id)}){Text("恢复")};TextButton(enabled=!s.busy,onClick={purge=r}){Text("彻底删除")}};HorizontalDivider()}}},confirmButton={TextButton(onClick=close){Text("完成")}});purge?.let{r->AlertDialog(onDismissRequest={purge=null},title={Text("彻底删除？")},text={Text(if(s.snapshot.records.any{it.mergedIntoId==r.id})"同时彻底删除已合并的来源记录，不影响其他记录引用的图片。" else "此操作无法撤销。") },confirmButton={TextButton(onClick={vm.purge(r.id);purge=null}){Text("确认删除")}},dismissButton={TextButton(onClick={purge=null}){Text("取消")}})}}

@Composable
internal fun FontSizeSetting(s: RecordsUiState, vm: RecordsViewModel) {
    val committed = s.fontPreview ?: s.prefs?.fontPercent ?: 100
    var preview by remember(committed) { mutableIntStateOf(committed) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("字体大小　${preview}%", Modifier.weight(1f))
        TextButton(onClick = { preview = 100; vm.saveFont(100) }) { Text("恢复默认") }
    }
    Slider(
        value = preview.toFloat(),
        onValueChange = { preview = kotlin.math.round(it).toInt() },
        onValueChangeFinished = { vm.saveFont(preview) },
        valueRange = 90f..130f
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Text("90%")
        Text("100% 标准", Modifier.offset(x = maxWidth * 0.2f))
        Text("130%", Modifier.align(Alignment.CenterEnd))
    }
    ArchiveFontScale(preview) {
        Text("一些有意思的画", style = MaterialTheme.typography.titleMedium)
        Text("今天完成了一幅新的作品。", color = LocalTheme.current.sub)
    }
}
