package com.sunseat.app.data.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 앱이 여는 APK 주소의 파일 이름(UPD-07, #260)이 릴리스 워크플로가 첨부하는 파일 이름과 같은지 본다
 * (AGENTS.md "같은 값이 두 곳에 있으면"). 워크플로의 `APK_NAME`만 바꾸면 앱의 "설치 파일 바로 받기"가 없는 주소(404)를 연다.
 */
class ApkNameWorkflowParityTest {
    private val workflow by lazy {
        listOf(File("../.github/workflows/release.yml"), File(".github/workflows/release.yml")).first { it.isFile }.readText()
    }

    /** `APK_NAME: <값>` 줄의 값들. 워크플로는 job마다 같은 값을 둔다. */
    private val apkNames by lazy {
        Regex("""^\s*APK_NAME:\s*(.+?)\s*$""", RegexOption.MULTILINE).findAll(workflow).map { it.groupValues[1] }.toList()
    }

    @Test
    fun appApkNameMatchesTheReleaseWorkflow() {
        assertTrue("release.yml에 APK_NAME이 없다", apkNames.isNotEmpty())
        apkNames.forEach { name ->
            // 릴리스는 `v*` 태그 push에서만 돈다. `github.ref_name`은 태그(`v0.2.0`)다.
            val forTag = name.replace("\${{ github.ref_name }}", "v0.2.0")
            assertEquals("release.yml APK_NAME '$name'", GitHubReleaseRepository.apkFileName("0.2.0"), forTag)
        }
    }

    @Test
    fun releaseIsCreatedOnTheTagWithTheApkAttached() {
        // 첨부 주소 `releases/download/<태그>/<파일>`의 태그는 `gh release create "$TAG"`의 태그이고, 그 태그는 push한 태그다.
        assertTrue("TAG가 push한 태그가 아니다", Regex("""^\s*TAG:\s*\$\{\{ github\.ref_name }}\s*$""", RegexOption.MULTILINE).containsMatchIn(workflow))
        assertTrue("릴리스에 APK_NAME 파일을 첨부하지 않는다", workflow.contains("gh release create \"\$TAG\" \"\$APK_NAME\""))
        val url = GitHubReleaseRepository.apkUrl("0.2.0")
        assertEquals("${GitHubReleaseRepository.DOWNLOAD_URL_PREFIX}v0.2.0/${GitHubReleaseRepository.apkFileName("0.2.0")}", url)
    }
}
