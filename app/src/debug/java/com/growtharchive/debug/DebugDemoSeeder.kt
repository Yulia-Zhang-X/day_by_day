package com.growtharchive.debug

import androidx.room.withTransaction
import com.growtharchive.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Debug-only in-app seeder so QA engineers can repopulate demo records anytime. */
object DebugDemoSeeder {
    const val available: Boolean = true

    suspend fun resetAndSeed(db: ArchiveDatabase) = withContext(Dispatchers.IO) {
        val dao = db.dao()
        val fDao = db.financeDao()
        val today = LocalDate.now()
        val ym = YearMonth.from(today).toString()
        val prevM = today.withDayOfMonth(1).minusDays(1)
        val prev2M = prevM.withDayOfMonth(1).minusDays(1)
        val zone = ZoneId.systemDefault().id
        val nowMs = System.currentTimeMillis()

        fun epochMs(d: LocalDate, hour: Int, min: Int = 0): Long =
            d.atTime(hour, min).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        db.clearAllTables()
        db.withTransaction {
            val gCats = listOf(
                Triple("gc_study", "学习", 0xFF4E79A7L),
                Triple("gc_paint", "绘画", 0xFFE09B66L),
                Triple("gc_read", "阅读", 0xFF9278ABL),
                Triple("gc_sport", "运动", 0xFF659A8AL),
                Triple("gc_calli", "练字", 0xFFC48191L),
                Triple("gc_life", "生活", 0xFF87929CL)
            )
            gCats.forEachIndexed { i, (cid, name, color) ->
                dao.insert(Category(id = cid, name = name, color = color, sortOrder = i, createdAt = nowMs, updatedAt = nowMs))
            }

            listOf(
                Project("proj_paint", "gc_paint", "水彩绘画", "水彩风景、材料与作品集积累", 0),
                Project("proj_study", "gc_study", "Java 专业学习", "系统架构、集合并发与源码练习", 1),
                Project("proj_calli", "gc_calli", "行楷练习", "每日字帖临摹与结构专项", 2),
                Project("proj_eng", "gc_study", "英语学习", "词汇阅读与听力精听", 3),
                Project("proj_sport", "gc_sport", "运动健身", "跑步、力量训练与体能保持", 4)
            ).forEach { dao.insert(it) }

            dao.insert(Metric("m_paint_dur", "proj_paint", "练习时长", "duration", "h", "UP", "SUM", "0", "60", 30, true))
            dao.insert(Metric("m_paint_cnt", "proj_paint", "绘画作品", "count", "幅", "UP", "SUM", "0", "15", 30, true))
            dao.insert(Metric("m_study_dur", "proj_study", "专业学习时长", "duration", "h", "UP", "SUM", "0", "80", 30, true))

            suspend fun addRecord(
                rid: String,
                title: String,
                body: String,
                d: LocalDate,
                hour: Int,
                cid: String,
                durSec: Long,
                projId: String? = null,
                obsVal: String? = null
            ) {
                val ts = epochMs(d, hour)
                dao.insert(
                    Record(
                        id = rid,
                        kind = "图文记录",
                        title = title,
                        body = body,
                        localDate = d.toString(),
                        zoneId = zone,
                        categoryId = cid,
                        galleryIncluded = false,
                        reviewIncluded = true,
                        revision = 1,
                        createdAt = ts,
                        updatedAt = ts
                    )
                )
                if (durSec > 0L) {
                    val eid = "eff_$rid"
                    dao.insert(
                        Effort(
                            id = eid,
                            recordId = rid,
                            categoryId = cid,
                            localDate = d.toString(),
                            zoneId = zone,
                            durationSec = durSec,
                            startUtc = ts,
                            endUtc = ts + durSec * 1000L,
                            createdAt = ts,
                            updatedAt = ts
                        )
                    )
                    if (projId != null) dao.insert(EffortProject(eid, projId))
                }
                if (projId != null) dao.insert(RecordProject(rid, projId))
                if (obsVal != null && projId == "proj_paint") {
                    dao.insert(MetricObservation("obs_$rid", "m_paint_cnt", rid, ts, d.toString(), obsVal))
                }
            }

            addRecord("r_today_1", "Java 集合与并发学习", "梳理 HashMap 扩容与 ConcurrentHashMap 锁分段机制。", today, 9, "gc_study", 7200, "proj_study")
            addRecord("r_today_2", "行楷上下结构专项", "临摹硬笔行楷字帖 3 页，重点练重心对齐。", today, 14, "gc_calli", 1800, "proj_calli")
            addRecord("r_today_3", "水彩风景写生 · 晴光", "尝试湿画法过渡天空与远山层次，完成一幅 16K 小品。", today, 17, "gc_paint", 5400, "proj_paint", "1")
            listOf(1, 3, 5, 7, 9, 11, 13).forEachIndexed { idx, offset ->
                addRecord("r_paint_$idx", "水彩练习 #${idx + 1}", "色彩叠涂与水分控制练习。", today.minusDays(offset.toLong()), 19, "gc_paint", 3 * 3600L, "proj_paint", "1")
            }
            listOf(1, 2, 4, 6, 8, 10, 12).forEachIndexed { idx, offset ->
                addRecord("r_study_$idx", "架构与算法复盘 #${idx + 1}", "整理分布式缓存与索引优化笔记。", today.minusDays(offset.toLong()), 20, "gc_study", 4 * 3600L, "proj_study")
            }
            listOf(2, 5, 9, 14).forEachIndexed { idx, offset ->
                addRecord("r_eng_$idx", "英语精读与听力 #${idx + 1}", "外刊精读一篇 + 影子跟读 30 分钟。", today.minusDays(offset.toLong()), 8, "gc_study", 2 * 3600L, "proj_eng")
            }
            listOf(1, 4, 7, 10).forEachIndexed { idx, offset ->
                addRecord("r_sport_$idx", "傍晚慢跑 5 公里", "配速 5'40''，心率稳定在有氧区间。", today.minusDays(offset.toLong()), 18, "gc_sport", 2700L, "proj_sport")
            }
            listOf(prevM.withDayOfMonth(10), prevM.withDayOfMonth(20), prev2M.withDayOfMonth(12), prev2M.withDayOfMonth(22)).forEachIndexed { idx, d ->
                addRecord("r_hist_$idx", "上阶段沉淀记录 ${idx + 1}", "持续积累时间与作品。", d, 15, if (idx % 2 == 0) "gc_paint" else "gc_study", 5 * 3600L, if (idx % 2 == 0) "proj_paint" else "proj_study")
            }

            dao.insert(Goal("g_10k", "一万小时", "INDEPENDENT", 36_000_000L, 0, null))
            listOf("gc_study", "gc_paint", "gc_calli").forEach { dao.insert(GoalCategory("g_10k", it)) }

            dao.insert(Journal("j_today", "日记", "今日学习与创作复盘", today.toString(), zone, "SAVED", revision = 1, scope = "日", updatedAt = epochMs(today, 21)))
            dao.insert(JournalBlock("jb_today_1", "j_today", "text", 0, "今天保持了比较稳定的节奏：上午学 Java 集合，下午练字半小时并画完一幅水彩小品。买颜料花了 68 元，控制在画材预算内。"))

            dao.saveHealth(
                HealthEntry(
                    today.toString(),
                    "Sleep",
                    JSONObject(mapOf("入睡" to "${today.minusDays(1)}T23:15", "起床" to "${today}T06:55", "时长（分钟）" to "460", "质量" to "4", "zone" to zone)).toString()
                )
            )
            dao.saveHealth(HealthEntry(today.toString(), "Mood", JSONObject(mapOf("等级" to "4")).toString()))
            dao.saveHealth(HealthEntry(today.toString(), "Water", JSONObject(mapOf("饮水量（ml）" to "1400")).toString()))

            val ledgerId = FinanceConsts.DEFAULT_LEDGER_ID
            fDao.insert(FinanceLedger(ledgerId, "我的账本", "日常收支与成长投入", createdAt = nowMs, updatedAt = nowMs))

            val expCats = listOf("餐饮", "水果", "零食", "饮品", "购物", "交通", "住房", "娱乐", "学习", "医疗", "日用品", "通讯", "人情", "其他")
            val incCats = listOf("工资", "奖金", "兼职", "红包", "理财", "退款", "其他")
            val expId = mutableMapOf<String, String>()
            val incId = mutableMapOf<String, String>()
            expCats.forEachIndexed { i, name ->
                val cid = "fc_exp_$i"
                expId[name] = cid
                fDao.insert(FinanceCategory(cid, ledgerId, name, FinanceConsts.TX_EXPENSE, sortOrder = i, isPreset = true, createdAt = nowMs, updatedAt = nowMs))
            }
            incCats.forEachIndexed { i, name ->
                val cid = "fc_inc_$i"
                incId[name] = cid
                fDao.insert(FinanceCategory(cid, ledgerId, name, FinanceConsts.TX_INCOME, sortOrder = i, isPreset = true, createdAt = nowMs, updatedAt = nowMs))
            }

            val accInit = mapOf(
                "acc_wx" to Triple("微信", "wechat", 285000L to true),
                "acc_ali" to Triple("支付宝", "alipay", 420000L to false),
                "acc_bank" to Triple("银行卡", "bank", 1850000L to false),
                "acc_cash" to Triple("现金", "cash", 50000L to false),
                "acc_other" to Triple("其他", "other", 0L to false)
            )
            val accBal = accInit.mapValues { it.value.third.first }.toMutableMap()
            val txList = mutableListOf<FinanceTx>()

            fun addTx(tid: String, type: Int, cents: Long, acc: String, cat: String?, note: String, d: LocalDate, hour: Int, projId: String? = null, toAcc: String? = null) {
                val ms = epochMs(d, hour, 15)
                txList += FinanceTx(
                    id = tid,
                    ledgerId = ledgerId,
                    type = type,
                    amountCents = cents,
                    categoryId = cat,
                    accountId = acc,
                    toAccountId = toAcc,
                    note = note,
                    occurredAtMillis = ms,
                    localDate = d.toString(),
                    source = FinanceConsts.SOURCE_MANUAL,
                    growthProjectId = projId,
                    createdAt = ms,
                    updatedAt = ms
                )
                when (type) {
                    FinanceConsts.TX_EXPENSE -> accBal[acc] = (accBal[acc] ?: 0L) - cents
                    FinanceConsts.TX_INCOME -> accBal[acc] = (accBal[acc] ?: 0L) + cents
                    FinanceConsts.TX_TRANSFER -> if (toAcc != null) {
                        accBal[acc] = (accBal[acc] ?: 0L) - cents
                        accBal[toAcc] = (accBal[toAcc] ?: 0L) + cents
                    }
                }
            }

            addTx("tx_t1", FinanceConsts.TX_EXPENSE, 2500L, "acc_wx", expId["餐饮"], "午餐 · 食堂简餐", today, 12)
            addTx("tx_t2", FinanceConsts.TX_EXPENSE, 6800L, "acc_wx", expId["学习"], "水彩颜料补充装", today, 15, projId = "proj_paint")
            addTx("tx_t3", FinanceConsts.TX_EXPENSE, 600L, "acc_ali", expId["交通"], "地铁通勤", today, 18)

            addTx("tx_m1", FinanceConsts.TX_INCOME, 1200000L, "acc_bank", incId["工资"], "本月工资到账", if (today.dayOfMonth >= 5) today.withDayOfMonth(5) else today, 10)
            addTx("tx_m2", FinanceConsts.TX_EXPENSE, 31800L, "acc_ali", expId["学习"], "获多福水彩纸 & 松鼠毛画笔", today.minusDays(4), 16, projId = "proj_paint")
            addTx("tx_m3", FinanceConsts.TX_EXPENSE, 12800L, "acc_ali", expId["学习"], "Java 并发编程实战书籍", today.minusDays(3), 14, projId = "proj_study")
            addTx("tx_m4", FinanceConsts.TX_EXPENSE, 5600L, "acc_wx", expId["学习"], "行楷字帖与练字笔芯", today.minusDays(6), 11, projId = "proj_calli")
            addTx("tx_m5", FinanceConsts.TX_EXPENSE, 3900L, "acc_wx", expId["学习"], "英语词典月度会员", today.minusDays(7), 9, projId = "proj_eng")
            addTx("tx_m6", FinanceConsts.TX_EXPENSE, 18500L, "acc_wx", expId["餐饮"], "周末朋友聚餐", today.minusDays(2), 19)
            addTx("tx_m7", FinanceConsts.TX_EXPENSE, 4200L, "acc_wx", expId["水果"], "车厘子与苹果", today.minusDays(1), 17)
            addTx("tx_m8", FinanceConsts.TX_TRANSFER, 100000L, "acc_bank", null, "银行卡转入微信零钱", today.minusDays(5), 9, toAcc = "acc_wx")

            addTx("tx_p1", FinanceConsts.TX_EXPENSE, 152000L, "acc_ali", expId["住房"], "上月房租水电", prevM.withDayOfMonth(10), 10)
            addTx("tx_p2", FinanceConsts.TX_EXPENSE, 24000L, "acc_wx", expId["学习"], "水彩课程订阅", prevM.withDayOfMonth(15), 14, projId = "proj_paint")
            addTx("tx_p3", FinanceConsts.TX_EXPENSE, 138000L, "acc_ali", expId["餐饮"], "前月日常餐饮汇总", prev2M.withDayOfMonth(18), 12)

            accInit.forEach { (aid, info) ->
                val (name, type, initPair) = info
                fDao.insert(
                    FinanceAccount(
                        id = aid,
                        ledgerId = ledgerId,
                        name = name,
                        type = type,
                        initialBalanceCents = initPair.first,
                        balanceCents = accBal[aid] ?: initPair.first,
                        iconName = type,
                        isDefaultExpense = initPair.second,
                        createdAt = nowMs,
                        updatedAt = nowMs
                    )
                )
            }
            txList.forEach { fDao.insert(it) }

            fDao.insert(FinanceBudget("b_total", ledgerId, null, null, ym, 250000L, nowMs, nowMs))
            fDao.insert(FinanceBudget("b_paint", ledgerId, null, "proj_paint", ym, 50000L, nowMs, nowMs))
            fDao.insert(FinanceBudget("b_food", ledgerId, expId["餐饮"], null, ym, 80000L, nowMs, nowMs))

            fDao.insert(SavingsGoal("sg_1", ledgerId, "旅行基金", 500000L, 185000L, nowMs, nowMs))
            fDao.insert(SavingsGoal("sg_2", ledgerId, "换新相机", 650000L, 320000L, nowMs, nowMs))

            val nextM = today.withDayOfMonth(1).plusMonths(1)
            fDao.insert(RecurringTx("rec_1", ledgerId, FinanceConsts.TX_EXPENSE, 150000L, expId["住房"], "acc_ali", note = "每月房租", recurrenceRule = "monthly", nextOccurrenceMillis = epochMs(nextM, 9), createdAt = nowMs, updatedAt = nowMs))

            listOf(
                AiAgent("preset_flatterer", "谄媚大臣", "assets/pets/cat_00.png", "古风、幽默、极其恭敬，称呼用户为陛下，说话略带戏剧性。", "古风、幽默、极其恭敬，称呼用户为陛下，说话略带戏剧性。", isPreset = true, isDefault = true, sortOrder = 0, createdAt = nowMs, updatedAt = nowMs),
                AiAgent("preset_official", "理智文官", "assets/pets/penguin_00.png", "理性、冷静、专业、注重效率，擅长财务与成长分析，表达简洁准确。", "理性、冷静、专业、注重效率，擅长财务与成长分析，表达简洁准确。", isPreset = true, isDefault = false, sortOrder = 1, createdAt = nowMs, updatedAt = nowMs),
                AiAgent("preset_princess", "傲娇皇妹", "assets/pets/rabbit_00.png", "活泼、傲娇、略带毒舌但关心用户，对话自然有个性。", "活泼、傲娇、略带毒舌但关心用户，对话自然有个性。", isPreset = true, isDefault = false, sortOrder = 2, createdAt = nowMs, updatedAt = nowMs)
            ).forEach { fDao.insert(it) }

            fDao.insert(ChatSession("sess_demo", "preset_flatterer", "今日成长与记账", "{}", nowMs, nowMs, nowMs))
            fDao.insert(ChatMessage("msg_1", "sess_demo", "user", "今天练字半小时，学了两个小时 Java，画了一小时水彩，买颜料花了68元，午饭花了25元。", status = "done", createdAt = nowMs - 60_000L))
            fDao.insert(ChatMessage("msg_2", "sess_demo", "assistant", "启禀陛下，已将今日 3 项成长与 2 笔支出稳妥记入「日积」账簿，水彩颜料已为您关联至「水彩绘画」档案！", status = "done", createdAt = nowMs - 30_000L))
        }
    }
}
