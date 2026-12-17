package com.growtharchive

import com.growtharchive.ai.AiTimeResolver
import com.growtharchive.ai.requestModel
import com.growtharchive.ai.greetingReply
import com.growtharchive.ai.quickRecords
import com.growtharchive.ai.quickAmount
import com.growtharchive.data.*
import com.growtharchive.domain.DateRange
import com.growtharchive.domain.UnifiedAnalyticsService
import org.junit.Assert.*
import org.junit.Test
import java.nio.charset.Charset
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class DayByDayDomainTest {
    @Test fun greetingsMatchTheWholeMessageOnly() {
        val agent = AiAgent("a", "小猫", greeting = "喵！")
        assertEquals("喵！", greetingReply("你好！！", agent))
        assertEquals("喵！", greetingReply("Hello~", agent))
        assertNotNull(greetingReply("在吗？", null))
        assertNotNull(greetingReply("你好", agent.copy(greeting = "")))
        assertNull(greetingReply("你好，帮我记午饭 25 元", agent))
        assertNull(greetingReply("早上好，今天花了多少钱？", agent))
        assertNull(greetingReply("hi there, help", agent))
    }

    @Test fun localExpenseOnlyHandlesUnambiguousSingleDrafts() {
        val snap = FinanceSnapshot(
            accounts = listOf(FinanceAccount("wallet", "l", "钱包", isDefaultExpense = true)),
            categories = listOf(
                FinanceCategory("food", "l", "餐饮", FinanceConsts.TX_EXPENSE),
                FinanceCategory("bus", "l", "交通", FinanceConsts.TX_EXPENSE),
                FinanceCategory("other", "l", "其他", FinanceConsts.TX_EXPENSE)
            )
        )
        val growth = Snapshot(categories = listOf(Category("sport", name = "运动", color = 0),
            Category("read", name = "阅读", color = 0), Category("life", name = "生活", color = 0)))
        fun parse(text: String) = snap.quickRecords(text, "l", growth)
        val rice = requireNotNull(parse("米饭11")).single()
        assertEquals(1100L, rice.amountCents)
        assertEquals("米饭", rice.note)
        assertEquals("food", rice.financeCategoryId)
        assertEquals("food", parse("牛肉面15")?.single()?.financeCategoryId)
        assertEquals("bus", parse("地铁3")?.single()?.financeCategoryId)
        assertEquals("other", parse("雨伞20元")?.single()?.financeCategoryId)
        assertEquals(1250L, parse("昨天早餐 12.5")?.single()?.amountCents)
        assertEquals(2500L, parse("午饭花了25元")?.single()?.amountCents)
        assertEquals("wallet", rice.accountId)
        assertEquals("read", parse("读书30")?.single()?.growthCategoryId)
        assertEquals(30, parse("游泳30")?.single()?.durationMinutes)
        assertTrue(parse("游泳30")!!.single().canSwitchUnit)
        assertTrue(parse("新奇物件18")!!.single().canSwitchUnit)
        assertEquals(90, parse("练琴1.5小时")?.single()?.durationMinutes)
        assertEquals(75, parse("散步1小时15分钟")?.single()?.durationMinutes)
        assertEquals(30, parse("遛狗 30 分钟")?.single()?.durationMinutes)
        assertEquals(120, parse("看展两个小时")?.single()?.durationMinutes)
        assertEquals("去公园晒太阳", parse("记录：去公园晒太阳")?.single()?.title)
        val mixed = requireNotNull(parse("昨天早饭8，游泳半小时，午饭10.5元"))
        assertEquals(3, mixed.size)
        assertEquals(30, mixed[1].durationMinutes)
        assertEquals(1050L, mixed[2].amountCents)
        assertEquals(1, mixed.map { it.localDate }.distinct().size)
        for (text in listOf("体重60", "转账20元", "米饭11牛肉面15", "午餐0元", "午餐25元吗",
            "米饭11，别记了", "记录跑步30分钟，今天花了多少钱", "你好", "今天花了多少钱？")) {
            assertNull(text, parse(text))
        }
        assertNull(snap.quickRecords("午餐25元", "other", growth))
    }

    @Test
    fun assistantRendersMarkdownAndPreservesLiteralSymbols() {
        val reply = com.growtharchive.feature.ai.renderReply(
            "## 账单\n\n* **餐饮** 25 元\n* *交通* 10 元\n\n`#tag * 2`\n\nC#"
        )
        assertEquals("账单\n\n•  餐饮 25 元\n•  交通 10 元\n\n#tag * 2\n\nC#", reply.text)
        assertEquals(4, reply.spanStyles.size)
    }

    @Test
    fun chartsRespectDatesLedgerAndTransactionType() {
        val tx = FinanceTx("a", "l1", FinanceConsts.TX_EXPENSE, 125L, accountId = "a1",
            occurredAtMillis = 1L, localDate = "2024-02-29")
        val snap = FinanceSnapshot(transactions = listOf(tx, tx.copy(id = "b"),
            tx.copy(id = "c", ledgerId = "l2"), tx.copy(id = "d", deletedAt = 1L),
            tx.copy(id = "e", type = FinanceConsts.TX_TRANSFER),
            tx.copy(id = "f", type = FinanceConsts.TX_INCOME),
            tx.copy(id = "g", localDate = "2024-03-01")))
        val start = LocalDate.of(2024, 2, 28)
        assertEquals("今天支出 ¥2.50。", snap.quickAmount("今天花了多少钱？", "l1", start.plusDays(1)))
        assertEquals("上月收入 ¥1.25。", snap.quickAmount("上月收入多少", "l1", start.plusDays(2)))
        assertEquals("近7天支出 ¥3.75。", snap.quickAmount("近7天支出", "l1", start.plusDays(2)))
        assertEquals("本周支出 ¥3.75。", snap.quickAmount("查一下本周支出", "l1", start.plusDays(2)))
        assertNull(snap.quickAmount("今天花了30元", "l1", start))
        assertNull(snap.quickAmount("今天餐饮花了多少", "l1", start))
        assertEquals(listOf(0L, 250L, 125L), snap.dailyCents("l1", FinanceConsts.TX_EXPENSE, start, 3))
        assertEquals(listOf(0L, 125L), snap.dailyCents("l1", FinanceConsts.TX_INCOME, start, 2))
        assertEquals(listOf(0L, 0L), snap.dailyCents("none", FinanceConsts.TX_INCOME, start, 2))
    }

    @Test
    fun fastModelOnlyForOfficialDeepSeekAliases() {
        assertEquals("deepseek-flash", requestModel("api.deepseek.com", "deepseek-chat"))
        assertEquals("deepseek-v4-pro", requestModel("api.deepseek.com", "deepseek-v4-pro"))
        assertEquals("deepseek-chat", requestModel("proxy.example", "deepseek-chat"))
    }


    @Test
    fun integerCentsParsingAndFormatting() {
        assertEquals(6800L, parseYuanToCents("68"))
        assertEquals(2550L, parseYuanToCents("25.5"))
        assertEquals(186000L, parseYuanToCents("¥1,860.00"))
        assertEquals(-2850L, parseYuanToCents("-28.50"))
        assertEquals("¥68.00", formatCents(6800L))
        assertEquals("-¥28.50", formatCents(-2850L))
        assertNull(parseYuanToCents("abc"))
    }

    @Test
    fun wechatBillGbkDecodeAndCsvParse() {
        val csv = """
            微信支付账单明细
            导出时间：2026-12-14
            ----------------------
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2026/12/14 12:15:00,商户消费,食堂,午餐,支出,¥25.00,零钱,支付成功,TX001,M001,/
            2026/12/14 15:30:00,微信红包,朋友,红包,收入,¥100.00,零钱,已存入零钱,TX002,M002,/
            2026/12/14 16:00:00,零钱提现,银行,提现,/,¥50.00,零钱,已到账,TX003,M003,/
            2026/12/14 17:00:00,商户消费,书店,书,支出,¥30.00,零钱,已关闭,TX004,M004,/
        """.trimIndent()
        val gbkBytes = csv.toByteArray(Charset.forName("GB18030"))
        val decoded = WeChatBillParser.decodeBytes(gbkBytes)
        val (rows, warnings) = WeChatBillParser.parseCsv(decoded)
        assertTrue(warnings.isEmpty())
        assertEquals(4, rows.size)
        assertEquals(WechatDirection.EXPENSE, rows[0].direction)
        assertEquals(2500L, rows[0].amountCents)
        assertEquals("wechat-TX001", rows[0].operationId)
        assertEquals(WechatDirection.INCOME, rows[1].direction)
        assertEquals(10000L, rows[1].amountCents)
        assertTrue(rows[2].isNeutral)
        assertTrue(rows[3].isClosed)
    }

    @Test
    fun aiTimeResolverRelativeAndDateOnly() {
        val zone = ZoneId.systemDefault()
        val anchor = LocalDateTime.of(2026, 12, 14, 18, 0).atZone(zone).toInstant().toEpochMilli()

        val yesterdayEve = AiTimeResolver.resolve("昨天晚上", anchor)
        assertEquals("2026-12-13", yesterdayEve.localDate)
        val yDt = Instant.ofEpochMilli(yesterdayEve.millis).atZone(zone).toLocalDateTime()
        assertEquals(19, yDt.hour)

        val dateOnly = AiTimeResolver.resolve("2026-12-10", anchor)
        assertEquals("2026-12-10", dateOnly.localDate)
        val dDt = Instant.ofEpochMilli(dateOnly.millis).atZone(zone).toLocalDateTime()
        assertEquals(12, dDt.hour)
        assertTrue(dateOnly.note.isNotEmpty())

        val exact = AiTimeResolver.resolve("今天 15:30", anchor)
        val eDt = Instant.ofEpochMilli(exact.millis).atZone(zone).toLocalDateTime()
        assertEquals(15, eDt.hour)
        assertEquals(30, eDt.minute)
    }

    @Test
    fun unifiedAnalyticsProjectBudgetAndEmptyStates() {
        val ym = YearMonth.of(2026, 12)
        val proj = Project("p1", "c1", "水彩绘画")
        val cat = Category("c1", null, "绘画", 1L)
        val rec = Record("r1", "图文记录", "画画", "", "2026-12-14", "Asia/Shanghai", "c1")
        val eff = Effort("e1", "r1", "c1", "2026-12-14", "Asia/Shanghai", 3600L * 26)
        val gSnap = Snapshot(
            categories = listOf(cat),
            records = listOf(rec),
            efforts = listOf(eff),
            growth = GrowthSnapshot(
                projects = listOf(proj),
                links = listOf(RecordProject("r1", "p1")),
                effortLinks = listOf(EffortProject("e1", "p1"))
            )
        )
        val fSnap = FinanceSnapshot(
            ledgers = listOf(FinanceLedger("l1", "默认")),
            accounts = listOf(FinanceAccount("a1", "l1", "微信")),
            transactions = listOf(
                FinanceTx("t1", "l1", FinanceConsts.TX_EXPENSE, 38_600L, accountId = "a1", occurredAtMillis = 1000L, localDate = "2026-12-14", growthProjectId = "p1"),
                FinanceTx("t2", "l1", FinanceConsts.TX_TRANSFER, 50_000L, accountId = "a1", toAccountId = "a1", occurredAtMillis = 2000L, localDate = "2026-12-14", growthProjectId = "p1")
            ),
            budgets = listOf(FinanceBudget("b1", "l1", growthProjectId = "p1", yearMonth = "2026-12", amountCents = 50_000L))
        )

        val inv = UnifiedAnalyticsService.projectInvestment(proj, gSnap, fSnap, "l1", DateRange.month(LocalDate.of(2026, 12, 1)), ym)
        assertEquals(3600L * 26, inv.durationSeconds)
        // Transfer excluded from expense!
        assertEquals(38_600L, inv.linkedExpenseCents)
        assertEquals(11_400L, inv.budgetRemainingCents)
        assertFalse(inv.isOverBudget)

        // Overrun by 150 yuan -> total 536, over by 36
        val fSnapOver = fSnap.copy(
            transactions = fSnap.transactions + FinanceTx("t3", "l1", FinanceConsts.TX_EXPENSE, 15_000L, accountId = "a1", occurredAtMillis = 3000L, localDate = "2026-12-15", growthProjectId = "p1")
        )
        val invOver = UnifiedAnalyticsService.projectInvestment(proj, gSnap, fSnapOver, "l1", null, ym)
        assertTrue(invOver.isOverBudget)
        assertEquals(3600L, invOver.overBudgetCents)

        // Empty month returns hasData == false
        val emptyMonth = UnifiedAnalyticsService.buildMonthlyReview(YearMonth.of(2025, 1), gSnap, fSnap, "l1")
        assertFalse(emptyMonth.hasData)
    }
}
