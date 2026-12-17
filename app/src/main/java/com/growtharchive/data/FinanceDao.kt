package com.growtharchive.data

import androidx.room.*

@Dao
interface FinanceDao {
    @Query("SELECT * FROM finance_ledger ORDER BY createdAt ASC")
    suspend fun ledgerRows(): List<FinanceLedger>

    @Query("SELECT * FROM finance_ledger WHERE id = :id LIMIT 1")
    suspend fun ledger(id: String): FinanceLedger?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: FinanceLedger)

    @Update
    suspend fun update(row: FinanceLedger): Int

    @Delete
    suspend fun delete(row: FinanceLedger): Int

    @Query("SELECT * FROM finance_account ORDER BY createdAt ASC")
    suspend fun accountRows(): List<FinanceAccount>

    @Query("SELECT * FROM finance_account WHERE ledgerId = :ledgerId ORDER BY createdAt ASC")
    suspend fun accountsForLedger(ledgerId: String): List<FinanceAccount>

    @Query("SELECT * FROM finance_account WHERE id = :id LIMIT 1")
    suspend fun account(id: String): FinanceAccount?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: FinanceAccount)

    @Update
    suspend fun update(row: FinanceAccount): Int

    @Delete
    suspend fun delete(row: FinanceAccount): Int

    @Query("SELECT * FROM finance_category ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun categoryRows(): List<FinanceCategory>

    @Query("SELECT * FROM finance_category WHERE ledgerId = :ledgerId ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun categoriesForLedger(ledgerId: String): List<FinanceCategory>

    @Query("SELECT * FROM finance_category WHERE id = :id LIMIT 1")
    suspend fun category(id: String): FinanceCategory?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: FinanceCategory)

    @Update
    suspend fun update(row: FinanceCategory): Int

    @Delete
    suspend fun delete(row: FinanceCategory): Int

    @Query("SELECT * FROM finance_tx ORDER BY occurredAtMillis DESC, createdAt DESC")
    suspend fun txRows(): List<FinanceTx>

    @Query("SELECT * FROM finance_tx WHERE ledgerId = :ledgerId AND deletedAt IS NULL ORDER BY occurredAtMillis DESC, createdAt DESC")
    suspend fun activeTxForLedger(ledgerId: String): List<FinanceTx>

    @Query("SELECT * FROM finance_tx WHERE id = :id LIMIT 1")
    suspend fun tx(id: String): FinanceTx?

    @Query("SELECT * FROM finance_tx WHERE operationId = :operationId LIMIT 1")
    suspend fun txByOperationId(operationId: String): FinanceTx?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: FinanceTx)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransactions(rows: List<FinanceTx>)

    @Update
    suspend fun update(row: FinanceTx): Int

    @Delete
    suspend fun delete(row: FinanceTx): Int

    @Query("SELECT * FROM finance_budget ORDER BY yearMonth DESC, createdAt ASC")
    suspend fun budgetRows(): List<FinanceBudget>

    @Query("SELECT * FROM finance_budget WHERE ledgerId = :ledgerId AND yearMonth = :yearMonth ORDER BY createdAt ASC")
    suspend fun budgetsForMonth(ledgerId: String, yearMonth: String): List<FinanceBudget>

    @Query("SELECT * FROM finance_budget WHERE id = :id LIMIT 1")
    suspend fun budget(id: String): FinanceBudget?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: FinanceBudget)

    @Update
    suspend fun update(row: FinanceBudget): Int

    @Delete
    suspend fun delete(row: FinanceBudget): Int

    @Query("SELECT * FROM savings_goal ORDER BY createdAt DESC")
    suspend fun savingsGoalRows(): List<SavingsGoal>

    @Query("SELECT * FROM savings_goal WHERE ledgerId = :ledgerId ORDER BY createdAt DESC")
    suspend fun savingsForLedger(ledgerId: String): List<SavingsGoal>

    @Query("SELECT * FROM savings_goal WHERE id = :id LIMIT 1")
    suspend fun savingsGoal(id: String): SavingsGoal?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: SavingsGoal)

    @Update
    suspend fun update(row: SavingsGoal): Int

    @Delete
    suspend fun delete(row: SavingsGoal): Int

    @Query("SELECT * FROM recurring_tx ORDER BY nextOccurrenceMillis ASC")
    suspend fun recurringRows(): List<RecurringTx>

    @Query("SELECT * FROM recurring_tx WHERE id = :id LIMIT 1")
    suspend fun recurring(id: String): RecurringTx?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: RecurringTx)

    @Update
    suspend fun update(row: RecurringTx): Int

    @Delete
    suspend fun delete(row: RecurringTx): Int

    @Query("SELECT * FROM finance_tag ORDER BY createdAt ASC")
    suspend fun tagRows(): List<FinanceTag>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: FinanceTag)

    @Delete
    suspend fun delete(row: FinanceTag): Int

    @Query("SELECT * FROM finance_tx_tag")
    suspend fun txTagRows(): List<FinanceTxTag>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: FinanceTxTag)

    @Query("DELETE FROM finance_tx_tag WHERE txId = :txId")
    suspend fun clearTxTags(txId: String)

    @Query("SELECT * FROM ai_agent ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun agentRows(): List<AiAgent>

    @Query("SELECT * FROM ai_agent WHERE id = :id LIMIT 1")
    suspend fun agent(id: String): AiAgent?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: AiAgent)

    @Update
    suspend fun update(row: AiAgent): Int

    @Delete
    suspend fun delete(row: AiAgent): Int

    @Query("SELECT * FROM chat_session ORDER BY lastMessageAt DESC")
    suspend fun sessionRows(): List<ChatSession>

    @Query("SELECT * FROM chat_session WHERE id = :id LIMIT 1")
    suspend fun session(id: String): ChatSession?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: ChatSession)

    @Update
    suspend fun update(row: ChatSession): Int

    @Delete
    suspend fun delete(row: ChatSession): Int

    @Query("SELECT * FROM chat_message ORDER BY createdAt ASC")
    suspend fun messageRows(): List<ChatMessage>

    @Query("SELECT * FROM chat_message WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    suspend fun messagesForSession(sessionId: String): List<ChatMessage>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: ChatMessage)

    @Update
    suspend fun update(row: ChatMessage): Int

    @Query("SELECT * FROM ai_operation WHERE sessionId = :sessionId")
    suspend fun operationsForSession(sessionId: String): List<AiOperation>

    @Query("SELECT * FROM ai_operation ORDER BY createdAt DESC")
    suspend fun aiOperationRows(): List<AiOperation>

    @Query("SELECT * FROM ai_operation WHERE operationId = :operationId LIMIT 1")
    suspend fun aiOperationByOpId(operationId: String): AiOperation?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: AiOperation)

    @Update
    suspend fun update(row: AiOperation): Int

    @Query("SELECT * FROM session_bill_ref WHERE sessionId = :sessionId ORDER BY displayIndex ASC")
    suspend fun billRefs(sessionId: String): List<SessionBillRef>

    @Query("DELETE FROM session_bill_ref WHERE sessionId = :sessionId")
    suspend fun clearBillRefs(sessionId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(row: SessionBillRef)
}
