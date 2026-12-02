package com.sunseat.app.domain.update

import com.sunseat.app.BuildConfig
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 앱의 버전 규칙이 `scripts/release-version.mjs`와 같은지 본다(#219, AGENTS.md "같은 값이 두 곳에 있으면").
 * 두 쪽 테스트(`node --test scripts/release-version.test.mjs`와 이 테스트)가 같은 사례 파일을 읽는다.
 * 한쪽 규칙만 바꾸면 그쪽 테스트가 이 사례에서 실패한다.
 */
class ReleaseVersionScriptParityTest {
    private val cases by lazy {
        val file = listOf(File("../scripts/release-version-cases.json"), File("scripts/release-version-cases.json")).first { it.isFile }
        Json.parseToJsonElement(file.readText()).jsonObject
    }

    @Test
    fun acceptsTheSameTagsAsTheReleaseScript() {
        val valid = cases.getValue("valid").jsonArray
        assertTrue(valid.isNotEmpty())
        valid.forEach { element ->
            val case = element.jsonObject
            val tag = case.getValue("tag").jsonPrimitive.content
            val version = ReleaseVersion.parseTag(tag)
            assertNotNull(tag, version)
            assertEquals(tag, case.getValue("versionName").jsonPrimitive.content, version!!.name)
            assertEquals(tag, case.getValue("versionCode").jsonPrimitive.int, version.versionCode)
            val rc = case.getValue("rc")
            assertEquals(tag, if (rc is JsonNull) null else rc.jsonPrimitive.long, version.rc)
        }
    }

    @Test
    fun rejectsTheSameTagsAsTheReleaseScript() {
        val invalid = cases.getValue("invalid").jsonArray
        assertTrue(invalid.isNotEmpty())
        invalid.forEach { element ->
            val tag = element.jsonPrimitive.content
            assertNull("거부해야 함: $tag", ReleaseVersion.parseTag(tag))
        }
    }

    @Test
    fun installedVersionFollowsTheRule() {
        // 안내 여부는 설치된 versionName을 이 규칙으로 읽어 견준다. 읽지 못하면 안내가 영영 뜨지 않는다.
        val installed = ReleaseVersion.parse(BuildConfig.VERSION_NAME)
        assertNotNull(BuildConfig.VERSION_NAME, installed)
        assertEquals(BuildConfig.VERSION_CODE, installed!!.versionCode)
    }
}
