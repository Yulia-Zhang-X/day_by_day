package com.growtharchive.feature.finance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.growtharchive.app.DayByDayUiState
import com.growtharchive.app.DayByDayViewModel
import com.growtharchive.data.*
import com.growtharchive.design.ArchivePageMargin
import com.growtharchive.design.LocalTheme
import com.growtharchive.feature.records.Chip
import com.growtharchive.feature.records.Panel
import com.growtharchive.feature.records.Segment
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@Composable
fun FinanceScreen(
    state: DayByDayUiState,
    vm: DayByDayViewModel,
    growthProjects: List<Project>,
    showQuickAddDialog: Boolean,
    editingTx: FinanceTx?,
    onOpenQuickAdd: () -> Unit,
    onDismissQuickAdd: () -> Unit,
    onEditTx: (FinanceTx) -> Unit,
    onDismissEditTx: () -> Unit
) {
    val t = LocalTheme.current
    val fSnap = state.finance
    val ledgerId = state.currentLedgerId
    val currentLedger = fSnap.ledgers.firstOrNull { it.id == ledgerId }

    var subTab by remember { mutableStateOf("明细") }
    var searchQuery by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf<Int?>(null) }
    var selectedMonth by remember { mutableStateOf(YearMonth.now()) }
    var detailTx by remember { mutableStateOf<FinanceTx?>(null) }

    val categoriesById = remember(fSnap.categories) { fSnap.categories.associateBy { it.id } }
    val accountsById = remember(fSnap.accounts) { fSnap.accounts.associateBy { it.id } }
    val projectsById = remember(growthProjects) { growthProjects.associateBy { it.id } }

    val wechatLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::prepareWechatImport)
    }
    val csvExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let(vm::exportFinanceCsv)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = ArchivePageMargin)) {
        // Ledger selector + sub-tab switcher
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            var ledgerMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(
                    onClick = { ledgerMenu = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(Icons.Outlined.Book, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(currentLedger?.name ?: "我的账本", fontSize = 13.sp)
                    Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(18.dp))
                }
                DropdownMenu(expanded = ledgerMenu, onDismissRequest = { ledgerMenu = false }) {
                    fSnap.ledgers.filter { !it.isArchived }.forEach { ledger ->
                        DropdownMenuItem(
                            text = { Text(ledger.name) },
                            onClick = {
                                ledgerMenu = false
                                vm.selectLedger(ledger.id)
                            }
                        )
                    }
                }
            }
            TextButton(onClick = onOpenQuickAdd) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("记一笔")
            }
        }

        Segment(
            items = listOf("明细", "统计", "账户", "预算", "攒钱", "更多"),
            selected = subTab,
            compact = true
        ) { subTab = it }

        Spacer(Modifier.height(10.dp))

        // Undo deleted transaction banner
        if (state.lastDeletedTxId != null) {
            Surface(
                color = t.soft,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, t.line),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("已删除一笔账单", fontSize = 13.sp, color = t.ink)
                    TextButton(onClick = vm::undoLastDeletedTransaction) {
                        Text("撤销删除", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        when (subTab) {
            "明细" -> {
                val monthExpense = fSnap.monthExpenseCents(ledgerId, selectedMonth)
                val monthIncome = fSnap.monthIncomeCents(ledgerId, selectedMonth)
                val txs = remember(fSnap, ledgerId, selectedMonth, searchQuery, typeFilter) {
                    val prefix = selectedMonth.toString()
                    fSnap.activeTransactions(ledgerId).filter { tx ->
                        tx.localDate.startsWith(prefix) &&
                            (typeFilter == null || tx.type == typeFilter) &&
                            (searchQuery.isBlank() ||
                                tx.note.contains(searchQuery, ignoreCase = true) ||
                                (categoriesById[tx.categoryId]?.name?.contains(searchQuery, ignoreCase = true) == true) ||
                                (accountsById[tx.accountId]?.name?.contains(searchQuery, ignoreCase = true) == true))
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    item {
                        Panel {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { selectedMonth = selectedMonth.minusMonths(1) }) {
                                    Icon(Icons.Outlined.ChevronLeft, "上月")
                                }
                                Text("${selectedMonth.year}年${selectedMonth.monthValue}月", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                IconButton(onClick = { selectedMonth = selectedMonth.plusMonths(1) }) {
                                    Icon(Icons.Outlined.ChevronRight, "下月")
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("本月支出", fontSize = 11.sp, color = t.sub)
                                    Text(formatCents(monthExpense), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = t.accent)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("本月收入", fontSize = 11.sp, color = t.sub)
                                    Text(formatCents(monthIncome), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = t.emphasis)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("本月结余", fontSize = 11.sp, color = t.sub)
                                    Text(formatCents(monthIncome - monthExpense), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("搜索备注、分类或账户") },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("全部", typeFilter == null) { typeFilter = null }
                            Chip("支出", typeFilter == FinanceConsts.TX_EXPENSE) { typeFilter = FinanceConsts.TX_EXPENSE }
                            Chip("收入", typeFilter == FinanceConsts.TX_INCOME) { typeFilter = FinanceConsts.TX_INCOME }
                            Chip("转账", typeFilter == FinanceConsts.TX_TRANSFER) { typeFilter = FinanceConsts.TX_TRANSFER }
                        }
                    }

                    if (txs.isEmpty()) {
                        item {
                            Panel {
                                Column(
                                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("本月暂无匹配账单", color = t.sub)
                                    OutlinedButton(onClick = onOpenQuickAdd) { Text("记一笔") }
                                }
                            }
                        }
                    } else {
                        items(txs, key = { it.id }) { tx ->
                            val catName = if (tx.type == FinanceConsts.TX_TRANSFER) "转账" else categoriesById[tx.categoryId]?.name ?: "其他"
                            val accName = accountsById[tx.accountId]?.name.orEmpty()
                            val toAccName = tx.toAccountId?.let { accountsById[it]?.name }
                            val projName = tx.growthProjectId?.let { projectsById[it]?.name }
                            val prefix = when (tx.type) {
                                FinanceConsts.TX_EXPENSE -> "− "
                                FinanceConsts.TX_INCOME -> "+ "
                                else -> ""
                            }
                            Surface(
                                onClick = { detailTx = tx },
                                shape = RoundedCornerShape(14.dp),
                                color = t.paper,
                                border = BorderStroke(1.dp, t.line),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            tx.note.ifBlank { catName },
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val meta = buildList {
                                            add(tx.localDate)
                                            add(catName)
                                            if (toAccName != null) add("$accName → $toAccName") else if (accName.isNotEmpty()) add(accName)
                                            if (projName != null) add("关联:$projName")
                                        }.joinToString(" · ")
                                        Text(meta, fontSize = 12.sp, color = t.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        "$prefix${formatCents(tx.amountCents)}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = if (tx.type == FinanceConsts.TX_EXPENSE) t.accent else t.emphasis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            "统计" -> FinanceStatsTabContent(
                fSnap = fSnap,
                ledgerId = ledgerId,
                selectedMonth = selectedMonth,
                onMonthChange = { selectedMonth = it },
                growthProjects = growthProjects
            )
            "账户" -> AccountsTabContent(fSnap, ledgerId, vm)
            "预算" -> BudgetsTabContent(fSnap, ledgerId, selectedMonth, growthProjects, vm)
            "攒钱" -> SavingsTabContent(fSnap, ledgerId, vm)
            "更多" -> MoreFinanceTabContent(
                fSnap = fSnap,
                ledgerId = ledgerId,
                vm = vm,
                onWechatImport = { wechatLauncher.launch(arrayOf("*/*")) },
                onCsvExport = { csvExportLauncher.launch("日积账单-${LocalDate.now()}.csv") }
            )
        }
    }

    detailTx?.let { tx ->
        val catName = categoriesById[tx.categoryId]?.name ?: if (tx.type == FinanceConsts.TX_TRANSFER) "转账" else "其他"
        val accName = accountsById[tx.accountId]?.name.orEmpty()
        val toAccName = tx.toAccountId?.let { accountsById[it]?.name }
        val projName = tx.growthProjectId?.let { projectsById[it]?.name }
        AlertDialog(
            onDismissRequest = { detailTx = null },
            title = { Text(tx.note.ifBlank { catName }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("金额：${formatCents(tx.amountCents)}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("日期：${tx.localDate}")
                    Text("分类：$catName")
                    Text(if (toAccName != null) "账户：$accName → $toAccName" else "账户：$accName")
                    Text("来源：${tx.source}")
                    if (projName != null) Text("关联成长项目：$projName", color = t.accent)
                }
            },
            confirmButton = {
                TextButton(onClick = { detailTx = null; onEditTx(tx) }) { Text("编辑") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        vm.softDeleteTransaction(tx.id)
                        detailTx = null
                    }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { detailTx = null }) { Text("关闭") }
                }
            }
        )
    }

    if (showQuickAddDialog || editingTx != null) {
        TransactionEditorDialog(
            state = state,
            editing = editingTx,
            growthProjects = growthProjects,
            onDismiss = {
                onDismissQuickAdd()
                onDismissEditTx()
            },
            onSave = { type, cents, accId, toAccId, catId, note, millis, projId ->
                if (editingTx != null) {
                    vm.updateTransaction(editingTx.id, type, cents, accId, toAccId, catId, note, millis, projId)
                } else {
                    vm.addManualTransaction(type, cents, accId, toAccId, catId, note, millis, projId)
                }
                onDismissQuickAdd()
                onDismissEditTx()
            }
        )
    }

    state.wechatPlan?.let { plan ->
        AlertDialog(
            onDismissRequest = vm::clearWechatPlan,
            title = { Text("微信账单导入预览") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    plan.warnings.forEach { w -> Text("• $w", fontSize = 12.sp, color = t.accent) }
                    Text("共解析 ${plan.items.size} 条，已勾选 ${plan.items.count { it.selected }} 条", fontWeight = FontWeight.Bold)
                    plan.items.take(40).forEachIndexed { idx, item ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.toggleWechatCandidate(idx) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = item.selected, onCheckedChange = { vm.toggleWechatCandidate(idx) })
                            Column(Modifier.weight(1f)) {
                                Text(item.row.counterparty.ifBlank { item.row.type }, fontSize = 13.sp, maxLines = 1)
                                Text(
                                    "${item.categoryName ?: "划转"} · ${formatCents(item.row.amountCents)}" +
                                        if (item.duplicate) " (已导入)" else "",
                                    fontSize = 11.sp,
                                    color = t.sub
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = vm::commitWechatImport, enabled = !state.financeBusy) { Text("确认导入") }
            },
            dismissButton = {
                TextButton(onClick = vm::clearWechatPlan) { Text("取消") }
            }
        )
    }
}

@Composable
private fun FinanceStatsTabContent(
    fSnap: FinanceSnapshot,
    ledgerId: String,
    selectedMonth: YearMonth,
    onMonthChange: (YearMonth) -> Unit,
    growthProjects: List<Project>
) {
    val t = LocalTheme.current
    var statsType by remember { mutableStateOf(FinanceConsts.TX_EXPENSE) }
    val monthPrefix = selectedMonth.toString()
    val monthTxs = remember(fSnap, ledgerId, monthPrefix) {
        fSnap.activeTransactions(ledgerId).filter { it.localDate.startsWith(monthPrefix) }
    }
    val monthExpense = remember(monthTxs) { monthTxs.filter { it.type == FinanceConsts.TX_EXPENSE }.sumOf { it.amountCents } }
    val monthIncome = remember(monthTxs) { monthTxs.filter { it.type == FinanceConsts.TX_INCOME }.sumOf { it.amountCents } }
    val daysElapsed = remember(selectedMonth) {
        val nowYm = YearMonth.now()
        when {
            selectedMonth == nowYm -> LocalDate.now().dayOfMonth.coerceAtLeast(1)
            selectedMonth.isBefore(nowYm) -> selectedMonth.lengthOfMonth()
            else -> 1
        }
    }
    val dailyAvgExpense = monthExpense / daysElapsed
    val categoriesById = remember(fSnap.categories) { fSnap.categories.associateBy { it.id } }
    val accountsById = remember(fSnap.accounts) { fSnap.accounts.associateBy { it.id } }
    val projectsById = remember(growthProjects) { growthProjects.associateBy { it.id } }

    val typedTxs = remember(monthTxs, statsType) { monthTxs.filter { it.type == statsType } }
    val daily = remember(fSnap, ledgerId, selectedMonth, statsType) {
        fSnap.dailyCents(ledgerId, statsType, selectedMonth.atDay(1), selectedMonth.lengthOfMonth())
    }
    val kind = if (statsType == FinanceConsts.TX_EXPENSE) "支出" else "收入"
    val typedTotal = remember(typedTxs) { typedTxs.sumOf { it.amountCents } }
    val categoryBreakdown = remember(typedTxs, categoriesById) {
        typedTxs.groupBy { it.categoryId ?: "__other__" }.map { (cid, list) ->
            Triple(categoriesById[cid]?.name ?: "其他", list.sumOf { it.amountCents }, list.size)
        }.sortedByDescending { it.second }
    }
    val projectBreakdown = remember(monthTxs, projectsById) {
        monthTxs.filter { it.type == FinanceConsts.TX_EXPENSE && !it.growthProjectId.isNullOrBlank() }
            .groupBy { it.growthProjectId!! }
            .map { (pid, list) ->
                Triple(projectsById[pid]?.name ?: pid, list.sumOf { it.amountCents }, list.size)
            }.sortedByDescending { it.second }
    }
    val trendMonths = remember(fSnap, ledgerId, selectedMonth) {
        (5 downTo 0).map { offset ->
            val ym = selectedMonth.minusMonths(offset.toLong())
            Triple(ym, fSnap.monthExpenseCents(ledgerId, ym), fSnap.monthIncomeCents(ledgerId, ym))
        }
    }
    val trendMax = remember(trendMonths) {
        trendMonths.maxOfOrNull { maxOf(it.second, it.third) }?.coerceAtLeast(1L) ?: 1L
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Panel {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onMonthChange(selectedMonth.minusMonths(1)) }) {
                        Icon(Icons.Outlined.ChevronLeft, "上月")
                    }
                    Text("${selectedMonth.year}年${selectedMonth.monthValue}月 · 财务统计", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    IconButton(onClick = { onMonthChange(selectedMonth.plusMonths(1)) }) {
                        Icon(Icons.Outlined.ChevronRight, "下月")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                        Text("本月支出", fontSize = 11.sp, color = t.sub)
                        Text(formatCents(monthExpense), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = t.accent)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                        Text("本月收入", fontSize = 11.sp, color = t.sub)
                        Text(formatCents(monthIncome), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = t.emphasis)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                        Text("日均支出", fontSize = 11.sp, color = t.sub)
                        Text(formatCents(dailyAvgExpense), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = t.ink)
                    }
                }
            }
        }

        item {
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("每日$kind", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("支出", statsType == FinanceConsts.TX_EXPENSE) { statsType = FinanceConsts.TX_EXPENSE }
                        Chip("收入", statsType == FinanceConsts.TX_INCOME) { statsType = FinanceConsts.TX_INCOME }
                    }
                }
                if (typedTotal > 0L) {
                    key(selectedMonth, ledgerId, statsType) { DailyBars(daily) }
                } else {
                    Text("本月暂无${kind}记录", color = t.sub)
                }
            }
        }

        if (typedTotal > 0L) item {
            Panel {
                Text("${kind}分类", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Canvas(Modifier.size(106.dp).padding(9.dp)) {
                        var start = -90f
                        categoryBreakdown.forEachIndexed { index, entry ->
                            val sweep = 360f * entry.second / typedTotal
                            drawArc(t.chart[index % t.chart.size], start, sweep, false, style = Stroke(15.dp.toPx()))
                            start += sweep
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("占比最高 · ${categoryBreakdown.first().first}", fontSize = 13.sp, color = t.sub)
                        Text(String.format("%.1f%%", 100.0 * categoryBreakdown.first().second / typedTotal),
                            fontWeight = FontWeight.Bold, fontSize = 26.sp, color = t.ink)
                        Text("共 ${typedTxs.size} 笔 · ${categoryBreakdown.size} 类", fontSize = 12.sp, color = t.sub)
                    }
                }
                categoryBreakdown.forEachIndexed { idx, (name, cents, count) ->
                    val ratio = if (typedTotal > 0L) (cents.toFloat() / typedTotal.toFloat()).coerceIn(0f, 1f) else 0f
                    val pctText = String.format("%.1f%%", ratio * 100f)
                    val barColor = t.chart[idx % t.chart.size]
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${idx + 1}. $name（${count} 笔）", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("${formatCents(cents)} · $pctText", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
                        }
                        Box(Modifier.fillMaxWidth().height(8.dp).background(t.soft, RoundedCornerShape(999.dp))) {
                            Box(
                                Modifier.fillMaxWidth(ratio)
                                    .fillMaxHeight()
                                    .background(barColor, RoundedCornerShape(999.dp))
                            )
                        }
                    }
                }
            }
        }

        if (typedTotal > 0L) item {
            Panel {
                Text("按星期看$kind", fontWeight = FontWeight.Bold)
                val totals = LongArray(7)
                daily.forEachIndexed { index, amount ->
                    totals[selectedMonth.atDay(index + 1).dayOfWeek.value - 1] += amount
                }
                val peak = totals.max()
                totals.forEachIndexed { i, total ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("周${"一二三四五六日"[i]}", fontSize = 12.sp, color = t.sub)
                        Box(Modifier.weight(1.6f)) {
                            Box(Modifier.fillMaxWidth(total.toFloat() / peak).height(10.dp)
                                .background(t.chart[if (i < 5) 0 else 2], RoundedCornerShape(5.dp)))
                        }
                        Text(formatCents(total), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        item {
            Panel {
                Text("近 6 个月收支趋势", fontWeight = FontWeight.Bold)
                Text("上方深色为收入，下方高亮为支出", fontSize = 11.sp, color = t.sub)
                trendMonths.forEach { (ym, exp, inc) ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${ym.year}-${ym.monthValue.toString().padStart(2, '0')}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text("收 ${formatCents(inc)} / 支 ${formatCents(exp)}", fontSize = 11.sp, color = t.sub)
                        }
                        Box(Modifier.fillMaxWidth().height(6.dp).background(t.soft, RoundedCornerShape(999.dp))) {
                            if (inc > 0L) {
                                Box(
                                    Modifier.fillMaxWidth((inc.toFloat() / trendMax.toFloat()).coerceIn(0.02f, 1f))
                                        .fillMaxHeight()
                                        .background(t.emphasis, RoundedCornerShape(999.dp))
                                )
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(6.dp).background(t.soft, RoundedCornerShape(999.dp))) {
                            if (exp > 0L) {
                                Box(
                                    Modifier.fillMaxWidth((exp.toFloat() / trendMax.toFloat()).coerceIn(0.02f, 1f))
                                        .fillMaxHeight()
                                        .background(t.accent, RoundedCornerShape(999.dp))
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Panel {
                Text("成长档案资金投入（本月）", fontWeight = FontWeight.Bold)
                if (projectBreakdown.isEmpty()) {
                    Text("本月暂无关联成长档案的消费记录，可在记账时选择关联档案。", fontSize = 12.sp, color = t.sub)
                } else {
                    val linkedTotal = projectBreakdown.sumOf { it.second }
                    Text("成长类关联支出合计 ${formatCents(linkedTotal)}（占本月支出 ${if (monthExpense > 0L) "${linkedTotal * 100 / monthExpense}%" else "0%"}）", fontSize = 12.sp, color = t.accent)
                    projectBreakdown.forEach { (pName, cents, count) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("• $pName（${count} 笔）", fontSize = 13.sp)
                            Text(formatCents(cents), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.emphasis)
                        }
                    }
                }
            }
        }

        item {
            val accountRows = monthTxs.filter { it.type != FinanceConsts.TX_TRANSFER }
                .groupBy { it.accountId }
                .map { (aid, list) ->
                    Triple(
                        accountsById[aid]?.name ?: "账户",
                        list.filter { it.type == FinanceConsts.TX_EXPENSE }.sumOf { it.amountCents },
                        list.filter { it.type == FinanceConsts.TX_INCOME }.sumOf { it.amountCents }
                    )
                }.sortedByDescending { it.second + it.third }
            Panel {
                Text("各账户本月流水汇总", fontWeight = FontWeight.Bold)
                if (accountRows.isEmpty()) {
                    Text("本月暂无账户交易", fontSize = 13.sp, color = t.sub)
                } else {
                    accountRows.forEach { (accName, exp, inc) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(accName, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("支出 ${formatCents(exp)} · 收入 ${formatCents(inc)}", fontSize = 12.sp, color = t.sub)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountsTabContent(stateSnap: FinanceSnapshot, ledgerId: String, vm: DayByDayViewModel) {
    val t = LocalTheme.current
    val accounts = stateSnap.accounts.filter { it.ledgerId == ledgerId && !it.isArchived }
    val totalBalance = accounts.sumOf { it.balanceCents }
    var showCreate by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Panel {
                Text("净资产总额", fontSize = 12.sp, color = t.sub)
                Text(formatCents(totalBalance), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { showCreate = true }) { Text("＋ 新增账户") }
            }
        }
        items(accounts, key = { it.id }) { acc ->
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(acc.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            if (acc.isDefaultExpense) {
                                Text("默认支出", fontSize = 11.sp, color = t.emphasis, modifier = Modifier.background(t.soft, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                        Text("初始余额 ${formatCents(acc.initialBalanceCents)}", fontSize = 12.sp, color = t.sub)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatCents(acc.balanceCents), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        if (!acc.isDefaultExpense) {
                            TextButton(onClick = { vm.setDefaultExpenseAccount(acc.id) }) { Text("设为默认", fontSize = 11.sp) }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var balanceText by remember { mutableStateOf("0") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("新建资金账户") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("账户名称") }, singleLine = true)
                    OutlinedTextField(
                        balanceText,
                        { balanceText = it },
                        label = { Text("初始余额（元）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val cents = parseYuanToCents(balanceText) ?: 0L
                        vm.createAccount(name, "custom", cents, false)
                        showCreate = false
                    }
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun BudgetsTabContent(
    fSnap: FinanceSnapshot,
    ledgerId: String,
    month: YearMonth,
    growthProjects: List<Project>,
    vm: DayByDayViewModel
) {
    val t = LocalTheme.current
    val progresses = remember(fSnap, ledgerId, month) { fSnap.budgetProgressForMonth(ledgerId, month) }
    val catsById = remember(fSnap.categories) { fSnap.categories.associateBy { it.id } }
    val projectsById = remember(growthProjects) { growthProjects.associateBy { it.id } }
    var showAdd by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${month.year}年${month.monthValue}月预算", fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { showAdd = true }) { Text("设置预算") }
                }
                if (progresses.isEmpty()) {
                    Text("本月预算：未设置", color = t.sub, fontSize = 13.sp)
                }
            }
        }
        items(progresses, key = { it.budget.id }) { p ->
            val label = when {
                p.budget.growthProjectId != null -> "档案预算 · ${projectsById[p.budget.growthProjectId]?.name ?: "项目"}"
                p.budget.categoryId != null -> "分类预算 · ${catsById[p.budget.categoryId]?.name ?: "分类"}"
                else -> "本月总预算"
            }
            val ratio = (p.spentCents.toFloat() / p.budget.amountCents.coerceAtLeast(1L)).coerceIn(0f, 1f)
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { vm.deleteBudget(p.budget.id) }) { Text("删除", fontSize = 12.sp) }
                }
                LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth().height(7.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("已用 ${formatCents(p.spentCents)} / ${formatCents(p.budget.amountCents)}", fontSize = 12.sp, color = t.sub)
                    Text(
                        if (p.isOverBudget) "超支 ${formatCents(p.overAmountCents)}" else "剩余 ${formatCents(p.remainingCents)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (p.isOverBudget) MaterialTheme.colorScheme.error else t.emphasis
                    )
                }
            }
        }
    }

    if (showAdd) {
        var amountText by remember { mutableStateOf("") }
        var selectedCatId by remember { mutableStateOf<String?>(null) }
        var selectedProjId by remember { mutableStateOf<String?>(null) }
        val expenseCats = fSnap.categories.filter { it.ledgerId == ledgerId && it.type == FinanceConsts.TX_EXPENSE && !it.isHidden }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("设置 ${month} 预算") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        amountText,
                        { amountText = it },
                        label = { Text("预算金额（元）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    Text("绑定对象（默认本月总预算）", fontSize = 12.sp, color = t.sub)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("总预算", selectedCatId == null && selectedProjId == null) {
                            selectedCatId = null; selectedProjId = null
                        }
                        expenseCats.forEach { cat ->
                            Chip(cat.name, selectedCatId == cat.id) { selectedCatId = cat.id; selectedProjId = null }
                        }
                        growthProjects.filter { it.archivedAt == null }.forEach { proj ->
                            Chip("档案:${proj.name}", selectedProjId == proj.id) { selectedProjId = proj.id; selectedCatId = null }
                        }
                    }
                }
            },
            confirmButton = {
                val cents = parseYuanToCents(amountText) ?: 0L
                TextButton(enabled = cents > 0L, onClick = {
                    vm.upsertBudget(month.toString(), cents, selectedCatId, selectedProjId)
                    showAdd = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun SavingsTabContent(fSnap: FinanceSnapshot, ledgerId: String, vm: DayByDayViewModel) {
    val t = LocalTheme.current
    val goals = fSnap.savingsGoals.filter { it.ledgerId == ledgerId }
    var showAdd by remember { mutableStateOf(false) }
    var depositTarget by remember { mutableStateOf<SavingsGoal?>(null) }

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("攒钱计划", fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { showAdd = true }) { Text("＋ 新建目标") }
                }
            }
        }
        items(goals, key = { it.id }) { goal ->
            val ratio = (goal.savedCents.toFloat() / goal.targetCents.coerceAtLeast(1L)).coerceIn(0f, 1f)
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(goal.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Row {
                        TextButton(onClick = { depositTarget = goal }) { Text("存入") }
                        TextButton(onClick = { vm.deleteSavingsGoal(goal.id) }) { Text("删除") }
                    }
                }
                LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth().height(7.dp))
                Text("已攒 ${formatCents(goal.savedCents)} / 目标 ${formatCents(goal.targetCents)}", fontSize = 12.sp, color = t.sub)
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var target by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("新建攒钱目标") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("目标名称") }, singleLine = true)
                    OutlinedTextField(target, { target = it }, label = { Text("目标金额（元）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                val cents = parseYuanToCents(target) ?: 0L
                TextButton(enabled = name.isNotBlank() && cents > 0L, onClick = {
                    vm.addSavingsGoal(name, cents)
                    showAdd = false
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("取消") } }
        )
    }

    depositTarget?.let { goal ->
        var amount by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { depositTarget = null },
            title = { Text("存入「${goal.name}」") },
            text = {
                OutlinedTextField(amount, { amount = it }, label = { Text("本次存入（元）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            },
            confirmButton = {
                val cents = parseYuanToCents(amount) ?: 0L
                TextButton(enabled = cents > 0L, onClick = {
                    vm.addSavingsDeposit(goal.id, cents)
                    depositTarget = null
                }) { Text("存入") }
            },
            dismissButton = { TextButton(onClick = { depositTarget = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun MoreFinanceTabContent(
    fSnap: FinanceSnapshot,
    ledgerId: String,
    vm: DayByDayViewModel,
    onWechatImport: () -> Unit,
    onCsvExport: () -> Unit
) {
    val t = LocalTheme.current
    var showNewLedger by remember { mutableStateOf(false) }
    var showNewCat by remember { mutableStateOf(false) }
    var showNewRecurring by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Panel {
                Text("账单导入与导出", fontWeight = FontWeight.Bold)
                Button(onClick = onWechatImport, modifier = Modifier.fillMaxWidth()) {
                    Text("导入微信账单（CSV / XLSX）")
                }
                OutlinedButton(onClick = onCsvExport, modifier = Modifier.fillMaxWidth()) {
                    Text("导出当前账本 CSV")
                }
            }
        }
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("多账本管理", fontWeight = FontWeight.Bold)
                    TextButton(onClick = { showNewLedger = true }) { Text("＋ 新账本") }
                }
                fSnap.ledgers.forEach { l ->
                    Text("• ${l.name}${if (l.id == ledgerId) "（当前）" else ""}", fontSize = 13.sp, color = t.sub)
                }
            }
        }
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("周期自动记账", fontWeight = FontWeight.Bold)
                    TextButton(onClick = { showNewRecurring = true }) { Text("＋ 新规则") }
                }
                val rules = fSnap.recurringRules.filter { it.ledgerId == ledgerId }
                if (rules.isEmpty()) Text("暂无周期记账规则", fontSize = 13.sp, color = t.sub)
                rules.forEach { r ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("${r.note.ifBlank { "周期记账" }} · ${formatCents(r.amountCents)}", fontSize = 13.sp)
                            Text("频率：${r.recurrenceRule}", fontSize = 11.sp, color = t.sub)
                        }
                        Switch(checked = r.isActive, onCheckedChange = { vm.toggleRecurring(r.id, it) })
                        IconButton(onClick = { vm.deleteRecurring(r.id) }) { Icon(Icons.Outlined.DeleteOutline, "删除") }
                    }
                }
            }
        }
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("收支分类管理", fontWeight = FontWeight.Bold)
                    TextButton(onClick = { showNewCat = true }) { Text("＋ 新分类") }
                }
                val cats = fSnap.categories.filter { it.ledgerId == ledgerId }
                Text("支出分类：${cats.filter { it.type == FinanceConsts.TX_EXPENSE && !it.isHidden }.joinToString("、") { it.name }}", fontSize = 12.sp, color = t.sub)
                Text("收入分类：${cats.filter { it.type == FinanceConsts.TX_INCOME && !it.isHidden }.joinToString("、") { it.name }}", fontSize = 12.sp, color = t.sub)
            }
        }
    }

    if (showNewLedger) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewLedger = false },
            title = { Text("新建账本") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("账本名称") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { vm.addLedger(name); showNewLedger = false }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { showNewLedger = false }) { Text("取消") } }
        )
    }

    if (showNewCat) {
        var name by remember { mutableStateOf("") }
        var isIncome by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showNewCat = false },
            title = { Text("新建收支分类") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Segment(listOf("支出", "收入"), if (isIncome) "收入" else "支出", compact = true) { isIncome = it == "收入" }
                    OutlinedTextField(name, { name = it }, label = { Text("分类名称") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    vm.createCategory(name, if (isIncome) FinanceConsts.TX_INCOME else FinanceConsts.TX_EXPENSE)
                    showNewCat = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showNewCat = false }) { Text("取消") } }
        )
    }

    if (showNewRecurring) {
        var note by remember { mutableStateOf("") }
        var amount by remember { mutableStateOf("") }
        var rule by remember { mutableStateOf("monthly") }
        val accounts = fSnap.accounts.filter { it.ledgerId == ledgerId && !it.isArchived }
        val defaultAcc = accounts.firstOrNull { it.isDefaultExpense } ?: accounts.firstOrNull()
        val expCat = fSnap.categories.firstOrNull { it.ledgerId == ledgerId && it.type == FinanceConsts.TX_EXPENSE }
        AlertDialog(
            onDismissRequest = { showNewRecurring = false },
            title = { Text("新建周期支出") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(note, { note = it }, label = { Text("说明（如房租/会员）") }, singleLine = true)
                    OutlinedTextField(amount, { amount = it }, label = { Text("金额（元）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    Segment(listOf("daily", "weekly", "monthly", "yearly"), rule, compact = true) { rule = it }
                }
            },
            confirmButton = {
                val cents = parseYuanToCents(amount) ?: 0L
                TextButton(enabled = cents > 0L && defaultAcc != null, onClick = {
                    vm.createRecurring(FinanceConsts.TX_EXPENSE, cents, defaultAcc!!.id, expCat?.id, note, rule)
                    showNewRecurring = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showNewRecurring = false }) { Text("取消") } }
        )
    }
}

@Composable
fun TransactionEditorDialog(
    state: DayByDayUiState,
    editing: FinanceTx?,
    growthProjects: List<Project>,
    onDismiss: () -> Unit,
    onSave: (
        type: Int,
        amountCents: Long,
        accountId: String,
        toAccountId: String?,
        categoryId: String?,
        note: String,
        occurredAtMillis: Long,
        growthProjectId: String?
    ) -> Unit
) {
    val t = LocalTheme.current
    val fSnap = state.finance
    val ledgerId = editing?.ledgerId ?: state.currentLedgerId
    val accounts = remember(fSnap.accounts, ledgerId) {
        fSnap.accounts.filter { it.ledgerId == ledgerId && !it.isArchived }
    }
    var txType by remember(editing) { mutableStateOf(editing?.type ?: FinanceConsts.TX_EXPENSE) }
    var amountText by remember(editing) {
        mutableStateOf(editing?.let { formatCents(it.amountCents, showSymbol = false) }.orEmpty())
    }
    var note by remember(editing) { mutableStateOf(editing?.note.orEmpty()) }
    var dateText by remember(editing) {
        mutableStateOf(editing?.localDate ?: LocalDate.now().toString())
    }
    var accountId by remember(editing, accounts) {
        mutableStateOf(editing?.accountId ?: accounts.firstOrNull { it.isDefaultExpense }?.id ?: accounts.firstOrNull()?.id.orEmpty())
    }
    var toAccountId by remember(editing, accounts) {
        mutableStateOf(editing?.toAccountId ?: accounts.firstOrNull { it.id != accountId }?.id)
    }
    val typeCategories = remember(fSnap.categories, ledgerId, txType) {
        fSnap.categories.filter { it.ledgerId == ledgerId && it.type == txType && !it.isHidden }
    }
    var categoryId by remember(editing, typeCategories) {
        mutableStateOf(
            editing?.categoryId?.takeIf { id -> typeCategories.any { it.id == id } }
                ?: typeCategories.firstOrNull()?.id
        )
    }
    var projectId by remember(editing) { mutableStateOf(editing?.growthProjectId) }

    val parsedCents = parseYuanToCents(amountText) ?: 0L
    val parsedMillis = remember(dateText) {
        runCatching {
            LocalDate.parse(dateText.trim()).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrElse { editing?.occurredAtMillis ?: System.currentTimeMillis() }
    }
    val valid = parsedCents > 0L && accountId.isNotEmpty() &&
        (txType != FinanceConsts.TX_TRANSFER || (toAccountId != null && toAccountId != accountId))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "记一笔" else "编辑账单") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Segment(
                    items = listOf("支出", "收入", "转账"),
                    selected = when (txType) {
                        FinanceConsts.TX_INCOME -> "收入"
                        FinanceConsts.TX_TRANSFER -> "转账"
                        else -> "支出"
                    },
                    compact = true
                ) { sel ->
                    txType = when (sel) {
                        "收入" -> FinanceConsts.TX_INCOME
                        "转账" -> FinanceConsts.TX_TRANSFER
                        else -> FinanceConsts.TX_EXPENSE
                    }
                }
                OutlinedTextField(
                    amountText,
                    { amountText = it },
                    label = { Text("金额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (txType != FinanceConsts.TX_TRANSFER && typeCategories.isNotEmpty()) {
                    Text("分类", fontSize = 12.sp, color = t.sub)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        typeCategories.forEach { cat ->
                            Chip(cat.name, categoryId == cat.id) { categoryId = cat.id }
                        }
                    }
                }
                Text(if (txType == FinanceConsts.TX_TRANSFER) "转出账户" else "账户", fontSize = 12.sp, color = t.sub)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    accounts.forEach { acc ->
                        Chip(acc.name, accountId == acc.id) { accountId = acc.id }
                    }
                }
                if (txType == FinanceConsts.TX_TRANSFER) {
                    Text("转入账户", fontSize = 12.sp, color = t.sub)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        accounts.filter { it.id != accountId }.forEach { acc ->
                            Chip(acc.name, toAccountId == acc.id) { toAccountId = acc.id }
                        }
                    }
                }
                OutlinedTextField(
                    note,
                    { note = it },
                    label = { Text("备注") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    dateText,
                    { dateText = it },
                    label = { Text("日期 (yyyy-MM-dd)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (growthProjects.isNotEmpty() && txType == FinanceConsts.TX_EXPENSE) {
                    Text("关联成长档案（可选）", fontSize = 12.sp, color = t.sub)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("不关联", projectId == null) { projectId = null }
                        growthProjects.filter { it.archivedAt == null }.forEach { proj ->
                            Chip(proj.name, projectId == proj.id) { projectId = proj.id }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                onClick = {
                    onSave(
                        txType,
                        parsedCents,
                        accountId,
                        if (txType == FinanceConsts.TX_TRANSFER) toAccountId else null,
                        if (txType == FinanceConsts.TX_TRANSFER) null else categoryId,
                        note,
                        parsedMillis,
                        if (txType == FinanceConsts.TX_EXPENSE) projectId else null
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun DailyBars(values: List<Long>) {
    val t = LocalTheme.current
    val peak = values.max()
    var selected by remember(values) { mutableIntStateOf(values.indexOf(peak)) }
    Text("${selected + 1} 日  ·  ${formatCents(values[selected])}" +
        if (values[selected] == peak) "   本月最高" else "", color = t.emphasis, fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth().height(96.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { index, value ->
            Box(Modifier.weight(1f).fillMaxHeight()
                .semantics { contentDescription = "${index + 1}日 ${formatCents(value)}" }
                .clickable { selected = index }.padding(horizontal = 1.dp),
                contentAlignment = Alignment.BottomCenter) {
                val color = if (index == selected) t.accent else t.chart[0].copy(alpha = .48f)
                Box(Modifier.fillMaxWidth().fillMaxHeight(value.toFloat() / peak)
                    .background(color, RoundedCornerShape(4.dp)))
                if (value == 0L) Box(Modifier.fillMaxWidth().height(2.dp)
                    .background(if (index == selected) t.accent else t.line))
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(1, 8, 15, 22, values.size).forEach { Text("${it}日", fontSize = 11.sp, color = t.sub) }
    }
}
