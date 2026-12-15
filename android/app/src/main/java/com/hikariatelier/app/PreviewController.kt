package com.hikariatelier.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * PreviewController (v3.1 — Fixed for p5.js 2.x Global Mode & Loading State):
 * - Uses clean document navigation (`loadUrl`) backed by in-memory `AssetWebClient` byte caching
 *   so p5.js 2.x async `remove()` never deletes `window.createCanvas` and `runToken` is 100% consistent.
 * - Guarantees `isLoading = false` even on devices where `postVisualStateCallback` is dropped by WebView.
 * - Uses `WebMessagePort` for low-overhead 60fps sensor and live watch (`// ?`) streaming.
 */
internal class PreviewController(
    internal val activity: ComponentActivity,
    val assetStorage: AssetStorage,
    internal val models: EditorModels
) {
    val performance = PerformanceMonitor(activity.window)
    val images = PreviewImageRepository(activity.cacheDir, activity.assets, activity.lifecycleScope, performance.measurements)
    val session = PreviewSession()
    val watchValues = mutableStateMapOf<Int, String>()
    var runInput by mutableStateOf<PreviewRunInput?>(null)
        private set
    internal val transfer = RecordingTransfer(File(activity.cacheDir, "recording-transfer"))
    internal val screenshotTransfer = RecordingTransfer(File(activity.cacheDir, "screenshot-transfer"))
    internal val fileTransfer = RecordingTransfer(File(activity.cacheDir, "sketch-download-transfer"), allowEmpty = true)
    internal val fileTransferLock = Any()
    internal var fileTransferMetadata: SketchDownloadMetadata? = null
    var generation by mutableIntStateOf(0)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var loadingThumbnail by mutableStateOf<android.graphics.Bitmap?>(null)
        private set
    internal var runStartedAt = 0L
    private var prepared = false
    private var preparationJob: Job? = null
    internal var loadingFallbackJob: Job? = null
    private var passThroughThumbJob: Job? = null
    internal var screenshotWatchdogJob: Job? = null
    private var visualReadyToken: String? = null
    var webView: WebView? = null
        private set
    private var controlPort: WebMessagePort? = null
    private var portToken: String? = null
    var isError by mutableStateOf(false)
    var showHud by mutableStateOf(false)
        private set
    var hudMetrics by mutableStateOf<PreviewHudMetrics?>(null)
        internal set
    private var pausedState by mutableStateOf(false)
    private var activityActive = true
    var isPaused: Boolean
        get() = pausedState
        set(value) {
            pausedState = value
            updateSensorPlayback()
        }
    @Volatile internal var disposed = false
    @Volatile internal var captureForShareCard = false
    var screenshotBusy by mutableStateOf(false)
        internal set

    internal val sensors = PreviewSensors(activity) { alpha, beta, gamma, ax, ay, az, gx, gy, gz ->
        if (!disposed && !isPaused && session.isCurrent(session.assets.token)) {
            val port = controlPort
            if (port != null && portToken == session.assets.token) {
                runCatching { port.postMessage(WebMessage("S:$alpha,$beta,$gamma,$ax,$ay,$az,$gx,$gy,$gz")) }
            } else {
                val owner = JSONObject.quote(session.assets.token)
                val script = "if(window.__editRinRunToken === $owner) " +
                    "window.__editRinUpdateSensors?.($alpha,$beta,$gamma,$ax,$ay,$az,$gx,$gy,$gz)"
                evaluate(script)
            }
        }
    }
    private val downloads = ViewModelProvider(activity)[SketchDownloadsViewModel::class.java]
    val executionCoordinator = PreviewExecutionCoordinator()
    internal val browserFeatures = PreviewBrowserFeatures(
        activity,
        currentOwner = { session.assets.token.takeIf { !disposed && session.isCurrent(it) } },
        currentView = { webView },
        downloads = downloads,
        report = { message -> if (!disposed) Toast.makeText(activity, text(message), Toast.LENGTH_LONG).show() }
    )

    private var downloadToast: Toast? = null
    private val downloadResultsJob = activity.lifecycleScope.launch {
        downloads.results.collect { result ->
            if (!disposed) {
                val message = text(if (result.saved) "ファイルを保存しました" else "ファイルを保存できませんでした")
                if (result.saved) {
                    downloadToast?.cancel()
                    downloadToast = Toast.makeText(activity, "$message: ${result.metadata.name}", Toast.LENGTH_SHORT)
                        .also { it.show() }
                }
                if (session.isCurrent(result.metadata.owner)) {
                    evaluate("window.__editRinFileDownloadResult?.(${JSONObject.quote(result.metadata.id)},${result.saved},${JSONObject.quote(message)})")
                }
            }
        }
    }

    init {
        activity.lifecycleScope.launch(Dispatchers.IO) {
            transfer.cleanOrphanedFiles()
            screenshotTransfer.cleanOrphanedFiles()
            fileTransfer.cleanOrphanedFiles()
        }
    }

    internal fun text(source: String): String {
        val language = ConfigurationCompat.getLocales(activity.resources.configuration)[0]?.language ?: "en"
        return translateUi(source, resolveUiLanguage(models.settings.appLanguage, language))
    }

    internal fun onMain(action: () -> Unit) {
        activity.runOnUiThread { if (!disposed) action() }
    }

    internal fun onMain(token: String, action: () -> Unit) {
        onMain { if (session.isCurrent(token)) action() }
    }

    internal fun append(level: ConsoleLevel, message: String, line: Int? = null, file: String? = null) {
        models.console.append(level, message, line, file, session.workId)
        if (level == ConsoleLevel.ERROR) {
            loadingFallbackJob?.cancel()
            isLoading = false
            loadingThumbnail = null
            isError = true
            sensors.stop()
            models.console.showConsole = true
            executionCoordinator.notifyError(session.assets.token, message)
        }
    }

    private val pendingParameterUpdates = linkedMapOf<String, String>()
    private var parameterFlushScheduled = false
    private val parameterFrameCallback = Choreographer.FrameCallback {
        flushPendingParameters()
    }

    fun evaluate(script: String) {
        if (!disposed) webView?.evaluateJavascript(script, null)
    }

    fun setParameter(name: String, jsonValue: String) {
        if (disposed || webView == null) return
        pendingParameterUpdates[name] = jsonValue
        if (!parameterFlushScheduled) {
            parameterFlushScheduled = true
            val scheduled = runCatching {
                Choreographer.getInstance().postFrameCallback(parameterFrameCallback)
            }.isSuccess
            if (!scheduled) {
                flushPendingParameters()
            }
        }
    }

    private fun flushPendingParameters() {
        parameterFlushScheduled = false
        if (disposed || pendingParameterUpdates.isEmpty()) {
            pendingParameterUpdates.clear()
            return
        }
        val updates = pendingParameterUpdates.toMap()
        pendingParameterUpdates.clear()
        val token = session.assets.token
        val port = controlPort
        if (port != null && portToken == token && session.isCurrent(token)) {
            var allSent = true
            for ((paramName, jsonVal) in updates) {
                if (runCatching { port.postMessage(WebMessage("P:$paramName:$jsonVal")) }.isFailure) {
                    allSent = false
                    break
                }
            }
            if (allSent) return
        }
        if (!session.isCurrent(token)) return
        val quotedToken = JSONObject.quote(token)
        val script = buildString {
            append("if(window.__editRinRunToken === ")
            append(quotedToken)
            append("){")
            updates.forEach { (paramName, jsonVal) ->
                append("window.__editRinSetParameter?.(")
                append(JSONObject.quote(paramName))
                append(',')
                append(jsonVal)
                append(");")
            }
            append('}')
        }
        evaluate(script)
    }

    fun setHudEnabled(enabled: Boolean) {
        showHud = enabled
        if (!enabled) hudMetrics = null
        evaluate("window.__editRinSetHudEnabled?.($enabled)")
    }

    fun stepFrame() {
        if (disposed || webView == null || isError || isLoading) return
        isPaused = true
        evaluate("window.stepSketchFrame?.()")
    }

    fun evaluateConsoleExpression(expression: String) {
        val trimmed = expression.trim()
        if (trimmed.isEmpty()) return
        models.console.recordReplCommand(trimmed)
        models.console.appendImmediate(ConsoleLevel.LOG, "> $trimmed")
        if (disposed || webView == null) {
            models.console.appendImmediate(ConsoleLevel.ERROR, text("プレビューが実行されていません"))
            return
        }
        val token = session.assets.token
        evaluate("window.__editRinEvalConsole?.(${JSONObject.quote(token)},${JSONObject.quote(trimmed)})")
    }

    fun requestScreenshot(forShareCard: Boolean = false, scale: Int = 1) {
        if (disposed || webView == null || screenshotBusy || recording.screenshotSaving) return
        val token = session.assets.token
        if (!session.isCurrent(token)) {
            Toast.makeText(activity, text("プレビューの準備ができてから、もう一度お試しください"), Toast.LENGTH_LONG).show()
            return
        }
        if (scale !in listOf(1, 2, 4)) return
        if (scale > 1 && (recording.isPreviewRecording || recording.isRecordingSaving || recording.pendingRecordingFormat != null)) {
            Toast.makeText(activity, text("録画を停止してから書き出してください"), Toast.LENGTH_LONG).show()
            return
        }
        screenshotBusy = true
        captureForShareCard = forShareCard
        screenshotWatchdogJob?.cancel()
        screenshotWatchdogJob = activity.lifecycleScope.launch {
            delay(15_000L)
            if (!disposed && screenshotBusy && session.isCurrent(token)) {
                screenshotBusy = false
                captureForShareCard = false
                Toast.makeText(activity, text("プレビューの準備ができてから、もう一度お試しください"), Toast.LENGTH_LONG).show()
            }
        }
        val expected = JSONObject.quote(token)
        evaluate(
            "if (window.__editRinRunToken === $expected && typeof window.__editKiroCaptureScreenshot === 'function') { window.__editKiroCaptureScreenshot($scale); } " +
                "else { window.Android?.onScreenshotError?.($expected, 'プレビューの準備ができてから再度お試しください'); }"
        )
    }

    fun runSketch(
        source: String = models.session.editorValueState.value.text,
        supportingFiles: Map<String, String> = currentWork()?.files.orEmpty(),
        sourceAssets: Map<String, ProjectAsset> = currentWork()?.assets.orEmpty(),
        awaitTransition: (suspend () -> Unit)? = null
    ): PreviewExecutionResult {
        if (disposed) return PreviewExecutionResult.Rejected("Preview controller is disposed")
        val recording = models.recording
        if (recording.isPreviewRecording || recording.isRecordingSaving || recording.pendingRecordingFormat != null) {
            Toast.makeText(activity, text("録画を停止してから再実行してください"), Toast.LENGTH_SHORT).show()
            return PreviewExecutionResult.Rejected(text("録画を停止してから再実行してください"))
        }
        runCatching { webView?.evaluateJavascript("(window.__editRinDisposeInternal || window.rinDispose)?.()", null) }
        transfer.abort()
        screenshotTransfer.abort()
        abortFileTransfer()
        browserFeatures.invalidatePage()
        screenshotBusy = false
        captureForShareCard = false
        preparationJob?.cancel()
        loadingFallbackJob?.cancel()
        passThroughThumbJob?.cancel()
        runCatching { controlPort?.close() }
        controlPort = null
        portToken = null
        watchValues.clear()
        val work = currentWork()
        sensors.setEnabled(false)
        sensors.stop()
        val input = capturePreviewRun(
            work,
            source,
            supportingFiles,
            sourceAssets,
            models.session.fileDrafts.toMap(),
            work?.let { models.works.parameterValues(it) }.orEmpty()
        )
        session.request(input.token)
        executionCoordinator.registerRequest(input.token, input.workId)
        beginLoading(input.workId, input.token)
        isPaused = false
        isError = false
        models.console.clear()
        preparationJob = activity.lifecycleScope.launch {
            try {
                val (preparedRun, usesSensors) = performance.measurements.measure(PerformanceOperation.PREVIEW_PREPARE) {
                    withContext(Dispatchers.Default) {
                        preparePreviewRun(input) to (
                            SENSOR_KEYWORDS_REGEX.containsMatchIn(input.source) ||
                                input.files.values.any { SENSOR_KEYWORDS_REGEX.containsMatchIn(it) }
                            )
                    }
                }
                ensureActive()
                if (disposed || !session.publish(preparedRun)) return@launch
                runInput = input
                prepared = true
                awaitTransition?.invoke()
                ensureActive()
                if (disposed || !session.isRequested(input.token)) return@launch
                sensors.setEnabled(usesSensors)
                updateSensorPlayback()
                webView?.loadUrl(previewUrl(preparedRun.assets)) ?: run { generation++ }
            } catch (cancelled: CancellationException) {
                executionCoordinator.notifyCancelled(input.token)
                throw cancelled
            } catch (error: Exception) {
                if (!disposed && session.isRequested(input.token)) {
                    val msg = error.message ?: text("プレビューを準備できませんでした")
                    executionCoordinator.notifyError(input.token, msg, error)
                    append(ConsoleLevel.ERROR, msg)
                }
            }
        }
        return PreviewExecutionResult.Accepted(input.token, input.workId)
    }

    internal fun setupWebMessagePort(view: WebView, token: String) {
        runCatching {
            controlPort?.close()
            val channel = view.createWebMessageChannel()
            val nativePort = channel[0]
            val jsPort = channel[1]
            nativePort.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
                override fun onMessage(port: WebMessagePort?, message: WebMessage?) {
                    val data = message?.data ?: return
                    if (data.startsWith("WB:")) {
                        val colonIndex = data.indexOf(':', 3)
                        if (colonIndex > 3) {
                            val token = data.substring(3, colonIndex)
                            val json = data.substring(colonIndex + 1)
                            if (session.isCurrent(token)) {
                                applyWatchBatchJson(json, token)
                            }
                        }
                    } else if (data.startsWith("W:")) {
                        val parts = data.split(':', limit = 4)
                        if (parts.size == 4 && session.isCurrent(parts[1])) {
                            val token = parts[1]
                            val line = parts[2].toIntOrNull() ?: return
                            activity.runOnUiThread {
                                if (!disposed && session.isCurrent(token)) {
                                    watchValues[line] = parts[3]
                                }
                            }
                        }
                    }
                }
            })
            controlPort = nativePort
            portToken = token
            view.postWebMessage(WebMessage("INIT_PORT:$token", arrayOf(jsPort)), Uri.parse(PREVIEW_ORIGIN))
        }
    }

    internal fun applyWatchBatchJson(json: String, token: String? = null) {
        if (disposed) return
        runCatching {
            val obj = JSONObject(json)
            val batch = buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val line = key.toIntOrNull()
                    if (line != null && line > 0) {
                        put(line, obj.getString(key))
                    }
                }
            }
            if (batch.isNotEmpty()) {
                activity.runOnUiThread {
                    if (!disposed && (token == null || session.isCurrent(token))) {
                        watchValues.putAll(batch)
                    }
                }
            }
        }
    }

    fun hotSwapCode(code: String): Boolean {
        if (disposed) return false
        val token = runInput?.token ?: session.assets.token
        val port = controlPort ?: return false
        if (portToken != token || !session.isCurrent(token)) return false
        return try {
            val instrumented = instrumentInlineWatchComments(code)
            port.postMessage(WebMessage("H:$instrumented"))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hotSwapAsset(
        filename: String,
        asset: ProjectAsset? = null,
        mime: String = "",
        dataOrUrl: String = ""
    ): Boolean {
        if (disposed) return false
        val token = runInput?.token ?: session.assets.token
        if (!session.isCurrent(token)) return false
        val normalized = filename.removePrefix("assets/")

        val resolvedAsset = asset ?: currentWork()?.assets?.get(normalized) ?: currentWork()?.assets?.get("assets/$normalized")
        if (resolvedAsset != null) {
            session.updateAsset(normalized, resolvedAsset)
        }
        val virtualContent = currentWork()?.files?.get(normalized) ?: currentWork()?.files?.get("assets/$normalized")
        if (virtualContent != null) {
            session.updateVirtualFile(normalized, virtualContent)
        }

        val isUrl = dataOrUrl.startsWith("http://") || dataOrUrl.startsWith("https://") ||
            dataOrUrl.startsWith("blob:") || mime == "url"

        val port = controlPort
        if (port == null || portToken != token) {
            val evalPayload = when {
                isUrl -> dataOrUrl
                dataOrUrl.isBlank() -> "${projectFileUrl(token, normalized)}?_rin_t=${SystemClock.elapsedRealtime()}"
                else -> dataOrUrl
            }
            val evalMime = if (isUrl || dataOrUrl.isBlank()) "url" else mime
            val expected = JSONObject.quote(token)
            val script = "if(window.__editRinRunToken===$expected)" +
                "window.__editRinHotSwapAsset?.(${JSONObject.quote(normalized)},${JSONObject.quote(evalMime)},${JSONObject.quote(evalPayload)})"
            return try {
                webView?.evaluateJavascript(script, null)
                true
            } catch (_: Exception) {
                false
            }
        }

        val payload = if (isUrl) {
            "A:$normalized:url:$dataOrUrl"
        } else if (dataOrUrl.isBlank()) {
            val url = "${projectFileUrl(token, normalized)}?_rin_t=${SystemClock.elapsedRealtime()}"
            "A:$normalized:url:$url"
        } else {
            "A:$normalized:$mime:$dataOrUrl"
        }
        return try {
            port.postMessage(WebMessage(payload))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hotSwapAssetStream(filename: String, asset: ProjectAsset? = null): Boolean =
        hotSwapAsset(filename, asset, "url", "")

    fun hotSwapAssetUrl(filename: String, url: String, asset: ProjectAsset? = null): Boolean =
        hotSwapAsset(filename, asset, "url", url)

    internal fun updateRunSourceSilently(newSource: String, newFiles: Map<String, String>? = null) {
        val current = runInput ?: return
        runInput = current.copy(
            source = newSource,
            files = newFiles ?: current.files
        )
    }

    internal fun markVisualReadyAndClearLoading(token: String) {
        if (disposed || !session.isCurrent(token) || isError || visualReadyToken == token) return
        visualReadyToken = token
        loadingFallbackJob?.cancel()
        isLoading = false
        executionCoordinator.notifyVisualReady(token)
        if (showHud) evaluate("window.__editRinSetHudEnabled?.(true)")
        schedulePassThroughThumbnailCapture(token)
    }

    fun captureCurrentFrameAsThumbnail(onResult: (Boolean) -> Unit) {
        val view = webView
        val owner = session.workId
        val work = currentWork()
        if (disposed || isError || view == null || owner == null || work == null || work.isSample) {
            onResult(false)
            return
        }
        val token = session.assets.token
        captureWorkPreview(
            view = view,
            onFailure = { onResult(false) }
        ) { encoded ->
            activity.lifecycleScope.launch {
                if (disposed || session.workId != owner || session.assets.token != token) {
                    onResult(false)
                    return@launch
                }
                val bitmap = images.storeManualEncoded(owner, encoded)
                if (bitmap != null) {
                    models.works.notifyPreviewUpdated(owner)
                    onResult(true)
                } else {
                    onResult(false)
                }
            }
        }
    }

    fun resetManualThumbnail(workId: String, onResult: (Boolean) -> Unit = {}) {
        activity.lifecycleScope.launch {
            val cleared = images.clearManualThumbnail(workId)
            models.works.notifyPreviewUpdated(workId)
            if (!disposed && !isError && session.workId == workId) {
                val token = session.assets.token
                if (runInput?.token == token) schedulePassThroughThumbnailCapture(token)
            }
            onResult(cleared)
        }
    }

    private fun schedulePassThroughThumbnailCapture(token: String) {
        if (session.workId == null || runInput?.token != token) return
        passThroughThumbJob?.cancel()
        passThroughThumbJob = activity.lifecycleScope.launch {
            delay(280L)
            if (disposed || isError || !session.isCurrent(token)) return@launch
            evaluate("window.__editRinCapturePassThroughThumbnail?.(${JSONObject.quote(token)})")
        }
    }

    private fun beginLoading(workId: String?, token: String) {
        isLoading = true
        visualReadyToken = null
        screenshotWatchdogJob?.cancel()
        hudMetrics = null
        parameterFlushScheduled = false
        pendingParameterUpdates.clear()
        runCatching { Choreographer.getInstance().removeFrameCallback(parameterFrameCallback) }
        loadingThumbnail = workId?.let(images::peek)
        runStartedAt = SystemClock.elapsedRealtime()
        if (workId != null) activity.lifecycleScope.launch {
            val thumbnail = images.load(workId)
            if (!disposed && isLoading && session.isRequested(token)) loadingThumbnail = thumbnail
        }
    }

    private fun currentWork() = models.session.worksState.value.find {
        it.id == models.session.activeWorkIdState.value
    }

    private val recording get() = models.recording

    @SuppressLint("ClickableViewAccessibility")
    private val bridge = PreviewJsBridge(this)

    fun bindTouchBehavior(view: WebView, clearEditorFocus: () -> Unit, clearFocusOnTouch: Boolean) {
        view.setOnTouchListener { v, event ->
            if (clearFocusOnTouch && event.actionMasked == MotionEvent.ACTION_DOWN) {
                clearEditorFocus()
                v.requestFocus()
            }
            false
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun createHost(
        context: Context,
        clearEditorFocus: () -> Unit,
        clearFocusOnTouch: Boolean = true
    ): PreviewWebViewHost {
        check(!disposed) { "Preview has been disposed" }
        val preview = webView?.also {
            (it.parent as? ViewGroup)?.removeView(it)
            it.scaleX = 1f
            it.scaleY = 1f
            it.translationX = 0f
            it.translationY = 0f
            it.onResume()
            it.post { if (!disposed) it.onResume() }
        } ?: WebView(context).also { view ->
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.allowFileAccess = false
            view.settings.allowContentAccess = false
            view.settings.mediaPlaybackRequiresUserGesture = false
            view.setBackgroundColor(android.graphics.Color.BLACK)
            view.addJavascriptInterface(bridge, "Android")
            view.webChromeClient = object : WebChromeClient() {
                override fun getDefaultVideoPoster(): android.graphics.Bitmap? =
                    android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                override fun onPermissionRequest(request: PermissionRequest) = browserFeatures.requestMedia(request)
                override fun onPermissionRequestCanceled(request: PermissionRequest) = browserFeatures.cancelMedia(request)
                override fun onShowFileChooser(
                    webView: WebView?,
                    callback: ValueCallback<Array<android.net.Uri>>,
                    params: FileChooserParams?
                ): Boolean = browserFeatures.chooseFiles(webView, callback, params)
                override fun onShowCustomView(view: android.view.View, callback: CustomViewCallback) =
                    browserFeatures.showFullscreen(view, callback)
                override fun onHideCustomView() = browserFeatures.hideFullscreen()
                override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
                    message?.let {
                        val content = it.message().orEmpty()
                        if (!content.contains("Ignored attempt to cancel a touchmove event", ignoreCase = true) &&
                            !content.contains("android-webview-video-poster", ignoreCase = true) &&
                            !content.contains("willReadFrequently", ignoreCase = true)
                        ) {
                            val level = when (it.messageLevel()) {
                                ConsoleMessage.MessageLevel.ERROR -> ConsoleLevel.ERROR
                                ConsoleMessage.MessageLevel.WARNING -> ConsoleLevel.WARNING
                                else -> ConsoleLevel.LOG
                            }
                            val sourceId = it.sourceId().orEmpty()
                            val token = previewTokenFromSource(sourceId) ?: return@let
                            val location = if (sourceId.contains("sketch.js?run=") && session.sourceFiles.isNotEmpty()) {
                                previewSourceLocation(session.sourceFiles, it.lineNumber())
                            } else previewProjectSourceLocation(session.assets, sourceId, it.lineNumber())
                            onMain(token) { append(level, content, location?.line, location?.file) }
                        }
                    }
                    return true
                }
            }
            view.webViewClient = AssetWebClient(
                activity.assets,
                assetStorage,
                onRendererCrash = { crashed ->
                    onMain {
                        if (webView !== view) return@onMain
                        webView = null
                        runCatching { controlPort?.close() }
                        controlPort = null
                        portToken = null
                        passThroughThumbJob?.cancel()
                        screenshotWatchdogJob?.cancel()
                        visualReadyToken = null
                        transfer.abort()
                        screenshotTransfer.abort()
                        abortFileTransfer()
                        browserFeatures.invalidatePage()
                        recording.onPreviewDestroyed()
                        screenshotBusy = false
                        captureForShareCard = false
                        val message = if (crashed) {
                            text("描画プロセスが異常終了しました（メモリまたはGPU負荷が高すぎる可能性があります）")
                        } else text("描画プロセスがメモリ不足等により終了されました")
                        append(ConsoleLevel.ERROR, message)
                    }
                },
                onExternalNavigation = browserFeatures::openExternal
            ) { session.assets }
            webView = view
            if (prepared && session.isCurrent(session.assets.token)) {
                view.loadUrl(previewUrl(session.assets))
            } else if (preparationJob?.isActive != true) runSketch()
        }
        bindTouchBehavior(preview, clearEditorFocus, clearFocusOnTouch)
        return PreviewWebViewHost(context, preview)
    }

    internal fun updateSensorPlayback() {
        if (!disposed && activityActive && !isPaused && !isError) sensors.start() else sensors.stop()
    }

    fun pause() {
        activityActive = false
        performance.pause()
        sensors.stop()
        evaluate("window.__editRinSuspendBackgroundAudio?.()")
        webView?.onPause()
    }

    fun resume() {
        if (!disposed) {
            activityActive = true
            performance.resume()
            updateSensorPlayback()
            webView?.onResume()
            if (!isPaused) evaluate("window.__editRinResumeBackgroundAudio?.()")
        }
    }

    fun stopSketch() {
        runCatching { webView?.evaluateJavascript("(window.__editRinDisposeInternal || window.rinDispose)?.()", null) }
        sensors.stop()
        isPaused = true
    }

    fun close() {
        if (disposed) return
        disposed = true
        parameterFlushScheduled = false
        pendingParameterUpdates.clear()
        runCatching { Choreographer.getInstance().removeFrameCallback(parameterFrameCallback) }
        executionCoordinator.notifyDisposed()
        performance.close()
        images.close()
        sensors.destroy()
        preparationJob?.cancel()
        loadingFallbackJob?.cancel()
        passThroughThumbJob?.cancel()
        runCatching { controlPort?.close() }
        controlPort = null
        portToken = null
        session.invalidate()
        captureForShareCard = false
        transfer.abort()
        screenshotTransfer.abort()
        abortFileTransfer()
        browserFeatures.close()
        downloadResultsJob.cancel()
        downloadToast?.cancel()
        recording.onPreviewDestroyed()
        webView?.let {
            runCatching { it.evaluateJavascript("(window.__editRinDisposeInternal || window.rinDispose)?.()", null) }
            it.stopLoading()
            it.removeJavascriptInterface("Android")
            it.loadUrl("about:blank")
            it.clearHistory()
            it.removeAllViews()
            it.destroy()
        }
        webView = null
    }

    internal fun abortFileTransfer() = synchronized(fileTransferLock) {
        fileTransfer.abort()
        fileTransferMetadata = null
    }
}
