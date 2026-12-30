package com.sunseat.app.ui.update

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.sunseat.app.R
import com.sunseat.app.ui.components.DialogBody
import com.sunseat.app.ui.components.WordText
import com.sunseat.app.data.update.GitHubReleaseRepository
import com.sunseat.app.ui.components.PrimaryButton
import com.sunseat.app.ui.components.QuietButton
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.normalByWords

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
 * 새 버전을 받으러 갈지 묻는다(UPD-05, UPD-07). 앱 밖(브라우저)으로 나간다는 것과 설치는 직접 한다는 것을 알린다.
 * [onDownload]는 그 버전의 APK 주소를, [onOpen]은 릴리스 페이지를 브라우저로 연다(#260).
 * [onSkip]이 있으면 "이 버전 건너뛰기"를 보인다(첫 화면). 설정에서 직접 확인했을 때는 보이지 않는다.
 * 버튼은 한 열로 놓고 어절 사이에서만 줄을 바꿔 큰 글자에서도 문구가 꺾이거나 잘리지 않는다(DESIGN 4.4).
 *
 * 본문과 버튼을 한 스크롤에 넣는다(#349). 버튼 네 개가 높이를 다 쓰는 가로 화면에서 버튼을 고정하면 본문 자리가 남지 않는다.
 * 다 들어가는 화면에서는 스크롤되지 않아 버튼이 고정된 대화상자와 같은 모양이다. [AlertDialog]는 본문 칸 아래에 버튼 줄 자리를
 * 따로 비우므로 본문 칸을 쓰지 않고 버튼 칸에 함께 넣고, 둘 사이 간격은 그 자리와 같은 24dp로 둔다.
 */
@Composable
fun UpdateDialog(version: String, onDownload: () -> Unit, onOpen: () -> Unit, onDismiss: () -> Unit, onSkip: (() -> Unit)? = null) {
    val scheme = SunSeatTheme.scheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { UpdateDialogTitle(version) },
        confirmButton = {
            DialogBody("update_dialog_body", verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
                CompositionLocalProvider(LocalContentColor provides scheme.onSurface) { UpdateDialogText(skippable = onSkip != null) }
                Box(Modifier.align(Alignment.End)) { UpdateDialogButtons(onDownload = onDownload, onOpen = onOpen, onDismiss = onDismiss, onSkip = onSkip) }
            }
        },
        containerColor = scheme.surface,
        titleContentColor = scheme.onSurface,
    )
}

@Composable
internal fun UpdateDialogTitle(version: String) {
    Text(stringResource(R.string.update_dialog_title, version), style = MaterialTheme.typography.titleLarge)
}

/** 본문은 어절 단위로 줄을 바꾼다(DESIGN 4.4). 건너뛸 수 있으면 건너뛴 뒤 어떻게 되는지 함께 적는다. */
@Composable
internal fun UpdateDialogText(skippable: Boolean) {
    val style = MaterialTheme.typography.bodyMedium.normalByWords()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        WordText(stringResource(R.string.update_dialog_text), style = style)
        if (skippable) WordText(stringResource(R.string.update_dialog_skip_detail), style = style)
    }
}

/**
 * 이 대화상자의 채움 주 행동은 "설치 파일 바로 받기" 하나다(DESIGN 4.3, 13장). 릴리스 페이지 열기·건너뛰기·닫기는 조용한 행동.
 * 버튼 글자는 320dp·1.5배까지 한 줄에 들어간다. 더 좁거나 글자가 더 크면 자르지 않고 어절 사이에서 줄을 바꾼다(DESIGN 4.4, #260).
 */
@Composable
internal fun UpdateDialogButtons(onDownload: () -> Unit, onOpen: () -> Unit, onDismiss: () -> Unit, onSkip: (() -> Unit)?) {
    // 받으러 가는 묶음(받기·페이지 열기)과 그만두는 묶음(건너뛰기·닫기) 사이는 한 단계 넓게 띄운다.
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            PrimaryButton(onClick = onDownload) { ButtonLabel(stringResource(R.string.update_dialog_download)) }
            QuietButton(onClick = onOpen) { ButtonLabel(stringResource(R.string.update_dialog_open)) }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (onSkip != null) QuietButton(onClick = onSkip) { ButtonLabel(stringResource(R.string.update_dialog_skip)) }
            QuietButton(onClick = onDismiss) { ButtonLabel(stringResource(R.string.update_dialog_close)) }
        }
    }
}

@Composable
private fun ButtonLabel(text: String) {
    WordText(text, style = LocalTextStyle.current.normalByWords())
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
 * 앱은 내려받거나 설치하지 않는다. 설치는 사용자가 브라우저에서 한다(#219, UPD-08).
 */
@Composable
fun rememberReleasePageOpener(): (String) -> Unit = rememberBrowserOpener(GitHubReleaseRepository::releasePageUrl)

/**
 * 그 버전의 APK 주소를 기기의 브라우저로 연다(UPD-07, #260). 내려받기와 설치는 브라우저와 시스템 설치 화면이 한다.
 * 앱은 내려받거나 설치하지 않는다(UPD-08). 열 앱이 없으면 아무것도 하지 않는다.
 */
@Composable
fun rememberApkDownloadOpener(): (String) -> Unit = rememberBrowserOpener(GitHubReleaseRepository::apkUrl)

@Composable
private fun rememberBrowserOpener(url: (String) -> String): (String) -> Unit {
    val uriHandler = LocalUriHandler.current
    return remember(uriHandler, url) {
        { version ->
            try {
                uriHandler.openUri(url(version))
            } catch (_: IllegalArgumentException) {
                // 브라우저가 없다. 확인 기능은 다른 기능에 영향을 주지 않는다(UPD-06).
            }
        }
    }
}
