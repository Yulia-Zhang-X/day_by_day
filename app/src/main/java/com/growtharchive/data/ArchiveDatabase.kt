package com.growtharchive.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ArchiveDao {
    @Query("SELECT * FROM health_entry ORDER BY localDate DESC, section") fun observeHealth(): kotlinx.coroutines.flow.Flow<List<HealthEntry>>
    @Query("SELECT * FROM health_entry WHERE localDate=:date AND section=:section") suspend fun health(date:String,section:String): HealthEntry?
    @Upsert suspend fun saveHealth(row:HealthEntry)
    @Query("DELETE FROM health_entry WHERE localDate=:date AND section=:section") suspend fun deleteHealth(date:String,section:String)

    @Query("SELECT * FROM restore_state WHERE id = 'pending'") suspend fun pendingRestore():RestoreState?
    @Insert(onConflict=OnConflictStrategy.ABORT) suspend fun insert(row:RestoreState)
    @Delete suspend fun delete(row:RestoreState):Int
    @Query("SELECT * FROM category") suspend fun categoryRows(): List<Category>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: Category)
    @Update suspend fun update(row: Category): Int
    @Delete suspend fun delete(row: Category): Int
    @Query("SELECT * FROM category WHERE id = :id LIMIT 1") suspend fun category(id: String): Category?
    @Query("SELECT * FROM tag") suspend fun tagRows(): List<Tag>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: Tag)
    @Update suspend fun update(row: Tag): Int
    @Delete suspend fun delete(row: Tag): Int
    @Query("SELECT * FROM tag WHERE id = :id LIMIT 1") suspend fun tag(id: String): Tag?
    @Query("SELECT * FROM record") suspend fun recordRows(): List<Record>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: Record)
    @Update suspend fun update(row: Record): Int
    @Delete suspend fun delete(row: Record): Int
    @Query("SELECT * FROM record WHERE id = :id LIMIT 1") suspend fun record(id: String): Record?
    @Query("SELECT * FROM effort") suspend fun effortRows(): List<Effort>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: Effort)
    @Update suspend fun update(row: Effort): Int
    @Delete suspend fun delete(row: Effort): Int
    @Query("SELECT * FROM effort WHERE id = :id LIMIT 1") suspend fun effort(id: String): Effort?
    @Query("SELECT * FROM asset") suspend fun assetRows(): List<Asset>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: Asset)
    @Update suspend fun update(row: Asset): Int
    @Delete suspend fun delete(row: Asset): Int
    @Query("SELECT * FROM asset WHERE id = :id LIMIT 1") suspend fun asset(id: String): Asset?
    @Query("SELECT * FROM record_asset") suspend fun recordAssetRows(): List<RecordAsset>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: RecordAsset)
    @Update suspend fun update(row: RecordAsset): Int
    @Delete suspend fun delete(row: RecordAsset): Int
    @Query("SELECT * FROM record_tag") suspend fun recordTagRows(): List<RecordTag>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: RecordTag)
    @Update suspend fun update(row: RecordTag): Int
    @Delete suspend fun delete(row: RecordTag): Int
    @Query("SELECT * FROM folder") suspend fun folderRows(): List<Folder>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: Folder)
    @Update suspend fun update(row: Folder): Int
    @Delete suspend fun delete(row: Folder): Int
    @Query("SELECT * FROM folder WHERE id = :id LIMIT 1") suspend fun folder(id: String): Folder?
    @Query("SELECT * FROM folder_record") suspend fun folderRecordRows(): List<FolderRecord>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: FolderRecord)
    @Update suspend fun update(row: FolderRecord): Int
    @Delete suspend fun delete(row: FolderRecord): Int
    @Query("SELECT * FROM editor_draft") suspend fun editorDraftRows(): List<EditorDraft>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: EditorDraft)
    @Update suspend fun update(row: EditorDraft): Int
    @Delete suspend fun delete(row: EditorDraft): Int
    @Query("SELECT * FROM editor_draft WHERE id = :id LIMIT 1") suspend fun editorDraft(id: String): EditorDraft?
    @Query("SELECT * FROM draft_asset") suspend fun draftAssetRows(): List<DraftAsset>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: DraftAsset)
    @Update suspend fun update(row: DraftAsset): Int
    @Delete suspend fun delete(row: DraftAsset): Int
    @Query("SELECT * FROM ocr_result") suspend fun ocrResultRows(): List<OcrResult>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: OcrResult)
    @Update suspend fun update(row: OcrResult): Int
    @Delete suspend fun delete(row: OcrResult): Int
    @Query("SELECT * FROM ocr_result WHERE id = :id LIMIT 1") suspend fun ocrResult(id: String): OcrResult?
    @Query("SELECT * FROM merge_log") suspend fun mergeLogRows(): List<MergeLog>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: MergeLog)
    @Update suspend fun update(row: MergeLog): Int
    @Delete suspend fun delete(row: MergeLog): Int
    @Query("SELECT * FROM merge_log WHERE sourceId = :id LIMIT 1") suspend fun mergeLog(id: String): MergeLog?
    @Query("DELETE FROM record_asset WHERE recordId = :id") suspend fun clearRecordAssets(id: String)
    @Query("DELETE FROM record_tag WHERE recordId = :id") suspend fun clearRecordTags(id: String)
    @Query("DELETE FROM draft_asset WHERE draftId = :id") suspend fun clearDraftAssets(id: String)
    @Query("SELECT * FROM asset WHERE sha256 = :sha LIMIT 1") suspend fun byHash(sha: String): Asset?
    @Query("SELECT * FROM project") suspend fun projectRows(): List<Project>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:Project)
    @Update suspend fun update(row:Project):Int
    @Delete suspend fun delete(row:Project):Int
    @Query("SELECT * FROM metric") suspend fun metricRows(): List<Metric>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:Metric)
    @Update suspend fun update(row:Metric):Int
    @Delete suspend fun delete(row:Metric):Int
    @Query("SELECT * FROM record_project") suspend fun recordProjectRows(): List<RecordProject>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:RecordProject)
    @Update suspend fun update(row:RecordProject):Int
    @Delete suspend fun delete(row:RecordProject):Int
    @Query("SELECT * FROM effort_project") suspend fun effortProjectRows(): List<EffortProject>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:EffortProject)
    @Update suspend fun update(row:EffortProject):Int
    @Delete suspend fun delete(row:EffortProject):Int
    @Query("SELECT * FROM effort_interval") suspend fun effortIntervalRows(): List<EffortInterval>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:EffortInterval)
    @Update suspend fun update(row:EffortInterval):Int
    @Delete suspend fun delete(row:EffortInterval):Int
    @Query("SELECT * FROM metric_observation") suspend fun metricObservationRows(): List<MetricObservation>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:MetricObservation)
    @Update suspend fun update(row:MetricObservation):Int
    @Delete suspend fun delete(row:MetricObservation):Int
    @Query("SELECT * FROM milestone") suspend fun milestoneRows(): List<Milestone>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:Milestone)
    @Update suspend fun update(row:Milestone):Int
    @Delete suspend fun delete(row:Milestone):Int
    @Query("SELECT * FROM goal") suspend fun goalRows(): List<Goal>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:Goal)
    @Update suspend fun update(row:Goal):Int
    @Delete suspend fun delete(row:Goal):Int
    @Query("SELECT * FROM goal_category") suspend fun goalCategoryRows(): List<GoalCategory>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:GoalCategory)
    @Update suspend fun update(row:GoalCategory):Int
    @Delete suspend fun delete(row:GoalCategory):Int
    @Query("SELECT * FROM timer_session") suspend fun timerSessionRows(): List<TimerSession>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:TimerSession)
    @Update suspend fun update(row:TimerSession):Int
    @Delete suspend fun delete(row:TimerSession):Int
    @Query("SELECT * FROM timer_segment") suspend fun timerSegmentRows(): List<TimerSegment>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:TimerSegment)
    @Update suspend fun update(row:TimerSegment):Int
    @Delete suspend fun delete(row:TimerSegment):Int
    @Query("SELECT * FROM plan_template") suspend fun planTemplateRows(): List<PlanTemplate>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:PlanTemplate)
    @Update suspend fun update(row:PlanTemplate):Int
    @Delete suspend fun delete(row:PlanTemplate):Int
    @Query("SELECT * FROM cycle_plan") suspend fun cyclePlanRows(): List<CyclePlan>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:CyclePlan)
    @Update suspend fun update(row:CyclePlan):Int
    @Delete suspend fun delete(row:CyclePlan):Int
    @Query("SELECT * FROM task") suspend fun planTaskRows(): List<PlanTask>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:PlanTask)
    @Update suspend fun update(row:PlanTask):Int
    @Delete suspend fun delete(row:PlanTask):Int
    @Query("SELECT * FROM chapter_series") suspend fun chapterSeriesRows(): List<ChapterSeries>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:ChapterSeries)
    @Update suspend fun update(row:ChapterSeries):Int
    @Delete suspend fun delete(row:ChapterSeries):Int
    @Query("SELECT * FROM chapter") suspend fun chapterRows(): List<Chapter>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:Chapter)
    @Update suspend fun update(row:Chapter):Int
    @Delete suspend fun delete(row:Chapter):Int
    @Query("SELECT * FROM plan_record") suspend fun planRecordRows(): List<PlanRecord>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:PlanRecord)
    @Update suspend fun update(row:PlanRecord):Int
    @Delete suspend fun delete(row:PlanRecord):Int
    @Query("SELECT * FROM journal") suspend fun journalRows(): List<Journal>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:Journal)
    @Update suspend fun update(row:Journal):Int
    @Delete suspend fun delete(row:Journal):Int
    @Query("SELECT * FROM journal_block") suspend fun journalBlockRows(): List<JournalBlock>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:JournalBlock)
    @Update suspend fun update(row:JournalBlock):Int
    @Delete suspend fun delete(row:JournalBlock):Int
    @Query("SELECT * FROM journal_check") suspend fun journalCheckRows(): List<JournalCheck>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:JournalCheck)
    @Update suspend fun update(row:JournalCheck):Int
    @Delete suspend fun delete(row:JournalCheck):Int
    @Query("SELECT * FROM journal_snapshot") suspend fun journalSnapshotLineRows(): List<JournalSnapshotLine>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row:JournalSnapshotLine)
    @Update suspend fun update(row:JournalSnapshotLine):Int
    @Delete suspend fun delete(row:JournalSnapshotLine):Int
    @Query("SELECT * FROM record WHERE deletedAt IS NULL ORDER BY localDate DESC, createdAt DESC") fun observeActive(): Flow<List<Record>>
}
@Database(
    entities = [
        Category::class, Tag::class, Record::class, Effort::class, Asset::class,
        RecordAsset::class, RecordTag::class, Folder::class, FolderRecord::class,
        EditorDraft::class, DraftAsset::class, OcrResult::class, MergeLog::class,
        Project::class, Metric::class, RecordProject::class, EffortProject::class,
        EffortInterval::class, MetricObservation::class, Milestone::class,
        Goal::class, GoalCategory::class, TimerSession::class, TimerSegment::class,
        PlanTemplate::class, CyclePlan::class, PlanTask::class,
        ChapterSeries::class, Chapter::class, PlanRecord::class,
        Journal::class, JournalBlock::class, JournalCheck::class, JournalSnapshotLine::class,
        RestoreState::class, HealthEntry::class,
        FinanceLedger::class, FinanceAccount::class, FinanceCategory::class, FinanceTx::class,
        FinanceBudget::class, SavingsGoal::class, RecurringTx::class,
        FinanceTag::class, FinanceTxTag::class,
        AiAgent::class, ChatSession::class, ChatMessage::class, AiOperation::class,
        SessionBillRef::class
    ],
    version = 6,
    exportSchema = true
)
abstract class ArchiveDatabase : RoomDatabase() {
    abstract fun dao(): ArchiveDao
    abstract fun financeDao(): FinanceDao
}
