package com.hikariatelier.app

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PREFETCH_MAX_WORKS = 12
private const val PREFETCH_MAX_TEXT_BYTES = 4L * 1024 * 1024

internal class WorkPrefetchController(
    private val session: EditorSessionViewModel,
    private val persistence: WorkPersistence,
    private val measurements: PerformanceMeasurements?,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val main: CoroutineDispatcher,
    private val deferredWorkIds: MutableSet<String>,
    private val selectedFolderUri: () -> Uri?,
    private val canRunPrefetchGate: () -> Boolean
) {
    var thumbnailPriorityIds by mutableStateOf<List<String>>(emptyList())
        private set

    private var prefetchJob: Job? = null
    private var prefetchAllowed = false
    // Cumulative for this ViewModel: reopening/scrolling must not reset the budget
    // and gradually materialize the entire store. Foreground loads are unrestricted.
    private var prefetchedCount = 0
    private var prefetchedTextBytes = 0L

    fun prioritizeThumbnails(ids: List<String>) {
        val distinct = ids.distinct()
        if (thumbnailPriorityIds != distinct) {
            thumbnailPriorityIds = distinct
            cancel()
        }
        requestPrefetch()
    }

    fun setPrefetchAllowed(allowed: Boolean) {
        prefetchAllowed = allowed
        if (!allowed) {
            cancel()
        } else {
            requestPrefetch()
        }
    }

    fun cancel() {
        prefetchJob?.cancel()
        prefetchJob = null
    }

    private fun canPrefetch(): Boolean = prefetchAllowed && canRunPrefetchGate() &&
        measurements?.loadState?.let { !it.heavyLoad && !it.jankActive } != false &&
        prefetchedCount < PREFETCH_MAX_WORKS && prefetchedTextBytes < PREFETCH_MAX_TEXT_BYTES

    fun requestPrefetch() {
        if (!canPrefetch() || deferredWorkIds.isEmpty() || prefetchJob?.isActive == true) return
        val folder = selectedFolderUri()
        // The gallery already supplies visible items and four nearby items.
        // Empty priorities (including onDispose) must never start a full-store scan.
        val targetOrder = thumbnailPriorityIds.filter { it in deferredWorkIds }.take(PREFETCH_MAX_WORKS)
        if (targetOrder.isEmpty()) return
        val job = scope.launch(io, start = CoroutineStart.LAZY) {
            for (targetId in targetOrder) {
                ensureActive()
                val needsLoad = withContext(main) {
                    canPrefetch() && targetId in deferredWorkIds && folder == selectedFolderUri()
                }
                if (!needsLoad) break
                val body = try {
                    persistence.loadWorkLowPriority(folder, targetId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                ensureActive()
                if (body != null && body.bodyLoaded && body.id == targetId) {
                    val textBytes = prefetchTextBytes(body)
                    withContext(main) {
                        if (canPrefetch() && targetId in deferredWorkIds && folder == selectedFolderUri() &&
                            prefetchedTextBytes + textBytes <= PREFETCH_MAX_TEXT_BYTES &&
                            session.worksState.value.any { it.id == targetId && !it.bodyLoaded }
                        ) {
                            session.worksState.value = session.worksState.value.map {
                                if (it.id == targetId && !it.bodyLoaded) body else it
                            }
                            deferredWorkIds.remove(targetId)
                            prefetchedCount++
                            prefetchedTextBytes += textBytes
                        }
                    }
                }
                delay(32)
            }
        }
        prefetchJob = job
        job.start()
    }
}
