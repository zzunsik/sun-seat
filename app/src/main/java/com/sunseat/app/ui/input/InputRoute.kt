package com.sunseat.app.ui.input

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import com.sunseat.app.AppGraph
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.location.LocationAction
import com.sunseat.app.location.locationSettingsIntent
import com.sunseat.app.location.rememberLocationPermissionState

/** 입력 화면을 ViewModel·위치 권한과 연결한다. */
@Composable
fun InputRoute(
    graph: AppGraph,
    onSubmit: (TripRequest) -> Unit,
    modifier: Modifier = Modifier,
    onSchedule: (com.sunseat.app.domain.TripRequest) -> Unit = {},
    onSettings: () -> Unit = {},
    onFavorites: (com.sunseat.app.data.favorites.FavoriteKind?) -> Unit = {},
    onManageSavedRoutes: () -> Unit = {},
    currentLocationName: String = androidx.compose.ui.res.stringResource(com.sunseat.app.R.string.location_use_current),
    viewModel: InputViewModel = viewModel(
        factory = viewModelFactory {
            initializer { InputViewModel(graph.kakao.placeSearch, graph.locationProvider, currentLocationName = currentLocationName, settings = graph.settings.settings, favoriteRepository = graph.favorites, recentRepository = graph.recent, reverseGeocode = graph.kakao.reverseGeocode, savedRoutes = graph.savedRoutes.routes) }
        },
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permission = rememberLocationPermissionState(onResult = viewModel::onLocationPermission)
    val unnamed = androidx.compose.ui.res.stringResource(com.sunseat.app.R.string.map_pick_unnamed)
    // 새 버전 안내(#219, UPD-05): 마지막 확인에서 읽은 최신 버전이 설치된 것보다 높고 건너뛰지 않았으면 보인다.
    val appSettings by graph.settings.settings.collectAsStateWithLifecycle()
    val updateVersion = com.sunseat.app.domain.update.availableUpdate(graph.installedVersionName, appSettings.latestReleaseVersion, appSettings.skippedReleaseVersion)?.name
    val openRelease = com.sunseat.app.ui.update.rememberReleasePageOpener()
    val downloadRelease = com.sunseat.app.ui.update.rememberApkDownloadOpener()
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    // originLocationRevision: 현재 위치를 다시 받아 좌표가 그대로여도(저장한 경로 #222) 자동 조회를 다시 판단한다. 같은 요청은 automaticRequest가 거른다.
    LaunchedEffect(state.origin, state.destination, state.mode, state.departure, state.goal, state.search, state.locating, state.originLocationRevision) {
        viewModel.automaticRequest()?.let(onSubmit)
    }
    LaunchedEffect(permission.status) {
        if (permission.status.isGranted) viewModel.onLocationPermissionAvailable()
    }

    InputScreen(
        now = java.time.LocalDateTime.now(graph.clock),
        state = state,
        modifier = modifier,
        updateVersion = updateVersion,
        actions = InputActions(
            openRelease = openRelease,
            downloadRelease = downloadRelease,
            skipRelease = { version ->
                scope.launch {
                    // 저장하지 못하면 안내가 남는다. 다음에 다시 고를 수 있다.
                    try { graph.settings.update { it.copy(skippedReleaseVersion = version) } } catch (_: java.io.IOException) {}
                }
            },
            onSettings = onSettings,
            manageFavorites = onFavorites,
            chooseRecent = viewModel::chooseRecent,
            removeRecent = viewModel::removeRecent,
            clearRecent = viewModel::clearRecent,
            chooseFavorite = viewModel::chooseFavorite,
            toggleFavorite = viewModel::toggleFavorite,
            openSearch = viewModel::openSearch,
            closeSearch = viewModel::closeSearch,
            onQueryChange = viewModel::onQueryChange,
            searchNow = viewModel::searchNow,
            choosePlace = viewModel::choosePlace,
            manageSavedRoutes = onManageSavedRoutes,
            // #222: 고정 출발은 바로 조회하고, 현재 위치 출발은 위치를 새로 받은 뒤 자동 조회로 이어진다.
            chooseSavedRoute = { route ->
                val request = viewModel.chooseSavedRoute(route)
                if (request != null) onSubmit(request)
                else if (route.fromCurrentLocation) {
                    viewModel.prepareLocation(LocationPurpose.ORIGIN)
                    if (permission.status.isGranted) viewModel.fetchCurrentLocation() else permission.request()
                }
            },
            useCurrentLocation = {
                viewModel.prepareLocation(LocationPurpose.ORIGIN)
                if (permission.status.isGranted) viewModel.fetchCurrentLocation() else permission.request()
            },
            showCurrentLocationOnMap = {
                viewModel.prepareLocation(LocationPurpose.MAP)
                if (permission.status.isGranted) viewModel.fetchCurrentLocation(LocationPurpose.MAP) else permission.request()
            },
            onLocationAction = { action ->
                when (action) {
                    LocationAction.RequestPermission -> permission.request()
                    LocationAction.OpenAppSettings -> permission.openAppSettings()
                    LocationAction.OpenLocationSettings ->
                        context.startActivity(locationSettingsIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    LocationAction.Retry -> viewModel.retryLocation()
                }
            },
            dismissLocationMessage = viewModel::dismissLocationMessage,
            swap = viewModel::swap,
            setMode = viewModel::setMode,
            setDeparture = viewModel::setDeparture,
            setSchedule = { value ->
                viewModel.setSchedule(value)
                viewModel.buildRequest()?.let { request ->
                    viewModel.acceptRequest(request)
                    onSchedule(request)
                }
            },
            setGoal = viewModel::setGoal,
            submit = { viewModel.submit()?.let(onSubmit) },
            openMapPick = viewModel::openMapPick,
            cancelMapPick = viewModel::cancelMapPick,
            confirmMapPick = {
                when (val result = viewModel.confirmPick(unnamed)) {
                    is PickResult.Chosen -> viewModel.choosePlace(result.place, remember = result.named)
                    PickResult.Unchanged -> viewModel.closeSearch()
                    PickResult.Rejected -> Unit
                }
            },
            onPickCameraMoving = viewModel::onPickCameraMoving,
            onPickCameraIdle = viewModel::onPickCameraIdle,
            retryPickAddress = viewModel::retryPickAddress,
            onPickMapUnavailable = viewModel::onPickMapUnavailable,
        ),
    )
}
