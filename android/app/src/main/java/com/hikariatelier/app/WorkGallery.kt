package com.hikariatelier.app

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import java.util.Collections
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONTokener

/** Disposable UI cache; never part of works.json or exported work data. */
internal fun workPreviewFile(cacheDir: File, id: String): File {
    val key = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
        .joinToString("") { "%02x".format(it) }
    return File(cacheDir, "work-previews/$key.png")
}

internal fun captureWorkPreview(view: WebView, onFailure: () -> Unit = {}, onResult: (String) -> Unit) {
    if (previewCaptures.put(view, true) != null) {
        onFailure()
        return
    }
    // Copy the canvas without resizing it or changing its drawing/animation state.
    view.evaluateJavascript("""
        (() => {
            try {
                const source = document.querySelector('canvas.p5Canvas') || document.querySelector('canvas');
                if (!source || !source.width || !source.height) return null;
                const scale = Math.min(1, 480 / Math.max(source.width, source.height));
                const copy = document.createElement('canvas');
                copy.width = Math.max(1, Math.round(source.width * scale));
                copy.height = Math.max(1, Math.round(source.height * scale));
                copy.getContext('2d').drawImage(source, 0, 0, copy.width, copy.height);
                return copy.toDataURL('image/png');
            } catch (_) { return null; }
        })()
    """.trimIndent()) { result ->
        previewCaptures.remove(view)
        val data = runCatching { JSONTokener(result).nextValue() as? String }.getOrNull()
        if (data != null && data.startsWith("data:image/png;base64,")) onResult(data.substringAfter(','))
        else onFailure()
    }
}

private val previewCaptures = java.util.WeakHashMap<WebView, Boolean>()
private val previewWriteMutex = Mutex()
internal suspend fun storeWorkPreview(
    file: File, encoded: String, expectedModified: Long? = null, fingerprint: String? = null,
    allowOverwriteManual: Boolean = false
): Boolean {
    val bytes = withContext(Dispatchers.Default) { runCatching { Base64.decode(encoded, Base64.DEFAULT) }.getOrNull() }
        ?: return false
    return storeWorkPreviewBytes(file, bytes, expectedModified, fingerprint, allowOverwriteManual)
}

internal suspend fun clearWorkPreview(file: File): Boolean = withContext(Dispatchers.IO) {
    previewWriteMutex.withLock {
        val existed = file.exists() || thumbnailStampFile(file).exists()
        file.delete()
        thumbnailStampFile(file).delete()
        existed
    }
}

internal suspend fun storeWorkPreviewBytes(
    file: File, bytes: ByteArray, expectedModified: Long? = null, fingerprint: String? = null,
    allowOverwriteManual: Boolean = false
): Boolean = withContext(Dispatchers.IO) {
    // Reject broken or unexpectedly large renderer output before publishing disposable data.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth !in 1..480 || bounds.outHeight !in 1..480) return@withContext false
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext false
    val visible = try {
        if (!bitmap.hasAlpha()) true else {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            pixels.any { it ushr 24 != 0 }
        }
    } finally { bitmap.recycle() }
    if (!visible) return@withContext false
    previewWriteMutex.withLock {
        if (!allowOverwriteManual && hasManualThumbnail(file)) return@withLock false
        val previousModified = file.lastModified()
        if (expectedModified != null && previousModified != expectedModified) return@withLock false
        runCatching {
            file.parentFile?.mkdirs()
            val atomic = android.util.AtomicFile(file)
            val stream = atomic.startWrite()
            try { stream.write(bytes); atomic.finishWrite(stream) }
            catch (error: Exception) { atomic.failWrite(stream); throw error }
            // A timestamp also protects against two captures finishing in the same millisecond.
            file.setLastModified(maxOf(System.currentTimeMillis(), previousModified + 1))
            val stamp = thumbnailStampFile(file)
            if (fingerprint == null) stamp.delete() else {
                val stampAtomic = android.util.AtomicFile(stamp)
                val stampStream = stampAtomic.startWrite()
                try {
                    stampStream.write("$fingerprint\n${file.length()}\n${file.lastModified()}\n".toByteArray())
                    stampAtomic.finishWrite(stampStream)
                } catch (error: Exception) { stampAtomic.failWrite(stampStream); throw error }
            }
            val files = file.parentFile?.listFiles { candidate -> candidate.name.matches(Regex("[a-f0-9]{64}\\.png")) }
                .orEmpty().sortedByDescending { it.lastModified() }
            var total = 0L
            var autoCount = 0
            files.forEach { candidate ->
                if (hasManualThumbnail(candidate)) return@forEach
                total += candidate.length()
                autoCount++
                if (autoCount > 120 || total > 32L * 1024 * 1024) {
                    candidate.delete(); thumbnailStampFile(candidate).delete()
                }
            }
        }.isSuccess
    }
}

/** Interaction state stays with the workspace while either orientation changes surfaces. */
@Stable
internal class WorkGalleryState internal constructor(
    searchingState: MutableState<Boolean>,
    queryState: MutableState<String>,
    selectedTagState: MutableState<String?>,
    gridState: MutableState<LazyGridState>,
    selectingState: MutableState<Boolean>,
    selectedIdsState: MutableState<Set<String>>,
    selectedFolderState: MutableState<String?> = mutableStateOf(null),
    sidePanelExpandedState: MutableState<Boolean> = mutableStateOf(true),
    searchAllFoldersState: MutableState<Boolean> = mutableStateOf(false),
    showManageAllTagsDialogState: MutableState<Boolean> = mutableStateOf(false)
) {
    var gridState by gridState
        private set
    var searching by searchingState
    var query by queryState
    var selectedTag by selectedTagState
    var selecting by selectingState
    var selectedIds by selectedIdsState
    var selectedFolder by selectedFolderState
        private set
    var sidePanelExpanded by sidePanelExpandedState
    var searchAllFolders by searchAllFoldersState
    fun inFolder(work: Work): Boolean = if (selectedFolder == SAMPLE_FOLDER) work.isSample
        else !work.isSample && (selectedFolder == null || work.folderName == selectedFolder)
    fun matchesScope(work: Work): Boolean =
        if (searching && query.isNotBlank() && searchAllFolders) true else inFolder(work)
    fun changeFolder(folder: String?) {
        if (selectedFolder != folder) {
            // LazyGridState also owns item animation state. A different collection
            // must not inherit disappearing cards, row heights or a pending scroll.
            gridState = LazyGridState()
            jumpWorkId = null
        }
        selectedFolder = folder; selectedTag = null; cardMenuWorkId = null; finishSelection()
    }
    var jumpWorkId by mutableStateOf<String?>(null)
    var jumpSequence by mutableIntStateOf(0)

    fun startSelection(id: String) {
        selecting = true
        selectedIds = setOf(id)
        cardMenuWorkId = null
    }
    fun toggleSelected(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }
    fun finishSelection() { selecting = false; selectedIds = emptySet() }
    fun jumpToWork(id: String) {
        closeSearch()
        selectedTag = null
        jumpWorkId = id
        jumpSequence++
    }

    var sorting by mutableStateOf(false)
    var cardMenuWorkId by mutableStateOf<String?>(null)
    var showManageAllTagsDialog by showManageAllTagsDialogState

    fun closeSearch() {
        searching = false
        query = ""
        searchAllFolders = false
    }
}

@Composable
internal fun rememberWorkGalleryState(): WorkGalleryState {
    val searching = rememberSaveable { mutableStateOf(false) }
    val query = rememberSaveable { mutableStateOf("") }
    val selectedTag = rememberSaveable { mutableStateOf<String?>(null) }
    val grid = rememberSaveable(stateSaver = LazyGridState.Saver) { mutableStateOf(LazyGridState()) }
    val selecting = rememberSaveable { mutableStateOf(false) }
    val selectedIds = rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }
    val selectedFolder = rememberSaveable { mutableStateOf<String?>(null) }
    val sidePanelExpanded = rememberSaveable { mutableStateOf(true) }
    val searchAllFolders = rememberSaveable { mutableStateOf(false) }
    val showManageAllTagsDialog = rememberSaveable { mutableStateOf(false) }
    return remember {
        WorkGalleryState(
            searching, query, selectedTag, grid, selecting, selectedIds, selectedFolder,
            sidePanelExpanded, searchAllFolders, showManageAllTagsDialog
        )
    }
}

/** Shared actions with compact portrait and larger landscape touch targets. */
@Composable
internal fun WorkGalleryActions(
    state: WorkGalleryState,
    onDismiss: () -> Unit,
    text: (String) -> String,
    modifier: Modifier = Modifier,
    sort: String = "更新順",
    onSort: (String) -> Unit = {},
    buttonSize: Dp = 38.dp,
    busy: Boolean = false,
    canDeleteSelection: Boolean = true,
    onTagSelection: () -> Unit = {},
    onExportSelection: () -> Unit = {},
    onDeleteSelection: () -> Unit = {},
    onMoveSelection: () -> Unit = {},
    showManageTags: Boolean = true
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (state.selecting) {
            val enabled = state.selectedIds.isNotEmpty() && !busy
            IconButton(onClick = onMoveSelection, enabled = enabled, shape = UNIT_CONTROL_SHAPE, modifier = Modifier.size(buttonSize)) {
                Icon(painterResource(R.drawable.ic_folder_code), text("フォルダーへ移動"), Modifier.size(19.dp))
            }
            IconButton(onClick = onTagSelection, enabled = enabled, shape = UNIT_CONTROL_SHAPE, modifier = Modifier.size(buttonSize)) {
                Icon(painterResource(R.drawable.ic_tag), text("選択した作品にタグ付け"), Modifier.size(19.dp))
            }
            IconButton(onClick = onExportSelection, enabled = enabled, shape = UNIT_CONTROL_SHAPE, modifier = Modifier.size(buttonSize)) {
                Icon(painterResource(R.drawable.ic_save), text("選択した作品を書き出す"), Modifier.size(19.dp))
            }
            IconButton(onClick = onDeleteSelection, enabled = enabled && canDeleteSelection,
                shape = UNIT_CONTROL_SHAPE, modifier = Modifier.size(buttonSize)) {
                Icon(painterResource(R.drawable.ic_delete), text("選択した作品を削除"), Modifier.size(19.dp))
            }
            IconButton(onClick = { state.finishSelection() }, enabled = !busy, shape = UNIT_CONTROL_SHAPE, modifier = Modifier.size(buttonSize)) {
                Icon(painterResource(R.drawable.ic_close), text("選択を終了"), Modifier.size(19.dp))
            }
        } else WorkGalleryActionButtons(state, onDismiss, text, sort, onSort, showManageTags, Modifier.size(buttonSize))
    }
}

@Composable
private fun WorkGalleryActionButtons(
    state: WorkGalleryState,
    onDismiss: () -> Unit,
    text: (String) -> String,
    sort: String,
    onSort: (String) -> Unit,
    showManageTags: Boolean,
    buttonModifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    if (showManageTags) {
        IconButton(onClick = { state.showManageAllTagsDialog = true }, shape = UNIT_CONTROL_SHAPE, modifier = buttonModifier) {
            Icon(painterResource(R.drawable.ic_tag), text("タグの管理"), Modifier.size(19.dp))
        }
    }
    IconButton(onClick = {
        if (state.searching) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            state.closeSearch()
        } else state.searching = true
    },
        shape = UNIT_CONTROL_SHAPE,
        modifier = buttonModifier) {
        Icon(
            painterResource(R.drawable.ic_search),
            text("作品名で検索"),
            Modifier.size(19.dp),
            tint = if (state.searching) MaterialTheme.colorScheme.primary else LocalContentColor.current
        )
    }
    Box {
        IconButton(onClick = { state.sorting = true }, shape = UNIT_CONTROL_SHAPE, modifier = buttonModifier) {
            Icon(painterResource(R.drawable.ic_sort),
                text("並び替え"), Modifier.size(19.dp))
        }
        UnitDropdownMenu(expanded = state.sorting, onDismissRequest = { state.sorting = false }) {
            listOf("更新順", "最近開いた順", "名前順").forEach { value ->
                DropdownMenuItem(text = { Text(text(value)) },
                    modifier = Modifier.semantics { selected = sort == value },
                    trailingIcon = { if (sort == value) Text("✓") },
                    onClick = { onSort(value); state.sorting = false })
            }
        }
    }
    IconButton(onClick = onDismiss, shape = UNIT_CONTROL_SHAPE, modifier = buttonModifier) {
        Icon(painterResource(R.drawable.ic_close), text("閉じる"), Modifier.size(19.dp))
    }
}

/** Search shares focus/IME handling, whether it sits in the body or the landscape header. */
@Composable
internal fun WorkGallerySearch(
    state: WorkGalleryState,
    text: (String) -> String,
    interactive: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(interactive) {
        if (interactive) {
            withFrameNanos { }
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    if (compact) {
        Surface(
            modifier = modifier.height(34.dp),
            shape = UNIT_CONTROL_SHAPE,
            color = colors.surface,
            border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.6f))
        ) {
            Row(
                Modifier.fillMaxSize().padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    painterResource(R.drawable.ic_search),
                    null,
                    Modifier.size(15.dp),
                    tint = colors.onSurfaceVariant
                )
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.query.isEmpty()) {
                        Text(
                            text("作品名・タグ・コードで検索"),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = state.query,
                        onValueChange = { state.query = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        textStyle = TextStyle(
                            color = colors.onSurface,
                            fontSize = 13.sp
                        ),
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                        })
                    )
                }
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { state.query = "" }, shape = UNIT_COMPACT_CONTROL_SHAPE, modifier = Modifier.size(26.dp)) {
                        Icon(painterResource(R.drawable.ic_close), text("検索をクリア"), Modifier.size(15.dp))
                    }
                }
            }
        }
        return
    }
    Surface(
        modifier = modifier.height(42.dp),
        shape = UNIT_CONTROL_SHAPE,
        color = colors.surface,
        border = BorderStroke(UNIT_BORDER_WIDTH, colors.primary.copy(alpha = 0.65f))
    ) {
        Row(
            Modifier.fillMaxSize().padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                painterResource(R.drawable.ic_search),
                null,
                Modifier.size(16.dp),
                tint = colors.onSurfaceVariant
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (state.query.isEmpty()) {
                    Text(
                        text("作品名・タグ・コードで検索"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = state.query,
                    onValueChange = { state.query = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = colors.onSurface,
                        fontSize = 14.sp
                    ),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                    })
                )
            }
            if (state.query.isNotEmpty()) {
                IconButton(
                    onClick = { state.query = "" },
                    shape = UNIT_COMPACT_CONTROL_SHAPE,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(painterResource(R.drawable.ic_close), text("検索をクリア"), Modifier.size(16.dp))
                }
            }
        }
    }
}

/** Gallery body; actions live in the workspace toolbar for each orientation. */
@Composable
internal fun InlineWorkGallery(
    works: List<Work>, activeId: String, unsaved: Boolean,
    sort: String, cacheDir: File, previewRevision: Int,
    updatedPreviewId: String?,
    text: (String) -> String,
    onOpen: (Work, Boolean) -> Unit, onAdd: () -> Unit,
    state: WorkGalleryState,
    images: PreviewImageRepository,
    modifier: Modifier = Modifier,
    onTogglePin: ((Work) -> Unit)? = null,
    onEditTags: ((Work) -> Unit)? = null,
    onDeleteGlobalTag: ((String) -> Unit)? = null,
    busy: Boolean = false,
    onRename: (Work) -> Unit = {},
    onDuplicate: (Work) -> Unit = {},
    onDelete: (Work) -> Unit = {},
    onActiveThumbnailBounds: (Rect?) -> Unit = {},
    onPrepareOpen: (Work, Bitmap?, Rect?) -> Unit = { _, _, _ -> },
    morphWorkId: String? = activeId,
    suppressMorphThumbnail: Boolean = false,
    morphProgress: Float = 0f,
    folders: List<String> = emptyList(),
    tabs: List<String> = emptyList(),
    onManageFolders: () -> Unit = {},
    onMove: (Work) -> Unit = {},
    onReorderTabs: (List<String>) -> Unit = {},
    previewRevisions: Map<String, Int> = emptyMap(),
    onThumbnailPriority: (List<String>) -> Unit = {},
    onThumbnailScrolling: (Boolean) -> Unit = {},
    navigationWhileBusy: Boolean = false,
    landscapeHeader: (@Composable (Int) -> Unit)? = null,
    onOpenCodeMatch: ((Work, GalleryCodeMatch, String) -> Unit)? = null,
    onResetThumbnail: ((Work) -> Unit)? = null
) {
    WorkGalleryContent(works, activeId, unsaved, sort, cacheDir, previewRevision, updatedPreviewId,
        text, onOpen, onAdd, state, modifier, MaterialTheme.colorScheme.background, onTogglePin,
        onEditTags, onDeleteGlobalTag, busy, onRename, onDuplicate, onDelete,
        morphWorkId, onActiveThumbnailBounds, suppressMorphThumbnail, morphProgress, folders, tabs, onManageFolders, onMove, onReorderTabs, previewRevisions, onThumbnailPriority, images, onThumbnailScrolling, navigationWhileBusy, onPrepareOpen, landscapeHeader, onOpenCodeMatch, onResetThumbnail)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkGalleryContent(
    works: List<Work>, activeId: String, unsaved: Boolean,
    sort: String, cacheDir: File, previewRevision: Int,
    updatedPreviewId: String?,
    text: (String) -> String,
    onOpen: (Work, Boolean) -> Unit, onAdd: () -> Unit,
    state: WorkGalleryState,
    modifier: Modifier,
    background: Color,
    onTogglePin: ((Work) -> Unit)?,
    onEditTags: ((Work) -> Unit)?,
    onDeleteGlobalTag: ((String) -> Unit)?,
    busy: Boolean,
    onRename: (Work) -> Unit,
    onDuplicate: (Work) -> Unit,
    onDelete: (Work) -> Unit,
    morphWorkId: String?,
    onActiveThumbnailBounds: (Rect?) -> Unit,
    suppressMorphThumbnail: Boolean = false,
    morphProgress: Float = 0f,
    folders: List<String> = emptyList(),
    tabs: List<String> = emptyList(),
    onManageFolders: () -> Unit = {},
    onMove: (Work) -> Unit = {},
    onReorderTabs: (List<String>) -> Unit = {},
    previewRevisions: Map<String, Int> = emptyMap(),
    onThumbnailPriority: (List<String>) -> Unit = {},
    images: PreviewImageRepository,
    onThumbnailScrolling: (Boolean) -> Unit,
    navigationWhileBusy: Boolean,
    onPrepareOpen: (Work, Bitmap?, Rect?) -> Unit,
    landscapeHeader: (@Composable (Int) -> Unit)? = null,
    onOpenCodeMatch: ((Work, GalleryCodeMatch, String) -> Unit)? = null,
    onResetThumbnail: ((Work) -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val keyboardVisible = WindowInsets.ime.getBottom(density) > 0
    val interactive = morphProgress >= 1f

    fun finishSearchInput() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    BackHandler(enabled = interactive && state.searching && !keyboardVisible) {
        finishSearchInput()
        state.closeSearch()
    }
    BackHandler(enabled = interactive && state.selecting && !keyboardVisible) {
        if (!busy) state.finishSelection()
    }
    LaunchedEffect(works) {
        state.selectedIds = state.selectedIds.intersect(works.filterNot { it.isSample }.map { it.id }.toSet())
    }
    val gridState = state.gridState
    val currentBoundsCallback by rememberUpdatedState(onActiveThumbnailBounds)
    LaunchedEffect(state.selectedFolder, folders) {
        if (state.selectedFolder != null && state.selectedFolder != SAMPLE_FOLDER &&
            state.selectedFolder != "" && state.selectedFolder !in folders) state.changeFolder(null)
    }
    val allTags = remember(works, state.selectedFolder) {
        works.filter(state::inFolder).flatMap { it.tags }.distinct().sorted()
    }

    val galleryContext = androidx.compose.ui.platform.LocalContext.current
    val workDatabase = remember(galleryContext) { WorkDatabase.getInstance(galleryContext) }
    val ftsMatchedIds by produceState(emptySet<String>(), state.query, works) {
        val q = state.query.trim()
        if (q.isEmpty()) {
            value = emptySet()
        } else {
            kotlinx.coroutines.delay(75)
            value = withContext(Dispatchers.IO) {
                runCatching { workDatabase.searchWorkIds(q) }.getOrDefault(emptySet())
            }
        }
    }
    val codeMatches by produceState(emptyMap<String, GalleryCodeMatch>(), state.query, works) {
        val q = state.query.trim()
        if (q.isEmpty()) {
            value = emptyMap()
        } else {
            kotlinx.coroutines.delay(75)
            value = withContext(Dispatchers.IO) {
                val fromDb = runCatching { workDatabase.searchCodeMatches(q) }.getOrDefault(emptyMap())
                val merged = linkedMapOf<String, GalleryCodeMatch>()
                merged.putAll(fromDb)
                works.forEach { work ->
                    if (work.bodyLoaded) {
                        val sources = buildMap {
                            put("sketch.js", work.code)
                            putAll(work.files)
                        }
                        val exact = findFirstCodeMatchInSources(work.id, sources, q)
                        if (exact != null) merged[work.id] = exact else merged.remove(work.id)
                    }
                }
                merged
            }
        }
    }
    val recentRevision = RecentWorks.revision
    val visibleWorks = remember(works, sort, state.query, state.selectedTag, state.selectedFolder, state.searchAllFolders, recentRevision, ftsMatchedIds) {
        val trimmed = state.query.trim()
        val scoped = works.filter(state::matchesScope)
        val byTag = if (state.selectedTag != null) {
            scoped.filter { work -> work.tags.any { it.equals(state.selectedTag, ignoreCase = true) } }
        } else scoped
        val filtered = if (trimmed.isEmpty()) byTag else byTag.filter { work ->
            matchesGalleryQuery(work, trimmed, ftsMatchedIds)
        }
        val baseComparator: Comparator<Work> = if (sort == "名前順") {
            Comparator { a, b -> a.title.lowercase().compareTo(b.title.lowercase()) }
        } else if (sort == "最近開いた順") {
            Comparator { a, b ->
                val opened = RecentWorks.lastOpened(galleryContext, b.id).compareTo(RecentWorks.lastOpened(galleryContext, a.id))
                if (opened != 0) opened else b.updatedAt.compareTo(a.updatedAt)
            }
        } else {
            Comparator { a, b -> b.updatedAt.compareTo(a.updatedAt) }
        }
        filtered.sortedWith(Comparator { a, b ->
            if (a.isPinned != b.isPinned) {
                if (a.isPinned) -1 else 1
            } else {
                baseComparator.compare(a, b)
            }
        })
    }

    val currentPriorityCallback by rememberUpdatedState(onThumbnailPriority)
    LaunchedEffect(gridState, visibleWorks) {
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo.map { it.index }.filter { it in visibleWorks.indices }
            val nearby = if (visible.isEmpty()) visibleWorks.indices.take(6) else
                (visible.min()..(visible.max() + 4).coerceAtMost(visibleWorks.lastIndex)).toList()
            (visible + nearby).distinct().map { visibleWorks[it].id }
        }.collect { currentPriorityCallback(it) }
    }
    val currentScrollingCallback by rememberUpdatedState(onThumbnailScrolling)
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.isScrollInProgress }.collect { currentScrollingCallback(it) }
    }
    DisposableEffect(Unit) { onDispose { currentPriorityCallback(emptyList()); currentScrollingCallback(false) } }
    // Decode only nearby images; the repository joins duplicate requests from other consumers.
    LaunchedEffect(gridState, visibleWorks, images) {
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo.map { it.index }.filter { it in visibleWorks.indices }
            if (visible.isEmpty()) visibleWorks.indices.take(6) else
                (visible.min()..(visible.max() + 4).coerceAtMost(visibleWorks.lastIndex)).toList()
        }.collectLatest { indices ->
            images.prefetch(indices.map { visibleWorks[it] })
        }
    }

    LaunchedEffect(state.jumpSequence, visibleWorks, gridState) {
        val index = visibleWorks.indexOfFirst { it.id == state.jumpWorkId }
        if (state.jumpSequence > 0 && index >= 0) {
            gridState.animateScrollToItem(index)
            state.jumpWorkId = null
        }
    }
    LaunchedEffect(allTags, state.selectedTag) {
        val selected = state.selectedTag
        if (selected != null && allTags.none { it.equals(selected, ignoreCase = true) }) state.selectedTag = null
    }
    if (morphWorkId != null) {
        DisposableEffect(morphWorkId, gridState) {
            onDispose { currentBoundsCallback(null) }
        }
        LaunchedEffect(morphWorkId, gridState) {
            snapshotFlow { gridState.layoutInfo.visibleItemsInfo.any { it.key == morphWorkId } }
                .collect { visible -> if (!visible) currentBoundsCallback(null) }
        }
    }
    val effectiveTabs = remember(tabs, folders) {
        if (tabs.isNotEmpty()) tabs else (listOf(SAMPLE_FOLDER) + (if (folders.isNotEmpty()) listOf("") + folders else emptyList()))
    }
    val folderCounts = remember(works, effectiveTabs) {
        buildMap<String?, Int> {
            put(null, works.count { !it.isSample })
            effectiveTabs.forEach { tab ->
                put(tab, when (tab) {
                    SAMPLE_FOLDER -> works.count { it.isSample }
                    "" -> works.count { !it.isSample && it.folderName.isEmpty() }
                    else -> works.count { !it.isSample && it.folderName == tab }
                })
            }
        }
    }
    val scopedTagCounts = remember(works, state.selectedFolder) {
        works.filter(state::inFolder).flatMap { it.tags }.groupingBy { it }.eachCount()
    }

    @Composable
    fun BoxWithConstraintsScope.GalleryGrid(
        topPadding: Dp = if (landscape) 8.dp else 16.dp,
        bottomPadding: Dp = if (landscape) 16.dp else 88.dp,
        startInset: Dp = 0.dp,
        endInset: Dp = 0.dp
    ) {
        val isLandscapeSampleView = landscape && state.selectedFolder == SAMPLE_FOLDER
        val columnCount = when {
            isLandscapeSampleView -> landscapeSampleColumnCount(maxWidth.value, configuration.fontScale)
            landscape -> landscapeSquareColumnCount(maxWidth.value, configuration.fontScale)
            else -> galleryColumnCount(maxWidth.value, configuration.fontScale, false)
        }
        val horizontalPadding = if (landscape) 2.dp else 16.dp
        val itemGap = if (isLandscapeSampleView) 12.dp else 14.dp
        val cardWidth = ((maxWidth - horizontalPadding * 2 - itemGap * (columnCount - 1)) / columnCount).coerceAtLeast(1.dp)
        // Always keep 1:1 square thumbnails; only shrink the square side if the IME compresses landscape height.
        val compactSquareSize = if (landscape && !isLandscapeSampleView && keyboardVisible) {
            minOf(cardWidth, (maxHeight - 44.dp).coerceAtLeast(64.dp))
        } else null
        val sampleThumbSize = if (keyboardVisible) 64.dp else if (cardWidth >= 260.dp) 90.dp else 82.dp
        val textMeasurer = rememberTextMeasurer()
        val sampleGuideStyle = LocalTextStyle.current.copy(
            fontSize = 11.5.sp,
            lineHeight = 16.sp
        )
        val sampleTitleStyle = LocalTextStyle.current.copy(
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold
        )
        val uniformSampleCardHeight: Dp = if (isLandscapeSampleView) {
            val textColWidthPx = with(density) {
                (cardWidth - 20.dp - sampleThumbSize - 12.dp).coerceAtLeast(48.dp).roundToPx()
            }
            val guides = visibleWorks.mapNotNull { work -> sampleGuide(work)?.let { text(it) } }
            remember(guides, textColWidthPx, sampleGuideStyle, sampleTitleStyle, sampleThumbSize, density) {
                val titleHeightPx = textMeasurer.measure(
                    text = AnnotatedString("Agあ"),
                    style = sampleTitleStyle,
                    maxLines = 1
                ).size.height
                val maxGuideHeightPx = guides.maxOfOrNull { guide ->
                    textMeasurer.measure(
                        text = AnnotatedString(guide),
                        style = sampleGuideStyle,
                        constraints = Constraints(maxWidth = textColWidthPx)
                    ).size.height
                } ?: 0
                with(density) {
                    val headerHeight = maxOf(26.dp, titleHeightPx.toDp())
                    val contentHeight = headerHeight + (if (maxGuideHeightPx > 0) 4.dp + maxGuideHeightPx.toDp() else 0.dp)
                    maxOf(sampleThumbSize, contentHeight) + 24.dp
                }
            }
        } else 0.dp
        val thumbShape = UNIT_CARD_SHAPE
        if (visibleWorks.isEmpty()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .widthIn(max = 320.dp),
                shape = UNIT_SHAPE,
                color = colors.surfaceContainerLow,
                border = BorderStroke(UNIT_BORDER_WIDTH, colors.outlineVariant.copy(alpha = 0.7f))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(UNIT_CONTROL_SHAPE)
                            .background(colors.primary.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painterResource(if (state.searching) R.drawable.ic_search else R.drawable.ic_folder_code),
                            null,
                            Modifier.size(22.dp),
                            tint = colors.primary
                        )
                    }
                    Text(
                        text("一致する作品がありません"),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface
                    )
                    if (state.searching && state.query.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = { state.query = "" },
                                shape = UNIT_CONTROL_SHAPE
                            ) {
                                Text(text("検索をクリア"))
                            }
                            if (!state.searchAllFolders && state.selectedFolder != null) {
                                OutlinedButton(
                                    onClick = { state.searchAllFolders = true },
                                    shape = UNIT_CONTROL_SHAPE
                                ) {
                                    Text(text("すべての作品から検索"))
                                }
                            }
                        }
                    }
                }
            }
        }
        key(state.selectedFolder to state.searchAllFolders) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columnCount),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = horizontalPadding + startInset,
                    end = horizontalPadding + endInset,
                    top = topPadding,
                    bottom = bottomPadding
                ),
                horizontalArrangement = Arrangement.spacedBy(itemGap),
                verticalArrangement = Arrangement.spacedBy(if (isLandscapeSampleView) 12.dp else if (landscape) 16.dp else 20.dp)
            ) {
                items(visibleWorks, key = { it.id }, contentType = { if (it.isSample) "sample_card" else "work_card" }) { work ->
                    val isSelected = if (state.selecting) work.id in state.selectedIds else work.id == activeId
                    val isActiveWork = work.id == activeId
                    val workPreviewRev = previewRevisions[work.id] ?: if (work.id == updatedPreviewId) previewRevision else 0
                    val hasManualCover by produceState(
                        initialValue = !work.isSample && (images.peekManualThumbnail(work.id) == true),
                        work.id,
                        work.isSample,
                        workPreviewRev,
                        images
                    ) {
                        value = if (work.isSample) false else images.isManualThumbnail(work.id)
                    }
                    val codeMatch = if (state.query.isNotBlank()) codeMatches[work.id] else null
                    val bitmap by produceState(images.peek(work.id), work.id, work, images, workPreviewRev) {
                        val sampleInput = if (work.isSample) capturePreviewRun(work, work.code, work.files, work.assets, token = "") else null
                        val filename = images.file(work.id).name
                        images.changes.filter { it == null || it == filename }.onStart { emit(null) }.collectLatest {
                            val loaded = images.load(work.id, work, sampleInput)
                            // Keep the current image while a replacement is being generated.
                            if (loaded != null || value == null) value = loaded
                        }
                    }
                    var thumbnailBounds by remember(work.id) { mutableStateOf<Rect?>(null) }
                    fun openWork(openMenu: Boolean) {
                        onPrepareOpen(work, bitmap, thumbnailBounds)
                        onOpen(work, openMenu)
                    }

                    @Composable
                    fun WorkCardMenuButton(size: Dp, iconSize: Dp) {
                        Box {
                            IconButton(
                                onClick = { state.cardMenuWorkId = work.id },
                                enabled = !busy && !state.selecting,
                                shape = if (size <= 32.dp) UNIT_COMPACT_CONTROL_SHAPE else UNIT_CONTROL_SHAPE,
                                modifier = Modifier.size(size)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_more_vertical),
                                    contentDescription = text("作品メニュー"),
                                    modifier = Modifier.size(iconSize),
                                    tint = colors.onSurfaceVariant.copy(alpha = 0.65f)
                                )
                            }
                            UnitDropdownMenu(
                                expanded = state.cardMenuWorkId == work.id,
                                onDismissRequest = { state.cardMenuWorkId = null }
                            ) {
                                Text(workGalleryDetails(work),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    color = colors.onSurfaceVariant, fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace)
                                HorizontalDivider()
                                if (work.isSample) {
                                    DropdownMenuItem(text = { Text(text("コピーして編集")) },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_duplicate), null, Modifier.size(18.dp)) },
                                        onClick = { state.cardMenuWorkId = null; onDuplicate(work) })
                                } else {
                                    DropdownMenuItem(text = { Text(text("選択")) },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_select), null, Modifier.size(18.dp)) },
                                        onClick = { finishSearchInput(); state.startSelection(work.id) })
                                    DropdownMenuItem(text = { Text(text("名前変更")) },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_rename), null, Modifier.size(18.dp)) },
                                        onClick = { finishSearchInput(); state.cardMenuWorkId = null; onRename(work) })
                                    DropdownMenuItem(text = { Text(text("複製")) },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_duplicate), null, Modifier.size(18.dp)) },
                                        onClick = { state.cardMenuWorkId = null; onDuplicate(work) })
                                    DropdownMenuItem(text = { Text(text("削除")) }, enabled = works.count { !it.isSample } > 1,
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(18.dp)) },
                                        onClick = { finishSearchInput(); state.cardMenuWorkId = null; onDelete(work) })
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(if (work.isPinned) text("ピン留め解除") else text("ピン留め")) },
                                        leadingIcon = {
                                            Icon(
                                                painterResource(if (work.isPinned) R.drawable.ic_pin_filled else R.drawable.ic_pin),
                                                null,
                                                tint = colors.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            state.cardMenuWorkId = null
                                            onTogglePin?.invoke(work)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(text("タグを編集")) },
                                        leadingIcon = {
                                            Icon(
                                                painterResource(R.drawable.ic_tag),
                                                null,
                                                tint = colors.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        onClick = {
                                            state.cardMenuWorkId = null
                                            onEditTags?.invoke(work)
                                        }
                                    )
                                    DropdownMenuItem(text = { Text(text("フォルダーへ移動")) },
                                        leadingIcon = { Icon(painterResource(R.drawable.ic_folder_code), null, Modifier.size(18.dp)) },
                                        onClick = { state.cardMenuWorkId = null; onMove(work) })
                                    if (hasManualCover && onResetThumbnail != null) {
                                        DropdownMenuItem(text = { Text(text("自動サムネイルに戻す")) },
                                            leadingIcon = { Icon(painterResource(R.drawable.ic_restore), null, Modifier.size(18.dp)) },
                                            onClick = { state.cardMenuWorkId = null; onResetThumbnail(work) })
                                    }
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(text("開く")) },
                                    leadingIcon = {
                                        Icon(
                                            painterResource(R.drawable.ic_code),
                                            null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    onClick = {
                                        state.cardMenuWorkId = null
                                        openWork(false)
                                    }
                                )
                            }
                        }
                    }

                    if (isLandscapeSampleView) {
                        val cardShape = RoundedCornerShape(14.dp)
                        val innerThumbShape = RoundedCornerShape(10.dp)
                        val cardBorderColor by animateColorAsState(
                            targetValue = if (isSelected) colors.primary else colors.outlineVariant.copy(alpha = 0.75f),
                            animationSpec = tween(ATELIER_EXIT_MS),
                            label = "sampleCardBorder"
                        )
                        val (pressModifier, pressScale) = rememberAtelierPressScale(enabled = !busy)
                        Row(
                            modifier = Modifier
                                .animateItem(placementSpec = atelierSpring())
                                .then(pressModifier)
                                .graphicsLayer {
                                    scaleX = pressScale
                                    scaleY = pressScale
                                }
                                .fillMaxWidth()
                                .heightIn(min = uniformSampleCardHeight)
                                .clip(cardShape)
                                .background(colors.surface)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = cardBorderColor,
                                    shape = cardShape
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (!busy || navigationWhileBusy) openWork(false)
                                    },
                                    onLongClickLabel = text("作品メニュー"),
                                    onLongClick = { if (!busy) state.cardMenuWorkId = work.id }
                                )
                                .semantics { selected = isSelected }
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                Modifier
                                    .size(sampleThumbSize)
                                    .graphicsLayer {
                                        alpha = if (suppressMorphThumbnail && work.id == morphWorkId) 0f else 1f
                                    }
                                    .onGloballyPositioned { coordinates ->
                                        if (pressScale >= 0.999f) {
                                            val visible = gridState.layoutInfo.visibleItemsInfo.any { it.key == work.id }
                                            val bounds = coordinates.boundsInRoot()
                                            val fullyVisible = bounds.width >= coordinates.size.width - 1f &&
                                                bounds.height >= coordinates.size.height - 1f
                                            thumbnailBounds = bounds.takeIf { visible && fullyVisible && it.usableGalleryBounds() }
                                            if (work.id == morphWorkId) currentBoundsCallback(thumbnailBounds)
                                        }
                                    }
                                    .clip(innerThumbShape)
                                    .background(colors.background)
                                    .border(1.dp, colors.outlineVariant.copy(alpha = 0.55f), innerThumbShape),
                                contentAlignment = Alignment.Center
                            ) {
                                bitmap?.let {
                                    Image(it.asImageBitmap(), text("作品プレビュー"),
                                        Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                } ?: Icon(
                                    painterResource(R.drawable.ic_code),
                                    text("プレビュー未作成"),
                                    Modifier.size(18.dp),
                                    tint = colors.outlineVariant
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (isActiveWork) {
                                        Box(
                                            Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (unsaved) colors.tertiary else colors.primary)
                                        )
                                    }
                                    Text(
                                        if (work.isSample) text(work.title) else work.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = sampleTitleStyle,
                                        color = colors.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    WorkCardMenuButton(size = 26.dp, iconSize = 14.dp)
                                }
                                sampleGuide(work)?.let { guide ->
                                    Text(
                                        text(guide),
                                        color = colors.onSurfaceVariant,
                                        style = sampleGuideStyle,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (codeMatch != null) {
                                    GalleryCodeMatchBadge(
                                        match = codeMatch,
                                        colors = colors,
                                        modifier = Modifier.padding(top = 4.dp),
                                        onClick = {
                                            if (!busy || navigationWhileBusy) {
                                                finishSearchInput()
                                                onPrepareOpen(work, bitmap, thumbnailBounds)
                                                if (onOpenCodeMatch != null) onOpenCodeMatch(work, codeMatch, state.query.trim())
                                                else onOpen(work, false)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        val cardBorderColor by animateColorAsState(
                            targetValue = if (isSelected) colors.primary else colors.outlineVariant.copy(alpha = 0.75f),
                            animationSpec = tween(ATELIER_EXIT_MS),
                            label = "workCardBorder"
                        )
                        val (pressModifier, pressScale) = rememberAtelierPressScale(enabled = !busy)
                        Column(
                        Modifier
                            .animateItem(placementSpec = atelierSpring())
                            .then(pressModifier)
                            .graphicsLayer {
                                scaleX = pressScale
                                scaleY = pressScale
                            }
                            .clip(thumbShape)
                            .combinedClickable(
                                onClick = {
                                    if (state.selecting) { if (!busy) state.toggleSelected(work.id) }
                                    else if (!busy || navigationWhileBusy) openWork(false)
                                },
                                onLongClickLabel = text("作品メニュー"),
                                onLongClick = { if (!busy) { if (state.selecting) state.toggleSelected(work.id) else state.cardMenuWorkId = work.id } }
                            )
                            .semantics { selected = isSelected }
                            .padding(bottom = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier
                                .then(
                                    if (compactSquareSize != null) Modifier.size(compactSquareSize)
                                    else Modifier.fillMaxWidth().aspectRatio(1f)
                                )
                                .graphicsLayer {
                                    alpha = if (suppressMorphThumbnail && work.id == morphWorkId) 0f else 1f
                                }
                                .onGloballyPositioned { coordinates ->
                                    if (pressScale >= 0.999f) {
                                        val visible = gridState.layoutInfo.visibleItemsInfo.any { it.key == work.id }
                                        val bounds = coordinates.boundsInRoot()
                                        // A clipped card is a fade destination, not a smaller morph destination.
                                        val fullyVisible = bounds.width >= coordinates.size.width - 1f &&
                                            bounds.height >= coordinates.size.height - 1f
                                        thumbnailBounds = bounds.takeIf { visible && fullyVisible && it.usableGalleryBounds() }
                                        if (work.id == morphWorkId) currentBoundsCallback(thumbnailBounds)
                                    }
                                }
                                .clip(thumbShape)
                                .background(colors.surface)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = cardBorderColor,
                                    shape = thumbShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            bitmap?.let {
                                Image(it.asImageBitmap(), text("作品プレビュー"),
                                    Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            } ?: Box(
                                Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(Modifier.fillMaxSize()) {
                                    val dotColor = colors.outlineVariant.copy(alpha = 0.35f)
                                    val radius = 1.dp.toPx()
                                    val cols = 5
                                    val rows = 5
                                    val stepX = size.width / (cols + 1)
                                    val stepY = size.height / (rows + 1)
                                    for (gx in 1..cols) {
                                        for (gy in 1..rows) {
                                            drawCircle(
                                                color = dotColor,
                                                radius = radius,
                                                center = Offset(stepX * gx, stepY * gy)
                                            )
                                        }
                                    }
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_code),
                                        null,
                                        Modifier.size(18.dp),
                                        tint = colors.outlineVariant
                                    )
                                    Text(
                                        text = workTypeBadge(work),
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurfaceVariant.copy(alpha = 0.78f),
                                        maxLines = 1
                                    )
                                    Text(
                                        text("プレビュー未作成"),
                                        fontSize = 10.sp,
                                        color = colors.outline,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (state.selecting) {
                                Checkbox(checked = isSelected,
                                    onCheckedChange = { if (!busy) state.toggleSelected(work.id) },
                                    enabled = !busy,
                                    modifier = Modifier.align(Alignment.TopStart).size(48.dp)
                                        .semantics { contentDescription = work.title })
                            }
                            if (work.isPinned && !state.selecting) {
                                val badgeModifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(7.dp)
                                    .size(if (landscape) 26.dp else 32.dp)
                                val pinIcon: @Composable () -> Unit = {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painterResource(R.drawable.ic_pin_filled),
                                            text("ピン留め済み"),
                                            tint = colors.primary,
                                            modifier = Modifier.size(if (landscape) 12.dp else 14.dp)
                                        )
                                    }
                                }
                                if (onTogglePin != null) {
                                    Surface(
                                        onClick = {
                                            if (state.selecting) state.toggleSelected(work.id) else onTogglePin(work)
                                        },
                                        enabled = !busy,
                                        shape = CircleShape,
                                        color = colors.surface.copy(alpha = 0.94f),
                                        border = BorderStroke(1.dp, colors.outlineVariant),
                                        modifier = badgeModifier,
                                        content = pinIcon
                                    )
                                } else {
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.surface.copy(alpha = 0.94f),
                                        border = BorderStroke(1.dp, colors.outlineVariant),
                                        modifier = badgeModifier,
                                        content = pinIcon
                                    )
                                }
                            }
                            if (hasManualCover && !state.selecting) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.surface.copy(alpha = 0.9f),
                                    border = BorderStroke(1.dp, colors.outlineVariant),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .size(22.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painterResource(R.drawable.ic_camera),
                                            text("手動設定のサムネイル"),
                                            tint = colors.primary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (landscape) 6.dp else 8.dp, start = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (isActiveWork && !state.selecting) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (unsaved) colors.tertiary else colors.primary)
                                )
                            }
                            Text(
                                if (work.isSample) text(work.title) else work.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = if (landscape) 13.sp else 14.sp,
                                fontWeight = if (isActiveWork) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isActiveWork) colors.onSurface else colors.onSurface.copy(alpha = 0.88f),
                                modifier = Modifier.weight(1f)
                            )
                            WorkCardMenuButton(
                                size = if (landscape) 28.dp else 38.dp,
                                iconSize = if (landscape) 14.dp else 15.dp
                            )
                        }
                        sampleGuide(work)?.let { guide ->
                            Text(text(guide), color = colors.onSurfaceVariant,
                                fontSize = 11.sp, lineHeight = 16.sp,
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, start = 2.dp))
                        }
                        if (codeMatch != null) {
                            GalleryCodeMatchBadge(
                                match = codeMatch,
                                colors = colors,
                                modifier = Modifier.padding(top = 4.dp),
                                onClick = {
                                    if (!busy || navigationWhileBusy) {
                                        finishSearchInput()
                                        onPrepareOpen(work, bitmap, thumbnailBounds)
                                        if (onOpenCodeMatch != null) onOpenCodeMatch(work, codeMatch, state.query.trim())
                                        else onOpen(work, false)
                                    }
                                }
                            )
                        }
                        if (work.tags.isNotEmpty() && !landscape) {
                            Text(
                                text = work.tags.joinToString(" ") { "#$it" },
                                color = colors.onSurfaceVariant,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp)
                                    .clip(UNIT_COMPACT_CONTROL_SHAPE)
                                    .clickable(enabled = !busy && !state.selecting) { onEditTags?.invoke(work) }
                                    .padding(vertical = 8.dp)
                            )
                        }
                        if (isActiveWork && unsaved && !landscape) Text(
                            text("未保存の変更あり"),
                            color = colors.onSurfaceVariant,
                            fontSize = 10.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    }
                }
            }
        }
        if (!state.selecting && !landscape) Surface(
            onClick = onAdd,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp + endInset, bottom = 16.dp + bottomPadding - 88.dp)
                .size(48.dp)
                .atelierPressScale(),
            shape = UNIT_CARD_SHAPE,
            color = colors.onSurface,
            contentColor = colors.surface,
            border = BorderStroke(UNIT_BORDER_WIDTH, colors.outlineVariant),
            shadowElevation = 4.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_add), text("作品を追加"), Modifier.size(24.dp))
            }
        }
    }

    @Composable
    fun GallerySearchScopeStrip(modifier: Modifier = Modifier) {
        if (!state.searching || state.query.isBlank()) return
        val visibleCodeMatches = remember(visibleWorks, codeMatches) {
            visibleWorks.count { it.id in codeMatches }
        }
        if (state.selectedFolder == null && visibleCodeMatches == 0) return
        Row(
            modifier = modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.selectedFolder != null) {
                FilterChip(
                    selected = state.searchAllFolders,
                    onClick = { state.searchAllFolders = !state.searchAllFolders },
                    label = { Text(text("すべての作品から検索"), fontSize = 12.sp) },
                    shape = UNIT_CONTROL_SHAPE,
                    colors = unitFilterChipColors(colors),
                    border = unitFilterChipBorder(state.searchAllFolders, true, colors),
                    modifier = Modifier.height(30.dp)
                )
            }
            if (visibleCodeMatches > 0) {
                Surface(
                    shape = UNIT_CONTROL_SHAPE,
                    color = colors.primaryContainer.copy(alpha = 0.7f)
                ) {
                    Text(
                        text = "${text("コード一致")}: $visibleCodeMatches",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }

    val overlayInsets = LocalGalleryOverlayInsets.current
    if (landscape) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .padding(start = overlayInsets.startInset + 10.dp, end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!keyboardVisible) {
                WorkGallerySidePanel(
                    state = state,
                    totalWorksCount = works.size,
                    tabs = effectiveTabs,
                    folderCounts = folderCounts,
                    tags = allTags,
                    tagCounts = scopedTagCounts,
                    busy = busy,
                    text = text,
                    onChooseFolder = { folder -> finishSearchInput(); state.changeFolder(folder) },
                    onReorderTabs = onReorderTabs,
                    onManageFolders = onManageFolders,
                    onManageTags = { state.showManageAllTagsDialog = true },
                    onAdd = onAdd,
                    modifier = Modifier.padding(top = overlayInsets.topInset + 10.dp, bottom = overlayInsets.bottomInset + 10.dp)
                )
            }
            AtelierProgressiveBlurBox(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                backdropColor = colors.background,
                blurFadeExtension = 20.dp,
                minBlurHeight = overlayInsets.topInset,
                topOverlay = {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = overlayInsets.topInset + 10.dp, end = overlayInsets.endInset)
                    ) {
                        landscapeHeader?.invoke(visibleWorks.size)
                        GallerySearchScopeStrip(Modifier.padding(top = 6.dp, bottom = 2.dp))
                    }
                }
            ) { topOverlayHeight ->
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    GalleryGrid(
                        topPadding = topOverlayHeight + 6.dp,
                        bottomPadding = overlayInsets.bottomInset + 16.dp,
                        endInset = overlayInsets.endInset
                    )
                }
            }
        }
    } else {
        val haptic = LocalHapticFeedback.current
        var currentTabs by remember(effectiveTabs) { mutableStateOf(effectiveTabs) }
        var draggingTab by remember { mutableStateOf<String?>(null) }
        var dragOffset by remember { mutableFloatStateOf(0f) }

        AtelierProgressiveBlurBox(
            modifier = modifier.fillMaxSize(),
            backdropColor = colors.background,
            blurFadeExtension = 24.dp,
            minBlurHeight = overlayInsets.topInset + overlayInsets.workBarHeight,
            topOverlay = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            top = overlayInsets.topInset + overlayInsets.workBarHeight,
                            start = overlayInsets.startInset,
                            end = overlayInsets.endInset
                        )
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        fun choose(folder: String?) { finishSearchInput(); state.changeFolder(folder) }
                        FilterChip(
                            selected = state.selectedFolder == null,
                            enabled = !busy,
                            onClick = { choose(null) },
                            label = { Text(text("自分の作品")) },
                            shape = UNIT_CONTROL_SHAPE,
                            colors = unitFilterChipColors(colors),
                            border = unitFilterChipBorder(state.selectedFolder == null, !busy, colors)
                        )

                        currentTabs.forEach { tab ->
                            val isDragging = draggingTab == tab
                            val latestTabs by rememberUpdatedState(currentTabs)
                            val chipModifier = Modifier
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationX = dragOffset
                                        scaleX = 1.08f
                                        scaleY = 1.08f
                                        shadowElevation = 8f
                                    }
                                }
                                .zIndex(if (isDragging) 1f else 0f)
                                .pointerInput(tab, busy) {
                                    if (!busy) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                draggingTab = tab
                                                dragOffset = 0f
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffset += dragAmount.x
                                                val threshold = with(density) { 54.dp.toPx() }
                                                val tabsSnapshot = latestTabs
                                                val currentIndex = tabsSnapshot.indexOf(tab)
                                                if (currentIndex != -1) {
                                                    if (dragOffset > threshold && currentIndex < tabsSnapshot.lastIndex) {
                                                        val next = tabsSnapshot.toMutableList()
                                                        Collections.swap(next, currentIndex, currentIndex + 1)
                                                        currentTabs = next
                                                        dragOffset -= threshold
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    } else if (dragOffset < -threshold && currentIndex > 0) {
                                                        val next = tabsSnapshot.toMutableList()
                                                        Collections.swap(next, currentIndex, currentIndex - 1)
                                                        currentTabs = next
                                                        dragOffset += threshold
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                }
                                            },
                                            onDragEnd = {
                                                draggingTab = null
                                                dragOffset = 0f
                                                val finalTabs = latestTabs
                                                if (finalTabs != effectiveTabs) {
                                                    onReorderTabs(finalTabs)
                                                }
                                            },
                                            onDragCancel = {
                                                draggingTab = null
                                                dragOffset = 0f
                                                val finalTabs = latestTabs
                                                if (finalTabs != effectiveTabs) {
                                                    onReorderTabs(finalTabs)
                                                }
                                            }
                                        )
                                    }
                                }

                            val labelText = when (tab) {
                                SAMPLE_FOLDER -> text("サンプル・閲覧専用")
                                "" -> text("未分類")
                                else -> tab
                            }
                            FilterChip(
                                selected = state.selectedFolder == tab,
                                enabled = !busy,
                                onClick = { choose(tab) },
                                label = { Text(labelText) },
                                shape = UNIT_CONTROL_SHAPE,
                                colors = unitFilterChipColors(colors),
                                border = unitFilterChipBorder(state.selectedFolder == tab, !busy, colors),
                                modifier = chipModifier
                            )
                        }

                        IconButton(onClick = onManageFolders, enabled = !busy, shape = UNIT_CONTROL_SHAPE) {
                            Icon(painterResource(R.drawable.ic_folder_code), text("フォルダー管理"), Modifier.size(20.dp))
                        }
                    }
                    if (state.searching) {
                        WorkGallerySearch(state, text, interactive,
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                        GallerySearchScopeStrip(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                    if (allTags.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = state.selectedTag == null,
                                onClick = { state.selectedTag = null },
                                label = { Text(text("すべて"), fontSize = 12.sp) },
                                shape = UNIT_CONTROL_SHAPE,
                                colors = unitFilterChipColors(colors),
                                border = unitFilterChipBorder(state.selectedTag == null, true, colors)
                            )
                            allTags.forEach { tag ->
                                FilterChip(
                                    selected = state.selectedTag == tag,
                                    onClick = { state.selectedTag = if (state.selectedTag == tag) null else tag },
                                    label = { Text("#$tag", fontSize = 12.sp) },
                                    shape = UNIT_CONTROL_SHAPE,
                                    colors = unitFilterChipColors(colors),
                                    border = unitFilterChipBorder(state.selectedTag == tag, true, colors)
                                )
                            }
                        }
                    }
                }
            }
        ) { topOverlayHeight ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                GalleryGrid(
                    topPadding = topOverlayHeight + 10.dp,
                    bottomPadding = overlayInsets.bottomInset + 88.dp,
                    startInset = overlayInsets.startInset,
                    endInset = overlayInsets.endInset
                )
            }
        }
    }
    if (state.showManageAllTagsDialog) {
        val tagCounts = remember(works) {
            works.flatMap { it.tags }.groupingBy { it }.eachCount()
        }
        AllTagsManageDialog(
            tagCounts = tagCounts,
            text = text,
            onDeleteTag = { tag ->
                onDeleteGlobalTag?.invoke(tag)
            },
            onDismiss = { state.showManageAllTagsDialog = false }
        )
    }
}

/** Keep technical details in the card menu so titles remain easy to scan. */
internal fun workGalleryDetails(work: Work): String = buildList {
    add(if (work.p5Version == P5_VERSION_LEGACY) "1.x" else "2.x")
    add("${1 + work.files.keys.count { it.endsWith(".js", ignoreCase = true) || it.endsWith(".mjs", ignoreCase = true) }} JS")
    val shaderCount = work.files.keys.count {
        when (it.substringAfterLast('.').lowercase(java.util.Locale.ROOT)) {
            "vert", "frag", "glsl", "wgsl" -> true
            else -> false
        }
    }
    if (shaderCount > 0) add("$shaderCount SHADER")
    if (work.p5SoundEnabled) add("SOUND")
    if (work.libraries.containsKey("matter-js")) add("PHYSICS")
}.joinToString(" · ")

internal fun workTypeBadge(work: Work): String {
    val extensions = work.files.keys.map { it.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) }
    return when {
        extensions.any { it == "html" || it == "htm" } -> "HTML"
        extensions.any { it == "vert" || it == "frag" || it == "glsl" || it == "wgsl" } -> "GLSL"
        work.p5Version == P5_VERSION_LEGACY -> "p5 1.x"
        else -> "p5 2.x"
    }
}

internal fun matchesGalleryQuery(work: Work, trimmedQuery: String, ftsMatchedIds: Set<String> = emptySet()): Boolean {
    if (trimmedQuery.isEmpty()) return true
    if (work.id in ftsMatchedIds) return true
    if (work.title.contains(trimmedQuery, ignoreCase = true)) return true
    val cleanTagQuery = trimmedQuery.removePrefix("#")
    if (work.tags.any { it.contains(cleanTagQuery, ignoreCase = true) }) return true
    if (work.bodyLoaded) {
        if (work.code.contains(trimmedQuery, ignoreCase = true)) return true
        if (work.files.any { (name, content) ->
                name.contains(trimmedQuery, ignoreCase = true) || content.contains(trimmedQuery, ignoreCase = true)
            }
        ) return true
    }
    return false
}

@Composable
internal fun GalleryCodeMatchBadge(
    match: GalleryCodeMatch,
    colors: ColorScheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = UNIT_COMPACT_CONTROL_SHAPE
    val highlightedExcerpt = remember(match.excerpt, match.matchedToken, colors) {
        buildAnnotatedString {
            val idx = if (match.matchedToken.isNotEmpty()) {
                match.excerpt.indexOf(match.matchedToken, ignoreCase = true)
            } else -1
            if (idx >= 0) {
                append(match.excerpt.substring(0, idx))
                withStyle(
                    SpanStyle(
                        color = colors.primary,
                        fontWeight = FontWeight.Bold,
                        background = colors.primaryContainer.copy(alpha = 0.7f)
                    )
                ) {
                    append(match.excerpt.substring(idx, (idx + match.matchedToken.length).coerceAtMost(match.excerpt.length)))
                }
                append(match.excerpt.substring((idx + match.matchedToken.length).coerceAtMost(match.excerpt.length)))
            } else {
                append(match.excerpt)
            }
        }
    }

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surface,
        border = BorderStroke(UNIT_BORDER_WIDTH, colors.outlineVariant.copy(alpha = 0.75f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .drawBehind {
                    drawRect(
                        color = colors.primary,
                        topLeft = Offset.Zero,
                        size = Size(3.dp.toPx(), size.height)
                    )
                }
                .padding(start = 11.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${match.file}:${match.line}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (match.matchCount > 1) {
                        Text(
                            text = if (match.matchCount >= 99) "99+" else "+${match.matchCount - 1}",
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "↗",
                        fontSize = 10.sp,
                        color = colors.primary
                    )
                }
            }
            Text(
                text = highlightedExcerpt,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
