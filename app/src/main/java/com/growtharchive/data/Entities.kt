package com.growtharchive.data

import androidx.room.*
fun now() = System.currentTimeMillis()

@Entity(tableName = "category", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["parentId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["parentId"]), Index(value = ["parentId", "name"], unique = true)])
data class Category(
    val id:String,
    val parentId:String?=null,
    val name:String,
    val color:Long,
    val sortOrder:Int=0,
    val archivedAt:Long?=null,
    val createdAt:Long=now(),
    val updatedAt:Long=now()
)

@Entity(tableName = "tag", primaryKeys = ["id"], foreignKeys = [], indices = [Index(value = ["name"], unique = true)])
data class Tag(
    val id:String,
    val name:String,
    val createdAt:Long=now(),
    val updatedAt:Long=now()
)

@Entity(tableName = "record", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["localDate", "deletedAt"]), Index(value = ["categoryId", "localDate"]), Index(value = ["sourceJournalId"], unique = true), Index(value = ["mergedIntoId"])])
data class Record(
    val id:String,
    val kind:String,
    val title:String,
    val body:String,
    val localDate:String,
    val zoneId:String,
    val categoryId:String,
    val galleryIncluded:Boolean=true,
    val reviewIncluded:Boolean=true,
    val deletedAt:Long?=null,
    val sourceJournalId:String?=null,
    val mergedIntoId:String?=null,
    val revision:Long=0,
    val createdAt:Long=now(),
    val updatedAt:Long=now()
)

@Entity(tableName = "effort", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["recordId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["recordId"]), Index(value = ["categoryId", "localDate"]), Index(value = ["localDate"]), Index(value = ["sourceSessionId"], unique = true)])
data class Effort(
    val id:String,
    val recordId:String,
    val categoryId:String,
    val localDate:String,
    val zoneId:String,
    val durationSec:Long,
    val startUtc:Long?=null,
    val endUtc:Long?=null,
    val sourceSessionId:String?=null,
    val deletedAt:Long?=null,
    val createdAt:Long=now(),
    val updatedAt:Long=now()
)

@Entity(tableName = "asset", primaryKeys = ["id"], foreignKeys = [], indices = [Index(value = ["sha256"], unique = true)])
data class Asset(
    val id:String,
    val sha256:String,
    val mime:String,
    val byteSize:Long,
    val relativePath:String,
    val thumbPath:String,
    val width:Int,
    val height:Int,
    val createdAt:Long=now()
)

@Entity(tableName = "record_asset", primaryKeys = ["recordId", "assetId"], foreignKeys = [ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["recordId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Asset::class, parentColumns = ["id"], childColumns = ["assetId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["assetId"])])
data class RecordAsset(
    val recordId:String,
    val assetId:String,
    val position:Int
)

@Entity(tableName = "record_tag", primaryKeys = ["recordId", "tagId"], foreignKeys = [ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["recordId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE)], indices = [Index(value = ["tagId"])])
data class RecordTag(
    val recordId:String,
    val tagId:String
)

@Entity(tableName = "folder", primaryKeys = ["id"], foreignKeys = [], indices = [Index(value = ["name"], unique = true)])
data class Folder(
    val id:String,
    val name:String,
    val sortOrder:Int=0,
    val createdAt:Long=now(),
    val updatedAt:Long=now()
)

@Entity(tableName = "folder_record", primaryKeys = ["folderId", "recordId"], foreignKeys = [ForeignKey(entity = Folder::class, parentColumns = ["id"], childColumns = ["folderId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["recordId"], onDelete = ForeignKey.CASCADE)], indices = [Index(value = ["recordId"])])
data class FolderRecord(
    val folderId:String,
    val recordId:String
)

@Entity(tableName = "editor_draft", primaryKeys = ["id"], foreignKeys = [], indices = [Index(value = ["targetId"]), Index(value = ["entityType"])])
data class EditorDraft(
    val id:String,
    val entityType:String="record",
    val targetId:String?=null,
    val payloadVersion:Int=1,
    val payload:String,
    val updatedAt:Long=now(),
    val baseRevision:Long?=null
)

@Entity(tableName = "draft_asset", primaryKeys = ["draftId", "assetId"], foreignKeys = [ForeignKey(entity = EditorDraft::class, parentColumns = ["id"], childColumns = ["draftId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = Asset::class, parentColumns = ["id"], childColumns = ["assetId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["assetId"])])
data class DraftAsset(
    val draftId:String,
    val assetId:String,
    val position:Int
)

@Entity(tableName = "ocr_result", primaryKeys = ["id"], foreignKeys = [ForeignKey(entity = Asset::class, parentColumns = ["id"], childColumns = ["assetId"], onDelete = ForeignKey.CASCADE)], indices = [Index(value = ["assetId"])])
data class OcrResult(
    val id:String,
    val assetId:String,
    val engine:String,
    val rawText:String,
    val editedText:String?=null,
    val state:String,
    val createdAt:Long=now()
)

@Entity(tableName = "merge_log", primaryKeys = ["sourceId"], foreignKeys = [ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["sourceId"], onDelete = ForeignKey.RESTRICT), ForeignKey(entity = Record::class, parentColumns = ["id"], childColumns = ["targetId"], onDelete = ForeignKey.RESTRICT)], indices = [Index(value = ["targetId"])])
data class MergeLog(
    val sourceId:String,
    val targetId:String,
    val createdAt:Long=now()
)

