package com.growtharchive

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.growtharchive.ai.AiTransport
import com.growtharchive.app.GrowthApplication
import com.growtharchive.app.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.SocketTimeoutException

@RunWith(AndroidJUnit4::class)
class DayByDayUiAcceptanceTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun a04_a05_a06_mixedAiInputDeleteEditConfirmTimeoutRetryAndOfflineManual() {
        val app = rule.activity.application as GrowthApplication
        val origTransport = app.container.aiTransport
        try {
            fun tab(name: String) = rule.onNode(hasText(name) and hasClickAction() and isSelectable())
            rule.waitUntil(15_000) { rule.onAllNodesWithText("首页").fetchSemanticsNodes().isNotEmpty() }

            // A06: Clear API Key and verify manual accounting works without key
            app.container.aiKeyStore.clearApiKey()
            tab("AI 助手").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("未配置 AI API Key（手工记账与成长可离线正常使用）").fetchSemanticsNodes().isNotEmpty() }

            // Switch to 记账 and record manually without AI key
            tab("记账").performClick()
            rule.onNodeWithContentDescription("记一笔").performClick()
            rule.onNode(hasText("金额（元）") and hasSetTextAction()).performTextInput("12.50")
            rule.onNode(hasText("备注") and hasSetTextAction()).performTextInput("离线手动早餐")
            rule.onNodeWithText("保存").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("离线手动早餐").fetchSemanticsNodes().isNotEmpty() }

            // A05 UI: Timeout preserves input, retry succeeds
            tab("AI 助手").performClick()
            var shouldTimeout = true
            val mockJson = """
            {
              "intent": "mixed",
              "reply": "已识别 5 条待确认记录",
              "drafts": [
                {"draft_id":"d1","kind":"growth_record","occurred_at":"","fields":{"title":"行楷练习","duration_minutes":30,"category_name":"练字"}},
                {"draft_id":"d2","kind":"growth_record","occurred_at":"","fields":{"title":"Java学习","duration_minutes":120,"category_name":"学习"}},
                {"draft_id":"d3","kind":"growth_record","occurred_at":"","fields":{"title":"水彩绘画","duration_minutes":60,"category_name":"绘画"}},
                {"draft_id":"d4","kind":"transaction","occurred_at":"","fields":{"title":"购买颜料","direction":"expense","amount_yuan":"68","category_name":"学习","note":"购买颜料"}},
                {"draft_id":"d5","kind":"transaction","occurred_at":"","fields":{"title":"午餐","direction":"expense","amount_yuan":"25","category_name":"餐饮","note":"午餐"}}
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
                ): String {
                    if (shouldTimeout) throw SocketTimeoutException("Simulated timeout")
                    return mockJson
                }
            }

            // Use a contextual request so this timeout test exercises the remote transport.
            val inputText = "请根据之前的对话帮我整理：今天练字半小时，学了两个小时 Java，画了一小时水彩，买颜料花了68元，午饭花了25元。"
            rule.onNode(hasSetTextAction()).performTextInput(inputText)
            rule.onNodeWithContentDescription("发送").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("重试解析").fetchSemanticsNodes().isNotEmpty() }
            // Input preserved in input field after timeout
            rule.onNode(hasSetTextAction() and hasText(inputText)).assertExists()

            // Retry now succeeds
            shouldTimeout = false
            rule.onNodeWithText("重试解析").performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithText("待确认记录（5 条）").fetchSemanticsNodes().isNotEmpty() }

            // A04: Remove 1 draft (午餐), edit 购买颜料 -> 88
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasContentDescription("移除 午餐"))
            rule.onNodeWithContentDescription("移除 午餐").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("移除 午餐").fetchSemanticsNodes().isEmpty() }

            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasContentDescription("编辑 购买颜料"))
            rule.onNodeWithContentDescription("编辑 购买颜料").performClick()
            rule.onNode(hasText("金额（元）") and hasSetTextAction()).performTextReplacement("88.00")
            rule.onNodeWithText("保存修改").performClick()

            // Confirm remaining 4 drafts
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("确认全部记录 (4 条)"))
            rule.onNodeWithText("确认全部记录 (4 条)").performClick()
            rule.onNodeWithTag("ai_chat_list").performScrollToNode(hasText("已确认写入（4 条）"))
            rule.waitUntil(10_000) { rule.onAllNodesWithText("已确认写入（4 条）").fetchSemanticsNodes().isNotEmpty() }

            // Verify on Home Timeline: 购买颜料 shows - ¥88.00, 行楷练习 exists, 午餐 does NOT exist
            tab("首页").performClick()
            rule.onNodeWithTag("home_timeline_list").performScrollToNode(hasText("购买颜料"))
            rule.onAllNodesWithText("− ¥88.00").onFirst().assertExists()
            rule.onNodeWithTag("home_timeline_list").performScrollToNode(hasText("行楷练习"))
            rule.onAllNodesWithText("行楷练习").onFirst().assertExists()
            rule.onAllNodesWithText("午餐").assertCountEquals(0)

            // A03: Recreate activity and verify committed records survive
            rule.activityRule.scenario.recreate()
            rule.waitUntil(10_000) { rule.onAllNodesWithText("首页").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("home_timeline_list").performScrollToNode(hasText("购买颜料"))

            // P5: Open 成长 -> 统计 -> 年度生活报告
            tab("成长").performClick()
            rule.onNode(hasText("统计") and hasClickAction()).performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("年度生活报告").fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasText("年度生活报告") and hasClickAction()).performScrollTo().performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("进入人生博物馆（沉浸展厅）").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithContentDescription("返回").performClick()
        } finally {
            app.container.aiTransport = origTransport
        }
    }

    @Test fun automaticEntriesOpenOriginalEditors() {
        rule.waitUntil(15_000) { rule.onAllNodesWithText("首页").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("AI 助手") and isSelectable()).performClick()
        val vm = rule.runOnIdle {
            androidx.lifecycle.ViewModelProvider(rule.activity)[com.growtharchive.app.DayByDayViewModel::class.java]
        }
        rule.waitUntil(10_000) { !vm.ui.value.loading }
        val originalSession = vm.ui.value.currentSessionId
        rule.onNodeWithText("新会话").performClick()
        rule.waitUntil(4_000) { vm.ui.value.currentSessionId != originalSession && vm.ui.value.messages.isEmpty() }
        fun send(text: String) {
            rule.onNode(hasSetTextAction()).performTextInput(text)
            rule.onNodeWithContentDescription("发送").performClick()
            rule.waitUntil(4_000) {
                check(vm.ui.value.aiError == null) { vm.ui.value.aiError.orEmpty() }
                rule.onAllNodesWithText("修改").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onAllNodesWithText("修改").onLast().performClick()
        }
        send("热牛奶13.5元")
        rule.onNode(hasSetTextAction() and hasText("金额（元）")).performTextReplacement("17.25")
        rule.onNodeWithText("保存").performClick()
        rule.waitUntil(4_000) { rule.onAllNodesWithText("支出 · 饮品 · ¥17.25").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("撤销本批记录").performClick()
        rule.waitUntil(4_000) { rule.onAllNodesWithText("已撤销").fetchSemanticsNodes().isNotEmpty() }

        send("练字26分钟")
        rule.waitUntil(4_000) { rule.onAllNodes(hasSetTextAction() and hasText("练字")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction() and hasText("练字")).performTextReplacement("临帖练字")
        rule.onNodeWithText("保存").performClick()
        rule.waitUntil(4_000) {
            rule.onAllNodes(hasText("临帖练字") and hasAnyAncestor(hasTestTag("ai_chat_list")))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("撤销本批记录").assertIsDisplayed()
        val recordId = vm.ui.value.savedEntries.values.flatMap { it.records }.single()
        rule.onNodeWithText("撤销本批记录").performClick()
        rule.waitUntil(4_000) { vm.ui.value.savedEntries.values.count { it.undone } == 2 }
        rule.onAllNodesWithText("已撤销").onLast().assertIsDisplayed()
        val container = (rule.activity.application as GrowthApplication).container
        val record = kotlinx.coroutines.runBlocking { container.records.snapshot() }.records.single { it.id == recordId }
        org.junit.Assert.assertEquals("临帖练字", record.title)
        org.junit.Assert.assertNotNull(record.deletedAt)
    }
}
