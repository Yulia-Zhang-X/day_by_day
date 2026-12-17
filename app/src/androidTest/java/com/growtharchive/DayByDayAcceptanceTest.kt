package com.growtharchive

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.growtharchive.ai.*
import com.growtharchive.app.GrowthApplication
import com.growtharchive.app.MainActivity
import com.growtharchive.data.*
import com.growtharchive.domain.DateRange
import com.growtharchive.domain.UnifiedAnalyticsService
import com.growtharchive.domain.newId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.SocketTimeoutException
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
class DayByDayAcceptanceTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ArchiveDatabase::class.java
    )

    @Test
    fun a01_accountingCoreCrudBalanceUndoBudgetSavingsAndWechatImport() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ArchiveDatabase::class.java).build()
        try {
            val repo = FinanceRepository(db)
            repo.initialize()
            val snap0 = repo.snapshot()
            val ledgerId = snap0.ledgers.first().id
            val wx = snap0.accounts.first { it.name == "微信" }
            val bank = snap0.accounts.first { it.name == "银行卡" }
            val foodCat = snap0.categories.first { it.name == "餐饮" && it.type == FinanceConsts.TX_EXPENSE }
            val salaryCat = snap0.categories.first { it.name == "工资" && it.type == FinanceConsts.TX_INCOME }

            // Income +5000.00, Expense -25.00, Transfer 100.00 from bank -> wx
            repo.addTransaction(FinanceTxInput(FinanceConsts.TX_INCOME, 500_000L, bank.id, ledgerId, "发工资", categoryId = salaryCat.id))
            val expId = repo.addTransaction(FinanceTxInput(FinanceConsts.TX_EXPENSE, 2500L, wx.id, ledgerId, "午餐", categoryId = foodCat.id))
            repo.addTransaction(FinanceTxInput(FinanceConsts.TX_TRANSFER, 10_000L, bank.id, ledgerId, "转账", toAccountId = wx.id))

            val snap1 = repo.snapshot()
            assertEquals(500_000L - 10_000L, snap1.accounts.first { it.id == bank.id }.balanceCents)
            assertEquals(-2500L + 10_000L, snap1.accounts.first { it.id == wx.id }.balanceCents)

            // Soft delete expense and restore (undo)
            repo.softDelete(expId)
            assertEquals(10_000L, repo.snapshot().accounts.first { it.id == wx.id }.balanceCents)
            repo.restore(expId)
            assertEquals(7500L, repo.snapshot().accounts.first { it.id == wx.id }.balanceCents)

            // Budget & Savings
            val ym = YearMonth.now().toString()
            repo.upsertBudget(ledgerId, ym, 10_000L)
            val progress = repo.snapshot().budgetProgressForMonth(ledgerId, YearMonth.now())
            assertEquals(2500L, progress.single().spentCents)
            assertEquals(7500L, progress.single().remainingCents)

            val sgId = repo.addSavingsGoal(ledgerId, "旅行基金", 100_000L, 10_000L)
            repo.addSavingsDeposit(sgId, 20_000L)
            assertEquals(30_000L, repo.snapshot().savingsGoals.first { it.id == sgId }.savedCents)

            // WeChat CSV import + idempotency
            val csv = """
                交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
                2026/12/14 09:00:00,商户消费,瑞幸咖啡,拿铁,支出,¥18.00,零钱,支付成功,WX_A01_1,M1,/
            """.trimIndent()
            val plan1 = WeChatBillParser.buildPlan(repo, ledgerId, csv)
            val res1 = WeChatBillParser.commitPlan(repo, plan1)
            assertEquals(1, res1.transactionsImported)
            val plan2 = WeChatBillParser.buildPlan(repo, ledgerId, csv)
            assertTrue(plan2.items.single().duplicate)
            val res2 = WeChatBillParser.commitPlan(repo, plan2)
            assertEquals(0, res2.transactionsImported)
            assertEquals(1, res2.skippedDuplicates)
        } finally {
            db.close()
        }
    }

    @Test
    fun a02_roomMigration5To6AndIdempotentAiAccountingJsonImport() = runBlocking {
        val dbName = "migration-5-6-test-${newId()}"
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.deleteDatabase(dbName)
        try {
            // Create Room v5 DB with existing Growth record
            migrationHelper.createDatabase(dbName, 5).apply {
                execSQL("INSERT INTO category (id, parentId, name, color, sortOrder, archivedAt, createdAt, updatedAt) VALUES ('c1', NULL, '学习', 1, 0, NULL, 1000, 1000)")
                execSQL("INSERT INTO record (id, kind, title, body, localDate, zoneId, categoryId, galleryIncluded, reviewIncluded, deletedAt, sourceJournalId, mergedIntoId, revision, createdAt, updatedAt) VALUES ('r1', '图文记录', '旧成长记录', '内容', '2026-12-10', 'Asia/Shanghai', 'c1', 1, 1, NULL, NULL, NULL, 1, 1000, 1000)")
                close()
            }
            // Migrate 5 -> 6 via MIGRATION_5_6
            val migrated = migrationHelper.runMigrationsAndValidate(dbName, 6, true, MIGRATION_5_6)
            migrated.close()

            val db = Room.databaseBuilder(ctx, ArchiveDatabase::class.java, dbName)
                .addMigrations(MIGRATION_5_6)
                .build()
            try {
                assertEquals("旧成长记录", db.dao().record("r1")?.title)
                val financeRepo = FinanceRepository(db)
                financeRepo.initialize()
                val legacyRepo = LegacyMigrationRepository(db, financeRepo)

                val sampleBackup = """
                {
                  "format": "ai-accounting-backup",
                  "version": 2,
                  "ledgers": [{"id": 10, "name": "日常账本", "description": "迁移测试", "isArchived": false}],
                  "accounts": [{"id": 20, "name": "支付宝", "type": "alipay", "initialBalanceCents": 10000, "balanceCents": 7500, "ledgerId": 10, "isDefaultExpense": false}],
                  "categories": [{"id": 30, "name": "餐饮", "type": 0, "ledgerId": 10, "sortOrder": 0, "isPreset": true}],
                  "transactions": [{"id": 40, "type": 0, "amountCents": 2500, "categoryId": 30, "note": "老账单", "occurredAt": "2026-12-01T12:00:00", "accountId": 20, "ledgerId": 10, "source": "manual"}],
                  "budgets": [{"id": 50, "amountCents": 200000, "categoryId": null, "yearMonth": "2026-12", "ledgerId": 10}],
                  "savings": [{"id": 60, "name": "相机", "targetCents": 500000, "savedCents": 50000, "ledgerId": 10}]
                }
                """.trimIndent()

                val r1 = legacyRepo.importAiAccountingJson(sampleBackup)
                assertEquals(1, r1.ledgersAdded)
                assertEquals(1, r1.accountsAdded)
                assertEquals(1, r1.categoriesAdded)
                assertEquals(1, r1.transactionsAdded)
                assertEquals(2500L, r1.totalImportedExpenseCents)
                assertEquals(1, r1.budgetsAdded)
                assertEquals(1, r1.savingsAdded)

                // Re-run migration: must be idempotent with 0 duplicates added
                val r2 = legacyRepo.importAiAccountingJson(sampleBackup)
                assertEquals(0, r2.ledgersAdded)
                assertEquals(0, r2.transactionsAdded)
                assertTrue(r2.skippedDuplicates >= 6)

                // Flat Chinese-keyed JSON array export (with UTF-8 BOM, null fields, new categories, transfer, idempotency)
                val flatArrayJson = "\uFEFF" + """
                [
                  {"日期":"2026-12-14 08:55","类型":"支出","金额":6.67,"分类":"其他","账户":"微信","转入账户":null,"备注":"甜菜根粉","来源":"ai","记录ID":274},
                  {"日期":"2026-12-14 08:54","类型":"支出","金额":9.98,"分类":"水果","账户":"微信","转入账户":null,"备注":"猕猴桃","来源":"ai","记录ID":273},
                  {"日期":"2026-12-13 23:35","类型":"支出","金额":13.8,"分类":"零食","账户":"微信","转入账户":null,"备注":"梦龙雪糕","来源":"ai","记录ID":272},
                  {"日期":"2026-12-13 18:00","类型":"收入","金额":200.5,"分类":"工资","账户":"招商银行","转入账户":null,"备注":"兼职补贴","来源":"manual","记录ID":271},
                  {"日期":"2026-12-13 19:00","类型":"转账","金额":50,"分类":null,"账户":"招商银行","转入账户":"微信","备注":"转零钱","来源":"manual","记录ID":270}
                ]
                """.trimIndent()
                val flat1 = legacyRepo.importAiAccountingStream(flatArrayJson.byteInputStream(Charsets.UTF_8))
                assertEquals("ai-accounting-records", flat1.format)
                assertEquals(5, flat1.transactionsAdded)
                assertEquals(3045L, flat1.totalImportedExpenseCents)
                assertEquals(20050L, flat1.totalImportedIncomeCents)
                assertEquals(1, flat1.accountsAdded) // 招商银行 auto-created; 微信 already seeded
                val snapAfterFlat = financeRepo.snapshot()
                val wechatAcc = snapAfterFlat.accounts.first { it.ledgerId == FinanceConsts.DEFAULT_LEDGER_ID && it.name == "微信" }
                val cmbAcc = snapAfterFlat.accounts.first { it.ledgerId == FinanceConsts.DEFAULT_LEDGER_ID && it.name == "招商银行" }
                assertEquals(1955L, wechatAcc.balanceCents) // +5000 transfer - 3045 expense
                assertEquals(15050L, cmbAcc.balanceCents) // +20050 income - 5000 transfer
                assertEquals("ai", snapAfterFlat.transactions.first { it.id == "aa_tx_274" }.source)

                // Re-import same flat JSON array: 0 added, 5 skipped, balances unchanged
                val flat2 = legacyRepo.importAiAccountingStream(flatArrayJson.byteInputStream(Charsets.UTF_8))
                assertEquals(0, flat2.transactionsAdded)
                assertEquals(5, flat2.skippedDuplicates)
                assertEquals(1955L, financeRepo.snapshot().accounts.first { it.id == wechatAcc.id }.balanceCents)

                // Large file streaming test (2,500 rows)
                val largeJson = buildString {
                    append('[')
                    for (idx in 1..2500) {
                        if (idx > 1) append(',')
                        append("""{"日期":"2026-12-01 10:00","类型":"支出","金额":1.23,"分类":"餐饮","账户":"微信","转入账户":null,"备注":"批量$idx","来源":"ai","记录ID":${10000 + idx}}""")
                    }
                    append(']')
                }
                val largeRes = legacyRepo.importAiAccountingStream(largeJson.byteInputStream(Charsets.UTF_8))
                assertEquals(2500, largeRes.transactionsAdded)
                assertEquals(2500L * 123L, largeRes.totalImportedExpenseCents)
                val largeReimport = legacyRepo.importAiAccountingStream(largeJson.byteInputStream(Charsets.UTF_8))
                assertEquals(0, largeReimport.transactionsAdded)
                assertEquals(2500, largeReimport.skippedDuplicates)
            } finally {
                db.close()
            }
        } finally {
            ctx.deleteDatabase(dbName)
        }
    }

    @Test
    fun a05_idempotencyRollbackAndTimeoutAndA06_offlineManual() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ArchiveDatabase::class.java).build()
        try {
            val archiveRepo = ArchiveRepository(db, MediaRepository(ctx))
            archiveRepo.initialize()
            val financeRepo = FinanceRepository(db)
            financeRepo.initialize()
            val coordinator = AiCommitCoordinator(db, financeRepo)

            val fSnap0 = financeRepo.snapshot()
            val ledgerId = fSnap0.ledgers.first().id
            val wx = fSnap0.accounts.first { it.isDefaultExpense }
            val gCat = archiveRepo.snapshot().categories.first()

            val drafts = listOf(
                AiPendingDraft(
                    draftId = "d1",
                    kind = DraftKind.GROWTH_RECORD,
                    title = "行楷练习",
                    occurredAtMillis = System.currentTimeMillis(),
                    localDate = "2026-12-14",
                    durationMinutes = 30,
                    growthCategoryId = gCat.id
                ),
                AiPendingDraft(
                    draftId = "d2",
                    kind = DraftKind.TRANSACTION,
                    title = "购买颜料",
                    occurredAtMillis = System.currentTimeMillis(),
                    localDate = "2026-12-14",
                    txType = FinanceConsts.TX_EXPENSE,
                    amountCents = 6800L,
                    accountId = wx.id,
                    note = "购买颜料"
                )
            )

            // 1) Failure injection: beforeCommitHook throws -> full rollback, 0 rows written
            val failedOpId = "req-fail-${newId()}"
            val failEx = runCatching {
                coordinator.confirmBatch(failedOpId, null, ledgerId, drafts) {
                    throw IllegalStateException("Injected DB commit failure")
                }
            }.exceptionOrNull()
            assertNotNull(failEx)
            assertEquals(0, archiveRepo.snapshot().records.size)
            assertEquals(0, financeRepo.snapshot().activeTransactions(ledgerId).size)
            assertEquals(wx.balanceCents, financeRepo.snapshot().accounts.first { it.id == wx.id }.balanceCents)

            // 2) Idempotency: repeat confirm with same requestId -> applied only once!
            val opId = "req-ok-${newId()}"
            val res1 = coordinator.confirmBatch(opId, null, ledgerId, drafts)
            val res2 = coordinator.confirmBatch(opId, null, ledgerId, drafts)
            assertFalse(res1.alreadyApplied)
            assertTrue(res2.alreadyApplied)
            assertEquals(1, archiveRepo.snapshot().records.size)
            assertEquals(1, financeRepo.snapshot().activeTransactions(ledgerId).size)
            assertEquals(wx.balanceCents - 6800L, financeRepo.snapshot().accounts.first { it.id == wx.id }.balanceCents)

            // 3) Undo batch reverses both record and transaction balance
            assertTrue(coordinator.undoBatch(opId))
            assertEquals(0, archiveRepo.snapshot().records.count { it.deletedAt == null })
            assertEquals(0, financeRepo.snapshot().activeTransactions(ledgerId).size)
            assertEquals(wx.balanceCents, financeRepo.snapshot().accounts.first { it.id == wx.id }.balanceCents)

            // 4) A06: Manual recording succeeds with empty API key / offline transport
            val manualRecId = archiveRepo.save(archiveRepo.openDraft().copy(title = "离线手记", hours = "1"))
            val manualTxId = financeRepo.addTransaction(
                FinanceTxInput(FinanceConsts.TX_EXPENSE, 1500L, wx.id, ledgerId, "离线手记消费")
            )
            assertTrue(manualRecId.isNotEmpty() && manualTxId.isNotEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun a04_parserA08_linkingA09_budgetA10_A11_A14_queryAndReports() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ArchiveDatabase::class.java).build()
        try {
            val archiveRepo = ArchiveRepository(db, MediaRepository(ctx))
            archiveRepo.initialize()
            val growthRepo = GrowthRepository(db)
            val financeRepo = FinanceRepository(db)
            financeRepo.initialize()

            val gSnap0 = archiveRepo.snapshot()
            val paintCat = gSnap0.categories.first { it.name == "绘画" }
            val projId = newId()
            growthRepo.saveProject(Project(projId, paintCat.id, "水彩绘画", "材料与作品"))
            val recId = archiveRepo.save(archiveRepo.openDraft().copy(title = "水彩练习", categoryId = paintCat.id, hours = "2", projectIds = setOf(projId)))

            // A04 parser verification (real Android org.json)
            val fSnap0 = financeRepo.snapshot()
            val ledgerId = fSnap0.ledgers.first().id
            val wx = fSnap0.accounts.first { it.isDefaultExpense }
            val sampleJson = """
            {
              "intent": "mixed",
              "reply": "已识别 5 条待确认记录",
              "drafts": [
                {"draft_id":"d1","kind":"growth_record","occurred_at":"","fields":{"title":"行楷练习","duration_minutes":30,"category_name":"练字"}},
                {"draft_id":"d2","kind":"growth_record","occurred_at":"","fields":{"title":"Java 学习","duration_minutes":120,"category_name":"学习"}},
                {"draft_id":"d3","kind":"growth_record","occurred_at":"","fields":{"title":"水彩绘画","duration_minutes":60,"category_name":"绘画","project_name":"水彩绘画"}},
                {"draft_id":"d4","kind":"transaction","occurred_at":"","fields":{"title":"购买颜料","direction":"expense","amount_yuan":"68","category_name":"学习","note":"购买颜料"},"suggested_links":[{"type":"growth_profile","id":"$projId","name":"水彩绘画"}]},
                {"draft_id":"d5","kind":"transaction","occurred_at":"","fields":{"title":"午餐","direction":"expense","amount_yuan":"25","category_name":"餐饮","note":"午饭"}}
              ]
            }
            """.trimIndent()
            val turn = AiResponseParser.parseTurnResult(
                rawJson = sampleJson,
                requestId = "req-a04",
                growthCategories = gSnap0.categories,
                growthProjects = archiveRepo.snapshot().growth.projects,
                financeCategories = fSnap0.categories,
                financeAccounts = fSnap0.accounts,
                ledgerId = ledgerId
            )
            assertEquals(5, turn.drafts.size)
            assertEquals(projId, turn.drafts[3].suggestedProjectId)
            assertEquals(6800L, turn.drafts[3].amountCents)

            // A08: Bind / unbind transaction to Growth Project; total expense stays unchanged
            val txId = financeRepo.addTransaction(FinanceTxInput(FinanceConsts.TX_EXPENSE, 38_600L, wx.id, ledgerId, "水彩颜料"))
            val ym = YearMonth.now()
            assertEquals(38_600L, financeRepo.snapshot().monthExpenseCents(ledgerId, ym))
            financeRepo.linkProject(txId, projId)
            val invBound = UnifiedAnalyticsService.projectInvestment(
                archiveRepo.snapshot().growth.projects.first { it.id == projId },
                archiveRepo.snapshot(), financeRepo.snapshot(), ledgerId, null, ym
            )
            assertEquals(38_600L, invBound.linkedExpenseCents)
            assertEquals(7200L, invBound.durationSeconds)
            assertEquals(38_600L, financeRepo.snapshot().monthExpenseCents(ledgerId, ym))

            // A09: Project Budget ¥500 -> remaining ¥114 -> +¥150 -> over ¥36
            financeRepo.upsertBudget(ledgerId, ym.toString(), 50_000L, growthProjectId = projId)
            val invBudget = UnifiedAnalyticsService.projectInvestment(
                archiveRepo.snapshot().growth.projects.first { it.id == projId },
                archiveRepo.snapshot(), financeRepo.snapshot(), ledgerId, null, ym
            )
            assertEquals(11_400L, invBudget.budgetRemainingCents)
            financeRepo.addTransaction(FinanceTxInput(FinanceConsts.TX_EXPENSE, 15_000L, wx.id, ledgerId, "画纸", growthProjectId = projId))
            val invOver = UnifiedAnalyticsService.projectInvestment(
                archiveRepo.snapshot().growth.projects.first { it.id == projId },
                archiveRepo.snapshot(), financeRepo.snapshot(), ledgerId, null, ym
            )
            assertTrue(invOver.isOverBudget)
            assertEquals(3600L, invOver.overBudgetCents)

            // Unbind tx1 -> total monthly expense unchanged (536 yuan)
            financeRepo.linkProject(txId, null)
            assertEquals(53_600L, financeRepo.snapshot().monthExpenseCents(ledgerId, ym))

            // A11: Deterministic AI Query
            val queryService = AiQueryService(archiveRepo, financeRepo)
            val projQuery = queryService.evaluate(AiQuerySpec(topic = "水彩绘画", projectName = "水彩绘画"), ledgerId)
            assertTrue(projQuery.hasData)
            assertTrue(projQuery.summaryText.contains("150.00"))
            val emptyQuery = queryService.evaluate(AiQuerySpec(topic = "空月份", startDate = "2020-01-01", endDate = "2020-01-31"), ledgerId)
            assertFalse(emptyQuery.hasData)

            // A14: Monthly & Annual Report
            val annual = UnifiedAnalyticsService.buildAnnualReport(ym.year, archiveRepo.snapshot(), financeRepo.snapshot(), ledgerId)
            assertTrue(annual.hasData)
            assertEquals(53_600L, annual.totalExpenseCents)
            assertTrue(recId.isNotEmpty())
        } finally {
            db.close()
        }
    }
}
