package com.hikariatelier.app

import org.json.JSONObject
import java.util.UUID

/** The block parser and runtime must resolve exactly the same saved-plus-draft project files. */
internal fun effectiveProjectFiles(workId: String?, files: Map<String, String>, drafts: Map<String, String>): Map<String, String> =
    files.mapValues { (name, saved) -> drafts["$workId/$name"] ?: saved }

internal fun blockEditorSourceType(workId: String, source: String, files: Map<String, String>, drafts: Map<String, String>): String =
    runCatching {
        val effective = effectiveProjectFiles(workId, files, drafts)
        val run = resolveProjectRun(effective, readProjectDocumentConfig(effective), source)
        if (run.moduleMode && run.modulePath == "sketch.js") "module" else "script"
    }.getOrDefault("script")

/** Capture Compose-owned values before background parsing; never retain a mutable Work. */
internal data class PreviewRunInput(
    val token: String, val workId: String?, val source: String,
    val files: Map<String, String>, val assets: Map<String, ProjectAsset>,
    val p5Version: String, val soundEnabled: Boolean,
    val libraries: Map<String, String>, val parameterValues: Map<String, String>
)

internal data class PreparedPreviewRun(
    val assets: PreviewAssets, val workId: String?, val sketchCode: String,
    val p5Version: String, val soundEnabled: Boolean, val libraries: String,
    val parameters: String, val shaders: String, val sourceFiles: List<PreviewSourceFile>,
    val projectConfig: String = "{}"
)

internal fun capturePreviewRun(
    work: Work?, source: String, files: Map<String, String>, assets: Map<String, ProjectAsset>,
    drafts: Map<String, String> = emptyMap(), parameterValues: Map<String, String> = work?.parameterValues.orEmpty(),
    token: String = UUID.randomUUID().toString()
): PreviewRunInput = PreviewRunInput(
    token, work?.id, source,
    effectiveProjectFiles(work?.id, files, drafts), assets.toMap(),
    normalizedP5Version(work?.p5Version), work?.p5SoundEnabled == true,
    work?.libraries.orEmpty().toMap(), parameterValues.toMap()
)

/** Live parameters are applied independently; compare the authored source and runtime. */
internal fun previewRunMatches(input: PreviewRunInput?, work: Work?, source: String,
                              drafts: Map<String, String>): Boolean {
    if (input == null || work == null || input.workId != work.id || input.source != source) return false
    return input.files.size == work.files.size && work.files.all { (name, saved) ->
        input.files[name] == (drafts["${work.id}/$name"] ?: saved)
    } && input.assets == work.assets.toMap() && input.p5Version == normalizedP5Version(work.p5Version) &&
        input.soundEnabled == work.p5SoundEnabled && input.libraries == work.libraries
}

/** CPU-only work. Publication is separate so an obsolete background result cannot win. */
internal fun preparePreviewRun(input: PreviewRunInput): PreparedPreviewRun {
    validateProjectTextFiles(input.files, input.source)
    val config = readProjectDocumentConfig(input.files)
    val run = resolveProjectRun(input.files, config, input.source)
    val virtualFiles = (input.files + ("sketch.js" to input.source)).mapValues { (name, code) ->
        when { isHtmlProjectFile(name) -> prepareProjectHtml(code, input.token)
            name == run.modulePath -> prepareLiveParameterSource(code) + moduleCallbackRegistrationTail()
            isJavaScriptProjectFile(name) -> prepareLiveParameterSource(code)
            else -> code }
    }
    val declarations = workParameters(input.files.toSortedMap() + ("sketch.js" to input.source))
    return PreparedPreviewRun(
        PreviewAssets(input.token, input.assets, virtualFiles, run.documentPath), input.workId,
        prepareLiveParameterSource(composeProjectSource(input.source, input.files)), input.p5Version, input.soundEnabled,
        JSONObject(input.libraries).toString(), parameterValuesJson(declarations, input.parameterValues),
        JSONObject(input.files.filter { it.key.substringAfterLast('.', "").lowercase() in setOf("frag", "vert", "glsl", "wgsl") } as Map<*, *>).toString(),
        if (run.usesSeparateFiles) emptyList() else previewSourceFiles(input.source, input.files), run.runtimeConfig(input.token)
    )
}

/** Atomically exposes a complete run to the WebView bridge and asset-request thread. */
internal class PreviewSession {
    @Volatile private var requestedToken = "initial"
    @Volatile private var current = PreparedPreviewRun(PreviewAssets("initial", emptyMap()), null, "",
        P5_VERSION_CURRENT, false, "{}", "{}", "{}", emptyList())

    private val lock = Any()
    val assets get() = current.assets
    val workId get() = current.workId
    val sketchCode get() = current.sketchCode
    val p5Version get() = current.p5Version
    val soundEnabled get() = current.soundEnabled
    val libraries get() = current.libraries
    val parameters get() = current.parameters
    val shaders get() = current.shaders
    val sourceFiles get() = current.sourceFiles
    val projectConfig get() = current.projectConfig

    fun request(token: String) { requestedToken = token }
    fun isRequested(token: String) = requestedToken == token
    fun publish(run: PreparedPreviewRun): Boolean = synchronized(lock) {
        if (run.assets.token != requestedToken) return false
        current = run
        true
    }
    fun snapshotFor(token: String): PreparedPreviewRun? = current.takeIf {
        token != "initial" && token == requestedToken && token == it.assets.token
    }
    fun isCurrent(token: String) = snapshotFor(token) != null
    fun invalidate() { requestedToken = "" }

    fun updateAsset(name: String, asset: ProjectAsset) = synchronized(lock) {
        val currentAssets = current.assets
        val updatedMap = currentAssets.assets.toMutableMap()
        val cleanName = name.removePrefix("assets/")
        updatedMap[cleanName] = asset
        updatedMap["assets/$cleanName"] = asset
        current = current.copy(assets = currentAssets.copy(assets = updatedMap))
    }

    fun updateVirtualFile(path: String, content: String) = synchronized(lock) {
        val currentAssets = current.assets
        val updatedMap = currentAssets.virtualFiles.toMutableMap()
        val cleanPath = path.removePrefix("assets/")
        updatedMap[cleanPath] = content
        updatedMap["assets/$cleanPath"] = content
        current = current.copy(assets = currentAssets.copy(virtualFiles = updatedMap))
    }

    /** Synchronous compatibility for small pure callers and unit tests. */
    fun prepare(work: Work?, source: String, supportingFiles: Map<String, String>,
                sourceAssets: Map<String, ProjectAsset>, drafts: Map<String, String> = emptyMap()): String {
        val input = capturePreviewRun(work, source, supportingFiles, sourceAssets, drafts)
        request(input.token)
        publish(preparePreviewRun(input))
        return input.token
    }
}

// A newline ends line comments; a semicolon prevents ASI from joining independent files.
internal const val PREVIEW_FILE_SEPARATOR = "\n;\n"
internal fun composeProjectSource(mainCode: String, files: Map<String, String>): String = buildString {
    files.filter { isClassicJavaScriptProjectFile(it.key) }.toSortedMap().forEach { (_, code) ->
        append(code)
        append(PREVIEW_FILE_SEPARATOR)
    }
    append(mainCode)
    append("\n//# sourceURL=sketch.js")
}
