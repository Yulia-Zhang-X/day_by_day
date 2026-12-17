package com.growtharchive.data

import android.util.JsonReader
import android.util.JsonToken
import com.growtharchive.domain.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackReader
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class LegacyAccountingMigrationReport(
    val format: String,
    val version: Int,
    val ledgersAdded: Int,
    val accountsAdded: Int,
    val categoriesAdded: Int,
    val transactionsAdded: Int,
    val budgetsAdded: Int,
    val savingsAdded: Int,
    val recurringAdded: Int,
    val agentsAdded: Int,
    val sessionsAdded: Int,
    val messagesAdded: Int,
    val skippedDuplicates: Int,
    val totalImportedExpenseCents: Long,
    val totalImportedIncomeCents: Long,
    val warnings: List<String> = emptyList()
)

private data class FlatRecordInput(
    val dateRaw: String? = null,
    val typeRaw: String? = null,
    val amountRaw: String? = null,
    val amountCentsRaw: String? = null,
    val categoryName: String? = null,
    val subCategoryName: String? = null,
    val accountName: String? = null,
    val toAccountName: String? = null,
    val note: String? = null,
    val source: String? = null,
    val recordId: String? = null,
    val operationId: String? = null
)

class LegacyMigrationRepository(
    private val db: ArchiveDatabase,
    private val financeRepo: FinanceRepository
) {
    private val dao = db.financeDao()

    companion object {
        private const val TX_BATCH_SIZE = 500
        private const val MAX_WARNINGS = 15

        private val DATE_TIME_FORMATTERS = listOf(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-M-d H:mm"),
            DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy/M/d H:mm"),
            DateTimeFormatter.ofPattern("yyyy/M/d H:mm:ss")
        )

        private val DATE_ONLY_FORMATTERS = listOf(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("yyyy/MM/dd"),
            DateTimeFormatter.ofPattern("yyyy-M-d"),
            DateTimeFormatter.ofPattern("yyyy/M/d")
        )
    }

    suspend fun importAiAccountingJson(
        jsonText: String,
        targetLedgerId: String = FinanceConsts.DEFAULT_LEDGER_ID
    ): LegacyAccountingMigrationReport =
        importAiAccountingStream(jsonText.byteInputStream(Charsets.UTF_8), targetLedgerId)

    /**
     * Streams either an `ai-accounting-backup` JSON object or a flat Chinese-keyed JSON array
     * of accounting records so large export files import with bounded memory and batched DB writes.
     */
    suspend fun importAiAccountingStream(
        input: InputStream,
        targetLedgerId: String = FinanceConsts.DEFAULT_LEDGER_ID
    ): LegacyAccountingMigrationReport = withContext(Dispatchers.IO) {
        val reader = PushbackReader(BufferedReader(InputStreamReader(input, Charsets.UTF_8), 65536), 2)
        var ch: Int
        do {
            ch = reader.read()
        } while (ch != -1 && (ch == 0xFEFF || Character.isWhitespace(ch)))
        if (ch == -1) {
            throw IllegalArgumentException("JSON 文件为空")
        }
        reader.unread(ch)

        when (ch) {
            '['.code -> importFlatRecordsFromReader(reader, targetLedgerId)
            '{'.code -> {
                val jsonText = reader.readText()
                val root = try {
                    JSONObject(jsonText)
                } catch (_: JSONException) {
                    throw IllegalArgumentException("JSON 格式解析失败，请确认文件为完整的 UTF-8 JSON")
                }
                if (root.has("format")) {
                    importStructuredBackup(root)
                } else {
                    val array = root.optJSONArray("records")
                        ?: root.optJSONArray("data")
                        ?: root.optJSONArray("transactions")
                        ?: throw IllegalArgumentException("不支持的记账 JSON 格式（缺少 format 字段或账单数组）")
                    importFlatRecordsFromJsonArray(array, targetLedgerId)
                }
            }
            else -> throw IllegalArgumentException("不支持的 JSON 根节点格式（应以 { 或 [ 开头）")
        }
    }

    private suspend fun importStructuredBackup(root: JSONObject): LegacyAccountingMigrationReport {
        val format = root.optString("format")
        require(format == "ai-accounting-backup") { "不支持的记账备份格式：$format" }
        val version = root.optInt("version", 0)
        require(version in 1..2) { "不支持的记账备份版本：$version" }

        return financeRepo.tx {
            val warnings = mutableListOf<String>()
            var skipped = 0
            var ledgersAdded = 0
            var accountsAdded = 0
            var categoriesAdded = 0
            var txAdded = 0
            var budgetsAdded = 0
            var savingsAdded = 0
            var recurringAdded = 0
            var agentsAdded = 0
            var sessionsAdded = 0
            var messagesAdded = 0
            var totalExp = 0L
            var totalInc = 0L

            val ledgerMap = mutableMapOf<Long, String>()
            val accountMap = mutableMapOf<Long, String>()
            val categoryMap = mutableMapOf<Long, String>()
            val txMap = mutableMapOf<Long, String>()
            val tagMap = mutableMapOf<Long, String>()

            val ledgers = root.optJSONArray("ledgers") ?: JSONArray()
            for (i in 0 until ledgers.length()) {
                val o = ledgers.getJSONObject(i)
                val oldId = o.getLong("id")
                val newId = "aa_ledger_$oldId"
                ledgerMap[oldId] = newId
                if (dao.ledger(newId) != null) {
                    skipped++
                } else {
                    dao.insert(
                        FinanceLedger(
                            id = newId,
                            name = o.optString("name", "导入账本").ifBlank { "导入账本" },
                            description = o.optString("description", ""),
                            isArchived = o.optBoolean("isArchived", false),
                            createdAt = parseIsoMillis(o.optString("createdAt")),
                            updatedAt = parseIsoMillis(o.optString("updatedAt"))
                        )
                    )
                    ledgersAdded++
                }
            }

            val accounts = root.optJSONArray("accounts") ?: JSONArray()
            for (i in 0 until accounts.length()) {
                val o = accounts.getJSONObject(i)
                val oldId = o.getLong("id")
                val newId = "aa_acc_$oldId"
                val mappedLedger = ledgerMap[o.optLong("ledgerId")]
                if (mappedLedger == null) {
                    if (warnings.size < MAX_WARNINGS) warnings.add("账户 #$oldId 缺少有效账本引用，已跳过")
                    continue
                }
                accountMap[oldId] = newId
                if (dao.account(newId) != null) {
                    skipped++
                } else {
                    dao.insert(
                        FinanceAccount(
                            id = newId,
                            ledgerId = mappedLedger,
                            name = o.optString("name", "账户$oldId").ifBlank { "账户$oldId" },
                            type = o.optString("type", "other"),
                            initialBalanceCents = o.optLong("initialBalanceCents", 0L),
                            balanceCents = o.optLong("balanceCents", 0L),
                            iconName = o.optString("iconName", "wallet"),
                            colorValue = if (o.isNull("colorValue")) null else o.optLong("colorValue"),
                            isDefaultExpense = o.optBoolean("isDefaultExpense", false),
                            isArchived = o.optBoolean("isArchived", false),
                            createdAt = parseIsoMillis(o.optString("createdAt")),
                            updatedAt = parseIsoMillis(o.optString("updatedAt"))
                        )
                    )
                    accountsAdded++
                }
            }

            // Categories can reference parentId; insert top-level first, then children.
            val categories = root.optJSONArray("categories") ?: JSONArray()
            val catList = (0 until categories.length()).map { categories.getJSONObject(it) }
            val sortedCats = catList.sortedBy { if (it.isNull("parentId")) 0 else 1 }
            for (o in sortedCats) {
                val oldId = o.getLong("id")
                val newId = "aa_cat_$oldId"
                val mappedLedger = ledgerMap[o.optLong("ledgerId")]
                if (mappedLedger == null) {
                    if (warnings.size < MAX_WARNINGS) warnings.add("分类 #$oldId 缺少有效账本引用，已跳过")
                    continue
                }
                val parentOld = if (o.isNull("parentId")) null else o.optLong("parentId")
                val parentNew = parentOld?.let { categoryMap[it] }
                categoryMap[oldId] = newId
                if (dao.category(newId) != null) {
                    skipped++
                } else {
                    dao.insert(
                        FinanceCategory(
                            id = newId,
                            ledgerId = mappedLedger,
                            name = o.optString("name", "分类$oldId").ifBlank { "分类$oldId" },
                            type = o.optInt("type", FinanceConsts.TX_EXPENSE),
                            parentId = parentNew,
                            iconName = o.optString("iconName", "tag"),
                            colorValue = if (o.isNull("colorValue")) null else o.optLong("colorValue"),
                            sortOrder = o.optInt("sortOrder", 0),
                            isPreset = o.optBoolean("isPreset", false),
                            isHidden = o.optBoolean("isHidden", false),
                            createdAt = parseIsoMillis(o.optString("createdAt")),
                            updatedAt = parseIsoMillis(o.optString("updatedAt"))
                        )
                    )
                    categoriesAdded++
                }
            }

            val existingTxs = dao.txRows()
            val existingTxIds = existingTxs.mapTo(mutableSetOf()) { it.id }
            val existingOpIds = existingTxs.mapNotNullTo(mutableSetOf()) { it.operationId }
            val pendingTxs = ArrayList<FinanceTx>(TX_BATCH_SIZE)
            val zone = ZoneId.systemDefault()

            val txs = root.optJSONArray("transactions") ?: JSONArray()
            for (i in 0 until txs.length()) {
                val o = txs.getJSONObject(i)
                val oldId = o.getLong("id")
                val newId = "aa_tx_$oldId"
                val mappedLedger = ledgerMap[o.optLong("ledgerId")]
                val mappedAcc = accountMap[o.optLong("accountId")]
                if (mappedLedger == null || mappedAcc == null) {
                    if (warnings.size < MAX_WARNINGS) warnings.add("账单 #$oldId 缺少有效账本或账户引用，已跳过")
                    continue
                }
                val toAcc = if (o.isNull("toAccountId")) null else accountMap[o.optLong("toAccountId")]
                val cat = if (o.isNull("categoryId")) null else categoryMap[o.optLong("categoryId")]
                val subCat = if (o.isNull("subCategoryId")) null else categoryMap[o.optLong("subCategoryId")]
                val opId = if (o.isNull("operationId")) null else o.optString("operationId").takeIf { it.isNotBlank() }
                val amount = o.optLong("amountCents", 0L)
                if (amount <= 0L) {
                    if (warnings.size < MAX_WARNINGS) warnings.add("账单 #$oldId 金额无效($amount)，已跳过")
                    continue
                }
                txMap[oldId] = newId
                if (newId in existingTxIds || (opId != null && opId in existingOpIds)) {
                    skipped++
                } else {
                    val occMillis = parseIsoMillis(o.optString("occurredAt"))
                    val localDate = Instant.ofEpochMilli(occMillis)
                        .atZone(zone)
                        .toLocalDate()
                        .toString()
                    val type = o.optInt("type", FinanceConsts.TX_EXPENSE)
                    val deletedAt = if (o.isNull("deletedAt")) null else parseIsoMillis(o.optString("deletedAt"))
                    pendingTxs.add(
                        FinanceTx(
                            id = newId,
                            ledgerId = mappedLedger,
                            type = type,
                            amountCents = amount,
                            categoryId = cat,
                            subCategoryId = subCat,
                            accountId = mappedAcc,
                            toAccountId = toAcc,
                            note = o.optString("note", ""),
                            occurredAtMillis = occMillis,
                            localDate = localDate,
                            source = o.optString("source", FinanceConsts.SOURCE_IMPORT),
                            operationId = opId,
                            deletedAt = deletedAt,
                            deletedBy = if (o.isNull("deletedBy")) null else o.optString("deletedBy"),
                            deletionSource = if (o.isNull("deletionSource")) null else o.optString("deletionSource"),
                            createdAt = parseIsoMillis(o.optString("createdAt")),
                            updatedAt = parseIsoMillis(o.optString("updatedAt"))
                        )
                    )
                    existingTxIds.add(newId)
                    if (opId != null) existingOpIds.add(opId)
                    if (pendingTxs.size >= TX_BATCH_SIZE) {
                        dao.insertTransactions(pendingTxs)
                        pendingTxs.clear()
                    }
                    txAdded++
                    if (deletedAt == null) {
                        if (type == FinanceConsts.TX_EXPENSE) totalExp += amount
                        if (type == FinanceConsts.TX_INCOME) totalInc += amount
                    }
                }
            }
            if (pendingTxs.isNotEmpty()) {
                dao.insertTransactions(pendingTxs)
                pendingTxs.clear()
            }

            val budgets = root.optJSONArray("budgets") ?: JSONArray()
            for (i in 0 until budgets.length()) {
                val o = budgets.getJSONObject(i)
                val oldId = o.getLong("id")
                val newId = "aa_budget_$oldId"
                val mappedLedger = ledgerMap[o.optLong("ledgerId")] ?: continue
                val mappedCat = if (o.isNull("categoryId")) null else categoryMap[o.optLong("categoryId")]
                val amount = o.optLong("amountCents", 0L)
                if (amount <= 0L) continue
                if (dao.budget(newId) != null) {
                    skipped++
                } else {
                    dao.insert(
                        FinanceBudget(
                            id = newId,
                            ledgerId = mappedLedger,
                            categoryId = mappedCat,
                            yearMonth = o.optString("yearMonth"),
                            amountCents = amount
                        )
                    )
                    budgetsAdded++
                }
            }

            val savings = root.optJSONArray("savings") ?: JSONArray()
            for (i in 0 until savings.length()) {
                val o = savings.getJSONObject(i)
                val oldId = o.getLong("id")
                val newId = "aa_sav_$oldId"
                val mappedLedger = ledgerMap[o.optLong("ledgerId")] ?: continue
                val target = o.optLong("targetCents", 0L)
                if (target <= 0L) continue
                if (dao.savingsGoal(newId) != null) {
                    skipped++
                } else {
                    dao.insert(
                        SavingsGoal(
                            id = newId,
                            ledgerId = mappedLedger,
                            name = o.optString("name", "攒钱目标"),
                            targetCents = target,
                            savedCents = o.optLong("savedCents", 0L).coerceIn(0L, target),
                            createdAt = parseIsoMillis(o.optString("createdAt")),
                            updatedAt = parseIsoMillis(o.optString("updatedAt"))
                        )
                    )
                    savingsAdded++
                }
            }

            val recurring = root.optJSONArray("recurring") ?: JSONArray()
            for (i in 0 until recurring.length()) {
                val o = recurring.getJSONObject(i)
                val oldId = o.getLong("id")
                val newId = "aa_rec_$oldId"
                val mappedLedger = ledgerMap[o.optLong("ledgerId")] ?: continue
                val mappedAcc = accountMap[o.optLong("accountId")] ?: continue
                val toAcc = if (o.isNull("toAccountId")) null else accountMap[o.optLong("toAccountId")]
                val cat = if (o.isNull("categoryId")) null else categoryMap[o.optLong("categoryId")]
                if (dao.recurring(newId) != null) {
                    skipped++
                } else {
                    dao.insert(
                        RecurringTx(
                            id = newId,
                            ledgerId = mappedLedger,
                            type = o.optInt("type", FinanceConsts.TX_EXPENSE),
                            amountCents = o.optLong("amountCents", 0L),
                            categoryId = cat,
                            accountId = mappedAcc,
                            toAccountId = toAcc,
                            note = o.optString("note", ""),
                            recurrenceRule = o.optString("recurrenceRule", "monthly"),
                            nextOccurrenceMillis = parseIsoMillis(o.optString("nextOccurrence")),
                            isActive = o.optBoolean("isActive", true)
                        )
                    )
                    recurringAdded++
                }
            }

            val tags = root.optJSONArray("tags") ?: JSONArray()
            for (i in 0 until tags.length()) {
                val o = tags.getJSONObject(i)
                val oldId = o.getLong("id")
                val newId = "aa_tag_$oldId"
                val mappedLedger = ledgerMap[o.optLong("ledgerId")] ?: continue
                tagMap[oldId] = newId
                if (dao.tagRows().none { it.id == newId }) {
                    dao.insert(
                        FinanceTag(
                            id = newId,
                            ledgerId = mappedLedger,
                            name = o.optString("name", "标签"),
                            colorValue = if (o.isNull("colorValue")) null else o.optLong("colorValue")
                        )
                    )
                }
            }

            val txTags = root.optJSONArray("transactionTags") ?: JSONArray()
            for (i in 0 until txTags.length()) {
                val o = txTags.getJSONObject(i)
                val mappedTx = txMap[o.optLong("transactionId")] ?: continue
                val mappedTag = tagMap[o.optLong("tagId")] ?: continue
                dao.insert(FinanceTxTag(mappedTx, mappedTag))
            }

            val agents = root.optJSONArray("aiAgents") ?: JSONArray()
            for (i in 0 until agents.length()) {
                val o = agents.getJSONObject(i)
                val agentId = o.optString("id")
                if (agentId.isBlank()) continue
                if (dao.agent(agentId) != null) {
                    skipped++
                } else {
                    dao.insert(
                        AiAgent(
                            id = agentId,
                            name = o.optString("name", "助手"),
                            avatarPath = if (o.isNull("avatarPath")) null else o.optString("avatarPath"),
                            description = o.optString("description", ""),
                            personality = o.optString("personality", ""),
                            systemPrompt = o.optString("systemPrompt", ""),
                            greeting = o.optString("greeting", ""),
                            replyStyle = o.optString("replyStyle", ""),
                            isPreset = o.optBoolean("isPreset", false),
                            isDefault = false,
                            sortOrder = o.optInt("sortOrder", 0),
                            createdAt = parseIsoMillis(o.optString("createdAt")),
                            updatedAt = parseIsoMillis(o.optString("updatedAt"))
                        )
                    )
                    agentsAdded++
                }
            }

            val sessions = root.optJSONArray("chatSessions") ?: JSONArray()
            for (i in 0 until sessions.length()) {
                val o = sessions.getJSONObject(i)
                val sid = o.optString("id")
                if (sid.isBlank()) continue
                val aid = o.optString("agentId")
                if (dao.agent(aid) == null) continue
                if (dao.session(sid) != null) {
                    skipped++
                } else {
                    dao.insert(
                        ChatSession(
                            id = sid,
                            agentId = aid,
                            title = o.optString("title", "导入会话"),
                            contextSummary = o.optString("contextSummary", "{}"),
                            lastMessageAt = parseIsoMillis(o.optString("lastMessageAt")),
                            createdAt = parseIsoMillis(o.optString("createdAt")),
                            updatedAt = parseIsoMillis(o.optString("updatedAt"))
                        )
                    )
                    sessionsAdded++
                }
            }

            val msgs = root.optJSONArray("chatMessages") ?: JSONArray()
            val existingMsgIds = dao.messageRows().mapTo(mutableSetOf()) { it.id }
            for (i in 0 until msgs.length()) {
                val o = msgs.getJSONObject(i)
                val sid = o.optString("sessionId")
                if (dao.session(sid) == null) continue
                val oldMsgId = o.optLong("id", i.toLong())
                val newMsgId = "aa_msg_${sid}_$oldMsgId"
                if (newMsgId in existingMsgIds) {
                    skipped++
                } else {
                    dao.insert(
                        ChatMessage(
                            id = newMsgId,
                            sessionId = sid,
                            role = o.optString("role", "assistant"),
                            content = o.optString("content", ""),
                            operationId = if (o.isNull("operationId")) null else o.optString("operationId"),
                            status = o.optString("status", "done"),
                            createdAt = parseIsoMillis(o.optString("createdAt"))
                        )
                    )
                    existingMsgIds.add(newMsgId)
                    messagesAdded++
                }
            }

            LegacyAccountingMigrationReport(
                format = format,
                version = version,
                ledgersAdded = ledgersAdded,
                accountsAdded = accountsAdded,
                categoriesAdded = categoriesAdded,
                transactionsAdded = txAdded,
                budgetsAdded = budgetsAdded,
                savingsAdded = savingsAdded,
                recurringAdded = recurringAdded,
                agentsAdded = agentsAdded,
                sessionsAdded = sessionsAdded,
                messagesAdded = messagesAdded,
                skippedDuplicates = skipped,
                totalImportedExpenseCents = totalExp,
                totalImportedIncomeCents = totalInc,
                warnings = warnings
            )
        }
    }

    private suspend fun importFlatRecordsFromReader(
        textReader: PushbackReader,
        targetLedgerId: String
    ): LegacyAccountingMigrationReport = financeRepo.tx {
        val importer = beginFlatImport(targetLedgerId)
        val jsonReader = JsonReader(textReader).apply { isLenient = true }
        var rowIndex = 0
        try {
            jsonReader.beginArray()
            while (jsonReader.hasNext()) {
                rowIndex++
                if (jsonReader.peek() != JsonToken.BEGIN_OBJECT) {
                    jsonReader.skipValue()
                    importer.recordInvalid(rowIndex, "非对象条目")
                    continue
                }
                val item = readFlatObject(jsonReader)
                importer.process(item, rowIndex)
            }
            jsonReader.endArray()
        } catch (e: Exception) {
            throw IllegalArgumentException(
                "JSON 数组解析失败（第 $rowIndex 条附近）：${e.javaClass.simpleName}"
            )
        }
        importer.finish()
    }

    private suspend fun importFlatRecordsFromJsonArray(
        array: JSONArray,
        targetLedgerId: String
    ): LegacyAccountingMigrationReport = financeRepo.tx {
        val importer = beginFlatImport(targetLedgerId)
        for (i in 0 until array.length()) {
            val rowIndex = i + 1
            val o = array.optJSONObject(i)
            if (o == null) {
                importer.recordInvalid(rowIndex, "非对象条目")
                continue
            }
            importer.process(readFlatJsonObject(o), rowIndex)
        }
        importer.finish()
    }

    private suspend fun beginFlatImport(targetLedgerId: String): FlatImportSession {
        var ledger = dao.ledger(targetLedgerId) ?: dao.ledgerRows().firstOrNull()
        if (ledger == null) {
            financeRepo.seedDefaultDataInTx()
            ledger = dao.ledger(targetLedgerId) ?: dao.ledgerRows().first()
        }
        val ledgerId = ledger.id
        if (dao.accountsForLedger(ledgerId).isEmpty() || dao.categoriesForLedger(ledgerId).isEmpty()) {
            financeRepo.seedLedgerDefaultsInTx(ledgerId)
        }

        val accountsByName = dao.accountsForLedger(ledgerId).associateBy { it.name }.toMutableMap()
        val accountsById = accountsByName.values.associateBy { it.id }.toMutableMap()
        val defaultAccount = accountsByName.values.firstOrNull { it.isDefaultExpense }
            ?: accountsByName.values.first()
        val categoriesByKey = dao.categoriesForLedger(ledgerId)
            .associateBy { Triple(it.type, it.parentId, it.name) }
            .toMutableMap()
        val existingTxs = dao.txRows()
        val existingTxIds = existingTxs.mapTo(mutableSetOf()) { it.id }
        val existingOpIds = existingTxs.mapNotNullTo(mutableSetOf()) { it.operationId }

        return FlatImportSession(
            ledgerId = ledgerId,
            accountsByName = accountsByName,
            accountsById = accountsById,
            defaultAccount = defaultAccount,
            categoriesByKey = categoriesByKey,
            existingTxIds = existingTxIds,
            existingOpIds = existingOpIds
        )
    }

    private inner class FlatImportSession(
        private val ledgerId: String,
        private val accountsByName: MutableMap<String, FinanceAccount>,
        private val accountsById: MutableMap<String, FinanceAccount>,
        private val defaultAccount: FinanceAccount,
        private val categoriesByKey: MutableMap<Triple<Int, String?, String>, FinanceCategory>,
        private val existingTxIds: MutableSet<String>,
        private val existingOpIds: MutableSet<String>
    ) {
        private val zone = ZoneId.systemDefault()
        private val pendingTxs = ArrayList<FinanceTx>(TX_BATCH_SIZE)
        private val balanceDeltas = mutableMapOf<String, Long>()
        private val fallbackKeyCounts = mutableMapOf<String, Int>()
        private val warnings = mutableListOf<String>()

        private var accountsAdded = 0
        private var categoriesAdded = 0
        private var txAdded = 0
        private var skippedDuplicates = 0
        private var invalidCount = 0
        private var totalExp = 0L
        private var totalInc = 0L

        fun recordInvalid(rowIndex: Int, reason: String) {
            invalidCount++
            if (warnings.size < MAX_WARNINGS) {
                warnings.add("第 $rowIndex 条$reason，已跳过")
            }
        }

        suspend fun process(item: FlatRecordInput, rowIndex: Int) {
            val txType = parseFlatTxType(item.typeRaw)
            if (txType == null) {
                recordInvalid(rowIndex, "类型无效(${item.typeRaw ?: "空"})")
                return
            }

            val amountCents = item.amountCentsRaw?.trim()?.toLongOrNull()
                ?: parseYuanToCentsFlexible(item.amountRaw)
            if (amountCents == null || amountCents <= 0L) {
                recordInvalid(rowIndex, "金额无效(${item.amountRaw ?: item.amountCentsRaw ?: "空"})")
                return
            }

            val occMillis = parseFlexibleDateMillisOrNull(item.dateRaw, zone)
            if (occMillis == null) {
                recordInvalid(rowIndex, "日期无效(${item.dateRaw ?: "空"})")
                return
            }

            val cleanAccName = item.accountName?.trim()?.takeIf { it.isNotEmpty() } ?: defaultAccount.name
            val acc = getOrCreateAccount(cleanAccName)

            val toAcc = if (txType == FinanceConsts.TX_TRANSFER) {
                val cleanToName = item.toAccountName?.trim()?.takeIf { it.isNotEmpty() }
                if (cleanToName == null) {
                    recordInvalid(rowIndex, "转账缺少转入账户")
                    return
                }
                val resolvedTo = getOrCreateAccount(cleanToName)
                if (resolvedTo.id == acc.id) {
                    recordInvalid(rowIndex, "转入账户与转出账户相同")
                    return
                }
                resolvedTo
            } else null

            val cleanCatName = item.categoryName?.trim()?.takeIf { it.isNotEmpty() }
            val cleanSubCatName = item.subCategoryName?.trim()?.takeIf { it.isNotEmpty() }
            val cat = if (txType == FinanceConsts.TX_TRANSFER) {
                null
            } else {
                getOrCreateCategory(txType, null, cleanCatName ?: "其他")
            }
            val subCat = if (cat != null && cleanSubCatName != null) {
                getOrCreateCategory(txType, cat.id, cleanSubCatName)
            } else null

            val cleanNote = item.note?.trim().orEmpty()
            val cleanRecordId = item.recordId?.trim()?.takeIf { it.isNotEmpty() }
            val explicitOpId = item.operationId?.trim()?.takeIf { it.isNotEmpty() }
            val newId: String
            val opId: String
            if (cleanRecordId != null) {
                newId = "aa_tx_$cleanRecordId"
                opId = explicitOpId ?: "aa_record_$cleanRecordId"
            } else {
                val baseSig = "$occMillis|$txType|$amountCents|${acc.name}|${toAcc?.name.orEmpty()}|${cat?.name.orEmpty()}|$cleanNote"
                val seq = (fallbackKeyCounts[baseSig] ?: 0) + 1
                fallbackKeyCounts[baseSig] = seq
                val digest = sha256Prefix("$baseSig|$seq", 24)
                newId = "aa_flat_$digest"
                opId = explicitOpId ?: "aa_flat_$digest"
            }

            if (newId in existingTxIds || opId in existingOpIds) {
                skippedDuplicates++
                return
            }

            val localDate = Instant.ofEpochMilli(occMillis).atZone(zone).toLocalDate().toString()
            val normalizedSource = normalizeSource(item.source)
            val rowTs = now()
            pendingTxs.add(
                FinanceTx(
                    id = newId,
                    ledgerId = ledgerId,
                    type = txType,
                    amountCents = amountCents,
                    categoryId = cat?.id,
                    subCategoryId = subCat?.id,
                    accountId = acc.id,
                    toAccountId = toAcc?.id,
                    note = cleanNote,
                    occurredAtMillis = occMillis,
                    localDate = localDate,
                    source = normalizedSource,
                    operationId = opId,
                    createdAt = rowTs,
                    updatedAt = rowTs
                )
            )
            existingTxIds.add(newId)
            existingOpIds.add(opId)
            if (pendingTxs.size >= TX_BATCH_SIZE) {
                dao.insertTransactions(pendingTxs)
                pendingTxs.clear()
            }

            when (txType) {
                FinanceConsts.TX_EXPENSE -> {
                    balanceDeltas[acc.id] = (balanceDeltas[acc.id] ?: 0L) - amountCents
                    totalExp += amountCents
                }
                FinanceConsts.TX_INCOME -> {
                    balanceDeltas[acc.id] = (balanceDeltas[acc.id] ?: 0L) + amountCents
                    totalInc += amountCents
                }
                FinanceConsts.TX_TRANSFER -> {
                    balanceDeltas[acc.id] = (balanceDeltas[acc.id] ?: 0L) - amountCents
                    val targetId = requireNotNull(toAcc).id
                    balanceDeltas[targetId] = (balanceDeltas[targetId] ?: 0L) + amountCents
                }
            }
            txAdded++
        }

        suspend fun finish(): LegacyAccountingMigrationReport {
            if (pendingTxs.isNotEmpty()) {
                dao.insertTransactions(pendingTxs)
                pendingTxs.clear()
            }
            val updateTs = now()
            balanceDeltas.forEach { (accId, delta) ->
                if (delta != 0L) {
                    val acc = accountsById[accId] ?: dao.account(accId)
                    if (acc != null) {
                        val updated = acc.copy(balanceCents = acc.balanceCents + delta, updatedAt = updateTs)
                        dao.update(updated)
                        accountsById[accId] = updated
                    }
                }
            }
            if (invalidCount > warnings.size) {
                warnings.add("另有 ${invalidCount - warnings.size} 条格式不完整记录已跳过")
            }
            return LegacyAccountingMigrationReport(
                format = "ai-accounting-records",
                version = 1,
                ledgersAdded = 0,
                accountsAdded = accountsAdded,
                categoriesAdded = categoriesAdded,
                transactionsAdded = txAdded,
                budgetsAdded = 0,
                savingsAdded = 0,
                recurringAdded = 0,
                agentsAdded = 0,
                sessionsAdded = 0,
                messagesAdded = 0,
                skippedDuplicates = skippedDuplicates,
                totalImportedExpenseCents = totalExp,
                totalImportedIncomeCents = totalInc,
                warnings = warnings
            )
        }

        private suspend fun getOrCreateAccount(rawName: String): FinanceAccount {
            val clean = rawName.trim().take(40).ifEmpty { defaultAccount.name }
            accountsByName[clean]?.let { return it }
            val accType = guessAccountType(clean)
            val created = FinanceAccount(
                id = newId(),
                ledgerId = ledgerId,
                name = clean,
                type = accType,
                iconName = accType
            )
            dao.insert(created)
            accountsByName[clean] = created
            accountsById[created.id] = created
            accountsAdded++
            return created
        }

        private suspend fun getOrCreateCategory(
            txType: Int,
            parentId: String?,
            rawName: String
        ): FinanceCategory {
            val clean = rawName.trim().take(30).ifEmpty { "其他" }
            val key = Triple(txType, parentId, clean)
            categoriesByKey[key]?.let { return it }
            val sortOrder = categoriesByKey.keys.count { it.first == txType && it.second == parentId }
            val created = FinanceCategory(
                id = newId(),
                ledgerId = ledgerId,
                name = clean,
                type = txType,
                parentId = parentId,
                sortOrder = sortOrder,
                isPreset = false
            )
            dao.insert(created)
            categoriesByKey[key] = created
            categoriesAdded++
            return created
        }
    }

    private fun readFlatObject(reader: JsonReader): FlatRecordInput {
        var dateRaw: String? = null
        var typeRaw: String? = null
        var amountRaw: String? = null
        var amountCentsRaw: String? = null
        var categoryName: String? = null
        var subCategoryName: String? = null
        var accountName: String? = null
        var toAccountName: String? = null
        var note: String? = null
        var source: String? = null
        var recordId: String? = null
        var operationId: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "日期", "时间", "date", "occurredAt", "createdAt" -> dateRaw = reader.nextStringOrNull()
                "类型", "收/支", "type" -> typeRaw = reader.nextStringOrNull()
                "金额", "金额(元)", "amount" -> amountRaw = reader.nextStringOrNull()
                "amountCents" -> amountCentsRaw = reader.nextStringOrNull()
                "分类", "category", "categoryName" -> categoryName = reader.nextStringOrNull()
                "二级分类", "subCategory", "subCategoryName" -> subCategoryName = reader.nextStringOrNull()
                "账户", "account", "accountName" -> accountName = reader.nextStringOrNull()
                "转入账户", "toAccount", "toAccountName" -> toAccountName = reader.nextStringOrNull()
                "备注", "note", "remark" -> note = reader.nextStringOrNull()
                "来源", "source" -> source = reader.nextStringOrNull()
                "记录ID", "recordId", "id" -> recordId = reader.nextStringOrNull()
                "operationId" -> operationId = reader.nextStringOrNull()
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return FlatRecordInput(
            dateRaw = dateRaw,
            typeRaw = typeRaw,
            amountRaw = amountRaw,
            amountCentsRaw = amountCentsRaw,
            categoryName = categoryName,
            subCategoryName = subCategoryName,
            accountName = accountName,
            toAccountName = toAccountName,
            note = note,
            source = source,
            recordId = recordId,
            operationId = operationId
        )
    }

    private fun readFlatJsonObject(o: JSONObject): FlatRecordInput {
        fun optStr(vararg keys: String): String? {
            for (k in keys) {
                if (!o.has(k) || o.isNull(k)) continue
                val v = o.opt(k)?.toString()
                if (v != null) return v
            }
            return null
        }
        return FlatRecordInput(
            dateRaw = optStr("日期", "时间", "date", "occurredAt", "createdAt"),
            typeRaw = optStr("类型", "收/支", "type"),
            amountRaw = optStr("金额", "金额(元)", "amount"),
            amountCentsRaw = optStr("amountCents"),
            categoryName = optStr("分类", "category", "categoryName"),
            subCategoryName = optStr("二级分类", "subCategory", "subCategoryName"),
            accountName = optStr("账户", "account", "accountName"),
            toAccountName = optStr("转入账户", "toAccount", "toAccountName"),
            note = optStr("备注", "note", "remark"),
            source = optStr("来源", "source"),
            recordId = optStr("记录ID", "recordId", "id"),
            operationId = optStr("operationId")
        )
    }

    private fun JsonReader.nextStringOrNull(): String? = when (peek()) {
        JsonToken.NULL -> {
            nextNull()
            null
        }
        JsonToken.BOOLEAN -> nextBoolean().toString()
        JsonToken.NUMBER, JsonToken.STRING -> nextString()
        else -> {
            skipValue()
            null
        }
    }

    private fun parseFlatTxType(raw: String?): Int? = when (raw?.trim()?.lowercase()) {
        "支出", "expense", "0" -> FinanceConsts.TX_EXPENSE
        "收入", "income", "1" -> FinanceConsts.TX_INCOME
        "转账", "transfer", "2" -> FinanceConsts.TX_TRANSFER
        else -> null
    }

    private fun parseYuanToCentsFlexible(raw: String?): Long? {
        val cleaned = raw?.replace(Regex("[¥￥,，\\s]"), "")?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        return runCatching {
            BigDecimal(cleaned).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
        }.getOrNull()
    }

    private fun parseFlexibleDateMillisOrNull(raw: String?, zone: ZoneId): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        s.toLongOrNull()?.let { num ->
            return when {
                num >= 1_000_000_000_000L -> num
                num >= 1_000_000_000L -> num * 1000L
                else -> null
            }
        }
        for (fmt in DATE_TIME_FORMATTERS) {
            runCatching { LocalDateTime.parse(s, fmt) }.getOrNull()?.let {
                return it.atZone(zone).toInstant().toEpochMilli()
            }
        }
        runCatching { Instant.parse(s) }.getOrNull()?.let { return it.toEpochMilli() }
        runCatching { OffsetDateTime.parse(s) }.getOrNull()?.let { return it.toInstant().toEpochMilli() }
        runCatching { LocalDateTime.parse(s.substringBefore('.')) }.getOrNull()?.let {
            return it.atZone(zone).toInstant().toEpochMilli()
        }
        for (fmt in DATE_ONLY_FORMATTERS) {
            runCatching { LocalDate.parse(s, fmt) }.getOrNull()?.let {
                return it.atStartOfDay(zone).toInstant().toEpochMilli()
            }
        }
        return null
    }

    private fun guessAccountType(name: String): String = when {
        "微信" in name || "零钱" in name -> "wechat"
        "支付宝" in name || "花呗" in name || "余额宝" in name -> "alipay"
        "现金" in name -> "cash"
        "银行" in name || "卡" in name -> "bank"
        else -> "other"
    }

    private fun normalizeSource(raw: String?): String = when (val s = raw?.trim()?.lowercase().orEmpty()) {
        "" -> FinanceConsts.SOURCE_IMPORT
        "ai" -> FinanceConsts.SOURCE_AI
        "manual" -> FinanceConsts.SOURCE_MANUAL
        "wechat" -> FinanceConsts.SOURCE_WECHAT
        "recurring" -> FinanceConsts.SOURCE_RECURRING
        else -> s.take(24)
    }

    private fun sha256Prefix(input: String, length: Int): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(length)
    }

    private fun parseIsoMillis(raw: String): Long {
        if (raw.isBlank()) return now()
        return parseFlexibleDateMillisOrNull(raw, ZoneId.systemDefault()) ?: now()
    }
}
