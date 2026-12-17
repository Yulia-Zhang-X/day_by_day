package com.growtharchive.ai

import androidx.room.withTransaction
import com.growtharchive.data.*
import com.growtharchive.domain.newId
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

data class AiCommitResult(
    val operationId: String,
    val alreadyApplied: Boolean,
    val createdRecordIds: List<String>,
    val createdTxIds: List<String>,
    val savedHealthKeys: List<Pair<String, String>>
)

data class SavedEntries(val records: List<String>, val transactions: List<String>, val undone: Boolean)

class AiCommitCoordinator(
    private val db: ArchiveDatabase,
    private val financeRepo: FinanceRepository
) {
    suspend fun savedEntries(sessionId: String): Map<String, SavedEntries> = financeRepo.tx {
        db.financeDao().operationsForSession(sessionId).associate { op ->
            val ids = runCatching { JSONObject(op.affectedIdsJson) }.getOrNull()
            op.operationId to SavedEntries(
                jsonStringList(ids?.optJSONArray("records")),
                jsonStringList(ids?.optJSONArray("transactions")), op.status == "undone"
            )
        }
    }

    /**
     * Atomically commits confirmed AI drafts inside a single Room transaction.
     * - Idempotent by [requestId]: duplicate confirm taps or retries return the original result
     *   without creating duplicate rows or double-counting account balances.
     * - If any validation/write step or [beforeCommitHook] fails, Room rolls back the entire
     *   transaction so no half-batch data is persisted.
     */
    suspend fun confirmBatch(
        requestId: String,
        sessionId: String?,
        ledgerId: String,
        drafts: List<AiPendingDraft>,
        autoInput: String? = null,
        beforeCommitHook: (suspend () -> Unit)? = null
    ): AiCommitResult {
        val enabled = drafts.filter { it.selected }
        require(enabled.isNotEmpty()) { "没有可确认的待写入记录" }

        return financeRepo.tx {
            val fDao = db.financeDao()
            val aDao = db.dao()

            // Idempotency guard: if this requestId already committed, return cached IDs cleanly.
            val existingOp = fDao.aiOperationByOpId(requestId)
            if (existingOp != null && existingOp.status == "applied") {
                val parsed = runCatching { JSONObject(existingOp.affectedIdsJson) }.getOrNull()
                return@tx AiCommitResult(
                    operationId = requestId,
                    alreadyApplied = true,
                    createdRecordIds = jsonStringList(parsed?.optJSONArray("records")),
                    createdTxIds = jsonStringList(parsed?.optJSONArray("transactions")),
                    savedHealthKeys = emptyList()
                )
            }

            // Validate every draft before mutating anything.
            val categories = aDao.categoryRows()
            val defaultGrowthCatId = categories.firstOrNull { it.archivedAt == null }?.id
                ?: categories.firstOrNull()?.id
                ?: run {
                    val cat = Category(newId(), name = "生活", color = 0xFF87929CL, sortOrder = 0)
                    aDao.insert(cat)
                    cat.id
                }
            val zoneId = ZoneId.systemDefault().id

            val createdRecordIds = mutableListOf<String>()
            val createdTxIds = mutableListOf<String>()
            val savedHealthKeys = mutableListOf<Pair<String, String>>()

            for (draft in enabled) {
                when (draft.kind) {
                    DraftKind.GROWTH_RECORD -> {
                        val title = draft.title.trim()
                        require(title.isNotEmpty()) { "成长记录标题不能为空" }
                        require(draft.durationMinutes >= 0) { "成长时长不能为负" }
                        val catId = draft.growthCategoryId?.takeIf { id -> categories.any { it.id == id } }
                            ?: defaultGrowthCatId
                        val recId = newId()
                        val record = Record(
                            id = recId,
                            kind = "图文记录",
                            title = title,
                            body = draft.body.trim(),
                            localDate = draft.localDate,
                            zoneId = zoneId,
                            categoryId = catId,
                            createdAt = draft.occurredAtMillis,
                            updatedAt = now()
                        )
                        aDao.insert(record)
                        createdRecordIds.add(recId)

                        if (draft.durationMinutes > 0) {
                            val effId = newId()
                            aDao.insert(
                                Effort(
                                    id = effId,
                                    recordId = recId,
                                    categoryId = catId,
                                    localDate = draft.localDate,
                                    zoneId = zoneId,
                                    durationSec = draft.durationMinutes * 60L,
                                    createdAt = draft.occurredAtMillis,
                                    updatedAt = now()
                                )
                            )
                            draft.growthProjectId?.let { pid ->
                                if (aDao.projectRows().any { it.id == pid }) {
                                    aDao.insert(RecordProject(recId, pid))
                                    aDao.insert(EffortProject(effId, pid))
                                }
                            }
                        } else {
                            draft.growthProjectId?.let { pid ->
                                if (aDao.projectRows().any { it.id == pid }) {
                                    aDao.insert(RecordProject(recId, pid))
                                }
                            }
                        }
                    }

                    DraftKind.TRANSACTION -> {
                        require(draft.amountCents > 0L) { "账单「${draft.title}」金额必须大于 0" }
                        val accId = draft.accountId?.takeIf { fDao.account(it) != null }
                            ?: fDao.accountsForLedger(ledgerId).firstOrNull { !it.isArchived }?.id
                            ?: error("未找到可用资金账户")
                        val txOpId = "$requestId:${draft.draftId}"
                        val ids = financeRepo.addBatchInTx(
                            listOf(
                                FinanceTxInput(
                                    type = draft.txType,
                                    amountCents = draft.amountCents,
                                    accountId = accId,
                                    toAccountId = draft.toAccountId,
                                    ledgerId = ledgerId,
                                    categoryId = draft.financeCategoryId,
                                    note = draft.note.ifBlank { draft.title },
                                    occurredAtMillis = draft.occurredAtMillis,
                                    source = FinanceConsts.SOURCE_AI,
                                    operationId = txOpId,
                                    growthProjectId = draft.suggestedProjectId
                                )
                            )
                        )
                        createdTxIds.addAll(ids)
                    }

                    DraftKind.HEALTH_RECORD -> {
                        val section = runCatching { HealthSection.valueOf(draft.healthSection) }
                            .getOrDefault(HealthSection.Note)
                        val values = draft.healthValues.ifEmpty { mapOf("内容" to draft.title) }
                        val entry = section.entry(draft.localDate, values, ZoneId.systemDefault())
                        aDao.saveHealth(entry)
                        savedHealthKeys.add(entry.localDate to entry.section)
                    }
                }
            }

            // Optional test hook right before finalizing operation audit row to verify full rollback.
            beforeCommitHook?.invoke()

            val affectedJson = JSONObject()
                .put("records", JSONArray(createdRecordIds))
                .put("transactions", JSONArray(createdTxIds))
                .toString()

            val validSessionId = sessionId?.takeIf { fDao.session(it) != null }
            val opRow = AiOperation(
                id = newId(),
                operationId = requestId,
                sessionId = validSessionId,
                intent = "BATCH_RECORD",
                requestJson = JSONObject().put("count", enabled.size).toString(),
                status = "applied",
                affectedIdsJson = affectedJson
            )
            if (existingOp == null) {
                fDao.insert(opRow)
            } else {
                fDao.update(existingOp.copy(status = "applied", affectedIdsJson = affectedJson, errorMessage = null, updatedAt = now()))
            }

            if (autoInput != null) {
                financeRepo.saveExchangeInTx(requireNotNull(validSessionId), autoInput,
                    "已保存 ${enabled.size} 条", requestId, requestId)
            }
            AiCommitResult(
                operationId = requestId,
                alreadyApplied = false,
                createdRecordIds = createdRecordIds,
                createdTxIds = createdTxIds,
                savedHealthKeys = savedHealthKeys
            )
        }
    }

    suspend fun undoBatch(operationId: String): Boolean = financeRepo.tx {
        val fDao = db.financeDao()
        val aDao = db.dao()
        val op = fDao.aiOperationByOpId(operationId) ?: return@tx false
        if (op.status == "undone") return@tx false

        val affected = JSONObject(op.affectedIdsJson)
        val recIds = jsonStringList(affected.optJSONArray("records"))
        val txIds = jsonStringList(affected.optJSONArray("transactions"))

        for (rid in recIds) {
            val r = aDao.record(rid) ?: continue
            if (r.deletedAt == null) {
                aDao.update(r.copy(deletedAt = now(), updatedAt = now()))
                aDao.effortRows().filter { it.recordId == rid && it.deletedAt == null }.forEach { eff ->
                    aDao.update(eff.copy(deletedAt = now(), updatedAt = now()))
                }
            }
        }
        for (tid in txIds) {
            financeRepo.softDeleteInTx(tid, deletedBy = "ai", deletionSource = operationId)
        }
        fDao.update(op.copy(status = "undone", updatedAt = now()))
        true
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }
}
