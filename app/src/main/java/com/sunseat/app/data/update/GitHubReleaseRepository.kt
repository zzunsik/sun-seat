package com.sunseat.app.data.update

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * GitHub의 최신 릴리스 태그를 읽는다(UPD-03, #219).
 *
 * `releases/latest` 페이지는 최신 정식 릴리스의 `releases/tag/<태그>`로 넘겨 준다(302). 넘겨 주는 주소(`Location`)만 읽고
 * 따라가지 않는다. GitHub API(`api.github.com`)는 인증 없는 요청 수에 한도가 있어 쓰지 않는다.
 * 앱 API 게이트웨이(`workers/api`)도 거치지 않는다. 요청은 본문 없는 HEAD 하나이고 쿠키·캐시를 쓰지 않으며
 * 장소·경로·설정·기기 정보를 싣지 않는다.
 *
 * @param latestUrl 최신 릴리스 주소. 테스트가 가짜 서버 주소로 바꾼다.
 */
class GitHubReleaseRepository(
    private val latestUrl: HttpUrl = LATEST_URL.toHttpUrl(),
    private val client: OkHttpClient = defaultClient(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReleaseRepository {
    override suspend fun latestReleaseTag(): String? = withContext(dispatcher) {
        val request = Request.Builder().url(latestUrl).head().build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isRedirect) return@use null
                tagFromLocation(response.header("Location"))
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            // INTERNET 권한이 없는 환경(사용자가 막은 경우 등). 다른 기능에 영향을 주지 않는다(UPD-06).
            null
        }
    }

    companion object {
        const val LATEST_URL = "https://github.com/zzunsik/sun-seat/releases/latest"
        /** 릴리스 페이지 주소의 앞부분. 뒤에 태그를 붙이면 그 버전의 릴리스 페이지다(UPD-05). */
        const val TAG_URL_PREFIX = "https://github.com/zzunsik/sun-seat/releases/tag/"
        private val TAG = Regex("^[A-Za-z0-9._-]{1,64}$")

        /** 릴리스 첨부 파일 주소의 앞부분. 뒤에 `<태그>/<파일 이름>`을 붙인다(UPD-07). */
        const val DOWNLOAD_URL_PREFIX = "https://github.com/zzunsik/sun-seat/releases/download/"

        /** 그 버전의 릴리스 페이지(브라우저로 연다). 예: `0.2.0` → `…/releases/tag/v0.2.0`. */
        fun releasePageUrl(versionName: String): String = "${TAG_URL_PREFIX}v$versionName"

        /**
         * 릴리스에 첨부되는 APK 파일 이름. 릴리스 워크플로(`.github/workflows/release.yml`)의 `APK_NAME`
         * (`sun-seat-${{ github.ref_name }}.apk`)과 같아야 한다. 어긋나면 `ApkNameWorkflowParityTest`가 실패한다.
         */
        fun apkFileName(versionName: String): String = "sun-seat-v$versionName.apk"

        /**
         * 그 버전의 APK 주소(브라우저로 열면 바로 내려받는다, UPD-07 #260).
         * 예: `0.2.0` → `…/releases/download/v0.2.0/sun-seat-v0.2.0.apk`. 앱은 내려받거나 설치하지 않는다(UPD-08).
         */
        fun apkUrl(versionName: String): String = "${DOWNLOAD_URL_PREFIX}v$versionName/${apkFileName(versionName)}"

        /** 넘겨 준 주소가 이 저장소의 릴리스 태그 주소면 태그다. 아니면 null이다. */
        fun tagFromLocation(location: String?): String? {
            if (location == null || !location.startsWith(TAG_URL_PREFIX)) return null
            return location.removePrefix(TAG_URL_PREFIX).takeIf(TAG::matches)
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
