package com.sunseat.app.ui.settings

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sunseat.app.BuildConfig
import com.sunseat.app.R
import com.sunseat.app.data.settings.Settings
import com.sunseat.app.data.settings.SettingsRepository
import com.sunseat.app.data.settings.ThemeMode
import com.sunseat.app.domain.BenchPreference
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.ui.components.ChoiceOption
import com.sunseat.app.ui.components.QuietButton
import com.sunseat.app.ui.components.SectionCard
import com.sunseat.app.data.update.UpdateChecker
import com.sunseat.app.ui.update.UpdateDialog
import com.sunseat.app.ui.update.WhatsNewDialog
import androidx.compose.runtime.saveable.rememberSaveable
import com.sunseat.app.ui.update.rememberApkDownloadOpener
import com.sunseat.app.ui.update.rememberReleasePageOpener
import com.sunseat.app.ui.update.subjectParticle
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme

@Composable
fun SettingsRoute(repository: SettingsRepository, onBack: () -> Unit, onLicenses: () -> Unit, modifier: Modifier = Modifier, onFavorites: () -> Unit = {},
    updateChecker: UpdateChecker? = null,
    installedVersion: String = BuildConfig.VERSION_NAME,
    /** "바뀐 점 보기"가 보일 버전(#221). 없으면 행을 두지 않는다. */
    whatsNewVersion: String? = null,
    model: SettingsViewModel = viewModel(factory = viewModelFactory { initializer { SettingsViewModel(repository, updateChecker) } }),
) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val failed by model.saveError.collectAsStateWithLifecycle()
    val updateCheck by model.updateCheck.collectAsStateWithLifecycle()
    val openRelease = rememberReleasePageOpener()
    val downloadRelease = rememberApkDownloadOpener()
    var showWhatsNew by rememberSaveable { mutableStateOf(false) }
    SettingsScreen(settings, model::update, onBack, onLicenses, modifier, failed, onFavorites,
        updateUi = SettingsUpdateUi(installedVersion, updateCheck, onCheck = model::checkUpdate, onDismiss = model::dismissUpdateDialog,
            onOpen = { version -> model.dismissUpdateDialog(); openRelease(version) },
            onDownload = { version -> model.dismissUpdateDialog(); downloadRelease(version) }),
        onWhatsNew = whatsNewVersion?.let { { showWhatsNew = true } })
    if (showWhatsNew && whatsNewVersion != null) WhatsNewDialog(whatsNewVersion, onDismiss = { showWhatsNew = false })
}

/** 설정의 새 버전 구역(#219). [installedVersion]은 "새 버전 확인" 행에 보이는 지금 버전이다(UPD-02). */
data class SettingsUpdateUi(
    val installedVersion: String = BuildConfig.VERSION_NAME,
    val check: UpdateCheckUi = UpdateCheckUi.Idle,
    val onCheck: () -> Unit = {},
    val onDismiss: () -> Unit = {},
    val onOpen: (String) -> Unit = {},
    /** 그 버전의 APK 주소를 브라우저로 연다(UPD-07, #260). */
    val onDownload: (String) -> Unit = {},
)

@Composable
fun SettingsScreen(settings: Settings, update: ((Settings) -> Settings) -> Unit, onBack: () -> Unit, onLicenses: () -> Unit, modifier: Modifier = Modifier, saveError: Boolean = false, onFavorites: () -> Unit = {},
    updateUi: SettingsUpdateUi = SettingsUpdateUi(), onWhatsNew: (() -> Unit)? = null) {
    SettingsPage(stringResource(R.string.settings_title), onBack, modifier) {
        if (saveError) Text(stringResource(R.string.settings_save_error), color = SunSeatTheme.scheme.error)
        val themes = listOf(ChoiceOption(stringResource(R.string.settings_system)), ChoiceOption(stringResource(R.string.settings_light)), ChoiceOption(stringResource(R.string.settings_dark)))
        val goals = listOf(ChoiceOption(stringResource(R.string.input_goal_avoid)), ChoiceOption(stringResource(R.string.input_goal_seek)))
        val modes = listOf(ChoiceOption(stringResource(R.string.input_mode_transit)), ChoiceOption(stringResource(R.string.common_taxi)), ChoiceOption(stringResource(R.string.common_car)))
        val onOff = listOf(ChoiceOption(stringResource(R.string.settings_on)), ChoiceOption(stringResource(R.string.settings_off)))
        // One width for every choice set so a card never mixes connected buttons with a radio list (#104).
        val requiredWidth = listOf(themes, goals, modes, onOff).map { settingsChoiceWidth(it) }.max()
        SectionCard {
            SettingsChoice(stringResource(R.string.settings_theme), themes, settings.theme.ordinal,
                onSelect = { index -> update { it.copy(theme = ThemeMode.entries[index]) } }, requiredWidth = requiredWidth)
        }
        SectionCard(title = stringResource(R.string.settings_defaults)) {
            SettingsChoice(stringResource(R.string.settings_default_goal), goals, settings.goal.ordinal,
                onSelect = { index -> update { it.copy(goal = SunGoal.entries[index]) } }, requiredWidth = requiredWidth)
            Spacer(Modifier.height(Spacing.s))
            SettingsChoice(stringResource(R.string.settings_default_mode), modes, settings.mode.ordinal,
                onSelect = { index -> update { it.copy(mode = TravelMode.entries[index]) } }, requiredWidth = requiredWidth)
        }
        SectionCard(title = stringResource(R.string.settings_bench)) {
            Text(stringResource(R.string.settings_bench_detail), style = MaterialTheme.typography.bodySmall, color = SunSeatTheme.scheme.onSurfaceVariant)
            val labels = listOf(R.string.settings_avoid_back, R.string.settings_avoid_front, R.string.settings_min_total).map { stringResource(it) }
            SettingsRadioList(labels, settings.benchPreference.ordinal, onSelect = { index -> update { it.copy(benchPreference = BenchPreference.entries[index]) } })
        }
        QuietButton(onClick = onFavorites) { Text(stringResource(R.string.favorites_title)) }
        SectionCard(title = stringResource(R.string.settings_update)) {
            SettingsChoice(stringResource(R.string.settings_update_auto), onOff, if (settings.updateCheckEnabled) 0 else 1,
                onSelect = { index -> update { it.copy(updateCheckEnabled = index == 0) } }, requiredWidth = requiredWidth)
            UpdateCheckRow(updateUi)
        }
        SectionCard(title = stringResource(R.string.settings_info)) {
            Text(stringResource(R.string.settings_source), style = MaterialTheme.typography.bodyMedium)
            // 업데이트 뒤 한 번 보인 바뀐 점을 언제든 다시 본다(#221). 라이선스와 같은 조용한 행동이다.
            if (onWhatsNew != null) QuietButton(onClick = onWhatsNew, modifier = Modifier.testTag(SETTINGS_WHATS_NEW_TAG)) { Text(stringResource(R.string.settings_whats_new)) }
            QuietButton(onClick = onLicenses) { Text(stringResource(R.string.settings_licenses)) }
        }
    }
}

/**
 * "새 버전 확인" 행(UPD-02, UPD-06). 누르면 자동 확인 설정과 상관없이 바로 확인하고, 결과(최신 버전임·실패·새 버전)를
 * 행 아래 글로 알린다. 화면 읽기도 결과를 읽도록 결과 줄은 liveRegion이다. 새 버전이면 받으러 갈지 묻는다.
 */
@Composable
private fun UpdateCheckRow(ui: SettingsUpdateUi) {
    val scheme = SunSeatTheme.scheme
    val status = when (val check = ui.check) {
        UpdateCheckUi.Idle -> null
        UpdateCheckUi.Checking -> stringResource(R.string.settings_update_checking)
        UpdateCheckUi.UpToDate -> stringResource(R.string.settings_update_latest)
        UpdateCheckUi.Failed -> stringResource(R.string.settings_update_failed)
        is UpdateCheckUi.Available -> stringResource(R.string.update_notice, check.version, subjectParticle(check.version))
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Sizes.listRowInteractive)
            .clickable(enabled = ui.check != UpdateCheckUi.Checking, role = Role.Button, onClick = ui.onCheck)
            .testTag(SETTINGS_UPDATE_CHECK_TAG)
            .padding(vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            // 같은 화면의 다른 행동(즐겨찾기 관리·라이선스)처럼 굵은 라벨로 눌리는 행임을 보인다(DESIGN 4.3).
            Text(stringResource(R.string.settings_update_check), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
            Text(stringResource(R.string.settings_version, ui.installedVersion), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            if (status != null) Text(status, style = MaterialTheme.typography.bodySmall,
                color = if (ui.check == UpdateCheckUi.Failed) scheme.error else scheme.onSurface,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Icon(painterResource(R.drawable.ic_ms_refresh), contentDescription = null, modifier = Modifier.size(Sizes.iconMedium), tint = scheme.onSurface)
    }
    val available = ui.check as? UpdateCheckUi.Available
    if (available != null && available.dialog) UpdateDialog(available.version, onDownload = { ui.onDownload(available.version) },
        onOpen = { ui.onOpen(available.version) }, onDismiss = ui.onDismiss)
}

const val SETTINGS_UPDATE_CHECK_TAG = "settings_update_check"
const val SETTINGS_WHATS_NEW_TAG = "settings_whats_new"

@Composable
private fun SettingsPage(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxSize(), color = SunSeatTheme.scheme.background, contentColor = SunSeatTheme.scheme.onSurface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_ms_arrow_back), stringResource(R.string.common_back), modifier = Modifier.size(Sizes.iconMedium)) }
                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            }
            content()
        }
    }
}

@Composable
fun LicensesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val license = remember(resources) { resources.openRawResource(R.raw.pretendard_ofl).bufferedReader().use { it.readText() } }
    SettingsPage(stringResource(R.string.settings_licenses), onBack, modifier) {
        SectionCard(title = stringResource(R.string.settings_pretendard)) {
            Text(license, style = MaterialTheme.typography.bodySmall)
        }
        QuietButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, "https://www.apache.org/licenses/LICENSE-2.0".toUri())) }) { Text(stringResource(R.string.settings_androidx)) }
        QuietButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, "https://developers.kakao.com/terms/latest/ko/site-policies".toUri())) }) { Text(stringResource(R.string.settings_kakao)) }
    }
}
