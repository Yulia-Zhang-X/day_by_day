package com.growtharchive.data

import androidx.room.*

@Entity(tableName = "project", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["categoryId"], unique = false)])
data class Project(
    val id:String,
    val categoryId:String,
    val name:String,
    val description:String="",
    val sortOrder:Int=0,
    val archivedAt:Long?=null
)

@Entity(tableName = "metric", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Project::class, parentColumns = ["id"], childColumns = ["projectId"], onDelete = ForeignKey.CASCADE)], indices = [Index(value = ["projectId"], unique = false)])
data class Metric(
    val id:String,
    val projectId:String,
    val name:String,
    val kind:String,
    val unit:String,
    val direction:String,
    val aggregation:String,
    val initialValue:String,
    val targetValue:String,
    val periodDays:Int,
    val active:Boolean=true
)

@Entity(tableName = "record_project", primaryKeys = ["recordId", "projectId"], foreignKeys = [ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["recordId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Project::class, parentColumns = ["id"], childColumns = ["projectId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["projectId"], unique = false)])
data class RecordProject(
    val recordId:String,
    val projectId:String
)

@Entity(tableName = "effort_project", primaryKeys = ["effortId", "projectId"], foreignKeys = [ForeignKey(entity = Effort::class, parentColumns = ["id"], childColumns = ["effortId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Project::class, parentColumns = ["id"], childColumns = ["projectId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["projectId"], unique = false)])
data class EffortProject(
    val effortId:String,
    val projectId:String
)

@Entity(tableName = "effort_interval", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Effort::class, parentColumns = ["id"], childColumns = ["effortId"], onDelete = ForeignKey.CASCADE)], indices = [Index(value = ["effortId"], unique = false)])
data class EffortInterval(
    val id:String,
    val effortId:String,
    val startUtc:Long,
    val endUtc:Long
)

@Entity(tableName = "metric_observation", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Metric::class, parentColumns = ["id"], childColumns = ["metricId"], onDelete = ForeignKey.RESTRICT), ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["recordId"], onDelete = ForeignKey.CASCADE)], indices = [Index(value = ["metricId", "localDate"], unique = false), Index(value = ["recordId"], unique = false)])
data class MetricObservation(
    val id:String,
    val metricId:String,
    val recordId:String,
    val observedAt:Long,
    val localDate:String,
    val numericValue:String
)

@Entity(tableName = "milestone", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["recordId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Project::class, parentColumns = ["id"], childColumns = ["projectId"], onDelete = ForeignKey.RESTRICT), ForeignKey(entity = Metric::class, parentColumns = ["id"], childColumns = ["metricId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["recordId"], unique = false), Index(value = ["projectId"], unique = false), Index(value = ["metricId"], unique = false)])
data class Milestone(
    val id:String,
    val recordId:String,
    val projectId:String?,
    val metricId:String?,
    val title:String,
    val occurredDate:String,
    val completed:Boolean=true
)

@Entity(tableName = "goal", primaryKeys = ["id"], foreignKeys = [], indices = [])
data class Goal(
    val id:String,
    val name:String,
    val mode:String,
    val targetSec:Long,
    val sortOrder:Int=0,
    val archivedAt:Long?=null
)

@Entity(tableName = "goal_category", primaryKeys = ["goalId", "categoryId"], foreignKeys = [ForeignKey(entity = Goal::class, parentColumns = ["id"], childColumns = ["goalId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["categoryId"], unique = false)])
data class GoalCategory(
    val goalId:String,
    val categoryId:String
)

@Entity(tableName = "timer_session", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["categoryId"], unique = false)])
data class TimerSession(
    val id:String,
    val state:String,
    val categoryId:String,
    val projectIds:String,
    val title:String,
    val activeStartUtc:Long?,
    val activeStartElapsed:Long?,
    val accumulatedSec:Long,
    val zoneId:String,
    val bootCount:Int,
    val revision:Long=0,
    val savedRecordId:String?=null
)

@Entity(tableName = "timer_segment", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = TimerSession::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)], indices = [Index(value = ["sessionId"], unique = false)])
data class TimerSegment(
    val id:String,
    val sessionId:String,
    val startUtc:Long,
    val endUtc:Long
)

@Entity(tableName = "plan_template", primaryKeys = ["id"], foreignKeys = [], indices = [])
data class PlanTemplate(
    val id:String,
    val kind:String,
    val title:String,
    val version:Int,
    val content:String
)

@Entity(tableName = "cycle_plan", primaryKeys = ["id"], foreignKeys = [], indices = [])
data class CyclePlan(
    val id:String,
    val kind:String,
    val title:String,
    val startDate:String,
    val endExclusive:String,
    val templateId:String?=null,
    val copiedFromId:String?=null,
    val archivedAt:Long?=null,
    val revision:Long=0
)

@Entity(tableName = "task", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = CyclePlan::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Project::class, parentColumns = ["id"], childColumns = ["projectId"], onDelete = ForeignKey.RESTRICT), ForeignKey(entity = Metric::class, parentColumns = ["id"], childColumns = ["metricId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["planId", "sortOrder"], unique = false), Index(value = ["projectId"], unique = false), Index(value = ["metricId"], unique = false)])
data class PlanTask(
    val id:String,
    val planId:String,
    val title:String,
    val priority:String,
    val status:String,
    val dueDate:String?,
    val completedAt:Long?,
    val sortOrder:Int,
    val projectId:String?,
    val metricId:String?
)

@Entity(tableName = "chapter_series", primaryKeys = ["id"], foreignKeys = [], indices = [])
data class ChapterSeries(
    val id:String,
    val name:String,
    val startDate:String,
    val createdAt:Long=now(),
    val archivedAt:Long?=null
)

@Entity(tableName = "chapter", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = ChapterSeries::class, parentColumns = ["id"], childColumns = ["seriesId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = CyclePlan::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["seriesId", "ordinal"], unique = true), Index(value = ["planId"], unique = true)])
data class Chapter(
    val id:String,
    val seriesId:String,
    val ordinal:Int,
    val planId:String,
    val title:String,
    val targetSec:Long,
    val reflectionJournalId:String?=null,
    val reflection:String=""
)

@Entity(tableName = "plan_record", primaryKeys = ["planId", "recordId"], foreignKeys = [ForeignKey(entity = CyclePlan::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["recordId"], onDelete = ForeignKey.CASCADE)], indices = [Index(value = ["recordId"], unique = false)])
data class PlanRecord(
    val planId:String,
    val recordId:String
)
