package com.sunseat.app.ui.update

import androidx.annotation.ArrayRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.sunseat.app.R
import com.sunseat.app.ui.components.WordText
import com.sunseat.app.ui.components.PrimaryButton
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.normalByWords

const val WHATS_NEW_DIALOG_TAG = "whats_new_dialog"

/**
 * 버전별 "바뀐 점" 내용(#221). 앱 리소스(`res/values/whats_new.xml`)에 두고 네트워크로 받지 않는다.
 * 새 버전 내용을 쓰면 여기에 버전 이름과 배열을 함께 등록한다. 버그 수정만 있는 릴리스는 등록하지 않는다(그 버전으로
 * 올라와도 띄우지 않는다).
 */
object WhatsNewNotes {
    private val notes: Map<String, Int> = mapOf(
        "0.2.0" to R.array.whats_new_0_2_0,
    )

    val versions: Set<String> get() = notes.keys

    @ArrayRes fun arrayFor(version: String): Int? = notes[version]
}

/**
 * 업데이트 뒤 바뀐 점(#221). 대화상자 하나로 띄운다: 앱을 열 때 한 번만 나오고 읽은 뒤 바로 닫는 짧은 안내라
 * 시트처럼 화면 일부를 차지한 채 남을 이유가 없다. 새 버전 대화상자(#219)와 같은 면·글자·버튼 규칙을 쓴다.
 * 주 행동은 "닫기" 하나다(DESIGN 4.3, #219 대화상자와 같은 문구). Back·바깥 누름도 닫기로 본다.
 */
@Composable
fun WhatsNewDialog(version: String, onDismiss: () -> Unit) {
    val array = WhatsNewNotes.arrayFor(version) ?: return
    val scheme = SunSeatTheme.scheme
    AlertDialog(
        onDismissRequest = onDismiss,
        // 대화상자는 따로 창을 띄워 MainActivity 루트의 testTagsAsResourceId가 닿지 않는다. 실기기 점검 스크립트가
        // 앱을 열 때 뜬 이 대화상자를 리소스 ID로 찾아 닫도록 여기서도 켠다(scripts/device-smoke.sh, #300).
        modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag(WHATS_NEW_DIALOG_TAG),
        title = { Text(stringResource(R.string.whats_new_title, version), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() }) },
        text = { WhatsNewItems(stringArrayResource(array).toList()) },
        confirmButton = { PrimaryButton(onClick = onDismiss) { Text(stringResource(R.string.whats_new_close), softWrap = false) } },
        containerColor = scheme.surface,
        titleContentColor = scheme.onSurface,
        textContentColor = scheme.onSurface,
    )
}

/**
 * 한 줄에 바뀐 것 하나. 글머리표는 읽지 않고 항목 글만 읽게 한다. 어절 단위로 줄을 바꾼다(DESIGN 4.4).
 * 가로 화면·큰 글자에서 대화상자 높이를 넘으면 본문만 스크롤한다(제목과 버튼은 남는다).
 */
@Composable
internal fun WhatsNewItems(items: List<String>) {
    val style = MaterialTheme.typography.bodyMedium.normalByWords()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        items.forEach { item ->
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                WordText("•", style = style, color = SunSeatTheme.scheme.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics {})
                WordText(item, style = style, modifier = Modifier.weight(1f))
            }
        }
    }
}
