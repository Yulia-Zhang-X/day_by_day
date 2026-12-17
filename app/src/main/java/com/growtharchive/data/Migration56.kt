package com.growtharchive.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `finance_ledger` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `isArchived` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_ledger_archived` ON `finance_ledger` (`isArchived`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `finance_account` (
                `id` TEXT NOT NULL,
                `ledgerId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `type` TEXT NOT NULL,
                `initialBalanceCents` INTEGER NOT NULL,
                `balanceCents` INTEGER NOT NULL,
                `iconName` TEXT NOT NULL,
                `colorValue` INTEGER,
                `isDefaultExpense` INTEGER NOT NULL,
                `isArchived` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`ledgerId`) REFERENCES `finance_ledger`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_account_ledger` ON `finance_account` (`ledgerId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `finance_category` (
                `id` TEXT NOT NULL,
                `ledgerId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `type` INTEGER NOT NULL,
                `parentId` TEXT,
                `iconName` TEXT NOT NULL,
                `colorValue` INTEGER,
                `sortOrder` INTEGER NOT NULL,
                `isPreset` INTEGER NOT NULL,
                `isHidden` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`ledgerId`) REFERENCES `finance_ledger`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                FOREIGN KEY(`parentId`) REFERENCES `finance_category`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_cat_ledger_type` ON `finance_category` (`ledgerId`, `type`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_cat_parent` ON `finance_category` (`parentId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `finance_tx` (
                `id` TEXT NOT NULL,
                `ledgerId` TEXT NOT NULL,
                `type` INTEGER NOT NULL,
                `amountCents` INTEGER NOT NULL,
                `categoryId` TEXT,
                `subCategoryId` TEXT,
                `accountId` TEXT NOT NULL,
                `toAccountId` TEXT,
                `note` TEXT NOT NULL,
                `occurredAtMillis` INTEGER NOT NULL,
                `localDate` TEXT NOT NULL,
                `source` TEXT NOT NULL,
                `operationId` TEXT,
                `growthProjectId` TEXT,
                `deletedAt` INTEGER,
                `deletedBy` TEXT,
                `deletionSource` TEXT,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`ledgerId`) REFERENCES `finance_ledger`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                FOREIGN KEY(`accountId`) REFERENCES `finance_account`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                FOREIGN KEY(`toAccountId`) REFERENCES `finance_account`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                FOREIGN KEY(`categoryId`) REFERENCES `finance_category`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                FOREIGN KEY(`subCategoryId`) REFERENCES `finance_category`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                FOREIGN KEY(`growthProjectId`) REFERENCES `project`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_tx_ledger_date` ON `finance_tx` (`ledgerId`, `localDate`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_tx_account_date` ON `finance_tx` (`accountId`, `occurredAtMillis`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_tx_to_account` ON `finance_tx` (`toAccountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_tx_category_date` ON `finance_tx` (`categoryId`, `localDate`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_tx_subcat` ON `finance_tx` (`subCategoryId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_tx_project` ON `finance_tx` (`growthProjectId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_tx_deleted` ON `finance_tx` (`deletedAt`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `idx_finance_tx_op_id` ON `finance_tx` (`operationId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `finance_budget` (
                `id` TEXT NOT NULL,
                `ledgerId` TEXT NOT NULL,
                `categoryId` TEXT,
                `growthProjectId` TEXT,
                `yearMonth` TEXT NOT NULL,
                `amountCents` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`ledgerId`) REFERENCES `finance_ledger`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`categoryId`) REFERENCES `finance_category`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`growthProjectId`) REFERENCES `project`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_budget_ledger_month` ON `finance_budget` (`ledgerId`, `yearMonth`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_budget_cat` ON `finance_budget` (`categoryId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_budget_project` ON `finance_budget` (`growthProjectId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `savings_goal` (
                `id` TEXT NOT NULL,
                `ledgerId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `targetCents` INTEGER NOT NULL,
                `savedCents` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`ledgerId`) REFERENCES `finance_ledger`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_savings_goal_ledger` ON `savings_goal` (`ledgerId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `recurring_tx` (
                `id` TEXT NOT NULL,
                `ledgerId` TEXT NOT NULL,
                `type` INTEGER NOT NULL,
                `amountCents` INTEGER NOT NULL,
                `categoryId` TEXT,
                `accountId` TEXT NOT NULL,
                `toAccountId` TEXT,
                `note` TEXT NOT NULL,
                `recurrenceRule` TEXT NOT NULL,
                `nextOccurrenceMillis` INTEGER NOT NULL,
                `isActive` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`ledgerId`) REFERENCES `finance_ledger`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`accountId`) REFERENCES `finance_account`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`toAccountId`) REFERENCES `finance_account`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                FOREIGN KEY(`categoryId`) REFERENCES `finance_category`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_recurring_tx_ledger` ON `recurring_tx` (`ledgerId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_recurring_tx_next` ON `recurring_tx` (`nextOccurrenceMillis`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_recurring_tx_account` ON `recurring_tx` (`accountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_recurring_tx_to_account` ON `recurring_tx` (`toAccountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_recurring_tx_cat` ON `recurring_tx` (`categoryId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `finance_tag` (
                `id` TEXT NOT NULL,
                `ledgerId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `colorValue` INTEGER,
                `createdAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`ledgerId`) REFERENCES `finance_ledger`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_tag_ledger` ON `finance_tag` (`ledgerId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `finance_tx_tag` (
                `txId` TEXT NOT NULL,
                `tagId` TEXT NOT NULL,
                PRIMARY KEY(`txId`, `tagId`),
                FOREIGN KEY(`txId`) REFERENCES `finance_tx`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`tagId`) REFERENCES `finance_tag`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_finance_tx_tag_tag` ON `finance_tx_tag` (`tagId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `ai_agent` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `avatarPath` TEXT,
                `description` TEXT NOT NULL,
                `personality` TEXT NOT NULL,
                `systemPrompt` TEXT NOT NULL,
                `greeting` TEXT NOT NULL,
                `replyStyle` TEXT NOT NULL,
                `isPreset` INTEGER NOT NULL,
                `isDefault` INTEGER NOT NULL,
                `sortOrder` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_ai_agent_default` ON `ai_agent` (`isDefault`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `chat_session` (
                `id` TEXT NOT NULL,
                `agentId` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `contextSummary` TEXT NOT NULL,
                `lastMessageAt` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`agentId`) REFERENCES `ai_agent`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_chat_session_agent` ON `chat_session` (`agentId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `chat_message` (
                `id` TEXT NOT NULL,
                `sessionId` TEXT NOT NULL,
                `role` TEXT NOT NULL,
                `content` TEXT NOT NULL,
                `batchId` TEXT,
                `operationId` TEXT,
                `status` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`sessionId`) REFERENCES `chat_session`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_chat_message_session` ON `chat_message` (`sessionId`, `createdAt`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `ai_operation` (
                `id` TEXT NOT NULL,
                `operationId` TEXT NOT NULL,
                `sessionId` TEXT,
                `intent` TEXT NOT NULL,
                `requestJson` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `affectedIdsJson` TEXT NOT NULL,
                `errorMessage` TEXT,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`sessionId`) REFERENCES `chat_session`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )"""
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `idx_ai_operation_op_id` ON `ai_operation` (`operationId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_ai_operation_session` ON `ai_operation` (`sessionId`)")

        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `session_bill_ref` (
                `sessionId` TEXT NOT NULL,
                `displayIndex` INTEGER NOT NULL,
                `txId` TEXT NOT NULL,
                `ledgerId` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                PRIMARY KEY(`sessionId`, `displayIndex`)
            )"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `idx_session_bill_ref_session` ON `session_bill_ref` (`sessionId`)")
    }
}
