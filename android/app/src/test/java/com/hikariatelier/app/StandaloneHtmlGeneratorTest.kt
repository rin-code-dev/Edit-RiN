package com.hikariatelier.app

import org.junit.Assert.*
import org.junit.Test

class StandaloneHtmlGeneratorTest {

    @Test fun htmlExportPreservesExternalUrlsCommentsAndInlineSource() {
        val external = "<script defer src=\"https://cdn.jsdelivr.net/npm/p5@1.11.5/lib/addons/p5.sound.min.js?v=1\"></script>"
        val protocolRelative = "<script src='//example.org/p5-v2.min.js'></script>"
        val comment = "<!-- <script src='p5-v2.min.js'></script> -->"
        val inline = "<script>const file = 'p5.sound.min.js'; const tag = '<script src=\"p5-v2.min.js\">';</script>"
        val externalHost = "<script src='https://example.org/p5_host.js'></script>"
        val input = "<html><head>$external$protocolRelative$comment$inline$externalHost</head></html>"
        val work = Work("html-urls", "HTML", "", files = mutableMapOf("index.html" to input))
        val html = StandaloneHtmlGenerator.generate(work)
        listOf(external, protocolRelative, comment, inline, externalHost).forEach {
            assertTrue("Export changed $it", html.contains(it))
        }
    }

    @Test fun localLibraryConversionAndScriptInliningKeepOtherAttributes() {
        val input = """
            <html><head>
            <SCRIPT defer SRC = './p5-v2.min.js?v=1&amp;x=2#demo' data-label="p5-v1.min.js"></SCRIPT>
            <script async src=/__edit-rin__/p5.sound-v1.min.js></script>
            <script type='text/javascript' src = './helper.js?v=2' nonce='test'></script>
            <script data-src='p5-v1.min.js'>const name = 'p5-v1.min.js';</script>
            <script src='/__edit-rin__/p5_host.js'></script>
            </head></html>
        """.trimIndent()
        val work = Work("html-local", "HTML", "", files = mutableMapOf(
            "index.html" to input, "helper.js" to "const soundFile = 'p5.sound.min.js';"
        ))
        val html = StandaloneHtmlGenerator.generate(work)
        assertTrue(html.contains("<SCRIPT defer SRC = 'https://cdn.jsdelivr.net/npm/p5@2.3.4/lib/p5.min.js?v=1&amp;x=2#demo' data-label=\"p5-v1.min.js\"></SCRIPT>"))
        assertTrue(html.contains("<script async src=https://cdn.jsdelivr.net/npm/p5@1.11.5/lib/addons/p5.sound.min.js></script>"))
        assertTrue(html.contains("<script type='text/javascript' nonce='test'>\nconst soundFile = 'p5.sound.min.js';\n</script>"))
        assertTrue(html.contains("<script data-src='p5-v1.min.js'>const name = 'p5-v1.min.js';</script>"))
        assertFalse(html.contains("/__edit-rin__/p5_host.js"))
    }

    @Test fun stylesheetInliningDoesNotRewriteLinksInsideCommentsOrScripts() {
        val comment = "<!-- <link rel='stylesheet' href='style.css'> -->"
        val inline = "<script>const tag = \"<link rel='stylesheet' href='style.css'>\";</script>"
        val external = "<link rel='stylesheet' href='https://example.org/style.css'>"
        val input = "<html><head>$comment$inline$external<link rel='stylesheet' href='./style.css?v=1'></head></html>"
        val work = Work("html-css", "HTML", "", files = mutableMapOf(
            "index.html" to input, "style.css" to "body { color: red; }"
        ))
        val html = StandaloneHtmlGenerator.generate(work)
        listOf(comment, inline, external).forEach { assertTrue(html.contains(it)) }
        assertTrue(html.contains("<style>\nbody { color: red; }\n</style>"))
    }

    @Test
    fun defaultSketchGeneratesValidP5V2Html() {
        val work = Work(
            id = "test-1",
            title = "My Test Sketch",
            code = "function setup() { createCanvas(400, 400); }\nfunction draw() { background(220); }"
        )
        val html = StandaloneHtmlGenerator.generate(work)

        assertTrue(html.startsWith("<!doctype html>"))
        assertTrue(html.contains("<title>My Test Sketch</title>"))
        assertTrue(html.contains("cdn.jsdelivr.net/npm/p5@2.3.4/lib/p5.min.js"))
        assertFalse(html.contains("p5.sound"))
        assertTrue(html.contains("function setup() { createCanvas(400, 400); }"))
        assertTrue(html.contains("touch-action: none;"))
    }

    @Test
    fun legacySketchWithSoundIncludesV1Cdns() {
        val work = Work(
            id = "test-2",
            title = "Legacy Audio",
            code = "function setup() {}",
            p5Version = P5_VERSION_LEGACY,
            p5SoundEnabled = true
        )
        val html = StandaloneHtmlGenerator.generate(work)

        assertTrue(html.contains("cdn.jsdelivr.net/npm/p5@1.11.5/lib/p5.min.js"))
        assertTrue(html.contains("cdn.jsdelivr.net/npm/p5@1.11.5/lib/addons/p5.sound.min.js"))
    }

    @Test
    fun modernSketchWithSoundIncludesV2SoundCdn() {
        val work = Work(
            id = "test-2b",
            title = "Modern Audio",
            code = "function setup() {}",
            p5Version = P5_VERSION_CURRENT,
            p5SoundEnabled = true
        )
        val html = StandaloneHtmlGenerator.generate(work)

        assertTrue(html.contains("cdn.jsdelivr.net/npm/p5@2.3.4/lib/p5.min.js"))
        assertTrue(html.contains("cdn.jsdelivr.net/npm/p5.sound@0.4.1/dist/p5.sound.min.js"))
    }

    @Test
    fun libraryAddonsMatterAndBrushAreIncluded() {
        val work = Work(
            id = "test-3",
            title = "Physics & Brush",
            code = "function setup() {}",
            p5Version = P5_VERSION_CURRENT,
            libraries = mapOf("matter-js" to "0.20.0", "p5.brush" to "2.2.1")
        )
        val html = StandaloneHtmlGenerator.generate(work)

        assertTrue(html.contains("cdnjs.cloudflare.com/ajax/libs/matter-js/0.20.0/matter.min.js"))
        assertTrue(html.contains("cdn.jsdelivr.net/npm/p5.brush@2.2.1/dist/p5.brush.js"))
    }

    @Test
    fun auxiliaryScriptsAreInlinedBeforeMainCode() {
        val work = Work(
            id = "test-4",
            title = "Multi File",
            code = "function setup() { helper(); }",
            files = mutableMapOf(
                "helper.js" to "function helper() { console.log('hello'); }"
            )
        )
        val html = StandaloneHtmlGenerator.generate(work)

        assertTrue(html.contains("<!-- Project file: helper.js -->"))
        assertTrue(html.contains("function helper() { console.log('hello'); }"))
        assertTrue(html.indexOf("function helper()") < html.indexOf("function setup()"))
    }

    @Test
    fun esModuleSyntaxTriggersModuleScriptTagAndCallbackRegistration() {
        val work = Work(
            id = "test-5",
            title = "Module Sketch",
            code = "import { something } from './mod.js';\nexport function setup() { createCanvas(200, 200); }\nexport function draw() {}"
        )
        val html = StandaloneHtmlGenerator.generate(work)

        assertTrue(html.contains("<script type=\"module\">"))
        assertTrue(html.contains("__editRinRegisterModuleCallbacks"))
        assertTrue(html.contains("rin-project/sketch.js"))
    }

    @Test
    fun scriptEndTagsInCodeAreEscapedSafely() {
        val work = Work(
            id = "test-6",
            title = "XSS Test",
            code = "const t = '</script><script>alert(1)</script>';"
        )
        val html = StandaloneHtmlGenerator.generate(work)

        assertTrue(html.contains("<\\/script>"))
        val scriptTagOpen = html.lastIndexOf("<script>")
        val scriptTagClose = html.lastIndexOf("</script>")
        val bodyContent = html.substring(scriptTagOpen, scriptTagClose)
        assertFalse("Unescaped closing script tag found inside script block", bodyContent.contains("</script><script>"))
    }

    @Test
    fun existingIndexHtmlProjectsAreInlinedAndSanitized() {
        val existingHtml = """
            <!doctype html>
            <html>
            <head>
                <script src="/__edit-rin__/p5_host.js"></script>
                <script src="/__edit-rin__/p5_bootstrap.js"></script>
                <link rel="stylesheet" href="style.css?t=123">
                <script src="p5-v2.min.js"></script>
                <script src="p5.webgpu.js"></script>
                <script src="sketch.js?v=2"></script>
            </head>
            <body></body>
            </html>
        """.trimIndent()

        val work = Work(
            id = "test-7",
            title = "HTML Project",
            code = "function setup() { createCanvas(100, 100); }",
            files = mutableMapOf(
                "index.html" to existingHtml,
                "style.css" to "body { background-color: purple; content: \"</style>\"; }",
                "sketch.js" to "function setup() { createCanvas(100, 100); }"
            )
        )
        val html = StandaloneHtmlGenerator.generate(work)

        assertFalse(html.contains("p5_host.js"))
        assertFalse(html.contains("p5_bootstrap.js"))
        assertTrue(html.contains("cdn.jsdelivr.net/npm/p5@2.3.4/lib/p5.min.js"))
        assertTrue(html.contains("cdn.jsdelivr.net/npm/p5@2.3.4/lib/p5.webgpu.js"))
        assertTrue(html.contains("<style>\nbody { background-color: purple; content: \"<\\/style>\"; }\n</style>"))
        assertTrue(html.contains("function setup() { createCanvas(100, 100); }"))
    }
    @Test fun exportedParametersIncludeSavedValuesBeforeSketch() {
        val work = Work("params", "Params", "// @rin number speed \"Speed\" 0 10 1 1\nfunction draw(){circle(rinParams.speed,0,1)}",
            parameterValues = mapOf("speed" to "7"))
        val html = StandaloneHtmlGenerator.generate(work)
        assertTrue(html.contains("window.rinParams={\"speed\":7}"))
        assertTrue(html.indexOf("window.rinParams=") < html.indexOf("function draw"))
    }

    @Test fun selectedModuleAndRelativeDependenciesAreEmbedded() {
        val work = Work("module", "Module", "throw new Error('wrong entry')", files = mutableMapOf(
            "edit-rin.json" to """{"executionMode":"module","moduleEntry":"src/main.mjs"}""",
            "src/main.mjs" to "import { size } from './math.mjs'; export function setup(){ createCanvas(size,size) }",
            "src/math.mjs" to "export const size = 256;"
        ))
        val html = StandaloneHtmlGenerator.generate(work)
        assertTrue(html.contains("import \"rin-project/src/main.mjs\""))
        assertTrue(html.contains("rin-project/src/math.mjs"))
        assertFalse(html.contains("<script>\nthrow new Error('wrong entry')"))
        val map = org.json.JSONObject(Regex("""<script type="importmap">(.*?)</script>""").find(html)!!.groupValues[1])
        val encoded = map.getJSONObject("imports").getString("rin-project/src/main.mjs").substringAfter(',')
        val module = String(java.util.Base64.getDecoder().decode(encoded), Charsets.UTF_8)
        assertTrue(module.contains("from \"rin-project/src/math.mjs\""))
        assertTrue(module.contains("__editRinRegisterModuleCallbacks"))
    }

    @Test fun moduleImportRewriteLeavesTextAndCommentsAlone() {
        val source = "// import './math.mjs'\nconst text = \"from './math.mjs'\"; import('./math.mjs');"
        val rewritten = rewriteStandaloneModuleImports(source, "src/main.mjs", setOf("src/math.mjs"))
        assertTrue(rewritten.startsWith("// import './math.mjs'"))
        assertTrue(rewritten.contains("\"from './math.mjs'\""))
        assertTrue(rewritten.contains("import(\"rin-project/src/math.mjs\")"))
    }

    @Test fun moduleEntryAndCoreUrlAreEscapedAgainstScriptAndHtmlBreakout() {
        val entry = "a</script><img src=x onerror=alert(1)>/main.mjs"
        val work = Work(
            id = "xss-module",
            title = "XSS Module",
            code = "",
            files = mutableMapOf(
                "edit-rin.json" to """{"executionMode":"module","moduleEntry":"$entry","p5Url":"https://example.org/p5.js?a=1&b=2"}""",
                entry to "export function setup() {}"
            )
        )
        val html = StandaloneHtmlGenerator.generate(work)
        assertFalse(html.contains("<img src=x onerror=alert(1)>"))
        assertTrue(html.contains("\\u003c\\/script>\\u003cimg src=x onerror=alert(1)>"))
        assertTrue(html.contains("src=\"https://example.org/p5.js?a=1&amp;b=2\""))
    }

    @Test fun existingHtmlParameterInjectionSkipsCommentedHeadTags() {
        val work = Work(
            id = "head-comment",
            title = "Comment Head",
            code = "// @rin number speed \"Speed\" 0 10 1 1\nfunction draw() {}",
            files = mutableMapOf(
                "index.html" to "<!doctype html><!-- <head> --><head><title>App</title></head><body></body>"
            )
        )
        val html = StandaloneHtmlGenerator.generate(work)
        assertTrue(html.startsWith("<!doctype html><!-- <head> --><head><script>window.rinParams="))
    }

    @Test fun v2ExportIncludesWebGpuAndPreservesClassicScriptOrderAndSubdirHtml() {
        val v2Work = Work(
            id = "v2-order",
            title = "V2 Order",
            code = "function setup(){}",
            p5Version = P5_VERSION_CURRENT,
            files = mutableMapOf(
                "edit-rin.json" to """{"classicScriptOrder":["pre.js","sketch.js","post.js"]}""",
                "pre.js" to "window.PRE = 1;",
                "post.js" to "window.POST = 2;"
            )
        )
        val v2Html = StandaloneHtmlGenerator.generate(v2Work)
        assertTrue(v2Html.contains("p5.webgpu.js"))
        assertTrue(v2Html.indexOf("window.PRE = 1;") < v2Html.indexOf("function setup(){}"))
        assertTrue(v2Html.indexOf("function setup(){}") < v2Html.indexOf("window.POST = 2;"))

        val subdirWork = Work(
            id = "subdir-html",
            title = "Subdir HTML",
            code = "function draw(){}",
            files = mutableMapOf(
                "edit-rin.json" to """{"documentEntry":"pages/index.html"}""",
                "pages/index.html" to "<!doctype html><html><head><link rel=\"stylesheet\" href=\"style.css\"></head><body><script src=\"app.js\"></script></body></html>",
                "pages/style.css" to "body { color: #14687A; }",
                "pages/app.js" to "console.log('subdir');"
            )
        )
        val subdirHtml = StandaloneHtmlGenerator.generate(subdirWork)
        assertTrue(subdirHtml.contains("body { color: #14687A; }"))
        assertTrue(subdirHtml.contains("console.log('subdir');"))
    }

    @Test fun prepareLiveParameterSourceHandlesDoubleSlashInLabel() {
        val src = "const speed = 1; // @slider(0, 10, 1) \"a // b\""
        val prepared = prepareLiveParameterSource(src)
        assertTrue(prepared.contains("let speed = 1;(window.__editRinParameterBindings"))
        assertTrue(prepared.endsWith("// @slider(0, 10, 1) \"a // b\""))
    }
}
