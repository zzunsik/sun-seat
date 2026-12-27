package com.sunseat.app.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 최신 릴리스 태그 읽기(#219, UPD-03, UPD-06). 가짜 서버가 GitHub의 `releases/latest` 넘겨 주기를 흉내 낸다. */
class GitHubReleaseRepositoryTest {
    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    private fun repository() = GitHubReleaseRepository(latestUrl = server.url("/zzunsik/sun-seat/releases/latest"), dispatcher = Dispatchers.Unconfined)

    private fun redirect(location: String?, code: Int = 302) = MockResponse.Builder().code(code).apply {
        if (location != null) addHeader("Location", location)
    }.build()

    @Test
    fun readsTheTagFromTheRedirectWithoutFollowingIt() = runTest {
        server.enqueue(redirect("https://github.com/zzunsik/sun-seat/releases/tag/v0.2.0"))

        assertEquals("v0.2.0", repository().latestReleaseTag())

        val request = server.takeRequest()
        assertEquals("HEAD", request.method)
        assertEquals("/zzunsik/sun-seat/releases/latest", request.url.encodedPath)
        assertNull(request.url.query)
        assertEquals(0L, request.bodySize)
        // 넘겨 준 주소를 따라가지 않으므로 요청은 하나뿐이다.
        assertEquals(1, server.requestCount)
    }

    @Test
    fun requestCarriesNoAppData() = runTest {
        server.enqueue(redirect("https://github.com/zzunsik/sun-seat/releases/tag/v0.2.0"))

        repository().latestReleaseTag()

        val headers = server.takeRequest().headers.names().map { it.lowercase() }.toSet()
        // OkHttp 기본 머리글만 간다. 쿠키·인증·기기 정보 머리글이 없다.
        assertTrue(headers.toString(), headers.all { it in setOf("host", "connection", "accept-encoding", "user-agent") })
    }

    @Test
    fun noRedirectMeansNoRelease() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("ok").build())
        assertNull(repository().latestReleaseTag())
        server.enqueue(MockResponse.Builder().code(404).build())
        assertNull(repository().latestReleaseTag())
    }

    @Test
    fun ignoresARedirectToAnotherPlace() = runTest {
        listOf(
            "https://github.com/zzunsik/sun-seat/releases",
            "https://example.com/zzunsik/sun-seat/releases/tag/v9.9.9",
            "https://github.com/zzunsik/next-set/releases/tag/v9.9.9",
            "https://github.com/zzunsik/sun-seat/releases/tag/v1.0.0/../../x",
            "/zzunsik/sun-seat/releases/tag/v0.2.0",
            null,
        ).forEach { location ->
            server.enqueue(redirect(location))
            assertNull(location, repository().latestReleaseTag())
        }
    }

    @Test
    fun networkFailureIsNull() = runTest {
        server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build())
        assertNull(repository().latestReleaseTag())
        server.close()
        assertNull(repository().latestReleaseTag())
    }

    @Test
    fun releasePageIsTheTagPageOfThatVersion() {
        assertEquals("https://github.com/zzunsik/sun-seat/releases/tag/v0.2.0", GitHubReleaseRepository.releasePageUrl("0.2.0"))
        assertEquals("https://github.com/zzunsik/sun-seat/releases/latest", GitHubReleaseRepository.LATEST_URL)
    }

    /** UPD-07(#260): 그 버전 태그의 릴리스 첨부 APK 주소. 브라우저로 열면 바로 내려받는다. */
    @Test
    fun apkUrlIsTheAttachedApkOfThatVersion() {
        assertEquals("sun-seat-v0.2.0.apk", GitHubReleaseRepository.apkFileName("0.2.0"))
        assertEquals("https://github.com/zzunsik/sun-seat/releases/download/v0.2.0/sun-seat-v0.2.0.apk", GitHubReleaseRepository.apkUrl("0.2.0"))
        assertEquals("https://github.com/zzunsik/sun-seat/releases/download/v0.10.3/sun-seat-v0.10.3.apk", GitHubReleaseRepository.apkUrl("0.10.3"))
        assertEquals("https://github.com/zzunsik/sun-seat/releases/download/v1.0.0/sun-seat-v1.0.0.apk", GitHubReleaseRepository.apkUrl("1.0.0"))
    }
}
