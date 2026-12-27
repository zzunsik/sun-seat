package com.sunseat.app.ui.update

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsPropertiesAndroid
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 실기기 점검 스크립트(scripts/device-smoke.sh)는 앱을 열 때 뜬 바뀐 점 대화상자를 리소스 ID `whats_new_dialog`로 찾아 닫는다(#300).
 * 대화상자는 따로 창을 띄워 `MainActivity` 루트의 `testTagsAsResourceId`가 닿지 않는다. 대화상자 쪽에서 켜야 태그가 리소스 ID로 나간다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class WhatsNewResourceIdTest {
    @get:Rule val compose = createComposeRule()

    /** 이 노드나 조상 중 가장 가까운 곳의 `testTagsAsResourceId` 값. 접근성 노드에 리소스 이름을 붙일지 Compose가 고르는 방법과 같다. */
    private fun SemanticsNode.tagsAsResourceId(): Boolean? =
        generateSequence(this) { it.parent }.firstNotNullOfOrNull { it.config.getOrNull(SemanticsPropertiesAndroid.TestTagsAsResourceId) }

    @Test fun whatsNewDialogExposesItsTagAsResourceIdUnderTheAppRoot() {
        compose.setContent {
            // MainActivity와 같이 화면 루트에서 켠 상태
            Box(Modifier.semantics { testTagsAsResourceId = true }) {
                SunSeatTheme { WhatsNewDialog("0.2.0", onDismiss = {}) }
            }
        }
        compose.waitForIdle()
        val dialog = compose.onNodeWithTag(WHATS_NEW_DIALOG_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(true, dialog.tagsAsResourceId())
    }
}
