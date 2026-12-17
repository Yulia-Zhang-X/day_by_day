package com.growtharchive.data
import androidx.room.*
import com.growtharchive.domain.*
import java.time.LocalDate

@Entity(tableName="journal",primaryKeys=["id"])
data class Journal(val id:String,val kind:String,val title:String,val localDate:String,val zoneId:String,val state:String="DRAFT",val targetId:String?=null,val baseRevision:Long?=null,val revision:Long=0,val scope:String="日",val rangeStart:String?=null,val rangeEnd:String?=null,val chapterId:String?=null,val updatedAt:Long=now()) {
    fun range()=journalRange(kind,LocalDate.parse(localDate),scope,rangeStart?.let(LocalDate::parse),rangeEnd?.let(LocalDate::parse))
}
@Entity(tableName="journal_block",primaryKeys=["id"],foreignKeys=[ForeignKey(entity=Journal::class,parentColumns=["id"],childColumns=["journalId"],onDelete=ForeignKey.CASCADE),ForeignKey(entity=Asset::class,parentColumns=["id"],childColumns=["assetId"],onDelete=ForeignKey.RESTRICT)],indices=[Index(value=["journalId"]),Index(value=["assetId"])])
data class JournalBlock(val id:String,val journalId:String,val kind:String,val position:Int,val text:String="",val assetId:String?=null,val dataMode:String="LIVE",val snapshotStart:String?=null,val snapshotEnd:String?=null,val capturedAt:Long?=null)
@Entity(tableName="journal_check",primaryKeys=["id"],foreignKeys=[ForeignKey(entity=JournalBlock::class,parentColumns=["id"],childColumns=["blockId"],onDelete=ForeignKey.CASCADE)],indices=[Index(value=["blockId"])])
data class JournalCheck(val id:String,val blockId:String,val position:Int,val text:String="",val done:Boolean=false)
@Entity(tableName="journal_snapshot",primaryKeys=["blockId","categoryId"],foreignKeys=[ForeignKey(entity=JournalBlock::class,parentColumns=["id"],childColumns=["blockId"],onDelete=ForeignKey.CASCADE)])
data class JournalSnapshotLine(val blockId:String,val categoryId:String,val label:String,val seconds:Long)
data class JournalContent(val row:Journal,val blocks:List<JournalBlock>,val checks:List<JournalCheck> = emptyList(),val amounts:List<JournalSnapshotLine> = emptyList())
data class JournalLibrary(val journals:List<Journal> = emptyList(),val blocks:List<JournalBlock> = emptyList(),val checks:List<JournalCheck> = emptyList(),val amounts:List<JournalSnapshotLine> = emptyList()) {
    fun content(id:String):JournalContent? {val j=journals.find{it.id==id}?:return null;val b=blocks.filter{it.journalId==id}.sortedBy{it.position};val ids=b.map{it.id}.toSet();return JournalContent(j,b,checks.filter{it.blockId in ids}.sortedBy{it.position},amounts.filter{it.blockId in ids})}
}
