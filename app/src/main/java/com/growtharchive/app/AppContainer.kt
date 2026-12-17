package com.growtharchive.app

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.growtharchive.ai.*
import com.growtharchive.data.*
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settings by preferencesDataStore(name = "archive_preferences")

data class Preferences(
    val theme: String = "cream",
    val home: String = "home",
    val chartOrder: List<String> = emptyList(),
    val hiddenCharts: Set<String> = emptySet(),
    val fontPercent: Int = 100,
    val waterTarget: Int? = 1800,
    val catCollapsed: Boolean = false,
    val currentLedgerId: String = FinanceConsts.DEFAULT_LEDGER_ID,
    val currentAgentId: String = FinanceConsts.DEFAULT_AGENT_ID,
    val aiModel: String = "deepseek-flash",
    val aiBaseUrl: String = "https://api.deepseek.com",
    val petId: String = "cat"
)

class PreferencesRepository(private val context: Context) {
    private val theme = stringPreferencesKey("theme")
    private val home = stringPreferencesKey("home")
    private val order = stringPreferencesKey("chart_order")
    private val hidden = stringPreferencesKey("hidden_charts")
    private val font = intPreferencesKey("font_percent")
    private val water = intPreferencesKey("water_target")
    private val lock = booleanPreferencesKey("app_lock")
    private val catCollapsed = booleanPreferencesKey("cat_collapsed")
    private val currentLedgerId = stringPreferencesKey("current_ledger_id")
    private val currentAgentId = stringPreferencesKey("current_agent_id")
    private val aiModel = stringPreferencesKey("ai_model")
    private val aiBaseUrl = stringPreferencesKey("ai_base_url")
    private val petId = stringPreferencesKey("pet_id")

    suspend fun toggleCat() {
        context.settings.edit { it[catCollapsed] = !(it[catCollapsed] ?: false) }
    }

    val flow = context.settings.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map {
            Preferences(
                theme = it[theme] ?: "cream",
                home = it[home] ?: "home",
                chartOrder = it[order].orEmpty().split("|").filter { v -> v.isNotBlank() },
                hiddenCharts = it[hidden].orEmpty().split("|").filter { v -> v.isNotBlank() }.toSet(),
                fontPercent = it[font]?.coerceIn(90, 130) ?: 100,
                waterTarget = (it[water] ?: 1800).takeIf { v -> v > 0 },
                catCollapsed = it[catCollapsed] ?: false,
                currentLedgerId = it[currentLedgerId]?.ifBlank { null } ?: FinanceConsts.DEFAULT_LEDGER_ID,
                currentAgentId = it[currentAgentId]?.ifBlank { null } ?: FinanceConsts.DEFAULT_AGENT_ID,
                aiModel = com.growtharchive.ai.requestModel(
                    android.net.Uri.parse(it[aiBaseUrl]?.ifBlank { null } ?: "https://api.deepseek.com").host.orEmpty(),
                    it[aiModel].orEmpty()
                ),
                aiBaseUrl = it[aiBaseUrl]?.ifBlank { null } ?: "https://api.deepseek.com",
                petId = it[petId]?.ifBlank { null } ?: "cat"
            )
        }

    val appLockFlow = context.settings.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[lock] ?: false }

    suspend fun theme(id: String) { context.settings.edit { it[theme] = id } }
    suspend fun charts(ids: List<String>, hide: Set<String>) {
        context.settings.edit { it[order] = ids.joinToString("|"); it[hidden] = hide.joinToString("|") }
    }

    suspend fun replace(p: Preferences) {
        context.settings.edit {
            it[theme] = p.theme
            it[home] = p.home
            it[order] = p.chartOrder.joinToString("|")
            it[hidden] = p.hiddenCharts.joinToString("|")
            it[font] = p.fontPercent
            it[water] = p.waterTarget ?: 0
            it[catCollapsed] = p.catCollapsed
            it[currentLedgerId] = p.currentLedgerId
            it[currentAgentId] = p.currentAgentId
            it[aiModel] = p.aiModel
            it[aiBaseUrl] = p.aiBaseUrl
            it[petId] = p.petId
        }
    }

    suspend fun font(percent: Int) { context.settings.edit { it[font] = percent.coerceIn(90, 130) } }
    suspend fun waterTarget(ml: Int?) { context.settings.edit { it[water] = ml ?: 0 } }
    suspend fun home(id: String) { context.settings.edit { it[home] = id } }
    suspend fun setAppLock(enabled: Boolean) { context.settings.edit { it[lock] = enabled } }
    suspend fun currentLedger(id: String) { context.settings.edit { it[currentLedgerId] = id } }
    suspend fun currentAgent(id: String) { context.settings.edit { it[currentAgentId] = id } }
    suspend fun aiConfig(model: String, baseUrl: String) {
        context.settings.edit {
            it[aiModel] = model.ifBlank { "deepseek-chat" }
            it[aiBaseUrl] = baseUrl.trim().ifBlank { "https://api.deepseek.com" }
        }
    }
    suspend fun pet(id: String) { context.settings.edit { it[petId] = id } }
}

class AppContainer(context: Context) {
    val db = Room.databaseBuilder(context, ArchiveDatabase::class.java, "growth-archive.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
        .build()
    val media = MediaRepository(context)
    val records = ArchiveRepository(db, media)
    val health = HealthRepository(db, records)
    val growth = GrowthRepository(db)
    val journals = JournalRepository(db, records)
    val preferences = PreferencesRepository(context)
    val finance = FinanceRepository(db)
    val legacyMigration = LegacyMigrationRepository(db, finance)
    val backups = com.growtharchive.feature.settings.BackupRepository(context, db, records, preferences)
    val aiKeyStore: AiKeyStore = SecureAiKeyStore(context)
    var aiTransport: AiTransport = DeepSeekHttpTransport()
    val aiCommit = AiCommitCoordinator(db, finance)
    val aiQuery = AiQueryService(records, finance)
}

class GrowthApplication : Application() {
    val container by lazy { AppContainer(applicationContext) }
}
