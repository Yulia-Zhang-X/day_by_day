package com.growtharchive.data
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
val MIGRATION_2_3=object:Migration(2,3){override fun migrate(db:SupportSQLiteDatabase){
 db.execSQL("CREATE TABLE IF NOT EXISTS `journal` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `localDate` TEXT NOT NULL, `zoneId` TEXT NOT NULL, `state` TEXT NOT NULL, `targetId` TEXT, `baseRevision` INTEGER, `revision` INTEGER NOT NULL, `scope` TEXT NOT NULL, `rangeStart` TEXT, `rangeEnd` TEXT, `chapterId` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
 db.execSQL("CREATE TABLE IF NOT EXISTS `journal_block` (`id` TEXT NOT NULL, `journalId` TEXT NOT NULL, `kind` TEXT NOT NULL, `position` INTEGER NOT NULL, `text` TEXT NOT NULL, `assetId` TEXT, `dataMode` TEXT NOT NULL, `snapshotStart` TEXT, `snapshotEnd` TEXT, `capturedAt` INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`journalId`) REFERENCES `journal`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`assetId`) REFERENCES `asset`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)")
 db.execSQL("CREATE INDEX IF NOT EXISTS `index_journal_block_journalId` ON `journal_block` (`journalId`)")
 db.execSQL("CREATE INDEX IF NOT EXISTS `index_journal_block_assetId` ON `journal_block` (`assetId`)")
 db.execSQL("CREATE TABLE IF NOT EXISTS `journal_check` (`id` TEXT NOT NULL, `blockId` TEXT NOT NULL, `position` INTEGER NOT NULL, `text` TEXT NOT NULL, `done` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`blockId`) REFERENCES `journal_block`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
 db.execSQL("CREATE INDEX IF NOT EXISTS `index_journal_check_blockId` ON `journal_check` (`blockId`)")
 db.execSQL("CREATE TABLE IF NOT EXISTS `journal_snapshot` (`blockId` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `label` TEXT NOT NULL, `seconds` INTEGER NOT NULL, PRIMARY KEY(`blockId`,`categoryId`), FOREIGN KEY(`blockId`) REFERENCES `journal_block`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
}}
