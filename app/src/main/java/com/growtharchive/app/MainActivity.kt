package com.growtharchive.app

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.growtharchive.R
import com.growtharchive.data.FinanceTx
import com.growtharchive.data.QUICK_NOTE_KIND
import com.growtharchive.design.*
import com.growtharchive.feature.ai.AiAssistantScreen
import com.growtharchive.feature.finance.FinanceScreen
import com.growtharchive.feature.finance.TransactionEditorDialog
import com.growtharchive.feature.growth.GrowthPlanScreen
import com.growtharchive.feature.health.HealthScreen
import com.growtharchive.feature.home.HomeScreen
import com.growtharchive.feature.journal.JournalScreen
import com.growtharchive.feature.journal.JournalTemplatesDialog
import com.growtharchive.feature.journal.journalKinds
import com.growtharchive.feature.museum.MuseumScreen
import com.growtharchive.feature.records.*
import com.growtharchive.feature.settings.UnifiedMineScreen
import com.growtharchive.feature.statistics.LifeReviewScreen
import com.growtharchive.feature.statistics.StatisticsScreen
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

class MainActivity : ComponentActivity() {
    private var records: RecordsViewModel? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: RecordsViewModel = viewModel()
            val dbdVm: DayByDayViewModel = viewModel()
            records = vm
            GrowthApp(vm, dbdVm)
        }
    }

    override fun onStop() {
        records?.flushDraft()
        super.onStop()
    }
}

data class Tab(
    val route: String,
    val label: String,
    val title: String,
    val icon: ImageVector,
    val eyebrow: String = "",
    val subtitle: String = ""
)

@Composable
private fun JournalCat(collapsed: Boolean, lastSave: Long?, toggle: () -> Unit) {
    var awake by remember { mutableStateOf(false) }
    LaunchedEffect(lastSave, collapsed) {
        val remaining = (lastSave ?: 0L) + 1400L - SystemClock.elapsedRealtime()
        awake = !collapsed && lastSave != null && remaining > 0
        if (awake) {
            delay(remaining)
            awake = false
        }
    }
    Box(
        Modifier.width(50.dp).height(48.dp)
            .clickable(role = Role.Button, onClick = toggle),
        contentAlignment = Alignment.Center
    ) {
        if (collapsed) {
            Icon(Icons.Outlined.Pets, "展开手帐猫", Modifier.size(17.dp), tint = LocalTheme.current.sub)
        } else {
            Image(
                painterResource(if (awake) R.drawable.journal_cat_awake else R.drawable.journal_cat_rest),
                if (awake) "小猫抬头，点按收起" else "收起手帐猫",
                modifier = Modifier.width(50.dp).height(36.dp)
            )
        }
    }
}

// 5 primary tabs centered on AI Assistant (per Day by Day unified architecture)
val tabs = listOf(
    Tab("home", "首页", "日积 · 我的生活", Icons.Outlined.Home, "DAY BY DAY", "时间、金钱与成长的每日记录"),
    Tab("growth", "成长", "成长档案", Icons.Outlined.AutoStories),
    Tab("ai", "AI 助手", "AI 助手", Icons.Outlined.AutoAwesome),
    Tab("finance", "记账", "收支记账", Icons.Outlined.AccountBalanceWallet),
    Tab("mine", "我的", "我的", Icons.Outlined.PersonOutline, "PREFERENCES", "AI 配置、迁移与个人空间")
)

private val growthSubTabs = listOf("展示", "计划", "日记", "健康", "统计")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrowthApp(vm: RecordsViewModel, dbdVm: DayByDayViewModel = viewModel()) {
    val s by vm.ui.collectAsStateWithLifecycle()
    val dState by dbdVm.ui.collectAsStateWithLifecycle()
    val healthEntries by vm.health.entries.collectAsStateWithLifecycle(emptyList())

    ArchiveTheme(s.prefs?.theme ?: "cream", s.fontPreview ?: s.prefs?.fontPercent ?: 100) {
        val t = LocalTheme.current
        val view = LocalView.current
        val ctx = LocalContext.current
        SideEffect {
            view.context.findActivity()?.let { a ->
                WindowCompat.getInsetsController(a.window, view).apply {
                    isAppearanceLightStatusBars = t.id != "dark"
                    isAppearanceLightNavigationBars = t.id != "dark"
                }
            }
        }

        var themePicker by remember { mutableStateOf(false) }
        var quick by remember { mutableStateOf(false) }
        var search by remember { mutableStateOf(false) }
        var museum by remember { mutableStateOf<String?>(null) }
        var lifeReviewMode by remember { mutableStateOf<String?>(null) }
        var journalPicker by remember { mutableStateOf(false) }
        var journalTemplates by remember { mutableStateOf(false) }
        var timerRequested by remember { mutableStateOf(false) }
        var growthSubTab by remember { mutableStateOf("展示") }
        var homeDate by remember { mutableStateOf(LocalDate.now()) }
        var showFinanceQuickAdd by remember { mutableStateOf(false) }
        var editingFinanceTx by remember { mutableStateOf<FinanceTx?>(null) }
        var showAiConfigDialog by remember { mutableStateOf(false) }

        var unlocked by remember { mutableStateOf(false) }
        val lockLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == Activity.RESULT_OK) unlocked = true
        }
        val km = remember(ctx) { ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }
        val needsLock = s.prefs != null && s.appLock && !unlocked && km?.isDeviceSecure == true
        LaunchedEffect(needsLock) {
            if (needsLock) {
                @Suppress("DEPRECATION")
                km?.createConfirmDeviceCredentialIntent("日积", "请验证系统锁屏以继续")?.let { lockLauncher.launch(it) }
            }
        }

        if (s.prefs == null) {
            Box(Modifier.fillMaxSize().background(t.bg), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@ArchiveTheme
        }
        if (needsLock) {
            Box(Modifier.fillMaxSize().background(t.bg).padding(28.dp), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Outlined.Lock, null, tint = t.accent, modifier = Modifier.size(44.dp))
                    Text("日积已锁定", style = MaterialTheme.typography.titleLarge, color = t.ink)
                    Text("需要验证设备锁屏后访问", color = t.sub)
                    Button(onClick = {
                        @Suppress("DEPRECATION")
                        km?.createConfirmDeviceCredentialIntent("日积", "请验证系统锁屏以继续")?.let { lockLauncher.launch(it) }
                    }) { Text("验证解锁") }
                }
            }
            return@ArchiveTheme
        }

        val nav = rememberNavController()
        val entry by nav.currentBackStackEntryAsState()
        val initial = remember {
            val saved = s.prefs!!.home
            when {
                tabs.any { it.route == saved } -> saved
                saved in listOf("records", "plan", "journal", "stats", "health") -> "growth"
                saved == "settings" -> "mine"
                else -> "home"
            }
        }
        val currentRoute = entry?.destination?.route ?: initial
        val tab = tabs.firstOrNull { it.route == currentRoute } ?: tabs.first()
        val favorites = currentRoute == "favorites"

        fun navigate(route: String) {
            museum = null
            when (route) {
                "records" -> { growthSubTab = "展示"; navigate("growth") }
                "plan" -> { growthSubTab = "计划"; navigate("growth") }
                "journal" -> { growthSubTab = "日记"; navigate("growth") }
                "health" -> { growthSubTab = "健康"; navigate("growth") }
                "stats" -> { growthSubTab = "统计"; navigate("growth") }
                "settings" -> navigate("mine")
                else -> nav.navigate(route) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }

        fun newQuickNote() {
            growthSubTab = "日记"
            navigate("growth")
            vm.start(kind = QUICK_NOTE_KIND)
        }

        // Refresh growth snapshot when AI commits new records
        val savedGrowth = remember(dState.savedEntries) {
            dState.savedEntries.values.filterNot { it.undone }.flatMap { it.records }
        }
        LaunchedEffect(savedGrowth, dState.pendingBatch?.committedOperationId, dState.pendingBatch?.undone) {
            vm.action { }
        }

        Scaffold(
            containerColor = t.bg,
            topBar = {
                if (s.draft == null && museum == null && lifeReviewMode == null && !favorites) {
                    AppHeader(tab, s.prefs!!.catCollapsed, s.lastRecordSave, vm::toggleCat) {
                        if (tab.route == "home" || (tab.route == "growth" && growthSubTab == "展示")) {
                            IconButton(onClick = { search = true }) {
                                Icon(Icons.Outlined.Search, "搜索", Modifier.size(21.dp), tint = t.sub)
                            }
                        }
                        if (tab.route == "ai") {
                            IconButton(onClick = { showAiConfigDialog = true }) {
                                Icon(Icons.Outlined.Tune, "AI 配置", Modifier.size(21.dp), tint = t.sub)
                            }
                        } else if (tab.route != "mine") {
                            val journalTab = tab.route == "growth" && growthSubTab == "日记"
                            FilledIconButton(
                                onClick = {
                                    when {
                                        tab.route == "finance" -> showFinanceQuickAdd = true
                                        journalTab -> journalPicker = true
                                        else -> quick = true
                                    }
                                },
                                enabled = !s.loading && !s.busy,
                                shape = RoundedCornerShape(11.dp),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Add,
                                    if (tab.route == "finance") "记一笔" else if (journalTab) "新建日记" else "新建记录",
                                    Modifier.size(21.dp)
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (s.draft == null && museum == null && lifeReviewMode == null) {
                    val activeNavRoute = if (favorites) "growth" else tab.route
                    ArchiveNavigation(activeNavRoute, ::navigate)
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                NavHost(navController = nav, startDestination = initial, modifier = Modifier.fillMaxSize()) {
                    composable("home") {
                        HomeScreen(
                            recordsState = s,
                            dayByDayState = dState,
                            healthEntries = healthEntries,
                            selectedDate = homeDate,
                            onDateChange = { homeDate = it },
                            onQuickFinanceAdd = { showFinanceQuickAdd = true },
                            onQuickGrowthAdd = { vm.start(date = homeDate) },
                            onOpenHealth = { growthSubTab = "健康"; navigate("growth") },
                            onOpenAi = { navigate("ai") },
                            onOpenRecord = { id -> vm.start(id = id) },
                            onOpenFinanceTx = { tx -> editingFinanceTx = tx },
                            onOpenJournal = { jId ->
                                growthSubTab = "日记"
                                navigate("growth")
                                vm.recoverJournal(jId)
                            }
                        )
                    }
                    composable("growth") {
                        Column(Modifier.fillMaxSize()) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = ArchivePageMargin, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                growthSubTabs.forEach { label ->
                                    RecordViewTab(label, growthSubTab == label) { growthSubTab = label }
                                }
                            }
                            HorizontalDivider(color = t.line.copy(alpha = 0.6f))
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when (growthSubTab) {
                                    "展示" -> RecordsScreen(s, vm) { nav.navigate("favorites") { launchSingleTop = true } }
                                    "计划" -> GrowthPlanScreen(
                                        s = s,
                                        vm = vm,
                                        timerRequested = timerRequested,
                                        onTimerRequestConsumed = { timerRequested = false },
                                        dayByDayState = dState,
                                        onLinkTxProject = dbdVm::linkTransactionToProject,
                                        onSetProjectBudget = { ym, cents, pid -> dbdVm.upsertBudget(ym, cents, projectId = pid) },
                                        onOpenFinanceTx = { tx -> editingFinanceTx = tx }
                                    ) { chapter ->
                                        growthSubTab = "日记"
                                        vm.openJournal("复盘", chapter = chapter)
                                    }
                                    "日记" -> JournalScreen(s, vm)
                                    "健康" -> HealthScreen(s, vm) { growthSubTab = "日记" }
                                    "统计" -> StatisticsScreen(
                                        s = s,
                                        vm = vm,
                                        dayByDayState = dState,
                                        onOpenLifeReview = { lifeReviewMode = it },
                                        openMuseum = { museum = it }
                                    ) { d ->
                                        vm.month(YearMonth.from(d))
                                        vm.day(d)
                                        vm.mode("日历")
                                        vm.filter(com.growtharchive.domain.Filter())
                                        growthSubTab = "展示"
                                    }
                                }
                            }
                        }
                    }
                    composable("favorites") {
                        FavoritesScreen(s, vm) { nav.popBackStack() }
                    }
                    composable("ai") {
                        AiAssistantScreen(
                            state = dState,
                            vm = dbdVm,
                            growthSnapshot = s.snapshot,
                            onOpenAiSettings = { showAiConfigDialog = true },
                            onOpenManualFinance = { showFinanceQuickAdd = true },
                            onOpenManualGrowth = { vm.start() },
                            onEditRecord = { vm.start(id = it) },
                            onEditTransaction = { editingFinanceTx = it }
                        )
                    }
                    composable("finance") {
                        FinanceScreen(
                            state = dState,
                            vm = dbdVm,
                            growthProjects = s.snapshot.growth.projects,
                            showQuickAddDialog = showFinanceQuickAdd,
                            editingTx = editingFinanceTx,
                            onOpenQuickAdd = { showFinanceQuickAdd = true },
                            onDismissQuickAdd = { showFinanceQuickAdd = false },
                            onEditTx = { editingFinanceTx = it },
                            onDismissEditTx = { editingFinanceTx = null }
                        )
                    }
                    composable("mine") {
                        UnifiedMineScreen(
                            recordsState = s,
                            recordsVm = vm,
                            dayByDayState = dState,
                            dayByDayVm = dbdVm,
                            showAiConfigDialog = showAiConfigDialog,
                            onShowAiConfigDialog = { showAiConfigDialog = it },
                            onNavigateGrowthSub = { route -> navigate(route) },
                            onNavigateTab = { route -> navigate(route) },
                            onOpenThemePicker = { themePicker = true },
                            onOpenLifeReview = { lifeReviewMode = it }
                        )
                    }
                }

                lifeReviewMode?.let { mode ->
                    Surface(color = t.bg, modifier = Modifier.fillMaxSize()) {
                        LifeReviewScreen(
                            recordsState = s,
                            recordsVm = vm,
                            dayByDayState = dState,
                            initialMode = mode,
                            onClose = { lifeReviewMode = null },
                            onOpenRecord = { id ->
                                lifeReviewMode = null
                                growthSubTab = "展示"
                                navigate("growth")
                                vm.start(id = id)
                            },
                            onOpenMuseum = { m ->
                                lifeReviewMode = null
                                museum = m
                            },
                            onWriteMonthlyReflection = { summaryText ->
                                lifeReviewMode = null
                                growthSubTab = "日记"
                                navigate("growth")
                                vm.citeHealth(null, LocalDate.now().toString(), summaryText)
                            }
                        )
                    }
                }

                museum?.let { m ->
                    Surface(color = t.bg, modifier = Modifier.fillMaxSize()) {
                        MuseumScreen(s, vm, m, { museum = null }, { themePicker = true }) { id ->
                            growthSubTab = "展示"
                            navigate("growth")
                            vm.start(id = id)
                        }
                    }
                }
                if (s.draft != null) {
                    Surface(color = t.bg, modifier = Modifier.fillMaxSize()) {
                        RecordEditor(s, vm)
                    }
                }
                if (s.busy || dState.financeBusy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                }
            }
        }

        // Quick finance editor when opened from Home or AI fallback while not on finance tab
        if ((showFinanceQuickAdd || editingFinanceTx != null) && tab.route != "finance") {
            TransactionEditorDialog(
                state = dState,
                editing = editingFinanceTx,
                growthProjects = s.snapshot.growth.projects,
                onDismiss = {
                    showFinanceQuickAdd = false
                    editingFinanceTx = null
                },
                onSave = { type, cents, accId, toAccId, catId, note, millis, projId ->
                    val target = editingFinanceTx
                    if (target != null) {
                        dbdVm.updateTransaction(target.id, type, cents, accId, toAccId, catId, note, millis, projId, showSuccess = tab.route != "ai")
                    } else {
                        dbdVm.addManualTransaction(type, cents, accId, toAccId, catId, note, millis, projId)
                    }
                    showFinanceQuickAdd = false
                    editingFinanceTx = null
                }
            )
        }

        if (journalPicker) {
            AlertDialog(
                onDismissRequest = { journalPicker = false },
                title = { Text("新建日记") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        (journalKinds + QUICK_NOTE_KIND).forEach { kind ->
                            TextButton(
                                enabled = !s.busy,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    journalPicker = false
                                    if (kind == QUICK_NOTE_KIND) newQuickNote() else vm.openJournal(kind)
                                }
                            ) { Text(kind) }
                        }
                        HorizontalDivider(color = t.line)
                        TextButton(
                            enabled = !s.busy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { journalPicker = false; journalTemplates = true }
                        ) { Text("使用模板") }
                    }
                },
                confirmButton = { TextButton(onClick = { journalPicker = false }) { Text("取消") } }
            )
        }

        if (journalTemplates) JournalTemplatesDialog(s, vm) { journalTemplates = false }

        if (themePicker) {
            ModalBottomSheet(onDismissRequest = { themePicker = false }, containerColor = t.paper) {
                Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState())) {
                    Text("选择主题", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(12.dp))
                    themes.forEach { v ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.theme(v.id) }.padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(v.name, fontWeight = FontWeight.SemiBold)
                                Text(v.desc, fontSize = 12.sp, color = t.sub)
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(v.bg, v.paper, v.accent, v.soft, v.ink).forEach { c ->
                                        Box(
                                            Modifier.size(18.dp)
                                                .background(c, RoundedCornerShape(4.dp))
                                                .border(1.dp, t.line, RoundedCornerShape(4.dp))
                                        )
                                    }
                                }
                            }
                            RadioButton(selected = s.prefs?.theme == v.id, onClick = { vm.theme(v.id) })
                        }
                    }
                    Button(onClick = { themePicker = false }, modifier = Modifier.fillMaxWidth()) { Text("完成") }
                }
            }
        }

        if (quick) {
            ModalBottomSheet(onDismissRequest = { quick = false }) {
                val icons = mapOf(
                    "记一笔" to Icons.Outlined.Payments,
                    "图文记录" to Icons.AutoMirrored.Outlined.Article,
                    "批量导入" to Icons.Outlined.PhotoLibrary,
                    "拍照" to Icons.Outlined.CameraAlt,
                    "随手记" to Icons.Outlined.EditNote,
                    "项目打卡" to Icons.Outlined.TaskAlt,
                    "里程碑" to Icons.Outlined.Flag,
                    "开始计时" to Icons.Outlined.Timer,
                    "制定计划" to Icons.AutoMirrored.Outlined.EventNote,
                    "写日记" to Icons.Outlined.Book
                )
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("快速记录", style = MaterialTheme.typography.titleLarge)
                    listOf(
                        listOf("记一笔", "图文记录", "随手记"),
                        listOf("批量导入", "拍照", "项目打卡"),
                        listOf("里程碑", "开始计时", "制定计划")
                    ).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { kind ->
                                OutlinedButton(
                                    onClick = {
                                        quick = false
                                        when (kind) {
                                            "记一笔" -> showFinanceQuickAdd = true
                                            "写日记" -> {
                                                growthSubTab = "日记"
                                                navigate("growth")
                                                journalPicker = true
                                            }
                                            QUICK_NOTE_KIND -> newQuickNote()
                                            "开始计时", "制定计划" -> {
                                                growthSubTab = "计划"
                                                navigate("growth")
                                                if (kind == "制定计划") vm.openPlan("周计划") else timerRequested = true
                                            }
                                            else -> {
                                                growthSubTab = "展示"
                                                navigate("growth")
                                                vm.start(
                                                    kind = if (kind == "批量导入" || kind == "拍照") "图文记录" else kind,
                                                    launchMedia = kind.takeIf { it == "批量导入" || it == "拍照" },
                                                    launchEntry = kind
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f).height(68.dp),
                                    contentPadding = PaddingValues(4.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(icons[kind] ?: Icons.Outlined.Add, null, modifier = Modifier.size(20.dp))
                                        Text(kind, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }

        if (search) {
            var q by remember { mutableStateOf(s.filter.query) }
            AlertDialog(
                onDismissRequest = { search = false },
                title = { Text("搜索成长记录") },
                text = { OutlinedTextField(q, { q = it }, label = { Text("关键词") }) },
                confirmButton = {
                    TextButton(onClick = {
                        vm.filter(s.filter.copy(query = q))
                        search = false
                        growthSubTab = "展示"
                        navigate("growth")
                    }) { Text("搜索") }
                },
                dismissButton = { TextButton(onClick = { search = false }) { Text("取消") } }
            )
        }

        s.error?.let { msg ->
            AlertDialog(
                onDismissRequest = vm::clearError,
                title = { Text("操作未完成") },
                text = { Text(msg) },
                confirmButton = { TextButton(onClick = vm::clearError) { Text("关闭") } }
            )
        }

        dState.financeNotice?.let { notice ->
            AlertDialog(
                onDismissRequest = dbdVm::clearFinanceNotice,
                title = { Text("提示") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(notice)
                    }
                },
                confirmButton = {
                    Row {
                        if (dState.lastDeletedTxId != null) {
                            TextButton(onClick = dbdVm::undoLastDeletedTransaction) { Text("撤销删除") }
                        }
                        TextButton(onClick = dbdVm::clearFinanceNotice) { Text("确定") }
                    }
                }
            )
        }
    }
}

@Composable
private fun ArchiveNavigation(selectedRoute: String, navigate: (String) -> Unit) {
    val t = LocalTheme.current
    Surface(color = t.paper) {
        Column {
            HorizontalDivider(color = t.line)
            Row(Modifier.fillMaxWidth().navigationBarsPadding().selectableGroup()) {
                tabs.forEach { tab ->
                    val selected = selectedRoute == tab.route
                    val isCenterAi = tab.route == "ai"
                    val tint = if (selected) t.emphasis else t.sub
                    Column(
                        Modifier.weight(1f).heightIn(min = 52.dp)
                            .selectable(selected = selected, role = Role.Tab) { navigate(tab.route) }
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.size(width = if (isCenterAi) 38.dp else 31.dp, height = 26.dp).then(
                                when {
                                    selected -> Modifier.background(t.soft, RoundedCornerShape(8.dp))
                                    isCenterAi -> Modifier.background(t.soft.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                    else -> Modifier
                                }
                            ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(tab.icon, null, Modifier.size(19.dp), tint = tint)
                        }
                        Text(tab.label, color = tint, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppHeader(
    tab: Tab,
    catCollapsed: Boolean,
    lastRecordSave: Long?,
    toggleCat: () -> Unit,
    actions: @Composable RowScope.() -> Unit
) {
    val t = LocalTheme.current
    val titleStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 54.dp)
            .padding(horizontal = ArchivePageMargin, vertical = if (tab.eyebrow.isNotEmpty()) 6.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            if (tab.eyebrow.isNotEmpty()) {
                Text(tab.eyebrow, fontSize = 10.sp, letterSpacing = 1.sp, color = t.accent, fontWeight = FontWeight.SemiBold)
            }
            if (tab.route == "home" || tab.route == "growth") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(tab.title, style = titleStyle, maxLines = 1)
                    BoxWithConstraints(Modifier.weight(1f)) {
                        if (maxWidth >= 50.dp) JournalCat(catCollapsed, lastRecordSave, toggleCat)
                    }
                }
            } else {
                Text(tab.title, style = titleStyle)
            }
            if (tab.subtitle.isNotEmpty()) {
                Text(tab.subtitle, fontSize = 12.sp, color = t.sub)
            }
        }
        actions()
    }
}
