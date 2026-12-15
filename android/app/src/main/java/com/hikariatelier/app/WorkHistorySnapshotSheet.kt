package com.hikariatelier.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class HistoryItemType {
    REVISION,
    SNAPSHOT,
    LEGACY_SNAPSHOT
}

internal enum class HistoryFilter {
    ALL,
    REVISIONS,
    SNAPSHOTS
}

/**
 * Unified representation of a restore point for UI display and diffing.
 */
internal data class HistoryDisplayItem(
    val id: String,
    val workId: String,
    val type: HistoryItemType,
    val timestamp: Long,
    val label: String,
    val notes: String? = null,
    val restoreScopeSummary: String,
    val codePreview: String,
    val originalRevision: WorkRevision? = null,
    val originalSnapshot: WorkSnapshot? = null
)

/**
 * Builds unified history display items from revisions and snapshots, sorting by timestamp descending.
 */
internal fun buildHistoryDisplayItems(
    workId: String,
    revisions: List<WorkRevision>,
    snapshots: List<WorkSnapshot>,
    uiText: (String) -> String
): List<HistoryDisplayItem> {
    val items = mutableListOf<HistoryDisplayItem>()

    // Revisions
    revisions.forEachIndexed { index, rev ->
        val preview = rev.code.lines().take(4).joinToString("\n")
        items.add(
            HistoryDisplayItem(
                id = "rev_${rev.savedAt}_$index",
                workId = workId,
                type = HistoryItemType.REVISION,
                timestamp = rev.savedAt,
                label = uiText("自動保存"),
                notes = null,
                restoreScopeSummary = uiText("sketch.js 本文のみ復元"),
                codePreview = preview,
                originalRevision = rev
            )
        )
    }

    // Snapshots
    snapshots.forEach { snap ->
        val isLegacy = snap.mainCodeOnly
        val type = if (isLegacy) HistoryItemType.LEGACY_SNAPSHOT else HistoryItemType.SNAPSHOT
        val summary = if (isLegacy) {
            uiText("コードのみ復元（旧形式）")
        } else {
            uiText("コード・追加ファイル・パラメータ・ブロック配置を復元")
        }

        items.add(
            HistoryDisplayItem(
                id = "snap_${snap.id}",
                workId = workId,
                type = type,
                timestamp = snap.savedAt,
                label = snap.title?.takeIf { it.isNotBlank() } ?: uiText("スナップショット"),
                notes = snap.note?.takeIf { it.isNotBlank() },
                restoreScopeSummary = summary,
                codePreview = snap.code.lines().take(4).joinToString("\n"),
                originalSnapshot = snap
            )
        )
    }

    return items.sortedByDescending { it.timestamp }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UnifiedHistorySheet(
    workId: String,
    workTitle: String,
    revisions: List<WorkRevision>,
    snapshots: List<WorkSnapshot>,
    currentCode: String,
    currentContent: SnapshotContent = SnapshotContent(currentCode, emptyMap(), emptyMap()),
    initialFilter: HistoryFilter = HistoryFilter.ALL,
    loading: Boolean = false,
    busy: Boolean = false,
    error: String? = null,
    codeFontFamily: FontFamily,
    colors: ColorScheme,
    onRestoreRevision: (WorkRevision) -> Unit,
    onRestoreSnapshot: (WorkSnapshot) -> Unit,
    onCreateSnapshot: (name: String?, notes: String?) -> Unit,
    onUpdateSnapshot: (WorkSnapshot, name: String?, notes: String?) -> Unit,
    onDeleteSnapshot: (WorkSnapshot) -> Unit,
    onRetryLoad: () -> Unit,
    onDismiss: () -> Unit,
    textTranslator: (String, Array<out Any?>) -> String
) {
    fun uiText(key: String, vararg args: Any?): String = textTranslator(key, args)

    var currentFilter by rememberSaveable { mutableStateOf(initialFilter) }
    var selectedItemForDiff by remember { mutableStateOf<HistoryDisplayItem?>(null) }
    var snapshotToDelete by remember { mutableStateOf<WorkSnapshot?>(null) }
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    var detailsTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailsTitle by rememberSaveable { mutableStateOf("") }
    var detailsNote by rememberSaveable { mutableStateOf("") }
    var detailsPending by rememberSaveable { mutableStateOf(false) }
    var beforeCreateIds by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(snapshots, busy, detailsPending) {
        if (detailsPending && !busy) {
            val expected = runCatching { normalizedSnapshotDetails(detailsTitle, detailsNote) }.getOrNull()
            val saved = if (detailsTargetId == null) snapshots.firstOrNull { it.id !in beforeCreateIds }
                else snapshots.firstOrNull { it.id == detailsTargetId }
            if (expected != null && saved != null && saved.title == expected.first && saved.note == expected.second) {
                detailsOpen = false
                detailsPending = false
            }
        }
    }

    val allItems = remember(workId, revisions, snapshots) {
        buildHistoryDisplayItems(workId, revisions, snapshots) { uiText(it) }
    }

    val filteredItems = remember(allItems, currentFilter) {
        when (currentFilter) {
            HistoryFilter.ALL -> allItems
            HistoryFilter.REVISIONS -> allItems.filter { it.type == HistoryItemType.REVISION }
            HistoryFilter.SNAPSHOTS -> allItems.filter { it.type != HistoryItemType.REVISION }
        }
    }

    WorkSheet(
        title = uiText("履歴と保護"),
        subtitle = workTitle,
        onDismiss = onDismiss,
        colors = colors,
        textTranslator = textTranslator,
        dismissEnabled = !busy
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
        ) {
            // Filter chips + Create Snapshot button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = currentFilter == HistoryFilter.ALL,
                        onClick = { currentFilter = HistoryFilter.ALL },
                        label = { Text("${uiText("すべて")} (${allItems.size})") }
                    )
                    FilterChip(
                        selected = currentFilter == HistoryFilter.REVISIONS,
                        onClick = { currentFilter = HistoryFilter.REVISIONS },
                        label = { Text("${uiText("自動保存")} (${revisions.size})") }
                    )
                    FilterChip(
                        selected = currentFilter == HistoryFilter.SNAPSHOTS,
                        onClick = { currentFilter = HistoryFilter.SNAPSHOTS },
                        label = { Text("${uiText("スナップショット")} (${snapshots.size})") }
                    )
                }

                Spacer(Modifier.width(8.dp))

                FilledTonalButton(
                    onClick = {
                        detailsTargetId = null
                        detailsTitle = ""
                        detailsNote = ""
                        detailsPending = false
                        detailsOpen = true
                    },
                    enabled = !loading && !busy && error == null,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(painterResource(R.drawable.ic_add), null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(uiText("スナップショット作成"), style = MaterialTheme.typography.labelMedium)
                }
            }

            if (loading || busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    uiText(if (loading) "スナップショットを読み込み中…" else "スナップショットを処理中…"),
                    modifier = Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (error != null) {
                Surface(
                    color = colors.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = error,
                            color = colors.onErrorContainer,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = onRetryLoad, enabled = !busy && !loading) {
                            Text(uiText("再試行"))
                        }
                    }
                }
            }

            if (filteredItems.isEmpty() && !loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = uiText("記録がありません"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                }
            } else if (filteredItems.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp)
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        val snap = item.originalSnapshot
                        val isCurrent = snap?.matches(currentContent) == true
                        HistoryCard(
                            item = item,
                            isCurrent = isCurrent,
                            actionsEnabled = !busy && !loading && error == null,
                            colors = colors,
                            codeFontFamily = codeFontFamily,
                            uiText = { uiText(it) },
                            onEditSnapshot = snap?.let { target ->
                                {
                                    detailsTargetId = target.id
                                    detailsTitle = target.title.orEmpty()
                                    detailsNote = target.note.orEmpty()
                                    detailsPending = false
                                    detailsOpen = true
                                }
                            },
                            onDeleteSnapshot = snap?.let { target ->
                                { snapshotToDelete = target }
                            },
                            onClick = { selectedItemForDiff = item }
                        )
                    }
                }
            }
        }
    }

    // Diff / Confirmation dialog
    selectedItemForDiff?.let { item ->
        val itemCode = item.originalRevision?.code ?: item.originalSnapshot?.code.orEmpty()
        HistoryDiffDialog(
            item = item,
            currentCode = currentCode,
            currentContent = currentContent,
            itemCode = itemCode,
            busy = busy,
            loading = loading,
            error = error,
            colors = colors,
            codeFontFamily = codeFontFamily,
            uiText = { uiText(it) },
            onDismiss = { selectedItemForDiff = null },
            onConfirmRestore = {
                selectedItemForDiff = null
                when (item.type) {
                    HistoryItemType.REVISION -> {
                        onDismiss()
                        item.originalRevision?.let(onRestoreRevision)
                    }
                    HistoryItemType.SNAPSHOT, HistoryItemType.LEGACY_SNAPSHOT -> {
                        item.originalSnapshot?.let(onRestoreSnapshot)
                    }
                }
            }
        )
    }

    // Create / Edit Snapshot Details Dialog
    if (detailsOpen) {
        val target = snapshots.firstOrNull { it.id == detailsTargetId }
        val normalized = runCatching { normalizedSnapshotDetails(detailsTitle, detailsNote) }.getOrNull()
        val enabled = !busy && !loading && error == null && normalized != null &&
            (detailsTargetId == null || target != null)

        EditSettingsDialog(
            onDismissRequest = { if (!busy) { detailsOpen = false; detailsPending = false } },
            title = { Text(uiText(if (detailsTargetId == null) "スナップショットを記録" else "名前・メモを編集")) },
            text = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (detailsTargetId == null) {
                        Text(
                            uiText("現在のコード・追加ファイル・ブロック配置を保護します。"),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = detailsTitle,
                        onValueChange = { detailsTitle = it },
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(uiText("名前（任意）")) },
                        supportingText = { Text("${detailsTitle.length}/$MAX_SNAPSHOT_TITLE") },
                        isError = detailsTitle.trim().length > MAX_SNAPSHOT_TITLE
                    )
                    OutlinedTextField(
                        value = detailsNote,
                        onValueChange = { detailsNote = it },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 5,
                        label = { Text(uiText("メモ（任意）")) },
                        supportingText = { Text("${detailsNote.length}/$MAX_SNAPSHOT_NOTE") },
                        isError = detailsNote.trim().length > MAX_SNAPSHOT_NOTE
                    )
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    onClick = {
                        val details = normalized ?: return@TextButton
                        detailsPending = true
                        if (detailsTargetId == null) {
                            beforeCreateIds = snapshots.map { it.id }.toSet()
                            onCreateSnapshot(details.first, details.second)
                        } else target?.let {
                            if (it.title == details.first && it.note == details.second) {
                                detailsOpen = false
                                detailsPending = false
                            } else {
                                onUpdateSnapshot(it, details.first, details.second)
                            }
                        }
                    },
                    shape = UNIT_CONTROL_SHAPE
                ) {
                    Text(uiText("保存"))
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { detailsOpen = false; detailsPending = false },
                    shape = UNIT_CONTROL_SHAPE
                ) {
                    Text(uiText("キャンセル"))
                }
            }
        )
    }

    snapshotToDelete?.let { target ->
        UnitAlertDialog(
            onDismissRequest = { snapshotToDelete = null },
            title = { Text(uiText("スナップショットを削除")) },
            text = { Text(uiText("このスナップショットを削除しますか？この操作は取り消せません。")) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = target
                        snapshotToDelete = null
                        onDeleteSnapshot(toDelete)
                    },
                    shape = UNIT_CONTROL_SHAPE,
                    enabled = !busy && !loading && error == null
                ) {
                    Text(uiText("削除"), color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { snapshotToDelete = null }, shape = UNIT_CONTROL_SHAPE) {
                    Text(uiText("キャンセル"))
                }
            }
        )
    }
}

@Composable
private fun HistoryCard(
    item: HistoryDisplayItem,
    isCurrent: Boolean,
    actionsEnabled: Boolean,
    colors: ColorScheme,
    codeFontFamily: FontFamily,
    uiText: (String) -> String,
    onEditSnapshot: (() -> Unit)? = null,
    onDeleteSnapshot: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val dateText = remember(item.timestamp) {
        val date = java.util.Date(item.timestamp)
        java.text.SimpleDateFormat("yyyy/MM/dd HH:mm:ss", java.util.Locale.getDefault()).format(date)
    }

    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, if (isCurrent) colors.primary.copy(alpha = 0.5f) else colors.outlineVariant)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (item.type == HistoryItemType.REVISION) colors.secondaryContainer else colors.tertiaryContainer,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = if (item.type == HistoryItemType.REVISION) uiText("自動保存") else uiText("スナップショット"),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.type == HistoryItemType.REVISION) colors.onSecondaryContainer else colors.onTertiaryContainer
                    )
                }

                Spacer(Modifier.width(8.dp))

                Text(
                    text = item.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isCurrent) {
                    Text(
                        text = uiText("（現在）"),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                Text(
                    text = dateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )

                if (onDeleteSnapshot != null) {
                    IconButton(
                        onClick = onDeleteSnapshot,
                        enabled = actionsEnabled,
                        shape = UNIT_COMPACT_CONTROL_SHAPE,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_delete),
                            contentDescription = uiText("削除"),
                            tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Text(
                text = item.restoreScopeSummary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.primary
            )

            if (item.notes != null) {
                Text(
                    text = item.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                color = colors.surface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(0.5.dp, colors.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = item.codePreview,
                    fontFamily = codeFontFamily,
                    fontSize = 10.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(8.dp),
                    color = colors.onSurface.copy(alpha = 0.8f)
                )
            }

            if (onEditSnapshot != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                    TextButton(
                        enabled = actionsEnabled,
                        onClick = onEditSnapshot,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                    ) {
                        Text(uiText("名前・メモを編集"), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryDiffDialog(
    item: HistoryDisplayItem,
    currentCode: String,
    currentContent: SnapshotContent,
    itemCode: String,
    busy: Boolean,
    loading: Boolean,
    error: String?,
    colors: ColorScheme,
    codeFontFamily: FontFamily,
    uiText: (String) -> String,
    onDismiss: () -> Unit,
    onConfirmRestore: () -> Unit
) {
    val snap = item.originalSnapshot
    val isSame = if (snap != null) snap.matches(currentContent) else currentCode == itemCode
    val blockStateLabel = uiText("ブロック編集の状態")
    val difference by produceState<String?>(null, snap, currentContent, itemCode, currentCode, blockStateLabel) {
        value = null
        value = withContext(Dispatchers.Default) {
            if (snap != null) snapshotDifference(currentContent, snap, blockStateLabel)
            else revisionDifference(currentCode, itemCode)
        }
    }
    val canRestore = if (snap != null) !isSame && !busy && !loading && error == null else !busy

    UnitAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(String.format(java.util.Locale.ROOT, uiText("復元の確認: %s"), item.label))
                Text(
                    item.restoreScopeSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isSame) {
                    Surface(
                        color = colors.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiText("コード本文は現在の内容と同一です。"),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
                if (!isSame || item.type == HistoryItemType.SNAPSHOT) {
                    Text(
                        text = uiText(if (item.type == HistoryItemType.SNAPSHOT)
                            "現在の未保存編集を上書きし、追加ファイル・パラメータ・ブロック配置も置き換えます。記録にないものは消去されます。"
                        else "この記録の内容に復元します（現在の未保存編集は上書きされます）。"),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }

                Text(
                    text = uiText("− 現在のコード（削除） / + スナップショット（追加）"),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )

                val diff = difference
                if (diff == null) {
                    Text(uiText("スナップショットを読み込み中…"), style = MaterialTheme.typography.bodySmall)
                } else {
                    val lines = remember(diff) { diff.lines() }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .width(IntrinsicSize.Max)
                    ) {
                        lines.forEach { line ->
                            val kind = diffLineKind(line)
                            val background = when (kind) {
                                DiffLineKind.ADDED -> Color(0xFF388E3C).copy(alpha = 0.16f)
                                DiffLineKind.REMOVED -> colors.errorContainer.copy(alpha = 0.35f)
                                DiffLineKind.HEADER -> colors.surfaceVariant
                                DiffLineKind.CONTEXT -> Color.Transparent
                            }
                            val foreground = when (kind) {
                                DiffLineKind.ADDED -> if (colors.surface.luminance() < 0.5f)
                                    Color(0xFFA5D6A7) else Color(0xFF1B5E20)
                                DiffLineKind.REMOVED -> colors.error
                                else -> colors.onSurface
                            }
                            Text(
                                line.ifEmpty { " " },
                                Modifier
                                    .fillMaxWidth()
                                    .background(background)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                fontFamily = codeFontFamily,
                                fontSize = 11.sp,
                                softWrap = false,
                                color = foreground,
                                fontWeight = if (kind == DiffLineKind.HEADER) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmRestore,
                enabled = canRestore,
                shape = UNIT_CONTROL_SHAPE,
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary)
            ) {
                Text(uiText("復元する"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = UNIT_CONTROL_SHAPE) {
                Text(uiText("キャンセル"))
            }
        }
    )
}
