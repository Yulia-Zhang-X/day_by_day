package com.growtharchive.ai

import com.growtharchive.data.*
import kotlin.math.roundToInt

private val hardSeparator = Regex("""[，,、；;。\n]+""")
private val spaceSeparator = Regex("""(?<=\d|元|块钱|块|分钟|min)\s+(?!(?:元|块钱|块|小时|分钟|分|h|MIN|min|的))(?=[\p{L}])""")
private val fillerConnector = Regex("""^(?:然后|接着|顺便|还有|以及|并且|又|再|刚刚?|刚才)\s*""")
private val dayOrPeriodPrefix = Regex(
    """^(?:(大前天|前天|昨日|昨天|今天|今日|昨晚|今早|今晚|前晚)\s*)?(凌晨|早上|早间|上午|中午|下午|傍晚|晚上|夜里|夜晚)?\s*"""
)
private val notRecord = Regex("""[?？]|多少|怎么|如何|为什么|是不是|要不要|有没有|能不能|查询|统计|分析|建议|计划|预算|余额|转账|还款|报销|取消|删除|修改|不要|没买|明天|上周|上月|体重|血压|心率|喝水|睡眠|步数|共计|合计|假如|如果|打算|预计|别记|不要记|没花|不记|撤销|还剩|查一下|帮我查|之前的对话|根据|帮我整理""")

private const val CN_NUM = """(?:[一二两三四五六七八九]?十[一二三四五六七八九]?|[一二两三四五六七八九])"""
private const val DURATION_EXPR =
    """半个?小时|(?:\d{1,4}(?:\.\d{1,2})?|$CN_NUM)\s*(?:(?:个?小时|h)(?:半|\s*(?:\d{1,2}|$CN_NUM)分(?:钟)?)?|分钟|min|分)"""

private val duration = Regex(
    """(.+?)(?:用了|持续了?|了)?\s*($DURATION_EXPR)\s*([\p{L} ]*)""",
    RegexOption.IGNORE_CASE
)
private val durationFirst = Regex(
    """($DURATION_EXPR)\s*(?:的)?\s*([\p{L}][\p{L} ]*)""",
    RegexOption.IGNORE_CASE
)
private val amount = Regex(
    """((?:\d{1,3}[个只条张支本双件份碗杯瓶盒袋包斤克次趟]\s*)?[\p{L}][\p{L} .·&_]{0,27}?)\s*[:：]?\s*(花了|花费|花|支出|消费|付了|收入|到账|收了)?\s*([¥￥]?)(\d{1,8}(?:\.\d{1,2})?)\s*(元|块钱|块)?"""
)
private val verbFirstAmount = Regex(
    """^(花了|花费|花|支出|消费|付了)\s*([¥￥]?)(\d{1,8}(?:\.\d{1,2})?)\s*(元|块钱|块)?\s*(?:去|吃|喝|的)?\s*((?:\d{1,3}[个只条张支本双件份碗杯瓶盒袋包斤克次趟]\s*)?[\p{L}][\p{L} .·&_]{0,27})$"""
)
private val onlyAmount = Regex("""[¥￥]?\d{1,8}(?:\.\d{1,2})?(?:元|块钱|块)?""")
private val incomePrefix = Regex("""^(收入|收到|收款|入账|赚了|到账)[:：\s]*""")
private val expensePrefix = Regex("""^(记一笔|记账|支出|消费|花了|花|付了|买了|买)[:：\s]*""")
private val notePrefix = Regex("""^(记录一下|记录|记一下|随记|记事)[:：\s]*""")
private val meal = Regex("""(?:餐|饭|面|粉|粥|包子|饺子|馄饨|食堂|外卖|夜宵|火锅|烧烤|麻辣烫|汉堡|炸鸡)$""")
private val drink = Regex("""(?:果汁|可乐|矿泉水|牛奶|茶|咖啡)$""")
private val tokenHint = Regex("""[\d一二两三四五六七八九十半]""")

// A mixed message is handled locally only when every clause is understood.
internal fun FinanceSnapshot.quickRecords(text: String, ledgerId: String, growth: Snapshot): List<AiPendingDraft>? {
    if (text.length > 512 || notRecord.containsMatchIn(text)) return null
    val parts = splitClauses(text.trimEnd('。', '！', '!', '.', ' '))
    if (parts.isEmpty() || parts.size > 20) return null
    var carriedDay = ""
    val now = System.currentTimeMillis()
    return parts.map { raw ->
        var part = raw.replaceFirst(fillerConnector, "").trim()
        var period = ""
        dayOrPeriodPrefix.find(part)?.let { match ->
            if (match.value.isNotEmpty()) {
                val d = match.groupValues[1]
                val p = match.groupValues[2]
                when (d) {
                    "昨晚" -> { carriedDay = "昨天"; period = "晚上" }
                    "前晚" -> { carriedDay = "前天"; period = "晚上" }
                    "今早" -> { carriedDay = "今天"; period = "早上" }
                    "今晚" -> { carriedDay = "今天"; period = "晚上" }
                    else -> {
                        if (d.isNotEmpty()) carriedDay = d
                        if (p.isNotEmpty()) period = p
                    }
                }
                part = part.removePrefix(match.value).replaceFirst(fillerConnector, "").trim()
            }
        }
        val time = AiTimeResolver.resolve(carriedDay + period, now)
        val timed = duration.matchEntire(part)
        val leadTimed = if (timed == null) durationFirst.matchEntire(part) else null
        val note = notePrefix.find(part)
        when {
            timed != null -> {
                val tail = timed.groupValues[3].trim().removePrefix("的").trim()
                val title = (timed.groupValues[1].trim() + tail).trim()
                if (title.isEmpty() || title.any(Char::isDigit)) return null
                val minutes = parseMinutes(timed.groupValues[2]) ?: return null
                growthDraft(title, minutes, time, growth) ?: return null
            }
            leadTimed != null -> {
                val title = leadTimed.groupValues[2].trim()
                if (title.isEmpty() || title.any(Char::isDigit)) return null
                val minutes = parseMinutes(leadTimed.groupValues[1]) ?: return null
                growthDraft(title, minutes, time, growth) ?: return null
            }
            note != null -> {
                val title = part.replaceFirst(notePrefix, "").trim()
                if (title.isEmpty()) return null
                growthDraft(title, 0, time, growth) ?: return null
            }
            else -> moneyOrMinutes(part, time, ledgerId, growth) ?: return null
        }
    }
}

private fun splitClauses(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    val result = mutableListOf<String>()
    for (segment in text.split(hardSeparator)) {
        val trimmed = segment.trim()
        if (trimmed.isEmpty()) continue
        val sub = trimmed.split(spaceSeparator).map { it.trim() }.filter { it.isNotEmpty() }
        if (sub.size > 1 && sub.all { tokenHint.containsMatchIn(it) || notePrefix.containsMatchIn(it) }) {
            result.addAll(sub)
        } else {
            result.add(trimmed)
        }
    }
    return result
}

private fun parseChineseNumber(raw: String): Double? {
    val clean = raw.replace("两", "二").replace("零", "〇")
    clean.toDoubleOrNull()?.let { return it }
    val numerals = "〇一二三四五六七八九"
    if (clean.isEmpty()) return null
    if ('十' in clean) {
        val tens = if (clean.startsWith("十")) 1 else numerals.indexOf(clean.first())
        val ones = if (clean.endsWith("十")) 0 else numerals.indexOf(clean.last())
        if (tens < 0 || ones < 0) return null
        return (tens * 10 + ones).toDouble()
    }
    if (clean.length == 1) {
        val idx = numerals.indexOf(clean.first())
        if (idx >= 0) return idx.toDouble()
    }
    return null
}

private fun parseMinutes(raw: String): Int? {
    if (raw.startsWith("半")) return 30
    val value = raw.lowercase().replace(" ", "").replace("两", "二")
    val numerals = "〇一二三四五六七八九十"
    val digits = value.takeWhile { it.isDigit() || it == '.' || it in numerals }
    val count = parseChineseNumber(digits) ?: return null
    val rest = value.drop(digits.length)
    val minutes = if ("小时" in rest || 'h' in rest) {
        val tail = rest.substringAfter("小时", rest.substringAfter("h", ""))
        val extra = when {
            rest.endsWith("半") -> 30
            tail.isBlank() -> 0
            else -> {
                val minDigits = tail.removePrefix("零").takeWhile { it.isDigit() || it in numerals }
                if (minDigits.isEmpty()) 0 else parseChineseNumber(minDigits)?.roundToInt() ?: return null
            }
        }
        if (extra >= 60) return null
        count * 60 + extra
    } else count
    return minutes.roundToInt().takeIf { it in 1..1440 }
}

private fun growthDraft(title: String, minutes: Int, time: ResolvedTime, growth: Snapshot): AiPendingDraft? {
    val project = growth.growth.projects.singleOrNull { it.archivedAt == null && it.name == title }
    val hint = when {
        title.startsWith("学") -> "学习"
        title.startsWith("骑") || title.startsWith("散步") -> "运动"
        else -> title
    }
    val category = AiResponseParser.matchGrowthCategory(hint, title, growth.categories) ?: return null
    return AiPendingDraft(
        kind = DraftKind.GROWTH_RECORD, title = title, occurredAtMillis = time.millis,
        localDate = time.localDate, dateNote = time.note, durationMinutes = minutes,
        growthCategoryId = category.id, growthCategoryName = category.name,
        growthProjectId = project?.id, growthProjectName = project?.name.orEmpty()
    )
}

private fun FinanceSnapshot.moneyOrMinutes(
    part: String, time: ResolvedTime, ledgerId: String, growth: Snapshot
): AiPendingDraft? {
    val incoming = incomePrefix.containsMatchIn(part)
    val outgoing = expensePrefix.containsMatchIn(part)
    val verbFirst = if (!incoming) verbFirstAmount.matchEntire(part) else null
    val label: String
    val verb: String
    val symbol: String
    val price: String
    val unit: String
    if (verbFirst != null) {
        verb = verbFirst.groupValues[1]
        symbol = verbFirst.groupValues[2]
        price = verbFirst.groupValues[3]
        unit = verbFirst.groupValues[4]
        label = verbFirst.groupValues[5]
    } else {
        val body = part.replaceFirst(incomePrefix, "").replaceFirst(expensePrefix, "")
        val labeled = if ((incoming || outgoing) && onlyAmount.matches(body)) "其他$body" else body
        val m = amount.matchEntire(labeled) ?: return null
        label = m.groupValues[1]
        verb = m.groupValues[2]
        symbol = m.groupValues[3]
        price = m.groupValues[4]
        unit = m.groupValues[5]
    }
    val title = label.trim()
    val cents = parseYuanToCents(price)?.takeIf { it > 0 } ?: return null
    val active = categories.filter { it.ledgerId == ledgerId && !it.isHidden }
    val income = incoming || verb in listOf("收入", "到账", "收了") ||
        (!outgoing && verb.isEmpty() && (
            active.any { it.type == FinanceConsts.TX_INCOME && it.name == title && title != "其他" } ||
                title in listOf("发工资", "领工资", "发奖金", "收红包")
            ))
    val type = if (income) FinanceConsts.TX_INCOME else FinanceConsts.TX_EXPENSE
    val choices = active.filter { it.type == type }
    val guess = when {
        income -> WeChatBillParser.guessCategoryName(title, isIncome = true)
        title.endsWith("面包") -> "零食"
        title.endsWith("香蕉") -> "水果"
        drink.containsMatchIn(title) -> "饮品"
        meal.containsMatchIn(title) -> "餐饮"
        else -> WeChatBillParser.guessExpenseCategory(title)
    }
    val category = choices.singleOrNull { it.name == title } ?: choices.singleOrNull { it.name == guess }
        ?: choices.singleOrNull { it.name == "其他" } ?: return null
    val account = accounts.singleOrNull { it.ledgerId == ledgerId && it.isDefaultExpense && !it.isArchived } ?: return null
    val minutes = price.toIntOrNull()?.takeIf { it in 1..1440 }
    val bare = !income && !outgoing && verb.isEmpty() && symbol.isEmpty() && unit.isEmpty()
    val activity = if (bare && minutes != null) growthDraft(title, minutes, time, growth) else null
    val likelyActivity = activity != null && (activity.growthProjectId != null ||
        AiResponseParser.matchGrowthCategory(title, title, growth.categories, fallback = false) != null)
    val choice = activity != null && (likelyActivity || category.name == "其他")
    return AiPendingDraft(
        kind = if (likelyActivity) DraftKind.GROWTH_RECORD else DraftKind.TRANSACTION,
        title = title, note = title, amountCents = cents, txType = type,
        occurredAtMillis = time.millis, localDate = time.localDate, dateNote = time.note,
        financeCategoryId = category.id, financeCategoryName = category.name,
        accountId = account.id, accountName = account.name,
        canSwitchUnit = choice, durationMinutes = if (choice) minutes ?: 0 else 0,
        growthCategoryId = activity?.growthCategoryId, growthCategoryName = activity?.growthCategoryName.orEmpty(),
        growthProjectId = activity?.growthProjectId, growthProjectName = activity?.growthProjectName.orEmpty()
    )
}