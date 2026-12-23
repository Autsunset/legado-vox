package io.legado.app.help.update

import io.legado.app.constant.AppConst
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Headers
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.ZoneOffset

class AppUpdateGitHubTest {

    @Test
    fun officialChannelRecognizesVoxSigningCertificate() {
        val certificate = listOf(File("../signing-certificate.sha256"), File("signing-certificate.sha256"))
            .first { it.isFile }
        val fingerprint = certificate.readLines().single { it.startsWith("SHA256:") }
            .substringAfter("SHA256:").trim().replace(":", "")
        assertEquals(fingerprint, AppConst.OFFICIAL_SIGNATURE)
    }

    @Test
    fun slowApiCannotHideOfficialUpdateWhenBetaManifestIsMissing() = runTest {
        val update = withTimeoutOrNull(5_000) {
            findAppUpdate("1.2.0", AppVariant.ALL, listOf("arm64-v8a"), listOf(release("1.3.0"))) {
                awaitCancellation()
            }
        }
        assertEquals("1.3.0", update?.versionName)
    }

    @Test
    fun `current version in manifest falls back to newer official API release`() = runBlocking {
        val update = findAppUpdate(
            "1.1.5", AppVariant.OFFICIAL, listOf("arm64-v8a"), listOf(release("1.1.5"))
        ) {
            listOf(release("1.1.6"))
        }
        assertEquals("1.1.6", update?.versionName)
    }

    @Test
    fun `available official update survives missing beta manifest and API error`() = runBlocking {
        val update = findAppUpdate(
            "1.1.5", AppVariant.ALL, listOf("arm64-v8a"), listOf(release("1.1.6"))
        ) {
            error("API unavailable")
        }
        assertEquals("1.1.6", update?.versionName)
    }

    @Test
    fun `compatible newer official manifest avoids GitHub API request`() = runBlocking {
        val update = findAppUpdate(
            "1.1.5", AppVariant.OFFICIAL, listOf("arm64-v8a"), listOf(release("1.1.6"))
        ) {
            throw AssertionError("Did not expect an API request")
        }
        assertEquals("1.1.6", update?.versionName)
    }

    @Test
    fun `primary rate limit reports reset time`() {
        val error = githubApiException(
            code = 403,
            headers = headers(
                "X-RateLimit-Remaining", "0",
                "X-RateLimit-Reset", "1783936049"
            ),
            body = "",
            zoneId = ZoneOffset.UTC
        )

        assertEquals(
            "GitHub API 请求额度已用完，请在 2026-07-13 09:47 后重试",
            error.message
        )
    }

    @Test
    fun `secondary rate limit honors retry after`() {
        val error = githubApiException(
            code = 429,
            headers = headers("Retry-After", "90"),
            body = ""
        )

        assertEquals("GitHub API 请求受限，请在 90 秒后重试", error.message)
    }

    @Test
    fun `other api errors preserve github message`() {
        val error = githubApiException(
            code = 500,
            headers = headers(),
            body = """{"message":"Internal Server Error"}"""
        )

        assertEquals("获取新版本出错(500): Internal Server Error", error.message)
    }

    private fun headers(vararg namesAndValues: String): Headers {
        return Headers.Builder().apply {
            namesAndValues.asList().chunked(2).forEach { (name, value) ->
                add(name, value)
            }
        }.build()
    }

    private fun release(version: String): GithubRelease {
        val apk = Asset(
            apkUrl = "https://example.com/$version.apk",
            contentType = "application/vnd.android.package-archive",
            createdAt = "2026-12-09T08:06:00Z",
            downloadCount = 0,
            id = 1,
            name = "legado-vox-$version-arm64-v8a.apk",
            state = "uploaded",
            url = "https://example.com/assets/1"
        )
        return GithubRelease(listOf(apk), "", false, version, version, apk.createdAt)
    }
}
