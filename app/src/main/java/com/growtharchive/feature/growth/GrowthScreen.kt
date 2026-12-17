package com.growtharchive.feature.growth

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.growtharchive.app.DayByDayUiState
import com.growtharchive.data.*
import com.growtharchive.domain.*
import com.growtharchive.design.LocalTheme
import com.growtharchive.feature.records.*
import kotlinx.coroutines.delay
import java.time.*
import java.math.BigDecimal
import java.util.Locale

private val kindNames=mapOf("duration" to "时长累计","count" to "数量累计","value" to "数值变化","frequency" to "周期频率","milestone" to "里程碑")
@Composable private fun Heading(text:String,action:String="",click:()->Unit={}){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(text,style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f));if(action.isNotBlank())TextButton(onClick=click){Text(action)}}}
@Composable private fun Progress(value:Float,color:Color=LocalTheme.current.accent){LinearProgressIndicator(progress={value.coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth().height(7.dp),color=color,trackColor=LocalTheme.current.soft)}
@Composable private fun Field(label:String,value:String,change:(String)->Unit){OutlinedTextField(value,change,label={Text(label)},modifier=Modifier.fillMaxWidth(),singleLine=true)}
@Composable private fun DialogForm(title:String,close:()->Unit,save:()->Unit,enabled:Boolean=true,content:@Composable ColumnScope.()->Unit){AlertDialog(onDismissRequest=close,title={Text(title)},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)},confirmButton={TextButton(onClick=save,enabled=enabled){Text("保存")}},dismissButton={TextButton(onClick=close){Text("返回")}})}
@Composable private fun ProjectPicker(s:Snapshot,selected:Set<String>,change:(Set<String>)->Unit){Text("关联成长项目",fontWeight=FontWeight.SemiBold);s.growth.projects.filter{it.archivedAt==null||it.id in selected}.forEach{p->Row(verticalAlignment=Alignment.CenterVertically){Checkbox(p.id in selected,{change(if(it)selected+p.id else selected-p.id)});Text(p.name)}}}
@Composable fun GrowthPlanScreen(
    s: RecordsUiState,
    vm: RecordsViewModel,
    timerRequested: Boolean,
    onTimerRequestConsumed: () -> Unit,
    dayByDayState: DayByDayUiState = DayByDayUiState(),
    onLinkTxProject: (txId: String, projectId: String?) -> Unit = { _, _ -> },
    onSetProjectBudget: (yearMonth: String, amountCents: Long, projectId: String) -> Unit = { _, _, _ -> },
    onOpenFinanceTx: (FinanceTx) -> Unit = {},
    openReflection: (String) -> Unit = {}
) {
    val t = LocalTheme.current; val snap = s.snapshot; val g = snap.growth
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GoalPanel(s, vm)
        TimerPanel(s, vm, timerRequested, onTimerRequestConsumed)
        CyclePanel(s, vm, openReflection)
        ProjectsPanel(s, vm, dayByDayState, onLinkTxProject, onSetProjectBudget, onOpenFinanceTx)
        Heading("成长里程碑","＋ 新建"){vm.start(kind="里程碑")}
        Panel{val ms=g.milestones.filter{m->snap.records.any{it.id==m.recordId&&it.deletedAt==null}};val legacy=snap.records.filter{r->r.deletedAt==null&&r.kind=="里程碑"&&g.milestones.none{it.recordId==r.id}}.map{Milestone(it.id,it.id,null,null,it.title,it.localDate)};val rows=(ms+legacy).sortedByDescending{it.occurredDate};if(rows.isEmpty())Text("暂无里程碑",color=t.sub);rows.forEach{r->Row(Modifier.fillMaxWidth().clickable{vm.start(r.recordId)}.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically){Text("✦",color=t.accent,fontSize=22.sp);Column(Modifier.padding(start=12.dp).weight(1f)){Text(r.title,fontWeight=FontWeight.SemiBold);Text(r.occurredDate,color=t.sub,fontSize=12.sp)}}}}
        Spacer(Modifier.height(18.dp))
    }
}
@Composable private fun GoalPanel(s: RecordsUiState, vm: RecordsViewModel) {
    val snapshot = s.snapshot
    val growth = snapshot.growth
    val goal = growth.timeGoal()
    val ids = growth.goalCats.filter { it.goalId == goal?.id }.map { it.categoryId }.toSet()
    val selected = snapshot.categories.filter { it.id in ids }
    val target = goal?.targetSec ?: TEN_THOUSAND_SECONDS
    val combined = goal?.mode == "COMBINED"
    var edit by remember { mutableStateOf(false) }
    val total = if (ids.isEmpty()) 0L else snapshot.total(categories = ids)
    val contributions = remember(snapshot, ids, combined) {
        if (combined) snapshot.analysis(ids).overview().amounts.associate { it.id to it.seconds } else emptyMap()
    }

    Panel {
        Heading("10,000 小时成长计划", "配置") { edit = true }
        Text(if (combined) "合并目标" else "独立目标", color = LocalTheme.current.sub, fontSize = 12.sp)
        if (selected.isEmpty()) {
            Text("选择成长分类", color = LocalTheme.current.sub)
        } else {
            if (combined) {
                Text("${hoursText(total)} h", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("目标 ${hoursText(target)} h")
                Progress((total.toDouble() / target).toFloat())
            }
            val categoryRows = selected.map { category ->
                val categoryTarget = goal?.let { growth.categoryTarget(it, category.id) } ?: target
                val seconds = if (combined) contributions[category.id] ?: 0L
                    else snapshot.total(categories = setOf(category.id))
                Triple(category, categoryTarget, seconds)
            }
            nonZeroOrAll(categoryRows) { it.third }.forEach { (category, categoryTarget, seconds) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(snapshot.tree.path(category.id), Modifier.weight(1f))
                    Text(if (combined) "${hoursText(seconds)} h" else "${hoursText(seconds)} / ${hoursText(categoryTarget)} h")
                }
                val denominator = if (combined) total else categoryTarget
                Progress(if (denominator > 0) (seconds.toDouble() / denominator).toFloat() else 0f, Color(category.color))
            }
        }
    }

    if (edit) {
        var cats by remember { mutableStateOf(ids.ifEmpty { snapshot.categories.filter { it.parentId == null && it.archivedAt == null }.map { it.id }.toSet() }) }
        var mode by remember { mutableStateOf(goal?.mode ?: "INDEPENDENT") }
        var hours by remember { mutableStateOf(hoursText(target, 5)) }
        val categoryHours = remember { mutableStateMapOf<String, String>() }
        fun categoryInput(id: String) = categoryHours[id] ?: hoursText(goal?.let { growth.categoryTarget(it, id) } ?: target, 5)
        val combinedTarget = runCatching { parseSeconds(hours) }.getOrDefault(0)
        val targets = if (mode == "INDEPENDENT") cats.associateWith {
            runCatching { parseSeconds(categoryInput(it)) }.getOrDefault(0)
        } else emptyMap()
        val valid = cats.isNotEmpty() && combinedTarget > 0 && targets.values.all { it > 0 }
        DialogForm("一万小时配置", { edit = false }, {
            vm.action { vm.growth.saveGoal(Goal(goal?.id ?: newId(), "一万小时", mode, combinedTarget), cats, targets) }
            edit = false
        }, valid && !s.busy) {
            ChoiceField("累计方式", if (mode == "COMBINED") "合并目标" else "独立目标", listOf("独立目标", "合并目标")) {
                mode = if (it == "合并目标") "COMBINED" else "INDEPENDENT"
            }
            if (mode == "COMBINED") Field("合并目标小时", hours) { hours = it }
            snapshot.categories.filter { it.archivedAt == null || it.id in cats }.forEach { category ->
                val id = category.id
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(id in cats, { checked -> cats = if (checked) cats + id else cats - id })
                    Text(snapshot.tree.path(id))
                }
                if (mode == "INDEPENDENT" && id in cats) Field("${category.name}目标小时", categoryInput(id)) { categoryHours[id] = it }
            }
        }
    }
}
@Composable private fun TimerPanel(s:RecordsUiState,vm:RecordsViewModel,timerRequested:Boolean,onTimerRequestConsumed:()->Unit){
    val t = LocalTheme.current
    val snap = s.snapshot
    val session = snap.growth.currentTimer()
    val ctx = LocalContext.current
    fun boot(): Int = runCatching { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1) }.getOrDefault(-1)
    var tick by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(session?.id, session?.state) {
        while (session?.state == "RUNNING") {
            tick = SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    var setup by remember { mutableStateOf(false) }
    LaunchedEffect(timerRequested, s.loading) {
        if (timerRequested && !s.loading) {
            setup = session == null
            onTimerRequestConsumed()
        }
    }
    var discard by remember { mutableStateOf(false) }
    val recovered = session?.let { it.state == "RUNNING" && (it.bootCount != boot() || it.bootCount < 0 || tick < (it.activeStartElapsed ?: 0L)) } == true
    val seconds = (session?.accumulatedSec ?: 0L) + if (session?.state == "RUNNING" && !recovered) ((tick - (session.activeStartElapsed ?: tick)) / 1000).coerceAtLeast(0) else 0L
    fun command(a: String) {
        val id = session?.id ?: return
        vm.action { vm.growth.timerAction(id, a, System.currentTimeMillis(), SystemClock.elapsedRealtime(), boot()) }
    }
    val defaultCat = snap.categories.firstOrNull { it.archivedAt == null }
    val subtitle = if (session != null) "${session.title} · ${snap.tree.path(session.categoryId)}"
        else "今日专注" + (defaultCat?.let { " · ${it.name}" } ?: "")
    val formatted = String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)

    Panel {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Outlined.Schedule, null, tint = t.sub, modifier = Modifier.size(15.dp))
                    Text(subtitle, fontSize = 13.sp, color = t.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(formatted, fontSize = 31.sp, fontWeight = FontWeight.Bold, color = t.ink)
            }
            if (session == null) {
                Surface(
                    onClick = { if (!s.busy) setup = true },
                    enabled = !s.busy,
                    shape = CircleShape,
                    color = t.accent,
                    modifier = Modifier.size(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Outlined.PlayArrow,
                            contentDescription = "开始计时",
                            tint = if (t.id == "dark") t.bg else Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                Surface(
                    onClick = { vm.start(kind = "项目打卡", launchEntry = "补录") },
                    shape = RoundedCornerShape(12.dp),
                    color = t.paper,
                    border = BorderStroke(1.dp, t.line),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Edit, contentDescription = "补录", tint = t.ink, modifier = Modifier.size(18.dp))
                    }
                }
            } else if (!recovered) {
                val primaryIcon = when (session.state) {
                    "RUNNING" -> Icons.Outlined.Pause
                    "FINISHED" -> Icons.Outlined.Check
                    else -> Icons.Outlined.PlayArrow
                }
                val primaryLabel = when (session.state) {
                    "RUNNING" -> "暂停"
                    "FINISHED" -> "确认保存"
                    else -> "继续"
                }
                Surface(
                    onClick = {
                        if (!s.busy) {
                            if (session.state == "FINISHED") {
                                if (seconds > 0) vm.action { vm.growth.saveTimer(session.id) }
                            } else {
                                command(if (session.state == "RUNNING") "PAUSE" else "RESUME")
                            }
                        }
                    },
                    enabled = !s.busy && (session.state != "FINISHED" || seconds > 0),
                    shape = CircleShape,
                    color = t.accent,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(primaryIcon, contentDescription = primaryLabel, tint = if (t.id == "dark") t.bg else Color.White)
                    }
                }
                if (session.state != "FINISHED") {
                    Surface(
                        onClick = { if (!s.busy) command("FINISH") },
                        shape = RoundedCornerShape(12.dp),
                        color = t.paper,
                        border = BorderStroke(1.dp, t.line),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Stop, contentDescription = "结束", tint = t.ink, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                IconButton(onClick = { discard = true }, enabled = !s.busy) {
                    Icon(Icons.Outlined.Close, contentDescription = "取消", tint = t.muted)
                }
            }
        }
        if (session != null && recovered) {
            Text("设备已重启，未确认的区间不自动计入", color = t.sub, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { command("RECOVER") }) { Text("保留已确认时长") }
                TextButton(onClick = { discard = true }) { Text("取消") }
            }
        }
    }
    if(setup){val cats=snap.categories.filter{it.archivedAt==null};var cat by remember{mutableStateOf(cats.firstOrNull()?.id.orEmpty())};var title by remember{mutableStateOf("")};var projects by remember{mutableStateOf(emptySet<String>())};DialogForm("开始计时",{setup=false},{vm.action{vm.growth.startTimer(cat,projects,title,System.currentTimeMillis(),SystemClock.elapsedRealtime(),boot(),dateZone())};setup=false},cat.isNotEmpty()){Field("记录名称",title){title=it};ChoiceField("分类",snap.tree.path(cat),cats.map{snap.tree.path(it.id)}){x->cat=cats.first{snap.tree.path(it.id)==x}.id};ProjectPicker(snap,projects){projects=it}}}
    if(discard)AlertDialog(onDismissRequest={discard=false},title={Text("取消本次计时？")},confirmButton={TextButton(onClick={command("DISCARD");discard=false}){Text("取消计时")}},dismissButton={TextButton(onClick={discard=false}){Text("返回")}})
}
private val shortKindNames = mapOf("duration" to "时长", "count" to "数量", "value" to "数值", "frequency" to "频率", "milestone" to "里程碑")
@Composable private fun ProjectsPanel(
    s: RecordsUiState,
    vm: RecordsViewModel,
    dayByDayState: DayByDayUiState,
    onLinkTxProject: (String, String?) -> Unit,
    onSetProjectBudget: (String, Long, String) -> Unit,
    onOpenFinanceTx: (FinanceTx) -> Unit
){
    val t = LocalTheme.current
    val snap = s.snapshot
    val g = snap.growth
    val fSnap = dayByDayState.finance
    val ledgerId = dayByDayState.currentLedgerId
    var editing by remember { mutableStateOf<Project?>(null) }
    var active by remember { mutableStateOf<String?>(null) }
    var showArchived by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(false) }
    val ps = g.projects.filter { (it.archivedAt != null) == showArchived }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("成长项目", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        TextButton(onClick = { showArchived = !showArchived }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(if (showArchived) "活跃" else "已归档", fontSize = 12.sp, color = t.sub)
        }
        TextButton(onClick = { sort = !sort }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(if (sort) "完成" else "排序", fontSize = 12.sp, color = t.sub)
        }
        Row(
            Modifier.clip(RoundedCornerShape(8.dp))
                .clickable { editing = Project(newId(), snap.categories.firstOrNull { it.archivedAt == null }?.id.orEmpty(), "") }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("＋ 新建", fontSize = 13.sp, color = t.accent, fontWeight = FontWeight.Medium)
            Icon(Icons.Outlined.ChevronRight, null, tint = t.accent, modifier = Modifier.size(16.dp))
        }
    }
    if (ps.isEmpty()) Panel { Text("暂无项目", color = t.sub) }
    ps.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { p ->
                val cat = snap.categories.firstOrNull { it.id == p.categoryId }
                val catColor = Color(cat?.color ?: 0xFF93623EL)
                val catName = cat?.name ?: snap.tree.path(p.categoryId)
                val m = g.metrics.firstOrNull { it.projectId == p.id && it.active }
                val badge = shortKindNames[m?.kind] ?: "时长"
                val sec = g.projectSeconds(p.id, snap)
                val valStr = if (m != null) g.metricValue(m, snap).stripTrailingZeros().toPlainString() else hoursText(sec)
                val unitStr = m?.unit ?: "h"
                val progress = if (m != null) goalProgress(g.metricValue(m, snap), m.initialValue.toBigDecimal(), m.targetValue.toBigDecimal(), m.direction) else (sec.toDouble() / TEN_THOUSAND_SECONDS).toFloat()
                val footer = if (m != null) "目标 ${m.targetValue} ${m.unit} · $catName" else catName
                val inv = remember(p.id, snap, fSnap, ledgerId) {
                    UnifiedAnalyticsService.projectInvestment(p, snap, fSnap, ledgerId, null, YearMonth.now())
                }
                Panel(Modifier.weight(1f).clickable { active = p.id }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Box(Modifier.clip(RoundedCornerShape(6.dp)).background(t.soft).padding(horizontal = 8.dp, vertical = 3.dp)) {
                            Text(badge, fontSize = 11.sp, color = t.emphasis, fontWeight = FontWeight.Medium)
                        }
                        Icon(Icons.Outlined.ChevronRight, null, tint = t.muted, modifier = Modifier.size(16.dp))
                    }
                    Text(p.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(valStr, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = t.ink)
                        Spacer(Modifier.width(4.dp))
                        Text(unitStr, fontSize = 12.sp, color = t.sub, modifier = Modifier.padding(bottom = 3.dp))
                    }
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)),
                        color = if (t.id == "mono") t.emphasis else catColor,
                        trackColor = t.soft
                    )
                    Text(
                        if (inv.linkedExpenseCents > 0L) "$footer · ${formatCents(inv.linkedExpenseCents)}" else footer,
                        fontSize = 11.sp,
                        color = t.sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (sort) {
                        val idx = g.projects.indexOfFirst { it.id == p.id }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DragReorderHandle(idx, g.projects.size, !s.busy) { from, to ->
                                vm.action { vm.growth.reorderProject(g.projects[from].id, to - from) }
                            }
                            TextButton(onClick = { vm.action { vm.growth.reorderProject(p.id, -1) } }) { Text("↑") }
                            TextButton(onClick = { vm.action { vm.growth.reorderProject(p.id, 1) } }) { Text("↓") }
                        }
                    }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    editing?.let{p->var n by remember(p.id){mutableStateOf(p.name)};var desc by remember(p.id){mutableStateOf(p.description)};var cat by remember(p.id){mutableStateOf(p.categoryId)};val cats=snap.categories.filter{it.archivedAt==null||it.id==cat};DialogForm(if(p.name.isBlank())"新建成长项目" else "编辑项目",{editing=null},{vm.action{vm.growth.saveProject(p.copy(name=n,description=desc,categoryId=cat))};editing=null},n.isNotBlank()&&cat.isNotBlank()){Field("项目名称",n){n=it};Field("描述",desc){desc=it};ChoiceField("所属分类",snap.tree.path(cat),cats.map{snap.tree.path(it.id)}){x->cat=cats.first{snap.tree.path(it.id)==x}.id}}}
    active?.let{id->g.projects.firstOrNull{it.id==id}?.let{p->ProjectDetail(s,vm,p,dayByDayState,onLinkTxProject,onSetProjectBudget,onOpenFinanceTx,{active=null},{editing=p;active=null})}}
}
@Composable private fun MetricChart(m:Metric,g:GrowthSnapshot,snap:Snapshot){val t=LocalTheme.current;val points=if(m.kind=="duration"){val ids=g.effortLinks.filter{it.projectId==m.projectId}.map{it.effortId}.toSet();val active=snap.records.filter{it.deletedAt==null}.map{it.id}.toSet();var total=m.initialValue.toBigDecimal();snap.efforts.filter{it.id in ids&&it.recordId in active&&it.deletedAt==null}.groupBy{it.localDate}.toSortedMap().map{(d,es)->total+=BigDecimal.valueOf(es.sumOf{it.durationSec}).divide(BigDecimal(3600),8,java.math.RoundingMode.HALF_UP);d to total.toDouble()}}else{var acc=m.initialValue.toBigDecimal();g.points(m,snap).map{p->val y=when(m.kind){"value"->p.value;"frequency"->aggregateMetric("frequency",BigDecimal.ZERO,g.points(m,snap),DateRange(p.date.minusDays(m.periodDays.toLong()-1),p.date.plusDays(1)));else->{acc+=p.value;acc}};p.date.toString() to y.toDouble()}};val target=m.targetValue.toDouble();if(points.isEmpty()){Text("暂无历史记录",color=t.sub,fontSize=12.sp);return};val p=points.takeLast(30);val max=(p.map{it.second}+target).maxOrNull()!!.coerceAtLeast(1.0);Canvas(Modifier.fillMaxWidth().height(94.dp)){val y:(Double)->Float={v->size.height-4.dp.toPx()-(v/max*(size.height-8.dp.toPx())).toFloat()};drawLine(t.muted,Offset(0f,y(target)),Offset(size.width,y(target)),strokeWidth=1.dp.toPx());val xy=p.mapIndexed{i,v->Offset(if(p.size==1)size.width/2 else size.width*i/(p.size-1),y(v.second))};xy.zipWithNext().forEach{(a,b)->drawLine(t.chart.first(),a,b,strokeWidth=2.dp.toPx())};xy.forEach{drawCircle(t.chart.first(),3.dp.toPx(),it)}};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(p.first().first,fontSize=10.sp);Text(p.last().first,fontSize=10.sp)};Text("目标线 ${m.targetValue} ${m.unit}",fontSize=11.sp,color=t.sub)}
@Composable private fun ProjectDetail(
    s: RecordsUiState,
    vm: RecordsViewModel,
    p: Project,
    dayByDayState: DayByDayUiState,
    onLinkTxProject: (String, String?) -> Unit,
    onSetProjectBudget: (String, Long, String) -> Unit,
    onOpenFinanceTx: (FinanceTx) -> Unit,
    close: () -> Unit,
    edit: () -> Unit
) {
    val t = LocalTheme.current
    val snap = s.snapshot
    val g = snap.growth
    val fSnap = dayByDayState.finance
    val ledgerId = dayByDayState.currentLedgerId
    val curYm = YearMonth.now()
    var metric by remember { mutableStateOf<Metric?>(null) }
    var observation by remember { mutableStateOf<Metric?>(null) }
    var invPeriod by remember { mutableStateOf("本月") }
    var showBindBill by remember { mutableStateOf(false) }
    var showSetBudget by remember { mutableStateOf(false) }

    val periodRange = remember(invPeriod) {
        when (invPeriod) {
            "本月" -> DateRange(curYm.atDay(1), curYm.plusMonths(1).atDay(1))
            "本年" -> DateRange.year(LocalDate.now())
            else -> null
        }
    }
    val inv = remember(p.id, snap, fSnap, ledgerId, periodRange, curYm) {
        UnifiedAnalyticsService.projectInvestment(p, snap, fSnap, ledgerId, periodRange, curYm)
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(p.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (p.description.isNotBlank()) Text(p.description, fontSize = 13.sp, color = t.sub)
                Row {
                    TextButton(onClick = edit) { Text("编辑") }
                    TextButton(onClick = { vm.action { vm.growth.archiveProject(p.id, p.archivedAt == null) } }) {
                        Text(if (p.archivedAt == null) "归档" else "恢复")
                    }
                }

                // P3 & P4: Time × Money Investment + Independent Goals & Budget
                Panel {
                    Text("时间与资金投入", fontWeight = FontWeight.Bold)
                    Segment(listOf("本月", "本年", "全部"), invPeriod, compact = true) { invPeriod = it }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("累计时长", fontSize = 11.sp, color = t.sub)
                            Text("${hoursText(inv.durationSeconds)} h", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        Column {
                            Text("关联支出", fontSize = 11.sp, color = t.sub)
                            Text(
                                if (inv.linkedTransactions.isEmpty()) "暂无关联支出" else formatCents(inv.linkedExpenseCents),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (inv.linkedTransactions.isEmpty()) t.muted else t.accent
                            )
                        }
                        Column {
                            Text("记录数量", fontSize = 11.sp, color = t.sub)
                            Text("${inv.linkedRecordCount} 条", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // 3 Independent Target Progress Bars (A09)
                    inv.durationTargetHours?.let { tgtH ->
                        val curH = inv.durationSeconds / 3600.0
                        Text("时长进度：${hoursText(inv.durationSeconds)} / ${tgtH.toInt()} h", fontSize = 12.sp)
                        Progress((curH / tgtH.coerceAtLeast(0.01)).toFloat())
                    }
                    inv.outputTargetCount?.let { tgtC ->
                        Text("成果进度：${inv.outputActualCount.toInt()} / ${tgtC.toInt()}", fontSize = 12.sp)
                        Progress((inv.outputActualCount / tgtC.coerceAtLeast(0.01)).toFloat())
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (inv.budgetCents == null) "${curYm.monthValue}月档案预算：未设置"
                            else "${curYm.monthValue}月预算：${formatCents(inv.linkedExpenseCents)} / ${formatCents(inv.budgetCents)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        TextButton(onClick = { showSetBudget = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text(if (inv.budgetCents == null) "设置预算" else "调整", fontSize = 12.sp)
                        }
                    }
                    inv.budgetCents?.let { bCents ->
                        Progress(
                            (inv.linkedExpenseCents.toFloat() / bCents.coerceAtLeast(1L)),
                            color = if (inv.isOverBudget) MaterialTheme.colorScheme.error else t.accent
                        )
                        Text(
                            if (inv.isOverBudget) "已超支 ${formatCents(inv.overBudgetCents)}"
                            else "剩余预算 ${formatCents(inv.budgetRemainingCents ?: 0L)}",
                            fontSize = 11.sp,
                            color = if (inv.isOverBudget) MaterialTheme.colorScheme.error else t.emphasis
                        )
                    }
                }

                Heading("关联消费明细", "＋ 绑定账单") { showBindBill = true }
                if (inv.linkedTransactions.isEmpty()) {
                    Text("暂无关联支出（可绑定已有账单或新建支出时关联）", fontSize = 12.sp, color = t.sub)
                } else {
                    inv.linkedTransactions.forEach { tx ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { onOpenFinanceTx(tx) }) {
                                Text(tx.note.ifBlank { "关联支出" }, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text("${tx.localDate} · ${formatCents(tx.amountCents)}", fontSize = 11.sp, color = t.accent)
                            }
                            TextButton(onClick = { onLinkTxProject(tx.id, null) }) { Text("解绑", fontSize = 12.sp) }
                        }
                    }
                }

                Heading("指标", "＋ 新建") { metric = Metric(newId(), p.id, "", "duration", "h", "UP", "SUM", "0", "100", 7) }
                g.metrics.filter { it.projectId == p.id }.forEach { m ->
                    Panel {
                        Text(m.name, fontWeight = FontWeight.Bold)
                        Text("${g.metricValue(m, snap).stripTrailingZeros().toPlainString()} ${m.unit}", fontSize = 24.sp)
                        Text("初始 ${m.initialValue} · 目标 ${m.targetValue} ${m.unit}", fontSize = 12.sp)
                        MetricChart(m, g, snap)
                        Row {
                            TextButton(onClick = { metric = m }) { Text("编辑") }
                            if (m.kind != "duration") TextButton(onClick = { observation = m }) { Text("记录数值") }
                        }
                    }
                }
                Heading("历史记录", "＋ 打卡") { close(); vm.start(kind = "项目打卡", projectIds = setOf(p.id), categoryId = p.categoryId) }
                val ids = g.links.filter { it.projectId == p.id }.map { it.recordId }.toSet()
                snap.records.filter { it.deletedAt == null && it.id in ids }.sortedByDescending { it.localDate }.forEach { r ->
                    TextButton(onClick = { close(); vm.start(r.id) }) { Text(r.localDate + " · " + r.title) }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("完成") } }
    )

    if (showBindBill) {
        val candidates = remember(fSnap, ledgerId, p.id) {
            fSnap.activeTransactions(ledgerId).filter { it.type == FinanceConsts.TX_EXPENSE && it.growthProjectId != p.id }
        }
        AlertDialog(
            onDismissRequest = { showBindBill = false },
            title = { Text("绑定已有支出账单") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (candidates.isEmpty()) Text("暂无可绑定的支出账单", color = t.sub)
                    candidates.take(40).forEach { tx ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                onLinkTxProject(tx.id, p.id)
                                showBindBill = false
                            }.padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tx.note.ifBlank { "支出" }, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(tx.localDate, fontSize = 11.sp, color = t.sub)
                            }
                            Text(formatCents(tx.amountCents), fontWeight = FontWeight.Bold, color = t.accent)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBindBill = false }) { Text("关闭") } }
        )
    }

    if (showSetBudget) {
        var amountText by remember { mutableStateOf(inv.budgetCents?.let { formatCents(it, false) }.orEmpty()) }
        val cents = parseYuanToCents(amountText) ?: 0L
        AlertDialog(
            onDismissRequest = { showSetBudget = false },
            title = { Text("设置「${p.name}」${curYm.monthValue}月预算") },
            text = {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("预算金额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(enabled = cents > 0L, onClick = {
                    onSetProjectBudget(curYm.toString(), cents, p.id)
                    showSetBudget = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showSetBudget = false }) { Text("取消") } }
        )
    }
    metric?.let{m->var n by remember(m.id){mutableStateOf(m.name)};var k by remember(m.id){mutableStateOf(m.kind)};var u by remember(m.id){mutableStateOf(m.unit)};var i by remember(m.id){mutableStateOf(m.initialValue)};var target by remember(m.id){mutableStateOf(m.targetValue)};var direction by remember(m.id){mutableStateOf(m.direction)};var period by remember(m.id){mutableStateOf(m.periodDays.toString())};val existing=g.metrics.any{it.id==m.id};val unitVal=if(k=="duration")"h" else u;val periodVal=period.toIntOrNull();val initVal=i.toBigDecimalOrNull();val tgtVal=target.toBigDecimalOrNull();val errMsg=when{n.isBlank()->"请填写指标名称";unitVal.isBlank()->"请填写单位";periodVal==null||periodVal<=0->"统计周期须大于0";initVal==null||initVal<BigDecimal.ZERO->"初始值须为非负数字";k in listOf("frequency","milestone")&&initVal.compareTo(BigDecimal.ZERO)!=0->"频率与里程碑指标初始值须为0";tgtVal==null||tgtVal<BigDecimal.ZERO->"目标值须为非负数字";direction=="DOWN"&&tgtVal>=initVal->"越小越好指标的目标值须小于初始值";direction=="UP"&&tgtVal<=initVal->"越大越好指标的目标值须大于初始值";else->null};DialogForm("指标设置",{metric=null},{vm.action{vm.growth.saveMetric(m.copy(name=n,kind=k,unit=unitVal,initialValue=i,targetValue=target,direction=direction,periodDays=periodVal!!,aggregation=if(k=="value")"LATEST" else  if(k in listOf("frequency","milestone"))"COUNT" else  "SUM"))};metric=null},errMsg==null&&!s.busy){Field("名称",n){n=it};ChoiceField("类型",kindNames[k].orEmpty(),kindNames.values.toList(),!existing){v->k=kindNames.entries.first{it.value==v}.key;if(k=="duration")u="h";if(k in listOf("frequency","milestone"))i="0"};OutlinedTextField(u,{u=it},label={Text("单位")},enabled=!existing&&k!="duration");Field("初始值",i){i=it};Field("目标值",target){target=it};ChoiceField("变化方向",if(direction=="UP")"越大越好" else "越小越好",listOf("越大越好","越小越好")){direction=if(it=="越大越好")"UP" else "DOWN"};if(k=="frequency")Field("统计周期（天）",period){period=it};if(errMsg!=null)Text(errMsg,color=MaterialTheme.colorScheme.error,fontSize=12.sp)}}
    observation?.let{m->val ids=g.links.filter{it.projectId==p.id}.map{it.recordId}.toSet();val rs=snap.records.filter{it.deletedAt==null&&it.id in ids&&(m.kind!="milestone"||it.kind=="里程碑")};var r by remember{mutableStateOf(rs.firstOrNull()?.id.orEmpty())};var value by remember{mutableStateOf("1")};DialogForm("${m.name} · 添加观测",{observation=null},{vm.action{vm.growth.observe(m.id,r,value)};observation=null},r.isNotBlank()&&value.toBigDecimalOrNull()!=null){if(rs.isEmpty())Text("请先创建项目打卡");ChoiceField("关联记录",rs.firstOrNull{it.id==r}?.let{it.localDate+" · "+it.title}?:"选择记录",rs.map{it.localDate+" · "+it.title+" · "+it.id.take(6)}){x->r=rs.first{it.localDate+" · "+it.title+" · "+it.id.take(6)==x}.id};if(m.kind in listOf("count","value"))Field("数值（${m.unit}）",value){value=it}}}
}

@Composable fun GrowthMetricOverview(s:RecordsUiState){val snap=s.snapshot;val g=snap.growth;val t=LocalTheme.current;val active=g.metrics.filter{m->m.active&&g.projects.any{p->p.id==m.projectId&&p.archivedAt==null}};Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){Panel{Text("累计投入",color=t.sub);Text("${hoursText(snap.total())} h",fontSize=32.sp,fontWeight=FontWeight.Bold);Text("${snap.records.count{it.deletedAt==null}} 条记录",color=t.sub)};Heading("自定义统计指标");if(active.isEmpty())Panel{Text("暂无指标",color=t.sub)};active.forEach{m->Panel{Text(g.projects.first{it.id==m.projectId}.name,color=t.sub,fontSize=12.sp);Text(m.name,fontWeight=FontWeight.Bold);Text("${g.metricValue(m,snap).stripTrailingZeros().toPlainString()} ${m.unit}",fontSize=25.sp,fontWeight=FontWeight.SemiBold);Text("初始 ${m.initialValue} · 目标 ${m.targetValue} ${m.unit}",color=t.sub,fontSize=12.sp);MetricChart(m,g,snap)}}}}
