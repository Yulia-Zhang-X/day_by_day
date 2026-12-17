package com.growtharchive

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import com.growtharchive.app.GrowthApplication
import com.growtharchive.ai.AiTransport
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.growtharchive.app.DayByDayUiState
import com.growtharchive.app.DayByDayViewModel
import com.growtharchive.data.ChatMessage
import com.growtharchive.data.Snapshot
import com.growtharchive.design.ArchiveTheme
import com.growtharchive.feature.ai.AiAssistantScreen
import com.growtharchive.ai.AiServiceException
import com.growtharchive.ai.chatPreview
import com.growtharchive.ai.readCompletion
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AssistantReadingTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun onlyAssistantMessagesUseMarkdown() {
        val messages = listOf(
            ChatMessage("1", "test", "user", "帮我整理 #读书 和 #运动"),
            ChatMessage("2", "test", "assistant", "## 今日计划\n\n* **读书** 30 分钟\n* **运动** 20 分钟\n\n> 先从一件小事开始。")
        )
        rule.setContent {
            ArchiveTheme("cream") {
                Surface {
                    AiAssistantScreen(
                        DayByDayUiState(messages = messages, hasApiKey = true),
                        ViewModelProvider(rule.activity)[DayByDayViewModel::class.java], Snapshot(), {}, {}, {}
                    )
                }
            }
        }
        rule.onNodeWithText(messages.first().content).assertIsDisplayed()
        rule.onNodeWithText("今日计划\n\n•  读书 30 分钟\n•  运动 20 分钟\n\n│  先从一件小事开始。").assertIsDisplayed()
    }

    @Test fun streamedChatOmitsReasoningAndRejectsTruncation() {
        val stream = """
            data: {"choices":[{"delta":{"reasoning_content":"hidden"}}]}
            data: {"choices":[{"delta":{"content":"{\"intent\":\"chat\",\"reply\":\"你好"}}]}
            data: {"choices":[{"delta":{"content":"呀\"}"},"finish_reason":"stop"}]}
            data: [DONE]
        """.trimIndent()
        val updates = mutableListOf<String>()
        val raw = readCompletion(stream.reader().buffered()) { chatPreview(it)?.let(updates::add) }
        assertEquals("你好", updates.first())
        assertEquals("你好呀", chatPreview(raw))
        assertNull(chatPreview("""{"intent":"record","drafts":["""))
        try {
            readCompletion(stream.lines().take(2).joinToString("\n").reader().buffered(), null)
            fail("Truncated stream accepted")
        } catch (error: AiServiceException) {
            assertEquals("server", error.category)
        }
    }

    private fun capture(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        rule.activity.cacheDir.resolve("assistant-$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun waitingThenWritingThenIdle() {
        val state = androidx.compose.runtime.mutableStateOf(DayByDayUiState(
            messages = listOf(ChatMessage("1", "test", "user", "帮我安排一下今天的学习吧")),
            hasApiKey = true, aiBusy = true, aiSending = true
        ))
        rule.setContent {
            ArchiveTheme("lavender") {
                Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    AiAssistantScreen(state.value, ViewModelProvider(rule.activity)[DayByDayViewModel::class.java],
                        Snapshot(), {}, {}, {})
                }
            }
        }
        rule.onNodeWithText("正在思考", substring = true).assertIsDisplayed()
        capture("waiting")
        rule.mainClock.advanceTimeBy(3300)
        rule.onNodeWithText("小脑袋", substring = true).assertIsDisplayed()
        rule.runOnIdle { state.value = state.value.copy(aiPreview = "**先读书**") }
        rule.onNodeWithText("先读书").assertIsDisplayed()
        rule.onNodeWithText("正在写给你", substring = true).assertIsDisplayed()
        capture("writing")
        rule.runOnIdle { state.value = state.value.copy(aiPreview = "", aiBusy = false, aiSending = false) }
        rule.onNodeWithTag("assistant_activity").assertDoesNotExist()
        rule.runOnIdle { state.value = state.value.copy(messages = emptyList()) }
        rule.onNodeWithText("午饭花了25元").assertIsDisplayed().performClick()
        capture("welcome")
    }

    @Test fun greetingUsesNoNetworkAndIsVisibleInChat() = checkLocalMessage("你好")

    @Test fun expenseSavesWithoutNetworkAndCanBeUndone() = checkLocalMessage("米饭11")

    private fun withLocalChat(check: (DayByDayViewModel) -> Unit) {
        val container = (rule.activity.application as GrowthApplication).container
        val original = container.aiTransport
        var calls = 0
        container.aiTransport = object : AiTransport {
            override suspend fun complete(
                baseUrl: String, apiKey: String, model: String, messages: List<Pair<String, String>>,
                jsonMode: Boolean, timeoutMs: Long, onProgress: ((String) -> Unit)?
            ): String {
                calls++
                error("Local message requested the network")
            }
        }
        try {
            val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[DayByDayViewModel::class.java] }
            rule.waitUntil(10_000) { !vm.ui.value.loading }
            val previous = vm.ui.value.currentSessionId
            rule.runOnIdle { vm.createNewSession() }
            rule.waitUntil(5_000) { vm.ui.value.currentSessionId != previous && vm.ui.value.messages.isEmpty() }
            val snapshot = kotlinx.coroutines.runBlocking {
                container.records.initialize()
                container.records.snapshot()
            }
            rule.setContent {
                val current = vm.ui.collectAsState().value
                val growth = androidx.compose.runtime.produceState(snapshot, current.savedEntries) {
                    value = container.records.snapshot()
                }
                ArchiveTheme("cream") {
                    Surface {
                        AiAssistantScreen(current, vm, growth.value, {}, {}, {})
                    }
                }
            }
            check(vm)
            assertEquals(0, calls)
        } finally {
            container.aiTransport = original
        }
    }

    private fun checkLocalMessage(input: String) = withLocalChat { vm ->
        val state = vm.ui.value
        val expected = if (input == "米饭11") "支出 · 餐饮 · ¥11.00" else state.finance.agents
            .first { it.id == state.currentAgentId }.greeting.ifBlank { "你好呀，我在呢！" }
        val container = (rule.activity.application as GrowthApplication).container
        rule.onNode(hasSetTextAction()).performTextInput(input)
        rule.waitForIdle()
        val send = rule.onNodeWithContentDescription("发送")
        val start = android.os.SystemClock.elapsedRealtime()
        send.performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText(expected).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(expected).assertIsDisplayed()
        val ms = android.os.SystemClock.elapsedRealtime() - start
        android.util.Log.i("LocalChatCheck", "$input visible after ${ms}ms, local chat")
        assertTrue(ms < 4000)
        rule.onNodeWithTag("assistant_activity").assertDoesNotExist()
        val saved = kotlinx.coroutines.runBlocking { container.finance.messagesForSession(requireNotNull(state.currentSessionId)) }
        assertEquals(input, saved.first().content)
        assertEquals(2, saved.size)
        if (input == "米饭11") {
            val id = vm.ui.value.savedEntries.getValue(saved.last().operationId!!).transactions.single()
            val tx = vm.ui.value.finance.transactions.single { it.id == id }
            assertEquals(1100L, tx.amountCents)
            assertEquals("米饭", tx.note)
            rule.onNodeWithText("确认全部记录 (1 条)").assertDoesNotExist()
            rule.onNodeWithText("修改").assertIsDisplayed()
            capture("expense")
            rule.runOnIdle {
                vm.updateTransaction(id, tx.type, 1250L, tx.accountId, null, tx.categoryId, "炒饭", tx.occurredAtMillis, null)
            }
            rule.waitUntil(4_000) { vm.ui.value.finance.transactions.any { it.id == id && it.amountCents == 1250L } }
            rule.onNodeWithText("支出 · 餐饮 · ¥12.50").assertIsDisplayed()
            rule.onNodeWithText("炒饭").assertIsDisplayed()
            rule.onNodeWithText("撤销本批记录").performClick()
            rule.waitUntil(4_000) { vm.ui.value.finance.transactions.any { it.id == id && it.deletedAt != null } }
            rule.onNodeWithText("已撤销").assertIsDisplayed()
            assertEquals(state.finance.accounts.single { it.id == tx.accountId }.balanceCents,
                vm.ui.value.finance.accounts.single { it.id == tx.accountId }.balanceCents)
        } else {
            assertEquals(expected, saved.last().content)
        }

    }

    @Test fun variedRecordsShowInUnderFourSeconds() = withLocalChat { vm ->
        val cases = listOf(
            Triple("米饭11", "支出 · 餐饮 · ¥11.00", 1),
            Triple("昨天公交 2.50", "支出 · 交通 · ¥2.50", 1),
            Triple("领夹麦克风89", "支出 · 其他 · ¥89.00", 1),
            Triple("兼职收入180元", "收入 · 兼职 · ¥180.00", 1),
            Triple("工资6500", "收入 · 工资 · ¥6500.00", 1),
            Triple("喝了杯冰咖啡￥13.9", "支出 · 饮品 · ¥13.90", 1),
            Triple("今早练字半小时", "练字 · 30 分钟", 1),
            Triple("游泳30", "运动 · 30 分钟", 1),
            Triple("读书1小时15分钟", "阅读 · 75 分钟", 1),
            Triple("学 Kotlin 1.5h", "学习 · 90 分钟", 1),
            Triple("记录：路上遇到一只橘猫", "路上遇到一只橘猫", 1),
            Triple("前天地铁3，练字20分钟，水果9.8元", "支出 · 水果 · ¥9.80", 3),
            Triple("看展两个小时", "生活 · 120 分钟", 1),
            Triple("香薰蜡烛 36.6 元", "支出 · 其他 · ¥36.60", 1),
            Triple("骑车 35 分钟", "运动 · 35 分钟", 1),
            Triple("收入 320元", "收入 · 其他 · ¥320.00", 1),
            Triple("跑步三十五分钟", "运动 · 35 分钟", 1),
            Triple("看了20分钟书", "阅读 · 20 分钟", 1),
            Triple("画了一小时水彩", "绘画 · 60 分钟", 1),
            Triple("修拉链：6.8元", "支出 · 其他 · ¥6.80", 1),
            Triple("学了两个小时 Java，坐公交3块，练字十五分钟", "练字 · 15 分钟", 3),
            Triple("早饭8 午饭16 晚饭23", "支出 · 餐饮 · ¥23.00", 3)
        )
        for ((input, expected, count) in cases) {
            rule.onNode(hasSetTextAction()).performTextInput(input)
            rule.waitForIdle()
            val start = android.os.SystemClock.elapsedRealtime()
            rule.onNodeWithContentDescription("发送").performClick()
            rule.waitUntil(4_000) {
                val ui = vm.ui.value
                ui.aiError != null || (ui.messages.lastOrNull { it.role == "user" }?.content == input &&
                    rule.onAllNodesWithText(expected).fetchSemanticsNodes().isNotEmpty())
            }
            assertNull(input, vm.ui.value.aiError)
            rule.onAllNodesWithText(expected).onLast().assertIsDisplayed()
            val ms = android.os.SystemClock.elapsedRealtime() - start
            android.util.Log.i("QuickRecordCheck", "$input | ${ms}ms | $expected | $count")
            assertTrue(input, ms < 4000)
            val ui = vm.ui.value
            val pending = ui.pendingBatch?.takeIf { it.sourceInput == input }
            if (pending != null) {
                assertTrue(input, pending.drafts.any { it.canSwitchUnit })
                assertEquals(count, pending.drafts.size)
            } else {
                val saved = ui.savedEntries.getValue(requireNotNull(ui.messages.last().operationId))
                assertEquals(input, count, saved.transactions.size + saved.records.size)
            }
            rule.onNodeWithTag("assistant_activity").assertDoesNotExist()
            if (input == "游泳30") {
                rule.onNodeWithText("元").performClick()
                rule.onNodeWithText("支出 · 其他 · ¥30.00").assertIsDisplayed()
                rule.onNodeWithText("分钟").performClick()
                rule.onAllNodesWithText(expected).onLast().assertIsDisplayed()
            }
            if (pending != null) rule.runOnIdle { vm.removePendingDraft(pending.drafts.single().draftId) }
            if (count == 3) capture("multiple")
        }
    }
}
