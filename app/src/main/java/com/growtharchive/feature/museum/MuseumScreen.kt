package com.growtharchive.feature.museum

import android.webkit.*
import android.graphics.Color as AColor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.growtharchive.data.*
import com.growtharchive.design.LocalTheme
import com.growtharchive.domain.*
import com.growtharchive.feature.records.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class ExhibitPhoto(val record:Record,val asset:Asset){val id get()=record.id+":"+asset.id}
fun Snapshot.exhibit(review:Boolean=false):List<ExhibitPhoto> = records.filter{it.deletedAt==null&&if(review)it.reviewIncluded else it.galleryIncluded}.sortedWith(compareByDescending<Record>{it.localDate}.thenByDescending{it.createdAt}).flatMap{r->photos(r.id).map{ExhibitPhoto(r,it)}}

@Composable fun MuseumScreen(s:RecordsUiState,vm:RecordsViewModel,initial:String,close:()->Unit,switchTheme:()->Unit,openRecord:(String)->Unit){
    val t=LocalTheme.current;var tab by remember(initial){mutableStateOf(initial)};var mode by remember{mutableStateOf("回廊")};var selected by remember{mutableStateOf(emptySet<String>())};var filter by remember{mutableStateOf(false)};var photo by remember{mutableStateOf<ExhibitPhoto?>(null)};var a by remember{mutableStateOf<String?>(null)};var b by remember{mutableStateOf<String?>(null)};var pick by remember{mutableStateOf(0)};var year by remember{mutableStateOf(LocalDate.now().year)};val snap=s.snapshot
    val all=remember(snap){snap.exhibit()};val items=remember(all,selected,snap){if(selected.isEmpty())all else {val cats=snap.tree.descendants(selected);all.filter{it.record.categoryId in cats}}}
    var immersive by remember { mutableStateOf(false) }
    if (immersive) ImmersiveSystemBars()
    BackHandler { if (immersive) immersive = false else close() }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(if (immersive) 0.dp else 16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        if (!immersive) Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick=close){Text("‹ 返回")};Text("人生博物馆",style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f));IconButton(onClick=switchTheme){Icon(Icons.Outlined.Palette,"切换主题")}}
        if (!immersive) Segment(listOf("成长画廊","人生河流","年度回顾"),tab){tab=it}
        if(tab=="成长画廊"){
            if (!immersive) Segment(listOf("回廊","分类","作品对比"),mode){mode=it}
            if (!immersive) Row(verticalAlignment=Alignment.CenterVertically){Text("${items.size} 张作品",color=t.sub,modifier=Modifier.weight(1f));if(mode=="回廊" && items.isNotEmpty()) TextButton(onClick={immersive=true}){Text("沉浸观展")};OutlinedButton(onClick={filter=true}){Text(if(selected.isEmpty())"全部分类" else "${selected.size} 个分类")}}
            when(mode){
                "回廊"->Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(if(immersive) 0.dp else 18.dp))){if(items.isEmpty())Box(Modifier.fillMaxSize().background(t.soft),contentAlignment=Alignment.Center){Text("暂无展出照片") }else HallView(items,vm,t.id,photo!=null){photo=it}; if(immersive) FilledTonalButton(onClick={immersive=false},modifier=Modifier.align(Alignment.TopEnd).padding(8.dp)){Text("退出沉浸")}}
                "分类"->PhotoGrid(items,snap,vm,Modifier.weight(1f)){photo=it}
                else->{val left=all.firstOrNull{it.id==a};val right=all.firstOrNull{it.id==b};Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf(left,right).forEachIndexed{i,p->Panel(Modifier.weight(1f)){if(p!=null){AsyncImage(vm.file(p.asset.thumbPath),p.record.title,Modifier.fillMaxWidth().height(130.dp),contentScale=ContentScale.Fit);Text(p.record.title,maxLines=2);Text(p.record.localDate,fontSize=11.sp,color=t.sub)};OutlinedButton(onClick={pick=i+1}){Text(if(p==null)"选择作品" else "更换")}}}};if(left!=null&&right!=null){OutlinedButton(onClick={val x=a;a=b;b=x}){Text("交换位置")};var split by remember(a,b){mutableFloatStateOf(.5f)};Panel{Text("滑动叠加对比",fontWeight=FontWeight.Bold);BoxWithConstraints(Modifier.fillMaxWidth().height(250.dp).clip(RoundedCornerShape(10.dp))){val w=maxWidth;val density=androidx.compose.ui.platform.LocalDensity.current;AsyncImage(vm.file(right.asset.relativePath),right.record.title,Modifier.fillMaxSize(),contentScale=ContentScale.Fit);Box(Modifier.width(w*split).fillMaxHeight().clipToBounds()){AsyncImage(vm.file(left.asset.relativePath),left.record.title,Modifier.requiredWidth(w).fillMaxHeight().align(Alignment.CenterStart),contentScale=ContentScale.Fit)};Box(Modifier.offset{androidx.compose.ui.unit.IntOffset(with(density){(w*split).roundToPx()},0)}.width(2.dp).fillMaxHeight().background(Color.White))};Slider(split,{split=it})}}}}
            }
        }else if(tab=="人生河流"){River(snap,Modifier.weight(1f),openRecord)}else{
            val range=DateRange.year(LocalDate.of(year,1,1));val summary=remember(snap,year){snap.analysis().overview(range)};val review=remember(snap,year){snap.exhibit(true).filter{LocalDate.parse(it.record.localDate) in range}};val moments=snap.records.filter{it.deletedAt==null&&it.reviewIncluded&&LocalDate.parse(it.localDate) in range}
            Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick={year--}){Text("‹")};Text("$year 年",fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));TextButton(enabled=year<LocalDate.now().year,onClick={year++}){Text("›")}}
            LazyVerticalGrid(columns=GridCells.Fixed(2),modifier=Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                item(span={GridItemSpan(maxLineSpan)}) {
                    Panel {
                        Text("年度投入 · ${hoursText(summary.seconds)} h",style=MaterialTheme.typography.titleMedium)
                        Text("${summary.records} 条记录 · ${summary.days} 个活跃日 · ${moments.size} 条可回顾",color=t.sub)
                    }
                }
                items(review,key={it.id}){p->PhotoTile(p,vm){photo=p}};items(moments.filter{snap.photos(it.id).isEmpty()},key={"r"+it.id}){r->Panel(Modifier.clickable{openRecord(r.id)}){Text(r.title,fontWeight=FontWeight.Bold);Text(r.localDate,fontSize=11.sp);Text(r.body,maxLines=3)}}}
        }
    }
    if(filter)AlertDialog(onDismissRequest={filter=false},title={Text("展出分类")},text={Column(Modifier.verticalScroll(rememberScrollState())){TextButton(onClick={selected=emptySet()}){Text("全部")};snap.categories.forEach{c->Row(verticalAlignment=Alignment.CenterVertically){Checkbox(c.id in selected,{v->selected=if(v)selected+c.id else selected-c.id});Text(snap.tree.path(c.id))}}}},confirmButton={TextButton(onClick={filter=false}){Text("完成")}})
    if(pick>0)Dialog(onDismissRequest={pick=0},properties=DialogProperties(usePlatformDefaultWidth=false)){Surface(Modifier.fillMaxSize().padding(12.dp),color=t.bg){Column(Modifier.padding(12.dp)){Row(verticalAlignment=Alignment.CenterVertically){Text("选择作品",modifier=Modifier.weight(1f));TextButton(onClick={pick=0}){Text("取消")}};PhotoGrid(all.filter{it.id!=(if(pick==1)b else a)},snap,vm,Modifier.weight(1f)){p->if(pick==1)a=p.id else b=p.id;pick=0}}}}
    photo?.let{p->Dialog(onDismissRequest={photo=null},properties=DialogProperties(usePlatformDefaultWidth=false)){Surface(Modifier.fillMaxSize().padding(10.dp),color=t.bg){Column(Modifier.padding(12.dp)){Row(verticalAlignment=Alignment.CenterVertically){Text(p.record.title,modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold);TextButton(onClick={photo=null}){Text("关闭")}};AsyncImage(vm.file(p.asset.relativePath),p.record.title,Modifier.weight(1f).fillMaxWidth(),contentScale=ContentScale.Fit);Text("${p.record.localDate} · ${snap.tree.path(p.record.categoryId)}");Button(onClick={photo=null;openRecord(p.record.id)},modifier=Modifier.fillMaxWidth()){Text("查看原始记录")}}}}}
}
@Suppress("DEPRECATION")
@Composable private fun ImmersiveSystemBars() {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        val controller = androidx.core.view.ViewCompat.getWindowInsetsController(view)
        val bars = androidx.core.view.WindowInsetsCompat.Type.systemBars()
        val previousBehavior = controller?.systemBarsBehavior
        controller?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(bars)
        onDispose {
            controller?.show(bars)
            if (previousBehavior != null) controller.systemBarsBehavior = previousBehavior
        }
    }
}

@Composable private fun PhotoTile(p:ExhibitPhoto,vm:RecordsViewModel,click:()->Unit){Panel(Modifier.clickable(onClick=click)){AsyncImage(vm.file(p.asset.thumbPath),p.record.title,Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(8.dp)),contentScale=ContentScale.Crop);Text(p.record.title,maxLines=2,fontWeight=FontWeight.Medium);Text(p.record.localDate,fontSize=11.sp,color=LocalTheme.current.sub)}}
@Composable private fun PhotoGrid(items:List<ExhibitPhoto>,snap:Snapshot,vm:RecordsViewModel,modifier:Modifier,click:(ExhibitPhoto)->Unit){if(items.isEmpty()){Box(modifier.fillMaxWidth(),contentAlignment=Alignment.Center){Text("暂无作品")};return};LazyVerticalGrid(columns=GridCells.Fixed(2),modifier=modifier,horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){items.groupBy{it.record.categoryId}.forEach{(cat,photos)->item(span={GridItemSpan(maxLineSpan)}){Text("${snap.tree.path(cat)} · ${photos.size} 张",fontWeight=FontWeight.Bold,modifier=Modifier.padding(vertical=6.dp))};items(photos,key={it.id}){p->PhotoTile(p,vm){click(p)}}}}}
@Composable
private fun HallView(
    photos: List<ExhibitPhoto>, vm: RecordsViewModel, theme: String, showingPhoto: Boolean,
    click: (ExhibitPhoto) -> Unit
) {
    val context = LocalContext.current
    val textZoom = (androidx.compose.ui.platform.LocalDensity.current.fontScale * 100).toInt()
    val owner = LocalLifecycleOwner.current
    val callback by rememberUpdatedState(click)
    var started by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            started = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val script by rememberUpdatedState(
        "window.archiveHall?.theme(${JSONObject.quote(theme)});window.archiveHall?.pause(${!started || showingPhoto});"
    )

    key(photos) {
        val byIndex = remember(photos) { photos.withIndex().associate { it.index.toString() to it.value } }
        AndroidView(
            factory = {
                WebView(context).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    val items = JSONArray()
                    byIndex.forEach { (id, photo) ->
                        items.put(JSONObject().put("id", id).put("src", "https://archive.local/photo/$id").put("title", photo.record.title))
                    }
                    val payload = JSONObject().put("theme", theme).put("items", items).toString()
                        .replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026")
                    val html = context.assets.open("museum/hall.html").bufferedReader().use { it.readText() }
                        .replace("__HALL_INPUT__", payload).toByteArray(Charsets.UTF_8)
                    setBackgroundColor(AColor.TRANSPARENT)
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            view.evaluateJavascript(script, null)
                        }

                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                            val url = request.url
                            val local = request.method == "GET" && url.scheme == "https" && url.host == "archive.local" && url.port == -1
                            if (local && request.isForMainFrame && url.path == "/hall") {
                                return WebResourceResponse("text/html", "UTF-8", html.inputStream())
                            }
                            val item = if (local && !request.isForMainFrame &&
                                url.pathSegments.size == 2 && url.pathSegments[0] == "photo"
                            ) byIndex[url.pathSegments[1]] else null
                            if (item != null) {
                                try {
                                    return WebResourceResponse("image/webp", null, vm.file(item.asset.thumbPath).inputStream())
                                } catch (_: java.io.IOException) {
                                    // A missing thumbnail remains an empty frame.
                                }
                            }
                            return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArray(0).inputStream())
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val url = request.url
                            if (request.isForMainFrame && url.scheme == "https" && url.host == "archive.local" &&
                                url.pathSegments.size == 2 && url.pathSegments[0] == "open"
                            ) byIndex[url.pathSegments[1]]?.let { callback(it) }
                            return true
                        }
                    }
                    doOnLayout { loadUrl("https://archive.local/hall") }
                }
            },
            modifier = Modifier.fillMaxSize(),
            onReset = null,
            onRelease = { view -> view.stopLoading(); view.onPause(); view.destroy() },
            update = { view ->
                if (view.settings.textZoom != textZoom) view.settings.textZoom = textZoom
                if (started) view.onResume() else view.onPause()
                view.evaluateJavascript(script, null)
            }
        )
    }
}
@Composable private fun River(snap:Snapshot,modifier:Modifier,openRecord:(String)->Unit){val t=LocalTheme.current;var period by remember{mutableStateOf("本月")};var cats by remember{mutableStateOf(emptySet<String>())};var index by remember{mutableIntStateOf(-1)};val report by produceState<Pair<ActivityAnalysis,List<TimeBucket>>?>(null,snap,period,cats){value=withContext(Dispatchers.Default){val a=snap.analysis(cats);a to a.trend(trendRanges(analysisRange(period,LocalDate.now()),a.facts.map{it.date}+snap.records.filter{it.deletedAt==null}.map{LocalDate.parse(it.localDate)}))}};val r=report
    Column(modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){Segment(listOf("本周","本月","本年","全部"),period){period=it;index=-1};Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){FilterChip(cats.isEmpty(),{cats=emptySet()},{Text("全部")});snap.categories.forEach{c->FilterChip(c.id in cats,{cats=if(c.id in cats)cats-c.id else cats+c.id},{Text(c.name)})}};if(r==null){LinearProgressIndicator(Modifier.fillMaxWidth());return@Column};val (analysis,buckets)=r;val groups=analysis.groups;val colors=groups.map{Color(snap.categories.first{c->c.id==it}.color)};val bands=remember(buckets,groups){streamBands(buckets.map{it.values},groups.size)};Panel{Text("${hoursText(buckets.sumOf{it.values.sum()})} 小时",fontSize=30.sp,fontWeight=FontWeight.Bold);if(buckets.isEmpty()){Text("暂无投入记录");return@Panel};val activeIndex=(if(index in buckets.indices)index else buckets.indexOfLast{it.values.sum()>0}.takeIf{it>=0}?:buckets.lastIndex).coerceIn(buckets.indices);Canvas(Modifier.fillMaxWidth().height(196.dp).clip(RoundedCornerShape(14.dp)).background(t.soft).pointerInput(buckets){detectTapGestures{p->index=kotlin.math.round((p.x-6.dp.toPx())/(size.width-12.dp.toPx()).coerceAtLeast(1f)*(buckets.size-1)).toInt().coerceIn(buckets.indices)}}){val n=buckets.size;fun x(i:Int):Float {val inset=6.dp.toPx();return if(n==1)size.width/2 else inset+(size.width-2*inset)*i/(n-1)}
fun y(v:Double):Float {return ((.08 + .84*v)*size.height).toFloat()}
drawLine(t.line,Offset(0f,size.height/2f),Offset(size.width,size.height/2f),1.dp.toPx());bands.forEachIndexed{j,band->if(n==1){drawRect(colors[j],Offset(0f,y(band.lower[0])),androidx.compose.ui.geometry.Size(size.width,y(band.upper[0])-y(band.lower[0])))}else{val p=Path();p.moveTo(x(0),y(band.lower[0]));for(i in 1 until n){val mid=(x(i-1)+x(i))/2;p.cubicTo(mid,y(band.lower[i-1]),mid,y(band.lower[i]),x(i),y(band.lower[i]))};p.lineTo(x(n-1),y(band.upper[n-1]));for(i in n-2 downTo 0){val mid=(x(i+1)+x(i))/2;p.cubicTo(mid,y(band.upper[i+1]),mid,y(band.upper[i]),x(i),y(band.upper[i]))};p.close();drawPath(p,androidx.compose.ui.graphics.Brush.verticalGradient(listOf(colors[j].copy(alpha=.54f),colors[j],colors[j].copy(alpha=.70f))))}};val node=Offset(x(activeIndex),size.height/2);drawLine(t.sub.copy(alpha=.65f),Offset(x(activeIndex),0f),Offset(x(activeIndex),size.height),1.dp.toPx());drawCircle(t.paper,5.dp.toPx(),node);drawCircle(t.emphasis,3.dp.toPx(),node)};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){listOf(0,buckets.lastIndex/2,buckets.lastIndex).distinct().forEach{i->Text(buckets[i].label,fontSize=11.sp,color=t.sub)}};Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){buckets.forEachIndexed{i,b->FilterChip(selected=i==activeIndex,onClick={index=i},label={Text(b.label,fontSize=11.sp)})}};val bucket=buckets[activeIndex];Text("${bucket.label} · ${hoursText(bucket.values.sum())} h",fontWeight=FontWeight.Bold);groups.forEachIndexed{i,id->Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(10.dp).background(colors[i]));Text(snap.tree.path(id),Modifier.weight(1f).padding(start=8.dp));Text("${hoursText(bucket.values[i])}h")}};val ids=analysis.facts.filter{it.date in bucket.range}.map{it.recordId}.toSet();snap.records.filter{it.deletedAt==null&&(it.id in ids||LocalDate.parse(it.localDate) in bucket.range&&analysis.owner(it.categoryId)!=null)}.forEach{record->TextButton(onClick={openRecord(record.id)}){Text(record.title)}}}}
}
