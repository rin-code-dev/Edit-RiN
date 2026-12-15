package com.hikariatelier.app

import java.net.URL
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateApkRepositoryTest {
    @Test
    fun allowedHostsAndHttpsAreEnforced() {
        assertTrue(isAllowedUpdateDownloadUrl(URL("https://github.com/rin-code-dev/Edit-RiN/releases/download/v4.3.0/Edit-RiN.apk")))
        assertTrue(isAllowedUpdateDownloadUrl(URL("https://release-assets.githubusercontent.com/github-production-release-asset/123")))
        assertTrue(isAllowedUpdateDownloadUrl(URL("https://objects.githubusercontent.com/github-production-release-asset/123")))

        assertFalse(isAllowedUpdateDownloadUrl(URL("http://github.com/rin-code-dev/Edit-RiN/releases/download/v4.3.0/Edit-RiN.apk")))
        assertFalse(isAllowedUpdateDownloadUrl(URL("https://github.com:443/rin-code-dev/Edit-RiN/releases/download/v4.3.0/Edit-RiN.apk")))
        assertFalse(isAllowedUpdateDownloadUrl(URL("https://github.com:8443/rin-code-dev/Edit-RiN/releases/download/v4.3.0/Edit-RiN.apk")))
        assertFalse(isAllowedUpdateDownloadUrl(URL("https://user@github.com/rin-code-dev/Edit-RiN/releases/download/v4.3.0/Edit-RiN.apk")))
        assertFalse(isAllowedUpdateDownloadUrl(URL("https://evil.example/Edit-RiN.apk")))
        assertFalse(isAllowedUpdateDownloadUrl(URL("https://github.com.evil.example/Edit-RiN.apk")))
    }
}
