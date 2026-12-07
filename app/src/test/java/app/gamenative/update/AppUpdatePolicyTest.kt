package app.gamenative.update

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatePolicyTest {
    @Test
    fun sameVersionDoesNotDifferWhenTheTagHasALeadingV() {
        assertFalse(AppUpdatePolicy.versionsDiffer("0.4.3", "v0.4.3"))
        assertFalse(AppUpdatePolicy.versionsDiffer("0.4.3", "V0.4.3"))
        assertFalse(AppUpdatePolicy.versionsDiffer("0.4.3", "0.4.3"))
        assertTrue(AppUpdatePolicy.versionsDiffer("0.4.3", "v0.4.4"))
    }

    @Test
    fun releaseJsonFillsTheChangelogAndPicksTheApk() {
        val release = AppUpdatePolicy.parseRelease(FIXTURE)
        assertEquals("v0.4.3", release?.tagName)
        assertEquals("Cerberus 0.4.3", release?.title)
        assertTrue(release?.changelog?.contains("FitGirl codecs") == true)
        assertEquals("Cerberus-0.4.3.apk", release?.apkName)
        assertEquals(
            "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.3/Cerberus-0.4.3.apk",
            release?.downloadUrl,
        )
        assertEquals(241822341L, release?.sizeBytes)
        assertEquals(
            "83750f2883bd36571a0d883f5598cc42fb3f8fc10c44b9c0e4e923448ed86f26",
            release?.sha256,
        )
    }

    @Test
    fun apkWhoseNameContainsTheVersionWinsAndOtherFilesAreIgnored() {
        val json = """
            {
              "tag_name": "v0.4.4",
              "name": "Cerberus 0.4.4",
              "body": "notes",
              "assets": [
                {
                  "name": "notes.txt",
                  "browser_download_url": "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.4/notes.txt",
                  "content_type": "text/plain",
                  "size": 4
                },
                {
                  "name": "Cerberus-0.4.3.apk",
                  "browser_download_url": "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.4/Cerberus-0.4.3.apk",
                  "content_type": "application/vnd.android.package-archive",
                  "size": 10
                },
                {
                  "name": "Cerberus-0.4.4.apk",
                  "browser_download_url": "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.4/Cerberus-0.4.4.apk",
                  "content_type": "application/vnd.android.package-archive",
                  "size": 12
                }
              ]
            }
        """.trimIndent()
        val release = AppUpdatePolicy.parseRelease(json)
        assertEquals("Cerberus-0.4.4.apk", release?.apkName)
    }

    @Test
    fun releaseWithoutAnApkIsIgnored() {
        val json = """
            {"tag_name":"v0.4.4","name":"Cerberus 0.4.4","body":"notes","assets":[
              {"name":"notes.txt","browser_download_url":"https://example.com/notes.txt","content_type":"text/plain","size":4}
            ]}
        """.trimIndent()
        assertNull(AppUpdatePolicy.parseRelease(json))
        assertNull(AppUpdatePolicy.parseRelease("not-json"))
    }

    @Test
    fun downloadUrlMustStayOnThisRepository() {
        val apk = "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.3/Cerberus-0.4.3.apk"
        assertTrue(AppUpdatePolicy.isAllowedDownloadUrl(apk))
        assertFalse(AppUpdatePolicy.isAllowedDownloadUrl("https://example.com/Cerberus-0.4.3.apk"))
        assertFalse(
            AppUpdatePolicy.isAllowedDownloadUrl(
                "https://github.com/other/Cerberus/releases/download/v0.4.3/Cerberus-0.4.3.apk",
            ),
        )
        assertFalse(
            AppUpdatePolicy.isAllowedDownloadUrl(
                "http://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.3/Cerberus-0.4.3.apk",
            ),
        )
        assertFalse(
            AppUpdatePolicy.isAllowedDownloadUrl(
                "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.3/../secret.apk",
            ),
        )
        assertFalse(
            AppUpdatePolicy.isAllowedDownloadUrl(
                "https://objects.githubusercontent.com/Cerberus-0.4.3.apk",
            ),
        )
        assertTrue(AppUpdatePolicy.isAllowedRedirect("https://objects.githubusercontent.com/assets/app.apk"))
        assertTrue(
            AppUpdatePolicy.isAllowedRedirect(
                "https://release-assets.githubusercontent.com/github-production-release-asset/app.apk",
            ),
        )
        assertTrue(AppUpdatePolicy.isAllowedRedirect("https://github-releases.githubusercontent.com/app.apk"))
        assertTrue(AppUpdatePolicy.isAllowedRedirect("https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.3/Cerberus-0.4.3.apk"))
        assertFalse(AppUpdatePolicy.isAllowedRedirect("https://evil.example/app.apk"))
        assertFalse(AppUpdatePolicy.isAllowedRedirect("http://objects.githubusercontent.com/app.apk"))
    }

    @Test
    fun downloadRefusesAUrlOutsideTheRepository() = runBlocking {
        val dest = File.createTempFile("cerberus-update", ".apk")
        val result = AppUpdateClient.download(release("https://example.com/Cerberus-9.apk"), dest)
        assertTrue(result is DownloadResult.Failed)
        assertFalse(dest.exists())
    }

    @Test
    fun downloadStopsWhenTheRedirectLeavesGitHub() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://evil.example/app.apk"))
            val dest = File.createTempFile("cerberus-update", ".apk")
            val result = AppUpdateClient.download(
                release = release(server.url("/Cerberus-9.apk").toString()),
                dest = dest,
                allowInitial = { true },
                allowRedirect = AppUpdatePolicy::isAllowedRedirect,
            )
            assertTrue(result is DownloadResult.Failed)
            assertEquals(1, server.requestCount)
            assertFalse(dest.exists())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun downloadRejectsAFileWhoseHashDoesNotMatch() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val body = "hello"
            server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "application/vnd.android.package-archive"))
            val dest = File.createTempFile("cerberus-update", ".apk")
            val result = AppUpdateClient.download(
                release = release(server.url("/Cerberus-9.apk").toString()).copy(
                    sizeBytes = body.length.toLong(),
                    sha256 = "0000000000000000000000000000000000000000000000000000000000000000",
                ),
                dest = dest,
                allowInitial = { true },
            )
            assertTrue(result is DownloadResult.Failed)
            assertEquals(DownloadFailure.Hash, (result as DownloadResult.Failed).failure)
            assertFalse(dest.exists())
            val expected = MessageDigest.getInstance("SHA-256").digest(body.toByteArray()).toSha256Hex()
            assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", expected)
        } finally {
            server.shutdown()
        }
    }

    private fun release(url: String) = AppRelease(
        tagName = "v9.9.9",
        title = "Cerberus 9.9.9",
        changelog = "notes",
        apkName = "Cerberus-9.9.9.apk",
        downloadUrl = url,
        sizeBytes = 0L,
        sha256 = null,
    )

    private companion object {
        val FIXTURE = """
            {
              "tag_name": "v0.4.3",
              "name": "Cerberus 0.4.3",
              "draft": false,
              "body": "## Changelog\n\n- FitGirl codecs stay on one block at a time.",
              "assets": [
                {
                  "name": "notes.txt",
                  "browser_download_url": "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.3/notes.txt",
                  "content_type": "text/plain",
                  "size": 12
                },
                {
                  "name": "Cerberus-0.4.3.apk",
                  "browser_download_url": "https://github.com/ThiagoHaine/Cerberus/releases/download/v0.4.3/Cerberus-0.4.3.apk",
                  "content_type": "application/vnd.android.package-archive",
                  "size": 241822341,
                  "digest": "sha256:83750f2883bd36571a0d883f5598cc42fb3f8fc10c44b9c0e4e923448ed86f26"
                }
              ]
            }
        """.trimIndent()
    }
}
