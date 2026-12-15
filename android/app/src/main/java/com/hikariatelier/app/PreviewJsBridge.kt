package com.hikariatelier.app

import android.os.SystemClock
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class PreviewJsBridge(private val controller: PreviewController) {
    private val recording get() = controller.models.recording

    @JavascriptInterface
    fun onPreviewReady(token: String) {
        controller.onMain(token) {
            controller.executionCoordinator.notifyRuntimeReady(token)
            controller.webView?.let { controller.setupWebMessagePort(it, token) }
            if (!controller.isError && controller.isLoading) {
                controller.performance.measurements.record(
                    PerformanceOperation.PREVIEW_READY,
                    (SystemClock.elapsedRealtime() - controller.runStartedAt) * 1_000_000
                )
                // Safety fallback: if a sketch has no draw() loop or WebView drops VisualStateCallback,
                // guarantee that the loading spinner clears within 350ms of setup completion.
                controller.loadingFallbackJob?.cancel()
                controller.loadingFallbackJob = controller.activity.lifecycleScope.launch {
                    delay(350L)
                    controller.markVisualReadyAndClearLoading(token)
                }
            }
        }
    }

    @JavascriptInterface
    fun onPreviewVisualReady(token: String) {
        controller.onMain(token) {
            val host = controller.webView ?: return@onMain
            // Primary: clear on next committed WebView frame
            runCatching {
                host.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) {
                        controller.markVisualReadyAndClearLoading(token)
                    }
                })
            }
            // Fallback: guarantee spinner clears within 120ms even if WebView compositor skips callback
            controller.loadingFallbackJob?.cancel()
            controller.loadingFallbackJob = controller.activity.lifecycleScope.launch {
                delay(120L)
                controller.markVisualReadyAndClearLoading(token)
            }
        }
    }

    @JavascriptInterface
    fun onPassThroughThumbnailReady(token: String, encoded: String) {
        if (encoded.isBlank()) return
        controller.onMain(token) {
            val workId = controller.session.workId ?: return@onMain
            val input = controller.runInput?.takeIf { it.token == token } ?: return@onMain
            controller.activity.lifecycleScope.launch {
                val fp = withContext(Dispatchers.Default) { thumbnailFingerprint(input) }
                val stored = controller.images.storeEncoded(workId, encoded, fp)
                if (stored != null && !controller.disposed) {
                    controller.models.works.notifyPreviewUpdated(workId)
                }
            }
        }
    }

    @JavascriptInterface
    fun onWatchValue(token: String, line: Int, textValue: String) {
        controller.onMain(token) {
            if (line > 0) controller.watchValues[line] = textValue
        }
    }

    @JavascriptInterface
    fun onWatchBatch(token: String, json: String) {
        if (controller.session.isCurrent(token)) {
            controller.applyWatchBatchJson(json, token)
        }
    }

    @JavascriptInterface
    fun setSensorsEnabled(token: String, enabled: Boolean) {
        controller.onMain(token) {
            controller.sensors.setEnabled(enabled)
            controller.updateSensorPlayback()
        }
    }

    @JavascriptInterface
    fun getSketchCode(token: String): String {
        val raw = controller.session.snapshotFor(token)?.sketchCode.orEmpty()
        return instrumentInlineWatchComments(raw)
    }

    @JavascriptInterface fun getP5Version(token: String): String = controller.session.snapshotFor(token)?.p5Version.orEmpty()
    @JavascriptInterface fun isP5SoundEnabled(token: String): Boolean = controller.session.snapshotFor(token)?.soundEnabled == true
    @JavascriptInterface fun getWorkLibraries(token: String): String = controller.session.snapshotFor(token)?.libraries ?: "{}"
    @JavascriptInterface fun getWorkParameters(token: String): String = controller.session.snapshotFor(token)?.parameters ?: "{}"
    @JavascriptInterface fun getWorkShaders(token: String): String = controller.session.snapshotFor(token)?.shaders ?: "{}"
    @JavascriptInterface fun getProjectConfig(token: String): String = controller.session.snapshotFor(token)?.projectConfig ?: "{}"
    @JavascriptInterface fun supportsFileDownloadResult(): Boolean = true

    @JavascriptInterface
    fun beginFileDownload(owner: String, id: String, filename: String, mime: String): Boolean =
        synchronized(controller.fileTransferLock) {
            val metadata = sketchDownloadMetadata(owner, id, filename, mime) ?: return@synchronized false
            if (controller.disposed || !controller.session.isCurrent(owner) || controller.fileTransferMetadata != null || !controller.fileTransfer.begin(id)) false
            else { controller.fileTransferMetadata = metadata; true }
        }

    @JavascriptInterface
    fun appendFileDownloadChunk(owner: String, id: String, encoded: String): Boolean =
        synchronized(controller.fileTransferLock) {
            if (controller.disposed || !controller.session.isCurrent(owner) || controller.fileTransferMetadata?.id != id || controller.fileTransferMetadata?.owner != owner) false
            else controller.fileTransfer.append(id, encoded).also { if (!it) controller.fileTransferMetadata = null }
        }

    @JavascriptInterface
    fun abortFileDownload(owner: String, id: String) {
        synchronized(controller.fileTransferLock) {
            if (controller.fileTransferMetadata?.id == id && controller.fileTransferMetadata?.owner == owner) controller.abortFileTransfer()
        }
    }

    @JavascriptInterface
    fun finishFileDownload(owner: String, id: String) {
        val completed = synchronized(controller.fileTransferLock) {
            val metadata = controller.fileTransferMetadata
            if (controller.disposed || !controller.session.isCurrent(owner) || metadata?.id != id || metadata.owner != owner) null
            else controller.fileTransfer.finish(id)?.let { PendingSketchDownload(metadata, it) }
                .also { controller.fileTransferMetadata = null }
        }
        if (completed == null) {
            controller.onMain(owner) {
                controller.evaluate("window.__editRinFileDownloadResult?.(${JSONObject.quote(id)},false,${JSONObject.quote(controller.text("ファイルを保存できませんでした"))})")
            }
            return
        }
        controller.activity.runOnUiThread {
            if (controller.disposed || !controller.session.isCurrent(owner)) completed.file.delete() else controller.browserFeatures.saveFile(completed)
        }
    }

    @JavascriptInterface
    fun onError(token: String, message: String) {
        controller.onMain(token) { Log.e("P5JS", message); controller.append(ConsoleLevel.ERROR, message) }
    }

    @JavascriptInterface
    fun onRuntimeError(token: String, message: String, line: Int) {
        controller.onMain(token) {
            val location = previewSourceLocation(controller.session.sourceFiles, line)
            Log.e("P5JS", "$message ($line)")
            controller.append(ConsoleLevel.ERROR, message, location?.line, location?.file)
        }
    }

    @JavascriptInterface
    fun onRuntimeErrorFile(token: String, message: String, file: String, line: Int) {
        controller.onMain(token) {
            val location = previewProjectSourceLocation(controller.session.assets, file, line)
            val relativeFile = location?.file ?: file.takeIf {
                validProjectPath(it) && (it == "sketch.js" || it in controller.session.assets.virtualFiles)
            }
            controller.append(ConsoleLevel.ERROR, message, line.takeIf { relativeFile != null && it > 0 }, relativeFile)
        }
    }

    @JavascriptInterface
    fun onStatusChanged(token: String, status: String) {
        controller.onMain(token) {
            if (status == "実行中") controller.isPaused = false
            if (status == "一時停止中") controller.isPaused = true
        }
    }

    @JavascriptInterface fun onScreenshotReady(token: String, dataUrl: String) = screenshotReady(token, dataUrl, 0, 0)
    @JavascriptInterface
    fun onScreenshotExportReady(token: String, dataUrl: String, width: Int, height: Int) =
        screenshotReady(token, dataUrl, width, height)

    private fun currentScreenshot(owner: String, token: String) =
        !controller.disposed && controller.session.isCurrent(owner) && token.startsWith("$owner:png-")

    @JavascriptInterface
    fun beginScreenshotTransfer(owner: String, token: String): Boolean =
        currentScreenshot(owner, token) && controller.screenshotTransfer.begin(token)

    @JavascriptInterface
    fun appendScreenshotChunk(owner: String, token: String, encoded: String): Boolean =
        currentScreenshot(owner, token) && controller.screenshotTransfer.append(token, encoded)

    @JavascriptInterface
    fun abortScreenshotTransfer(owner: String, token: String) {
        if (currentScreenshot(owner, token)) controller.screenshotTransfer.abort(token)
    }

    @JavascriptInterface
    fun finishScreenshotTransfer(owner: String, token: String, width: Int, height: Int) {
        if (!currentScreenshot(owner, token)) return
        val file = controller.screenshotTransfer.finish(token)
        controller.activity.runOnUiThread {
            if (!currentScreenshot(owner, token)) file?.delete() else {
                controller.screenshotWatchdogJob?.cancel()
                val forCard = controller.captureForShareCard
                controller.captureForShareCard = false
                controller.screenshotBusy = false
                recording.saveScreenshotFile(file, forCard, width, height)
            }
        }
    }

    @JavascriptInterface
    fun onScreenshotError(token: String, message: String) {
        controller.onMain(token) {
            controller.screenshotWatchdogJob?.cancel()
            controller.screenshotBusy = false
            controller.captureForShareCard = false
            Toast.makeText(controller.activity, controller.text(message), Toast.LENGTH_LONG).show()
        }
    }

    private fun screenshotReady(token: String, dataUrl: String, width: Int, height: Int) {
        controller.onMain(token) {
            controller.screenshotWatchdogJob?.cancel()
            val forCard = controller.captureForShareCard
            controller.captureForShareCard = false
            controller.screenshotBusy = false
            recording.saveScreenshot(dataUrl, forCard, width, height)
        }
    }

    @JavascriptInterface
    fun onRecordingStatusChanged(token: String, value: Boolean) {
        controller.onMain(token) { recording.isPreviewRecording = value }
    }

    @JavascriptInterface
    fun beginRecordingTransfer(owner: String, token: String): Boolean =
        !controller.disposed && controller.session.isCurrent(owner) && controller.transfer.begin(token)

    @JavascriptInterface
    fun appendRecordingChunk(owner: String, token: String, encoded: String): Boolean =
        !controller.disposed && controller.session.isCurrent(owner) && controller.transfer.append(token, encoded)

    @JavascriptInterface
    fun abortRecordingTransfer(owner: String, token: String) {
        if (!controller.disposed && controller.session.isCurrent(owner)) controller.transfer.abort(token)
        controller.onMain(owner) { recording.abortTransfer() }
    }

    @JavascriptInterface
    fun onRecordingSaving(token: String) {
        controller.onMain(token) {
            if (!recording.isRecordingSaving) {
                recording.recordingElapsedMillis = (SystemClock.elapsedRealtime() - recording.recordingStartedAt)
                    .coerceIn(0L, recording.recordingLimitMillis)
            }
            recording.isRecordingSaving = true
        }
    }

    @JavascriptInterface
    fun finishRecordingTransfer(owner: String, token: String, mimeType: String) {
        if (controller.disposed || !controller.session.isCurrent(owner)) return
        val file = controller.transfer.finish(token)
        controller.activity.runOnUiThread {
            if (controller.disposed || !controller.session.isCurrent(owner)) file?.delete() else recording.saveTransferredRecording(file, mimeType)
        }
    }

    @JavascriptInterface
    fun onCaptureError(token: String, message: String) {
        controller.onMain(token) {
            Toast.makeText(controller.activity, controller.text(message), Toast.LENGTH_LONG).show()
        }
    }

    @JavascriptInterface
    fun onHudMetrics(token: String, json: String) {
        controller.onMain(token) {
            if (controller.showHud) {
                parsePreviewHudMetrics(json)?.let { controller.hudMetrics = it }
            }
        }
    }

    @JavascriptInterface
    fun onConsoleEvalResult(token: String, json: String) {
        controller.onMain(token) {
            runCatching {
                val obj = JSONObject(json)
                if (obj.optBoolean("ok", false)) {
                    controller.models.console.appendImmediate(ConsoleLevel.LOG, "← ${obj.optString("value", "undefined")}")
                } else {
                    controller.models.console.appendImmediate(ConsoleLevel.ERROR, "← ${obj.optString("error", "Error")}")
                }
            }
        }
    }
}
