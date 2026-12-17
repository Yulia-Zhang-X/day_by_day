package com.growtharchive.feature.records

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.growtharchive.data.DEFAULT_FAVORITES_NAME
import com.growtharchive.data.Folder
import com.growtharchive.data.Record
import com.growtharchive.design.ArchivePageMargin
import com.growtharchive.design.LocalTheme

@Composable
fun FavoritesScreen(s: RecordsUiState, vm: RecordsViewModel, back: () -> Unit) {
    val snap = s.snapshot
    val t = LocalTheme.current
    var folderId by rememberSaveable { mutableStateOf<String?>(null) }
    val folder = snap.folders.firstOrNull { it.id == folderId }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var folderMenu by remember(folderId) { mutableStateOf(false) }
    val records = remember(snap, folder) {
        val ids = snap.folderLinks.filter { folder == null || it.folderId == folder.id }.mapTo(mutableSetOf()) { it.recordId }
        snap.records.filter { it.id in ids && it.deletedAt == null }
            .sortedWith(compareByDescending<Record> { it.localDate }.thenByDescending { it.createdAt })
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 6.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回展示", Modifier.size(21.dp)) }
            Text("收藏", Modifier.weight(1f), fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
            if (folder != null && folder.name != DEFAULT_FAVORITES_NAME) {
                Box {
                    IconButton(onClick = { folderMenu = true }, enabled = !s.busy) {
                        Icon(Icons.Outlined.MoreVert, "收藏夹选项", Modifier.size(21.dp), tint = t.sub)
                    }
                    DropdownMenu(expanded = folderMenu, onDismissRequest = { folderMenu = false }) {
                        DropdownMenuItem(text = { Text("删除收藏夹") }, onClick = {
                            folderMenu = false
                            deleting = true
                        })
                    }
                }
            }
            IconButton(onClick = { creating = true }, enabled = !s.busy) {
                Box(Modifier.size(32.dp).background(t.soft, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Add, "新建收藏夹", Modifier.size(20.dp), tint = t.emphasis)
                }
            }
        }
        FavoriteFeedback(s, vm)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = ArchivePageMargin, end = ArchivePageMargin, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    RecordViewTab("全部", active = folder == null) { folderId = null }
                    snap.folders.forEach { item ->
                        RecordViewTab(item.name, active = item.id == folder?.id) { folderId = item.id }
                    }
                }
                HorizontalDivider(color = t.line)
            }
            if (records.isEmpty()) item { Text("暂无收藏", Modifier.padding(top = 8.dp), color = t.sub) }
            items(records, key = { it.id }) { record -> RecordCard(record, s, vm, allowBatch = false) }
        }
    }
    if (creating) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("新建收藏夹") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && !s.busy, onClick = {
                    vm.folder(name)
                    creating = false
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("取消") } }
        )
    }
    if (deleting && folder != null) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("删除「${folder.name}」？") },
        text = { Text("其中的记录仍可在原页面查看。") },
        confirmButton = {
            TextButton(onClick = { vm.deleteFolder(folder.id); folderId = null; deleting = false }) { Text("删除") }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } }
    )
}

@Composable
fun FavoriteFeedback(s: RecordsUiState, vm: RecordsViewModel) {
    val notice = s.favoriteNotice ?: return
    val folder = notice.folder?.let { wanted -> s.snapshot.folders.firstOrNull { it.id == wanted.id } }
    var picking by remember(notice) { mutableStateOf(false) }
    Surface(
        color = LocalTheme.current.soft,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(horizontal = ArchivePageMargin, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (notice.folder != null) {
                Row(
                    Modifier.weight(1f).clickable(enabled = folder != null && !s.busy) { picking = true }
                        .heightIn(min = 48.dp).padding(start = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("已收藏到 ${notice.folder.name}", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("更改收藏夹", color = LocalTheme.current.emphasis, maxLines = 1)
                }
            } else {
                Text("已取消收藏", Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1)
            }
            IconButton(onClick = vm::dismissFavoriteNotice) { Icon(Icons.Outlined.Close, "关闭收藏提示") }
        }
    }
    if (picking && folder != null) FavoriteFolderPicker(
        s, vm, "更改收藏夹", folder.id, close = { picking = false }
    ) { vm.moveFavorite(notice.recordId, folder.id, it) }
}

@Composable
fun FavoriteFolderPicker(
    s: RecordsUiState, vm: RecordsViewModel, title: String, current: String? = null,
    close: () -> Unit, choose: (Folder) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(name, { name = it }, label = { Text("新收藏夹") }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(enabled = name.isNotBlank() && !s.busy, onClick = { vm.folder(name); name = "" }) { Text("创建") }
                }
                s.snapshot.folders.forEach { folder ->
                    TextButton(
                        enabled = !s.busy && folder.id != current,
                        onClick = { choose(folder); close() },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(folder.name) }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("关闭") } }
    )
}
