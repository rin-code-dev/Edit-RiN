package com.hikariatelier.app

import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class WorkManagementViewModelTest {
    @Test fun creationRequestsAreNotDuplicatedWhileBlockFlushIsPending() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        val release = CompletableDeferred<Unit>()
        session.blockEditorFlusher = { release.await(); true }
        val template = WorkTemplate("3:2", 900, 600)
        val first = vm.createWork("New First", "3:2", CanvasSizingMode.FIXED, template)
        assertNotNull(first)
        assertTrue(vm.creationPending)
        assertNull(vm.createWork("New Second", "3:2", CanvasSizingMode.FIXED, template))
        release.complete(Unit)
        first!!.join()
        assertEquals(1, session.worksState.value.count { it.title == "New First" })
        assertFalse(session.worksState.value.any { it.title == "New Second" })
    }
    private class Store : WorkPersistence {
        var succeed = true
        var calls = 0
        var persisted: WorkStore? = null
        var selectedId: String? = null
        var duringSave: (() -> Unit)? = null
        var lowPriorityCalls = mutableListOf<String>()
        var deferredIds = emptySet<String>()
        var duringLowPriorityLoad: ((String) -> Unit)? = null

        override fun loadResult(folderUri: Uri?, eager: Boolean): WorkLoadResult {
            val p = persisted ?: return WorkLoadResult.Empty
            val selected = selectedWorkId(folderUri)?.takeIf { id -> p.works.any { it.id == id } }
            val store = if (selected == null) p else p.copy(activeWorkId = selected)
            val unloaded = if (eager) emptySet() else deferredIds
            return WorkLoadResult.Loaded(store.copy(works = store.works.map { work ->
                if (work.id in unloaded) Work(work.id, work.title, "", isPinned = work.isPinned).apply {
                    bodyLoaded = false
                } else snapshotWork(work)
            }), deferredWorkIds = unloaded)
        }
        override fun loadLocal() = persisted
        override fun loadFolder(folderUri: Uri) = persisted
        override fun selectedWorkId(folderUri: Uri?) = selectedId
        override fun rememberSelectedWork(folderUri: Uri?, activeId: String) { selectedId = activeId }
        override fun loadWorkLowPriority(folderUri: Uri?, workId: String): Work? {
            lowPriorityCalls.add(workId)
            duringLowPriorityLoad?.invoke(workId)
            return persisted?.works?.find { it.id == workId }?.let(::snapshotWork)
        }
        override fun loadWork(folderUri: Uri?, workId: String): Work? =
            persisted?.works?.find { it.id == workId }?.let(::snapshotWork)
        override fun save(folderUri: Uri?, works: List<Work>, activeId: String): Boolean {
            calls++
            duringSave?.invoke()
            if (succeed) persisted = WorkStore(works.map { snapshotWork(it) }, activeId)
            return succeed
        }
    }
    private fun session(): EditorSessionViewModel = EditorSessionViewModel().apply {
        initialize(listOf(Work("one", "First", "saved", files = mutableMapOf("helper.js" to "old helper")),
            Work("two", "Second", "second saved")), "one")
        editorValueState.value = TextFieldValue("unsaved", TextRange(3))
        fileDrafts["one/helper.js"] = "unsaved helper"
        undoStack.add(TextFieldValue("before editing"))
    }
    private fun vm(session: EditorSessionViewModel, store: Store, scope: CoroutineScope) =
        WorkManagementViewModel(session, store, io = Dispatchers.Unconfined, operationScope = scope, main = Dispatchers.Unconfined)

    @Test fun thumbnailReadDoesNotSelectSaveOrReplaceUnsavedEditorContent() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        val before = session.editorValueState.value
        val input = vm.thumbnailInput("two", null)!!
        assertEquals("second saved", input.source)
        assertEquals("one", session.activeWorkIdState.value)
        assertEquals(before, session.editorValueState.value)
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals(1, session.undoStack.size)
        assertEquals(0, store.calls)
        assertNull(store.selectedId)
        val active = vm.thumbnailInput("one", null)!!
        assertEquals("saved", active.source)
        assertEquals("old helper", active.files["helper.js"])
        assertNull(vm.thumbnailInput("deleted", null))
    }

    @Test fun saveFailurePreservesTextSelectionHistoryAndAuxiliaryDrafts() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        vm.saveCurrentWork()!!.join()
        assertEquals(TextFieldValue("unsaved", TextRange(3)), session.editorValueState.value)
        assertEquals("saved", session.lastSavedTextState.value)
        assertEquals("saved", session.worksState.value.first().code)
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals(1, session.undoStack.size)
        assertFalse(vm.workSaving); assertFalse(session.assetBusy)
        assertTrue(vm.events.first().failure)
    }
    @Test fun failedBlockFlushMarksSaveFailedAndAllowsRetryWithoutLosingEdits() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        session.blockModeState("one").value = true
        session.blockEditorFlusher = { false }
        vm.saveCurrentWork()!!.join()
        assertEquals(WorkOperationState.FAILED, vm.operationState)
        assertEquals("unsaved", session.editorValueState.value.text)
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals(0, store.calls)
        session.blockEditorFlusher = { true }
        vm.saveCurrentWork()!!.join()
        assertEquals(WorkOperationState.SAVED, vm.operationState)
        assertEquals("unsaved", store.persisted!!.works.first().code)
    }
    @Test fun successfulSaveCommitsBothFilesAndKeepsUndo() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        vm.saveCurrentWork()!!.join()
        assertEquals("unsaved", store.persisted!!.works.first().code)
        assertEquals("unsaved helper", store.persisted!!.works.first().files["helper.js"])
        assertEquals("unsaved", session.lastSavedTextState.value)
        assertFalse(session.fileDrafts.containsKey("one/helper.js"))
        assertEquals(1, session.undoStack.size)
        assertEquals("saved", session.worksState.value.first().revisions.last().code)
    }
    @Test fun typingDuringSaveRemainsUnsavedAfterCommit() = runBlocking {
        val session = session(); val store = Store().apply { duringSave = {
            session.editorValueState.value = TextFieldValue("newer typing")
            session.fileDrafts["one/helper.js"] = "newer helper"
        } }; val vm = vm(session, store, this)
        vm.saveCurrentWork()!!.join()
        assertEquals("unsaved", session.lastSavedTextState.value)
        assertEquals("newer typing", session.editorValueState.value.text)
        assertEquals("newer helper", session.fileDrafts["one/helper.js"])
    }
    @Test fun failedSwitchKeepsTheSelectedWorkAndItsUndo() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        vm.workMenuExpanded = true
        vm.selectWork("two", false)!!.join()
        assertEquals("one", session.activeWorkIdState.value)
        assertEquals("unsaved", session.editorValueState.value.text)
        assertTrue(vm.workMenuExpanded)
        assertEquals(1, session.undoStack.size)
    }
    @Test fun successfulSwitchSavesDraftsBeforeSelectingTheNextWork() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        vm.selectWork("two", true)!!.join()
        assertEquals("two", store.persisted!!.activeWorkId)
        assertEquals("unsaved helper", store.persisted!!.works.first().files["helper.js"])
        assertEquals("two", session.activeWorkIdState.value)
        assertEquals("second saved", session.editorValueState.value.text)
        assertTrue(session.undoStack.isEmpty())
        assertTrue(vm.workActionsMenuExpanded)
    }
    private fun cleanSession() = EditorSessionViewModel().apply {
        initialize(listOf(Work("one", "First", "saved", files = mutableMapOf("helper.js" to "helper")),
            Work("two", "Second", "second saved")), "one")
    }
    @Test fun cleanSwitchSkipsWorkStoreWriteAndPreservesWorkObjects() = runBlocking {
        val session = cleanSession(); val store = Store().apply { succeed = false }
        val vm = vm(session, store, this)
        val works = session.worksState.value
        vm.workMenuExpanded = true
        val switch = vm.selectWork("two", false)!!
        assertFalse(vm.showBlockingProgress)
        switch.join()
        assertEquals(0, store.calls)
        assertSame(works, session.worksState.value)
        assertEquals("two", session.activeWorkIdState.value)
        assertEquals("two", store.selectedId)
        assertFalse(vm.workMenuExpanded)
        assertTrue(vm.events.first().rerun)
    }
    @Test fun selectingCurrentWorkDoesNotWriteOrClearSelectionAndUndo() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        val editor = session.editorValueState.value
        vm.selectWork("one", true)!!.join()
        assertEquals(0, store.calls)
        assertEquals(editor, session.editorValueState.value)
        assertEquals(1, session.undoStack.size)
        assertTrue(vm.workActionsMenuExpanded)
        assertFalse(vm.events.first().rerun)
    }
    @Test fun returningToWorkRestoresCursorUndoSelectedFileAndAuxiliaryHistory() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        session.editorFileState("one").value = "helper.js"
        val helper = TextFieldValue("unsaved helper", TextRange(5))
        session.fileEditorValues["one/helper.js"] = androidx.compose.runtime.mutableStateOf(helper)
        session.fileUndoStacks["one/helper.js"] = androidx.compose.runtime.mutableStateListOf(TextFieldValue("old helper"))
        val main = session.editorValueState.value
        vm.selectWork("two", false)!!.join()
        session.editorValueState.value = session.editorValueState.value.copy(selection = TextRange(4))
        vm.selectWork("one", false)!!.join()
        assertEquals(main, session.editorValueState.value)
        assertEquals("before editing", session.undoStack.single().text)
        assertEquals("helper.js", session.editorFileState("one").value)
        assertEquals(helper, session.fileEditorValues.getValue("one/helper.js").value)
        assertEquals("old helper", session.fileUndoStacks.getValue("one/helper.js").single().text)
        assertEquals("before editing", session.undo(session.editorValueState.value)?.text)
    }
    @Test fun changedSavedSourceNeverRestoresOldContentOrUndoFromAnotherVisit() = runBlocking {
        val session = session(); val vm = vm(session, Store(), this)
        vm.selectWork("two", false)!!.join()
        session.worksState.value.first().code = "externally replaced"
        vm.selectWork("one", false)!!.join()
        assertEquals("externally replaced", session.editorValueState.value.text)
        assertTrue(session.undoStack.isEmpty())
    }
    @Test fun assetRenamePersistsSelectedUnsavedReferencesTogetherAndIsUndoable() = runBlocking {
        val session = cleanSession(); val store = Store(); val vm = vm(session, store, this)
        val work = session.worksState.value.first()
        val asset = ProjectAsset("a".repeat(64), 1, "image/png")
        work.assets["old.png"] = asset
        val main = "loadImage('assets/old.png');\nlet keep = 1;"
        val helper = "loadImage(\"assets/old.png\"); // draft"
        session.editorValueState.value = TextFieldValue(main, TextRange(main.length))
        session.fileDrafts["one/helper.js"] = helper
        val candidates = assetRenameCandidates(mapOf("sketch.js" to main, "helper.js" to helper), "old.png")
        vm.renameAsset(AssetRenameRequest("old.png", "renamed.png", candidates))!!.join()
        val saved = store.persisted!!.works.first()
        assertFalse(saved.assets.containsKey("old.png")); assertEquals(asset, saved.assets["renamed.png"])
        assertTrue(saved.code.contains("assets/renamed.png"))
        assertTrue(saved.files.getValue("helper.js").contains("assets/renamed.png"))
        assertEquals(saved.code.length, session.editorValueState.value.selection.start)
        assertEquals(main, session.undoStack.last().text)
        assertEquals(helper, session.fileUndoStacks.getValue("one/helper.js").last().text)
        assertFalse(session.fileDrafts.containsKey("one/helper.js"))
    }
    @Test fun failedAssetRenameKeepsAssetAndUnsavedCodeSelectionAndHistory() = runBlocking {
        val session = cleanSession(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        val work = session.worksState.value.first()
        work.assets["old.png"] = ProjectAsset("a".repeat(64), 1, "image/png")
        val value = TextFieldValue("loadImage('assets/old.png');", TextRange(7))
        session.editorValueState.value = value
        session.undoStack.add(TextFieldValue("earlier"))
        val candidates = assetRenameCandidates(mapOf("sketch.js" to value.text), "old.png")
        vm.renameAsset(AssetRenameRequest("old.png", "new.png", candidates))!!.join()
        assertEquals(value, session.editorValueState.value)
        assertTrue(work.assets.containsKey("old.png")); assertFalse(work.assets.containsKey("new.png"))
        assertEquals("earlier", session.undoStack.single().text)
        assertSame(work, session.worksState.value.first())
    }
    @Test fun unchangedAuxiliaryDraftDoesNotRequireWritingAllWorks() = runBlocking {
        val session = cleanSession(); session.fileDrafts["one/helper.js"] = "helper"
        val store = Store(); val vm = vm(session, store, this)
        vm.selectWork("two", false)!!.join()
        assertEquals(0, store.calls)
        assertEquals("helper", session.fileDrafts["one/helper.js"])
    }
    @Test fun cleanSelectionIsRecoveredWithoutAWorkStoreWrite() = runBlocking {
        val original = cleanSession(); val store = Store().apply { persisted = WorkStore(original.worksState.value, "one") }
        vm(original, store, this).selectWork("two", false)!!.join()
        val restored = EditorSessionViewModel()
        vm(restored, store, this).initialize { emptyList() }
        assertEquals("two", restored.activeWorkIdState.value)
        assertEquals("second saved", restored.editorValueState.value.text)
        assertEquals(0, store.calls)
    }
    @Test fun staleRememberedSelectionFallsBackToTheStoredWork() = runBlocking {
        val original = cleanSession()
        val store = Store().apply { persisted = WorkStore(original.worksState.value, "one"); selectedId = "deleted" }
        val restored = EditorSessionViewModel()
        vm(restored, store, this).initialize { emptyList() }
        assertEquals("one", restored.activeWorkIdState.value)
    }
    @Test fun typingDuringSwitchIsSavedBeforeTheEditorIsReplaced() = runBlocking {
        val session = session()
        val store = Store().apply { duringSave = {
            session.editorValueState.value = TextFieldValue("newer typing")
            session.fileDrafts["one/helper.js"] = "newer helper"
        } }
        val vm = vm(session, store, this)
        vm.selectWork("two", false)!!.join()
        assertEquals(2, store.calls)
        assertEquals("newer typing", store.persisted!!.works.first().code)
        assertEquals("newer helper", store.persisted!!.works.first().files["helper.js"])
        assertEquals("two", session.activeWorkIdState.value)
    }
    @Test fun pendingParametersAreSavedBeforeSwitching() = runBlocking {
        val session = cleanSession(); val store = Store(); val vm = vm(session, store, this)
        vm.updateParameter("one", "size", "42")
        vm.selectWork("two", false)!!.join()
        assertEquals(1, store.calls)
        assertEquals("42", store.persisted!!.works.first().parameterValues["size"])
        assertFalse(vm.hasPendingMetadata("one"))
    }
    @Test fun slowFailedSwitchDelaysProgressAndKeepsEdits() = runBlocking {
        val session = session(); val release = CompletableDeferred<Unit>(); val started = CompletableDeferred<Unit>()
        val store = Store().apply { succeed = false; duringSave = { started.complete(Unit); runBlocking { release.await() } } }
        val vm = WorkManagementViewModel(session, store, io = Dispatchers.IO, operationScope = this)
        vm.workMenuExpanded = true
        val switch = vm.selectWork("two", false)!!
        assertFalse(vm.showBlockingProgress)
        started.await()
        delay(450)
        assertTrue(vm.showBlockingProgress)
        release.complete(Unit)
        switch.join()
        assertFalse(vm.showBlockingProgress)
        assertEquals("one", session.activeWorkIdState.value)
        assertEquals("unsaved", session.editorValueState.value.text)
        assertTrue(vm.workMenuExpanded)
        assertEquals(1, session.undoStack.size)
    }
    @Test fun pinAndTagFailuresDoNotMutateLiveWorks() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        val original = session.worksState.value.first()
        vm.togglePin("one")!!.join()
        vm.addTag("one", "test")!!.join()
        assertSame(original, session.worksState.value.first())
        assertFalse(original.isPinned); assertTrue(original.tags.isEmpty())
    }
    @Test fun tagsResolveByIdAfterWorkObjectsAreReplaced() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        vm.editingTagsWorkId = "one"
        vm.addTag("one", "new")!!.join()
        assertEquals(listOf("new"), vm.editingTagsWork!!.tags.toList())
        vm.removeTag("one", "NEW")!!.join()
        assertTrue(vm.editingTagsWork!!.tags.isEmpty())
    }
    @Test fun renameFailureKeepsDialogAndOriginalName() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        vm.showRenameDialog = true
        vm.renameWork("one", "Renamed")!!.join()
        assertEquals("First", session.worksState.value.first().title)
        assertTrue(vm.showRenameDialog)
        store.succeed = true
        vm.renameWork("one", "Renamed")!!.join()
        assertEquals("Renamed", session.worksState.value.first().title)
        assertFalse(vm.showRenameDialog)
    }
    @Test fun deleteFailurePreservesWorkAndEditorCaches() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        vm.showDeleteDialog = true
        vm.deleteCurrentWork()!!.join()
        assertEquals(2, session.worksState.value.size)
        assertEquals("one", session.activeWorkIdState.value)
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertTrue(vm.showDeleteDialog)
    }
    @Test fun successfulDeleteDiscardsOnlyTheDeletedWorksDrafts() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        session.fileDrafts["two/helper.js"] = "keep"
        vm.deleteCurrentWork()!!.join()
        assertEquals("two", session.activeWorkIdState.value)
        assertFalse(session.fileDrafts.containsKey("one/helper.js"))
        assertEquals("keep", session.fileDrafts["two/helper.js"])
    }
    @Test fun duplicateIncludesUnsavedAuxiliaryFilesAndGetsANewId() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        vm.duplicateWork()!!.join()
        val copy = session.worksState.value.last()
        assertNotEquals("one", copy.id)
        assertEquals(copy.id, session.activeWorkIdState.value)
        assertEquals("unsaved helper", copy.files["helper.js"])
        assertEquals("unsaved", copy.code)
    }
    @Test fun conflictingCommandsAreQueuedSequentiallyWhileBusy() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        val first = vm.saveCurrentWork()!!
        val second = vm.deleteCurrentWork()!!
        first.join()
        second.join()
        assertTrue(store.calls >= 1)
        assertEquals(1, session.worksState.value.size)
    }
    @Test fun auxiliarySaveFailureKeepsTheUnsavedContent() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        vm.saveAuxiliaryFiles(mapOf("other.js" to "new"))!!.join()
        assertEquals("old helper", session.worksState.value.first().files["helper.js"])
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals("unsaved", session.editorValueState.value.text)
    }
    @Test fun runtimeFailureKeepsTheOriginalEnvironment() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        val work = session.worksState.value.first()
        vm.showRuntimeDialog = true
        vm.saveRuntime(P5_VERSION_LEGACY, true, mapOf("matter" to "0.20.0"))!!.join()
        assertEquals(P5_VERSION_CURRENT, work.p5Version)
        assertFalse(work.p5SoundEnabled)
        assertTrue(vm.showRuntimeDialog)
    }
    @Test fun projectRuntimeSettingsPreserveDraftContentAndUnknownConfigurationKeys() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        session.worksState.value.first().files[PROJECT_CONFIG_FILE] = "{\"custom\":1}"
        session.fileDrafts["one/$PROJECT_CONFIG_FILE"] = "{\"custom\":7}"
        val config = ProjectDocumentConfig(libraries = listOf(ProjectLibraryScript("https://example.org/a.js")), executionMode = "classic")
        vm.saveRuntime(P5_VERSION_CURRENT, false, emptyMap(), config)!!.join()
        val saved = store.persisted!!.works.first()
        assertEquals(7, org.json.JSONObject(saved.files.getValue(PROJECT_CONFIG_FILE)).getInt("custom"))
        assertEquals("unsaved helper", saved.files["helper.js"])
        assertEquals("unsaved", session.editorValueState.value.text)
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals(config, readProjectDocumentConfig(saved.files))
    }
    @Test fun failedProjectRuntimeSettingsKeepConfigurationDraftsAndHistory() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        session.worksState.value.first().files[PROJECT_CONFIG_FILE] = "{\"custom\":1}"
        session.fileDrafts["one/$PROJECT_CONFIG_FILE"] = "{\"custom\":7}"
        vm.saveRuntime(P5_VERSION_LEGACY, true, emptyMap(), ProjectDocumentConfig(executionMode = "module"))!!.join()
        assertEquals("{\"custom\":1}", session.worksState.value.first().files[PROJECT_CONFIG_FILE])
        assertEquals("{\"custom\":7}", session.fileDrafts["one/$PROJECT_CONFIG_FILE"])
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals(1, session.undoStack.size)
    }
    @Test fun laterConfigurationInputIsPreservedWhileRuntimeSettingsAreSaving() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        session.worksState.value.first().files[PROJECT_CONFIG_FILE] = "{\"custom\":1}"
        session.fileDrafts["one/$PROJECT_CONFIG_FILE"] = "{\"custom\":7}"
        store.duringSave = { session.fileDrafts["one/$PROJECT_CONFIG_FILE"] = "{\"late\":9}" }
        vm.saveRuntime(P5_VERSION_CURRENT, false, emptyMap(), ProjectDocumentConfig(executionMode = "classic"))!!.join()
        assertEquals("{\"late\":9}", session.fileDrafts["one/$PROJECT_CONFIG_FILE"])
        assertEquals(7, org.json.JSONObject(store.persisted!!.works.first().files.getValue(PROJECT_CONFIG_FILE)).getInt("custom"))
    }
    @Test fun runtimeSaveDoesNotRequeueTheSupersededConfigurationDraftForStartupRecovery() = runBlocking {
        val directory = java.nio.file.Files.createTempDirectory("runtime-config-draft").toFile()
        val drafts = DraftSnapshotRepository(java.io.File(directory, "draft.json"))
        try {
            val session = session(); val store = Store()
            val vm = WorkManagementViewModel(session, store, drafts = drafts, io = Dispatchers.Unconfined, operationScope = this)
            session.worksState.value.first().files[PROJECT_CONFIG_FILE] = "{\"custom\":1}"
            session.fileDrafts["one/$PROJECT_CONFIG_FILE"] = "{\"custom\":7}"
            vm.saveRuntime(P5_VERSION_CURRENT, false, emptyMap(), ProjectDocumentConfig(executionMode = "classic"))!!.join()
            drafts.awaitPendingWrites()
            val recovered = drafts.loadCompatible("local", session.worksState.value)!!
            assertFalse(recovered.second.containsKey("one/$PROJECT_CONFIG_FILE"))
            assertEquals("unsaved", recovered.first.code)
        } finally { drafts.close(); directory.deleteRecursively() }
    }
    @Test fun addingAFileDoesNotDiscardOtherFilesUnsavedDrafts() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        vm.saveAuxiliaryFiles(mapOf("helper.js" to "old helper", "new.js" to "new file"))!!.join()
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals("old helper", store.persisted!!.works.first().files["helper.js"])
        assertEquals("new file", store.persisted!!.works.first().files["new.js"])
        assertEquals("unsaved", session.lastSavedTextState.value)
    }
    @Test fun changedFileInvalidatesOnlyItsOwnDraftAfterSuccessfulSave() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        session.fileDrafts["two/keep.js"] = "other work"
        vm.saveAuxiliaryFiles(mapOf("helper.js" to "replacement"))!!.join()
        assertFalse(session.fileDrafts.containsKey("one/helper.js"))
        assertEquals("other work", session.fileDrafts["two/keep.js"])
    }
    @Test fun previewRatioFailureRetainsTheTransientRatioForRetry() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        vm.draftPreviewRatio("16:9")
        assertEquals("16:9", vm.previewRatio(session.worksState.value.first()))
        vm.commitPreviewRatio().join()
        assertEquals("16:9", vm.previewRatio(session.worksState.value.first()))
        assertEquals("1:1", session.worksState.value.first().previewAspectRatio)
        store.succeed = true
        vm.commitPreviewRatio().join()
        assertEquals("16:9", session.worksState.value.first().previewAspectRatio)
    }
    @Test fun failedParameterSaveKeepsARetryableDraftWithoutChangingTheSavedWork() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        vm.updateParameter("one", "size", "42")
        vm.flushParameterSave("one").join()
        assertTrue(session.worksState.value.first().parameterValues.isEmpty())
        assertEquals("42", vm.parameterValues(session.worksState.value.first())["size"])
        store.succeed = true
        vm.flushParameterSave("one").join()
        assertEquals("42", session.worksState.value.first().parameterValues["size"])
        assertEquals("unsaved", session.editorValueState.value.text)
    }
    @Test fun exceptionsReleaseTheCommandBusyFlags() = runBlocking {
        val session = session(); val store = Store().apply { duringSave = { error("provider failed") } }
        val vm = vm(session, store, this)
        vm.saveCurrentWork()!!.join()
        assertFalse(vm.workSaving); assertFalse(session.assetBusy); assertFalse(vm.showBlockingProgress)
        assertEquals("unsaved", session.editorValueState.value.text)
    }

    @Test fun samplePromptIsDismissedOnlyAfterSuccessfulPersistence() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }
        val settingsStore = object : SettingsPersistence {
            var version = 0
            override val samplePromptVersion get() = version
            override fun dismissSamplePrompt(version: Int) { this.version = version }
            override fun load() = SettingsUiState()
            override fun save(state: SettingsUiState) {}
        }
        val settings = SettingsViewModel(settingsStore)
        val vm = WorkManagementViewModel(session, store, settings = settings, io = Dispatchers.Unconfined, operationScope = this)
        val samples = listOf(Work("sample", "Sample", "sample code"))
        vm.addSamples(samples, fromPrompt = true)!!.join()
        assertEquals(2, session.worksState.value.size)
        assertTrue(vm.showSamplePrompt); assertEquals(0, settings.samplePromptVersion)
        store.succeed = true
        vm.addSamples(samples, fromPrompt = true)!!.join()
        assertEquals(3, session.worksState.value.size)
        assertFalse(vm.showSamplePrompt); assertEquals(BuildConfig.VERSION_CODE, settings.samplePromptVersion)
    }

    @Test fun snapshotRestoreFailureKeepsCodeDraftsParametersAndHistory() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        vm.updateParameter("one", "size", "42")
        try {
            vm.commitSnapshotRestore(WorkSnapshot(code = "restored", files = mapOf("helper.js" to "restored helper")))
            fail("Expected save failure")
        } catch (_: IllegalStateException) {}
        assertEquals("unsaved", session.editorValueState.value.text)
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals("42", vm.parameterValues(session.worksState.value.first())["size"])
        assertEquals(1, session.undoStack.size)
    }
    @Test fun successfulSnapshotRestoreReplacesCodeAndClearsOnlyItsStaleDrafts() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        vm.updateParameter("one", "size", "42")
        session.fileDrafts["two/keep.js"] = "keep"
        vm.commitSnapshotRestore(WorkSnapshot(code = "restored", files = mapOf("new.js" to "restored helper"),
            parameterValues = mapOf("size" to "10")))
        assertEquals("restored", session.editorValueState.value.text)
        assertEquals("restored", store.persisted!!.works.first().code)
        assertEquals("10", vm.parameterValues(session.worksState.value.first())["size"])
        assertFalse(session.fileDrafts.containsKey("one/helper.js"))
        assertEquals("keep", session.fileDrafts["two/keep.js"])
        assertTrue(session.undoStack.isEmpty())
    }

    @Test fun parameterInsertionSavesMainAndAuxiliaryEditsAndKeepsUndo() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        val before = session.editorValueState.value
        assertTrue(vm.insertParameterDeclarations(PARAMETER_SAMPLE))
        val event = vm.events.first()
        assertTrue(event.rerun); assertTrue(event.forceRun)
        assertEquals(PARAMETER_SAMPLE + before.text, store.persisted!!.works.first().code)
        assertEquals("unsaved helper", store.persisted!!.works.first().files["helper.js"])
        assertEquals(before, session.undo(session.editorValueState.value))
    }
    @Test fun failedParameterSaveKeepsInsertedTextUndoAndPersistedWork() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val vm = vm(session, store, this)
        val before = session.editorValueState.value
        assertTrue(vm.insertParameterDeclarations(PARAMETER_SAMPLE))
        assertTrue(vm.events.first().failure)
        assertTrue(session.editorValueState.value.text.startsWith(PARAMETER_SAMPLE))
        assertEquals("saved", session.worksState.value.first().code)
        assertEquals(before, session.undo(session.editorValueState.value))
    }
    @Test fun parameterInsertionRejectsDuplicatesAcrossAuxiliaryDrafts() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        session.fileDrafts["one/helper.js"] = "// @rin number speed \"Speed\" 0 3 1 0.1"
        val before = session.editorValueState.value
        assertFalse(vm.insertParameterDeclarations(PARAMETER_SAMPLE))
        assertEquals(before, session.editorValueState.value)
        assertEquals(0, store.calls)
    }
    @Test fun physicsWorkPersistsTheRequiredLibraryBeforeSelectingIt() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        vm.createWork("Physics", "1:1", CanvasSizingMode.FIXED,
            WorkTemplate("1:1", 800, 800, WorkTemplateKind.PHYSICS_MATTER))!!.join()
        val work = store.persisted!!.works.last()
        assertEquals(mapOf("matter-js" to "0.20.0"), work.libraries.toMap())
        assertTrue(work.code.contains("Matter.Engine.create()"))
        assertEquals(work.id, session.activeWorkIdState.value)
    }

    @Test fun newWorkCreationSupportsBlockModeSoundBrushAndFolderSelection() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        vm.createWork(
            title = "BlockSound",
            ratio = "1:1",
            sizingMode = CanvasSizingMode.FIXED,
            template = WorkTemplate("1:1", 800, 800, WorkTemplateKind.BLOCK_SOUND),
            openInBlockMode = true,
            folderName = ""
        )!!.join()
        val soundWork = store.persisted!!.works.last()
        assertTrue(soundWork.p5SoundEnabled)
        assertTrue(session.blockModeState(soundWork.id).value)
        assertFalse(vm.showAddDialog)
        assertFalse(vm.workMenuExpanded)

        vm.createWork(
            title = "BrushWork",
            ratio = "4:3",
            sizingMode = CanvasSizingMode.RESPONSIVE,
            template = WorkTemplate("4:3", 800, 600, WorkTemplateKind.BRUSH),
            openInBlockMode = false,
            folderName = ""
        )!!.join()
        val brushWork = store.persisted!!.works.last()
        assertEquals(mapOf("p5.brush" to "2.2.1"), brushWork.libraries.toMap())
        assertFalse(brushWork.p5SoundEnabled)
        assertFalse(session.blockModeState(brushWork.id).value)
        assertTrue(brushWork.code.contains("brush.load()"))
    }

    @Test fun parameterInsertionRejectsCodeAndDuplicateLinesWithoutChangingTheEditor() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        val before = session.editorValueState.value
        assertFalse(vm.insertParameterDeclarations(PARAMETER_SAMPLE + "alert(1);"))
        assertFalse(vm.insertParameterDeclarations(PARAMETER_SAMPLE + PARAMETER_SAMPLE))
        assertEquals(before, session.editorValueState.value)
        assertEquals(0, store.calls)
    }

    @Test fun savingEditsReusesUntouchedWorksAndKeepsCommittedObjectsUnmodified() = runBlocking {
        val session = session(); val store = Store(); val vm = vm(session, store, this)
        val before = session.worksState.value
        vm.saveCurrentWork()!!.join()
        assertNotSame(before[0], session.worksState.value[0])
        assertSame(before[1], session.worksState.value[1])
        assertEquals("saved", before[0].code)
        assertEquals("old helper", before[0].files["helper.js"])
    }

    @Test fun metadataSaveCopiesOnlyItsTargetAndFailureKeepsOriginalObjects() = runBlocking {
        val session = cleanSession(); val store = Store(); val vm = vm(session, store, this)
        val before = session.worksState.value
        vm.togglePin("one")!!.join()
        assertFalse(before[0].isPinned)
        assertTrue(session.worksState.value[0].isPinned)
        assertSame(before[1], session.worksState.value[1])
        val committed = session.worksState.value
        store.succeed = false
        vm.addTag("one", "test")!!.join()
        assertSame(committed, session.worksState.value)
        assertTrue(session.worksState.value[0].tags.isEmpty())
    }

    @Test fun switchingPersistsPendingRatioAndDoesNotKeepSavingIt() = runBlocking {
        val session = cleanSession(); val store = Store(); val vm = vm(session, store, this)
        vm.draftPreviewRatio("16:9")
        vm.selectWork("two", false)!!.join()
        assertEquals(1, store.calls)
        assertEquals("16:9", store.persisted!!.works[0].previewAspectRatio)
        assertFalse(vm.hasPendingMetadata("one"))
        vm.selectWork("one", false)!!.join()
        assertEquals(1, store.calls)
    }

    private class Templates : UserTemplatePersistence {
        var entries = emptyList<Work>()
        var fail = false
        var failLoad = false
        var failAssets = false
        var duringLoad: (() -> Unit)? = null
        var captured: Work? = null
        override fun load(): List<Work> { duringLoad?.invoke(); check(!failLoad); return entries.map(::snapshotWork) }
        override fun save(templates: List<Work>) { check(!fail); entries = templates.map(::snapshotWork) }
        override fun captureAssets(template: Work) { check(!failAssets); captured = snapshotWork(template) }
        override fun prepareAssets(template: Work) { check(!failAssets) }
    }

    @Test fun templateRegistrationCapturesEditsAndDoesNotChangeEditorOrUndo() = runBlocking {
        val session = session(); val store = Store(); val templates = Templates()
        val vm = WorkManagementViewModel(session, store, io = Dispatchers.Unconfined,
            operationScope = this, templatePersistence = templates)
        vm.updateParameter("one", "speed", "2")
        vm.draftPreviewRatio("9:16")
        val before = session.editorValueState.value
        vm.showSaveTemplateDialog = true
        vm.saveUserTemplate("  My template  ")!!.join()
        val template = templates.entries.single()
        assertEquals("My template", template.title)
        assertEquals("unsaved", template.code)
        assertEquals("unsaved helper", template.files["helper.js"])
        assertEquals("2", template.parameterValues["speed"])
        assertEquals("9:16", template.previewAspectRatio)
        assertNotEquals("one", template.id)
        assertEquals(before, session.editorValueState.value)
        assertEquals("saved", session.lastSavedTextState.value)
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals(1, session.undoStack.size)
        assertEquals(0, store.calls)
        assertFalse(vm.showSaveTemplateDialog)
    }

    @Test fun failedTemplateRegistrationKeepsDialogEditsAndTemplateList() = runBlocking {
        for (assetFailure in listOf(false, true)) {
            val session = session(); val templates = Templates().apply { fail = !assetFailure; failAssets = assetFailure }
            val vm = WorkManagementViewModel(session, Store(), io = Dispatchers.Unconfined,
                operationScope = this, templatePersistence = templates)
            vm.showSaveTemplateDialog = true
            vm.saveUserTemplate("Template")!!.join()
            assertTrue(vm.userTemplates.isEmpty())
            assertTrue(vm.showSaveTemplateDialog)
            assertEquals("unsaved", session.editorValueState.value.text)
            assertEquals(1, session.undoStack.size)
            assertTrue(vm.events.first().failure)
        }
    }

    @Test fun creatingFromTemplatePersistsSourceEditsAndKeepsIndependentTemplate() = runBlocking {
        val session = session(); val store = Store()
        val templates = Templates().apply { entries = listOf(Work("template", "Template", "template code",
            files = mutableMapOf("extra.js" to "extra"), previewAspectRatio = "16:9",
            p5Version = P5_VERSION_LEGACY, p5SoundEnabled = true, libraries = mapOf("matter-js" to "0.20.0"))) }
        val vm = WorkManagementViewModel(session, store, io = Dispatchers.Unconfined,
            operationScope = this, templatePersistence = templates)
        vm.retryUserTemplates()!!.join()
        vm.showAddDialog = true
        vm.createWorkFromUserTemplate("Created", "template")!!.join()
        val created = session.worksState.value.last()
        assertEquals(created.id, session.activeWorkIdState.value)
        assertNotEquals("template", created.id)
        assertEquals("Created", created.title)
        assertEquals("template code", session.editorValueState.value.text)
        assertEquals("extra", created.files["extra.js"])
        assertEquals("16:9", created.previewAspectRatio)
        assertEquals(P5_VERSION_LEGACY, created.p5Version)
        assertTrue(created.p5SoundEnabled)
        assertEquals(mapOf("matter-js" to "0.20.0"), created.libraries)
        assertEquals("unsaved", store.persisted!!.works.first().code)
        assertEquals("unsaved helper", store.persisted!!.works.first().files["helper.js"])
        created.files["extra.js"] = "changed"
        assertEquals("extra", templates.entries.single().files["extra.js"])
        assertEquals("extra", vm.userTemplates.single().files["extra.js"])
        assertFalse(vm.showAddDialog)
    }

    @Test fun failedTemplateCreationPreservesSelectedWorkAndDrafts() = runBlocking {
        for (assetFailure in listOf(false, true)) {
            val session = session(); val store = Store().apply { succeed = assetFailure }
            val templates = Templates().apply { entries = listOf(Work("template", "Template", "code")); failAssets = assetFailure }
            val vm = WorkManagementViewModel(session, store, io = Dispatchers.Unconfined,
                operationScope = this, templatePersistence = templates)
            vm.retryUserTemplates()!!.join()
            vm.showAddDialog = true
            vm.createWorkFromUserTemplate("Created", "template")!!.join()
            assertEquals("one", session.activeWorkIdState.value)
            assertEquals("unsaved", session.editorValueState.value.text)
            assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
            assertEquals(1, session.undoStack.size)
            assertEquals(2, session.worksState.value.size)
            assertTrue(vm.showAddDialog)
            assertTrue(vm.events.first().failure)
        }
    }

    @Test fun templateDeletionCommitsOnlyAfterSuccessfulSave() = runBlocking {
        val session = session(); val store = Store()
        val templates = Templates().apply { entries = listOf(Work("template", "Template", "code")) }
        val vm = WorkManagementViewModel(session, store, io = Dispatchers.Unconfined,
            operationScope = this, templatePersistence = templates)
        vm.retryUserTemplates()!!.join()
        templates.fail = true
        vm.deleteUserTemplate("template")!!.join()
        assertEquals("template", vm.userTemplates.single().id)
        templates.fail = false
        vm.deleteUserTemplate("template")!!.join()
        assertTrue(vm.userTemplates.isEmpty())
        assertTrue(templates.entries.isEmpty())
        assertEquals(0, store.calls)
        assertEquals(2, session.worksState.value.size)
        assertEquals("unsaved", session.editorValueState.value.text)
    }

    @Test fun unreadableTemplateStoreBlocksWritesUntilRetrySucceeds() = runBlocking {
        val session = session(); val templates = Templates().apply { failLoad = true }
        val vm = WorkManagementViewModel(session, Store(), io = Dispatchers.Unconfined,
            operationScope = this, templatePersistence = templates)
        vm.retryUserTemplates()!!.join()
        assertTrue(vm.templateLoadFailed)
        vm.saveUserTemplate("New")!!.join()
        assertTrue(vm.userTemplates.isEmpty())
        assertTrue(templates.entries.isEmpty())
        templates.failLoad = false
        vm.retryUserTemplates()!!.join()
        assertFalse(vm.templateLoadFailed)
        vm.saveUserTemplate("New")!!.join()
        assertEquals("New", vm.userTemplates.single().title)
    }
    @Test fun galleryDuplicateKeepsTheActiveEditorAndSavesItsDrafts() = runBlocking {
        val session = session(); val store = Store(); val model = vm(session, store, this)
        model.workMenuExpanded = true
        model.duplicateGalleryWork("two")!!.join()
        assertEquals("one", session.activeWorkIdState.value)
        assertEquals(TextFieldValue("unsaved", TextRange(3)), session.editorValueState.value)
        assertEquals(1, session.undoStack.size)
        assertTrue(model.workMenuExpanded)
        val copy = session.worksState.value.last()
        assertNotEquals("two", copy.id)
        assertEquals("second saved", copy.code)
        assertEquals("unsaved helper", session.worksState.value.first().files["helper.js"])
    }

    @Test fun failedGalleryDuplicateDoesNotAddWorkOrCommitEditingState() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val model = vm(session, store, this)
        val before = session.worksState.value
        model.duplicateGalleryWork("two")!!.join()
        assertSame(before, session.worksState.value)
        assertEquals("saved", session.lastSavedTextState.value)
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        assertEquals(1, session.undoStack.size)
    }

    @Test fun galleryRenameDoesNotSwitchOrDiscardTheCurrentEditor() = runBlocking {
        val session = session(); val store = Store(); val model = vm(session, store, this)
        model.galleryRenameWorkId = "two"
        model.renameWork("two", "Renamed")!!.join()
        assertEquals("Renamed", session.worksState.value[1].title)
        assertEquals("one", session.activeWorkIdState.value)
        assertEquals("unsaved", session.editorValueState.value.text)
        assertEquals(1, session.undoStack.size)
        assertNull(model.galleryRenameWorkId)
    }

    @Test fun bulkTagsAreAtomicCaseInsensitiveAndLeaveUnselectedWorksAlone() = runBlocking {
        val session = cleanSession(); val store = Store(); val model = vm(session, store, this)
        session.worksState.value = session.worksState.value + Work("three", "Third", "third", tags = listOf("keep"))
        model.galleryTagIds = setOf("one", "two")
        store.succeed = false
        model.tagGalleryWorks(setOf("one", "two"), " #Test ")!!.join()
        assertTrue(session.worksState.value.first().tags.isEmpty())
        assertEquals(setOf("one", "two"), model.galleryTagIds)
        store.succeed = true
        model.tagGalleryWorks(setOf("one", "two"), " #Test ")!!.join()
        model.tagGalleryWorks(setOf("one", "two"), "test")!!.join()
        assertEquals(listOf("Test"), session.worksState.value[0].tags.toList())
        assertEquals(listOf("Test"), session.worksState.value[1].tags.toList())
        assertEquals(listOf("keep"), session.worksState.value[2].tags.toList())
        model.tagGalleryWorks(setOf("one", "two"), "TEST", remove = true)!!.join()
        assertTrue(session.worksState.value[0].tags.isEmpty())
        assertTrue(session.worksState.value[1].tags.isEmpty())
    }

    @Test fun inactiveDeleteAndUndoPreserveNewerEditorTextSelectionAndUndo() = runBlocking {
        val session = session(); val store = Store(); val model = vm(session, store, this)
        model.deleteGalleryWorks(setOf("two"))!!.join()
        val token = model.deletionUndoToken!!
        assertEquals("one", session.activeWorkIdState.value)
        assertEquals(1, session.undoStack.size)
        session.editorValueState.value = TextFieldValue("newer", TextRange(2))
        model.undoGalleryDeletion(token)!!.join()
        assertEquals(listOf("one", "two"), session.worksState.value.map { it.id })
        assertEquals(TextFieldValue("newer", TextRange(2)), session.editorValueState.value)
        assertEquals("newer", store.persisted!!.works.first().code)
        assertEquals(1, session.undoStack.size)
        assertNull(model.deletionUndoToken)
    }

    @Test fun bulkDeleteUndoRetainsUnsavedFilesConfigurationAndOriginalIds() = runBlocking {
        val session = session(); val store = Store(); val model = vm(session, store, this)
        session.worksState.value = session.worksState.value + Work("three", "Third", "third")
        model.draftPreviewRatio("16:9")
        model.deleteGalleryWorks(setOf("one", "two"))!!.join()
        assertEquals("three", session.activeWorkIdState.value)
        val token = model.deletionUndoToken!!
        model.undoGalleryDeletion(token)!!.join()
        assertEquals(listOf("one", "two", "three"), session.worksState.value.map { it.id })
        assertEquals("unsaved", session.worksState.value[0].code)
        assertEquals("unsaved helper", session.worksState.value[0].files["helper.js"])
        assertEquals("16:9", session.worksState.value[0].previewAspectRatio)
        assertEquals("three", session.activeWorkIdState.value)
    }

    @Test fun failedDeleteAndFailedUndoKeepDataAndAllowRetry() = runBlocking {
        val session = session(); val store = Store().apply { succeed = false }; val model = vm(session, store, this)
        model.galleryDeleteIds = setOf("two")
        model.deleteGalleryWorks(setOf("two"))!!.join()
        assertEquals(2, session.worksState.value.size)
        assertNull(model.deletionUndoToken)
        assertEquals(setOf("two"), model.galleryDeleteIds)
        assertEquals("unsaved helper", session.fileDrafts["one/helper.js"])
        store.succeed = true
        model.deleteGalleryWorks(setOf("two"))!!.join()
        val token = model.deletionUndoToken!!
        store.succeed = false
        model.undoGalleryDeletion(token)!!.join()
        assertEquals(1, session.worksState.value.size)
        assertEquals(token, model.deletionUndoToken)
        store.succeed = true
        model.undoGalleryDeletion(token)!!.join()
        assertEquals(2, session.worksState.value.size)
    }

    @Test fun selectingEveryWorkForDeletionNeverWritesAnEmptyStore() = runBlocking {
        val session = session(); val store = Store(); val model = vm(session, store, this)
        model.deleteGalleryWorks(setOf("one", "two"))!!.join()
        assertEquals(0, store.calls)
        assertEquals(2, session.worksState.value.size)
        assertEquals("unsaved", session.editorValueState.value.text)
    }

    private class LazyGalleryStore : WorkPersistence {
        val originals = listOf(Work("one", "First", "saved"),
            Work("two", "Second", "deferred code", files = mutableMapOf("helper.js" to "deferred helper")))
        var calls = 0
        var missing = false
        override fun loadLocal() = WorkStore(originals, "one")
        override fun loadFolder(folderUri: Uri) = loadLocal()
        override fun loadResult(folderUri: Uri?, eager: Boolean): WorkLoadResult = WorkLoadResult.Loaded(
            WorkStore(listOf(originals[0], Work("two", "Second", "").also { it.bodyLoaded = false }), "one"),
            deferredWorkIds = setOf("two"))
        override fun loadWork(folderUri: Uri?, workId: String): Work? =
            if (missing) null else originals.find { it.id == workId }?.let(::snapshotWork)
        override fun save(folderUri: Uri?, works: List<Work>, activeId: String): Boolean { calls++; return true }
    }

    @Test fun thumbnailReadsDeferredBodyWithoutPublishingOrSavingIt() = runBlocking {
        val session = EditorSessionViewModel(); val store = LazyGalleryStore()
        val model = WorkManagementViewModel(session, store, io = Dispatchers.Unconfined, operationScope = this)
        model.initialize { emptyList() }
        val placeholder = session.worksState.value.last()
        val input = model.thumbnailInput("two", null)!!
        assertEquals("deferred code", input.source)
        assertEquals("deferred helper", input.files["helper.js"])
        assertSame(placeholder, session.worksState.value.last())
        assertFalse(placeholder.bodyLoaded)
        assertEquals("one", session.activeWorkIdState.value)
        assertEquals(0, store.calls)
        store.missing = true
        assertNull(model.thumbnailInput("two", null))
    }

    @Test fun galleryOperationsLoadDeferredBodiesBeforeCopyingOrDeleting() = runBlocking {
        val session = EditorSessionViewModel(); val store = LazyGalleryStore()
        val model = WorkManagementViewModel(session, store, io = Dispatchers.Unconfined, operationScope = this)
        model.initialize { emptyList() }
        model.duplicateGalleryWork("two")!!.join()
        assertEquals("deferred code", session.worksState.value.last().code)
        assertEquals("deferred helper", session.worksState.value.last().files["helper.js"])
        model.deleteGalleryWorks(setOf("two"))!!.join()
        model.undoGalleryDeletion(model.deletionUndoToken!!)!!.join()
        assertEquals("deferred code", session.worksState.value.first { it.id == "two" }.code)
    }

    @Test fun missingReplacementBodyFailsBeforeDurableDeletion() = runBlocking {
        val session = EditorSessionViewModel(); val store = LazyGalleryStore()
        val model = WorkManagementViewModel(session, store, io = Dispatchers.Unconfined, operationScope = this)
        model.initialize { emptyList() }
        store.missing = true
        model.deleteGalleryWorks(setOf("one"))!!.join()
        assertEquals(0, store.calls)
        assertEquals("one", session.activeWorkIdState.value)
        assertNull(model.deletionUndoToken)
    }

    @Test fun queuedMutationAndNavigationExecuteInOrder() = runBlocking {
        val session = session(); val store = Store(); val vm = WorkManagementViewModel(session, store, io = Dispatchers.IO, operationScope = this)
        val slowSave = CompletableDeferred<Unit>()
        val saveEntered = CompletableDeferred<Unit>()
        store.duringSave = {
            saveEntered.complete(Unit)
            runBlocking { withTimeout(5000) { slowSave.await() } }
        }
        val metrics = PerformanceMeasurements(true)
        vm.measurements = metrics
        val saveJob = vm.saveCurrentWork()!!
        withTimeout(5000) { saveEntered.await() }
        assertTrue(vm.workSaving)

        // Request selectWork while save is in flight
        vm.selectWork("two", openMenu = false)
        // Release save
        store.duringSave = null
        slowSave.complete(Unit)
        withTimeout(5000) { saveJob.join() }

        // Wait until navigation completes
        assertEquals("two", session.activeWorkIdState.value)
        assertEquals("second saved", session.editorValueState.value.text)
        assertEquals(1L, metrics.operation(PerformanceOperation.WORK_SWITCH).count)
    }

    @Test fun multipleNavigationRequestsKeepOnlyLatest() = runBlocking {
        val session = EditorSessionViewModel().apply {
            initialize(listOf(
                Work("one", "First", "saved"),
                Work("two", "Second", "second saved"),
                Work("three", "Third", "third saved")
            ), "one")
        }
        session.editorValueState.value = TextFieldValue("changed before save")
        val store = Store(); val vm = WorkManagementViewModel(session, store, io = Dispatchers.IO, operationScope = this)
        val slowSave = CompletableDeferred<Unit>()
        val saveEntered = CompletableDeferred<Unit>()
        store.duringSave = {
            saveEntered.complete(Unit)
            runBlocking { withTimeout(5000) { slowSave.await() } }
        }
        val saveJob = vm.saveCurrentWork()!!
        withTimeout(5000) { saveEntered.await() }

        // Request two different navigations while save is active
        vm.selectWork("two", openMenu = false)
        vm.selectWork("three", openMenu = false)

        store.duringSave = null
        slowSave.complete(Unit)
        withTimeout(5000) { saveJob.join() }

        // Only "three" (the latest navigation request) should be executed
        assertEquals("three", session.activeWorkIdState.value)
    }

    @Test fun failedMutationAbortsPendingNavigationAndPreservesEdits() = runBlocking {
        val session = session(); val store = Store(); val vm = WorkManagementViewModel(session, store, io = Dispatchers.IO, operationScope = this)
        val slowSave = CompletableDeferred<Unit>()
        val saveEntered = CompletableDeferred<Unit>()
        store.duringSave = {
            saveEntered.complete(Unit)
            runBlocking { withTimeout(5000) { slowSave.await() } }
            store.succeed = false
        }
        val saveJob = vm.saveCurrentWork()!!
        withTimeout(5000) { saveEntered.await() }

        vm.selectWork("two", openMenu = false)

        store.duringSave = null
        slowSave.complete(Unit)
        withTimeout(5000) { saveJob.join() }

        // Because save failed, navigation must be aborted and edits preserved on work "one"
        assertEquals("one", session.activeWorkIdState.value)
        assertEquals("unsaved", session.editorValueState.value.text)
    }
    @Test fun savingTemplateWaitsForExistingTemplatesBeforeAppending() = runBlocking {
        val session = session()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val templates = Templates().apply {
            entries = listOf(Work("existing", "Existing", "original"))
            duringLoad = { entered.complete(Unit); runBlocking { withTimeout(5000) { release.await() } } }
        }
        val model = WorkManagementViewModel(session, Store(), io = Dispatchers.IO,
            operationScope = this, templatePersistence = templates)
        val job = model.saveUserTemplate("New")!!
        withTimeout(5000) { entered.await() }
        assertEquals(listOf("existing"), templates.entries.map { it.id })
        release.complete(Unit)
        withTimeout(5000) { job.join() }
        assertEquals(listOf("Existing", "New"), templates.entries.map { it.title })
    }

    @Test fun queuedAuxiliaryAndRuntimeChangesKeepTheirOriginalTargetAfterCreation() = runBlocking {
        val session = session(); val store = Store(); val model = vm(session, store, this)
        val creation = model.duplicateWork()!!
        model.saveAuxiliaryFiles(mapOf("helper.js" to "original target helper"))
        model.saveRuntime(P5_VERSION_LEGACY, true, emptyMap())
        withTimeout(5000) { creation.join() }
        val original = session.worksState.value.first { it.id == "one" }
        val copy = session.worksState.value.first { it.id == session.activeWorkIdState.value }
        assertNotEquals(original.id, copy.id)
        assertEquals("original target helper", original.files["helper.js"])
        assertEquals(P5_VERSION_LEGACY, original.p5Version)
        assertTrue(original.p5SoundEnabled)
        assertEquals("unsaved helper", copy.files["helper.js"])
        assertFalse(copy.p5SoundEnabled)
        assertEquals("unsaved", session.editorValueState.value.text)
    }

    @Test fun queuedCommandsWaitForSnapshotOwnerAndResumeAfterCompletion() = runBlocking {
        val session = session(); val store = Store(); val model = vm(session, store, this)
        session.snapshotOperationWorkId = "one"
        session.assetBusy = true
        val job = model.saveCurrentWork()!!
        model.selectWork("two", false)
        yield()
        assertEquals(0, store.calls)
        assertTrue(session.assetBusy)
        assertEquals("one", session.activeWorkIdState.value)
        session.snapshotOperationWorkId = null
        session.assetBusy = false
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        withTimeout(5000) { job.join() }
        assertEquals("two", session.activeWorkIdState.value)
        assertEquals("unsaved", store.persisted!!.works.first { it.id == "one" }.code)
    }

    private suspend fun prefetchFixture(scope: CoroutineScope, count: Int = 5):
        Triple<EditorSessionViewModel, Store, WorkManagementViewModel> {
        val session = EditorSessionViewModel()
        val store = Store().apply {
            persisted = WorkStore((1..count).map { index ->
                Work("$index", "Work $index", "saved code $index",
                    files = mutableMapOf("helper.js" to "helper $index"),
                    isPinned = index == 3)
            }, "1")
            deferredIds = (2..count).map { "$it" }.toSet()
        }
        val model = vm(session, store, scope)
        model.initialize { emptyList() }
        model.workMenuExpanded = true
        return Triple(session, store, model)
    }

    @Test fun prefetchPublishesIndependentBodiesOnlyForNearbyWorks() = runBlocking {
        val (session, store, model) = prefetchFixture(this)
        val placeholder = session.worksState.value.first { it.id == "4" }
        assertFalse(placeholder.bodyLoaded)
        session.editorValueState.value = TextFieldValue("unsaved editor")
        model.prioritizeThumbnails(listOf("4", "5"))
        model.setPrefetchAllowed(true)
        withTimeout(3000) { while (!session.worksState.value.first { it.id == "5" }.bodyLoaded) delay(10) }
        model.setPrefetchAllowed(false)
        assertEquals(listOf("4", "5"), store.lowPriorityCalls)
        val loaded = session.worksState.value.first { it.id == "4" }
        assertNotSame(placeholder, loaded)
        assertFalse(placeholder.bodyLoaded)
        assertEquals("", placeholder.code)
        assertEquals("saved code 4", loaded.code)
        assertEquals("helper 4", loaded.files["helper.js"])
        assertFalse(session.worksState.value.first { it.id == "3" }.bodyLoaded) // Pinned, but offscreen.
        assertEquals("unsaved editor", session.editorValueState.value.text)
        assertEquals("1", session.activeWorkIdState.value)
        assertEquals(0, store.calls)
    }

    @Test fun prefetchStopsOnCloseAndEmptyDisposalPriorityCannotRestartIt() = runBlocking {
        val (session, store, model) = prefetchFixture(this)
        store.duringLowPriorityLoad = {
            model.workMenuExpanded = false
            model.prioritizeThumbnails(emptyList())
        }
        model.prioritizeThumbnails(listOf("2", "3"))
        model.setPrefetchAllowed(true)
        delay(100)
        assertEquals(listOf("2"), store.lowPriorityCalls)
        assertFalse(session.worksState.value.first { it.id == "2" }.bodyLoaded)
        model.requestPrefetch()
        delay(50)
        assertEquals(listOf("2"), store.lowPriorityCalls)
    }

    @Test fun prefetchRejectsResultAfterLeavingForegroundAndResumesWhenAllowed() = runBlocking {
        val (session, store, model) = prefetchFixture(this)
        store.duringLowPriorityLoad = { model.setPrefetchAllowed(false) }
        model.prioritizeThumbnails(listOf("2"))
        model.setPrefetchAllowed(true)
        delay(50)
        assertFalse(session.worksState.value.first { it.id == "2" }.bodyLoaded)
        store.duringLowPriorityLoad = null
        model.setPrefetchAllowed(true)
        withTimeout(3000) { while (!session.worksState.value.first { it.id == "2" }.bodyLoaded) delay(10) }
        model.setPrefetchAllowed(false)
        assertEquals(listOf("2", "2"), store.lowPriorityCalls)
    }

    @Test fun prefetchWaitsForScrollingAndSnapshotOperations() = runBlocking {
        val (session, store, model) = prefetchFixture(this)
        model.prioritizeThumbnails(listOf("2"))
        model.thumbnailScrolling = true
        model.setPrefetchAllowed(true)
        delay(50)
        assertTrue(store.lowPriorityCalls.isEmpty())
        model.thumbnailScrolling = false
        session.snapshotOperationWorkId = "1"
        model.requestPrefetch()
        delay(50)
        assertTrue(store.lowPriorityCalls.isEmpty())
        session.snapshotOperationWorkId = null
        model.setPrefetchAllowed(true)
        withTimeout(3000) { while (!session.worksState.value.first { it.id == "2" }.bodyLoaded) delay(10) }
        model.setPrefetchAllowed(false)
    }

    @Test fun prefetchDoesNotRunWhileWorkIsSaving() = runBlocking {
        val (session, store, model) = prefetchFixture(this)
        model.prioritizeThumbnails(listOf("2"))
        session.editorValueState.value = TextFieldValue("modified")
        store.duringSave = {
            model.setPrefetchAllowed(true)
            assertTrue(store.lowPriorityCalls.isEmpty())
        }
        model.saveCurrentWork()!!.join()
        model.setPrefetchAllowed(false)
        assertTrue(store.lowPriorityCalls.isEmpty())
    }

    @Test fun prefetchReordersAnAlreadyStartedReadWithoutPublishingItsStaleResult() = runBlocking {
        val (session, store, model) = prefetchFixture(this)
        store.duringLowPriorityLoad = { id ->
            if (id == "2") model.prioritizeThumbnails(listOf("4", "3"))
        }
        model.prioritizeThumbnails(listOf("2", "3"))
        model.setPrefetchAllowed(true)
        withTimeout(3000) { while (!session.worksState.value.first { it.id == "3" }.bodyLoaded) delay(10) }
        model.setPrefetchAllowed(false)
        assertEquals(listOf("2", "4", "3"), store.lowPriorityCalls)
        assertFalse(session.worksState.value.first { it.id == "2" }.bodyLoaded)
    }

    @Test fun prefetchCountBudgetSurvivesReopeningAndPriorityChanges() = runBlocking {
        val (session, store, model) = prefetchFixture(this, count = 16)
        model.prioritizeThumbnails((2..13).map { "$it" })
        model.setPrefetchAllowed(true)
        withTimeout(3000) { while (!session.worksState.value.first { it.id == "13" }.bodyLoaded) delay(10) }
        model.setPrefetchAllowed(false)
        model.workMenuExpanded = false
        model.prioritizeThumbnails(emptyList())
        model.workMenuExpanded = true
        model.prioritizeThumbnails(listOf("14", "15", "16"))
        model.setPrefetchAllowed(true)
        delay(100)
        assertEquals(12, store.lowPriorityCalls.size)
        assertFalse(session.worksState.value.first { it.id == "14" }.bodyLoaded)
        model.setPrefetchAllowed(false)
        model.selectWork("14", false)!!.join()
        assertEquals("saved code 14", session.editorValueState.value.text)
    }

    @Test fun prefetchTextBudgetIncludesSupportingFilesAndHistory() = runBlocking {
        val (session, store, model) = prefetchFixture(this)
        val large = store.persisted!!.works.first { it.id == "2" }
        large.files["large.js"] = "x".repeat(1024 * 1024)
        large.revisions.add(WorkRevision("x".repeat(1024 * 1024), 1L))
        model.prioritizeThumbnails(listOf("2", "3"))
        model.setPrefetchAllowed(true)
        withTimeout(3000) { while (!session.worksState.value.first { it.id == "3" }.bodyLoaded) delay(10) }
        model.setPrefetchAllowed(false)
        assertFalse(session.worksState.value.first { it.id == "2" }.bodyLoaded)
        assertEquals(listOf("2", "3"), store.lowPriorityCalls)
    }
    @Test fun prefetchTextBudgetIsCumulativeAcrossPriorityChanges() = runBlocking {
        val (session, store, model) = prefetchFixture(this)
        store.persisted!!.works.filter { it.id in setOf("2", "3") }.forEach {
            it.files["large.js"] = "x".repeat(1100 * 1024)
        }
        model.prioritizeThumbnails(listOf("2"))
        model.setPrefetchAllowed(true)
        withTimeout(3000) { while (!session.worksState.value.first { it.id == "2" }.bodyLoaded) delay(10) }
        model.prioritizeThumbnails(listOf("3", "4"))
        withTimeout(3000) { while (!session.worksState.value.first { it.id == "4" }.bodyLoaded) delay(10) }
        model.setPrefetchAllowed(false)
        assertFalse(session.worksState.value.first { it.id == "3" }.bodyLoaded)
        assertEquals(listOf("2", "3", "4"), store.lowPriorityCalls)
    }

    @Test fun userWorkStoreExcludesOfficialSamplesAndFallsBackActiveId() {
        val sample = Work("builtin-sample:halo", "Halo", "draw()", isSample = true)
        val imported = Work("imported-1", "Imported", "setup()")
        val store = userWorkStore(listOf(sample, imported), sample.id)
        assertEquals(listOf("imported-1"), store.works.map { it.id })
        assertEquals("imported-1", store.activeWorkId)
    }

    @Test fun restoreCurrentWorkRespectsConflictPendingAndSavePreviewRatioDoesNotHijackActiveWork() = runBlocking {
        val session = session(); val store = Store()
        store.persisted = WorkStore(session.worksState.value.map(::snapshotWork), "one")
        var forceConflict = false
        val conflictStore = object : WorkPersistence by store {
            override fun saveResult(folderUri: Uri?, works: List<Work>, activeId: String): WorkSaveResult =
                if (forceConflict) WorkSaveResult.Conflict else super.saveResult(folderUri, works, activeId)
        }
        val vm = WorkManagementViewModel(session, conflictStore, io = Dispatchers.Unconfined, operationScope = this, main = Dispatchers.Unconfined)
        forceConflict = true
        vm.saveCurrentWork()!!.join()
        assertEquals(WorkOperationState.CONFLICT, vm.operationState)
        vm.restoreCurrentWork()!!.join()
        assertEquals(WorkOperationState.CONFLICT, vm.operationState)
        assertEquals("unsaved", session.editorValueState.value.text)

        forceConflict = false
        vm.mergeExternalChanges()!!.join()
        val job = vm.savePreviewRatio("16:9")
        session.activateWorkEditor("two", "second saved", resume = true, retainedIds = setOf("one", "two"))
        job.join()
        assertEquals("two", store.persisted?.activeWorkId)
        assertEquals("16:9", session.worksState.value.first { it.id == "one" }.previewAspectRatio)
    }

}
