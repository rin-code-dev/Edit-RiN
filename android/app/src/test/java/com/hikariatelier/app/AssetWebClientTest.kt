package com.hikariatelier.app

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AssetWebClientTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun request(
        url: String,
        isMainFrame: Boolean = true,
        gesture: Boolean = false,
        headers: Map<String, String> = emptyMap()
    ): WebResourceRequest = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame(): Boolean = isMainFrame
        override fun isRedirect(): Boolean = false
        override fun hasGesture(): Boolean = gesture
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): Map<String, String> = headers
    }

    @Test
    fun servesActiveTokenVirtualFilesAndBlocksTraversalOrStaleToken() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = AssetStorage(temporary.newFolder())
        val assets = PreviewAssets(
            token = "token-1",
            assets = emptyMap(),
            virtualFiles = mapOf("sketch.js" to "function setup() {}")
        )
        val client = AssetWebClient(context.assets, storage) { assets }

        val ok = client.shouldInterceptRequest(null, request(projectFileUrl("token-1", "sketch.js")))
        assertNotNull(ok)
        assertEquals(200, ok!!.statusCode)
        assertEquals("no-store", ok.responseHeaders["Cache-Control"])
        assertEquals("function setup() {}", ok.data.bufferedReader().readText())

        val stale = client.shouldInterceptRequest(null, request(projectFileUrl("token-2", "sketch.js")))
        assertNotNull(stale)
        assertEquals(404, stale!!.statusCode)

        val traversal = client.shouldInterceptRequest(null, request("$PREVIEW_ORIGIN/project/token-1/../secret.js"))
        assertNotNull(traversal)
        assertEquals(404, traversal!!.statusCode)

        val external = client.shouldInterceptRequest(null, request("https://example.org/p5.js"))
        assertNull(external)
    }

    @Test
    fun allowsOnlyAllowlistedRuntimeAssetsUnderInternalDirectory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = AssetStorage(temporary.newFolder())
        val assets = PreviewAssets(token = "token-1", assets = emptyMap())
        val client = AssetWebClient(context.assets, storage) { assets }

        val disallowed = client.shouldInterceptRequest(
            null,
            request("$PREVIEW_ORIGIN/project/token-1/$PROJECT_RUNTIME_DIRECTORY/other.js")
        )
        assertNotNull(disallowed)
        assertEquals(404, disallowed!!.statusCode)
    }

    @Test
    fun servesValidAndInvalidByteRangesForStoredAssets() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = AssetStorage(temporary.newFolder())
        val payload = byteArrayOf(10, 20, 30, 40, 50)
        val stored = storage.put(ByteArrayInputStream(payload), "application/octet-stream")
        val assets = PreviewAssets(token = "token-1", assets = mapOf("data.bin" to stored))
        val client = AssetWebClient(context.assets, storage) { assets }

        val partial = client.shouldInterceptRequest(
            null,
            request(projectFileUrl("token-1", "data.bin"), headers = mapOf("Range" to "bytes=1-3"))
        )
        assertNotNull(partial)
        assertEquals(206, partial!!.statusCode)
        assertEquals("bytes 1-3/5", partial.responseHeaders["Content-Range"])
        assertArrayEquals(byteArrayOf(20, 30, 40), partial.data.readBytes())

        val invalidRange = client.shouldInterceptRequest(
            null,
            request(projectFileUrl("token-1", "data.bin"), headers = mapOf("Range" to "bytes=99-100"))
        )
        assertNotNull(invalidRange)
        assertEquals(416, invalidRange!!.statusCode)
    }

    @Test
    fun externalNavigationRequiresUserGestureOnMainFrame() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = AssetStorage(temporary.newFolder())
        val assets = PreviewAssets(token = "token-1", assets = emptyMap())
        val navigated = mutableListOf<Uri>()
        val client = AssetWebClient(
            context.assets,
            storage,
            onExternalNavigation = { navigated += it }
        ) { assets }

        assertTrue(client.shouldOverrideUrlLoading(null, request("https://example.org/", gesture = false)))
        assertTrue(navigated.isEmpty())

        assertTrue(client.shouldOverrideUrlLoading(null, request("https://example.org/", gesture = true)))
        assertEquals(listOf(Uri.parse("https://example.org/")), navigated)

        assertFalse(client.shouldOverrideUrlLoading(null, request(previewUrl("token-1"), gesture = false)))
    }

    @Test
    fun blocksUnsafeSubframeSchemesAndSetsReferrerPolicyOnHtml() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = AssetStorage(temporary.newFolder())
        val assets = PreviewAssets(token = "token-1", assets = emptyMap())
        val client = AssetWebClient(context.assets, storage) { assets }

        fun subframeRequest(url: String): WebResourceRequest = object : WebResourceRequest {
            override fun getUrl(): Uri = Uri.parse(url)
            override fun isForMainFrame(): Boolean = false
            override fun isRedirect(): Boolean = false
            override fun hasGesture(): Boolean = false
            override fun getMethod(): String = "GET"
            override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf()
        }

        assertTrue(client.shouldOverrideUrlLoading(null, subframeRequest("javascript:alert(1)")))
        assertTrue(client.shouldOverrideUrlLoading(null, subframeRequest("file:///etc/passwd")))
        assertTrue(client.shouldOverrideUrlLoading(null, subframeRequest("intent://scan/#Intent;end")))
        assertFalse(client.shouldOverrideUrlLoading(null, subframeRequest("https://example.org/embed.html")))

        val htmlResp = client.shouldInterceptRequest(null, request(previewUrl("token-1")))
        assertNotNull(htmlResp)
        assertEquals("no-referrer", htmlResp!!.responseHeaders["Referrer-Policy"])
    }
}
