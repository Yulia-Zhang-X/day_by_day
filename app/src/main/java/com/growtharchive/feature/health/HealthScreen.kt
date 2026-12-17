package com.growtharchive.feature.health

import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.growtharchive.data.*
import com.growtharchive.data.HealthSection.*
import com.growtharchive.design.LocalTheme
import com.growtharchive.feature.records.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale

private val meals = listOf(Breakfast, Lunch, Dinner, Snack)
private val other = listOf(Metrics, Feeling, Medication, Cycle, Note)
private val moods = listOf("很低落", "低落", "平静", "愉快", "很好")
private val energy = listOf("很低", "偏低", "一般", "充足", "很好")
private val quality = listOf("很差", "较差", "一般", "较好", "很好")
private fun number(value: Double) = String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')

private enum class Trend(val title: String, val unit: String, val section: HealthSection?, val field: Int = 0) {
    SleepHours("睡眠", "h", Sleep, 2),
    MoodLevel("心情", "/5", Mood),
    EnergyLevel("精力", "/5", Energy),
    WaterMl("饮水", "ml", Water),
    Weight("体重", "kg", Metrics),
    Sport("运动", "min", null);

    fun value(day: Map<HealthSection, HealthEntry>, movement: Long?): Double? {
        if (section == null) return movement?.div(60.0)
        val raw = day[section]?.values()?.get(section.fields[field])?.toDoubleOrNull() ?: return null
        return if (this == SleepHours) raw / 60 else raw
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HealthScreen(s: RecordsUiState, vm: RecordsViewModel, openJournal: () -> Unit) {
    val theme = LocalTheme.current
    val entries by vm.health.entries.collectAsStateWithLifecycle(initialValue = emptyList())
    val exercise = remember(s.snapshot) { s.snapshot.dailyExercise() }
    val byDate = remember(entries) {
        entries.groupBy { it.localDate }.mapValues { day -> day.value.associateBy { HealthSection.valueOf(it.section) } }
    }
    val history = remember(byDate, exercise) { (byDate.keys + exercise.keys).sortedDescending() }
    var dateText by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var page by rememberSaveable { mutableStateOf("概览") }
    var trend by rememberSaveable { mutableStateOf(Trend.SleepHours) }
    var days by rememberSaveable { mutableIntStateOf(7) }
    var editing by rememberSaveable { mutableStateOf<HealthSection?>(null) }
    var goal by rememberSaveable { mutableStateOf(false) }
    var cite by rememberSaveable { mutableStateOf(false) }
    var quickPick by rememberSaveable { mutableStateOf(false) }
    var datePickerOpen by remember { mutableStateOf(false) }
    val selected = byDate[dateText].orEmpty()
    val date = LocalDate.parse(dateText)
    val periodStarts = remember(entries) {
        entries.filter { it.section == Cycle.name && it.values()["经期标记"] == "开始" }
            .map { LocalDate.parse(it.localDate) }
    }
    val predictionDate = minOf(date, LocalDate.now())
    val estimate = remember(periodStarts, predictionDate) { nextPeriodStart(periodStarts, predictionDate) }
    val periodHint = when {
        estimate == null -> "记录两次开始日期后可估算下次经期"
        estimate < predictionDate -> "上次估算为 $estimate，可补记实际开始日"
        else -> "下次开始约 $estimate（按个人记录估算）"
    }
    val sport = exercise[dateText]
    val target = s.prefs?.waterTarget
    val water = selected[Water]?.values()?.get(Water.fields[0])?.toIntOrNull()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportHealth(uri, healthCsv(history, byDate, exercise))
    }
    fun show(day: String) { dateText = day; page = "概览" }
    val weekDates = remember(dateText) { List(7) { date.minusDays((6 - it).toLong()).toString() } }
    fun spark(t: Trend): List<Double?> = weekDates.map { t.value(byDate[it].orEmpty(), exercise[it]) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Segment(listOf("概览", "趋势", "历史"), page, compact = true) { page = it }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        onClick = { dateText = date.minusDays(1).toString() },
                        shape = RoundedCornerShape(10.dp),
                        color = theme.paper,
                        border = BorderStroke(1.dp, theme.line),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "上一天", tint = theme.sub, modifier = Modifier.size(18.dp))
                        }
                    }
                    Row(
                        Modifier.clip(RoundedCornerShape(10.dp)).clickable { datePickerOpen = true }.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(dateText.replace('-', '/'), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = theme.ink)
                        Icon(Icons.Outlined.DateRange, null, tint = theme.sub, modifier = Modifier.size(17.dp))
                    }
                    Surface(
                        onClick = { dateText = date.plusDays(1).toString() },
                        shape = RoundedCornerShape(10.dp),
                        color = theme.paper,
                        border = BorderStroke(1.dp, theme.line),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "下一天", tint = theme.sub, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        when (page) {
            "概览" -> {
                item {
                    val fg = if (theme.id == "dark") theme.bg else Color.White
                    val count = selected.size + if ((sport ?: 0L) > 0L) 1 else 0
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.Transparent,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            Modifier.background(Brush.horizontalGradient(listOf(theme.emphasis, theme.accent))).padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("DAILY WELLBEING", fontSize = 10.sp, letterSpacing = 1.sp, color = fg.copy(alpha = 0.78f))
                                    Text("照顾好自己", style = MaterialTheme.typography.titleLarge, color = fg)
                                    Text("身体与生活的每一点变化", fontSize = 12.sp, color = fg.copy(alpha = 0.85f))
                                }
                                Box(
                                    Modifier.size(56.dp).clip(CircleShape).background(fg.copy(alpha = 0.14f))
                                        .border(1.dp, fg.copy(alpha = 0.25f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.FavoriteBorder, null, tint = fg, modifier = Modifier.size(26.dp))
                                }
                            }
                            HorizontalDivider(color = fg.copy(alpha = 0.22f))
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("$count 项已记录", color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Surface(
                                    onClick = { quickPick = true },
                                    shape = RoundedCornerShape(10.dp),
                                    color = theme.paper
                                ) {
                                    Text(
                                        "添加记录 +",
                                        Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = theme.ink
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    val sleepVals = selected[Sleep]?.values().orEmpty()
                    val sleepHoursNum = sleepVals[Sleep.fields[2]]?.toDoubleOrNull()?.let { number(it / 60.0) }
                    val sleepSpan = remember(sleepVals) {
                        val s0 = sleepVals[Sleep.fields[0]]?.takeIf { it.length >= 16 }?.substring(11, 16)
                        val s1 = sleepVals[Sleep.fields[1]]?.takeIf { it.length >= 16 }?.substring(11, 16)
                        if (s0 != null && s1 != null) "$s0 — $s1" else "记录作息与质量"
                    }
                    val moodNum = selected[Mood]?.values()?.get(Mood.fields[0])?.toIntOrNull()
                    val moodNote = moodNum?.let { moods.getOrNull(it - 1) } ?: "今日心情评分"
                    val energyNum = selected[Energy]?.values()?.get(Energy.fields[0])?.toIntOrNull()
                    val energyNote = energyNum?.let { energy.getOrNull(it - 1) } ?: "主观精力评分"
                    val sportMins = sport?.let { number(it / 60.0) } ?: "0"

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            HealthMetricCard(
                                title = "睡眠",
                                value = sleepHoursNum ?: "—",
                                unit = if (sleepHoursNum != null) "小时" else "",
                                note = sleepSpan,
                                icon = Icons.Outlined.Bedtime,
                                iconColor = theme.chart.getOrElse(2) { theme.accent },
                                sparkValues = spark(Trend.SleepHours),
                                modifier = Modifier.weight(1f)
                            ) { editing = Sleep }
                            HealthMetricCard(
                                title = "心情",
                                value = moodNum?.toString() ?: "—",
                                unit = if (moodNum != null) "/ 5" else "",
                                note = moodNote,
                                icon = Icons.Outlined.Mood,
                                iconColor = theme.chart.getOrElse(1) { theme.accent },
                                sparkValues = spark(Trend.MoodLevel),
                                modifier = Modifier.weight(1f)
                            ) { editing = Mood }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            HealthMetricCard(
                                title = "精力",
                                value = energyNum?.toString() ?: "—",
                                unit = if (energyNum != null) "/ 5" else "",
                                note = energyNote,
                                icon = Icons.Outlined.WbSunny,
                                iconColor = theme.chart.getOrElse(3) { theme.accent },
                                sparkValues = spark(Trend.EnergyLevel),
                                modifier = Modifier.weight(1f)
                            ) { editing = Energy }
                            HealthMetricCard(
                                title = "运动",
                                value = sportMins,
                                unit = "分钟",
                                note = "来自成长记录",
                                icon = Icons.AutoMirrored.Outlined.DirectionsRun,
                                iconColor = theme.chart.getOrElse(4) { theme.accent },
                                sparkValues = spark(Trend.Sport),
                                modifier = Modifier.weight(1f)
                            ) {
                                val category = s.snapshot.categories.firstOrNull { it.name == "运动" && it.archivedAt == null }
                                if (category == null) vm.report("请先在设置中启用运动分类")
                                else vm.start(date = date, categoryId = category.id, launchEntry = "运动记录")
                            }
                        }
                    }
                }
                item {
                    val waterGoal = target ?: 1800
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(theme.soft),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.WaterDrop, null, tint = theme.chart.getOrElse(2) { theme.accent }, modifier = Modifier.size(19.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text("饮水", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    if (water != null) "已饮 $water ml · 目标 $waterGoal ml"
                                    else if (target != null) "每日目标 $target ml" else "未设置饮水目标",
                                    fontSize = 12.sp,
                                    color = theme.sub
                                )
                            }
                            OutlinedButton(
                                onClick = { editing = Water },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                            ) { Text("编辑", fontSize = 12.sp) }
                        }
                        if (waterGoal > 0) {
                            LinearProgressIndicator(
                                progress = { ((water ?: 0).toFloat() / waterGoal).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)),
                                color = theme.chart.getOrElse(2) { theme.accent },
                                trackColor = theme.soft
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(150, 250, 500).forEach { amount ->
                                Chip("+$amount ml", false) {
                                    if (!s.busy) vm.action { vm.health.addWater(dateText, amount) }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { goal = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text("饮水目标", fontSize = 12.sp)
                            }
                        }
                    }
                }
                item {
                    Text("饮食", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Panel {
                        meals.forEachIndexed { idx, section ->
                            val logged = selected[section]?.values()?.values?.firstOrNull().orEmpty()
                            if (idx > 0) HorizontalDivider(color = theme.line.copy(alpha = 0.55f))
                            Row(
                                Modifier.fillMaxWidth().clickable { editing = section }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(theme.soft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(String.format(Locale.ROOT, "%02d", idx + 1), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = theme.emphasis)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(section.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = theme.ink)
                                    Text(
                                        logged.ifBlank { "添加记录" },
                                        fontSize = 12.sp,
                                        color = if (logged.isBlank()) theme.muted else theme.sub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    if (logged.isBlank()) Icons.Outlined.Add else Icons.Outlined.ChevronRight,
                                    null,
                                    tint = theme.muted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                item {
                    Text("身体与日常", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    val bodyTitles = mapOf(
                        Metrics to "体重与身体指标",
                        Feeling to "身体感受",
                        Medication to "用药 / 补剂",
                        Cycle to "经期记录",
                        Note to "健康随记"
                    )
                    val bodyPlaceholders = mapOf(
                        Metrics to "记录体重、心率、体温",
                        Feeling to "记录不适、疲劳等感受",
                        Medication to "按需记录用药或补剂",
                        Cycle to periodHint,
                        Note to "记录日常健康备忘"
                    )
                    val bodyIcons = mapOf(
                        Metrics to Icons.Outlined.Scale,
                        Feeling to Icons.Outlined.MonitorHeart,
                        Medication to Icons.Outlined.Medication,
                        Cycle to Icons.Outlined.Autorenew,
                        Note to Icons.Outlined.Description
                    )
                    Panel {
                        other.forEachIndexed { idx, section ->
                            if (idx > 0) HorizontalDivider(color = theme.line.copy(alpha = 0.55f))
                            val logged = if (section == Metrics) {
                                val vals = selected[section]?.values().orEmpty()
                                listOfNotNull(
                                    vals[section.fields[0]]?.let { "$it kg" },
                                    vals[section.fields[1]]?.let { "心率 $it" },
                                    vals[section.fields[2]]?.let { "$it ℃" }
                                ).joinToString(" · ")
                            } else {
                                section.fields.mapNotNull { selected[section]?.values()?.get(it) }.joinToString(" · ")
                            }
                            SettingIconRow(
                                icon = bodyIcons[section] ?: Icons.Outlined.Description,
                                iconBg = theme.soft,
                                iconTint = theme.chart.getOrElse(idx % theme.chart.size) { theme.accent },
                                title = bodyTitles[section] ?: section.title,
                                subtitle = if (section == Cycle && logged.isNotBlank()) "$logged · $periodHint" else logged.ifBlank { bodyPlaceholders[section].orEmpty() }
                            ) { editing = section }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = !s.busy && (selected.isNotEmpty() || sport != null),
                        onClick = { cite = true },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Outlined.Book, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("引用到日记", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            "趋势" -> {
                item {
                    Segment(listOf("近7天", "近30天"), "近${days}天", compact = true) { days = if (it == "近7天") 7 else 30 }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Trend.entries.forEach { metric -> FilterChip(metric == trend, { trend = metric }, { Text(metric.title) }) }
                    }
                    val dates = List(days) { date.minusDays((days - it - 1).toLong()).toString() }
                    val values = dates.map { trend.value(byDate[it].orEmpty(), exercise[it]) }
                    val known = values.filterNotNull()
                    Panel {
                        Text(trend.title + " · " + trend.unit, style = MaterialTheme.typography.titleMedium)
                        Text(if (known.isEmpty()) "暂无记录" else "平均 ${number(known.average())} · 最近 ${number(known.last())} · ${known.size} 天")
                        TrendChart(values, trend) { show(dates[it]) }
                        Text("${dates.first()} — ${dates.last()}", color = theme.sub)
                    }
                    Panel {
                        Text("心情日历", style = MaterialTheme.typography.titleMedium)
                        dates.chunked(7).forEach { week ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                week.forEach { day ->
                                    val mood = byDate[day]?.get(Mood)
                                    Surface(onClick = { show(day) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        color = if (mood == null) theme.paper else theme.soft, shape = MaterialTheme.shapes.small) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(day.takeLast(2))
                                            Text(mood?.values()?.get(Mood.fields[0]) ?: "—", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    Panel {
                        Text("经期概览", style = MaterialTheme.typography.titleMedium)
                        Text(periodHint, color = theme.sub)
                        val cycle = dates.mapNotNull { day -> byDate[day]?.get(Cycle) }
                        if (cycle.isEmpty()) Text("暂无记录")
                        cycle.asReversed().forEach { entry -> SettingRow(entry.localDate, entry.values().values.joinToString(" · ")) { show(entry.localDate) } }
                    }
                }
            }
            else -> {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${history.size} 天健康记录", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(enabled = history.isNotEmpty(), onClick = { export.launch("成长档案-健康记录.csv") }) { Text("导出 CSV") }
                    }
                    TextButton(onClick = { show(dateText) }) { Text("补录 $dateText") }
                }
                items(history, key = { it }) { day ->
                    Panel { SettingRow(day, summary(day, byDate[day].orEmpty(), exercise[day]).lineSequence().drop(1).joinToString(" · ")) { show(day) } }
                }
            }
        }
    }

    if (datePickerOpen) {
        val start = runCatching { date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
        val picker = rememberDatePickerState(initialSelectedDateMillis = start)
        DatePickerDialog(
            onDismissRequest = { datePickerOpen = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let {
                        dateText = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    }
                    datePickerOpen = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { datePickerOpen = false }) { Text("取消") } }
        ) { DatePicker(picker) }
    }
    if (quickPick) {
        ModalBottomSheet(onDismissRequest = { quickPick = false }, containerColor = theme.paper) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("选择健康记录项", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HealthSection.entries.forEach { sec ->
                        Chip(sec.title, selected.containsKey(sec)) {
                            quickPick = false
                            editing = sec
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
    editing?.let { section ->
        val latestPrevious = remember(entries, section, dateText) {
            entries.filter { it.section == section.name && it.localDate < dateText }.maxByOrNull { it.localDate }
                ?: entries.filter { it.section == section.name && it.localDate != dateText }.maxByOrNull { it.localDate }
        }
        val recentPresets = remember(entries, section) {
            entries.filter { it.section == section.name }
                .mapNotNull { it.values()[section.fields.first()]?.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .take(4)
        }
        HealthEditor(
            date = date,
            section = section,
            entry = selected[section],
            inherited = if (section != Cycle && selected[section] == null) latestPrevious else null,
            recentPresets = recentPresets,
            busy = s.busy,
            close = { editing = null },
            onOpenGoal = if (section == Water) { { editing = null; goal = true } } else null
        ) { entry ->
            vm.action { if (entry == null) vm.health.delete(dateText, section) else vm.health.save(entry) }
            editing = null
        }
    }
    if (goal) {
        var text by rememberSaveable { mutableStateOf(target?.toString().orEmpty()) }
        val ml = text.toIntOrNull()
        AlertDialog(onDismissRequest = { goal = false }, title = { Text("饮水目标") },
            text = { OutlinedTextField(text, { text = it }, label = { Text("每日目标（ml）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
            dismissButton = { TextButton(enabled = !s.busy, onClick = { vm.waterTarget(null); goal = false }) { Text("关闭目标") } },
            confirmButton = { TextButton(enabled = !s.busy && ml in 1..100000, onClick = { vm.waterTarget(ml); goal = false }) { Text("保存") } })
    }
    if (cite) {
        val journals = s.snapshot.journals.journals.filter { it.state == "SAVED" }.sortedByDescending { it.localDate }
        var choice by rememberSaveable { mutableStateOf("新建日记") }
        val options = journals.associateBy { "${it.localDate} · ${it.title.ifBlank { it.kind }} · ${it.id.take(8)}" }
        val preview = summary(dateText, selected, sport)
        AlertDialog(onDismissRequest = { cite = false }, title = { Text("引用到日记") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ChoiceField("目标日记", choice, listOf("新建日记") + options.keys) { choice = it }
                    Text(preview)
                }
            },
            confirmButton = { TextButton(enabled = !s.busy, onClick = { vm.citeHealth(options[choice]?.id, dateText, preview); cite = false; openJournal() }) { Text("确认引用") } },
            dismissButton = { TextButton(onClick = { cite = false }) { Text("取消") } })
    }
}

@Composable
private fun HealthMetricCard(
    title: String,
    value: String,
    unit: String,
    note: String,
    icon: ImageVector,
    iconColor: Color,
    sparkValues: List<Double?>,
    modifier: Modifier = Modifier,
    click: () -> Unit
) {
    val t = LocalTheme.current
    Surface(
        onClick = click,
        modifier = modifier,
        color = t.paper,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, t.line)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(t.soft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, null, tint = iconColor, modifier = Modifier.size(18.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MiniSparkline(sparkValues, iconColor, Modifier.width(42.dp).height(18.dp))
                    Icon(Icons.Outlined.ChevronRight, null, tint = t.muted, modifier = Modifier.size(16.dp))
                }
            }
            Text(title, fontSize = 13.sp, color = t.sub)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = t.ink)
                if (unit.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text(unit, fontSize = 12.sp, color = t.sub, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
            Text(note, fontSize = 11.sp, color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MiniSparkline(values: List<Double?>, color: Color, modifier: Modifier = Modifier) {
    val t = LocalTheme.current
    Canvas(modifier) {
        val points = values.mapIndexedNotNull { i, v -> v?.let { i to it } }
        if (points.size < 2) {
            drawLine(
                t.line,
                Offset(0f, size.height * 0.6f),
                Offset(size.width, size.height * 0.6f),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            return@Canvas
        }
        val min = points.minOf { it.second }
        val max = points.maxOf { it.second }
        val span = (max - min).takeIf { it > 0.0001 } ?: 1.0
        val pad = 2.dp.toPx()
        val path = Path()
        points.forEachIndexed { idx, (slot, v) ->
            val x = pad + slot * (size.width - pad * 2) / (values.size - 1).coerceAtLeast(1)
            val y = size.height - pad - ((v - min) / span * (size.height - pad * 2)).toFloat()
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
    }
}

private fun initialInheritedValues(date: LocalDate, section: HealthSection, entry: HealthEntry?, inherited: HealthEntry?): Map<String, String> {
    if (entry != null) return entry.values() - "zone"
    val src = inherited?.values()?.minus("zone").orEmpty()
    if (src.isEmpty()) return emptyMap()
    if (section != Sleep) return src
    val out = src.toMutableMap()
    val s0 = runCatching { src[Sleep.fields[0]]?.let(LocalDateTime::parse) }.getOrNull()
    val s1 = runCatching { src[Sleep.fields[1]]?.let(LocalDateTime::parse) }.getOrNull()
    if (s0 != null && s1 != null) {
        val gapDays = ChronoUnit.DAYS.between(s0.toLocalDate(), s1.toLocalDate()).coerceIn(0, 1)
        out[Sleep.fields[0]] = date.minusDays(gapDays).atTime(s0.toLocalTime()).toString()
        out[Sleep.fields[1]] = date.atTime(s1.toLocalTime()).toString()
        out.remove(Sleep.fields[2])
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun HealthEditor(
    date: LocalDate,
    section: HealthSection,
    entry: HealthEntry?,
    inherited: HealthEntry?,
    recentPresets: List<String>,
    busy: Boolean,
    close: () -> Unit,
    onOpenGoal: (() -> Unit)? = null,
    save: (HealthEntry?) -> Unit
) {
    val t = LocalTheme.current
    val initial = remember(entry, inherited, section, date) {
        initialInheritedValues(date, section, entry, inherited)
    }
    val values = remember(entry, inherited, section, date) {
        mutableStateMapOf<String, String>().apply { putAll(initial) }
    }
    var usedInherited by remember(entry, inherited, section, date) {
        mutableStateOf(entry == null && initial.isNotEmpty())
    }
    var error by rememberSaveable { mutableStateOf("") }
    var delete by rememberSaveable { mutableStateOf(false) }
    val labels = when (section) { Mood -> moods; Energy -> energy; Sleep -> quality; else -> emptyList() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = close, sheetState = sheetState, containerColor = t.paper) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = close) { Text("取消", color = t.sub) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(section.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(date.toString().replace('-', '/'), fontSize = 11.sp, color = t.sub)
                }
                Button(
                    enabled = !busy,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    onClick = {
                        runCatching {
                            if (section == Cycle && values["经期标记"] != null) {
                                require(date <= LocalDate.now()) { "请在实际发生的日期标记经期" }
                            }
                            section.entry(
                                date.toString(),
                                values,
                                entry?.values()?.get("zone")?.let(java.time.ZoneId::of) ?: java.time.ZoneId.systemDefault()
                            )
                        }.onSuccess { save(it) }.onFailure { error = it.message ?: "请检查输入" }
                    }
                ) { Text("保存") }
            }

            if (usedInherited && inherited != null) {
                Surface(shape = RoundedCornerShape(12.dp), color = t.soft.copy(alpha = 0.7f)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.History, null, tint = t.emphasis, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "已继承 ${inherited.localDate.replace('-', '/')} 的记录，可直接保存或微调",
                            fontSize = 12.sp,
                            color = t.emphasis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { values.clear(); usedInherited = false; error = "" },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text("清空", fontSize = 12.sp) }
                    }
                }
            }

            if (section == Sleep) {
                val context = LocalContext.current
                val startKey = section.fields[0]
                val endKey = section.fields[1]
                val startDt = runCatching { values[startKey]?.takeIf { it.isNotEmpty() }?.let(LocalDateTime::parse) }.getOrNull()
                    ?: date.minusDays(1).atTime(23, 0)
                val endDt = runCatching { values[endKey]?.takeIf { it.isNotEmpty() }?.let(LocalDateTime::parse) }.getOrNull()
                    ?: date.atTime(7, 0)
                if (values[startKey].isNullOrEmpty()) values[startKey] = startDt.toString()
                if (values[endKey].isNullOrEmpty()) values[endKey] = endDt.toString()
                val sleepZone = entry?.values()?.get("zone")?.let(java.time.ZoneId::of) ?: java.time.ZoneId.systemDefault()
                val previewMins = runCatching {
                    java.time.Duration.between(
                        startDt.atZone(sleepZone),
                        endDt.atZone(sleepZone)
                    ).toMinutes()
                }.getOrDefault(0L)
                Panel {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            onClick = {
                                TimePickerDialog(context, { _, h, m ->
                                    values[startKey] = bedtimeForWake(endDt, LocalTime.of(h, m)).toString()
                                    values.remove(section.fields[2])
                                }, startDt.hour, startDt.minute, true).show()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = t.bg,
                            border = BorderStroke(1.dp, t.line)
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("入睡时间", fontSize = 11.sp, color = t.sub)
                                Text(String.format(Locale.ROOT, "%02d:%02d", startDt.hour, startDt.minute), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    if (startDt.toLocalDate() == date) "起床当天 · 切换" else "起床前一天 · 切换",
                                    fontSize = 11.sp,
                                    color = t.accent,
                                    modifier = Modifier.clickable {
                                        val nextDate = if (startDt.toLocalDate() == date) date.minusDays(1) else date
                                        values[startKey] = nextDate.atTime(startDt.toLocalTime()).toString()
                                        values.remove(section.fields[2])
                                    }
                                )
                            }
                        }
                        Surface(
                            onClick = {
                                TimePickerDialog(context, { _, h, m ->
                                    val wake = date.atTime(h, m)
                                    values[endKey] = wake.toString()
                                    values[startKey] = bedtimeForWake(wake, startDt.toLocalTime()).toString()
                                    values.remove(section.fields[2])
                                }, endDt.hour, endDt.minute, true).show()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = t.bg,
                            border = BorderStroke(1.dp, t.line)
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("起床时间", fontSize = 11.sp, color = t.sub)
                                Text(String.format(Locale.ROOT, "%02d:%02d", endDt.hour, endDt.minute), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Text("${date}（起床当天）", fontSize = 11.sp, color = t.muted)
                            }
                        }
                    }
                    if (previewMins in 1..1440) {
                        Text("预计睡眠 ${number(previewMins / 60.0)} 小时（$previewMins 分钟）", fontSize = 12.sp, color = t.accent, fontWeight = FontWeight.Medium)
                    }
                    val qualVal = values[section.fields[3]].orEmpty()
                    Text("睡眠质量", fontSize = 12.sp, color = t.sub)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        quality.forEachIndexed { idx, lbl ->
                            val code = (idx + 1).toString()
                            Chip(lbl, qualVal == code) { values[section.fields[3]] = code }
                        }
                    }
                }
            } else if (section == Mood || section == Energy) {
                val field = section.fields[0]
                val cur = values[field].orEmpty()
                Panel {
                    Text("选择今日${section.title}状态", fontSize = 13.sp, color = t.sub)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        labels.forEachIndexed { idx, lbl ->
                            val code = (idx + 1).toString()
                            Chip("$code · $lbl", cur == code) { values[field] = code }
                        }
                    }
                }
            } else if (section == Water) {
                val field = section.fields[0]
                val curMl = values[field]?.toIntOrNull() ?: 0
                Panel {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("累计饮水", fontSize = 13.sp, color = t.sub)
                        onOpenGoal?.let { TextButton(onClick = it) { Text("设置每日目标", fontSize = 12.sp) } }
                    }
                    OutlinedTextField(
                        values[field].orEmpty(),
                        { values[field] = it.filter(Char::isDigit) },
                        label = { Text(field) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(150, 250, 500).forEach { add ->
                            Chip("+$add ml", false) { values[field] = (curMl + add).toString() }
                        }
                        if (curMl > 0) Chip("清零", false) { values[field] = "0" }
                    }
                }
            } else if (section == Metrics) {
                val steps = listOf(0.1, 1.0, 0.1)
                val defaults = listOf(55.0, 65.0, 36.5)
                val ints = listOf(false, true, false)
                Panel {
                    section.fields.forEachIndexed { idx, field ->
                        val raw = values[field].orEmpty()
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = raw,
                                onValueChange = { values[field] = it },
                                label = { Text(field) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                            )
                            Surface(
                                onClick = {
                                    val base = raw.toDoubleOrNull() ?: defaults[idx]
                                    val next = (base - steps[idx]).coerceAtLeast(0.1)
                                    values[field] = if (ints[idx]) next.toInt().toString() else String.format(Locale.ROOT, "%.1f", next)
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = t.soft,
                                modifier = Modifier.size(40.dp)
                            ) { Box(contentAlignment = Alignment.Center) { Text("−", fontWeight = FontWeight.Bold, fontSize = 18.sp) } }
                            Surface(
                                onClick = {
                                    val base = raw.toDoubleOrNull() ?: defaults[idx]
                                    val next = base + steps[idx]
                                    values[field] = if (ints[idx]) next.toInt().toString() else String.format(Locale.ROOT, "%.1f", next)
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = t.soft,
                                modifier = Modifier.size(40.dp)
                            ) { Box(contentAlignment = Alignment.Center) { Text("+", fontWeight = FontWeight.Bold, fontSize = 18.sp) } }
                        }
                    }
                }
            } else {
                Panel {
                    if (recentPresets.isNotEmpty() && section.fields.size == 1) {
                        Text("最近常用（点击填入）", fontSize = 12.sp, color = t.sub)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            recentPresets.forEach { preset ->
                                Chip(preset, values[section.fields[0]] == preset) {
                                    values[section.fields[0]] = preset
                                }
                            }
                        }
                    }
                    if (section == Cycle) {
                        Text("经期标记", color = t.sub)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            periodMarkers.forEach { marker ->
                                Chip(marker, values["经期标记"] == marker) {
                                    if (values["经期标记"] == marker) values.remove("经期标记")
                                    else values["经期标记"] = marker
                                }
                            }
                        }
                    }
                    section.fields.filter { it != "经期标记" }.forEach { field ->
                        OutlinedTextField(
                            value = values[field].orEmpty(),
                            onValueChange = { values[field] = it },
                            label = { Text(field) },
                            minLines = if (section == Note || section == Feeling) 3 else 1,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            if (entry != null) {
                TextButton(enabled = !busy, onClick = { delete = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("删除这条${section.title}记录", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
    if (delete) {
        AlertDialog(
            onDismissRequest = { delete = false },
            title = { Text("删除${section.title}记录？") },
            confirmButton = { TextButton(enabled = !busy, onClick = { save(null) }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { delete = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun TrendChart(values: List<Double?>, trend: Trend, select: (Int) -> Unit) {
    val theme = LocalTheme.current
    val known = values.filterNotNull()
    val baseline = if (trend == Trend.Weight && known.isNotEmpty()) known.min() - 0.5 else 0.0
    val limit = when (trend) {
        Trend.MoodLevel, Trend.EnergyLevel -> 5.0
        Trend.Weight -> (known.maxOrNull() ?: 0.0) + 0.5
        else -> ((known.maxOrNull() ?: 0.0) * 1.15).coerceAtLeast(1.0)
    }
    Canvas(Modifier.fillMaxWidth().height(130.dp).pointerInput(values, select) {
        detectTapGestures { p -> select(kotlin.math.round(p.x / size.width * (values.size - 1)).toInt().coerceIn(values.indices)) }
    }) {
        val color = theme.chart[trend.ordinal]
        val pad = 5.dp.toPx()
        var previous: Offset? = null
        values.forEachIndexed { i, value ->
            val point = value?.let { Offset(pad + i * (size.width - 2 * pad) / (values.size - 1), size.height - pad - ((it - baseline) / (limit - baseline) * (size.height - pad * 2)).toFloat()) }
            if (point != null) {
                previous?.let { drawLine(color, it, point, 2.dp.toPx()) }
                drawCircle(color, 3.dp.toPx(), point)
            }
            previous = point
        }
    }
}

private fun levelLabel(entry: HealthEntry?, section: HealthSection, labels: List<String>): String =
    entry?.values()?.get(section.fields[0])?.toIntOrNull()?.let { labels.getOrNull(it - 1) } ?: "—"

private fun sleepLabel(entry: HealthEntry?): String =
    entry?.values()?.get(Sleep.fields[2])?.toDoubleOrNull()?.let { "${number(it / 60)} 小时" } ?: "—"

private fun summary(date: String, day: Map<HealthSection, HealthEntry>, sport: Long?): String = buildString {
    append("健康记录 · $date")
    HealthSection.entries.forEach { section ->
        val values = day[section]?.values() ?: return@forEach
        val display = when (section) {
            Sleep -> listOf(sleepLabel(day[Sleep]), values[Sleep.fields[3]]?.toIntOrNull()?.let { quality.getOrNull(it - 1) }).filterNotNull().joinToString(" · ")
            Mood -> levelLabel(day[Mood], Mood, moods)
            Energy -> levelLabel(day[Energy], Energy, energy)
            Water -> "${values[Water.fields[0]]} ml"
            Metrics -> section.fields.mapNotNull { field -> values[field]?.let { "$field $it" } }.joinToString(" · ")
            else -> section.fields.mapNotNull(values::get).joinToString(" · ")
        }
        append("\n${section.title}：$display")
    }
    sport?.let { append("\n运动：${number(it / 60.0)} 分钟") }
}

private fun healthCsv(dates: List<String>, days: Map<String, Map<HealthSection, HealthEntry>>, exercise: Map<String, Long>): String = buildString {
    val columns = HealthSection.entries.flatMap { section -> section.fields.map { section to it } }
    fun row(values: List<String>) {
        append(values.joinToString(",") { raw ->
            val value = if (raw.trimStart().firstOrNull() in listOf('=', '+', '-', '@') && raw.toDoubleOrNull() == null) "'$raw" else raw
            "\""+value.replace("\"", "\"\"")+"\""
        })
        append("\r\n")
    }
    row(listOf("日期") + columns.map { (section, field) -> "${section.title}·$field" } + "运动（秒）")
    dates.forEach { date ->
        row(listOf(date) + columns.map { (section, field) -> days[date]?.get(section)?.values()?.get(field).orEmpty() } + exercise[date]?.toString().orEmpty())
    }
}
