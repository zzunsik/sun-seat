package com.sunseat.app.ui.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sunseat.app.R
import com.sunseat.app.ui.components.WordText
import com.sunseat.app.data.routes.RemovedSavedRoute
import com.sunseat.app.data.routes.SavedRoute
import com.sunseat.app.data.routes.SavedRouteLimitException
import com.sunseat.app.data.routes.SavedRoutesRepository
import com.sunseat.app.ui.components.QuietButton
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.normalByWords
import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SavedRoutesUiState(val routes: List<SavedRoute> = emptyList(), val rename: SavedRoute? = null, val errorRes: Int? = null)

/** 저장한 경로 관리(#222): 이름 바꾸기, 삭제(되돌리기). */
class SavedRoutesViewModel(private val repository: SavedRoutesRepository) : ViewModel() {
    private val current = MutableStateFlow(SavedRoutesUiState())
    val state = current.asStateFlow()
    private val deleted = Channel<RemovedSavedRoute>(Channel.BUFFERED)
    val deletions = deleted.receiveAsFlow()
    init { viewModelScope.launch { repository.routes.collect { list -> current.update { it.copy(routes = list) } } } }
    fun requestRename(route: SavedRoute) = current.update { it.copy(rename = route) }
    fun cancelRename() = current.update { it.copy(rename = null) }
    fun rename(name: String) {
        val route = current.value.rename ?: return
        save { repository.rename(route.id, name); current.update { it.copy(rename = null) } }
    }
    fun remove(route: SavedRoute) = save { repository.remove(route.id)?.let { deleted.send(it) } }
    fun restore(removed: RemovedSavedRoute) = save { repository.restore(removed) }
    private fun save(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block(); current.update { it.copy(errorRes = null) } }
            catch (_: SavedRouteLimitException) { current.update { it.copy(errorRes = R.string.saved_routes_undo_limit) } }
            catch (_: IOException) { current.update { it.copy(errorRes = R.string.saved_routes_save_error) } }
        }
    }
}

data class SavedRoutesActions(
    val onBack: () -> Unit = {},
    val rename: (SavedRoute) -> Unit = {},
    val remove: (SavedRoute) -> Unit = {},
    val confirmRename: (String) -> Unit = {},
    val cancelRename: () -> Unit = {},
)

@Composable
fun SavedRoutesRoute(repository: SavedRoutesRepository, onBack: () -> Unit, modifier: Modifier = Modifier,
    model: SavedRoutesViewModel = viewModel(factory = viewModelFactory { initializer { SavedRoutesViewModel(repository) } }),
) {
    val state by model.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val deletedText = stringResource(R.string.saved_routes_deleted)
    val undo = stringResource(R.string.saved_routes_undo)
    LaunchedEffect(model) {
        model.deletions.collect { item -> if (snackbar.showSnackbar(deletedText, undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) model.restore(item) }
    }
    SavedRoutesScreen(state, SavedRoutesActions(onBack, model::requestRename, model::remove, model::rename, model::cancelRename), modifier, snackbar)
}

/** 저장한 경로 목록. 같은 종류 항목이라 행 + 구분선(DESIGN 4.1). 상태 없음(스크린샷용). */
@Composable
fun SavedRoutesScreen(state: SavedRoutesUiState, actions: SavedRoutesActions, modifier: Modifier = Modifier, snackbar: SnackbarHostState = remember { SnackbarHostState() }) {
    val scheme = SunSeatTheme.scheme
    val currentLocationName = stringResource(R.string.location_use_current)
    Scaffold(modifier, containerColor = scheme.background, contentColor = scheme.onSurface, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(vertical = Spacing.screen)) {
            Row(Modifier.padding(horizontal = Spacing.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                IconButton(onClick = actions.onBack) { Icon(painterResource(R.drawable.ic_ms_arrow_back), stringResource(R.string.common_back)) }
                // 개수는 제목 아래 줄에 둔다: 같은 줄에 두면 좁은 화면·큰 글자에서 제목이 단어 중간에서 꺾인다(독립 리뷰).
                Column(Modifier.weight(1f).padding(end = Spacing.s)) {
                    WordText(stringResource(R.string.saved_routes_manage_title), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall.normalByWords())
                    Text(stringResource(R.string.saved_routes_count, state.routes.size), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            state.errorRes?.let { WordText(stringResource(it), modifier = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.s), style = MaterialTheme.typography.bodyMedium.normalByWords(), color = scheme.error) }
            if (state.routes.isEmpty()) WordText(stringResource(R.string.saved_routes_empty), modifier = Modifier.padding(Spacing.screen), style = MaterialTheme.typography.bodyMedium.normalByWords(), color = scheme.onSurfaceVariant)
            state.routes.forEachIndexed { index, route ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = Spacing.l), thickness = Sizes.hairline, color = scheme.outlineVariant)
                SavedRouteRow(route, currentLocationName, actions, editing = state.rename?.id == route.id)
            }
        }
    }
}

/**
 * 이름(titleSmall) · 출발 → 도착(bodyMedium) · 수단 · 목적(bodySmall), 아래 오른쪽에 이름 바꾸기·삭제. 글은 줄이지 않고 줄바꿈한다(DESIGN 4.4).
 * 이름 바꾸기는 그 행 안에서 이름 칸으로 바뀐다(저장·취소). 빈 이름은 저장하지 않는다.
 */
@Composable
private fun SavedRouteRow(route: SavedRoute, currentLocationName: String, actions: SavedRoutesActions, editing: Boolean) {
    val scheme = SunSeatTheme.scheme
    Column(Modifier.fillMaxWidth().heightIn(min = Sizes.listRowInteractive).padding(start = Spacing.l, end = Spacing.s, top = Spacing.m, bottom = Spacing.xs).testTag("saved_route_row_${route.id}"),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (editing) {
            var name by rememberRouteName("rename_${route.id}", route.name)
            RouteNameField(name, { name = it }, Modifier.padding(end = Spacing.s))
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                QuietButton(onClick = actions.cancelRename) { Text(stringResource(R.string.common_cancel), style = MaterialTheme.typography.labelLarge) }
                QuietButton(onClick = { actions.confirmRename(name) }, modifier = Modifier.testTag("saved_route_rename_confirm")) {
                    Text(stringResource(R.string.saved_routes_rename_done), style = MaterialTheme.typography.labelLarge)
                }
            }
        } else WordText(route.name, style = MaterialTheme.typography.titleSmall.normalByWords(), color = scheme.onSurface)
        // 이름을 따로 짓지 않았으면(기본 이름 "출발 → 도착") 같은 글을 두 번 쓰지 않는다.
        val path = stringResource(R.string.saved_routes_default_name, route.originName(currentLocationName), route.destination.name)
        if (editing || route.name != path) WordText(path, style = MaterialTheme.typography.bodyMedium.normalByWords(), color = scheme.onSurface)
        WordText(savedRouteConditions(route), style = MaterialTheme.typography.bodySmall.normalByWords(), color = scheme.onSurfaceVariant)
        if (!editing) Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            val renameLabel = stringResource(R.string.saved_routes_rename_description, route.name)
            QuietButton(onClick = { actions.rename(route) }, modifier = Modifier.semantics { contentDescription = renameLabel }) {
                Text(stringResource(R.string.saved_routes_rename), style = MaterialTheme.typography.labelLarge)
            }
            IconButton(onClick = { actions.remove(route) }) {
                Icon(painterResource(R.drawable.ic_ms_close), stringResource(R.string.saved_routes_delete, route.name), tint = scheme.onSurface, modifier = Modifier.size(Sizes.iconMedium))
            }
        }
    }
}
