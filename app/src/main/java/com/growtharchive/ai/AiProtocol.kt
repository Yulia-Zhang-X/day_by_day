package com.growtharchive.ai

import com.growtharchive.data.*
import com.growtharchive.domain.newId
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

enum class DraftKind(val wireName: String, val label: String) {
    GROWTH_RECORD("growth_record", "成长记录"),
    TRANSACTION("transaction", "记账"),
    HEALTH_RECORD("health_record", "健康记录");

    companion object {
        fun fromWire(value: String): DraftKind = when (value.trim().lowercase()) {
            "growth", "growth_record", "learning" -> GROWTH_RECORD
            "transaction", "finance", "expense", "income", "transfer" -> TRANSACTION
            "health", "health_record" -> HEALTH_RECORD
            else -> GROWTH_RECORD
        }
    }
}

data class AiPendingDraft(
    val draftId: String = newId(),
    val kind: DraftKind,
    val title: String,
    val occurredAtMillis: Long,
    val localDate: String,
    val dateNote: String = "",
    val durationMinutes: Int = 0,
    val growthCategoryId: String? = null,
    val growthCategoryName: String = "",
    val growthProjectId: String? = null,
    val growthProjectName: String = "",
    val body: String = "",
    val txType: Int = FinanceConsts.TX_EXPENSE,
    val amountCents: Long = 0L,
    val financeCategoryId: String? = null,
    val financeCategoryName: String = "",
    val accountId: String? = null,
    val accountName: String = "",
    val toAccountId: String? = null,
    val toAccountName: String = "",
    val note: String = "",
    val healthSection: String = "",
    val healthValues: Map<String, String> = emptyMap(),
    val suggestedProjectId: String? = null,
    val suggestedProjectName: String = "",
    val missingFields: List<String> = emptyList(),
    val canSwitchUnit: Boolean = false,
    val selected: Boolean = true,
    val committedRecordId: String? = null,
    val committedTxId: String? = null
)

data class AiQuerySpec(
    val topic: String = "",
    val startDate: String? = null,
    val endDate: String? = null,
    val projectName: String? = null,
    val categoryName: String? = null
)

data class AiTurnResult(
    val requestId: String,
    val intent: String,
    val replyText: String,
    val clarificationQuestion: String = "",
    val drafts: List<AiPendingDraft> = emptyList(),
    val querySpec: AiQuerySpec? = null
)

data class ResolvedTime(
    val millis: Long,
    val localDate: String,
    val note: String = ""
)

object AiTimeResolver {
    private val periodDefaultHours = mapOf(
        "凌晨" to 3,
        "早上" to 8,
        "上午" to 10,
        "中午" to 12,
        "下午" to 15,
        "傍晚" to 18,
        "晚上" to 19,
        "夜里" to 22,
        "夜晚" to 22
    )

    fun resolve(raw: String?, anchorMillis: Long = System.currentTimeMillis()): ResolvedTime {
        val zone = ZoneId.systemDefault()
        val nowDt = Instant.ofEpochMilli(anchorMillis).atZone(zone).toLocalDateTime()
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) {
            return ResolvedTime(anchorMillis, nowDt.toLocalDate().toString(), "")
        }

        // ISO datetime: yyyy-MM-ddTHH:mm[:ss] or yyyy-MM-dd HH:mm[:ss]
        Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})[T ](\d{1,2}):(\d{2})(?::(\d{2}))?""").find(text)?.let { m ->
            val parsed = runCatching {
                LocalDateTime.of(
                    m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(),
                    m.groupValues[4].toInt(), m.groupValues[5].toInt(), m.groupValues[6].ifEmpty { "0" }.toInt()
                )
            }.getOrNull()
            if (parsed != null && !parsed.isAfter(nowDt.plusDays(1))) {
                return ResolvedTime(parsed.atZone(zone).toInstant().toEpochMilli(), parsed.toLocalDate().toString(), "")
            }
        }

        // Date only: yyyy-MM-dd
        if (Regex("""^\d{4}-\d{1,2}-\d{1,2}$""").matches(text)) {
            val d = runCatching { LocalDate.parse(text) }.getOrNull()
            if (d != null && !d.isAfter(nowDt.toLocalDate().plusDays(1))) {
                val dt = d.atTime(12, 0)
                return ResolvedTime(dt.atZone(zone).toInstant().toEpochMilli(), d.toString(), "未指定具体时间，按 12:00 记录")
            }
        }

        // Chinese relative dates
        val dayOffset = when {
            text.contains("大前天") -> -3L
            text.contains("前天") -> -2L
            text.contains("昨天") || text.contains("昨日") -> -1L
            text.contains("明天") || text.contains("明日") -> 1L
            else -> 0L
        }
        val baseDate = nowDt.toLocalDate().plusDays(dayOffset)

        Regex("""(\d{1,2})\s*[:：]\s*(\d{2})|(\d{1,2})\s*点(半)?""").find(text)?.let { m ->
            val hour = (m.groupValues[1].ifEmpty { m.groupValues[3] }).toIntOrNull() ?: 12
            val minute = if (m.groupValues[2].isNotEmpty()) {
                m.groupValues[2].toIntOrNull() ?: 0
            } else if (m.groupValues[4].isNotEmpty()) 30 else 0
            if (hour in 0..23 && minute in 0..59) {
                val dt = baseDate.atTime(hour, minute)
                if (!dt.isAfter(nowDt.plusDays(1))) {
                    return ResolvedTime(dt.atZone(zone).toInstant().toEpochMilli(), baseDate.toString(), "")
                }
            }
        }

        for ((kw, h) in periodDefaultHours) {
            if (text.contains(kw)) {
                val dt = baseDate.atTime(h, 0)
                return ResolvedTime(dt.atZone(zone).toInstant().toEpochMilli(), baseDate.toString(), "按${kw}${h}:00记录")
            }
        }

        if (dayOffset != 0L) {
            val dt = baseDate.atTime(12, 0)
            return ResolvedTime(dt.atZone(zone).toInstant().toEpochMilli(), baseDate.toString(), "按 12:00 记录")
        }

        return ResolvedTime(anchorMillis, nowDt.toLocalDate().toString(), "")
    }
}

object AiResponseParser {
    fun parseTurnResult(
        rawJson: String,
        requestId: String,
        growthCategories: List<Category>,
        growthProjects: List<Project>,
        financeCategories: List<FinanceCategory>,
        financeAccounts: List<FinanceAccount>,
        ledgerId: String,
        anchorMillis: Long = System.currentTimeMillis()
    ): AiTurnResult {
        val cleaned = extractJsonObject(rawJson)
        val root = JSONObject(cleaned)
        val intent = root.optString("intent", "unknown").lowercase().ifBlank { "unknown" }
        val reply = root.optString("reply", root.optString("summary", ""))
        val clarification = root.optString("clarification_question", "")

        val defaultExpenseAcc = financeAccounts.firstOrNull { it.ledgerId == ledgerId && it.isDefaultExpense && !it.isArchived }
            ?: financeAccounts.firstOrNull { it.ledgerId == ledgerId && !it.isArchived }

        val draftsArr = root.optJSONArray("drafts") ?: JSONArray()
        val drafts = mutableListOf<AiPendingDraft>()
        for (i in 0 until draftsArr.length()) {
            val dObj = draftsArr.optJSONObject(i) ?: continue
            val kind = DraftKind.fromWire(dObj.optString("kind"))
            val fields = dObj.optJSONObject("fields") ?: dObj
            val resolvedTime = AiTimeResolver.resolve(
                dObj.optString("occurred_at", fields.optString("occurred_at", "")),
                anchorMillis
            )

            val suggestedLinks = dObj.optJSONArray("suggested_links")
            var suggestedProjId: String? = null
            var suggestedProjName = ""
            if (suggestedLinks != null && suggestedLinks.length() > 0) {
                val firstLink = suggestedLinks.getJSONObject(0)
                val linkId = firstLink.optString("id")
                val linkName = firstLink.optString("name")
                val matched = growthProjects.firstOrNull { it.id == linkId || (linkName.isNotBlank() && it.name == linkName) }
                if (matched != null) {
                    suggestedProjId = matched.id
                    suggestedProjName = matched.name
                }
            }

            val missing = mutableListOf<String>()
            val missingArr = dObj.optJSONArray("missing_fields")
            if (missingArr != null) {
                for (m in 0 until missingArr.length()) {
                    missingArr.optString(m).takeIf { it.isNotBlank() }?.let(missing::add)
                }
            }

            when (kind) {
                DraftKind.GROWTH_RECORD -> {
                    val title = fields.optString("title", "").trim()
                    val durationMin = fields.optInt("duration_minutes", 0).coerceAtLeast(0)
                    val catName = fields.optString("category_name", "").trim()
                    val matchedCat = matchGrowthCategory(catName, title, growthCategories)
                    val projName = fields.optString("project_name", suggestedProjName).trim()
                    val matchedProj = growthProjects.firstOrNull {
                        it.id == suggestedProjId || (projName.isNotBlank() && (it.name == projName || it.name.contains(projName) || projName.contains(it.name)))
                    }
                    if (title.isBlank()) missing.add("title")
                    drafts.add(
                        AiPendingDraft(
                            draftId = dObj.optString("draft_id").ifBlank { newId() },
                            kind = DraftKind.GROWTH_RECORD,
                            title = title.ifBlank { "成长记录" },
                            occurredAtMillis = resolvedTime.millis,
                            localDate = resolvedTime.localDate,
                            dateNote = resolvedTime.note,
                            durationMinutes = durationMin,
                            growthCategoryId = matchedCat?.id ?: growthCategories.firstOrNull()?.id,
                            growthCategoryName = matchedCat?.name ?: growthCategories.firstOrNull()?.name.orEmpty(),
                            growthProjectId = matchedProj?.id,
                            growthProjectName = matchedProj?.name ?: projName,
                            body = fields.optString("body", ""),
                            missingFields = missing.distinct()
                        )
                    )
                }
                DraftKind.TRANSACTION -> {
                    val dir = fields.optString("direction", fields.optString("type", "expense")).lowercase()
                    val txType = when (dir) {
                        "income", "收入" -> FinanceConsts.TX_INCOME
                        "transfer", "转账" -> FinanceConsts.TX_TRANSFER
                        else -> FinanceConsts.TX_EXPENSE
                    }
                    val amountCents = when {
                        fields.has("amount_minor") && !fields.isNull("amount_minor") -> fields.optLong("amount_minor", 0L)
                        fields.has("amount_cents") && !fields.isNull("amount_cents") -> fields.optLong("amount_cents", 0L)
                        else -> parseYuanToCents(fields.optString("amount_yuan", fields.optString("amount", ""))) ?: 0L
                    }
                    if (amountCents <= 0L) missing.add("amount")
                    val title = fields.optString("title", fields.optString("note", "")).trim()
                    val note = fields.optString("note", title).trim()
                    val rawCatName = fields.optString("category_name", "").trim()
                    val matchedCat = if (txType == FinanceConsts.TX_TRANSFER) null else {
                        financeCategories.firstOrNull { it.ledgerId == ledgerId && it.type == txType && it.name == rawCatName }
                            ?: financeCategories.firstOrNull { it.ledgerId == ledgerId && it.type == txType && it.name == "其他" }
                            ?: financeCategories.firstOrNull { it.ledgerId == ledgerId && it.type == txType }
                    }
                    val accName = fields.optString("account_name", "").trim()
                    val matchedAcc = financeAccounts.firstOrNull { it.ledgerId == ledgerId && !it.isArchived && it.name == accName }
                        ?: defaultExpenseAcc
                    val toAccName = fields.optString("to_account_name", "").trim()
                    val matchedToAcc = if (txType == FinanceConsts.TX_TRANSFER) {
                        financeAccounts.firstOrNull { it.ledgerId == ledgerId && !it.isArchived && it.name == toAccName && it.id != matchedAcc?.id }
                    } else null
                    if (matchedAcc == null) missing.add("account")
                    if (txType == FinanceConsts.TX_TRANSFER && matchedToAcc == null) missing.add("to_account")

                    val matchedProj = suggestedProjId?.let { id -> growthProjects.firstOrNull { it.id == id } }
                        ?: fields.optString("project_name", "").trim().takeIf { it.isNotEmpty() }?.let { pn ->
                            growthProjects.firstOrNull { it.name == pn || it.name.contains(pn) || pn.contains(it.name) }
                        }

                    drafts.add(
                        AiPendingDraft(
                            draftId = dObj.optString("draft_id").ifBlank { newId() },
                            kind = DraftKind.TRANSACTION,
                            title = title.ifBlank { matchedCat?.name ?: "消费" },
                            occurredAtMillis = resolvedTime.millis,
                            localDate = resolvedTime.localDate,
                            dateNote = resolvedTime.note,
                            txType = txType,
                            amountCents = amountCents.coerceAtLeast(0L),
                            financeCategoryId = matchedCat?.id,
                            financeCategoryName = matchedCat?.name.orEmpty(),
                            accountId = matchedAcc?.id,
                            accountName = matchedAcc?.name.orEmpty(),
                            toAccountId = matchedToAcc?.id,
                            toAccountName = matchedToAcc?.name.orEmpty(),
                            note = note,
                            suggestedProjectId = matchedProj?.id,
                            suggestedProjectName = matchedProj?.name.orEmpty(),
                            missingFields = missing.distinct()
                        )
                    )
                }
                DraftKind.HEALTH_RECORD -> {
                    val section = fields.optString("section", "HealthNote").trim()
                    val title = fields.optString("title", "健康记录").trim()
                    val valuesMap = mutableMapOf<String, String>()
                    fields.optJSONObject("values")?.let { vo ->
                        vo.keys().forEach { k -> valuesMap[k] = vo.optString(k) }
                    }
                    if (valuesMap.isEmpty()) {
                        val content = fields.optString("content", title).trim()
                        if (content.isNotEmpty()) valuesMap["内容"] = content
                    }
                    drafts.add(
                        AiPendingDraft(
                            draftId = dObj.optString("draft_id").ifBlank { newId() },
                            kind = DraftKind.HEALTH_RECORD,
                            title = title,
                            occurredAtMillis = resolvedTime.millis,
                            localDate = resolvedTime.localDate,
                            dateNote = resolvedTime.note,
                            healthSection = section,
                            healthValues = valuesMap,
                            missingFields = missing.distinct()
                        )
                    )
                }
            }
        }

        val queryObj = root.optJSONObject("query_spec")
        val querySpec = if (queryObj != null) {
            AiQuerySpec(
                topic = queryObj.optString("topic", ""),
                startDate = queryObj.optString("start_date").takeIf { it.isNotBlank() },
                endDate = queryObj.optString("end_date").takeIf { it.isNotBlank() },
                projectName = queryObj.optString("project_name").takeIf { it.isNotBlank() },
                categoryName = queryObj.optString("category_name").takeIf { it.isNotBlank() }
            )
        } else null

        return AiTurnResult(
            requestId = requestId,
            intent = intent,
            replyText = reply,
            clarificationQuestion = clarification,
            drafts = drafts,
            querySpec = querySpec
        )
    }

    internal fun matchGrowthCategory(raw: String, title: String, categories: List<Category>, fallback: Boolean = true): Category? {
        val active = categories.filter { it.archivedAt == null }
        if (raw.isNotBlank()) {
            active.firstOrNull { it.name == raw }?.let { return it }
            active.firstOrNull { it.name.contains(raw) || raw.contains(it.name) }?.let { return it }
        }
        val text = "$raw $title"
        val hint = when {
            listOf("练字", "行楷", "楷书", "书法").any { text.contains(it) } -> "练字"
            listOf("画", "水彩", "素描", "速写", "油画").any { text.contains(it) } -> "绘画"
            listOf("Java", "Kotlin", "编程", "代码", "学习", "英语", "算法", "阅读课程", "背单词", "单词", "复习", "刷题", "作业", "听课").any { text.contains(it, ignoreCase = true) } -> "学习"
            listOf("书", "阅读", "读完", "小说").any { text.contains(it) } -> "阅读"
            listOf("跑", "健身", "瑜伽", "游泳", "运动", "骑车", "散步", "跳绳", "打球", "爬山", "锻炼").any { text.contains(it) } -> "运动"
            else -> null
        }
        if (hint != null) active.firstOrNull { it.name == hint }?.let { return it }
        if (!fallback) return null
        return active.firstOrNull { it.name == "生活" } ?: active.firstOrNull()
    }

    private fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
        val fenceRemoved = if (trimmed.startsWith("```")) {
            trimmed.lines().drop(1).dropLastWhile { it.trim().startsWith("```") }.joinToString("\n").trim()
        } else trimmed
        val start = fenceRemoved.indexOf('{')
        val end = fenceRemoved.lastIndexOf('}')
        require(start >= 0 && end > start) { "AI 返回内容不是有效 JSON" }
        return fenceRemoved.substring(start, end + 1)
    }
}
