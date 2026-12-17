package com.growtharchive.data

import androidx.room.InvalidationTracker
import androidx.room.withTransaction
import com.growtharchive.domain.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class FinanceTxInput(
    val type: Int,
    val amountCents: Long,
    val accountId: String,
    val ledgerId: String,
    val note: String = "",
    val occurredAtMillis: Long = System.currentTimeMillis(),
    val categoryId: String? = null,
    val subCategoryId: String? = null,
    val toAccountId: String? = null,
    val source: String = FinanceConsts.SOURCE_MANUAL,
    val operationId: String? = null,
    val growthProjectId: String? = null
)

data class BudgetProgress(
    val budget: FinanceBudget,
    val spentCents: Long
) {
    val remainingCents: Long get() = budget.amountCents - spentCents
    val isOverBudget: Boolean get() = spentCents > budget.amountCents
    val overAmountCents: Long get() = (spentCents - budget.amountCents).coerceAtLeast(0L)
}

data class FinanceSnapshot(
    val ledgers: List<FinanceLedger> = emptyList(),
    val accounts: List<FinanceAccount> = emptyList(),
    val categories: List<FinanceCategory> = emptyList(),
    val transactions: List<FinanceTx> = emptyList(),
    val budgets: List<FinanceBudget> = emptyList(),
    val savingsGoals: List<SavingsGoal> = emptyList(),
    val recurringRules: List<RecurringTx> = emptyList(),
    val agents: List<AiAgent> = emptyList(),
    val sessions: List<ChatSession> = emptyList()
) {
    fun activeTransactions(ledgerId: String): List<FinanceTx> =
        transactions.filter { it.ledgerId == ledgerId && it.deletedAt == null }
            .sortedWith(compareByDescending<FinanceTx> { it.occurredAtMillis }.thenByDescending { it.createdAt })

    fun deletedTransactions(ledgerId: String): List<FinanceTx> =
        transactions.filter { it.ledgerId == ledgerId && it.deletedAt != null }
            .sortedByDescending { it.deletedAt ?: 0L }

    fun monthExpenseCents(ledgerId: String, ym: YearMonth): Long {
        val prefix = ym.toString()
        return transactions.filter {
            it.ledgerId == ledgerId && it.deletedAt == null &&
                it.type == FinanceConsts.TX_EXPENSE && it.localDate.startsWith(prefix)
        }.sumOf { it.amountCents }
    }

    fun monthIncomeCents(ledgerId: String, ym: YearMonth): Long {
        val prefix = ym.toString()
        return transactions.filter {
            it.ledgerId == ledgerId && it.deletedAt == null &&
                it.type == FinanceConsts.TX_INCOME && it.localDate.startsWith(prefix)
        }.sumOf { it.amountCents }
    }

    fun dailyCents(ledgerId: String, type: Int, start: LocalDate, days: Int): List<Long> {
        val first = start.toString()
        val end = start.plusDays(days.toLong()).toString()
        val totals = transactions.asSequence()
            .filter { it.ledgerId == ledgerId && it.deletedAt == null && it.type == type &&
                it.localDate >= first && it.localDate < end }
            .groupingBy { it.localDate }.fold(0L) { sum, tx -> sum + tx.amountCents }
        return List(days) { totals[start.plusDays(it.toLong()).toString()] ?: 0L }
    }

    fun dayExpenseCents(ledgerId: String, date: String): Long =
        transactions.filter {
            it.ledgerId == ledgerId && it.deletedAt == null &&
                it.type == FinanceConsts.TX_EXPENSE && it.localDate == date
        }.sumOf { it.amountCents }

    fun dayIncomeCents(ledgerId: String, date: String): Long =
        transactions.filter {
            it.ledgerId == ledgerId && it.deletedAt == null &&
                it.type == FinanceConsts.TX_INCOME && it.localDate == date
        }.sumOf { it.amountCents }

    fun monthRemainingBudgetCents(ledgerId: String, ym: YearMonth): Long? {
        val totalBudget = budgets.firstOrNull {
            it.ledgerId == ledgerId && it.yearMonth == ym.toString() &&
                it.categoryId == null && it.growthProjectId == null
        } ?: return null
        return totalBudget.amountCents - monthExpenseCents(ledgerId, ym)
    }

    fun budgetProgressForMonth(ledgerId: String, ym: YearMonth): List<BudgetProgress> {
        val prefix = ym.toString()
        val monthBudgets = budgets.filter { it.ledgerId == ledgerId && it.yearMonth == prefix }
        if (monthBudgets.isEmpty()) return emptyList()
        val monthExpenses = transactions.filter {
            it.ledgerId == ledgerId && it.deletedAt == null &&
                it.type == FinanceConsts.TX_EXPENSE && it.localDate.startsWith(prefix)
        }
        val totalSpent = monthExpenses.sumOf { it.amountCents }
        val byCat = mutableMapOf<String, Long>()
        val byProject = mutableMapOf<String, Long>()
        monthExpenses.forEach { tx ->
            tx.categoryId?.let { byCat[it] = (byCat[it] ?: 0L) + tx.amountCents }
            tx.subCategoryId?.let { byCat[it] = (byCat[it] ?: 0L) + tx.amountCents }
            tx.growthProjectId?.let { byProject[it] = (byProject[it] ?: 0L) + tx.amountCents }
        }
        return monthBudgets.map { b ->
            val spent = when {
                b.growthProjectId != null -> byProject[b.growthProjectId] ?: 0L
                b.categoryId != null -> byCat[b.categoryId] ?: 0L
                else -> totalSpent
            }
            BudgetProgress(b, spent)
        }
    }
}

class FinanceRepository(private val db: ArchiveDatabase) {
    private val dao = db.financeDao()
    internal val lock = Mutex()

    companion object {
        val EXPENSE_CATEGORIES = listOf(
            "餐饮", "水果", "零食", "饮品", "购物", "交通", "住房", "娱乐",
            "学习", "医疗", "日用品", "通讯", "人情", "其他"
        )
        val INCOME_CATEGORIES = listOf(
            "工资", "奖金", "兼职", "红包", "理财", "退款", "其他"
        )
        val PRESET_ACCOUNTS = listOf(
            Triple("微信", "wechat", true),
            Triple("支付宝", "alipay", false),
            Triple("银行卡", "bank", false),
            Triple("现金", "cash", false),
            Triple("其他", "other", false)
        )
        val PRESET_AGENTS = listOf(
            listOf(
                "preset_flatterer",
                "谄媚大臣",
                "古风、幽默、极其恭敬，称呼用户为陛下，说话略带戏剧性。",
                "assets/pets/cat_00.png"
            ),
            listOf(
                "preset_official",
                "理智文官",
                "理性、冷静、专业、注重效率，擅长财务与成长分析，表达简洁准确。",
                "assets/pets/penguin_00.png"
            ),
            listOf(
                "preset_princess",
                "傲娇皇妹",
                "活泼、傲娇、略带毒舌但关心用户，对话自然有个性。",
                "assets/pets/rabbit_00.png"
            )
        )
    }

    internal suspend fun <T> tx(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock { db.withTransaction { block() } }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeChanges(): Flow<Unit> = callbackFlow {
        val observer = object : InvalidationTracker.Observer(
            "finance_ledger", "finance_account", "finance_category", "finance_tx",
            "finance_budget", "savings_goal", "recurring_tx", "finance_tag",
            "finance_tx_tag", "ai_agent", "chat_session", "chat_message", "ai_operation"
        ) {
            override fun onInvalidated(tables: Set<String>) {
                trySend(Unit)
            }
        }
        db.invalidationTracker.addObserver(observer)
        trySend(Unit)
        awaitClose { db.invalidationTracker.removeObserver(observer) }
    }.flowOn(Dispatchers.IO)

    suspend fun initialize() = tx {
        seedDefaultDataInTx()
        generateDueRecurringInTx(System.currentTimeMillis())
    }

    internal suspend fun seedDefaultDataInTx() {
        val ledgers = dao.ledgerRows()
        val ledgerId = if (ledgers.isEmpty()) {
            val defaultLedger = FinanceLedger(
                id = FinanceConsts.DEFAULT_LEDGER_ID,
                name = "我的账本",
                description = "默认账本"
            )
            dao.insert(defaultLedger)
            defaultLedger.id
        } else {
            ledgers.first().id
        }
        seedLedgerDefaultsInTx(ledgerId)
        seedPresetAgentsInTx()
    }

    internal suspend fun seedLedgerDefaultsInTx(ledgerId: String) {
        if (dao.categoriesForLedger(ledgerId).isEmpty()) {
            EXPENSE_CATEGORIES.forEachIndexed { idx, name ->
                dao.insert(
                    FinanceCategory(
                        id = newId(),
                        ledgerId = ledgerId,
                        name = name,
                        type = FinanceConsts.TX_EXPENSE,
                        sortOrder = idx,
                        isPreset = true
                    )
                )
            }
            INCOME_CATEGORIES.forEachIndexed { idx, name ->
                dao.insert(
                    FinanceCategory(
                        id = newId(),
                        ledgerId = ledgerId,
                        name = name,
                        type = FinanceConsts.TX_INCOME,
                        sortOrder = idx,
                        isPreset = true
                    )
                )
            }
        }
        if (dao.accountsForLedger(ledgerId).isEmpty()) {
            PRESET_ACCOUNTS.forEach { (name, type, isDef) ->
                dao.insert(
                    FinanceAccount(
                        id = newId(),
                        ledgerId = ledgerId,
                        name = name,
                        type = type,
                        iconName = type,
                        isDefaultExpense = isDef
                    )
                )
            }
        }
    }

    internal suspend fun seedPresetAgentsInTx() {
        if (dao.agentRows().isEmpty()) {
            PRESET_AGENTS.forEachIndexed { idx, item ->
                dao.insert(
                    AiAgent(
                        id = item[0],
                        name = item[1],
                        description = item[2],
                        personality = item[2],
                        avatarPath = item[3],
                        greeting = "你好！把今天的经历、花销或想问的问题直接告诉我就好。",
                        isPreset = true,
                        isDefault = idx == 0,
                        sortOrder = idx
                    )
                )
            }
        }
    }

    suspend fun snapshot(): FinanceSnapshot = tx {
        FinanceSnapshot(
            ledgers = dao.ledgerRows(),
            accounts = dao.accountRows(),
            categories = dao.categoryRows(),
            transactions = dao.txRows(),
            budgets = dao.budgetRows(),
            savingsGoals = dao.savingsGoalRows(),
            recurringRules = dao.recurringRows(),
            agents = dao.agentRows(),
            sessions = dao.sessionRows()
        )
    }

    suspend fun addLedger(name: String, description: String = ""): String = tx {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 40) { "账本名称不能为空且不超过 40 字" }
        val row = FinanceLedger(id = newId(), name = clean, description = description.trim())
        dao.insert(row)
        seedLedgerDefaultsInTx(row.id)
        row.id
    }

    suspend fun createAccount(
        ledgerId: String,
        name: String,
        type: String = "other",
        initialBalanceCents: Long = 0L,
        isDefaultExpense: Boolean = false
    ): String = tx {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 40) { "账户名称不能为空且不超过 40 字" }
        if (isDefaultExpense) {
            dao.accountsForLedger(ledgerId).filter { it.isDefaultExpense }.forEach {
                dao.update(it.copy(isDefaultExpense = false, updatedAt = now()))
            }
        }
        val row = FinanceAccount(
            id = newId(),
            ledgerId = ledgerId,
            name = clean,
            type = type,
            initialBalanceCents = initialBalanceCents,
            balanceCents = initialBalanceCents,
            iconName = type,
            isDefaultExpense = isDefaultExpense
        )
        dao.insert(row)
        row.id
    }

    suspend fun setDefaultExpenseAccount(ledgerId: String, accountId: String) = tx {
        dao.accountsForLedger(ledgerId).forEach { acc ->
            val target = acc.id == accountId
            if (acc.isDefaultExpense != target) {
                dao.update(acc.copy(isDefaultExpense = target, updatedAt = now()))
            }
        }
    }

    suspend fun createCategory(
        ledgerId: String,
        name: String,
        type: Int,
        parentId: String? = null
    ): String = tx {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 30) { "分类名称不能为空且不超过 30 字" }
        val existing = dao.categoriesForLedger(ledgerId).filter { it.type == type && it.parentId == parentId }
        require(existing.none { it.name == clean }) { "分类「$clean」已存在" }
        val row = FinanceCategory(
            id = newId(),
            ledgerId = ledgerId,
            name = clean,
            type = type,
            parentId = parentId,
            sortOrder = existing.size,
            isPreset = false
        )
        dao.insert(row)
        row.id
    }

    suspend fun toggleCategoryHidden(categoryId: String, hidden: Boolean) = tx {
        val row = requireNotNull(dao.category(categoryId)) { "分类不存在" }
        dao.update(row.copy(isHidden = hidden, updatedAt = now()))
    }

    suspend fun addTransaction(input: FinanceTxInput): String = addBatch(listOf(input)).first()

    suspend fun addBatch(inputs: List<FinanceTxInput>): List<String> = tx {
        addBatchInTx(inputs)
    }

    internal suspend fun addBatchInTx(inputs: List<FinanceTxInput>): List<String> {
        val ids = mutableListOf<String>()
        for (input in inputs) {
            require(input.amountCents > 0L) { "金额必须大于 0" }
            if (input.type == FinanceConsts.TX_TRANSFER) {
                require(input.toAccountId != null && input.toAccountId != input.accountId) {
                    "转账必须选择不同的转入账户"
                }
            }
            val opId = input.operationId?.takeIf { it.isNotBlank() }
            if (opId != null) {
                val existing = dao.txByOperationId(opId)
                if (existing != null) {
                    ids.add(existing.id)
                    continue
                }
            }
            val date = Instant.ofEpochMilli(input.occurredAtMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .toString()
            val row = FinanceTx(
                id = newId(),
                ledgerId = input.ledgerId,
                type = input.type,
                amountCents = input.amountCents,
                categoryId = if (input.type == FinanceConsts.TX_TRANSFER) null else input.categoryId,
                subCategoryId = if (input.type == FinanceConsts.TX_TRANSFER) null else input.subCategoryId,
                accountId = input.accountId,
                toAccountId = if (input.type == FinanceConsts.TX_TRANSFER) input.toAccountId else null,
                note = input.note.trim(),
                occurredAtMillis = input.occurredAtMillis,
                localDate = date,
                source = input.source,
                operationId = opId,
                growthProjectId = input.growthProjectId
            )
            dao.insert(row)
            applyBalanceDeltaInTx(row.accountId, row.toAccountId, row.type, row.amountCents)
            ids.add(row.id)
        }
        return ids
    }

    suspend fun updateTransaction(
        txId: String,
        type: Int? = null,
        amountCents: Long? = null,
        accountId: String? = null,
        toAccountId: String? = null,
        categoryId: String? = null,
        clearCategory: Boolean = false,
        note: String? = null,
        occurredAtMillis: Long? = null,
        growthProjectId: String? = null,
        clearProjectLink: Boolean = false
    ) = tx {
        val row = requireNotNull(dao.tx(txId)) { "账单不存在" }
        require(row.deletedAt == null) { "已删除账单不可直接编辑，请先恢复" }
        val newType = type ?: row.type
        val newAmount = amountCents ?: row.amountCents
        require(newAmount > 0L) { "金额必须大于 0" }
        val newAcc = accountId ?: row.accountId
        val newToAcc = if (newType == FinanceConsts.TX_TRANSFER) (toAccountId ?: row.toAccountId) else null
        if (newType == FinanceConsts.TX_TRANSFER) {
            require(newToAcc != null && newToAcc != newAcc) { "转账必须选择不同的转入账户" }
        }
        // Reverse old balance effect, then apply new balance effect atomically.
        applyBalanceDeltaInTx(row.accountId, row.toAccountId, row.type, -row.amountCents)
        applyBalanceDeltaInTx(newAcc, newToAcc, newType, newAmount)
        val newMillis = occurredAtMillis ?: row.occurredAtMillis
        val newDate = Instant.ofEpochMilli(newMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .toString()
        val newCat = when {
            newType == FinanceConsts.TX_TRANSFER -> null
            clearCategory -> null
            categoryId != null -> categoryId
            else -> row.categoryId
        }
        val newProject = when {
            clearProjectLink -> null
            growthProjectId != null -> growthProjectId
            else -> row.growthProjectId
        }
        dao.update(
            row.copy(
                type = newType,
                amountCents = newAmount,
                accountId = newAcc,
                toAccountId = newToAcc,
                categoryId = newCat,
                note = note?.trim() ?: row.note,
                occurredAtMillis = newMillis,
                localDate = newDate,
                growthProjectId = newProject,
                updatedAt = now()
            )
        )
    }

    suspend fun linkProject(txId: String, growthProjectId: String?) = tx {
        val row = requireNotNull(dao.tx(txId)) { "账单不存在" }
        dao.update(row.copy(growthProjectId = growthProjectId, updatedAt = now()))
    }

    suspend fun softDelete(txId: String, deletedBy: String = "manual", deletionSource: String? = null) = tx {
        softDeleteInTx(txId, deletedBy, deletionSource)
    }

    internal suspend fun softDeleteInTx(txId: String, deletedBy: String, deletionSource: String?) {
        val row = requireNotNull(dao.tx(txId)) { "账单不存在" }
        if (row.deletedAt != null) return
        applyBalanceDeltaInTx(row.accountId, row.toAccountId, row.type, -row.amountCents)
        dao.update(
            row.copy(
                deletedAt = now(),
                deletedBy = deletedBy,
                deletionSource = deletionSource,
                updatedAt = now()
            )
        )
    }

    suspend fun restore(txId: String) = tx {
        restoreInTx(txId)
    }

    internal suspend fun restoreInTx(txId: String) {
        val row = requireNotNull(dao.tx(txId)) { "账单不存在" }
        if (row.deletedAt == null) return
        applyBalanceDeltaInTx(row.accountId, row.toAccountId, row.type, row.amountCents)
        dao.update(
            row.copy(
                deletedAt = null,
                deletedBy = null,
                deletionSource = null,
                updatedAt = now()
            )
        )
    }

    internal suspend fun applyBalanceDeltaInTx(
        accountId: String,
        toAccountId: String?,
        type: Int,
        signedAmountCents: Long
    ) {
        val from = requireNotNull(dao.account(accountId)) { "账户不存在：$accountId" }
        when (type) {
            FinanceConsts.TX_EXPENSE -> {
                dao.update(from.copy(balanceCents = from.balanceCents - signedAmountCents, updatedAt = now()))
            }
            FinanceConsts.TX_INCOME -> {
                dao.update(from.copy(balanceCents = from.balanceCents + signedAmountCents, updatedAt = now()))
            }
            FinanceConsts.TX_TRANSFER -> {
                val to = requireNotNull(toAccountId?.let { dao.account(it) }) { "目标账户不存在" }
                dao.update(from.copy(balanceCents = from.balanceCents - signedAmountCents, updatedAt = now()))
                dao.update(to.copy(balanceCents = to.balanceCents + signedAmountCents, updatedAt = now()))
            }
            else -> error("未知交易类型: $type")
        }
    }

    suspend fun upsertBudget(
        ledgerId: String,
        yearMonth: String,
        amountCents: Long,
        categoryId: String? = null,
        growthProjectId: String? = null
    ): String = tx {
        require(Regex("^\\d{4}-(0[1-9]|1[0-2])$").matches(yearMonth)) { "月份格式应为 yyyy-MM" }
        require(amountCents > 0L) { "预算金额必须大于 0" }
        val existing = dao.budgetsForMonth(ledgerId, yearMonth)
            .firstOrNull { it.categoryId == categoryId && it.growthProjectId == growthProjectId }
        if (existing != null) {
            dao.update(existing.copy(amountCents = amountCents, updatedAt = now()))
            existing.id
        } else {
            val row = FinanceBudget(
                id = newId(),
                ledgerId = ledgerId,
                categoryId = categoryId,
                growthProjectId = growthProjectId,
                yearMonth = yearMonth,
                amountCents = amountCents
            )
            dao.insert(row)
            row.id
        }
    }

    suspend fun deleteBudget(budgetId: String) = tx {
        dao.budget(budgetId)?.let { dao.delete(it) }
    }

    suspend fun addSavingsGoal(ledgerId: String, name: String, targetCents: Long, savedCents: Long = 0L): String = tx {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 40) { "攒钱计划名称不能为空" }
        require(targetCents > 0L) { "目标金额必须大于 0" }
        require(savedCents in 0L..targetCents) { "已攒金额必须在 0 与目标金额之间" }
        val row = SavingsGoal(
            id = newId(),
            ledgerId = ledgerId,
            name = clean,
            targetCents = targetCents,
            savedCents = savedCents
        )
        dao.insert(row)
        row.id
    }

    suspend fun addSavingsDeposit(goalId: String, deltaCents: Long) = tx {
        require(deltaCents > 0L) { "攒钱金额必须大于 0" }
        val row = requireNotNull(dao.savingsGoal(goalId)) { "攒钱计划不存在" }
        val next = row.savedCents + deltaCents
        require(next <= row.targetCents) { "累计已攒金额不能超过目标金额" }
        dao.update(row.copy(savedCents = next, updatedAt = now()))
    }

    suspend fun deleteSavingsGoal(goalId: String) = tx {
        dao.savingsGoal(goalId)?.let { dao.delete(it) }
    }

    suspend fun createRecurring(
        ledgerId: String,
        type: Int,
        amountCents: Long,
        accountId: String,
        toAccountId: String? = null,
        categoryId: String? = null,
        note: String = "",
        rule: String,
        nextOccurrenceMillis: Long
    ): String = tx {
        require(amountCents > 0L) { "金额必须大于 0" }
        require(rule in setOf("daily", "weekly", "monthly", "yearly")) { "不支持的周期：$rule" }
        val row = RecurringTx(
            id = newId(),
            ledgerId = ledgerId,
            type = type,
            amountCents = amountCents,
            categoryId = categoryId,
            accountId = accountId,
            toAccountId = toAccountId,
            note = note.trim(),
            recurrenceRule = rule,
            nextOccurrenceMillis = nextOccurrenceMillis,
            isActive = true
        )
        dao.insert(row)
        generateDueRecurringInTx(System.currentTimeMillis())
        row.id
    }

    suspend fun toggleRecurring(id: String, active: Boolean) = tx {
        val row = requireNotNull(dao.recurring(id)) { "周期规则不存在" }
        dao.update(row.copy(isActive = active, updatedAt = now()))
    }

    suspend fun deleteRecurring(id: String) = tx {
        dao.recurring(id)?.let { dao.delete(it) }
    }

    suspend fun generateDueRecurring(nowMillis: Long = System.currentTimeMillis()): Int = tx {
        generateDueRecurringInTx(nowMillis)
    }

    private suspend fun generateDueRecurringInTx(nowMillis: Long, maxPerRule: Int = 12): Int {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        var generated = 0
        for (rule in dao.recurringRows()) {
            if (!rule.isActive) continue
            if (dao.account(rule.accountId) == null) continue
            var scheduled = Instant.ofEpochMilli(rule.nextOccurrenceMillis).atZone(zone).toLocalDate()
            var count = 0
            while (!scheduled.isAfter(today) && count < maxPerRule) {
                val scheduledMillis = scheduled.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
                val opId = "rec:${rule.id}:$scheduled"
                if (dao.txByOperationId(opId) == null) {
                    addBatchInTx(
                        listOf(
                            FinanceTxInput(
                                type = rule.type,
                                amountCents = rule.amountCents,
                                accountId = rule.accountId,
                                toAccountId = rule.toAccountId,
                                ledgerId = rule.ledgerId,
                                categoryId = rule.categoryId,
                                note = rule.note.ifBlank { "周期自动记账" },
                                occurredAtMillis = scheduledMillis,
                                source = FinanceConsts.SOURCE_RECURRING,
                                operationId = opId
                            )
                        )
                    )
                    generated++
                }
                scheduled = when (rule.recurrenceRule) {
                    "daily" -> scheduled.plusDays(1)
                    "weekly" -> scheduled.plusWeeks(1)
                    "monthly" -> scheduled.plusMonths(1)
                    "yearly" -> scheduled.plusYears(1)
                    else -> scheduled.plusMonths(1)
                }
                count++
            }
            val nextMillis = scheduled.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            if (nextMillis != rule.nextOccurrenceMillis) {
                dao.update(rule.copy(nextOccurrenceMillis = nextMillis, updatedAt = now()))
            }
        }
        return generated
    }

    suspend fun saveAgent(agent: AiAgent): String = tx {
        val cleanName = agent.name.trim()
        require(cleanName.isNotEmpty() && cleanName.length <= 40) { "角色名称不能为空且不超过 40 字" }
        val existing = dao.agent(agent.id)
        if (agent.isDefault) {
            dao.agentRows().filter { it.isDefault && it.id != agent.id }.forEach {
                dao.update(it.copy(isDefault = false, updatedAt = now()))
            }
        }
        val toSave = agent.copy(name = cleanName, updatedAt = now())
        if (existing == null) dao.insert(toSave) else dao.update(toSave)
        toSave.id
    }

    suspend fun deleteAgent(agentId: String) = tx {
        val row = requireNotNull(dao.agent(agentId)) { "角色不存在" }
        require(!row.isPreset) { "预设角色不可删除" }
        dao.delete(row)
        val remaining = dao.agentRows()
        if (remaining.isNotEmpty() && remaining.none { it.isDefault }) {
            dao.update(remaining.first().copy(isDefault = true, updatedAt = now()))
        }
    }

    suspend fun createSession(agentId: String, title: String = "新会话"): ChatSession = tx {
        val row = ChatSession(id = newId(), agentId = agentId, title = title)
        dao.insert(row)
        row
    }

    suspend fun messagesForSession(sessionId: String): List<ChatMessage> = tx {
        dao.messagesForSession(sessionId)
    }

    suspend fun appendMessage(
        sessionId: String,
        role: String,
        content: String,
        batchId: String? = null,
        operationId: String? = null,
        status: String = "done"
    ): ChatMessage = tx {
        val msg = ChatMessage(
            id = newId(),
            sessionId = sessionId,
            role = role,
            content = content,
            batchId = batchId,
            operationId = operationId,
            status = status
        )
        saveMessages(msg)
        msg
    }

    suspend fun appendLocalExchange(sessionId: String, question: String, answer: String, batchId: String? = null): List<ChatMessage> = tx {
        saveExchangeInTx(sessionId, question, answer, batchId)
    }

    internal suspend fun saveExchangeInTx(
        sessionId: String, question: String, answer: String, batchId: String?, operationId: String? = null
    ): List<ChatMessage> {
        val user = ChatMessage(newId(), sessionId, "user", question)
        val reply = ChatMessage(newId(), sessionId, "assistant", answer, batchId = batchId,
            operationId = operationId, createdAt = user.createdAt + 1)
        saveMessages(user, reply)
        return listOf(user, reply)
    }

    private suspend fun saveMessages(first: ChatMessage, reply: ChatMessage? = null) {
        dao.insert(first)
        if (reply != null) dao.insert(reply)
        dao.session(first.sessionId)?.let { session ->
            val title = if (session.title == "新会话" && first.role == "user" && first.content.isNotBlank()) {
                first.content.trim().take(16)
            } else session.title
            dao.update(session.copy(title = title, lastMessageAt = (reply ?: first).createdAt, updatedAt = now()))
        }
    }

    fun exportTransactionsCsv(ledgerId: String, snap: FinanceSnapshot): String {
        val accountsById = snap.accounts.associateBy { it.id }
        val categoriesById = snap.categories.associateBy { it.id }
        val txs = snap.activeTransactions(ledgerId)
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append("日期,类型,分类,账户,转入账户,金额(元),备注,来源\n")
        for (t in txs) {
            val typeStr = when (t.type) {
                FinanceConsts.TX_EXPENSE -> "支出"
                FinanceConsts.TX_INCOME -> "收入"
                else -> "转账"
            }
            val catStr = categoriesById[t.categoryId]?.name.orEmpty()
            val accStr = accountsById[t.accountId]?.name.orEmpty()
            val toAccStr = t.toAccountId?.let { accountsById[it]?.name }.orEmpty()
            val amtStr = formatCents(t.amountCents, showSymbol = false)
            sb.append(
                listOf(t.localDate, typeStr, catStr, accStr, toAccStr, amtStr, t.note, t.source)
                    .joinToString(",") { safeCsvCell(it) }
            ).append('\n')
        }
        return sb.toString()
    }

    private fun safeCsvCell(value: String): String {
        val trimmed = value.trimStart()
        val guarded = if (trimmed.isNotEmpty() && trimmed[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$value"
        } else value
        return "\"" + guarded.replace("\"", "\"\"") + "\""
    }
}
