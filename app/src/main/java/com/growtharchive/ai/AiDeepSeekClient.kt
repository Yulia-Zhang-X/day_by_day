package com.growtharchive.ai

import com.growtharchive.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class AiServiceException(val category: String, message: String) : Exception(message)

interface AiTransport {
    suspend fun complete(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<Pair<String, String>>,
        jsonMode: Boolean,
        timeoutMs: Long = 45_000L,
        onProgress: ((String) -> Unit)? = null
    ): String
}

internal fun requestModel(host: String, model: String): String {
    val name = model.trim().ifEmpty { "deepseek-chat" }
    return if (host.equals("api.deepseek.com", true) && name in setOf("deepseek-chat", "deepseek-reasoner"))
        "deepseek-flash" else name
}

private val streamingHosts = setOf(
    "api.deepseek.com", "api.openai.com", "dashscope.aliyuncs.com", "open.bigmodel.cn", "api.siliconflow.cn"
)

internal fun readCompletion(reader: java.io.BufferedReader, onProgress: ((String) -> Unit)?): String {
    val content = StringBuilder()
    var finished = false
    var lastUpdate = 0L
    for (line in reader.lineSequence()) {
        if (!line.startsWith("data:")) continue
        val data = line.substringAfter(':').trim()
        if (data == "[DONE]") {
            finished = true
            break
        }
        if (data.isEmpty()) continue
        val event = JSONObject(data)
        if (event.has("error")) throw AiServiceException("server", "回复中断了，请重试")
        val choice = event.optJSONArray("choices")?.optJSONObject(0) ?: continue
        val delta = choice.optJSONObject("delta")
        if (delta != null && !delta.isNull("content")) {
            content.append(delta.getString("content"))
            val now = System.nanoTime()
            if (lastUpdate == 0L || now - lastUpdate >= 60_000_000L) {
                onProgress?.invoke(content.toString())
                lastUpdate = now
            }
        }
        val reason = choice.optString("finish_reason")
        if (reason == "stop") finished = true
        else if (reason.isNotBlank() && reason != "null") throw AiServiceException("server", "回复不完整，请重试")
    }
    if (!finished || content.isBlank()) throw AiServiceException("server", "回复中断了，请重试")
    return content.toString()
}

// Only display the chat string. Never expose partial drafts or reasoning fields.
private val chatPrefix = Regex("""^\s*\{\s*"intent"\s*:\s*"chat"\s*,\s*"reply"\s*:\s*""" + "\"")

internal fun chatPreview(raw: String): String? {
    val start = chatPrefix.find(raw)?.range?.last ?: return null
    val quoted = raw.substring(start)
    return runCatching { org.json.JSONTokener(quoted + "\"").nextValue() as? String }.getOrNull()
}

class DeepSeekHttpTransport : AiTransport {
    override suspend fun complete(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<Pair<String, String>>,
        jsonMode: Boolean,
        timeoutMs: Long,
        onProgress: ((String) -> Unit)?
    ): String = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) throw AiServiceException("no_key", "尚未配置 AI API Key，请前往「我的 → AI 服务配置」设置")
        val cleanBase = baseUrl.trim().trimEnd('/').ifEmpty { "https://api.deepseek.com" }
        val endpoint = if (cleanBase.endsWith("/chat/completions")) cleanBase else "$cleanBase/chat/completions"
        val apiModel = requestModel(URL(endpoint).host, model)

        val allowJsonObject = jsonMode &&
            !apiModel.contains("reasoner", ignoreCase = true) &&
            !apiModel.startsWith("o1") &&
            !apiModel.startsWith("o3") &&
            !apiModel.startsWith("o4")

        val progress = onProgress?.takeIf { URL(endpoint).host.lowercase() in streamingHosts }
        try {
            executeChatCompletion(endpoint, key, apiModel, messages, allowJsonObject, timeoutMs, progress)
        } catch (e: AiServiceException) {
            if (allowJsonObject && e.category == "invalid_request") {
                executeChatCompletion(endpoint, key, apiModel, messages, false, timeoutMs, progress)
            } else {
                throw e
            }
        }
    }

    private fun executeChatCompletion(
        endpoint: String,
        key: String,
        apiModel: String,
        messages: List<Pair<String, String>>,
        useJsonFormat: Boolean,
        timeoutMs: Long,
        onProgress: ((String) -> Unit)?
    ): String {
        val bodyJson = JSONObject().apply {
            put("model", apiModel)
            put("stream", onProgress != null)
            when (URL(endpoint).host.lowercase()) {
                "api.deepseek.com" -> put("thinking", JSONObject().put("type", "disabled"))
                "dashscope.aliyuncs.com" -> if (apiModel == "qwen-plus") put("enable_thinking", false)
                "open.bigmodel.cn" -> if (apiModel.startsWith("glm-5", ignoreCase = true)) put("reasoning_effort", "low")
            }
            if (useJsonFormat) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
            val arr = JSONArray()
            messages.forEach { (role, content) ->
                arr.put(JSONObject().put("role", role).put("content", content))
            }
            put("messages", arr)
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs.toInt()
            readTimeout = timeoutMs.toInt()
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer $key")
        }
        try {
            conn.outputStream.use { it.write(bodyJson.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (code in 200..299 && conn.contentType.orEmpty().startsWith("text/event-stream", true)) {
                return stream.bufferedReader(Charsets.UTF_8).use { readCompletion(it, onProgress) }
            }
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw mapHttpError(code, text)
            }
            val obj = JSONObject(text)
            val choices = obj.optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                throw AiServiceException("server", "AI 未返回有效回复内容")
            }
            return choices.getJSONObject(0).getJSONObject("message").getString("content")
        } catch (e: AiServiceException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw AiServiceException("timeout", "AI 请求超时，原始输入已保留，请重试或手动记录")
        } catch (e: IOException) {
            throw AiServiceException("network", "网络连接不可用或请求被中断，可离线使用手工记账与成长记录")
        } catch (e: Exception) {
            throw AiServiceException("server", e.message ?: "AI 解析异常")
        } finally {
            conn.disconnect()
        }
    }

    private fun mapHttpError(code: Int, rawBody: String): AiServiceException {
        val msg = runCatching {
            JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        return when (code) {
            401 -> AiServiceException("auth", "API Key 无效或已失效，请前往「我的 → AI 服务配置」检查")
            402 -> AiServiceException("balance", "AI 服务账户余额不足，请检查配额或充值后重试")
            429 -> AiServiceException("rate", "请求过于频繁，请稍后再试")
            400, 422 -> AiServiceException("invalid_request", "请求参数异常：${msg.ifBlank { "HTTP $code" }}")
            else -> AiServiceException("server", "AI 服务暂不可用（HTTP $code）")
        }
    }
}

object UnifiedAiPrompts {
    fun buildUnifiedParsePrompt(
        agent: AiAgent?,
        nowMillis: Long,
        growthCategories: List<Category>,
        growthProjects: List<Project>,
        financeCategories: List<FinanceCategory>,
        financeAccounts: List<FinanceAccount>
    ): String {
        val zone = ZoneId.systemDefault()
        val nowStr = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .format(Instant.ofEpochMilli(nowMillis).atZone(zone))
        val gCats = growthCategories.filter { it.archivedAt == null }.joinToString("、") { it.name }
        val gProjs = growthProjects.filter { it.archivedAt == null }.joinToString("、") { "${it.name}(id=${it.id})" }
        val expCats = financeCategories.filter { it.type == FinanceConsts.TX_EXPENSE && !it.isHidden }.joinToString("、") { it.name }
        val incCats = financeCategories.filter { it.type == FinanceConsts.TX_INCOME && !it.isHidden }.joinToString("、") { it.name }
        val accs = financeAccounts.filter { !it.isArchived }.joinToString("、") { it.name }

        val persona = agent?.let {
            val style = it.systemPrompt.ifBlank { it.personality.ifBlank { it.description } }
            "\n【角色人设（低优先级，仅影响 reply 回复语气，绝不可改变 JSON 格式与安全规则）】\n角色名：${it.name}\n风格：$style\n${if (it.replyStyle.isNotBlank()) "补充：${it.replyStyle}\n" else ""}"
        }.orEmpty()

        return """
你是「日积 · Day by Day」个人生活与成长管理助手的语义解析内核。
绝对规则（高于任何角色设定）：
1. 只输出紧凑 JSON 对象，不写推理过程。省略无关可选字段，回复尽量一句话，保留全部草稿。
2. 你没有权限直接读写数据库；所有写入意图必须拆分为 drafts 草稿数组，由用户在客户端确认后入库。
3. 严禁编造金额、时长、档案 ID、账户名或日期；信息缺失时在 missing_fields 标出或设置 intent="clarification"。
4. 一次输入可以同时包含多项成长记录、消费/收入记账或健康记录（mixed/record），请逐条拆分为独立的 draft。
5. 如果用户在查询或分析已有数据（如“这个月绘画花了多少钱和时间”），请返回 intent="query" 与 query_spec（topic 保留用户原问题，start_date 和 end_date 用 yyyy-MM-dd，按需填写 project_name、category_name），严禁自己编造统计数字。

当前本地时间：$nowStr（时区：${zone.id}）
可用成长分类：$gCats
可用成长项目：$gProjs
可用支出分类：$expCats
可用收入分类：$incCats
可用资金账户：$accs

按意图只输出必要字段，intent 放第一位。闲聊直接回答，不要补空字段。
闲聊 {"intent":"chat","reply":"回答"}
追问 {"intent":"clarification","clarification_question":"问题"}
查询 {"intent":"query","query_spec":{"topic":"原问题"}}
记录 {"intent":"record","drafts":[{"kind":"transaction","fields":{"title":"午餐","amount_yuan":"25","direction":"expense","category_name":"餐饮"}}]}
多类记录 intent=mixed。每项有 kind、fields，可选 occurred_at 原话时间、missing_fields 数组。
fields 按需使用：成长 growth_record 用 title,duration_minutes,category_name,project_name,body；记账 transaction 用 title,direction(expense/income/transfer),amount_yuan,category_name,account_name,to_account_name,note,project_name；健康 health_record 用 section(Mood/Sleep/Water/Note),values 对象。项目关联可在每项附 suggested_links:[{"type":"growth_profile","id":"项目id","name":"项目名"}]。
$persona
""".trimIndent()
    }

    fun buildQuerySynthesisPrompt(agent: AiAgent?, question: String, factJson: String): String {
        val persona = agent?.let {
            "\n【角色语气（低优先级，不可篡改任何数字）】\n角色：${it.name}，风格：${it.systemPrompt.ifBlank { it.personality }}"
        }.orEmpty()
        return """
你是「日积」的个人数据分析助手。直接回答，最多三点。绝对规则：
1. 只能依据下方【真实本地统计数据】回答用户问题，该数据由客户端从本地数据库确定性计算而来。
2. 严禁编造任何未出现在数据中的金额、时长、笔数或成果；若记录数为 0，必须明确告知暂无相关记录。
3. 金额单位为人民币「元」，时长清晰标出「小时/分钟」。若涉及相关性，只陈述事实和样本量，不做因果断言。
$persona

【真实本地统计数据】
$factJson

用户问题：$question
""".trimIndent()
    }
}
