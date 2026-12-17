package com.growtharchive.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.growtharchive.ai.*
import com.growtharchive.data.*
import com.growtharchive.debug.DebugDemoSeeder
import com.growtharchive.domain.newId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class PendingDraftBatch(
    val requestId: String,
    val sourceInput: String,
    val replyText: String,
    val drafts: List<AiPendingDraft>,
    val committedOperationId: String? = null,
    val undone: Boolean = false,
    val lastRemoved: Pair<Int, AiPendingDraft>? = null
)

data class DayByDayUiState(
    val loading: Boolean = true,
    val finance: FinanceSnapshot = FinanceSnapshot(),
    val currentLedgerId: String = FinanceConsts.DEFAULT_LEDGER_ID,
    val currentAgentId: String = FinanceConsts.DEFAULT_AGENT_ID,
    val currentSessionId: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val savedEntries: Map<String, SavedEntries> = emptyMap(),
    val pendingBatch: PendingDraftBatch? = null,
    val lastDiscardedBatch: PendingDraftBatch? = null,
    val restorableUndoneOps: Set<String> = emptySet(),
    val aiDraftInput: String = "",
    val aiBusy: Boolean = false,
    val aiSending: Boolean = false,
    val localReplyPending: Boolean = false,
    val aiPreview: String = "",
    val aiError: String? = null,
    val hasApiKey: Boolean = false,
    val financeBusy: Boolean = false,
    val financeNotice: String? = null,
    val lastDeletedTxId: String? = null,
    val wechatPlan: WechatImportPlan? = null,
    val migrationReport: LegacyAccountingMigrationReport? = null
)

class DayByDayViewModel(app: Application) : AndroidViewModel(app) {
    private val c = (app as GrowthApplication).container
    private val finance = c.finance
    private val aiCommit = c.aiCommit
    private val aiQuery = c.aiQuery
    private val legacyMigration = c.legacyMigration

    private val _ui = MutableStateFlow(DayByDayUiState())
    val ui: StateFlow<DayByDayUiState> = _ui.asStateFlow()

    private val commitLock = Mutex()
    private val committedDraftCache = mutableMapOf<String, PendingDraftBatch>()

    init {
        viewModelScope.launch {
            try {
                finance.initialize()
                refreshFinance()
                _ui.update { it.copy(hasApiKey = c.aiKeyStore.getApiKey().isNotBlank(), loading = false) }
            } catch (e: Exception) {
                _ui.update { it.copy(financeNotice = e.message ?: "记账模块初始化失败", loading = false) }
            }
        }
        viewModelScope.launch {
            c.preferences.flow.collect { p ->
                _ui.update {
                    it.copy(
                        currentLedgerId = p.currentLedgerId,
                        currentAgentId = p.currentAgentId
                    )
                }
            }
        }
        viewModelScope.launch {
            finance.observeChanges().collect {
                runCatching { refreshFinance() }
            }
        }
    }

    suspend fun refreshFinance() {
        val requestedSession = _ui.value.currentSessionId
        val snap = finance.snapshot()
        val ledgerId = _ui.value.currentLedgerId.let { cur ->
            if (snap.ledgers.any { it.id == cur }) cur else snap.ledgers.firstOrNull()?.id ?: FinanceConsts.DEFAULT_LEDGER_ID
        }
        val agentId = _ui.value.currentAgentId.let { cur ->
            if (snap.agents.any { it.id == cur }) cur else snap.agents.firstOrNull()?.id ?: FinanceConsts.DEFAULT_AGENT_ID
        }
        var sessionId = requestedSession
        if (sessionId == null || snap.sessions.none { it.id == sessionId }) {
            val existing = snap.sessions.firstOrNull { it.agentId == agentId } ?: snap.sessions.firstOrNull()
            sessionId = existing?.id ?: finance.createSession(agentId, "日常对话").id
        }
        val msgs = finance.messagesForSession(sessionId)
        val saved = if (msgs.any { it.operationId != null }) aiCommit.savedEntries(sessionId) else emptyMap()
        val refreshedSnap = if (snap.sessions.none { it.id == sessionId }) finance.snapshot() else snap
        _ui.update {
            if (it.currentSessionId != requestedSession) return@update it
            it.copy(
                finance = refreshedSnap,
                currentLedgerId = ledgerId,
                currentAgentId = agentId,
                currentSessionId = sessionId,
                messages = msgs, savedEntries = saved
            )
        }
    }

    fun clearFinanceNotice() { _ui.update { it.copy(financeNotice = null) } }
    fun clearAiError() { _ui.update { it.copy(aiError = null) } }
    fun clearMigrationReport() { _ui.update { it.copy(migrationReport = null) } }
    fun clearWechatPlan() { _ui.update { it.copy(wechatPlan = null) } }
    fun setAiInput(text: String) { _ui.update { it.copy(aiDraftInput = text) } }

    fun selectLedger(ledgerId: String) {
        viewModelScope.launch {
            c.preferences.currentLedger(ledgerId)
            refreshFinance()
        }
    }

    fun addLedger(name: String, desc: String = "") = runFinanceAction("账本已创建") {
        val id = finance.addLedger(name, desc)
        c.preferences.currentLedger(id)
    }

    fun createAccount(name: String, type: String, initialBalanceCents: Long, isDefault: Boolean) =
        runFinanceAction("账户已保存") {
            finance.createAccount(_ui.value.currentLedgerId, name, type, initialBalanceCents, isDefault)
        }

    fun setDefaultExpenseAccount(accountId: String) = runFinanceAction("默认支出账户已更新") {
        finance.setDefaultExpenseAccount(_ui.value.currentLedgerId, accountId)
    }

    fun createCategory(name: String, type: Int) = runFinanceAction("分类已添加") {
        finance.createCategory(_ui.value.currentLedgerId, name, type)
    }

    fun toggleCategoryHidden(categoryId: String, hidden: Boolean) = runFinanceAction {
        finance.toggleCategoryHidden(categoryId, hidden)
    }

    fun addManualTransaction(
        type: Int,
        amountCents: Long,
        accountId: String,
        toAccountId: String? = null,
        categoryId: String? = null,
        note: String = "",
        occurredAtMillis: Long = System.currentTimeMillis(),
        growthProjectId: String? = null
    ) = runFinanceAction("已记一笔") {
        finance.addTransaction(
            FinanceTxInput(
                type = type,
                amountCents = amountCents,
                accountId = accountId,
                toAccountId = toAccountId,
                ledgerId = _ui.value.currentLedgerId,
                categoryId = categoryId,
                note = note,
                occurredAtMillis = occurredAtMillis,
                source = FinanceConsts.SOURCE_MANUAL,
                growthProjectId = growthProjectId
            )
        )
    }

    fun updateTransaction(
        txId: String,
        type: Int,
        amountCents: Long,
        accountId: String,
        toAccountId: String?,
        categoryId: String?,
        note: String,
        occurredAtMillis: Long,
        growthProjectId: String?,
        showSuccess: Boolean = true
    ) = runFinanceAction(if (showSuccess) "账单已更新" else null) {
        finance.updateTransaction(
            txId = txId,
            type = type,
            amountCents = amountCents,
            accountId = accountId,
            toAccountId = toAccountId,
            categoryId = categoryId,
            clearCategory = categoryId == null,
            note = note,
            occurredAtMillis = occurredAtMillis,
            growthProjectId = growthProjectId,
            clearProjectLink = growthProjectId == null
        )
    }

    fun softDeleteTransaction(txId: String) {
        viewModelScope.launch {
            try {
                finance.softDelete(txId)
                refreshFinance()
                _ui.update { it.copy(lastDeletedTxId = txId, financeNotice = "已删除账单，可撤销") }
            } catch (e: Exception) {
                _ui.update { it.copy(financeNotice = e.message ?: "删除失败") }
            }
        }
    }

    fun undoLastDeletedTransaction() {
        val txId = _ui.value.lastDeletedTxId ?: return
        viewModelScope.launch {
            try {
                finance.restore(txId)
                refreshFinance()
                _ui.update { it.copy(lastDeletedTxId = null, financeNotice = "已撤销删除") }
            } catch (e: Exception) {
                _ui.update { it.copy(financeNotice = e.message ?: "撤销失败") }
            }
        }
    }

    fun upsertBudget(yearMonth: String, amountCents: Long, categoryId: String? = null, projectId: String? = null) =
        runFinanceAction("预算已更新") {
            finance.upsertBudget(_ui.value.currentLedgerId, yearMonth, amountCents, categoryId, projectId)
        }

    fun linkTransactionToProject(txId: String, projectId: String?) =
        runFinanceAction(if (projectId == null) "已解除账单关联" else "已关联成长档案") {
            finance.linkProject(txId, projectId)
        }

    fun deleteBudget(budgetId: String) = runFinanceAction("预算已删除") {
        finance.deleteBudget(budgetId)
    }

    fun addSavingsGoal(name: String, targetCents: Long, savedCents: Long = 0L) = runFinanceAction("攒钱目标已创建") {
        finance.addSavingsGoal(_ui.value.currentLedgerId, name, targetCents, savedCents)
    }

    fun addSavingsDeposit(goalId: String, deltaCents: Long) = runFinanceAction("已存入攒钱目标") {
        finance.addSavingsDeposit(goalId, deltaCents)
    }

    fun deleteSavingsGoal(goalId: String) = runFinanceAction("攒钱目标已删除") {
        finance.deleteSavingsGoal(goalId)
    }

    fun createRecurring(
        type: Int,
        amountCents: Long,
        accountId: String,
        categoryId: String?,
        note: String,
        rule: String
    ) = runFinanceAction("周期记账规则已添加") {
        val next = System.currentTimeMillis()
        finance.createRecurring(_ui.value.currentLedgerId, type, amountCents, accountId, null, categoryId, note, rule, next)
    }

    fun toggleRecurring(id: String, active: Boolean) = runFinanceAction {
        finance.toggleRecurring(id, active)
    }

    fun deleteRecurring(id: String) = runFinanceAction("周期规则已删除") {
        finance.deleteRecurring(id)
    }

    fun prepareWechatImport(uri: Uri) {
        viewModelScope.launch {
            _ui.update { it.copy(financeBusy = true) }
            try {
                val app = getApplication<Application>()
                val fileName = uri.lastPathSegment ?: "wechat.csv"
                val bytes = withContext(Dispatchers.IO) {
                    requireNotNull(app.contentResolver.openInputStream(uri)).use { it.readBytes() }
                }
                val csvText = WeChatBillParser.decodeFile(fileName, bytes)
                val plan = WeChatBillParser.buildPlan(finance, _ui.value.currentLedgerId, csvText)
                _ui.update { it.copy(wechatPlan = plan, financeBusy = false) }
            } catch (e: Exception) {
                _ui.update { it.copy(financeNotice = e.message ?: "微信账单解析失败", financeBusy = false) }
            }
        }
    }

    fun toggleWechatCandidate(index: Int) {
        val plan = _ui.value.wechatPlan ?: return
        val next = plan.items.toMutableList()
        val item = next.getOrNull(index) ?: return
        if (item.duplicate || item.row.isClosed) return
        next[index] = item.copy(selected = !item.selected)
        _ui.update { it.copy(wechatPlan = plan.copy(items = next)) }
    }

    fun commitWechatImport() {
        val plan = _ui.value.wechatPlan ?: return
        viewModelScope.launch {
            _ui.update { it.copy(financeBusy = true) }
            try {
                val result = WeChatBillParser.commitPlan(finance, plan)
                refreshFinance()
                _ui.update {
                    it.copy(
                        wechatPlan = null,
                        financeBusy = false,
                        financeNotice = "已导入 ${result.transactionsImported} 笔账单（跳过重复 ${result.skippedDuplicates} 笔）"
                    )
                }
            } catch (e: Exception) {
                _ui.update { it.copy(financeBusy = false, financeNotice = e.message ?: "微信账单导入失败") }
            }
        }
    }

    fun exportFinanceCsv(uri: Uri) {
        viewModelScope.launch {
            try {
                val csv = finance.exportTransactionsCsv(_ui.value.currentLedgerId, _ui.value.finance)
                withContext(Dispatchers.IO) {
                    requireNotNull(getApplication<Application>().contentResolver.openOutputStream(uri, "wt"))
                        .bufferedWriter(Charsets.UTF_8).use { it.write(csv) }
                }
                _ui.update { it.copy(financeNotice = "账单 CSV 已导出") }
            } catch (e: Exception) {
                _ui.update { it.copy(financeNotice = e.message ?: "CSV 导出失败") }
            }
        }
    }

    fun importLegacyAiAccountingJson(uri: Uri) {
        viewModelScope.launch {
            _ui.update { it.copy(financeBusy = true) }
            try {
                val ledgerId = _ui.value.currentLedgerId
                val report = withContext(Dispatchers.IO) {
                    requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).use { stream ->
                        legacyMigration.importAiAccountingStream(stream, ledgerId)
                    }
                }
                refreshFinance()
                _ui.update { it.copy(financeBusy = false, migrationReport = report) }
            } catch (e: Exception) {
                val msg = (e.message ?: "旧版记账 JSON 导入失败").take(240)
                _ui.update { it.copy(financeBusy = false, financeNotice = msg) }
            }
        }
    }

    // --- AI Configuration & Agent Management ---

    fun saveApiKey(key: String) {
        try {
            c.aiKeyStore.saveApiKey(key)
            _ui.update {
                it.copy(
                    hasApiKey = c.aiKeyStore.getApiKey().isNotBlank(),
                    financeNotice = if (key.isBlank()) "API Key 已清除" else "API Key 已安全加密保存"
                )
            }
        } catch (e: Exception) {
            _ui.update { it.copy(financeNotice = e.message ?: "保存 API Key 失败") }
        }
    }

    fun updateAiConfig(model: String, baseUrl: String) {
        viewModelScope.launch {
            c.preferences.aiConfig(model, baseUrl)
            _ui.update { it.copy(financeNotice = "AI 模型配置已保存") }
        }
    }

    fun selectAgent(agentId: String) {
        viewModelScope.launch {
            c.preferences.currentAgent(agentId)
            val existingSession = _ui.value.finance.sessions.firstOrNull { it.agentId == agentId }
            val sid = existingSession?.id ?: finance.createSession(agentId, "新会话").id
            _ui.update { it.copy(currentAgentId = agentId, currentSessionId = sid, pendingBatch = null, lastDiscardedBatch = null) }
            refreshFinance()
        }
    }

    private var creatingSession: Job? = null

    fun createNewSession() {
        if (creatingSession?.isActive == true || _ui.value.aiBusy) return
        creatingSession = viewModelScope.launch {
            val session = finance.createSession(_ui.value.currentAgentId, "新会话")
            _ui.update {
                it.copy(
                    currentSessionId = session.id,
                    messages = emptyList(),
                    savedEntries = emptyMap(),
                    pendingBatch = null,
                    lastDiscardedBatch = null
                )
            }
            refreshFinance()
        }
    }

    fun seedDebugDemoData() {
        if (!DebugDemoSeeder.available) return
        viewModelScope.launch {
            _ui.update { it.copy(financeBusy = true) }
            try {
                DebugDemoSeeder.resetAndSeed(c.db)
                c.preferences.currentLedger(FinanceConsts.DEFAULT_LEDGER_ID)
                c.preferences.currentAgent(FinanceConsts.DEFAULT_AGENT_ID)
                refreshFinance()
                _ui.update { it.copy(financeBusy = false, financeNotice = "Debug 演示数据已填充") }
            } catch (e: Exception) {
                _ui.update { it.copy(financeBusy = false, financeNotice = e.message ?: "填充失败") }
            }
        }
    }

    fun selectSession(sessionId: String) {
        viewModelScope.launch {
            _ui.update { it.copy(currentSessionId = sessionId, pendingBatch = null, lastDiscardedBatch = null) }
            refreshFinance()
        }
    }

    fun saveAgent(agent: AiAgent) = runFinanceAction("角色已保存") {
        val id = finance.saveAgent(agent)
        if (agent.isDefault) c.preferences.currentAgent(id)
    }

    fun deleteAgent(agentId: String) = runFinanceAction("角色已删除") {
        finance.deleteAgent(agentId)
    }

    // --- Unified Multi-Intent AI Assistant (A04 & A05) ---

    fun sendAiMessage(growthSnapshot: Snapshot, inputOverride: String? = null) {
        val text = (inputOverride ?: _ui.value.aiDraftInput).trim()
        if (text.isEmpty() || _ui.value.aiBusy) return

        viewModelScope.launch {
            creatingSession?.join()
            val state = _ui.value
            if (state.aiBusy) return@launch
            val fSnap = state.finance
            val agent = fSnap.agents.firstOrNull { it.id == state.currentAgentId }
            val ledgerId = state.currentLedgerId
            val drafts = fSnap.quickRecords(text, ledgerId, growthSnapshot)
            val local = if (drafts != null) "理好 ${drafts.size} 条啦，确认一下吧。"
                else greetingReply(text, agent) ?: fSnap.quickAmount(text, ledgerId, LocalDate.now())
            _ui.update {
                it.copy(aiBusy = true, aiSending = true, localReplyPending = local != null,
                    aiError = null, aiDraftInput = "", lastDiscardedBatch = null)
            }
            try {
                val sessionId = state.currentSessionId ?: finance.createSession(state.currentAgentId, "日常对话").id
                val previous = state.messages.filter { it.sessionId == sessionId }
                if (drafts != null && drafts.all { !it.canSwitchUnit && it.missingFields.isEmpty() }) {
                    aiCommit.confirmBatch(newId(), sessionId, ledgerId, drafts, autoInput = text)
                    return@launch
                }
                if (local != null) {
                    val batch = drafts?.let { PendingDraftBatch(newId(), text, local, it) }
                    val exchange = finance.appendLocalExchange(sessionId, text, local, batch?.requestId)
                    _ui.update {
                        it.copy(currentSessionId = sessionId, messages = previous + exchange,
                            pendingBatch = batch ?: it.pendingBatch)
                    }
                    return@launch
                }
                val retry = state.aiError != null && previous.lastOrNull()?.let {
                    it.role == "user" && it.content == text
                } == true
                val messages = if (retry) previous else previous + finance.appendMessage(sessionId, "user", text)
                _ui.update { it.copy(currentSessionId = sessionId, messages = messages) }
                val requestId = newId()
                val prefs = c.preferences.flow.first()
                val apiKey = c.aiKeyStore.getApiKey()
                val sysPrompt = UnifiedAiPrompts.buildUnifiedParsePrompt(
                    agent = agent,
                    nowMillis = System.currentTimeMillis(),
                    growthCategories = growthSnapshot.categories,
                    growthProjects = growthSnapshot.growth.projects,
                    financeCategories = fSnap.categories.filter { it.ledgerId == ledgerId },
                    financeAccounts = fSnap.accounts.filter { it.ledgerId == ledgerId }
                )
                val history = messages.takeLast(12).map { it.role to it.content }
                val rawResponse = c.aiTransport.complete(
                    baseUrl = prefs.aiBaseUrl,
                    apiKey = apiKey,
                    model = prefs.aiModel,
                    messages = listOf("system" to sysPrompt) + history,
                    jsonMode = true,
                    onProgress = { raw ->
                        chatPreview(raw)?.let { preview -> _ui.update { it.copy(aiPreview = preview) } }
                    }
                )
                val turn = AiResponseParser.parseTurnResult(
                    rawJson = rawResponse,
                    requestId = requestId,
                    growthCategories = growthSnapshot.categories,
                    growthProjects = growthSnapshot.growth.projects,
                    financeCategories = fSnap.categories,
                    financeAccounts = fSnap.accounts,
                    ledgerId = ledgerId
                )

                when {
                    turn.drafts.isNotEmpty() -> {
                        val reply = turn.replyText.ifBlank { "已识别 ${turn.drafts.size} 条待确认记录，请核对后确认写入：" }
                        finance.appendMessage(sessionId, "assistant", reply, batchId = requestId)
                        _ui.update {
                            it.copy(
                                pendingBatch = PendingDraftBatch(
                                    requestId = requestId,
                                    sourceInput = text,
                                    replyText = reply,
                                    drafts = turn.drafts
                                )
                            )
                        }
                    }
                    turn.intent == "query" -> {
                        val det = aiQuery.evaluate(turn.querySpec ?: AiQuerySpec(topic = text), ledgerId)
                        val needsAnalysis = listOf("建议", "分析", "为什么", "如何", "怎么", "评价", "规划", "总结")
                            .any { text.contains(it) }
                        val answerText = if (det.hasData && needsAnalysis) {
                            _ui.update { it.copy(aiPreview = det.summaryText) }
                            runCatching {
                                val synthPrompt = UnifiedAiPrompts.buildQuerySynthesisPrompt(agent, text, det.factJson)
                                c.aiTransport.complete(
                                    baseUrl = prefs.aiBaseUrl,
                                    apiKey = apiKey,
                                    model = prefs.aiModel,
                                    messages = listOf("system" to synthPrompt, "user" to text),
                                    jsonMode = false,
                                    onProgress = { reply -> _ui.update { it.copy(aiPreview = reply) } }
                                )
                            }.getOrElse { det.summaryText }
                        } else {
                            det.summaryText
                        }
                        finance.appendMessage(sessionId, "assistant", answerText)
                        _ui.update { it.copy(pendingBatch = null) }
                    }
                    else -> {
                        val reply = turn.clarificationQuestion.ifBlank { turn.replyText.ifBlank { "请再补充一点具体信息（例如金额、时长或内容）。" } }
                        finance.appendMessage(sessionId, "assistant", reply)
                    }
                }
                refreshFinance()
            } catch (e: Exception) {
                // Keep original input in aiDraftInput & existing pendingBatch intact for retry/manual fallback!
                _ui.update {
                    it.copy(
                        aiError = e.message ?: "AI 请求失败，原始输入已保留",
                        aiDraftInput = text
                    )
                }
            } finally {
                _ui.update { it.copy(aiSending = false, aiBusy = false, localReplyPending = false, aiPreview = "") }
            }
        }
    }

    fun updatePendingDraft(draftId: String, transform: (AiPendingDraft) -> AiPendingDraft) {
        val batch = _ui.value.pendingBatch ?: return
        if (batch.committedOperationId != null) return
        val updated = batch.drafts.map { if (it.draftId == draftId) transform(it) else it }
        _ui.update { it.copy(pendingBatch = batch.copy(drafts = updated)) }
    }

    fun removePendingDraft(draftId: String) {
        val batch = _ui.value.pendingBatch ?: return
        if (batch.committedOperationId != null) return
        val index = batch.drafts.indexOfFirst { it.draftId == draftId }
        if (index < 0) return
        val removed = batch.drafts[index]
        val remaining = batch.drafts.filterNot { it.draftId == draftId }
        _ui.update {
            if (remaining.isEmpty()) {
                it.copy(pendingBatch = null, lastDiscardedBatch = batch.copy(lastRemoved = null))
            } else {
                it.copy(pendingBatch = batch.copy(drafts = remaining, lastRemoved = index to removed))
            }
        }
    }

    fun undoRemovePendingDraft() {
        val batch = _ui.value.pendingBatch ?: return
        if (batch.committedOperationId != null) return
        val (index, removed) = batch.lastRemoved ?: return
        val restored = batch.drafts.toMutableList().apply {
            add(index.coerceIn(0, size), removed)
        }
        _ui.update {
            it.copy(pendingBatch = batch.copy(drafts = restored, lastRemoved = null))
        }
    }

    fun discardPendingBatch() {
        val batch = _ui.value.pendingBatch ?: return
        if (batch.committedOperationId != null) return
        _ui.update {
            it.copy(pendingBatch = null, lastDiscardedBatch = batch.copy(lastRemoved = null))
        }
    }

    fun restoreDiscardedBatch() {
        val discarded = _ui.value.lastDiscardedBatch ?: return
        _ui.update {
            it.copy(pendingBatch = discarded, lastDiscardedBatch = null)
        }
    }

    fun confirmPendingBatch(beforeCommitHook: (suspend () -> Unit)? = null) {
        val batch = _ui.value.pendingBatch ?: return
        if (_ui.value.aiBusy || batch.committedOperationId != null) return
        viewModelScope.launch {
            commitLock.withLock {
                val cur = _ui.value.pendingBatch ?: return@withLock
                if (cur.committedOperationId != null) return@withLock
                _ui.update { it.copy(aiBusy = true, aiError = null) }
                try {
                    val result = aiCommit.confirmBatch(
                        requestId = cur.requestId,
                        sessionId = _ui.value.currentSessionId,
                        ledgerId = _ui.value.currentLedgerId,
                        drafts = cur.drafts,
                        beforeCommitHook = beforeCommitHook
                    )
                    committedDraftCache[result.operationId] = cur.copy(lastRemoved = null)
                    _ui.value.currentSessionId?.let { sid ->
                        val summary = "已确认写入（${cur.drafts.count { it.selected }} 条）"
                        finance.appendMessage(sid, "assistant", summary, operationId = result.operationId)
                    }
                    refreshFinance()
                    _ui.update {
                        it.copy(
                            aiBusy = false,
                            pendingBatch = cur.copy(committedOperationId = result.operationId, lastRemoved = null),
                            lastDiscardedBatch = null,
                            financeNotice = if (result.alreadyApplied) "该批次已确认过，未重复入库" else null
                        )
                    }
                } catch (e: Exception) {
                    // Transaction rolled back: keep pendingBatch intact so user can fix or retry!
                    _ui.update {
                        it.copy(
                            aiBusy = false,
                            aiError = "写入失败（已完整回滚，草稿已保留）：${e.message ?: "未知错误"}"
                        )
                    }
                }
            }
        }
    }

    fun undoAiOperation(operationId: String) {
        viewModelScope.launch {
            try {
                val undone = aiCommit.undoBatch(operationId)
                refreshFinance()
                val batch = _ui.value.pendingBatch
                _ui.update {
                    val nextRestorable = if (undone && committedDraftCache.containsKey(operationId)) {
                        it.restorableUndoneOps + operationId
                    } else it.restorableUndoneOps
                    it.copy(
                        pendingBatch = if (batch?.committedOperationId == operationId) batch.copy(undone = true) else batch,
                        restorableUndoneOps = nextRestorable,
                        financeNotice = if (undone) null else "该操作已撤销或不存在"
                    )
                }
            } catch (e: Exception) {
                _ui.update { it.copy(aiError = e.message ?: "撤销失败") }
            }
        }
    }

    fun restoreUndoneBatchToPending(operationId: String) {
        val cached = committedDraftCache[operationId] ?: return
        val freshDrafts = cached.drafts.map { it.copy(draftId = newId()) }
        _ui.update {
            it.copy(
                pendingBatch = cached.copy(
                    requestId = newId(),
                    drafts = freshDrafts,
                    committedOperationId = null,
                    undone = false,
                    lastRemoved = null
                ),
                lastDiscardedBatch = null,
                restorableUndoneOps = it.restorableUndoneOps - operationId
            )
        }
    }

    private fun runFinanceAction(successMsg: String? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            _ui.update { it.copy(financeBusy = true) }
            try {
                block()
                refreshFinance()
                _ui.update { it.copy(financeBusy = false, financeNotice = successMsg) }
            } catch (e: Exception) {
                _ui.update { it.copy(financeBusy = false, financeNotice = e.message ?: "操作失败") }
            }
        }
    }
}
