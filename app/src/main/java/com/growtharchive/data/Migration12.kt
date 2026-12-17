package com.growtharchive.data
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1,2) {
    override fun migrate(db:SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `project` (`id` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `archivedAt` INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`categoryId`) REFERENCES `category`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_project_categoryId` ON `project` (`categoryId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `metric` (`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `unit` TEXT NOT NULL, `direction` TEXT NOT NULL, `aggregation` TEXT NOT NULL, `initialValue` TEXT NOT NULL, `targetValue` TEXT NOT NULL, `periodDays` INTEGER NOT NULL, `active` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`projectId`) REFERENCES `project`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_metric_projectId` ON `metric` (`projectId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `record_project` (`recordId` TEXT NOT NULL, `projectId` TEXT NOT NULL, PRIMARY KEY(`recordId`,`projectId`), FOREIGN KEY(`recordId`) REFERENCES `record`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`projectId`) REFERENCES `project`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_record_project_projectId` ON `record_project` (`projectId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `effort_project` (`effortId` TEXT NOT NULL, `projectId` TEXT NOT NULL, PRIMARY KEY(`effortId`,`projectId`), FOREIGN KEY(`effortId`) REFERENCES `effort`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`projectId`) REFERENCES `project`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_effort_project_projectId` ON `effort_project` (`projectId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `effort_interval` (`id` TEXT NOT NULL, `effortId` TEXT NOT NULL, `startUtc` INTEGER NOT NULL, `endUtc` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`effortId`) REFERENCES `effort`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_effort_interval_effortId` ON `effort_interval` (`effortId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `metric_observation` (`id` TEXT NOT NULL, `metricId` TEXT NOT NULL, `recordId` TEXT NOT NULL, `observedAt` INTEGER NOT NULL, `localDate` TEXT NOT NULL, `numericValue` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`metricId`) REFERENCES `metric`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT, FOREIGN KEY(`recordId`) REFERENCES `record`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_metric_observation_metricId_localDate` ON `metric_observation` (`metricId`, `localDate`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_metric_observation_recordId` ON `metric_observation` (`recordId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `milestone` (`id` TEXT NOT NULL, `recordId` TEXT NOT NULL, `projectId` TEXT, `metricId` TEXT, `title` TEXT NOT NULL, `occurredDate` TEXT NOT NULL, `completed` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`recordId`) REFERENCES `record`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`projectId`) REFERENCES `project`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT, FOREIGN KEY(`metricId`) REFERENCES `metric`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_milestone_recordId` ON `milestone` (`recordId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_milestone_projectId` ON `milestone` (`projectId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_milestone_metricId` ON `milestone` (`metricId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `goal` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `mode` TEXT NOT NULL, `targetSec` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `archivedAt` INTEGER, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `goal_category` (`goalId` TEXT NOT NULL, `categoryId` TEXT NOT NULL, PRIMARY KEY(`goalId`,`categoryId`), FOREIGN KEY(`goalId`) REFERENCES `goal`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`categoryId`) REFERENCES `category`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_goal_category_categoryId` ON `goal_category` (`categoryId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `timer_session` (`id` TEXT NOT NULL, `state` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `projectIds` TEXT NOT NULL, `title` TEXT NOT NULL, `activeStartUtc` INTEGER, `activeStartElapsed` INTEGER, `accumulatedSec` INTEGER NOT NULL, `zoneId` TEXT NOT NULL, `bootCount` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `savedRecordId` TEXT, PRIMARY KEY(`id`), FOREIGN KEY(`categoryId`) REFERENCES `category`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_timer_session_categoryId` ON `timer_session` (`categoryId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `timer_segment` (`id` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `startUtc` INTEGER NOT NULL, `endUtc` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`sessionId`) REFERENCES `timer_session`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_timer_segment_sessionId` ON `timer_segment` (`sessionId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `plan_template` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `version` INTEGER NOT NULL, `content` TEXT NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `cycle_plan` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `startDate` TEXT NOT NULL, `endExclusive` TEXT NOT NULL, `templateId` TEXT, `copiedFromId` TEXT, `archivedAt` INTEGER, `revision` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `task` (`id` TEXT NOT NULL, `planId` TEXT NOT NULL, `title` TEXT NOT NULL, `priority` TEXT NOT NULL, `status` TEXT NOT NULL, `dueDate` TEXT, `completedAt` INTEGER, `sortOrder` INTEGER NOT NULL, `projectId` TEXT, `metricId` TEXT, PRIMARY KEY(`id`), FOREIGN KEY(`planId`) REFERENCES `cycle_plan`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`projectId`) REFERENCES `project`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT, FOREIGN KEY(`metricId`) REFERENCES `metric`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_planId_sortOrder` ON `task` (`planId`, `sortOrder`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_projectId` ON `task` (`projectId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_metricId` ON `task` (`metricId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `chapter_series` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `startDate` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `archivedAt` INTEGER, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `chapter` (`id` TEXT NOT NULL, `seriesId` TEXT NOT NULL, `ordinal` INTEGER NOT NULL, `planId` TEXT NOT NULL, `title` TEXT NOT NULL, `targetSec` INTEGER NOT NULL, `reflectionJournalId` TEXT, `reflection` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`seriesId`) REFERENCES `chapter_series`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`planId`) REFERENCES `cycle_plan`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_chapter_seriesId_ordinal` ON `chapter` (`seriesId`, `ordinal`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_chapter_planId` ON `chapter` (`planId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `plan_record` (`planId` TEXT NOT NULL, `recordId` TEXT NOT NULL, PRIMARY KEY(`planId`,`recordId`), FOREIGN KEY(`planId`) REFERENCES `cycle_plan`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`recordId`) REFERENCES `record`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_record_recordId` ON `plan_record` (`recordId`)")
    }
}
