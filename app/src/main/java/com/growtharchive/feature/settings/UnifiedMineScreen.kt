package com.growtharchive.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.growtharchive.app.DayByDayUiState
import com.growtharchive.app.DayByDayViewModel
import com.growtharchive.data.formatCents
import com.growtharchive.debug.DebugDemoSeeder
import com.growtharchive.design.LocalTheme
import com.growtharchive.design.themes
import com.growtharchive.feature.records.*
import java.time.LocalDate

@Composable
fun UnifiedMineScreen(
    recordsState: RecordsUiState,
    recordsVm: RecordsViewModel,
    dayByDayState: DayByDayUiState,
    dayByDayVm: DayByDayViewModel,
    showAiConfigDialog: Boolean,
    onShowAiConfigDialog: (Boolean) -> Unit,
    onNavigateGrowthSub: (String) -> Unit,
    onNavigateTab: (String) -> Unit,
    onOpenThemePicker: () -> Unit,
    onOpenLifeReview: (String) -> Unit = {}
) {
    val t = LocalTheme.current
    val ctx = LocalContext.current
    val snap = recordsState.snapshot
    val activeRecords = remember(snap.records) { snap.records.filter { it.deletedAt == null } }
    val activeTxCount = remember(dayByDayState.finance, dayByDayState.currentLedgerId) {
        dayByDayState.finance.activeTransactions(dayByDayState.currentLedgerId).size
    }
    val coverAsset = remember(snap.assets) { snap.assets.lastOrNull() }
    val trashCount = snap.records.count { it.deletedAt != null && it.mergedIntoId == null }
    val draftCount = snap.drafts.size + snap.journals.journals.count { it.state == "DRAFT" }

    var page by remember { mutableStateOf("") }
    var lockHint by remember { mutableStateOf(false) }

    val legacyJsonImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(dayByDayVm::importLegacyAiAccountingJson)
    }
    val wechatImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            dayByDayVm.prepareWechatImport(it)
            onNavigateTab("finance")
        }
    }
    val financeCsvExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let(dayByDayVm::exportFinanceCsv)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Profile summary card
        Surface(
            modifier = Modifier.fillMaxWidth().clickable { onNavigateTab("home") },
            shape = RoundedCornerShape(18.dp),
            color = t.paper,
            border = BorderStroke(1.dp, t.line)
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.horizontalGradient(listOf(t.paper, t.soft.copy(alpha = 0.45f))))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    Modifier.size(54.dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(t.soft, t.accent.copy(alpha = 0.55f)))),
                    contentAlignment = Alignment.Center
                ) {
                    if (coverAsset != null) AsyncImage(recordsVm.file(coverAsset.thumbPath), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Outlined.AutoAwesome, null, tint = t.emphasis, modifier = Modifier.size(26.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("日积 · Day by Day", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("时间 · 财富 · 成长个人数据库", fontSize = 12.sp, color = t.sub)
                    Text("${activeRecords.size} 条成长 · $activeTxCount 笔账单", fontSize = 12.sp, color = t.accent, fontWeight = FontWeight.Medium)
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = t.muted)
            }
        }

        Text("AI 助手配置", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Panel {
            SettingIconRow(
                Icons.Outlined.Key, t.soft, t.accent,
                "AI 服务配置（OpenAI 兼容）",
                if (dayByDayState.hasApiKey) "已安全加密配置 · ${recordsState.prefs?.aiModel ?: "deepseek-flash"}" else "支持 DeepSeek / OpenAI / 通义千问 / 智谱等（未配置时离线功能正常）"
            ) { onShowAiConfigDialog(true) }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(
                Icons.Outlined.SmartToy, t.soft, t.chart.getOrElse(1) { t.accent },
                "前往 AI 助手与角色管理",
                "切换宠物角色、多意图记录与跨领域查询"
            ) { onNavigateTab("ai") }
        }

        Text("复盘与报告", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Panel {
            SettingIconRow(
                Icons.Outlined.Assessment, t.soft, t.accent,
                "月度复盘与年度生活报告",
                "汇总成长时长、关联花费、作品与人生博物馆入口"
            ) { onOpenLifeReview("年度报告") }
        }

        Text("数据与历史迁移", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Panel {
            SettingIconRow(Icons.Outlined.CloudUpload, t.soft, t.accent, "完整备份与恢复（ZIP）", "包含成长、健康、记账及原图；支持导入旧版成长档案 v4/v5 备份") { page = "backup" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.SyncAlt, t.soft, t.chart.getOrElse(1) { t.accent }, "导入原 AI 记账备份（JSON）", "幂等迁移账本、账户、分类、流水、预算与角色") {
                legacyJsonImport.launch(arrayOf("application/json", "*/*"))
            }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.AutoMirrored.Outlined.ReceiptLong, t.soft, t.chart.getOrElse(2) { t.accent }, "导入微信账单（CSV / XLSX）", "支持 GBK 与 Excel 原文件去重导入") {
                wechatImport.launch(arrayOf("*/*"))
            }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.Download, t.soft, t.chart.getOrElse(3) { t.accent }, "导出财务 CSV / 成长记录", "防公式注入 CSV、JSON 与 Markdown") { page = "export" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.TableView, t.soft, t.chart.getOrElse(4) { t.accent }, "一键导出当前账本 CSV", "标准逗号分隔账单明细") {
                financeCsvExport.launch("日积账单-${LocalDate.now()}.csv")
            }
        }

        Text("成长与安全管理", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Panel {
            SettingIconRow(Icons.Outlined.Folder, t.soft, t.accent, "成长分类管理", "学习、练字、阅读、运动等") { page = "categories" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.LocalOffer, t.soft, t.chart.getOrElse(1) { t.accent }, "标签管理", "创建、修改、合并标签") { page = "tags" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.Tune, t.soft, t.chart.getOrElse(2) { t.accent }, "项目归档与排序", "调整成长项目顺序与归档") { page = "projects" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.Description, t.soft, t.chart.getOrElse(3) { t.accent }, "模板管理", "日记、复盘与打卡模板") { page = "templates" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.Lock, t.soft, t.chart.getOrElse(4) { t.accent }, "隐私锁屏保护", if (recordsState.appLock) "已开启系统锁屏保护" else "使用设备 PIN / 生物识别") { page = "privacy" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.EditNote, t.soft, t.muted, "草稿恢复", if (draftCount == 0) "暂无未完成草稿" else "$draftCount 份未完成草稿") { page = "drafts" }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            SettingIconRow(Icons.Outlined.DeleteOutline, t.soft, t.muted, "回收站", if (trashCount == 0) "暂无已删除记录" else "$trashCount 条可恢复记录") { page = "trash" }
        }

        Text("个性化外观", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Panel {
            SettingIconRow(Icons.Outlined.Palette, t.soft, t.accent, "外观主题", themes.firstOrNull { it.id == recordsState.prefs?.theme }?.name.orEmpty(), onClick = onOpenThemePicker)
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            val tabLabels = listOf("home" to "首页", "growth" to "成长", "ai" to "AI 助手", "finance" to "记账", "mine" to "我的")
            val curHomeLabel = tabLabels.firstOrNull { it.first == recordsState.prefs?.home }?.second ?: "首页"
            ChoiceField("默认启动页", curHomeLabel, tabLabels.map { it.second }) { label ->
                tabLabels.firstOrNull { it.second == label }?.let { recordsVm.home(it.first) }
            }
            HorizontalDivider(color = t.line.copy(alpha = 0.55f))
            FontSizeSetting(recordsState, recordsVm)
        }
        if (DebugDemoSeeder.available) {
            Text("开发调试（仅 Debug 构建）", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Panel {
                SettingIconRow(
                    Icons.Outlined.BugReport, t.soft, t.accent,
                    "填充 QA 演示数据",
                    "重置并写入成长记录、作品照片、账本账单、预算与健康示例数据"
                ) { dayByDayVm.seedDebugDemoData() }
            }
        }
        Spacer(Modifier.height(14.dp))
    }

    if (lockHint) {
        AlertDialog(
            onDismissRequest = { lockHint = false },
            title = { Text("无法启用系统锁屏保护") },
            text = { Text("当前设备未设置锁屏密码、图案或生物识别，请先在 Android 系统设置中开启屏幕锁定。") },
            confirmButton = { TextButton(onClick = { lockHint = false }) { Text("知道了") } }
        )
    }

    SettingsExtras(page, recordsState, recordsVm, { sub -> onNavigateGrowthSub(sub) }) { page = "" }

    when (page) {
        "categories" -> CategoryDialog(recordsState, recordsVm) { page = "" }
        "tags" -> TagDialog(recordsState, recordsVm) { page = "" }
        "trash" -> TrashDialog(recordsState, recordsVm) { page = "" }
        "privacy" -> AlertDialog(
            onDismissRequest = { page = "" },
            title = { Text("隐私设置") },
            text = {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("系统锁屏保护", fontWeight = FontWeight.Medium)
                        Text("启动时使用设备 PIN / 生物识别验证", fontSize = 12.sp, color = t.sub)
                    }
                    Switch(recordsState.appLock, { want ->
                        if (!want) recordsVm.setAppLock(false) else {
                            val km = ctx.getSystemService(android.content.Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
                            if (km?.isDeviceSecure == true) recordsVm.setAppLock(true) else lockHint = true
                        }
                    })
                }
            },
            confirmButton = { TextButton(onClick = { page = "" }) { Text("完成") } }
        )
    }

    if (showAiConfigDialog) {
        var apiKeyInput by remember { mutableStateOf("") }
        var showKey by remember { mutableStateOf(false) }
        var model by remember { mutableStateOf(recordsState.prefs?.aiModel ?: "deepseek-flash") }
        var baseUrl by remember { mutableStateOf(recordsState.prefs?.aiBaseUrl ?: "https://api.deepseek.com") }
        val presets = remember {
            listOf(
                Triple("DeepSeek", "https://api.deepseek.com", "deepseek-flash"),
                Triple("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
                Triple("通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
                Triple("智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
                Triple("硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct")
            )
        }
        AlertDialog(
            onDismissRequest = { onShowAiConfigDialog(false) },
            title = { Text("AI 服务配置") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (dayByDayState.hasApiKey) "当前已保存加密 Key（输入新 Key 将覆盖，留空点清除可移除）"
                        else "兼容所有 OpenAI 格式接口（DeepSeek / OpenAI / 通义千问 / 智谱 / Ollama 等，Key 仅加密存放在设备 Keystore）",
                        fontSize = 12.sp,
                        color = t.sub
                    )
                    Text("常用服务预设", fontSize = 11.sp, color = t.sub)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { (label, presetUrl, presetModel) ->
                            Chip(label, baseUrl.trim().trimEnd('/') == presetUrl) {
                                baseUrl = presetUrl
                                model = presetModel
                            }
                        }
                    }
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("API Key (sk-...)") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, "切换可见")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("模型名称 (Model)") },
                        placeholder = { Text("如 deepseek-flash / gpt-4o-mini / qwen-plus") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("API Endpoint (Base URL)") },
                        placeholder = { Text("https://api.deepseek.com 或 .../v1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (apiKeyInput.isNotBlank()) dayByDayVm.saveApiKey(apiKeyInput)
                    dayByDayVm.updateAiConfig(model, baseUrl)
                    onShowAiConfigDialog(false)
                }) { Text("保存") }
            },
            dismissButton = {
                Row {
                    if (dayByDayState.hasApiKey) {
                        TextButton(onClick = { dayByDayVm.saveApiKey("") }) {
                            Text("清除 Key", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { onShowAiConfigDialog(false) }) { Text("取消") }
                }
            }
        )
    }

    dayByDayState.migrationReport?.let { rep ->
        AlertDialog(
            onDismissRequest = dayByDayVm::clearMigrationReport,
            title = { Text("旧版 AI 记账迁移完成") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val formatLabel = if (rep.format == "ai-accounting-records") {
                        "AI 记账流水数组 JSON"
                    } else {
                        "${rep.format} v${rep.version}"
                    }
                    Text("格式：$formatLabel", fontSize = 12.sp, color = t.sub)
                    Text("• 新增账本：${rep.ledgersAdded}，账户：${rep.accountsAdded}，分类：${rep.categoriesAdded}")
                    Text("• 新增账单：${rep.transactionsAdded}（支出 ${formatCents(rep.totalImportedExpenseCents)} / 收入 ${formatCents(rep.totalImportedIncomeCents)}）")
                    if (rep.format != "ai-accounting-records" || rep.budgetsAdded > 0 || rep.savingsAdded > 0 || rep.recurringAdded > 0) {
                        Text("• 预算：${rep.budgetsAdded}，攒钱目标：${rep.savingsAdded}，周期规则：${rep.recurringAdded}")
                    }
                    if (rep.format != "ai-accounting-records" || rep.agentsAdded > 0 || rep.sessionsAdded > 0 || rep.messagesAdded > 0) {
                        Text("• AI 角色：${rep.agentsAdded}，会话：${rep.sessionsAdded}，消息：${rep.messagesAdded}")
                    }
                    if (rep.skippedDuplicates > 0) Text("• 幂等跳过已存在条目：${rep.skippedDuplicates}", color = t.accent)
                    if (rep.warnings.isNotEmpty()) Text("提示：${rep.warnings.take(3).joinToString("；")}", fontSize = 11.sp, color = t.muted)
                }
            },
            confirmButton = { TextButton(onClick = dayByDayVm::clearMigrationReport) { Text("完成") } }
        )
    }
}
