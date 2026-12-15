package com.hikariatelier.app

import android.net.Uri
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class WorkDraftController(
    private val session: EditorSessionViewModel,
    private val drafts: DraftSnapshotRepository?,
    private val settings: SettingsViewModel?,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val selectedFolderUri: () -> Uri?,
    private val hasPendingDraft: () -> Boolean,
    private val hasLoadFailure: () -> Boolean
) {
    // Identity, rather than timestamps, also detects restored/external bodies with unchanged dates.
    private data class HashBase(val work: Work, val code: String, val files: Map<String, String>, val blockEditorState: String?)
    private val baseHashCache = ConcurrentHashMap<Work, Pair<HashBase, String>>()

    private fun captureHashBase(work: Work) = HashBase(work, work.code, work.files.toMap(), work.blockEditorState)
    private fun cachedBaseHash(base: HashBase): String {
        baseHashCache[base.work]?.takeIf {
            it.first.code == base.code && it.first.files == base.files &&
                it.first.blockEditorState == base.blockEditorState
        }?.let { return it.second }
        val hash = draftBaseHash(base.code, base.files, base.blockEditorState)
        baseHashCache[base.work] = base to hash
        return hash
    }

    private var draftFlushJob: Job? = null
    private var draftFlushSequence = 0L

    fun saveDraft() {
        val sequence = ++draftFlushSequence
        if (session.blockEditorFlusher == null) {
            saveDraftNow()
            return
        }
        val workId = session.activeWorkIdState.value
        val activation = session.blockEditorActivationGeneration
        val folder = selectedFolderUri()
        draftFlushJob = scope.launch {
            val flushed = session.flushBlockEditor(hideChaff = false)
            if (sequence != draftFlushSequence || workId != session.activeWorkIdState.value ||
                activation != session.blockEditorActivationGeneration || folder != selectedFolderUri()
            ) return@launch
            // A suspended/failed renderer must not prevent recovery of edits already
            // acknowledged by the native session. Unacknowledged browser edits stay pending.
            saveDraftNow()
            if (!flushed) {
                runCatching { android.util.Log.d("WorkManagementViewModel", "Auto-draft block flush postponed or timed out") }
            }
        }
    }

    fun saveDraftNow() {
        if (settings?.draftRecovery != false && session.initialized && !hasPendingDraft() && !hasLoadFailure()) {
            val repository = drafts ?: return
            val activeId = session.activeWorkIdState.value
            val work = session.worksState.value.firstOrNull { it.id == activeId } ?: return
            if (work.isSample) return
            val inputDraft = session.currentBlockInputDraft(activeId)
            val codeText = inputDraft?.first ?: session.editorValueState.value.text
            val capturedFiles = session.fileDrafts.toMap()
            val capturedBlocks = session.blockEditorDrafts.toMutableMap().apply {
                // Pair the active code with its full authoring state, including unchanged state.
                put(activeId, if (inputDraft != null) inputDraft.second else session.currentBlockEditorState(activeId))
            }
            val folderUri = selectedFolderUri()
            val bases = session.worksState.value.filter { saved ->
                saved.bodyLoaded && (saved.id == work.id || saved.id in capturedBlocks || capturedFiles.keys.any { it.startsWith("${saved.id}/") })
            }.map(::captureHashBase)
            val activeBase = captureHashBase(work)
            baseHashCache.keys.retainAll(session.worksState.value.toSet())
            val generation = repository.beginGeneration()
            repository.compute(generation) {
                val activeHash = cachedBaseHash(activeBase)
                val hashes = bases.associate { it.work.id to cachedBaseHash(it) }
                repository.save(
                    activeId, codeText, capturedFiles, draftStoreKey(folderUri), activeHash, hashes,
                    generationToken = generation, blockEditorDrafts = capturedBlocks
                )
            }
        }
    }

    suspend fun awaitDraftSave() {
        draftFlushJob?.join()
        withContext(io) { drafts?.awaitPendingWrites() }
    }

    fun clearDraft() {
        if (hasPendingDraft() || hasLoadFailure()) return
        if (settings?.draftRecovery != false &&
            (session.fileDrafts.isNotEmpty() || session.blockEditorDrafts.isNotEmpty() || session.blockEditorHasPendingInput ||
                session.editorValueState.value.text != session.lastSavedTextState.value)
        ) {
            saveDraft()
        } else {
            ++draftFlushSequence
            draftFlushJob?.cancel()
            drafts?.clear()
        }
    }

    fun clearHashCache() {
        baseHashCache.clear()
    }
}
