package com.growtharchive.feature.settings

import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.sqlite.db.SupportSQLiteDatabase
import com.growtharchive.app.Preferences
import com.growtharchive.app.PreferencesRepository
import com.growtharchive.data.*
import com.growtharchive.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

// Dependency order; all durable domain tables, not Room metadata or the transient restore marker.
val growthBackupTables = listOf(
    "category", "tag", "asset", "folder", "record", "effort", "record_asset", "record_tag",
    "folder_record", "editor_draft", "draft_asset", "ocr_result", "merge_log", "project", "metric",
    "record_project", "effort_project", "effort_interval", "metric_observation", "milestone", "goal",
    "goal_category", "timer_session", "timer_segment", "plan_template", "cycle_plan", "task",
    "chapter_series", "chapter", "plan_record", "journal", "journal_block", "journal_check",
    "journal_snapshot", "health_entry"
)

val financeBackupTables = listOf(
    "finance_ledger", "finance_account", "finance_category", "finance_tx", "finance_budget",
    "savings_goal", "recurring_tx", "finance_tag", "finance_tx_tag", "ai_agent",
    "chat_session", "chat_message", "ai_operation", "session_bill_ref"
)

val backupTables = growthBackupTables + financeBackupTables

data class RestorePreview internal constructor(
    val directory: File,
    val schemaVersion: Int,
    val tables: List<String>,
    val counts: Map<String, Int>,
    val firstDate: String?,
    val lastDate: String?,
    val prefs: Preferences,
    val mediaBytes: Long,
    val hashes: Map<String, BackupDigest>
)

class BackupRepository(
    private val context: Context,
    private val db: ArchiveDatabase,
    private val records: ArchiveRepository,
    private val preferences: PreferencesRepository
) {
    private val root = File(context.cacheDir, "archive-backups").apply { mkdirs() }
    private val rollback = File(context.filesDir, "pre-restore.zip")
    private fun staging() = File(root, newId()).apply { check(mkdirs()) }

    private fun prefJson(p: Preferences) = JSONObject()
        .put("theme", p.theme)
        .put("home", p.home)
        .put("chartOrder", JSONArray(p.chartOrder))
        .put("hiddenCharts", JSONArray(p.hiddenCharts.toList()))
        .put("fontPercent", p.fontPercent)
        .put("waterTarget", p.waterTarget ?: 0)
        .put("catCollapsed", p.catCollapsed)
        .put("currentLedgerId", p.currentLedgerId)
        .put("currentAgentId", p.currentAgentId)
        .put("aiModel", p.aiModel)
        .put("aiBaseUrl", p.aiBaseUrl)
        .put("petId", p.petId)

    private fun parsePref(o: JSONObject): Preferences {
        fun arr(k: String): List<String> {
            val a = o.getJSONArray(k)
            require(a.length() <= 100)
            return (0 until a.length()).map { a.getString(it) }
        }
        val t = o.getString("theme")
        val h = o.getString("home")
        val validThemes = listOf("cream", "blue", "rose", "lavender", "mono", "dark", "sage")
        val validHomes = listOf("home", "growth", "ai", "finance", "mine", "records", "plan", "journal", "stats", "health", "settings")
        require(t in validThemes && h in validHomes)
        val font = if (o.has("fontPercent")) o.getInt("fontPercent") else 100
        val water = if (o.has("waterTarget")) o.getInt("waterTarget") else 1800
        require(font in 90..130 && water in 0..100000)
        return Preferences(
            theme = t,
            home = h,
            chartOrder = arr("chartOrder").distinct(),
            hiddenCharts = arr("hiddenCharts").toSet(),
            fontPercent = font,
            waterTarget = water.takeIf { it > 0 },
            catCollapsed = if (o.has("catCollapsed")) o.getBoolean("catCollapsed") else false,
            currentLedgerId = o.optString("currentLedgerId", FinanceConsts.DEFAULT_LEDGER_ID).ifBlank { FinanceConsts.DEFAULT_LEDGER_ID },
            currentAgentId = o.optString("currentAgentId", FinanceConsts.DEFAULT_AGENT_ID).ifBlank { FinanceConsts.DEFAULT_AGENT_ID },
            aiModel = o.optString("aiModel", "deepseek-chat").ifBlank { "deepseek-chat" },
            aiBaseUrl = o.optString("aiBaseUrl", "https://api.deepseek.com").ifBlank { "https://api.deepseek.com" },
            petId = o.optString("petId", "cat").ifBlank { "cat" }
        )
    }

    suspend fun finishPending() {
        val row = db.dao().pendingRestore() ?: return
        preferences.replace(parsePref(JSONObject(row.payload)))
        db.dao().delete(row)
    }

    private fun columns(sql: SupportSQLiteDatabase, table: String): List<String> =
        sql.query("PRAGMA table_info(`$table`)").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(1)) }
        }

    private fun row(c: Cursor): JSONObject = JSONObject().apply {
        for (i in 0 until c.columnCount) {
            put(
                c.getColumnName(i),
                when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                    Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                    Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                    Cursor.FIELD_TYPE_STRING -> c.getString(i)
                    else -> error("不支持的数据库列类型")
                }
            )
        }
    }

    private fun rows(dir: File, table: String, visit: (JSONObject) -> Unit): Int {
        var n = 0
        val file = File(dir, "tables/$table.jsonl")
        if (table == "health_entry" && !file.exists()) return 0
        file.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                require(line.length <= 16 * 1024 * 1024) { "单条记录过大" }
                visit(JSONObject(line))
                n++
            }
        }
        return n
    }

    private fun copy(source: File, dest: File) {
        dest.parentFile!!.mkdirs()
        require(source.isFile) { "缺少原始媒体：${source.name}" }
        source.inputStream().use { i -> dest.outputStream().use { o -> i.copyTo(o); o.fd.sync() } }
    }

    private suspend fun capture(dir: File, prefs: Preferences) {
        File(dir, "tables").mkdirs()
        val counts = JSONObject()
        val sql = db.openHelper.writableDatabase
        backupTables.forEach { table ->
            var n = 0
            File(dir, "tables/$table.jsonl").bufferedWriter().use { out ->
                sql.query("SELECT * FROM `$table`").use { c ->
                    while (c.moveToNext()) {
                        out.write(row(c).toString())
                        out.newLine()
                        n++
                    }
                }
            }
            counts.put(table, n)
        }
        db.dao().assetRows().forEach { a ->
            require(BackupFiles.digest(records.media.file(a.relativePath)) == BackupDigest(a.byteSize, a.sha256)) { "原件校验失败" }
            listOf(a.relativePath, a.thumbPath).forEach { path ->
                require(BackupFiles.safePath("media/$path"))
                copy(records.media.file(path), File(dir, "media/$path"))
            }
        }
        File(dir, "preferences.json").writeText(prefJson(prefs).toString())
        val files = JSONObject()
        dir.walkTopDown().filter { it.isFile }.forEach { f ->
            val d = BackupFiles.digest(f)
            files.put(
                f.relativeTo(dir).invariantSeparatorsPath,
                JSONObject().put("bytes", d.bytes).put("sha256", d.sha256)
            )
        }
        File(dir, "manifest.json").writeText(
            JSONObject()
                .put("formatVersion", 1)
                .put("appVersion", context.packageManager.getPackageInfo(context.packageName, 0).versionName)
                .put("schemaVersion", 6)
                .put("createdAt", System.currentTimeMillis())
                .put("counts", counts)
                .put("files", files)
                .toString()
        )
    }

    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) {
        finishPending()
        val dir = staging()
        val zip = File.createTempFile("archive-", ".zip", root)
        try {
            val prefs = preferences.flow.first()
            records.tx { capture(dir, prefs) }
            zip.outputStream().use { BackupFiles.write(dir, it) }
            requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { o ->
                zip.inputStream().use { it.copyTo(o) }
            }
        } finally {
            dir.deleteRecursively()
            zip.delete()
        }
    }

    suspend fun prepare(uri: Uri): RestorePreview = withContext(Dispatchers.IO) {
        val dir = staging()
        val coroutine = currentCoroutineContext()
        try {
            val actual = requireNotNull(context.contentResolver.openInputStream(uri)).use {
                BackupFiles.extract(it, dir, checkpoint = { coroutine.ensureActive() })
            }
            val m = JSONObject(File(dir, "manifest.json").readText())
            val schema = m.getInt("schemaVersion")
            require(m.getInt("formatVersion") == 1 && schema in 4..6) { "不支持的备份版本：$schema" }
            val f = m.getJSONObject("files")
            val expected = f.keys().asSequence().associateWith { k ->
                val v = f.getJSONObject(k)
                BackupDigest(v.getLong("bytes"), v.getString("sha256"))
            }
            BackupFiles.verify(expected, actual)
            val tables = when (schema) {
                4 -> growthBackupTables.dropLast(1)
                5 -> growthBackupTables
                else -> backupTables
            }
            val counts = linkedMapOf<String, Int>()
            val media = mutableSetOf<String>()
            val cats = mutableListOf<CategoryNode>()
            var first: String? = null
            var last: String? = null
            records.tx {
                val sql = db.openHelper.writableDatabase
                tables.forEach { table ->
                    val cols = columns(sql, table).toSet()
                    counts[table] = rows(dir, table) { r ->
                        require(r.keys().asSequence().toSet() == cols) { "表结构不匹配：$table" }
                        if (table == "category") {
                            cats += CategoryNode(
                                r.getString("id"),
                                if (r.isNull("parentId")) null else r.getString("parentId"),
                                r.getString("name")
                            )
                        }
                        if (table in listOf("record", "effort", "journal")) {
                            val d = r.getString("localDate")
                            LocalDate.parse(d)
                            ZoneId.of(r.getString("zoneId"))
                            if (table == "record") {
                                first = first?.let { minOf(it, d) } ?: d
                                last = last?.let { maxOf(it, d) } ?: d
                            }
                        }
                        if (table == "health_entry") {
                            val section = r.getString("section")
                            HealthSection.valueOf(section).validate(
                                HealthEntry(r.getString("localDate"), section, r.getString("payload"))
                            )
                        }
                        if (table == "effort") require(r.getLong("durationSec") >= 0)
                        if (table == "finance_tx") require(r.getLong("amountCents") > 0L)
                        if (table == "asset") {
                            val path = "media/" + r.getString("relativePath")
                            val thumb = "media/" + r.getString("thumbPath")
                            val sha = r.getString("sha256")
                            require(
                                path.substringAfterLast('/').substringBefore('.') == sha &&
                                    thumb == "media/thumb/$sha.webp" &&
                                    actual[path] == BackupDigest(r.getLong("byteSize"), sha) &&
                                    thumb in actual
                            ) { "图片引用或校验不正确" }
                            media += path
                            media += thumb
                        }
                    }
                    require(counts[table] == m.getJSONObject("counts").getInt(table))
                }
                CategoryTree(cats)
                require(cats.isNotEmpty())
            }
            require(expected.keys == tables.map { "tables/$it.jsonl" }.toSet() + media + "preferences.json") {
                "备份包含缺失或多余文件"
            }
            validateTables(dir, tables)
            RestorePreview(
                directory = dir,
                schemaVersion = schema,
                tables = tables,
                counts = counts,
                firstDate = first,
                lastDate = last,
                prefs = parsePref(JSONObject(File(dir, "preferences.json").readText())),
                mediaBytes = media.sumOf { actual.getValue(it).bytes },
                hashes = expected
            )
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    private suspend fun validateTables(dir: File, tables: List<String>) {
        val f = File.createTempFile("validate-", ".db", root)
        try {
            val ddl = records.tx {
                db.openHelper.writableDatabase.query(
                    "SELECT sql FROM sqlite_master WHERE type IN ('table','index') AND sql IS NOT NULL ORDER BY CASE type WHEN 'table' THEN 0 ELSE 1 END"
                ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            }
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(f, null).use { tmp ->
                tmp.setForeignKeyConstraintsEnabled(true)
                ddl.filterNot {
                    it.contains("sqlite_sequence") || it.contains("room_master_table") || it.contains("android_metadata")
                }.forEach { tmp.execSQL(it) }
                tmp.beginTransaction()
                try {
                    tmp.execSQL("PRAGMA defer_foreign_keys=ON")
                    tables.forEach { table ->
                        rows(dir, table) { r ->
                            val cols = r.keys().asSequence().toList()
                            val names = cols.joinToString(",") { "`$it`" }
                            val args = cols.map { k ->
                                val v = r.get(k)
                                if (v == JSONObject.NULL) null else v
                            }.toTypedArray()
                            tmp.execSQL("INSERT INTO `$table` ($names) VALUES (${cols.joinToString(",") { "?" }})", args)
                        }
                    }
                    tmp.rawQuery("PRAGMA foreign_key_check", null).use {
                        require(!it.moveToFirst()) { "备份关联不完整" }
                    }
                    tmp.setTransactionSuccessful()
                } finally {
                    tmp.endTransaction()
                }
            }
        } finally {
            f.delete()
            File(f.path + "-journal").delete()
        }
    }

    fun cancel(p: RestorePreview) {
        p.directory.deleteRecursively()
    }

    suspend fun restore(p: RestorePreview): Boolean = withContext(Dispatchers.IO) {
        require(p.directory.canonicalFile.parentFile == root.canonicalFile)
        p.hashes.forEach { (name, digest) ->
            currentCoroutineContext().ensureActive()
            require(BackupFiles.digest(File(p.directory, name)) == digest) { "待恢复文件已变化" }
        }
        finishPending()
        val oldPreferences = preferences.flow.first()
        val previous = staging()
        val tempRollback = File.createTempFile("rollback-", ".zip", rollback.parentFile)
        try {
            records.tx {
                capture(previous, oldPreferences)
                tempRollback.outputStream().use { output -> BackupFiles.write(previous, output) }
                java.io.RandomAccessFile(tempRollback, "rw").use { it.fd.sync() }
                java.nio.file.Files.move(
                    tempRollback.toPath(), rollback.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
                p.hashes.filterKeys { it.startsWith("media/") }.forEach { (name, digest) ->
                    currentCoroutineContext().ensureActive()
                    val dest = records.media.file(name.removePrefix("media/"))
                    if (dest.exists()) {
                        require(BackupFiles.digest(dest) == digest) { "本地同名媒体与备份不一致" }
                    } else {
                        dest.parentFile!!.mkdirs()
                        val temp = File.createTempFile("restore-", ".tmp", dest.parentFile)
                        try {
                            copy(File(p.directory, name), temp)
                            check(temp.renameTo(dest)) { "无法写入恢复媒体" }
                        } finally {
                            temp.delete()
                        }
                    }
                }
                val sql = db.openHelper.writableDatabase
                sql.execSQL("PRAGMA defer_foreign_keys=ON")
                if (p.schemaVersion < 6) {
                    // Legacy v4/v5 GrowthArchive restore: preserve finance/AI data safely,
                    // clearing project links to projects that are about to be replaced.
                    sql.execSQL("UPDATE finance_tx SET growthProjectId = NULL WHERE growthProjectId IS NOT NULL")
                    sql.execSQL("DELETE FROM finance_budget WHERE growthProjectId IS NOT NULL")
                }
                p.tables.asReversed().forEach { sql.execSQL("DELETE FROM `$it`") }
                p.tables.forEach { table ->
                    currentCoroutineContext().ensureActive()
                    val cols = columns(sql, table)
                    val names = cols.joinToString(",") { "`$it`" }
                    val placeholders = cols.joinToString(",") { "?" }
                    rows(p.directory, table) { row ->
                        val args = cols.map { column ->
                            when (val value = row.get(column)) {
                                JSONObject.NULL -> null
                                is String, is Number, is Boolean -> value
                                else -> error("不支持的列值")
                            }
                        }.toTypedArray()
                        sql.execSQL("INSERT INTO `$table` ($names) VALUES ($placeholders)", args)
                    }
                }
                sql.query("PRAGMA foreign_key_check").use { require(!it.moveToFirst()) { "备份关联不完整" } }
                db.dao().insert(RestoreState(payload = prefJson(p.prefs).toString()))
                sql.execSQL("UPDATE timer_session SET state='PAUSED', activeStartUtc=NULL, activeStartElapsed=NULL, bootCount=-1 WHERE state='RUNNING'")
            }
        } finally {
            previous.deleteRecursively()
            tempRollback.delete()
        }
        try {
            finishPending()
            true
        } catch (_: IOException) {
            false
        } finally {
            p.directory.deleteRecursively()
        }
    }

    suspend fun exportRollback(uri: Uri) = withContext(Dispatchers.IO) {
        require(rollback.isFile) { "暂无恢复前备份" }
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { o ->
            rollback.inputStream().use { it.copyTo(o) }
        }
    }

    suspend fun readable(uri: Uri, format: String) = withContext(Dispatchers.IO) {
        val s = records.snapshot()
        val rs = s.records.filter { it.deletedAt == null }
        fun csv(v: String): String = "\"" + v.replace("\"", "\"\"") + "\""
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { o ->
            when (format) {
                "CSV" -> {
                    o.write("日期,分类,标题,内容,投入秒数\n")
                    rs.forEach { r ->
                        o.write(
                            listOf(r.localDate, s.tree.path(r.categoryId), r.title, r.body, s.duration(r.id).toString())
                                .joinToString(",") { csv(it) } + "\n"
                        )
                    }
                }
                "Markdown" -> rs.forEach { r ->
                    o.write("## ${r.title}\n\n${r.localDate} · ${s.tree.path(r.categoryId)} · ${hoursText(s.duration(r.id))}h\n\n${r.body}\n\n")
                }
                else -> {
                    o.write("[")
                    rs.forEachIndexed { i, r ->
                        if (i > 0) o.write(",\n")
                        o.write(
                            JSONObject()
                                .put("id", r.id)
                                .put("date", r.localDate)
                                .put("category", s.tree.path(r.categoryId))
                                .put("title", r.title)
                                .put("body", r.body)
                                .put("seconds", s.duration(r.id))
                                .toString()
                        )
                    }
                    o.write("]")
                }
            }
        }
    }
}
