package com.growtharchive.data

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipInputStream

enum class WechatDirection { EXPENSE, INCOME, NEUTRAL }

data class WechatBillRow(
    val lineNo: Int,
    val timeMillis: Long,
    val type: String,
    val counterparty: String,
    val product: String,
    val direction: WechatDirection,
    val amountCents: Long,
    val paymentMethod: String,
    val status: String,
    val tradeNo: String,
    val merchantNo: String,
    val note: String
) {
    val isNeutral: Boolean get() = direction == WechatDirection.NEUTRAL
    val isIncome: Boolean get() = direction == WechatDirection.INCOME
    val isClosed: Boolean
        get() = status.contains("已关闭") || status.contains("交易关闭") ||
            status.contains("关闭") || status.contains("已撤销") || status.contains("失败")
    val operationId: String
        get() = if (tradeNo.isNotEmpty()) "wechat-$tradeNo" else "wechat-$lineNo-$timeMillis"
    val searchText: String get() = "$type $counterparty $product $note"
}

data class WechatImportCandidate(
    val row: WechatBillRow,
    val txType: Int,
    val accountName: String,
    val toAccountName: String? = null,
    val categoryName: String? = null,
    val duplicate: Boolean,
    val selected: Boolean
)

data class WechatImportPlan(
    val ledgerId: String,
    val items: List<WechatImportCandidate>,
    val warnings: List<String>,
    val headerLine: Int,
    val totalLines: Int
)

data class WechatImportResult(
    val accountsCreated: Int,
    val categoriesCreated: Int,
    val transactionsImported: Int,
    val skippedDuplicates: Int,
    val warnings: List<String>
)

object WeChatBillParser {
    fun decodeFile(fileName: String, bytes: ByteArray): String {
        val lower = fileName.lowercase()
        if (lower.endsWith(".xls") && !lower.endsWith(".xlsx")) {
            throw IllegalArgumentException("暂不支持旧版 .xls 二进制格式，请在 Excel/WPS 中另存为 .xlsx 或 .csv 后导入")
        }
        return if (lower.endsWith(".xlsx") || lower.endsWith(".xlsm")) {
            decodeXlsx(bytes)
        } else {
            decodeBytes(bytes)
        }
    }

    fun decodeBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val body = if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) bytes.copyOfRange(3, bytes.size) else bytes

        val utf8Candidate = runCatching {
            val dec = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            dec.decode(ByteBuffer.wrap(body)).toString()
        }.getOrNull()

        val gbkCandidate = runCatching {
            val gbk = Charset.forName("GB18030")
            val dec = gbk.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            dec.decode(ByteBuffer.wrap(body)).toString()
        }.getOrNull()

        fun looksRight(s: String) = s.contains("交易时间") && s.contains("金额")
        if (utf8Candidate != null && looksRight(utf8Candidate)) return utf8Candidate
        if (gbkCandidate != null && looksRight(gbkCandidate)) return gbkCandidate
        if (utf8Candidate != null && gbkCandidate == null) return utf8Candidate
        if (gbkCandidate != null && utf8Candidate == null) return gbkCandidate
        if (utf8Candidate != null && gbkCandidate != null) {
            val utfCjk = utf8Candidate.count { it in '\u4E00'..'\u9FFF' }
            val gbkCjk = gbkCandidate.count { it in '\u4E00'..'\u9FFF' }
            return if (gbkCjk > utfCjk) gbkCandidate else utf8Candidate
        }
        return String(body, Charsets.UTF_8)
    }

    fun decodeXlsx(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        var sharedXml: String? = null
        var workbookXml: String? = null
        var sheetXml: String? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = entry.name.replace('\\', '/')
                    when {
                        name == "xl/sharedStrings.xml" -> sharedXml = String(zis.readBytes(), Charsets.UTF_8)
                        name == "xl/workbook.xml" -> workbookXml = String(zis.readBytes(), Charsets.UTF_8)
                        sheetXml == null && Regex("^xl/worksheets/sheet\\d+\\.xml$").matches(name) -> {
                            sheetXml = String(zis.readBytes(), Charsets.UTF_8)
                        }
                    }
                }
                entry = zis.nextEntry
            }
        }
        val xml = sheetXml ?: throw IllegalArgumentException("XLSX 中未找到工作表 sheet1.xml")
        val sharedStrings = sharedXml?.let { sXml ->
            Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(sXml).map { m ->
                xmlDecode(allTexts(m.groupValues[1]))
            }.toList()
        }.orEmpty()
        val date1904 = workbookXml?.let {
            Regex("""date1904\s*=\s*"(?:1|true)"""", RegexOption.IGNORE_CASE).containsMatchIn(it)
        } ?: false

        val rows = mutableListOf<MutableList<String>>()
        val rowReg = Regex("<row\\b([^>]*)>(.*?)</row>", RegexOption.DOT_MATCHES_ALL)
        val cellReg = Regex("<c\\b([^>]*)>(.*?)</c>", RegexOption.DOT_MATCHES_ALL)
        for (rm in rowReg.findAll(xml)) {
            val rowNum = attr(rm.groupValues[1], "r").toIntOrNull() ?: (rows.size + 1)
            while (rows.size < rowNum - 1) rows.add(mutableListOf())
            val cells = mutableListOf<String>()
            for (cm in cellReg.findAll(rm.groupValues[2])) {
                val cAttrs = cm.groupValues[1]
                val col = columnIndex(attr(cAttrs, "r"))
                val value = cellValue(cAttrs, cm.groupValues[2], sharedStrings)
                while (cells.size < col) cells.add("")
                if (cells.size == col) cells.add(value) else cells[col] = value
            }
            rows.add(cells)
        }

        val headerIndex = findHeaderRow(rows)
        if (headerIndex >= 0) {
            val timeIdx = rows[headerIndex].map { normalizeHeader(it) }
                .indexOfFirst { it == "交易时间" || it == "交易日期" }
            if (timeIdx >= 0) {
                val epoch = if (date1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)
                for (i in (headerIndex + 1) until rows.size) {
                    val row = rows[i]
                    if (timeIdx >= row.size) continue
                    val serial = row[timeIdx].trim().toDoubleOrNull() ?: continue
                    if (serial < 20000 || serial > 80000) continue
                    val ms = (serial * 24.0 * 60.0 * 60.0 * 1000.0).toLong()
                    val dt = epoch.plusNanos(ms * 1_000_000L)
                    row[timeIdx] = "%04d-%02d-%02d %02d:%02d:%02d".format(
                        dt.year, dt.monthValue, dt.dayOfMonth, dt.hour, dt.minute, dt.second
                    )
                }
            }
        }
        return rows.joinToString("\n") { r -> r.joinToString(",") { csvCell(it) } }
    }

    fun parseCsv(content: String): Pair<List<WechatBillRow>, List<String>> {
        val warnings = mutableListOf<String>()
        val rows = parseCsvRows(content)
        require(rows.isNotEmpty()) { "CSV 文件为空" }
        val headerIdx = findHeaderRow(rows)
        require(headerIdx >= 0) { "未找到微信账单表头（需包含「交易时间」和「金额」列）" }

        val header = rows[headerIdx].map { normalizeHeader(it) }
        fun col(vararg aliases: String): Int = aliases.firstNotNullOfOrNull { a ->
            header.indexOf(normalizeHeader(a)).takeIf { it >= 0 }
        } ?: -1

        val timeIdx = col("交易时间", "交易日期", "时间")
        val amountIdx = col("金额(元)", "金额", "金额元")
        require(timeIdx >= 0 && amountIdx >= 0) { "微信账单表头缺少「交易时间」或「金额」列" }
        val typeIdx = col("交易类型", "类型")
        val counterpartyIdx = col("交易对方", "对方")
        val productIdx = col("商品", "商品名称", "商品说明")
        val dirIdx = col("收支", "收/支", "收 支")
        val payIdx = col("支付方式", "付款方式")
        val statusIdx = col("当前状态", "交易状态", "状态")
        val tradeNoIdx = col("交易单号", "交易订单号", "交易号")
        val merchantNoIdx = col("商户单号", "商家订单号")
        val noteIdx = col("备注", "说明")

        val out = mutableListOf<WechatBillRow>()
        for (i in (headerIdx + 1) until rows.size) {
            val r = rows[i]
            if (r.isEmpty()) continue
            val first = r.first().trim()
            if (first.startsWith("----") || first.startsWith("微信支付账单") ||
                first.contains("笔记录") || first == "交易时间" ||
                (first.contains("合计") && r.size <= 3)
            ) continue

            fun cell(idx: Int) = if (idx in r.indices) r[idx].trim() else ""
            val timeMillis = parseWechatDateMillis(cell(timeIdx))
            val cents = parseYuanToCents(cell(amountIdx))
            if (timeMillis == null || cents == null || cents == 0L) {
                warnings.add("第 ${i + 1} 行日期或金额无效，已跳过")
                continue
            }
            val dir = when (cell(dirIdx).trim()) {
                "支出" -> WechatDirection.EXPENSE
                "收入" -> WechatDirection.INCOME
                else -> WechatDirection.NEUTRAL
            }
            out.add(
                WechatBillRow(
                    lineNo = i + 1,
                    timeMillis = timeMillis,
                    type = cell(typeIdx),
                    counterparty = cell(counterpartyIdx),
                    product = cell(productIdx),
                    direction = dir,
                    amountCents = kotlin.math.abs(cents),
                    paymentMethod = cell(payIdx),
                    status = cell(statusIdx),
                    tradeNo = cell(tradeNoIdx),
                    merchantNo = cell(merchantNoIdx),
                    note = cell(noteIdx)
                )
            )
        }
        return out to warnings
    }

    suspend fun buildPlan(
        repo: FinanceRepository,
        ledgerId: String,
        csvContent: String
    ): WechatImportPlan {
        val (rows, parseWarnings) = parseCsv(csvContent)
        val snap = repo.snapshot()
        val existingOps = snap.transactions
            .filter { it.ledgerId == ledgerId && !it.operationId.isNullOrBlank() }
            .mapNotNull { it.operationId }
            .toSet()

        val warnings = parseWarnings.toMutableList()
        var duplicateCount = 0
        val items = rows.map { row ->
            val duplicate = row.operationId in existingOps
            if (duplicate) duplicateCount++
            if (row.isNeutral) {
                val (fromAcc, toAcc) = guessTransferAccounts(row.type, row.paymentMethod)
                WechatImportCandidate(
                    row = row,
                    txType = FinanceConsts.TX_TRANSFER,
                    accountName = fromAcc,
                    toAccountName = toAcc,
                    categoryName = null,
                    duplicate = duplicate,
                    selected = false
                )
            } else {
                val txType = if (row.isIncome) FinanceConsts.TX_INCOME else FinanceConsts.TX_EXPENSE
                if (row.isClosed) warnings.add("第 ${row.lineNo} 行状态为「${row.status}」，默认不导入")
                WechatImportCandidate(
                    row = row,
                    txType = txType,
                    accountName = guessAccountName(row.paymentMethod),
                    categoryName = guessCategoryName(row.searchText, row.isIncome),
                    duplicate = duplicate,
                    selected = !duplicate && !row.isClosed
                )
            }
        }
        if (duplicateCount > 0) {
            warnings.add(0, "$duplicateCount 笔已导入过（按交易单号识别），默认跳过")
        }
        return WechatImportPlan(ledgerId, items, warnings, 1, rows.size)
    }

    suspend fun commitPlan(repo: FinanceRepository, plan: WechatImportPlan): WechatImportResult {
        var accountsCreated = 0
        var categoriesCreated = 0
        var skippedDuplicates = 0
        val snap = repo.snapshot()
        val accounts = snap.accounts.filter { it.ledgerId == plan.ledgerId }.associateBy { it.name }.toMutableMap()
        val categories = snap.categories.filter { it.ledgerId == plan.ledgerId }
            .associateBy { it.type to it.name }.toMutableMap()

        val inputs = mutableListOf<FinanceTxInput>()
        for (item in plan.items) {
            if (item.duplicate) {
                skippedDuplicates++
                continue
            }
            if (!item.selected || item.row.isClosed) continue
            val accId = accounts[item.accountName]?.id ?: run {
                val id = repo.createAccount(plan.ledgerId, item.accountName)
                accounts[item.accountName] = FinanceAccount(id = id, ledgerId = plan.ledgerId, name = item.accountName)
                accountsCreated++
                id
            }
            val toAccId = item.toAccountName?.let { toName ->
                accounts[toName]?.id ?: run {
                    val id = repo.createAccount(plan.ledgerId, toName)
                    accounts[toName] = FinanceAccount(id = id, ledgerId = plan.ledgerId, name = toName)
                    accountsCreated++
                    id
                }
            }
            val catId = if (item.txType == FinanceConsts.TX_TRANSFER) null else {
                val catName = item.categoryName ?: "其他"
                categories[item.txType to catName]?.id ?: run {
                    val id = repo.createCategory(plan.ledgerId, catName, item.txType)
                    categories[item.txType to catName] = FinanceCategory(
                        id = id, ledgerId = plan.ledgerId, name = catName, type = item.txType
                    )
                    categoriesCreated++
                    id
                }
            }
            val noteParts = listOf(item.row.type, item.row.counterparty, item.row.product, item.row.note)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            inputs.add(
                FinanceTxInput(
                    type = item.txType,
                    amountCents = item.row.amountCents,
                    accountId = accId,
                    toAccountId = toAccId,
                    ledgerId = plan.ledgerId,
                    categoryId = catId,
                    note = noteParts.joinToString(" · "),
                    occurredAtMillis = item.row.timeMillis,
                    source = FinanceConsts.SOURCE_WECHAT,
                    operationId = item.row.operationId
                )
            )
        }
        val ids = if (inputs.isEmpty()) emptyList() else repo.addBatch(inputs)
        return WechatImportResult(
            accountsCreated = accountsCreated,
            categoriesCreated = categoriesCreated,
            transactionsImported = ids.size,
            skippedDuplicates = skippedDuplicates,
            warnings = if (inputs.isEmpty()) listOf("没有勾选可导入的账单") else emptyList()
        )
    }

    private fun guessAccountName(paymentMethod: String): String {
        val p = paymentMethod.trim()
        return when {
            p.isEmpty() || p.contains("零钱") || p.contains("微信") -> "微信"
            p.contains("支付宝") -> "支付宝"
            p.contains("现金") -> "现金"
            p.contains("银行") || p.contains("储蓄卡") || p.contains("信用卡") -> "银行卡"
            else -> p.take(20)
        }
    }

    private fun guessTransferAccounts(type: String, paymentMethod: String): Pair<String, String> {
        val acc = guessAccountName(paymentMethod)
        return if (type.contains("提现")) "微信" to (if (acc == "微信") "银行卡" else acc)
        else (if (acc == "微信") "银行卡" else acc) to "微信"
    }

    internal fun guessCategoryName(text: String, isIncome: Boolean): String {
        if (isIncome) {
            return when {
                text.contains("工资") || text.contains("薪") -> "工资"
                text.contains("奖金") -> "奖金"
                text.contains("兼职") -> "兼职"
                text.contains("红包") -> "红包"
                text.contains("理财") || text.contains("利息") -> "理财"
                text.contains("退款") || text.contains("退回") -> "退款"
                else -> "其他"
            }
        }
        return guessExpenseCategory(text)
    }

    internal fun guessExpenseCategory(text: String): String {
        return when {
            listOf("美团", "饿了么", "餐", "饭", "面", "粉", "麦当劳", "肯德基", "食堂").any { text.contains(it) } -> "餐饮"
            listOf("水果", "苹果", "西瓜", "葡萄", "橙", "果切").any { text.contains(it) } -> "水果"
            listOf("奶茶", "咖啡", "瑞幸", "星巴克", "蜜雪", "饮", "茶").any { text.contains(it) } -> "饮品"
            listOf("零食", "面包", "蛋糕", "甜品").any { text.contains(it) } -> "零食"
            listOf("滴滴", "打车", "地铁", "公交", "高铁", "火车", "加油", "停车").any { text.contains(it) } -> "交通"
            listOf("房租", "水电", "物业", "燃气", "电费", "水费").any { text.contains(it) } -> "住房"
            listOf("书", "课程", "颜料", "画笔", "字帖", "文具", "培训").any { text.contains(it) } -> "学习"
            listOf("药", "医院", "体检", "诊所", "挂号").any { text.contains(it) } -> "医疗"
            listOf("话费", "流量", "宽带", "充值").any { text.contains(it) } -> "通讯"
            listOf("超市", "便利店", "日用", "纸巾", "洗护").any { text.contains(it) } -> "日用品"
            listOf("淘宝", "京东", "拼多多", "服饰", "鞋").any { text.contains(it) } -> "购物"
            listOf("电影", "游戏", "门票", "旅游").any { text.contains(it) } -> "娱乐"
            listOf("红包", "转账").any { text.contains(it) } -> "人情"
            else -> "其他"
        }
    }

    private fun parseWechatDateMillis(raw: String): Long? {
        val s = raw.trim()
        val m = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})[ T]?(\d{1,2}):(\d{1,2})(?::(\d{1,2}))?""")
            .find(s) ?: return null
        return runCatching {
            val dt = LocalDateTime.of(
                m.groupValues[1].toInt(),
                m.groupValues[2].toInt(),
                m.groupValues[3].toInt(),
                m.groupValues[4].toInt(),
                m.groupValues[5].toInt(),
                m.groupValues[6].ifEmpty { "0" }.toInt()
            )
            dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }

    private fun parseCsvRows(content: String): List<List<String>> {
        val rows = mutableListOf<MutableList<String>>()
        var row = mutableListOf<String>()
        val buf = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < content.length) {
            val ch = content[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < content.length && content[i + 1] == '"') {
                        buf.append('"')
                        i++
                    } else inQuotes = false
                } else buf.append(ch)
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> { row.add(buf.toString()); buf.setLength(0) }
                    '\n' -> {
                        row.add(buf.toString().replace("\r", ""))
                        buf.setLength(0)
                        rows.add(row)
                        row = mutableListOf()
                    }
                    else -> buf.append(ch)
                }
            }
            i++
        }
        if (buf.isNotEmpty() || row.isNotEmpty()) {
            row.add(buf.toString().replace("\r", ""))
            rows.add(row)
        }
        while (rows.isNotEmpty() && rows.last().all { it.isBlank() }) rows.removeAt(rows.lastIndex)
        return rows
    }

    private fun findHeaderRow(rows: List<List<String>>): Int {
        val limit = minOf(rows.size, 100)
        for (i in 0 until limit) {
            val cells = rows[i].map { normalizeHeader(it) }
            if (cells.any { it.contains("交易时间") } && cells.any { it.startsWith("金额") }) return i
        }
        return -1
    }

    private fun normalizeHeader(v: String): String =
        v.replace("\uFEFF", "").trim().replace('（', '(').replace('）', ')').replace(" ", "")

    private fun allTexts(xml: String): String =
        Regex("<t(?:\\s[^>]*)?>(.*?)</t>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).joinToString("") { it.groupValues[1] }

    private fun attr(attrs: String, name: String): String =
        Regex("""(?:^|\s)$name="([^"]*)"""").find(attrs)?.groupValues?.get(1) ?: ""

    private fun columnIndex(cellRef: String): Int {
        val letters = Regex("^([A-Za-z]+)").find(cellRef.trim())?.groupValues?.get(1) ?: return 0
        var idx = 0
        for (c in letters.uppercase()) idx = idx * 26 + (c.code - 64)
        return (idx - 1).coerceAtLeast(0)
    }

    private fun cellValue(attrs: String, inner: String, sharedStrings: List<String>): String {
        val t = attr(attrs, "t")
        if (t == "inlineStr") return xmlDecode(allTexts(inner))
        val raw = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)
            .find(inner)?.groupValues?.get(1)?.trim() ?: return ""
        return when (t) {
            "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
            "b" -> if (raw == "1") "TRUE" else "FALSE"
            else -> xmlDecode(raw)
        }
    }

    private fun xmlDecode(text: String): String =
        Regex("&(?:#x([0-9a-fA-F]+)|#(\\d+)|amp|lt|gt|quot|apos);").replace(text) { m ->
            val hex = m.groupValues[1]
            val dec = m.groupValues[2]
            when {
                hex.isNotEmpty() -> hex.toInt(16).toChar().toString()
                dec.isNotEmpty() -> dec.toInt().toChar().toString()
                m.value == "&amp;" -> "&"
                m.value == "&lt;" -> "<"
                m.value == "&gt;" -> ">"
                m.value == "&quot;" -> "\""
                m.value == "&apos;" -> "'"
                else -> m.value
            }
        }

    private fun csvCell(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"${v.replace("\"", "\"\"")}\"" else v
}
