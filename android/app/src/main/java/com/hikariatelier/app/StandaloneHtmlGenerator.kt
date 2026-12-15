package com.hikariatelier.app

/**
 * Generates a completely standalone single .html file that runs the sketch
 * in any standard web browser without needing Edit:RiN or local server.
 */
internal object StandaloneHtmlGenerator {

    private const val P5_V2_CDN = "https://cdn.jsdelivr.net/npm/p5@2.3.4/lib/p5.min.js"
    private const val P5_V1_CDN = "https://cdn.jsdelivr.net/npm/p5@1.11.5/lib/p5.min.js"
    private const val P5_SOUND_V2_CDN = "https://cdn.jsdelivr.net/npm/p5.sound@0.4.1/dist/p5.sound.min.js"
    private const val P5_SOUND_V1_CDN = "https://cdn.jsdelivr.net/npm/p5@1.11.5/lib/addons/p5.sound.min.js"
    private const val MATTER_CDN = "https://cdnjs.cloudflare.com/ajax/libs/matter-js/0.20.0/matter.min.js"
    private const val BRUSH_CDN = "https://cdn.jsdelivr.net/npm/p5.brush@2.2.1/dist/p5.brush.js"
    private const val P5_WEBGPU_CDN = "https://cdn.jsdelivr.net/npm/p5@2.3.4/lib/p5.webgpu.js"

    fun generate(work: Work, currentCode: String = work.code): String {
        val config = runCatching { readProjectDocumentConfig(work.files) }.getOrDefault(ProjectDocumentConfig())
        val resolvedRun = runCatching { resolveProjectRun(work.files, config, currentCode) }.getOrNull()

        val entryHtml = resolvedRun?.documentPath?.let { work.files[it] }

        return if (entryHtml != null) {
            bundleExistingHtml(entryHtml, work.files, currentCode, resolvedRun.documentPath).let { html ->
                val init = parameterInitialization(work, currentCode)
                val tags = projectHtmlTags(html)
                val head = tags.firstOrNull { it.name == "head" && !it.closing }
                if (head != null) {
                    html.replaceRange(head.end, head.end, init)
                } else {
                    val insertion = tags.firstOrNull { it.name == "html" && !it.closing }?.end
                        ?: Regex("<!doctype[^>]*>", RegexOption.IGNORE_CASE).find(html)?.range?.last?.plus(1) ?: 0
                    html.replaceRange(insertion, insertion, "<head>$init</head>")
                }
            }
        } else {
            generateNewStandaloneHtml(work, currentCode, config, resolvedRun)
        }
    }

    private fun generateNewStandaloneHtml(
        work: Work,
        currentCode: String,
        config: ProjectDocumentConfig,
        resolvedRun: ResolvedProjectRun?
    ): String {
        val title = escapeHtml(work.title.ifBlank { "Edit:RiN Sketch" })
        val isV2 = normalizedP5Version(work.p5Version) == P5_VERSION_CURRENT
        val normalizedLibraries = normalizedWorkLibraries(work.libraries)

        val p5CoreUrl = config.p5Url ?: if (isV2) P5_V2_CDN else P5_V1_CDN
        val p5SoundUrl = if (work.p5SoundEnabled) {
            if (isV2) P5_SOUND_V2_CDN else P5_SOUND_V1_CDN
        } else null

        val scripts = buildList {
            add("<script src=\"${escapeHtml(p5CoreUrl)}\"></script>")
            if (isV2 && config.p5Url == null) {
                add("<script src=\"$P5_WEBGPU_CDN\"></script>")
            }
            if (p5SoundUrl != null) {
                add("<script src=\"$p5SoundUrl\"></script>")
            }
            if (normalizedLibraries.containsKey("matter-js")) {
                add("<script src=\"$MATTER_CDN\"></script>")
            }
            if (normalizedLibraries.containsKey("p5.brush") && isV2) {
                add("<script src=\"$BRUSH_CDN\"></script>")
            }
            for (lib in config.libraries) {
                val modAttr = if (lib.type == "module") " type=\"module\"" else ""
                add("<script$modAttr src=\"${escapeHtml(lib.url)}\"></script>")
            }
        }

        val isModule = resolvedRun?.moduleMode == true
        val orderedClassic = if (isModule) emptyList() else if (resolvedRun?.classicScripts?.isNotEmpty() == true) {
            resolvedRun.classicScripts
        } else {
            orderedClassicScriptFiles(work.files, config)
        }
        val sketchIndex = orderedClassic.indexOf("sketch.js")
        val scriptsBeforeSketch = if (sketchIndex >= 0) orderedClassic.subList(0, sketchIndex) else orderedClassic
        val scriptsAfterSketch = if (sketchIndex >= 0 && sketchIndex + 1 < orderedClassic.size) {
            orderedClassic.subList(sketchIndex + 1, orderedClassic.size)
        } else emptyList()

        fun inlineClassicScripts(paths: List<String>): String = paths
            .filter { it != "sketch.js" && it in work.files }
            .joinToString("\n") { path ->
                val code = work.files[path].orEmpty()
                val safeCommentPath = escapeHtml(path).replace("-->", "-- >")
                "<!-- Project file: $safeCommentPath -->\n<script>\n${escapeScriptContent(code)}\n</script>"
            }

        val auxiliaryBefore = inlineClassicScripts(scriptsBeforeSketch)
        val auxiliaryAfter = inlineClassicScripts(scriptsAfterSketch)

        val moduleFiles = work.files + ("sketch.js" to currentCode)
        val mainScript = if (isModule) {
            val entry = requireNotNull(resolvedRun.modulePath)
            "<script>window.__editRinRegisterModuleCallbacks=c=>{" +
                "for(const k in c)if(typeof c[k]==='function')window[k]=c[k];" +
                "if((c.setup||c.draw)&&window.p5&&!window.p5.instance)new window.p5()};</script>\n" +
                "<script type=\"importmap\">" + escapeJsonForScript(standaloneModuleMap(moduleFiles, entry)) +
                "</script>\n<script type=\"module\">import " + escapeJsonForScript(org.json.JSONObject.quote("rin-project/$entry")) + ";</script>"
        } else "<script>\n${escapeScriptContent(currentCode)}\n</script>"

        return buildString {
            appendLine("<!doctype html>")
            appendLine("<html lang=\"ja\">")
            appendLine("<head>")
            appendLine("  <meta charset=\"utf-8\">")
            appendLine("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no\">")
            appendLine("  <title>$title</title>")
            appendLine("  <style>")
            appendLine("    html, body {")
            appendLine("      margin: 0;")
            appendLine("      padding: 0;")
            appendLine("      width: 100%;")
            appendLine("      height: 100%;")
            appendLine("      overflow: hidden;")
            appendLine("      background-color: #000000;")
            appendLine("      display: flex;")
            appendLine("      justify-content: center;")
            appendLine("      align-items: center;")
            appendLine("    }")
            appendLine("    canvas {")
            appendLine("      display: block;")
            appendLine("      touch-action: none;")
            appendLine("    }")
            appendLine("  </style>")
            appendLine(parameterInitialization(work, currentCode))
            scripts.forEach { appendLine("  $it") }
            if (auxiliaryBefore.isNotBlank()) {
                appendLine(auxiliaryBefore)
            }
            appendLine("</head>")
            appendLine("<body>")
            appendLine(mainScript)
            if (auxiliaryAfter.isNotBlank()) {
                appendLine(auxiliaryAfter)
            }
            appendLine("</body>")
            append("</html>")
        }
    }

    private fun parameterInitialization(work: Work, currentCode: String): String {
        val declarations = workParameters(work.files + ("sketch.js" to currentCode))
        val json = parameterValuesJson(declarations, work.parameterValues)
        return "<script>window.rinParams=" + escapeJsonForScript(json) + ";</script>"
    }

    private fun resolveProjectRelativePath(documentPath: String?, uri: java.net.URI): String {
        val base = documentPath?.trim()?.removePrefix("/")?.let { "/$it" } ?: "/"
        val resolved = runCatching { java.net.URI(base).resolve(uri).path }.getOrNull() ?: uri.path.orEmpty()
        return resolved.removePrefix("./").removePrefix("/")
    }

    private fun bundleExistingHtml(
        html: String,
        files: Map<String, String>,
        mainSource: String,
        documentPath: String? = null
    ): String {
        val bundledLibraries = mapOf(
            "p5.min.js" to P5_V1_CDN,
            "p5-v2.min.js" to P5_V2_CDN, "p5-v1.min.js" to P5_V1_CDN,
            "p5.sound.min.js" to P5_SOUND_V2_CDN, "p5.sound-v1.min.js" to P5_SOUND_V1_CDN,
            "matter-0.20.0.min.js" to MATTER_CDN, "p5.brush-2.2.1.js" to BRUSH_CDN,
            "p5.webgpu.js" to P5_WEBGPU_CDN
        )
        val tags = projectHtmlTags(html)
        val edits = mutableListOf<Triple<Int, Int, String>>()
        tags.forEachIndexed { index, tag ->
            if (tag.closing || tag.name != "script") return@forEachIndexed
            val attribute = projectHtmlAttributes(tag.text).firstOrNull { it.name == "src" }
                ?: return@forEachIndexed
            val rawSrc = tag.text.substring(attribute.valueStart, attribute.valueEnd)
            val uri = runCatching { java.net.URI(rawSrc.replace("&amp;", "&")) }.getOrNull()
                ?: return@forEachIndexed
            // External URLs, comments and inline source must survive export verbatim.
            if (uri.isAbsolute || uri.rawAuthority != null) return@forEachIndexed
            val src = resolveProjectRelativePath(documentPath, uri)
            val alias = uri.path.orEmpty().removePrefix("./").removePrefix("/").removePrefix("$PROJECT_RUNTIME_DIRECTORY/")
            val closing = tags.getOrNull(index + 1)?.takeIf { it.closing && it.name == "script" }
                ?: return@forEachIndexed
            if (html.substring(tag.end, closing.start).isNotBlank()) return@forEachIndexed
            val cdn = bundledLibraries[alias]
            when {
                alias in setOf("p5_host.js", "p5_bootstrap.js", "p5_sketch.js") ->
                    edits += Triple(tag.start, closing.end, "")
                cdn != null -> {
                    val suffix = rawSrc.indexOfFirst { it == '?' || it == '#' }.takeIf { it >= 0 }
                        ?.let(rawSrc::substring).orEmpty()
                    edits += Triple(tag.start + attribute.valueStart, tag.start + attribute.valueEnd, cdn + suffix)
                }
                else -> {
                    val code = if (src == "sketch.js") mainSource else files[src]
                    if (code != null) {
                        val opening = tag.text.removeRange(attribute.start, attribute.end)
                        edits += Triple(tag.start, closing.end, "$opening\n${escapeScriptContent(code)}\n${closing.text}")
                    }
                }
            }
        }
        // Use the same scanner for stylesheets, so links inside code/comments stay text.
        tags.filter { it.name == "link" && !it.closing }.forEach { tag ->
            val attributes = projectHtmlAttributes(tag.text)
            val rel = attributes.firstOrNull { it.name == "rel" } ?: return@forEach
            if (!tag.text.substring(rel.valueStart, rel.valueEnd).equals("stylesheet", true)) return@forEach
            val href = attributes.firstOrNull { it.name == "href" } ?: return@forEach
            val rawHref = tag.text.substring(href.valueStart, href.valueEnd)
            val uri = runCatching { java.net.URI(rawHref.replace("&amp;", "&")) }.getOrNull() ?: return@forEach
            if (uri.isAbsolute || uri.rawAuthority != null) return@forEach
            val path = resolveProjectRelativePath(documentPath, uri)
            val css = files[path] ?: return@forEach
            val safeCss = css.replace(Regex("</style", RegexOption.IGNORE_CASE)) { "<\\/style" }
            edits += Triple(tag.start, tag.end, "<style>\n$safeCss\n</style>")
        }
        return buildString {
            var position = 0
            edits.sortedBy { it.first }.forEach { (start, end, replacement) ->
                append(html, position, start); append(replacement); position = end
            }
            append(html, position, html.length)
        }
    }

    private fun escapeScriptContent(content: String): String {
        return content.replace(Regex("</script", RegexOption.IGNORE_CASE)) { "<\\/script" }
    }

    private fun escapeJsonForScript(json: String): String {
        return json.replace("<", "\\u003c")
    }

    private fun escapeHtml(text: String): String {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }
}
