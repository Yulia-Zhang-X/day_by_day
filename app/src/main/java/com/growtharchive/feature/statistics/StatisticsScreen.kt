package com.growtharchive.feature.statistics

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.growtharchive.app.DayByDayUiState
import com.growtharchive.data.*
import com.growtharchive.domain.*
import com.growtharchive.design.LocalTheme
import com.growtharchive.feature.records.*
import java.time.*
import java.math.BigDecimal
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val periods=listOf("本周","本月","本年","全部")
private val chartNames=listOf("成长投入趋势","分类投入分布","投入热力图","每日时间构成","周期投入对比","活跃时段分布","年度记录日历","十日目标与实际","自定义统计指标")
private fun colorFor(id:String,s:Snapshot):Color=Color(s.categories.find{it.id==id}?.color?:0xFF8291A0L)
private fun labelFor(id:String,s:Snapshot)=s.tree.path(id)
private fun fmt(n:Double)=BigDecimal.valueOf(n).setScale(2,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
private data class Report(val analysis:ActivityAnalysis,val overview:Overview,val buckets:List<TimeBucket>,val compareA:Overview,val compareB:Overview,val hours:Pair<List<Long>,Long>,val daily:Map<LocalDate,List<Long>>,val yearDaily:Map<LocalDate,List<Long>>,val recordColors:Map<LocalDate,String>,val chapterAmounts:Map<String,Long>)
@Composable fun StatisticsScreen(
    s: RecordsUiState,
    vm: RecordsViewModel,
    dayByDayState: DayByDayUiState = DayByDayUiState(),
    onOpenLifeReview: (String) -> Unit = {},
    openMuseum: (String) -> Unit = {},
    openDay: (LocalDate) -> Unit
) {
    val t=LocalTheme.current;val snap=s.snapshot;val today=LocalDate.now();var period by rememberSaveable{mutableStateOf("本月")};var chosen by rememberSaveable{mutableStateOf(listOf<String>())};var graph by rememberSaveable{mutableStateOf("折线")};var sum by rememberSaveable{mutableStateOf(false)};var config by remember{mutableStateOf(false)};var catPicker by remember{mutableStateOf(false)};var compareA by rememberSaveable{mutableStateOf("本月")};var compareB by rememberSaveable{mutableStateOf("本周")};var anchorA by rememberSaveable{mutableStateOf(today.toString())};var anchorB by rememberSaveable{mutableStateOf(today.toString())};var heat by rememberSaveable{mutableStateOf("日历")}
    val range=analysisRange(period,today);val selected=chosen.filter{id->snap.categories.any{it.id==id}}.toSet();val order=(s.prefs?.chartOrder.orEmpty().filter{it in chartNames}+chartNames).distinct();val hidden=s.prefs?.hiddenCharts.orEmpty()
    val report by produceState<Report?>(null,snap,period,selected,compareA,compareB,anchorA,anchorB,hidden){value=null;value=withContext(Dispatchers.Default){val a=snap.analysis(selected);val overview=a.overview(range);val dates=if(period=="全部")(a.facts.map{it.date}+snap.records.filter{it.deletedAt==null}.map{LocalDate.parse(it.localDate)}) else emptyList();val yr=DateRange.year(today);val needDaily="投入热力图" !in hidden||"每日时间构成" !in hidden;val daily=if(needDaily)a.daily(DateRange(today.minusDays(365),today.plusDays(1))) else emptyMap();val needYear=period=="本年"&&"年度记录日历" !in hidden;val yd=if(needYear)a.daily(yr) else emptyMap();val recColors=if(needYear)snap.records.filter{it.deletedAt==null&&a.owner(it.categoryId)!=null}.groupBy{LocalDate.parse(it.localDate)}.mapValues{(_,rows)->rows.groupingBy{a.owner(it.categoryId)!!}.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String,Int>>{it.value}.thenBy{it.key}).first().key} else emptyMap();val ca=if("十日目标与实际" !in hidden)snap.growth.chapters.associate{ch->val p=snap.growth.plans.firstOrNull{it.id==ch.planId};ch.id to (p?.let{a.overview(DateRange(LocalDate.parse(it.startDate),LocalDate.parse(it.endExclusive))).seconds}?:0L)} else emptyMap();val cmpA=if("周期投入对比" !in hidden)a.overview(analysisRange(compareA,LocalDate.parse(anchorA))) else overview;val cmpB=if("周期投入对比" !in hidden)a.overview(analysisRange(compareB,LocalDate.parse(anchorB))) else overview;val hrs=if("活跃时段分布" !in hidden)a.hourly(snap.intervals(),range) else List(168){0L} to 0L;Report(a,overview,if("成长投入趋势" !in hidden)a.trend(trendRanges(range,dates)) else emptyList(),cmpA,cmpB,hrs,daily,yd,recColors,ca)}}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(Modifier.fillMaxWidth().background(t.soft,RoundedCornerShape(12.dp)).padding(3.dp)){periods.forEach{p->Box(Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if(p==period)t.paper else t.soft).clickable{period=p}.padding(vertical=10.dp),contentAlignment=Alignment.Center){Text(p,color=if(period==p)t.emphasis else t.sub,fontWeight=if(period==p)FontWeight.Bold else FontWeight.Normal,fontSize=13.sp)}}}
        Row(verticalAlignment=Alignment.CenterVertically){OutlinedButton(onClick={catPicker=true},modifier=Modifier.weight(1f)){Text(if(selected.isEmpty())"全部分类" else "已选 ${selected.size} 个分类")};Spacer(Modifier.width(8.dp));OutlinedButton(onClick={config=true}){Text("管理图表")}}
        val rep=report
        if(rep==null){LinearProgressIndicator(Modifier.fillMaxWidth());return@Column}
        val o=rep.overview;val colors=rep.analysis.groups.map{colorFor(it,snap)};val labels=rep.analysis.groups.map{labelFor(it,snap)}
        Surface(color=t.emphasis,shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){val fg=if(t.id=="dark")t.bg else Color.White;Text("$period · 总投入",color=fg.copy(alpha=.8f),fontSize=12.sp);Row(verticalAlignment=Alignment.Bottom){Text(hoursText(o.seconds),fontSize=34.sp,fontWeight=FontWeight.Bold,color=fg);Text(" 小时",color=fg,modifier=Modifier.padding(bottom=5.dp))};Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(6.dp)).background(fg.copy(alpha=.18f))){o.amounts.filter{it.seconds>0}.forEach{a->Box(Modifier.weight(a.seconds.toFloat()).fillMaxHeight().background(colorFor(a.id,snap)))}};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){listOf("记录数量" to "${o.records}","活跃天数" to "${o.days}","主要投入" to (o.amounts.maxByOrNull{it.seconds}?.takeIf{it.seconds>0}?.let{labelFor(it.id,snap)}?:"—")).forEach{(k,v)->Column(Modifier.weight(1f)){Text(v,color=fg,fontSize=16.sp,fontWeight=FontWeight.Bold);Text(k,color=fg.copy(alpha=.75f),fontSize=11.sp)}}}}}
        order.filter{it !in hidden&&(it!="年度记录日历"||period=="本年")}.forEach{card->key(card){Panel{
            Text(card,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            when(card){
                "成长投入趋势"->{Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("折线","面积","柱状").forEach{m->FilterChip(graph==m,{graph=m},label={Text(m)})}};Row(verticalAlignment=Alignment.CenterVertically){Text("投入时长 · h",color=t.sub,modifier=Modifier.weight(1f),fontSize=12.sp);Checkbox(sum,{sum=it});Text("合计",fontSize=12.sp)};TimeGraph(rep.buckets,colors,labels,graph,sum)}
                "分类投入分布"->Distribution(o, snap)
                "投入热力图"->{Row(Modifier.horizontalScroll(rememberScrollState())){listOf("日历","半年","全年").forEach{m->FilterChip(heat==m,{heat=m},label={Text(m)})}};HeatCalendar(today,heat,rep.daily,openDay)}
                "每日时间构成"->{Text("最近七天 · 小时",fontSize=11.sp,color=t.sub);val r=DateRange(today.minusDays(6),today.plusDays(1));val buckets=(0..6).map{val d=r.start.plusDays(it.toLong());TimeBucket(DateRange.day(d),"${d.monthValue}/${d.dayOfMonth}",rep.daily[d]?:List(colors.size){0L})};TimeGraph(buckets,colors,labels,"柱状",false)}
                "周期投入对比"->{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){Box(Modifier.weight(1f)){PeriodChoice("A",compareA,anchorA,{compareA=it},{anchorA=it})};Box(Modifier.weight(1f)){PeriodChoice("B",compareB,anchorB,{compareB=it},{anchorB=it})}};val a=rep.compareA;val b=rep.compareB;val max=(a.amounts.map{it.seconds}+b.amounts.map{it.seconds}).maxOrNull()?.coerceAtLeast(1L)?:1L;Text("总投入 ${hoursText(a.seconds)}h / ${hoursText(b.seconds)}h",fontSize=12.sp,color=t.sub);val cmpItems=a.amounts.mapIndexed{i,x->Triple(i,x,b.amounts.firstOrNull{it.id==x.id}?.seconds?:0L)};nonZeroOrAll(cmpItems){maxOf(it.second.seconds,it.third)}.forEach{(i,x,y)->val diff=x.seconds-y;Text("${labelFor(x.id,snap)}  ·  ${if(diff>=0)"+" else "−"}${hoursText(kotlin.math.abs(diff))} h",fontWeight=FontWeight.SemiBold,fontSize=13.sp);BarRow("A",x.seconds,max,colors[i]);BarRow("B",y,max,colors[i].copy(alpha=.45f));HorizontalDivider(color=t.line)}}
                "活跃时段分布"->HourHeat(rep.hours)
                "年度记录日历"->YearCalendar(today.year,rep.yearDaily,rep.recordColors,rep.analysis.groups,snap,openDay)
                "十日目标与实际"->ChapterComparison(snap,rep.chapterAmounts)
                "自定义统计指标"->MetricHistory(snap,range)
            }
        }}}
        val projectInvestments = remember(snap, dayByDayState.finance, dayByDayState.currentLedgerId, range) {
            UnifiedAnalyticsService.allProjectInvestments(snap, dayByDayState.finance, dayByDayState.currentLedgerId, range, YearMonth.now())
                .filter { it.durationSeconds > 0L || it.linkedExpenseCents > 0L || it.linkedRecordCount > 0 }
        }
        Panel {
            Text("成长项目投入（时间 × 花费）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (projectInvestments.isEmpty()) {
                Text("暂无项目投入或关联支出记录", fontSize = 12.sp, color = t.sub)
            } else {
                projectInvestments.take(8).forEach { inv ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(inv.project.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(
                            "${hoursText(inv.durationSeconds)} h · ${if (inv.linkedTransactions.isEmpty()) "无关联支出" else formatCents(inv.linkedExpenseCents)}",
                            fontSize = 12.sp,
                            color = t.emphasis
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("复盘与报告", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel(Modifier.weight(1f).clickable { onOpenLifeReview("月度复盘") }) {
                Text("月度复盘", fontWeight = FontWeight.Bold)
                Text("成长与开支对比 · 写入日记", color = t.sub, fontSize = 11.sp)
            }
            Panel(Modifier.weight(1f).clickable { onOpenLifeReview("年度报告") }) {
                Text("年度生活报告", fontWeight = FontWeight.Bold)
                Text("年度成长、花费与作品", color = t.sub, fontSize = 11.sp)
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically){Text("人生博物馆",style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f));TextButton(onClick={openMuseum("年度回顾")}){Text("年度回顾 ›")}}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Panel(Modifier.weight(1f).clickable{openMuseum("成长画廊")}){Text("成长画廊",fontWeight=FontWeight.Bold);Text("回廊 · 分类 · 对比",color=t.sub,fontSize=11.sp)};Panel(Modifier.weight(1f).clickable{openMuseum("人生河流")}){Text("人生河流",fontWeight=FontWeight.Bold);Text("投入随时间的流向",color=t.sub,fontSize=11.sp)}}
    }
    if(catPicker)AlertDialog(onDismissRequest={catPicker=false},title={Text("分类（可多选）")},text={Column(Modifier.verticalScroll(rememberScrollState())){TextButton(onClick={chosen=emptyList()}){Text("全部分类")};snap.categories.forEach{c->Row(verticalAlignment=Alignment.CenterVertically){Checkbox(c.id in selected,{v->chosen=(if(v)selected+c.id else selected-c.id).toList()});Box(Modifier.size(10.dp).background(colorFor(c.id,snap),RoundedCornerShape(3.dp)));Text(labelFor(c.id,snap),Modifier.padding(start=8.dp))}}}},confirmButton={TextButton(onClick={catPicker=false}){Text("完成")}})
    if(config)AlertDialog(onDismissRequest={config=false},title={Text("统计图表管理")},text={Column(Modifier.verticalScroll(rememberScrollState())){order.forEachIndexed{i,name->key(name){Row(verticalAlignment=Alignment.CenterVertically){DragReorderHandle(i,order.size,true){from,to->vm.chartLayout(order.toMutableList().apply{java.util.Collections.swap(this,from,to)},hidden)};Checkbox(name !in hidden,{v->vm.chartLayout(order,if(v)hidden-name else hidden+name)});Text(name,Modifier.weight(1f),fontSize=13.sp);TextButton(enabled=i>0,onClick={vm.chartLayout(order.toMutableList().apply{java.util.Collections.swap(this,i,i-1)},hidden)},contentPadding=PaddingValues(3.dp)){Text("↑")};TextButton(enabled=i<order.lastIndex,onClick={vm.chartLayout(order.toMutableList().apply{java.util.Collections.swap(this,i,i+1)},hidden)},contentPadding=PaddingValues(3.dp)){Text("↓")}}}}}},confirmButton={TextButton(onClick={config=false}){Text("完成")}})
}
@Composable private fun PeriodChoice(
    label: String, period: String, anchor: String, changePeriod: (String) -> Unit, changeAnchor: (String) -> Unit
) {
    val options = mapOf("本周" to "自然周", "本月" to "自然月", "本年" to "自然年", "全部" to "全部")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ChoiceField(label, options.getValue(period), options.values.toList()) { value ->
            changePeriod(options.entries.first { it.value == value }.key)
        }
        if (period != "全部") DateField("周期内日期", anchor, onChange = changeAnchor)
    }
}
@Composable private fun BarRow(label:String,value:Long,max:Long,color:Color){val t=LocalTheme.current;Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){Text(label,Modifier.width(42.dp),fontSize=11.sp,color=t.sub);Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(t.soft)){Box(Modifier.fillMaxWidth((value.toDouble()/max.coerceAtLeast(1)).toFloat().coerceIn(0f,1f)).fillMaxHeight().background(color))};Text("${hoursText(value)}h",fontSize=11.sp,modifier=Modifier.widthIn(min=42.dp))}}
@Composable private fun Distribution(o:Overview,s:Snapshot){val t=LocalTheme.current;val sorted=o.amounts.sortedByDescending{it.seconds};val shown=nonZeroOrAll(sorted){it.seconds};Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)){Box(Modifier.size(118.dp),contentAlignment=Alignment.Center){Canvas(Modifier.fillMaxSize()){var angle=-90f;val width=18.dp.toPx();if(o.seconds==0L)drawCircle(t.soft,radius=size.minDimension/2-width/2,style=Stroke(width))else sorted.forEach{a->val sweep=a.seconds.toFloat()/o.seconds*360f;drawArc(colorFor(a.id,s),angle,sweep,false,topLeft=Offset(width/2,width/2),size=Size(size.width-width,size.height-width),style=Stroke(width));angle+=sweep}};Column(horizontalAlignment=Alignment.CenterHorizontally){Text(hoursText(o.seconds),fontSize=19.sp,fontWeight=FontWeight.Bold);Text("小时",fontSize=11.sp,color=t.sub)}};Column(Modifier.weight(1f)){shown.take(4).forEach{a->Text("${labelFor(a.id,s)} ${if(o.seconds>0)fmt(a.seconds*100.0/o.seconds) else "0"}%",fontSize=12.sp)}}};val max=shown.firstOrNull()?.seconds?.coerceAtLeast(1)?:1;shown.forEach{a->BarRow(labelFor(a.id,s),a.seconds,max,colorFor(a.id,s))}}
@Composable private fun TimeGraph(buckets:List<TimeBucket>,colors:List<Color>,labels:List<String>,mode:String,total:Boolean){
    val t=LocalTheme.current;var selected by remember(buckets){mutableStateOf(buckets.lastIndex)};if(buckets.isEmpty()){Text("暂无投入记录",color=t.sub);return};val max=(if(mode=="折线"&&!total)buckets.flatMap{it.values}.maxOrNull() else buckets.maxOfOrNull{it.values.sum()})?.coerceAtLeast(1)?:1L
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(9.dp)){labels.forEachIndexed{i,n->Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(8.dp).background(colors[i],RoundedCornerShape(2.dp)));Text(" $n",fontSize=11.sp)}};if(total)Text("合计",fontSize=11.sp)}
    Row(Modifier.fillMaxWidth().height(162.dp)){Column(Modifier.fillMaxHeight().width(44.dp),verticalArrangement=Arrangement.SpaceBetween){(4 downTo 0).forEach{i->Text(hoursText(max*i/4),fontSize=10.sp,color=t.muted)}};Canvas(Modifier.weight(1f).fillMaxHeight().pointerInput(buckets){detectTapGestures{p->selected=(p.x/size.width*buckets.size).toInt().coerceIn(buckets.indices)}}){val w=size.width;val h=size.height;val step=w/buckets.size;
        fun xx(i:Int)=(i+.5f)*step
        fun yy(v:Long)=h-(v.toDouble()/max*h).toFloat()
        (0..4).forEach{i->val y=h*i/4;drawLine(t.line,Offset(0f,y),Offset(w,y),strokeWidth=1f)}
        if(mode=="柱状")buckets.forEachIndexed{i,b->var acc=0L;b.values.forEachIndexed{j,v->val bottom=yy(acc);acc+=v;drawRect(colors[j],Offset(xx(i)-step*.32f,yy(acc)),Size(step*.64f,(bottom-yy(acc)).coerceAtLeast(0f)))}}
        else if(mode=="面积"){val acc=LongArray(buckets.size);colors.forEachIndexed{j,c->val p=Path();p.moveTo(xx(0),yy(acc[0]));buckets.indices.forEach{i->p.lineTo(xx(i),yy(acc[i]))};for(i in buckets.indices.reversed()){acc[i]+=buckets[i].values[j];p.lineTo(xx(i),yy(acc[i]))};p.close();drawPath(p,c.copy(alpha=.76f))}}
        else{val dashes=listOf(null,floatArrayOf(16f,8f),floatArrayOf(4f,8f),floatArrayOf(20f,6f,4f,6f),floatArrayOf(10f,6f),floatArrayOf(2f,6f));colors.forEachIndexed{j,c->val p=Path();buckets.forEachIndexed{i,b->if(i==0)p.moveTo(xx(i),yy(b.values[j]))else p.lineTo(xx(i),yy(b.values[j]))};val eff=if(t.id=="mono")dashes[j%dashes.size]?.let{PathEffect.dashPathEffect(it,0f)}else null;drawPath(p,c,style=Stroke(2.dp.toPx(),cap=StrokeCap.Round,pathEffect=eff));if(buckets.size<35)buckets.forEachIndexed{i,b->drawCircle(c,2.3.dp.toPx(),Offset(xx(i),yy(b.values[j])))}}}
        if(total){val p=Path();buckets.forEachIndexed{i,b->if(i==0)p.moveTo(xx(i),yy(b.values.sum()))else p.lineTo(xx(i),yy(b.values.sum()))};drawPath(p,t.ink,style=Stroke(1.6.dp.toPx()))};if(selected in buckets.indices){drawLine(t.muted,Offset(xx(selected),0f),Offset(xx(selected),h),1.dp.toPx())}
    }}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){buckets.filterIndexed{i,_->i==0||i==buckets.lastIndex||i%(buckets.size/5).coerceAtLeast(1)==0}.take(7).forEach{Text(it.label,fontSize=10.sp,color=t.sub)}}
    buckets.getOrNull(selected)?.let{b->Column(Modifier.fillMaxWidth().background(t.bg,RoundedCornerShape(9.dp)).padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text("${b.label} · 合计 ${hoursText(b.values.sum())} h",fontWeight=FontWeight.Bold,fontSize=13.sp);val pairs=labels.indices.map{i->labels[i] to b.values[i]};nonZeroOrAll(pairs){it.second}.forEach{(label,n)->Text("$label  ${hoursText(n)} h",fontSize=11.sp)}}}
}
@Composable private fun HeatCalendar(today:LocalDate,mode:String,daily:Map<LocalDate,List<Long>>,open:(LocalDate)->Unit){val t=LocalTheme.current;val length=when(mode){"全年"->364;"半年"->182;else->28};val end=today.plusDays(1);val dates=(length downTo 1).map{end.minusDays(it.toLong())};val max=dates.maxOfOrNull{daily[it]?.sum()?:0L}?.coerceAtLeast(1)?:1L;Text("${dates.first()} — $today · 小时",fontSize=11.sp,color=t.sub);if(mode=="日历"){dates.chunked(7).forEach{week->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){week.forEach{d->val v=daily[d]?.sum()?:0L;Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(5.dp)).background(if(v==0L)t.soft else t.accent.copy(alpha=(.2+.8*v/max.toDouble()).toFloat())).clickable{open(d)},contentAlignment=Alignment.Center){Text("${d.dayOfMonth}",fontSize=11.sp,color=if(v>max*.65)if(t.id=="dark")t.bg else Color.White else t.ink)}}}}}else Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(3.dp)){dates.chunked(7).forEach{week->Column(verticalArrangement=Arrangement.spacedBy(3.dp)){week.forEach{d->val v=daily[d]?.sum()?:0L;Box(Modifier.size(11.dp).clip(RoundedCornerShape(2.dp)).background(if(v==0L)t.soft else t.accent.copy(alpha=(.2+.8*v/max.toDouble()).toFloat())).clickable{open(d)})}}}};Text("少  →  多 · 点击日期查看记录",fontSize=11.sp,color=t.sub)}
@Composable private fun HourHeat(hour:Pair<List<Long>,Long>){val t=LocalTheme.current;val (bins,missing)=hour;val max=bins.maxOrNull()?.coerceAtLeast(1)?:1L;var cell by remember{mutableStateOf<Int?>(null)};Row(Modifier.horizontalScroll(rememberScrollState())){Column(verticalArrangement=Arrangement.spacedBy(3.dp)){listOf("一","二","三","四","五","六","日").forEach{Text(it,Modifier.height(12.dp),fontSize=9.sp)}};Spacer(Modifier.width(5.dp));(0..23).forEach{h->Column(verticalArrangement=Arrangement.spacedBy(3.dp),modifier=Modifier.padding(end=2.dp)){(0..6).forEach{d->val i=d*24+h;Box(Modifier.size(12.dp).clip(RoundedCornerShape(2.dp)).background(if(bins[i]==0L)t.soft else t.accent.copy(alpha=(.2+.8*bins[i]/max.toDouble()).toFloat())).clickable{cell=i})};if(h%4==0)Text("$h",fontSize=8.sp)}}};cell?.let{Text("周${listOf("一","二","三","四","五","六","日")[it/24]} ${it%24}:00 · ${hoursText(bins[it])}h",fontSize=12.sp)};Text("已知时段 ${hoursText(bins.sum())}h · 无起止时段 ${hoursText(missing)}h",fontSize=12.sp,color=t.sub)}
@Composable private fun YearCalendar(year:Int,daily:Map<LocalDate,List<Long>>,fallback:Map<LocalDate,String>,ids:List<String>,s:Snapshot,open:(LocalDate)->Unit){val t=LocalTheme.current;(1..12).chunked(3).forEach{months->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){months.forEach{m->Column(Modifier.weight(1f)){Text("${m}月",fontSize=11.sp,color=t.sub);val dates=calendarCells(YearMonth.of(year,m));val padded=dates+List((7-dates.size%7)%7){null};padded.chunked(7).forEach{week->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(2.dp)){week.forEach{d->if(d==null)Spacer(Modifier.weight(1f).aspectRatio(1f))else{val values=daily[d];val i=values?.indices?.maxByOrNull{values[it]}?.takeIf{values[it]>0};val cat=i?.let{ids[it]}?:fallback[d];Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(2.dp)).background(cat?.let{colorFor(it,s)}?:t.soft).clickable{open(d)})}}}}}}}}}
@Composable private fun ChapterComparison(s:Snapshot,amounts:Map<String,Long>){val g=s.growth;var series by rememberSaveable{mutableStateOf("")};var page by rememberSaveable{mutableStateOf(0)};val current=g.series.find{it.id==series}?:g.series.lastOrNull();if(current==null){Text("暂无十日计划",color=LocalTheme.current.sub);return};ChoiceField("系列",current.name,g.series.map{it.name+" · "+it.startDate}){v->series=g.series.first{it.name+" · "+it.startDate==v}.id;page=0};val cs=g.chapters.filter{it.seriesId==current.id};val chunk=cs.drop(page*6).take(6);val max=(cs.map{it.targetSec}+cs.map{amounts[it.id]?:0L}).maxOrNull()?.coerceAtLeast(1)?:1L;Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text("第 ${page*6+1}–${page*6+6} 章",Modifier.weight(1f));TextButton(enabled=page>0,onClick={page--}){Text("‹")};TextButton(enabled=page<5,onClick={page++}){Text("›")}};chunk.forEach{c->Text("${c.ordinal} · ${c.title}",fontSize=12.sp,fontWeight=FontWeight.Bold);BarRow("目标",c.targetSec,max,LocalTheme.current.muted);BarRow("实际",amounts[c.id]?:0,max,LocalTheme.current.chart[0])}}
@Composable private fun MetricHistory(s:Snapshot,range:DateRange?){val t=LocalTheme.current;val g=s.growth;var id by rememberSaveable{mutableStateOf("")};val metrics=g.metrics;val m=metrics.find{it.id==id}?:metrics.firstOrNull();if(m==null){Text("尚未创建统计指标",color=t.sub);return};val options=metrics.map{v->g.projects.find{it.id==v.projectId}?.name.orEmpty()+" / "+v.name+" · "+v.id.take(5)};ChoiceField("指标",g.projects.find{it.id==m.projectId}?.name.orEmpty()+" / "+m.name,options){x->id=metrics[options.indexOf(x)].id};val points=if(m.kind=="duration"){val ids=g.effortLinks.filter{it.projectId==m.projectId}.map{it.effortId}.toSet();val active=s.records.filter{it.deletedAt==null}.map{it.id}.toSet();s.efforts.filter{it.id in ids&&it.recordId in active&&it.deletedAt==null}.map{MetricPoint(LocalDate.parse(it.localDate),it.createdAt,it.id,BigDecimal.valueOf(it.durationSec).divide(BigDecimal(3600),8,java.math.RoundingMode.HALF_UP))}}else g.points(m,s);val p=points.filter{range==null||it.date in range}.sortedWith(compareBy<MetricPoint>{it.date}.thenBy{it.timestamp}.thenBy{it.id});val start=if(range==null)m.initialValue.toBigDecimal() else BigDecimal.ZERO;var acc=start;val series=p.map{v->acc=when(m.kind){"value"->v.value;"frequency","milestone"->acc+BigDecimal.ONE;else->acc+v.value};acc.toDouble()};val frequency=m.kind=="frequency";val today=LocalDate.now();val anchor=minOf(today,range?.endExclusive?.minusDays(1)?:today);val frequencyDates=(p.map{it.date}.filter{it<=anchor}+anchor).distinct().sorted();val shownSeries=if(frequency)rollingFrequency(points,m.periodDays,frequencyDates).map{it.toDouble()}else series;val displayed=if(frequency)shownSeries.lastOrNull()?:0.0 else g.metricValue(m,s,range).toDouble();val target=m.targetValue.toDouble();val top=(shownSeries+target).maxOrNull()?.coerceAtLeast(.001)?:1.0;Text("${fmt(displayed)} ${m.unit}",fontSize=28.sp,fontWeight=FontWeight.Bold);Text(if(frequency)"截至 $anchor · 最近 ${m.periodDays} 天次数 / 目标 ${m.targetValue}" else "初始 ${m.initialValue} · 目标 ${m.targetValue} ${m.unit}",fontSize=12.sp,color=t.sub);if(shownSeries.isEmpty()){Text("暂无观测记录",color=t.sub,fontSize=12.sp)}else{Canvas(Modifier.fillMaxWidth().height(130.dp)){
        fun y(v:Double)=size.height-(v/top*size.height).toFloat()
        drawLine(t.muted,Offset(0f,y(target)),Offset(size.width,y(target)),1.dp.toPx());val path=Path();shownSeries.forEachIndexed{i,v->val x=size.width*(i+.5f)/shownSeries.size;if(i==0)path.moveTo(x,y(v))else path.lineTo(x,y(v));drawCircle(t.chart.first(),3.dp.toPx(),Offset(x,y(v)))};drawPath(path,t.chart.first(),style=Stroke(2.dp.toPx()))}};Text("目标线 ${m.targetValue} ${m.unit} · ${p.size} 条观测${if(frequency)" · ${m.periodDays}天滚动窗口" else ""}",fontSize=11.sp,color=t.sub);var all by remember{mutableStateOf(false)};p.asReversed().take(if(all)p.size else 6).forEach{v->Text("${v.date}   ${fmt(v.value.toDouble())} ${m.unit}",fontSize=12.sp)};if(p.size>6)TextButton(onClick={all=!all}){Text(if(all)"收起" else "全部历史")}}
