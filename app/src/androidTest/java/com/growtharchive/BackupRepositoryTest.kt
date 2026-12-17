package com.growtharchive

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.growtharchive.app.Preferences
import com.growtharchive.app.PreferencesRepository
import com.growtharchive.data.ArchiveDatabase
import com.growtharchive.data.ArchiveRepository
import com.growtharchive.data.JournalRepository
import com.growtharchive.data.MediaRepository
import com.growtharchive.data.RestoreState
import com.growtharchive.data.HealthRepository
import com.growtharchive.data.HealthSection
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import com.growtharchive.domain.BackupFiles
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import com.growtharchive.domain.newId
import com.growtharchive.feature.settings.BackupRepository
import com.growtharchive.feature.settings.backupTables
import com.growtharchive.feature.settings.financeBackupTables
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {
    @Test
    fun roundTripRepeatedRestoreAndRollback() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "backup-test-${newId()}").apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getFilesDir() = root
            override fun getCacheDir() = root
        }
        val preferences = PreferencesRepository(base)
        val initial = preferences.flow.first()
        val sourceDb = Room.inMemoryDatabaseBuilder(base, ArchiveDatabase::class.java).build()
        val targetDb = Room.inMemoryDatabaseBuilder(base, ArchiveDatabase::class.java).build()
        try {
            val source = ArchiveRepository(sourceDb, MediaRepository(context, File(root, "source")))
            val target = ArchiveRepository(targetDb, MediaRepository(context, File(root, "target")))
            source.initialize()
            target.initialize()
            val origin = File(root, "photo.png")
            val bitmap = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
            try {
                origin.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
            val draft = source.openDraft().copy(title = "恢复样本", hours = "0.00028", tags = "备份")
            val record = source.save(source.importPhotos(draft, listOf(Uri.fromFile(origin))))
            val journal = JournalRepository(sourceDb, source)
            val entry = journal.open("周记")
            journal.persist(entry.copy(row = entry.row.copy(title = "周记草稿")))
            val old = target.save(target.openDraft().copy(title = "恢复前档案"))
            val day = "2026-02-03"
            val health = HealthRepository(sourceDb, source)
            val sleep = HealthSection.Sleep.entry(day, mapOf(
                "入睡" to "2026-02-02T23:10", "起床" to "2026-02-03T06:40", "质量" to "4"
            ), ZoneId.of("Asia/Shanghai"))
            assertEquals("450", sleep.values()["时长（分钟）"])
            health.save(sleep)
            val legacyCycle = HealthSection.Cycle.entry(day, mapOf("状态" to "自定义状态", "备注" to "旧版记录"))
            val cycleStart = HealthSection.Cycle.entry("2026-02-04", mapOf("经期标记" to "开始"))
            listOf(legacyCycle, cycleStart).forEach { health.save(it) }
            coroutineScope { listOf(150, 250, 500).map { async { health.addWater(day, it) } }.awaitAll() }
            val water = requireNotNull(sourceDb.dao().health(day, HealthSection.Water.name))
            assertEquals("900", water.values()["饮水量（ml）"])
            val canonical = Preferences("mono", "health", listOf("年度记录日历"), setOf("活跃时段分布"), 123, null, catCollapsed = true)
            preferences.replace(canonical)

            val exported = File(root, "export.zip")
            BackupRepository(context, sourceDb, source, preferences).export(Uri.fromFile(exported))
            val backups = BackupRepository(context, targetDb, target, preferences)
            val other = Preferences("dark", "settings")
            preferences.replace(other)
            val preview = backups.prepare(Uri.fromFile(exported))
            assertEquals(backupTables.toSet(), preview.counts.keys)
            assertEquals(1, preview.counts["record"])
            backups.cancel(preview)
            assertEquals(old, target.snapshot().records.single().id)
            assertEquals(other, preferences.flow.first())

            val truncated = File(root, "truncated.zip")
            val bytes = exported.readBytes()
            truncated.writeBytes(bytes.copyOf(bytes.size - 12))
            assertTrue(runCatching { backups.prepare(Uri.fromFile(truncated)) }.isFailure)
            assertEquals(old, target.snapshot().records.single().id)

            assertTrue(backups.restore(backups.prepare(Uri.fromFile(exported))))
            assertEquals(record, target.snapshot().records.single().id)
            assertEquals(1L, target.snapshot().total())
            assertEquals(canonical, preferences.flow.first())
            assertEquals(sleep, targetDb.dao().health(day, HealthSection.Sleep.name))
            listOf(legacyCycle, cycleStart).forEach {
                assertEquals(it, targetDb.dao().health(it.localDate, HealthSection.Cycle.name))
            }
            assertEquals(water, targetDb.dao().health(day, HealthSection.Water.name))
            val asset = target.snapshot().assets.single()
            assertArrayEquals(origin.readBytes(), target.media.file(asset.relativePath).readBytes())
            assertTrue(target.media.file(asset.thumbPath).isFile)
            val roundTrip = File(root, "round-trip.zip")
            backups.export(Uri.fromFile(roundTrip))
            assertEquals(contents(exported), contents(roundTrip))

            val rollback = File(root, "rollback.zip")
            backups.exportRollback(Uri.fromFile(rollback))
            assertTrue(backups.restore(backups.prepare(Uri.fromFile(exported))))
            assertEquals(1, target.snapshot().records.size)
            assertTrue(backups.restore(backups.prepare(Uri.fromFile(rollback))))
            assertEquals(old, target.snapshot().records.single().id)
            assertEquals(other, preferences.flow.first())

            val legacy = File(root, "legacy-v4.zip")
            legacyBackup(exported, legacy, root)
            assertTrue(backups.restore(backups.prepare(Uri.fromFile(legacy))))
            assertEquals(record, target.snapshot().records.single().id)
            assertTrue(targetDb.dao().observeHealth().first().isEmpty())
            assertEquals(100, preferences.flow.first().fontPercent)
            assertEquals(1800, preferences.flow.first().waterTarget)
            assertFalse(preferences.flow.first().catCollapsed)
            targetDb.dao().insert(RestoreState(payload = """{"theme":"blue","home":"stats","chartOrder":[],"hiddenCharts":[]}"""))
            backups.finishPending()
            assertEquals(Preferences("blue", "stats"), preferences.flow.first())
            assertNull(targetDb.dao().pendingRestore())
        } finally {
            sourceDb.close()
            targetDb.close()
            preferences.replace(initial)
            root.deleteRecursively()
        }
        Unit
    }

    private fun legacyBackup(exported: File, legacy: File, root: File) {
        ZipFile(exported).use { source ->
            val manifest = JSONObject(source.getInputStream(source.getEntry("manifest.json")).bufferedReader().use { it.readText() })
            val prefs = JSONObject(source.getInputStream(source.getEntry("preferences.json")).bufferedReader().use { it.readText() })
            prefs.remove("fontPercent")
            prefs.remove("waterTarget")
            prefs.remove("catCollapsed")
            prefs.put("home", "journal")
            val prefFile = File(root, "legacy-preferences.json")
            prefFile.writeText(prefs.toString())
            val digest = BackupFiles.digest(prefFile)
            manifest.put("schemaVersion", 4)
            val stripTables = listOf("health_entry") + financeBackupTables
            val stripFiles = stripTables.map { "tables/$it.jsonl" }.toSet()
            stripTables.forEach { manifest.getJSONObject("counts").remove(it) }
            manifest.getJSONObject("files").apply {
                stripFiles.forEach { remove(it) }
                put("preferences.json", JSONObject().put("bytes", digest.bytes).put("sha256", digest.sha256))
            }
            ZipOutputStream(legacy.outputStream()).use { output ->
                source.entries().asSequence().filter { it.name !in setOf("manifest.json", "preferences.json") + stripFiles }.forEach { entry ->
                    output.putNextEntry(ZipEntry(entry.name))
                    source.getInputStream(entry).use { it.copyTo(output) }
                    output.closeEntry()
                }
                mapOf("manifest.json" to manifest.toString(), "preferences.json" to prefs.toString()).forEach { (name, content) ->
                    output.putNextEntry(ZipEntry(name))
                    output.write(content.toByteArray())
                    output.closeEntry()
                }
            }
        }
    }

    private fun contents(file: File) = ZipFile(file).use { zip ->
        zip.entries().asSequence().filter { it.name != "manifest.json" }.associate {
            it.name to zip.getInputStream(it).use { stream -> stream.readBytes().toList() }
        }
    }
}
