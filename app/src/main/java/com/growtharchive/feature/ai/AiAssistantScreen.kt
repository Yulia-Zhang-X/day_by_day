package com.growtharchive.feature.ai

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.growtharchive.ai.AiPendingDraft
import com.growtharchive.ai.DraftKind
import com.growtharchive.app.DayByDayUiState
import com.growtharchive.app.DayByDayViewModel
import com.growtharchive.data.*
import com.growtharchive.design.ArchivePageMargin
import com.growtharchive.design.LocalTheme
import com.growtharchive.design.PetAvatar
import com.growtharchive.design.petOptions
import com.growtharchive.domain.newId
import com.growtharchive.feature.records.Chip

@Composable
fun AiAssistantScreen(
    state: DayByDayUiState,
    vm: DayByDayViewModel,
    growthSnapshot: Snapshot,
    onOpenAiSettings: () -> Unit,
    onOpenManualFinance: () -> Unit,
    onOpenManualGrowth: () -> Unit,
    onEditRecord: (String) -> Unit = {},
    onEditTransaction: (FinanceTx) -> Unit = {}
) {
    val t = LocalTheme.current
    val showProgress = state.aiBusy && !state.localReplyPending
    val fSnap = state.finance
    val activeAgent = fSnap.agents.firstOrNull { it.id == state.currentAgentId } ?: fSnap.agents.firstOrNull()
    var showAgentPicker by remember { mutableStateOf(false) }
    var editingAgent by remember { mutableStateOf<AiAgent?>(null) }
    var editingDraft by remember { mutableStateOf<AiPendingDraft?>(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = ArchivePageMargin)) {
        // Compact agent & session header bar
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = t.paper,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !state.aiBusy) { showAgentPicker = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PetAvatar(activeAgent?.avatarPath ?: "assets/pets/cat_00.png", activeAgent?.name ?: "AI", 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(activeAgent?.name ?: "日积 AI 助手", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        activeAgent?.personality?.ifBlank { activeAgent.description }.orEmpty()
                            .ifBlank { "一句话记录成长、消费与健康，或查询跨模块统计" },
                        fontSize = 11.sp,
                        color = t.sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(onClick = vm::createNewSession, enabled = !state.aiBusy, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("新会话", fontSize = 12.sp) }
            }
        }

        if (!state.hasApiKey) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = t.soft,
                border = BorderStroke(1.dp, t.line),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("未配置 AI API Key（手工记账与成长可离线正常使用）", fontSize = 12.sp, color = t.ink, modifier = Modifier.weight(1f))
                    TextButton(onClick = onOpenAiSettings) { Text("去配置", fontSize = 12.sp) }
                }
            }
        }

        state.aiError?.let { err ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(err, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.aiDraftInput.isNotBlank()) {
                            OutlinedButton(onClick = { vm.sendAiMessage(growthSnapshot) }) { Text("重试解析", fontSize = 12.sp) }
                        }
                        if (state.pendingBatch != null && state.pendingBatch.committedOperationId == null) {
                            OutlinedButton(onClick = { vm.confirmPendingBatch() }) { Text("重试确认", fontSize = 12.sp) }
                        }
                        TextButton(onClick = onOpenManualFinance) { Text("手动记账", fontSize = 12.sp) }
                        TextButton(onClick = onOpenManualGrowth) { Text("手动记成长", fontSize = 12.sp) }
                        TextButton(onClick = vm::clearAiError) { Text("忽略", fontSize = 12.sp) }
                    }
                }
            }
        }

        // Chat & Draft Cards Stream
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(state.messages.size, state.pendingBatch?.requestId, state.pendingBatch?.drafts?.size, state.pendingBatch?.lastRemoved != null, state.pendingBatch?.committedOperationId, state.aiPreview.isNotEmpty()) {
            val batch = state.pendingBatch?.takeIf { it.committedOperationId == null }
            val target = if (batch != null) {
                state.messages.size + (if (state.aiPreview.isNotBlank()) 1 else 0)
            } else {
                listState.layoutInfo.totalItemsCount - 1
            }
            if (target >= 0) listState.scrollToItem(target)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("ai_chat_list"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            if (state.messages.isEmpty() && state.pendingBatch == null && !showProgress) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PetAvatar(activeAgent?.avatarPath ?: "assets/pets/cat_00.png", "欢迎", 74.dp)
                        Text("今天，想记点什么？", fontWeight = FontWeight.Bold, fontSize = 21.sp, color = t.ink)
                        Text("简单记录直接保存，记错了随时改。", fontSize = 13.sp, color = t.sub)
                    }
                }
                val examples = listOf(
                    Triple(Icons.Outlined.Payments, "记一笔", "午饭花了25元"),
                    Triple(Icons.Outlined.PieChart, "查收支", "这个月花了多少钱？"),
                    Triple(Icons.Outlined.EditNote, "记成长", "今天练字半小时，画了一小时水彩，买颜料花了68元。")
                )
                items(examples) { (icon, label, example) ->
                    Surface(onClick = { vm.setAiInput(example) }, shape = RoundedCornerShape(20.dp), color = t.paper) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(icon, null, Modifier.background(t.soft, RoundedCornerShape(14.dp)).padding(10.dp),
                                tint = t.emphasis)
                            Column(Modifier.weight(1f)) {
                                Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = t.ink)
                                Text(example, fontSize = 12.sp, color = t.sub)
                            }
                            Icon(Icons.Outlined.NorthWest, null, Modifier.size(17.dp), tint = t.muted)
                        }
                    }
                }
            }

            items(state.messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        shape = if (isUser) RoundedCornerShape(18.dp, 6.dp, 18.dp, 18.dp)
                            else RoundedCornerShape(6.dp, 18.dp, 18.dp, 18.dp),
                        color = if (isUser) t.soft else t.paper,
                        modifier = Modifier.widthIn(max = 310.dp)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) message@{
                            val saved = state.savedEntries[msg.operationId]
                            if (saved?.undone == true) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("已撤销", fontSize = 13.sp, color = t.sub)
                                    val opId = msg.operationId
                                    if (opId != null && opId in state.restorableUndoneOps) {
                                        TextButton(
                                            onClick = { vm.restoreUndoneBatchToPending(opId) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) {
                                            Text("恢复为待确认", fontSize = 12.sp)
                                        }
                                    }
                                }
                                return@message
                            }
                            if (msg.role == "assistant") {
                                val reply = remember(msg.content) { renderReply(msg.content) }
                                Text(reply, fontSize = 14.sp, lineHeight = 23.sp, color = t.ink)
                            } else {
                                Text(msg.content, fontSize = 14.sp, color = t.ink)
                            }
                            saved?.records?.forEach { id ->
                                val record = growthSnapshot.records.firstOrNull { it.id == id && it.deletedAt == null }
                                    ?: return@forEach
                                val category = growthSnapshot.categories.find { it.id == record.categoryId }?.name ?: "成长"
                                val minutes = growthSnapshot.duration(id) / 60
                                SavedEntry(record.title, if (minutes > 0) "$category · $minutes 分钟" else category) {
                                    onEditRecord(id)
                                }
                            }
                            saved?.transactions?.forEach { id ->
                                val tx = fSnap.transactions.firstOrNull { it.id == id && it.deletedAt == null }
                                    ?: return@forEach
                                val type = when (tx.type) {
                                    FinanceConsts.TX_INCOME -> "收入"
                                    FinanceConsts.TX_TRANSFER -> "转账"
                                    else -> "支出"
                                }
                                val category = fSnap.categories.find { it.id == tx.categoryId }?.name ?: "其他"
                                SavedEntry(tx.note.ifBlank { category }, "$type · $category · ${formatCents(tx.amountCents)}") {
                                    onEditTransaction(tx)
                                }
                            }
                            if (msg.operationId != null) {
                                TextButton(
                                    onClick = { vm.undoAiOperation(msg.operationId) },
                                    contentPadding = PaddingValues(0.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("撤销本批记录", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (state.aiPreview.isNotBlank()) {
                item(key = "stream") {
                    Surface(shape = RoundedCornerShape(6.dp, 18.dp, 18.dp, 18.dp), color = t.paper) {
                        Text(remember(state.aiPreview) { renderReply(state.aiPreview) },
                            Modifier.padding(14.dp), color = t.ink, fontSize = 14.sp, lineHeight = 23.sp)
                    }
                }
            }

            // Active Pending Drafts Batch (A04 & A05)
            state.pendingBatch?.takeIf { it.committedOperationId == null }?.let { batch ->
                item {
                    Text(
                        "待确认记录（${batch.drafts.size} 条）",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = t.emphasis
                    )
                }
                batch.lastRemoved?.let { (_, removed) ->
                    item(key = "draft_undo_remove") {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = t.soft,
                            border = BorderStroke(1.dp, t.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("已移除「${removed.title}」", fontSize = 12.sp, color = t.sub, modifier = Modifier.weight(1f))
                                TextButton(
                                    onClick = { vm.undoRemovePendingDraft() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("撤销移除", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                items(batch.drafts, key = { "draft:${it.draftId}" }) { draft ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = t.paper,
                        border = BorderStroke(1.dp, t.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        draft.kind.label,
                                        fontSize = 11.sp,
                                        color = t.emphasis,
                                        modifier = Modifier
                                            .background(t.soft, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                    Text(draft.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                }
                                val detailLine = when (draft.kind) {
                                    DraftKind.GROWTH_RECORD -> {
                                        val dur = if (draft.durationMinutes > 0) "${draft.durationMinutes} 分钟" else "未记时长"
                                        val cat = draft.growthCategoryName.ifBlank { "成长" }
                                        val proj = draft.growthProjectName.takeIf { it.isNotBlank() }?.let { " · 档案:$it" }.orEmpty()
                                        "$cat · $dur$proj"
                                    }
                                    DraftKind.TRANSACTION -> {
                                        val typeLabel = when (draft.txType) {
                                            FinanceConsts.TX_INCOME -> "收入"
                                            FinanceConsts.TX_TRANSFER -> "转账"
                                            else -> "支出"
                                        }
                                        val cat = draft.financeCategoryName.ifBlank { "其他" }
                                        val link = draft.suggestedProjectName.takeIf { it.isNotBlank() }?.let { " · 建议关联:$it" }.orEmpty()
                                        "$typeLabel · $cat · ${formatCents(draft.amountCents)}$link"
                                    }
                                    DraftKind.HEALTH_RECORD -> "${draft.healthSection} · ${draft.localDate}"
                                }
                                Text(detailLine, fontSize = 12.sp, color = t.sub)
                                if (draft.canSwitchUnit) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Chip("元", draft.kind == DraftKind.TRANSACTION) {
                                            vm.updatePendingDraft(draft.draftId) { it.copy(kind = DraftKind.TRANSACTION) }
                                        }
                                        Chip("分钟", draft.kind == DraftKind.GROWTH_RECORD) {
                                            vm.updatePendingDraft(draft.draftId) { it.copy(kind = DraftKind.GROWTH_RECORD) }
                                        }
                                    }
                                }
                                if (draft.dateNote.isNotBlank()) {
                                    Text("${draft.localDate}（${draft.dateNote}）", fontSize = 11.sp, color = t.muted)
                                }
                            }
                            IconButton(onClick = { editingDraft = draft }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.Edit, "编辑 ${draft.title}", Modifier.size(18.dp), tint = t.sub)
                            }
                            IconButton(onClick = { vm.removePendingDraft(draft.draftId) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.Close, "移除 ${draft.title}", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { vm.discardPendingBatch() },
                            enabled = !state.aiBusy
                        ) {
                            Text("放弃全部", maxLines = 1)
                        }
                        Button(
                            onClick = { vm.confirmPendingBatch() },
                            enabled = !state.aiBusy && batch.drafts.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("确认全部记录 (${batch.drafts.size} 条)", maxLines = 1)
                        }
                    }
                }
            }
            if (state.pendingBatch == null && state.lastDiscardedBatch != null) {
                val discarded = state.lastDiscardedBatch
                item(key = "batch_undo_discard") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = t.soft,
                        border = BorderStroke(1.dp, t.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "已取消待确认草稿（${discarded.drafts.size} 条）",
                                fontSize = 12.sp,
                                color = t.sub,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { vm.restoreDiscardedBatch() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("撤销取消", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        if (showProgress) {
            AssistantActivity(activeAgent?.avatarPath, state.aiSending, state.aiPreview.isNotBlank())
        }
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = t.paper,
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextField(
                    value = state.aiDraftInput,
                    readOnly = state.aiBusy,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                    ),
                    onValueChange = vm::setAiInput,
                    placeholder = { Text("记点什么，或问问我…", fontSize = 13.sp) },
                    maxLines = 4,
                    modifier = Modifier.weight(1f)
                )
                FilledIconButton(
                    onClick = { vm.sendAiMessage(growthSnapshot) },
                    enabled = !state.aiBusy && state.aiDraftInput.isNotBlank(),
                    modifier = Modifier.size(44.dp)
                ) {
                    if (showProgress) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.AutoMirrored.Outlined.Send, "发送")
                    }
                }
            }
        }
    }

    // Agent Picker Dialog
    if (showAgentPicker) {
        AlertDialog(
            onDismissRequest = { showAgentPicker = false },
            title = { Text("选择或管理 AI 角色") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fSnap.agents.forEach { agent ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                vm.selectAgent(agent.id)
                                showAgentPicker = false
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PetAvatar(agent.avatarPath, agent.name, 34.dp)
                            Column(Modifier.weight(1f)) {
                                Text(agent.name, fontWeight = FontWeight.SemiBold)
                                Text(agent.description.ifBlank { agent.personality }, fontSize = 11.sp, color = t.sub, maxLines = 1)
                            }
                            if (agent.id == state.currentAgentId) {
                                Icon(Icons.Outlined.Check, null, tint = t.accent)
                            }
                            IconButton(onClick = { showAgentPicker = false; editingAgent = agent }) {
                                Icon(Icons.Outlined.Edit, "编辑角色", Modifier.size(18.dp))
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            showAgentPicker = false
                            editingAgent = AiAgent(
                                id = newId(),
                                name = "",
                                avatarPath = "assets/pets/chick_00.png",
                                description = "",
                                personality = "",
                                systemPrompt = "",
                                isPreset = false,
                                isDefault = false
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("＋ 新建自定义角色") }
                }
            },
            confirmButton = { TextButton(onClick = { showAgentPicker = false }) { Text("关闭") } }
        )
    }

    // Custom Agent Editor
    editingAgent?.let { agent ->
        var name by remember(agent.id) { mutableStateOf(agent.name) }
        var prompt by remember(agent.id) { mutableStateOf(agent.systemPrompt.ifBlank { agent.personality }) }
        var avatar by remember(agent.id) { mutableStateOf(agent.avatarPath ?: "assets/pets/cat_00.png") }
        AlertDialog(
            onDismissRequest = { editingAgent = null },
            title = { Text(if (agent.name.isBlank()) "新建角色" else "编辑「${agent.name}」") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("角色名称") }, singleLine = true)
                    OutlinedTextField(prompt, { prompt = it }, label = { Text("人设与回复风格（不影响安全规则）") }, minLines = 2)
                    Text("选择宠物头像", fontSize = 12.sp, color = t.sub)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        petOptions.forEach { pet ->
                            val selected = avatar == pet.assetPath
                            Column(
                                Modifier
                                    .border(BorderStroke(if (selected) 2.dp else 1.dp, if (selected) t.accent else t.line), RoundedCornerShape(10.dp))
                                    .clickable { avatar = pet.assetPath }
                                    .padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                PetAvatar(pet.assetPath, pet.label, 34.dp)
                                Text(pet.label, fontSize = 10.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    vm.saveAgent(agent.copy(name = name, avatarPath = avatar, systemPrompt = prompt, personality = prompt, description = prompt.take(30)))
                    editingAgent = null
                }) { Text("保存") }
            },
            dismissButton = {
                Row {
                    if (!agent.isPreset && fSnap.agents.any { it.id == agent.id }) {
                        TextButton(onClick = { vm.deleteAgent(agent.id); editingAgent = null }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { editingAgent = null }) { Text("取消") }
                }
            }
        )
    }

    // Pending Draft Edit Dialog (A04)
    editingDraft?.let { draft ->
        var title by remember(draft.draftId) { mutableStateOf(draft.title) }
        var durationText by remember(draft.draftId) { mutableStateOf(draft.durationMinutes.toString()) }
        var amountText by remember(draft.draftId) { mutableStateOf(formatCents(draft.amountCents, showSymbol = false)) }
        var note by remember(draft.draftId) { mutableStateOf(draft.note) }
        var selectedProjectId by remember(draft.draftId) {
            mutableStateOf(if (draft.kind == DraftKind.TRANSACTION) draft.suggestedProjectId else draft.growthProjectId)
        }
        AlertDialog(
            onDismissRequest = { editingDraft = null },
            title = { Text("修改待确认${draft.kind.label}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("标题 / 名称") }, singleLine = true)
                    if (draft.kind == DraftKind.GROWTH_RECORD) {
                        OutlinedTextField(
                            durationText,
                            { durationText = it },
                            label = { Text("时长（分钟）") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )
                    }
                    if (draft.kind == DraftKind.TRANSACTION) {
                        OutlinedTextField(
                            amountText,
                            { amountText = it },
                            label = { Text("金额（元）") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true
                        )
                        OutlinedTextField(note, { note = it }, label = { Text("备注") }, singleLine = true)
                    }
                    if (growthSnapshot.growth.projects.isNotEmpty() && draft.kind != DraftKind.HEALTH_RECORD) {
                        Text("关联成长档案", fontSize = 12.sp, color = t.sub)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip("不关联", selectedProjectId == null) { selectedProjectId = null }
                            growthSnapshot.growth.projects.filter { it.archivedAt == null }.forEach { p ->
                                Chip(p.name, selectedProjectId == p.id) { selectedProjectId = p.id }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = title.isNotBlank(), onClick = {
                    val projName = growthSnapshot.growth.projects.firstOrNull { it.id == selectedProjectId }?.name.orEmpty()
                    vm.updatePendingDraft(draft.draftId) { cur ->
                        when (cur.kind) {
                            DraftKind.GROWTH_RECORD -> cur.copy(
                                title = title.trim(),
                                durationMinutes = durationText.toIntOrNull()?.coerceAtLeast(0) ?: cur.durationMinutes,
                                growthProjectId = selectedProjectId,
                                growthProjectName = projName
                            )
                            DraftKind.TRANSACTION -> cur.copy(
                                title = title.trim(),
                                amountCents = (parseYuanToCents(amountText) ?: cur.amountCents).coerceAtLeast(1L),
                                note = note.trim(),
                                suggestedProjectId = selectedProjectId,
                                suggestedProjectName = projName
                            )
                            DraftKind.HEALTH_RECORD -> cur.copy(title = title.trim())
                        }
                    }
                    editingDraft = null
                }) { Text("保存修改") }
            },
            dismissButton = { TextButton(onClick = { editingDraft = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun AssistantActivity(avatar: String?, sending: Boolean, writing: Boolean) {
    val t = LocalTheme.current
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            seconds++
        }
    }
    val message = when {
        !sending -> "正在把记录放好…"
        writing -> "正在写给你…"
        seconds < 3 -> "正在思考，耳朵已竖起…"
        seconds < 7 -> "小脑袋转呀转…"
        seconds < 12 -> "还在想，尾巴晃了两下…"
        else -> "这次有点慢，还在等回复…"
    }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).background(t.soft, RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp).testTag("assistant_activity"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PetAvatar(avatar ?: "assets/pets/cat_00.png", "助手", 32.dp)
        Text(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = t.emphasis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        if (seconds >= 3) Text("${seconds}秒", color = t.sub, fontSize = 12.sp)
    }
}

@Composable
private fun SavedEntry(title: String, detail: String, edit: () -> Unit) {
    val t = LocalTheme.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = t.ink)
            Text(detail, fontSize = 12.sp, color = t.sub)
        }
        TextButton(onClick = edit) { Text("修改") }
    }
}
