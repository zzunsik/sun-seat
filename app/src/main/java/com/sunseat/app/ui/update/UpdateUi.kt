package com.sunseat.app.ui.update

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.sunseat.app.R
import com.sunseat.app.data.update.GitHubReleaseRepository
import com.sunseat.app.ui.components.PrimaryButton
import com.sunseat.app.ui.components.QuietButton
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme

const val UPDATE_NOTICE_TAG = "update_notice"

/**
 * 첫 화면의 새 버전 안내 한 줄(UPD-05, #219). 지도 위에 놓이므로 입력 헤더와 같은 `surface` 면 + 가는 테두리(DESIGN 4)다.
 * 색 면으로 강조하지 않는다. 화면의 주 과업(출발·도착 고르기)보다 앞서지 않게 헤더 아래에 둔다.
 * 누르면 [onClick]으로 확인 대화상자를 연다.
 */
@Composable
fun UpdateNotice(version: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = SunSeatTheme.scheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = scheme.surface,
        contentColor = scheme.onSurface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(Sizes.hairline, scheme.outlineVariant),
    ) {
        Row(
            Modifier
                .clickable(role = Role.Button, onClick = onClick)
                .testTag(UPDATE_NOTICE_TAG)
                .heightIn(min = Spacing.touch)
                .padding(start = Spacing.l, end = Spacing.m, top = Spacing.s, bottom = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            Text(
                stringResource(R.string.update_notice, version, subjectParticle(version)),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Icon(painterResource(R.drawable.ic_ms_chevron_right), contentDescription = null, modifier = Modifier.size(Sizes.iconMedium), tint = scheme.onSurfaceVariant)
        }
    }
}

/**
 * 새 버전을 받으러 갈지 묻는다(UPD-05). 앱 밖(브라우저)으로 나간다는 것과 설치는 직접 한다는 것을 알린다.
 * [onSkip]이 있으면 "이 버전 건너뛰기"를 보인다(첫 화면). 설정에서 직접 확인했을 때는 보이지 않는다.
 * 버튼은 한 열로 놓아 큰 글자에서도 문구가 꺾이지 않는다(DESIGN 4.4).
 */
@Composable
fun UpdateDialog(version: String, onOpen: () -> Unit, onDismiss: () -> Unit, onSkip: (() -> Unit)? = null) {
    val scheme = SunSeatTheme.scheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { UpdateDialogTitle(version) },
        text = { UpdateDialogText(skippable = onSkip != null) },
        confirmButton = { UpdateDialogButtons(onOpen = onOpen, onDismiss = onDismiss, onSkip = onSkip) },
        containerColor = scheme.surface,
        titleContentColor = scheme.onSurface,
        textContentColor = scheme.onSurface,
    )
}

@Composable
internal fun UpdateDialogTitle(version: String) {
    Text(stringResource(R.string.update_dialog_title, version), style = MaterialTheme.typography.titleLarge)
}

/** 본문은 어절 단위로 줄을 바꾼다(DESIGN 4.4). 건너뛸 수 있으면 건너뛴 뒤 어떻게 되는지 함께 적는다. */
@Composable
internal fun UpdateDialogText(skippable: Boolean) {
    val style = MaterialTheme.typography.bodyMedium.copy(lineBreak = WordLineBreak, localeList = KoreanLocale)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Text(stringResource(R.string.update_dialog_text), style = style)
        if (skippable) Text(stringResource(R.string.update_dialog_skip_detail), style = style)
    }
}

internal val WordLineBreak = androidx.compose.ui.text.style.LineBreak(
    strategy = androidx.compose.ui.text.style.LineBreak.Strategy.HighQuality,
    strictness = androidx.compose.ui.text.style.LineBreak.Strictness.Normal,
    wordBreak = androidx.compose.ui.text.style.LineBreak.WordBreak.Phrase,
)
internal val KoreanLocale = androidx.compose.ui.text.intl.LocaleList("ko-KR")

@Composable
internal fun UpdateDialogButtons(onOpen: () -> Unit, onDismiss: () -> Unit, onSkip: (() -> Unit)?) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        // 이 대화상자의 주 행동은 "열기" 하나다(DESIGN 4.3). 나머지는 조용한 행동.
        PrimaryButton(onClick = onOpen) { Text(stringResource(R.string.update_dialog_open), softWrap = false) }
        if (onSkip != null) QuietButton(onClick = onSkip) { Text(stringResource(R.string.update_dialog_skip), softWrap = false) }
        QuietButton(onClick = onDismiss) { Text(stringResource(R.string.update_dialog_close), softWrap = false) }
    }
}

/**
 * 버전 뒤의 주격 조사(이/가). 버전은 숫자로 끝나므로 마지막 숫자의 한자어 읽기(영·일·이·삼·사·오·육·칠·팔·구)로 정한다.
 * 숫자로 끝나지 않으면 "이(가)"로 둔다.
 */
fun subjectParticle(version: String): String = when (version.lastOrNull()) {
    '2', '4', '5', '9' -> "가"
    '0', '1', '3', '6', '7', '8' -> "이"
    else -> "이(가)"
}

/**
 * 그 버전의 릴리스 페이지를 기기의 브라우저로 연다(UPD-05). 열 앱이 없으면 아무것도 하지 않는다.
 * 앱은 내려받거나 설치하지 않는다. 설치는 사용자가 브라우저에서 한다(#219, 앱 안 설치는 #220에서 정한다).
 */
@Composable
fun rememberReleasePageOpener(): (String) -> Unit {
    val uriHandler = LocalUriHandler.current
    return remember(uriHandler) {
        { version ->
            try {
                uriHandler.openUri(GitHubReleaseRepository.releasePageUrl(version))
            } catch (_: IllegalArgumentException) {
                // 브라우저가 없다. 확인 기능은 다른 기능에 영향을 주지 않는다(UPD-06).
            }
        }
    }
}
