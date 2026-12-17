package com.growtharchive.data

import androidx.room.Entity
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Entity(tableName = "health_entry", primaryKeys = ["localDate", "section"])
data class HealthEntry(val localDate: String, val section: String, val payload: String) {
    fun values(): Map<String, String> = JSONObject(payload).let { obj ->
        obj.keys().asSequence().associateWith { obj.getString(it) }
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS health_entry (localDate TEXT NOT NULL, section TEXT NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(localDate, section))")
    }
}

enum class HealthSection(val title: String, vararg val fields: String) {
    Sleep("睡眠", "入睡", "起床", "时长（分钟）", "质量"),
    Mood("心情", "等级"),
    Energy("精力", "等级"),
    Water("饮水", "饮水量（ml）"),
    Breakfast("早餐", "内容"),
    Lunch("午餐", "内容"),
    Dinner("晚餐", "内容"),
    Snack("加餐", "内容"),
    Metrics("身体指标", "体重（kg）", "静息心率（次/分）", "体温（℃）"),
    Feeling("身体感受", "内容"),
    Medication("用药 / 补剂", "内容"),
    Cycle("经期", "状态", "备注", "经期标记"),
    Note("健康随记", "内容");

    fun entry(date: String, input: Map<String, String>, zone: ZoneId = ZoneId.systemDefault()): HealthEntry {
        val day = LocalDate.parse(date)
        require(input.keys.all { it in fields }) { "健康字段无效" }
        val values = input.mapValues { it.value.trim() }.filterValues { it.isNotEmpty() }.toMutableMap()
        require(values.isNotEmpty() && values.values.all { it.length <= 10000 }) { "请填写记录内容（最多 10000 字）" }
        fun integer(key: String, range: IntRange) {
            values[key]?.let { require(it.toIntOrNull() in range) { "${key}超出范围" } }
        }
        fun decimal(key: String, range: ClosedFloatingPointRange<Double>) {
            values[key]?.let { require(it.toDoubleOrNull()?.let(range::contains) == true) { "${key}超出范围" } }
        }
        when (this) {
            Sleep -> {
                val (startKey, endKey, durationKey, qualityKey) = fields
                val (start, end) = try {
                    LocalDateTime.parse(values[startKey]) to LocalDateTime.parse(values[endKey])
                } catch (_: Exception) { throw IllegalArgumentException("请填写入睡与起床的实际日期时间") }
                require(end.toLocalDate() == day) { "请在起床日期记录睡眠" }
                require(zone.rules.getValidOffsets(start).isNotEmpty() && zone.rules.getValidOffsets(end).isNotEmpty()) { "该本地时间不存在" }
                val actual = Duration.between(start.atZone(zone), end.atZone(zone)).toMinutes()
                require(actual in 1..1440) { "起床须晚于入睡，且间隔最多 24 小时" }
                values.putIfAbsent(durationKey, actual.toString())
                integer(durationKey, 1..1440)
                integer(qualityKey, 1..5)
            }
            Cycle -> values["经期标记"]?.let { require(it in periodMarkers) { "经期标记无效" } }
            Mood, Energy -> integer(fields[0], 1..5)
            Water -> integer(fields[0], 0..100000)
            Metrics -> {
                decimal(fields[0], 0.1..1000.0)
                integer(fields[1], 1..500)
                decimal(fields[2], 1.0..70.0)
            }
            else -> Unit
        }
        if (this == Sleep) values["zone"] = zone.id
        return HealthEntry(date, name, JSONObject(values as Map<*, *>).toString())
    }

    fun validate(row: HealthEntry) {
        val values = row.values()
        val zone = values["zone"]?.let(ZoneId::of) ?: ZoneId.systemDefault()
        entry(row.localDate, values - "zone", zone)
    }
}

class HealthRepository(private val db: ArchiveDatabase, private val records: ArchiveRepository) {
    private val dao = db.dao()
    val entries = dao.observeHealth()

    suspend fun save(entry: HealthEntry) = records.tx {
        HealthSection.valueOf(entry.section).validate(entry)
        dao.saveHealth(entry)
    }

    suspend fun delete(date: String, section: HealthSection) = records.tx {
        dao.deleteHealth(date, section.name)
    }

    suspend fun addWater(date: String, amount: Int) = records.tx {
        val section = HealthSection.Water
        val key = section.fields[0]
        val current = dao.health(date, section.name)?.values()?.get(key)?.toInt() ?: 0
        dao.saveHealth(section.entry(date, mapOf(key to (current + amount).toString())))
    }
}

fun Snapshot.dailyExercise(): Map<String, Long> {
    val activeRecords = records.filter { it.deletedAt == null }.map { it.id }.toSet()
    val sport = tree.descendants(categories.filter { it.name == "运动" }.map { it.id }.toSet())
    return efforts.asSequence().filter { it.deletedAt == null && it.recordId in activeRecords && it.categoryId in sport }
        .distinctBy { it.id }.groupingBy { it.localDate }.fold(0L) { total, effort -> total + effort.durationSec }
}
