package com.growtharchive.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

object FinanceConsts {
    const val TX_EXPENSE = 0
    const val TX_INCOME = 1
    const val TX_TRANSFER = 2

    const val SOURCE_MANUAL = "manual"
    const val SOURCE_AI = "ai"
    const val SOURCE_RECURRING = "recurring"
    const val SOURCE_WECHAT = "wechat"
    const val SOURCE_IMPORT = "import"

    const val DEFAULT_LEDGER_ID = "ledger_default"
    const val DEFAULT_AGENT_ID = "preset_flatterer"
}

fun formatCents(cents: Long, showSymbol: Boolean = true): String {
    val abs = kotlin.math.abs(cents)
    val yuan = abs / 100
    val rem = abs % 100
    val sign = if (cents < 0) "-" else ""
    val num = "$yuan.${rem.toString().padStart(2, '0')}"
    return if (showSymbol) "${sign}¥$num" else "$sign$num"
}

fun parseYuanToCents(raw: String): Long? {
    var s = raw.replace(Regex("[¥￥,，\\s]"), "")
    if (s.isEmpty()) return null
    var negative = false
    if (s.startsWith("-")) {
        negative = true
        s = s.substring(1)
    } else if (s.startsWith("+")) {
        s = s.substring(1)
    }
    if (s.isEmpty()) return null
    val parts = s.split('.')
    if (parts.size > 2) return null
    val yuanPart = if (parts[0].isEmpty()) "0" else parts[0]
    val yuan = yuanPart.toLongOrNull() ?: return null
    val cents = if (parts.size == 2) {
        val frac = parts[1]
        if (frac.any { !it.isDigit() }) return null
        frac.padEnd(2, '0').substring(0, 2).toLongOrNull() ?: return null
    } else 0L
    val total = yuan * 100L + cents
    return if (negative) -total else total
}

@Entity(
    tableName = "finance_ledger",
    primaryKeys = ["id"],
    indices = [Index(name = "idx_finance_ledger_archived", value = ["isArchived"])]
)
data class FinanceLedger(
    val id: String,
    val name: String,
    val description: String = "",
    val isArchived: Boolean = false,
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "finance_account",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = FinanceLedger::class,
            parentColumns = ["id"],
            childColumns = ["ledgerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index(name = "idx_finance_account_ledger", value = ["ledgerId"])]
)
data class FinanceAccount(
    val id: String,
    val ledgerId: String,
    val name: String,
    val type: String = "other",
    val initialBalanceCents: Long = 0L,
    val balanceCents: Long = 0L,
    val iconName: String = "wallet",
    val colorValue: Long? = null,
    val isDefaultExpense: Boolean = false,
    val isArchived: Boolean = false,
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "finance_category",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = FinanceLedger::class,
            parentColumns = ["id"],
            childColumns = ["ledgerId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = FinanceCategory::class,
            parentColumns = ["id"],
            childColumns = ["parentId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(name = "idx_finance_cat_ledger_type", value = ["ledgerId", "type"]),
        Index(name = "idx_finance_cat_parent", value = ["parentId"])
    ]
)
data class FinanceCategory(
    val id: String,
    val ledgerId: String,
    val name: String,
    val type: Int,
    val parentId: String? = null,
    val iconName: String = "tag",
    val colorValue: Long? = null,
    val sortOrder: Int = 0,
    val isPreset: Boolean = false,
    val isHidden: Boolean = false,
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "finance_tx",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = FinanceLedger::class,
            parentColumns = ["id"],
            childColumns = ["ledgerId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = FinanceAccount::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = FinanceAccount::class,
            parentColumns = ["id"],
            childColumns = ["toAccountId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = FinanceCategory::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = FinanceCategory::class,
            parentColumns = ["id"],
            childColumns = ["subCategoryId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = Project::class,
            parentColumns = ["id"],
            childColumns = ["growthProjectId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(name = "idx_finance_tx_ledger_date", value = ["ledgerId", "localDate"]),
        Index(name = "idx_finance_tx_account_date", value = ["accountId", "occurredAtMillis"]),
        Index(name = "idx_finance_tx_to_account", value = ["toAccountId"]),
        Index(name = "idx_finance_tx_category_date", value = ["categoryId", "localDate"]),
        Index(name = "idx_finance_tx_subcat", value = ["subCategoryId"]),
        Index(name = "idx_finance_tx_project", value = ["growthProjectId"]),
        Index(name = "idx_finance_tx_deleted", value = ["deletedAt"]),
        Index(name = "idx_finance_tx_op_id", value = ["operationId"], unique = true)
    ]
)
data class FinanceTx(
    val id: String,
    val ledgerId: String,
    val type: Int,
    val amountCents: Long,
    val categoryId: String? = null,
    val subCategoryId: String? = null,
    val accountId: String,
    val toAccountId: String? = null,
    val note: String = "",
    val occurredAtMillis: Long,
    val localDate: String,
    val source: String = FinanceConsts.SOURCE_MANUAL,
    val operationId: String? = null,
    val growthProjectId: String? = null,
    val deletedAt: Long? = null,
    val deletedBy: String? = null,
    val deletionSource: String? = null,
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "finance_budget",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = FinanceLedger::class,
            parentColumns = ["id"],
            childColumns = ["ledgerId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = FinanceCategory::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Project::class,
            parentColumns = ["id"],
            childColumns = ["growthProjectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(name = "idx_finance_budget_ledger_month", value = ["ledgerId", "yearMonth"]),
        Index(name = "idx_finance_budget_cat", value = ["categoryId"]),
        Index(name = "idx_finance_budget_project", value = ["growthProjectId"])
    ]
)
data class FinanceBudget(
    val id: String,
    val ledgerId: String,
    val categoryId: String? = null,
    val growthProjectId: String? = null,
    val yearMonth: String,
    val amountCents: Long,
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "savings_goal",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = FinanceLedger::class,
            parentColumns = ["id"],
            childColumns = ["ledgerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(name = "idx_savings_goal_ledger", value = ["ledgerId"])]
)
data class SavingsGoal(
    val id: String,
    val ledgerId: String,
    val name: String,
    val targetCents: Long,
    val savedCents: Long = 0L,
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "recurring_tx",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = FinanceLedger::class,
            parentColumns = ["id"],
            childColumns = ["ledgerId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = FinanceAccount::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = FinanceAccount::class,
            parentColumns = ["id"],
            childColumns = ["toAccountId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = FinanceCategory::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(name = "idx_recurring_tx_ledger", value = ["ledgerId"]),
        Index(name = "idx_recurring_tx_next", value = ["nextOccurrenceMillis"]),
        Index(name = "idx_recurring_tx_account", value = ["accountId"]),
        Index(name = "idx_recurring_tx_to_account", value = ["toAccountId"]),
        Index(name = "idx_recurring_tx_cat", value = ["categoryId"])
    ]
)
data class RecurringTx(
    val id: String,
    val ledgerId: String,
    val type: Int,
    val amountCents: Long,
    val categoryId: String? = null,
    val accountId: String,
    val toAccountId: String? = null,
    val note: String = "",
    val recurrenceRule: String,
    val nextOccurrenceMillis: Long,
    val isActive: Boolean = true,
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "finance_tag",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = FinanceLedger::class,
            parentColumns = ["id"],
            childColumns = ["ledgerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(name = "idx_finance_tag_ledger", value = ["ledgerId"])]
)
data class FinanceTag(
    val id: String,
    val ledgerId: String,
    val name: String,
    val colorValue: Long? = null,
    val createdAt: Long = now()
)

@Entity(
    tableName = "finance_tx_tag",
    primaryKeys = ["txId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = FinanceTx::class,
            parentColumns = ["id"],
            childColumns = ["txId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = FinanceTag::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(name = "idx_finance_tx_tag_tag", value = ["tagId"])]
)
data class FinanceTxTag(
    val txId: String,
    val tagId: String
)

@Entity(
    tableName = "ai_agent",
    primaryKeys = ["id"],
    indices = [Index(name = "idx_ai_agent_default", value = ["isDefault"])]
)
data class AiAgent(
    val id: String,
    val name: String,
    val avatarPath: String? = null,
    val description: String = "",
    val personality: String = "",
    val systemPrompt: String = "",
    val greeting: String = "",
    val replyStyle: String = "",
    val isPreset: Boolean = false,
    val isDefault: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "chat_session",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = AiAgent::class,
            parentColumns = ["id"],
            childColumns = ["agentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(name = "idx_chat_session_agent", value = ["agentId"])]
)
data class ChatSession(
    val id: String,
    val agentId: String,
    val title: String = "新会话",
    val contextSummary: String = "{}",
    val lastMessageAt: Long = now(),
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "chat_message",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = ChatSession::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(name = "idx_chat_message_session", value = ["sessionId", "createdAt"])]
)
data class ChatMessage(
    val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val batchId: String? = null,
    val operationId: String? = null,
    val status: String = "done",
    val createdAt: Long = now()
)

@Entity(
    tableName = "ai_operation",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = ChatSession::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(name = "idx_ai_operation_op_id", value = ["operationId"], unique = true),
        Index(name = "idx_ai_operation_session", value = ["sessionId"])
    ]
)
data class AiOperation(
    val id: String,
    val operationId: String,
    val sessionId: String? = null,
    val intent: String,
    val requestJson: String = "{}",
    val status: String = "pending",
    val affectedIdsJson: String = "[]",
    val errorMessage: String? = null,
    val createdAt: Long = now(),
    val updatedAt: Long = now()
)

@Entity(
    tableName = "session_bill_ref",
    primaryKeys = ["sessionId", "displayIndex"],
    indices = [Index(name = "idx_session_bill_ref_session", value = ["sessionId"])]
)
data class SessionBillRef(
    val sessionId: String,
    val displayIndex: Int,
    val txId: String,
    val ledgerId: String,
    val createdAt: Long = now()
)
