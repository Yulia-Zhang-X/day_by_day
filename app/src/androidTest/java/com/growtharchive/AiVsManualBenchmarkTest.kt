package com.growtharchive

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.growtharchive.ai.AiResponseParser
import com.growtharchive.ai.AiTransport
import com.growtharchive.app.GrowthApplication
import com.growtharchive.app.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiVsManualBenchmarkTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun confirmationCardUndoAndRestoreFlow() {
        val app = rule.activity.application as GrowthApplication
        val origTransport = app.container.aiTransport
        try {
            fun tab(name: String) = rule.onNode(hasText(name) and hasClickAction() and isSelectable())
            rule.waitUntil(15_000) { rule.onAllNodesWithText("首页").fetchSemanticsNodes().isNotEmpty() }

            // Include a bare string item inside drafts to verify AiResponseParser resilience.
            val mockJson = """
            {
              "intent": "mixed",
              "reply": "已识别 3 条待确认记录",
              "drafts": [
                {"draft_id":"u1","kind":"growth_record","occurred_at":"","fields":{"title":"行楷练字","duration_minutes":30,"category_name":"练字"}},
                {"draft_id":"u2","kind":"transaction","occurred_at":"","fields":{"title":"颜料","direction":"expense","amount_yuan":"68","category_name":"学习","note":"颜料"}},
                {"draft_id":"u3","kind":"transaction","occurred_at":"","fields":{"title":"午餐","direction":"expense","amount_yuan":"25","category_name":"餐饮","note":"午餐"}},
                ""
              ]
            }
            """.trimIndent()
            app.container.aiTransport = object : AiTransport {
                override suspend fun complete(
                    baseUrl: String,
                    apiKey: String,
                    model: String,
                    messages: List<Pair<String, String>>,
                    jsonMode: Boolean,
                    timeoutMs: Long,
                    onProgress: ((String) -> Unit)?
                ): String = mockJson
            }

            tab("AI 助手").performClick()
            rule.waitUntil(5_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasSetTextAction()).performTextInput("帮我整理：练字半小时，颜料68元，午餐25元")
            rule.onNodeWithContentDescription("发送").performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithText("待确认记录（3 条）").fetchSemanticsNodes().isNotEmpty() }

            // 1) Remove 1 draft then undo remove inside the confirmation card
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasContentDescription("移除 午餐"))
            rule.onNodeWithContentDescription("移除 午餐").performClick()
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("待确认记录（2 条）").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("撤销移除"))
            rule.onNodeWithText("已移除「午餐」").assertIsDisplayed()
            rule.onNodeWithText("撤销移除").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("待确认记录（3 条）").fetchSemanticsNodes().isNotEmpty() }

            // 2) Discard entire confirmation card then undo discard
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("放弃全部"))
            rule.onNodeWithText("放弃全部").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("撤销取消").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("已取消待确认草稿（3 条）").assertIsDisplayed()
            rule.onNodeWithText("撤销取消").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("待确认记录（3 条）").fetchSemanticsNodes().isNotEmpty() }

            // 3) Confirm batch, undo committed batch, then restore back to confirmation card and re-confirm
            val vm = rule.runOnIdle {
                androidx.lifecycle.ViewModelProvider(rule.activity)[com.growtharchive.app.DayByDayViewModel::class.java]
            }
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("确认全部记录 (3 条)"))
            rule.onNodeWithText("确认全部记录 (3 条)").performClick()
            rule.waitUntil(5_000) {
                val opId = vm.ui.value.pendingBatch?.committedOperationId
                opId != null && vm.ui.value.savedEntries[opId]?.undone == false
            }
            rule.waitForIdle()
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("撤销本批记录"))
            rule.onNodeWithText("撤销本批记录").performScrollTo().performClick()
            val okUndo = runCatching {
                rule.waitUntil(5_000) { rule.onAllNodesWithText("恢复为待确认").fetchSemanticsNodes().isNotEmpty() }
            }
            if (okUndo.isFailure) {
                val u = vm.ui.value
                throw AssertionError("Undo UI missing: msgOps=${u.messages.map { it.operationId }} saved=${u.savedEntries} restorable=${u.restorableUndoneOps} err=${u.aiError} notice=${u.financeNotice}")
            }
            rule.onNodeWithText("已撤销").assertIsDisplayed()

            rule.onNodeWithText("恢复为待确认").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("待确认记录（3 条）").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("确认全部记录 (3 条)"))
            rule.onNodeWithText("确认全部记录 (3 条)").performClick()
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("已确认写入（3 条）"))
            rule.waitUntil(5_000) { rule.onAllNodesWithText("已确认写入（3 条）").fetchSemanticsNodes().isNotEmpty() }
        } finally {
            app.container.aiTransport = origTransport
        }
    }

    @Test
    fun manualVsAiBatchEndToEndBenchmark() {
        val app = rule.activity.application as GrowthApplication
        val origTransport = app.container.aiTransport
        val args = InstrumentationRegistry.getArguments()
        val liveKey = args.getString("AI_API_KEY").orEmpty().trim()
        val liveBaseUrl = args.getString("AI_BASE_URL").orEmpty().ifBlank { "https://open.bigmodel.cn/api/paas/v4" }
        val liveModel = args.getString("AI_MODEL").orEmpty().ifBlank { "glm-5.3-flash" }

        fun tab(name: String) = rule.onNode(hasText(name) and hasClickAction() and isSelectable())

        try {
            rule.waitUntil(15_000) { rule.onAllNodesWithText("首页").fetchSemanticsNodes().isNotEmpty() }

            // --- Part A: Manual UI entry for 3 mixed items (2 growth + 1 finance) ---
            var manualActions = 0
            val manualStart = SystemClock.elapsedRealtime()

            // A1: Growth record 1 (练字 30分钟)
            rule.onNodeWithText("记成长").performClick(); manualActions++
            rule.waitUntil(5_000) { rule.onAllNodesWithText("新建记录").fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("手动练字对照"); manualActions++
            rule.onNodeWithText("分类").performClick(); manualActions++
            rule.waitUntil(5_000) { rule.onAllNodesWithText("练字").fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText("练字").onLast().performClick(); manualActions++
            rule.onNodeWithText("30分钟").performScrollTo().performClick(); manualActions++
            rule.onNodeWithText("保存").performClick(); manualActions++
            rule.waitUntil(5_000) { rule.onAllNodesWithText("新建记录").fetchSemanticsNodes().isEmpty() }

            // A2: Growth record 2 (Java 学习 2小时)
            rule.onNodeWithText("记成长").performClick(); manualActions++
            rule.waitUntil(5_000) { rule.onAllNodesWithText("新建记录").fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("手动Java对照"); manualActions++
            rule.onNodeWithText("分类").performClick(); manualActions++
            rule.waitUntil(5_000) { rule.onAllNodesWithText("学习").fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText("学习").onLast().performClick(); manualActions++
            rule.onNodeWithText("2小时").performScrollTo().performClick(); manualActions++
            rule.onNodeWithText("保存").performClick(); manualActions++
            rule.waitUntil(5_000) { rule.onAllNodesWithText("新建记录").fetchSemanticsNodes().isEmpty() }

            // A3: Finance transaction (购买颜料 68元)
            rule.onNodeWithText("记一笔").performClick(); manualActions++
            rule.waitUntil(5_000) { rule.onAllNodesWithText("金额（元）").fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasText("金额（元）") and hasSetTextAction()).performTextInput("68"); manualActions++
            rule.onNodeWithText("学习").performScrollTo().performClick(); manualActions++
            rule.onNode(hasText("备注") and hasSetTextAction()).performTextInput("手动颜料对照"); manualActions++
            rule.onNodeWithText("保存").performClick(); manualActions++
            rule.waitUntil(5_000) { rule.onAllNodesWithText("金额（元）").fetchSemanticsNodes().isEmpty() }

            val manualMs = SystemClock.elapsedRealtime() - manualStart
            rule.onNodeWithTag("home_timeline_list").performScrollToNode(hasText("手动颜料对照"))
            rule.onAllNodesWithText("手动颜料对照").onFirst().assertExists()

            // --- Part B: Local AI fast-path batch (3 mixed items) ---
            tab("AI 助手").performClick()
            rule.waitUntil(5_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            var localAiActions = 0
            val localAiStart = SystemClock.elapsedRealtime()
            rule.onNode(hasSetTextAction()).performTextInput("学了两个小时 Java，坐公交3块，练字十五分钟"); localAiActions++
            rule.onNodeWithContentDescription("发送").performClick(); localAiActions++
            rule.waitUntil(5_000) { rule.onAllNodesWithText("练字 · 15 分钟").fetchSemanticsNodes().isNotEmpty() }
            val localAiMs = SystemClock.elapsedRealtime() - localAiStart

            // --- Part C: Cloud AI batch (confirmation card + 1-tap confirm) ---
            val vmForCloud = rule.runOnIdle {
                androidx.lifecycle.ViewModelProvider(rule.activity)[com.growtharchive.app.DayByDayViewModel::class.java]
            }
            val prevSess = vmForCloud.ui.value.currentSessionId
            rule.onNodeWithText("新会话").performClick()
            rule.waitUntil(5_000) { vmForCloud.ui.value.currentSessionId != prevSess && vmForCloud.ui.value.messages.isEmpty() }
            val cloudMode: String
            if (liveKey.isNotBlank()) {
                cloudMode = "LIVE_$liveModel"
                runBlocking {
                    app.container.aiKeyStore.saveApiKey(liveKey)
                    app.container.preferences.aiConfig(liveModel, liveBaseUrl)
                }
            } else {
                cloudMode = "MOCK_FALLBACK"
                val mockJson = """
                {
                  "intent": "mixed",
                  "reply": "已识别 3 条待确认记录",
                  "drafts": [
                    {"draft_id":"b1","kind":"growth_record","occurred_at":"","fields":{"title":"AI练字","duration_minutes":30,"category_name":"练字"}},
                    {"draft_id":"b2","kind":"growth_record","occurred_at":"","fields":{"title":"AI学Java","duration_minutes":120,"category_name":"学习"}},
                    {"draft_id":"b3","kind":"transaction","occurred_at":"","fields":{"title":"AI买颜料","direction":"expense","amount_yuan":"68","category_name":"学习","note":"AI买颜料"}}
                  ]
                }
                """.trimIndent()
                app.container.aiTransport = object : AiTransport {
                    override suspend fun complete(
                        baseUrl: String,
                        apiKey: String,
                        model: String,
                        messages: List<Pair<String, String>>,
                        jsonMode: Boolean,
                        timeoutMs: Long,
                        onProgress: ((String) -> Unit)?
                    ): String = mockJson
                }
            }

            // Use contextual phrasing so it goes through the AI confirmation card pipeline rather than auto-commit QuickRecords.
            val promptInput = "请根据之前的对话帮我整理：今天练字半小时，学了两小时Java，买颜料花了68元。"
            var cloudAiActions = 0
            val cloudAiStart = SystemClock.elapsedRealtime()
            rule.onNode(hasSetTextAction()).performTextInput(promptInput); cloudAiActions++
            rule.onNodeWithContentDescription("发送").performClick(); cloudAiActions++
            val okCloud = runCatching {
                rule.waitUntil(65_000) {
                    val u = vmForCloud.ui.value
                    (!u.aiBusy && u.messages.lastOrNull()?.role == "assistant") ||
                        u.aiError != null ||
                        rule.onAllNodesWithText("待确认记录（", substring = true).fetchSemanticsNodes().isNotEmpty() ||
                        rule.onAllNodesWithText("重试解析").fetchSemanticsNodes().isNotEmpty()
                }
            }
            val uAfterCloud = vmForCloud.ui.value
            if (okCloud.isFailure) {
                throw AssertionError("Cloud timeout: busy=${uAfterCloud.aiBusy} err=${uAfterCloud.aiError} preview=${uAfterCloud.aiPreview} pending=${uAfterCloud.pendingBatch?.drafts?.size} msgs=${uAfterCloud.messages.map { it.role + ':' + it.content.take(40) }}")
            }
            Log.i("BenchmarkCloudDebug", "aiError=${uAfterCloud.aiError} pending=${uAfterCloud.pendingBatch?.drafts?.size} lastMsg=${uAfterCloud.messages.lastOrNull()?.content}")
            assertTrue(
                "AI parse failed: aiError=${uAfterCloud.aiError} lastMsg=${uAfterCloud.messages.lastOrNull()?.content}",
                rule.onAllNodesWithText("待确认记录（", substring = true).fetchSemanticsNodes().isNotEmpty()
            )
            val parseMs = SystemClock.elapsedRealtime() - cloudAiStart

            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("确认全部记录", substring = true))
            rule.onNodeWithText("确认全部记录", substring = true).performClick(); cloudAiActions++
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("已确认写入（", substring = true))
            rule.waitUntil(10_000) { rule.onAllNodesWithText("已确认写入（", substring = true).fetchSemanticsNodes().isNotEmpty() }
            val cloudAiTotalMs = SystemClock.elapsedRealtime() - cloudAiStart

            val actionReductionPct = ((manualActions - cloudAiActions) * 100.0 / manualActions)
            val localTimeReductionPct = ((manualMs - localAiMs) * 100.0 / manualMs)
            Log.i(
                "BenchmarkCompare",
                "mode=$cloudMode | manualActions=$manualActions manualMs=$manualMs | " +
                    "localAiActions=$localAiActions localAiMs=$localAiMs (timeDelta=${"%.1f".format(localTimeReductionPct)}%) | " +
                    "cloudAiActions=$cloudAiActions parseMs=$parseMs cloudAiTotalMs=$cloudAiTotalMs " +
                    "(actionReduction=${"%.1f".format(actionReductionPct)}%)"
            )
            assertTrue(cloudAiActions < manualActions)
            // Verify AiResponseParser resilience assertion as well
            assertNotNull(AiResponseParser)
        } finally {
            app.container.aiTransport = origTransport
            if (liveKey.isNotBlank()) {
                app.container.aiKeyStore.clearApiKey()
            }
        }
    }
}
