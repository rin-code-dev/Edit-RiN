package com.hikariatelier.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun EditorLandscapeGalleryBar(
    visibleCount: Int,
    workGalleryState: WorkGalleryState,
    gallerySettled: Boolean,
    assetBusy: Boolean,
    activeWorkTitle: String?,
    colors: ColorScheme,
    onToggleAllSelection: () -> Unit,
    onJumpToEditingWork: () -> Unit,
    textTranslator: (String, Array<out Any?>) -> String,
    galleryActions: @Composable () -> Unit
) {
    fun uiText(source: String, vararg arguments: Any?): String = textTranslator(source, arguments)

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 38.dp)
            .padding(start = 2.dp, end = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (workGalleryState.searching && !workGalleryState.selecting) {
            WorkGallerySearch(
                state = workGalleryState,
                text = { uiText(it) },
                interactive = gallerySettled,
                modifier = Modifier.weight(1f),
                compact = true
            )
        } else {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 36.dp)
                    .clip(UNIT_CONTROL_SHAPE)
                    .clickable(enabled = !assetBusy) {
                        if (workGalleryState.selecting) onToggleAllSelection() else onJumpToEditingWork()
                    }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (workGalleryState.selecting)
                        "${workGalleryState.selectedIds.size} · ${uiText("選択中")}"
                    else galleryFolderLabel(workGalleryState.selectedFolder) { uiText(it) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!workGalleryState.selecting) {
                    Text(
                        visibleCount.toString(),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.outline,
                        maxLines = 1
                    )
                }
                val selectedTag = workGalleryState.selectedTag
                if (!workGalleryState.selecting && selectedTag != null) {
                    Surface(
                        onClick = { workGalleryState.selectedTag = null },
                        shape = RoundedCornerShape(8.dp),
                        color = colors.primary.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.5f))
                    ) {
                        Text(
                            "#$selectedTag ×",
                            Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                val subtitle = if (workGalleryState.selecting) {
                    uiText("すべて選択 / 解除")
                } else {
                    activeWorkTitle?.takeIf { it.isNotEmpty() }?.let { "· $it" }.orEmpty()
                }
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }
        galleryActions()
    }
}

@Composable
internal fun EditorControlBar(
    isLandscape: Boolean,
    showResizeHandles: Boolean,
    isError: Boolean,
    hasConsoleError: Boolean,
    isPaused: Boolean,
    hasPendingChanges: Boolean,
    consoleEntryCount: Int,
    hasUnsavedChanges: Boolean,
    colors: ColorScheme,
    onTogglePause: () -> Unit,
    onReload: () -> Unit,
    onStepFrame: () -> Unit,
    onToggleConsole: () -> Unit,
    onSnapshot: () -> Unit,
    onRestore: () -> Unit,
    onSave: () -> Unit,
    textTranslator: (String, Array<out Any?>) -> String,
    parameterButton: @Composable () -> Unit,
    previewActionsToggleButton: @Composable () -> Unit
) {
    val barHeight = if (isLandscape) 32.dp else 36.dp
    val unitBorderColor = if (isError || hasConsoleError) {
        colors.error.copy(alpha = 0.85f)
    } else {
        colors.outlineVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isLandscape) {
                    Modifier.height(36.dp).padding(vertical = 2.dp)
                } else {
                    Modifier.padding(top = if (showResizeHandles) 0.dp else 4.dp, bottom = 6.dp)
                }
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = UNIT_CONTROL_SHAPE,
            color = colors.surface,
            border = BorderStroke(UNIT_BORDER_WIDTH, unitBorderColor),
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.height(barHeight).padding(end = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RunStatusControls(
                    isError = isError,
                    isPaused = isPaused,
                    hasPendingChanges = hasPendingChanges,
                    colors = colors,
                    height = barHeight,
                    buttonSize = if (isLandscape) 26.dp else 28.dp,
                    iconSize = if (isLandscape) 15.dp else 16.dp,
                    onTogglePause = onTogglePause,
                    onReload = onReload,
                    textTranslator = textTranslator,
                    onStepFrame = onStepFrame,
                    borderless = true
                )

                Box(
                    Modifier
                        .padding(horizontal = 2.dp)
                        .width(1.dp)
                        .height(16.dp)
                        .background(colors.outlineVariant.copy(alpha = UNIT_HAIRLINE_ALPHA))
                )

                ConsoleButton(
                    hasError = hasConsoleError,
                    entryCount = consoleEntryCount,
                    colors = colors,
                    height = barHeight,
                    minWidth = if (isLandscape) 32.dp else 34.dp,
                    iconSize = if (isLandscape) 15.dp else 16.dp,
                    onClick = onToggleConsole,
                    textTranslator = textTranslator,
                    borderless = true
                )

                parameterButton()

                previewActionsToggleButton()
            }
        }

        Spacer(Modifier.weight(1f))

        SaveRestoreControls(
            hasUnsavedChanges = hasUnsavedChanges,
            colors = colors,
            height = barHeight,
            buttonSize = if (isLandscape) 26.dp else 28.dp,
            iconSize = if (isLandscape) 16.dp else 17.dp,
            onSnapshot = onSnapshot,
            onRestore = onRestore,
            onSave = onSave,
            textTranslator = textTranslator
        )
    }
}

/** Alpha leaves controls interactive; disable their input and accessibility while covered. */
internal fun Modifier.blockGalleryInput(blocked: Boolean): Modifier =
    then(if (blocked) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier)
        .focusProperties { if (blocked) canFocus = false }
        .onPreviewKeyEvent { blocked }
        .pointerInput(blocked) {
            if (blocked) awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        }
