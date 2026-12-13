package com.qingyou.swpu.data.net

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class UpdateRoutesTest {
    private val valid = "## v0.4.2 更新一览\n\n- **新版本** https://example.org/fake.apk"
    private val slug = "Ptfoxa/QingYou"

    @Test fun mirrorOnlySuppliesStableVersion() {
        val info = requireNotNull(UpdateRoutes.mirroredRelease(slug, valid))
        assertEquals("v0.4.2", info.tagName)
        assertEquals("https://github.com/Ptfoxa/QingYou/releases/download/v0.4.2/QingYou-v0.4.2-arm64-v8a.apk", info.apkUrl)
        assertFalse(info.notes.contains("example.org"))
        assertTrue(info.sourceLabel.contains("镜像"))
        for (bad in listOf("", "<html>403</html>", "## v1.2.3 更新一览", valid.replace("0.4.2", "1.2.3-beta"), valid.replace("0.4.2", "../tag"))) {
            assertNull(UpdateRoutes.mirroredRelease(slug, bad))
        }
    }

    @Test fun noBackupAfterPrimarySuccess() = runBlocking {
        val calls = mutableListOf<String>()
        assertEquals("github", UpdateRoutes.firstAvailable(listOf("github", "mirror")) { calls.add(it); it })
        assertEquals(listOf("github"), calls)
    }

    @Test fun timeoutAndInvalidResponseUseNextSourceOnce() = runBlocking {
        val calls = mutableListOf<String>()
        val value = UpdateRoutes.firstAvailable(listOf("api", "api", "direct", "mirror")) {
            calls.add(it)
            when (it) {
                "api" -> throw IOException("timeout")
                "direct" -> null
                else -> "ok"
            }
        }
        assertEquals("ok", value)
        assertEquals(listOf("api", "direct", "mirror"), calls)
        assertNull(UpdateRoutes.firstAvailable<String>(listOf("api", "mirror")) { null })
    }

    @Test fun cancellationNeverTriggersAnotherRequest() {
        val calls = mutableListOf<String>()
        assertThrows(CancellationException::class.java) {
            runBlocking {
                UpdateRoutes.firstAvailable<String>(listOf("api", "mirror")) {
                    calls.add(it)
                    throw CancellationException("pause")
                }
            }
        }
        assertEquals(listOf("api"), calls)
    }

    @Test fun downloadOrderAndDigest() {
        val mirror = requireNotNull(UpdateRoutes.mirroredRelease(slug, valid))
        val api = "https://api.github.com/repos/$slug/releases/assets/1"
        val urls = UpdateRoutes.downloads(mirror.copy(apkApiUrl = api), slug)
        assertEquals(listOf(api, mirror.apkUrl, "https://ghproxy.net/${mirror.apkUrl}"), urls)
        assertNull(UpdateRoutes.parseDigest("sha256:xyz"))
        assertEquals("ab".repeat(32), UpdateRoutes.parseDigest("sha256:" + "AB".repeat(32)))
    }

    @Test fun releaseVersionComparison() {
        assertTrue(UpdateService.isNewer("v0.4.3", "0.4.3-alpha.1"))
        assertTrue(UpdateService.isNewer("v0.4.10", "0.4.9"))
        assertFalse(UpdateService.isNewer("v0.4.2", "0.4.3-alpha.1"))
        assertFalse(UpdateService.isNewer("v0.4.3", "0.4.3"))
    }

    @Test fun appendOnlyMatchingPartialResponse() {
        assertTrue(UpdateRoutes.acceptRange(206, "bytes 25-99/100", 25, 100))
        assertFalse(UpdateRoutes.acceptRange(200, "bytes 25-99/100", 25, 100))
        assertFalse(UpdateRoutes.acceptRange(206, "bytes 24-99/100", 25, 100))
        assertFalse(UpdateRoutes.acceptRange(206, "bytes 25-98/99", 25, 100))
        assertFalse(UpdateRoutes.acceptRange(206, null, 25, 100))
    }
}
