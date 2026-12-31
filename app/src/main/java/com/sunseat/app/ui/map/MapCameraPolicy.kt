package com.sunseat.app.ui.map

import com.sunseat.app.domain.LatLng
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

/*
 * #168: 지도 카메라 정책. 언제·어디로·어느 줌으로 카메라를 옮길지는 이 파일의 순수 함수가 정하고, 두 렌더러(카카오 SDK·테스트 지도)는
 * 결과(가운데 좌표 + 정수 줌)를 적용만 한다. 화면을 덮는 부품(헤더·시트·정보 카드·떠 있는 행동)은 지도 여백(SDK setPadding)이 아니라
 * "보이는 영역"으로만 들어온다. 그래서 시트를 끌어 보이는 영역만 바뀌면 카메라도 화면 내용도 그대로다(#148, #71).
 * 맞춤은 표식이 화면에서 차지하는 상자(발자국: 출발·도착 핀, 정류장 이름표)가 모두 보이는 영역 안에 드는 가장 큰 정수 줌이다(#138 #143 #151 #153).
 */

/** 좌표가 화면에 놓이는 점을 기준으로 한 화면 상자(px, 아래가 +). */
internal data class ScreenBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object { val Point = ScreenBox(0f, 0f, 0f, 0f) }
}

/** 표식 발자국: 좌표와, 그 좌표를 기준으로 표식이 화면에서 차지하는 상자. */
internal data class Footprint(val at: LatLng, val box: ScreenBox = ScreenBox.Point)

/**
 * 지도 뷰 크기와 그 위를 덮는 측정 부품의 두께(px). 보이는 영역 = 뷰 − 덮는 부품.
 * 카메라 가운데는 언제나 뷰 가운데다(지도 여백을 쓰지 않는다).
 */
internal data class Viewport(val width: Float, val height: Float, val top: Float = 0f, val bottom: Float = 0f, val left: Float = 0f, val right: Float = 0f) {
    val visibleLeft: Float get() = left.coerceIn(0f, width)
    val visibleRight: Float get() = (width - right).coerceAtLeast(visibleLeft)
    val visibleTop: Float get() = top.coerceIn(0f, height)
    val visibleBottom: Float get() = (height - bottom).coerceAtLeast(visibleTop)
    val visibleWidth: Float get() = visibleRight - visibleLeft
    val visibleHeight: Float get() = visibleBottom - visibleTop
    val ready: Boolean get() = width > 0f && height > 0f
}

/** 카메라: 뷰 가운데에 오는 좌표와 정수 줌. */
internal data class CameraPosition(val center: LatLng, val zoom: Int)

/**
 * 줌 → 배율. Web Mercator로 세계 전체 폭(경도 360°)이 줌 0에서 [worldPxAtZero] px이고 줌 한 단계마다 두 배다.
 * 테스트 지도는 256dp, 카카오 지도는 실기기에서 잰 값(`fromScreenPoint`)을 쓴다.
 */
internal data class MapScale(val worldPxAtZero: Double) {
    fun worldPx(zoom: Int): Double = worldPxAtZero * 2.0.pow(zoom)

    companion object {
        private const val EARTH_CIRCUMFERENCE_M = 2 * PI * 6_378_137.0

        /** 줌 [zoom]에서 위도 [latitude]의 m/px를 잰 값으로 배율을 구한다. */
        fun fromMetersPerPx(metersPerPx: Double, zoom: Int, latitude: Double): MapScale =
            MapScale(EARTH_CIRCUMFERENCE_M * cos(Math.toRadians(latitude)) / metersPerPx / 2.0.pow(zoom))
    }
}

/** Web Mercator 정규 좌표(0~1). 북이 위(작은 y)다. */
internal object Mercator {
    private const val MAX_LAT = 85.05112878
    fun x(longitude: Double): Double = (longitude + 180.0) / 360.0
    fun y(latitude: Double): Double {
        val phi = Math.toRadians(latitude.coerceIn(-MAX_LAT, MAX_LAT))
        return (1.0 - ln(tan(PI / 4 + phi / 2)) / PI) / 2.0
    }
    fun longitude(x: Double): Double = x * 360.0 - 180.0
    fun latitude(y: Double): Double = Math.toDegrees(2 * atan(exp(PI * (1 - 2 * y))) - PI / 2)
}

/** 카메라 [this]에서 좌표 [point]의 화면 위치(px). 뷰 크기 [width]×[height]. */
internal fun CameraPosition.toScreen(point: LatLng, width: Float, height: Float, scale: MapScale): Pair<Float, Float> {
    val s = scale.worldPx(zoom)
    return (width / 2 + (Mercator.x(point.longitude) - Mercator.x(center.longitude)) * s).toFloat() to
        (height / 2 + (Mercator.y(point.latitude) - Mercator.y(center.latitude)) * s).toFloat()
}

/** [toScreen]의 역. */
internal fun CameraPosition.fromScreen(x: Float, y: Float, width: Float, height: Float, scale: MapScale): LatLng {
    val s = scale.worldPx(zoom)
    return LatLng(Mercator.latitude(Mercator.y(center.latitude) + (y - height / 2) / s), Mercator.longitude(Mercator.x(center.longitude) + (x - width / 2) / s))
}

/** 도착으로 보는 카메라 가운데의 차이(px). SDK가 좌표를 돌려줄 때의 반올림만 넘긴다. */
private const val ARRIVED_PX = 1.0

/** 카메라 [this]가 요청한 카메라 [target]에 와 있는가: 줌이 같고 가운데가 화면에서 [ARRIVED_PX] 안이다(#353). */
internal fun CameraPosition.arrivedAt(target: CameraPosition, scale: MapScale): Boolean {
    val s = scale.worldPx(zoom)
    return zoom == target.zoom &&
        kotlin.math.abs(Mercator.x(center.longitude) - Mercator.x(target.center.longitude)) * s <= ARRIVED_PX &&
        kotlin.math.abs(Mercator.y(center.latitude) - Mercator.y(target.center.latitude)) * s <= ARRIVED_PX
}

/** 발자국의 화면 상자(px, 뷰 기준). */
internal fun CameraPosition.screenBox(footprint: Footprint, width: Float, height: Float, scale: MapScale): ScreenBox {
    val (x, y) = toScreen(footprint.at, width, height, scale)
    return ScreenBox(x + footprint.box.left, y + footprint.box.top, x + footprint.box.right, y + footprint.box.bottom)
}

/**
 * 맞춤 줌 범위. 최대 17은 카카오 `fitMapPoints`에 쓰던 상한(거리 단위)이다. 최소 1은 테스트 지도의 하한이고, 카카오 지도는 SDK가 알려 주는
 * 최소 줌([CameraInput.minZoom])을 쓴다(#276: 카카오 지도는 그보다 낮은 줌 요청을 최소 줌에서 멈춘다).
 */
internal const val FIT_MAX_ZOOM = 17
internal const val FIT_MIN_ZOOM = 1

/**
 * 발자국 [footprints]가 모두 보이는 영역 안(네 변 [gap] 안쪽)에 드는 가장 큰 정수 줌과, 그 줌에서 발자국 묶음을 보이는 영역 가운데에 두는 카메라.
 * 어느 줌에서도 들지 않으면 [routeOnlyFit]을 따른다. 발자국이 없거나 뷰 크기를 모르면 null.
 */
internal fun fitCamera(footprints: List<Footprint>, viewport: Viewport, scale: MapScale, gap: Float, maxZoom: Int = FIT_MAX_ZOOM, minZoom: Int = FIT_MIN_ZOOM): CameraPosition? =
    if (footprints.isEmpty()) null else fitCamera({ footprints }, viewport, scale, gap, maxZoom, minZoom)

/** 세계 px 상자. 높은 줌의 세계 px는 Float로 담으면 정밀도가 모자라 Double로 둔다. */
private class WorldBox(val left: Double, val top: Double, val right: Double, val bottom: Double)

/** 발자국 묶음의 세계 px 상자(줌 배율 [s]). */
private fun worldBox(footprints: List<Footprint>, s: Double): WorldBox {
    val xs = footprints.map { Mercator.x(it.at.longitude) * s }
    val ys = footprints.map { Mercator.y(it.at.latitude) * s }
    return WorldBox(
        footprints.indices.minOf { xs[it] + footprints[it].box.left }, footprints.indices.minOf { ys[it] + footprints[it].box.top },
        footprints.indices.maxOf { xs[it] + footprints[it].box.right }, footprints.indices.maxOf { ys[it] + footprints[it].box.bottom },
    )
}

/** 세계 px 상자 [box]의 가운데를 보이는 영역 가운데에 두는 줌 [zoom]의 카메라. 카메라 가운데는 뷰 가운데이므로 두 가운데의 차이만큼 옮긴다. */
private fun centerBox(box: WorldBox, zoom: Int, viewport: Viewport, s: Double): CameraPosition {
    val centerX = (box.left + box.right) / 2.0 + (viewport.width / 2 - (viewport.visibleLeft + viewport.visibleRight) / 2)
    val centerY = (box.top + box.bottom) / 2.0 + (viewport.height / 2 - (viewport.visibleTop + viewport.visibleBottom) / 2)
    return CameraPosition(LatLng(Mercator.latitude(centerY / s), Mercator.longitude(centerX / s)), zoom)
}

/** [fitCamera]와 같되 발자국이 줌마다 다르다(표식 배치는 화면 거리에 따라 바뀐다, #170). */
internal fun fitCamera(footprintsAt: (Int) -> List<Footprint>, viewport: Viewport, scale: MapScale, gap: Float, maxZoom: Int = FIT_MAX_ZOOM, minZoom: Int = FIT_MIN_ZOOM): CameraPosition? {
    if (!viewport.ready) return null
    // 지도 최소 줌이 맞춤 상한보다 크면 상한을 올린다: 지도가 갈 수 없는 줌은 요청하지 않는다(#276).
    val highest = maxOf(maxZoom, minZoom)
    val roomX = (viewport.visibleWidth - 2 * gap).toDouble()
    val roomY = (viewport.visibleHeight - 2 * gap).toDouble()
    fun fits(box: WorldBox) = box.right - box.left <= roomX && box.bottom - box.top <= roomY
    for (zoom in highest downTo minZoom) {
        val footprints = footprintsAt(zoom)
        if (footprints.isEmpty()) return null
        val s = scale.worldPx(zoom)
        val box = worldBox(footprints, s)
        if (fits(box)) return centerBox(box, zoom, viewport, s)
    }
    return routeOnlyFit(footprintsAt(minZoom), viewport, scale, ::fits, highest, minZoom)
}

/**
 * #276: 어느 줌에서도 발자국이 모두 들지 않을 때(낮은 지도 띠에서 출발·도착 표식을 위아래로 비켜 놓으면 표식만으로 띠보다 높다).
 * 표식이 띠를 넘치는 것은 받아들이고 경로 상자(경로·끝점 좌표, 점 발자국)만 맞춤 틈 안쪽에 드는 가장 큰 줌에서 경로 상자를 보이는 영역 가운데에 둔다.
 * 경로 상자마저 들지 않으면 갈 수 있는 가장 먼 줌([minZoom])에서 경로 상자 가운데를 보이는 영역 가운데에 둔다.
 */
private fun routeOnlyFit(footprints: List<Footprint>, viewport: Viewport, scale: MapScale, fits: (WorldBox) -> Boolean, maxZoom: Int, minZoom: Int): CameraPosition? {
    if (footprints.isEmpty()) return null
    // 점 발자국이 없는 맞춤(표식만)은 표식 좌표를 경로 상자로 본다.
    val anchors = footprints.filter { it.box == ScreenBox.Point }.ifEmpty { footprints.map { Footprint(it.at) } }
    for (zoom in maxZoom downTo minZoom) {
        val s = scale.worldPx(zoom)
        val box = worldBox(anchors, s)
        if (fits(box) || zoom == minZoom) return centerBox(box, zoom, viewport, s)
    }
    return null
}

/** 좌표 [location]을 보이는 영역 가운데에 두는 줌 [zoom]의 카메라. */
internal fun centerCamera(location: LatLng, zoom: Int, viewport: Viewport, scale: MapScale): CameraPosition {
    val s = scale.worldPx(zoom)
    val x = Mercator.x(location.longitude) * s + (viewport.width / 2 - (viewport.visibleLeft + viewport.visibleRight) / 2)
    val y = Mercator.y(location.latitude) * s + (viewport.height / 2 - (viewport.visibleTop + viewport.visibleBottom) / 2)
    return CameraPosition(LatLng(Mercator.latitude(y / s), Mercator.longitude(x / s)), zoom)
}

/**
 * 맞춤 틈(px): 보이는 영역 가장자리와 발자국 사이. 기본은 `Sizes.mapInset`([inset])이다. 낮은 영역에서는 보이는 높이의 [FIT_SHARE]를 뺀 나머지를
 * 위아래 틈과 출발·도착 표식 높이([markerHeight])가 나눠 쓰도록 줄이되 [edge](`Spacing.s`)보다 작게 하지 않는다([fitFrame]의 inset 규칙, #138).
 * 표식 높이는 발자국이 이미 품으므로 틈에서 그만큼 덜어 낸다.
 */
internal fun fitGap(viewport: Viewport, inset: Float, edge: Float, markerHeight: Float): Float =
    fitFrame(viewport.visibleTop, viewport.height - viewport.visibleBottom, viewport.width, viewport.height, inset, edge, markerHeight).inset

/** 카메라 모드. 화면이 "지도 맞춤" 행동을 보일지(#141) 같은 결정을 이 상태에서 읽는다. */
sealed interface CameraMode {
    /** 아직 카메라를 정하지 않았다. */
    data object Unset : CameraMode
    /** 정책이 [target]에 맞췄다. */
    data class Fitted(val target: FitTarget) : CameraMode
    /** 사용자가 지도를 직접 움직였다(#71). */
    data object UserMoved : CameraMode
    /** 햇빛 따라가기: 차량 둘레(#146). */
    data object Following : CameraMode
    /** 한 좌표를 가운데에 둠: 지도 선택 핀(#85)·현재 위치(#68). */
    data object Centered : CameraMode
}

/** 맞춘 대상. */
enum class FitTarget { SELECTED_ROUTE, ALL_ROUTES, ENDPOINTS, VEHICLE }

/**
 * 맞춤 요청 이유. [overridesUserMove]가 참이면 사용자가 지도를 옮긴 뒤에도 맞춘다(DESIGN 12.3:
 * 선택·필터 변경·행 탭(미리보기 열기)·명시적 "지도 맞춤"은 맞추고, 미리보기 닫기·시트 이동은 맞추지 않는다).
 */
enum class FitReason(val overridesUserMove: Boolean) {
    /** 화면을 처음 그림. */
    INITIAL(false),
    /** 그리는 경로·끝점이 바뀜(자동 맞춤 화면, 입력의 끝점 변경). */
    GEOMETRY(true),
    /** 후보 집합·선택 변경(범주 필터 포함). */
    SELECTION(true),
    /** 미리보기 열기(행 탭). */
    PREVIEW_OPEN(true),
    /** 미리보기 닫기(#135). 수동 이동 뒤에는 맞추지 않는다. */
    PREVIEW_CLOSE(false),
    /** "지도 맞춤" 행동(#102, #141). */
    EXPLICIT(true),
}

/** 카메라 요청. */
internal sealed interface CameraRequest {
    data class Fit(val reason: FitReason) : CameraRequest
    /** 사용자가 지도를 끌거나 확대했다. */
    data object Gesture : CameraRequest
    /** 따라가기 시작(또는 재시작): 차량 둘레를 맞춘다. */
    data class FollowStart(val target: LatLng) : CameraRequest
    /** 따라가는 차량이 움직였다: 가운데만 옮기고 줌은 그대로. */
    data class FollowTo(val target: LatLng) : CameraRequest
    data object FollowStop : CameraRequest
    /** 보이는 영역만 바뀜(시트 끌기, 덮는 부품 높이 변화). */
    data object ViewportChanged : CameraRequest
    /** 그리는 경로·끝점이 바뀜. 자동 맞춤 화면만 보낸다. */
    data object GeometryChanged : CameraRequest
    /** [location]을 보이는 영역 가운데로. [zoom]이 null이면 지금 줌. */
    data class CenterOn(val location: LatLng, val zoom: Int? = null) : CameraRequest
}

/** 정책이 할 일의 종류(좌표 계산 전). */
internal enum class CameraAction { NONE, FIT, FRAME_FOLLOW, RECENTER_FOLLOW, CENTER }

/** 모드 전이표. 좌표와 무관한 부분이다. */
internal fun cameraAction(mode: CameraMode, request: CameraRequest): Pair<CameraAction, CameraMode> = when (request) {
    is CameraRequest.Fit -> when {
        mode == CameraMode.Following -> CameraAction.NONE to mode
        mode == CameraMode.UserMoved && !request.reason.overridesUserMove -> CameraAction.NONE to mode
        else -> CameraAction.FIT to mode
    }
    CameraRequest.GeometryChanged -> if (mode == CameraMode.Following) CameraAction.NONE to mode else CameraAction.FIT to mode
    CameraRequest.Gesture -> CameraAction.NONE to CameraMode.UserMoved
    is CameraRequest.FollowStart -> CameraAction.FRAME_FOLLOW to CameraMode.Following
    is CameraRequest.FollowTo -> if (mode == CameraMode.Following) CameraAction.RECENTER_FOLLOW to mode else CameraAction.NONE to mode
    CameraRequest.FollowStop -> CameraAction.NONE to (if (mode == CameraMode.Following) CameraMode.UserMoved else mode)
    // #148 #71: 보이는 영역만 바뀌면 카메라를 옮기지 않는다. 따라가기는 새 보이는 영역 가운데에 차량 둘레를 다시 맞춘다(#146).
    CameraRequest.ViewportChanged -> if (mode == CameraMode.Following) CameraAction.FRAME_FOLLOW to mode else CameraAction.NONE to mode
    is CameraRequest.CenterOn -> CameraAction.CENTER to CameraMode.Centered
}

/** 정책 입력. [footprints]는 맞춤 대상의 발자국, [followTarget]은 따라가기 중 차량(도착 뒤 도착지) 위치. */
internal data class CameraInput(
    val viewport: Viewport,
    val scale: MapScale,
    val footprints: List<Footprint> = emptyList(),
    val fitTarget: FitTarget = FitTarget.SELECTED_ROUTE,
    val gap: Float = 0f,
    val current: CameraPosition? = null,
    val followTarget: LatLng? = null,
    /**
     * 맞춤 대상을 경로 전체 대신 이 좌표 둘레(따라가기와 같은 2×반경)로 한다(#183: 햇빛 따라가기의 낮은 지도 띠에서 따라가기를 꺼도
     * 긴 경로 전체 맞춤은 경로가 수십 px로 줄어 알아볼 수 없었다). 재생 중 차량 위치, 도착 뒤에는 도착지(#152).
     */
    val fitAround: LatLng? = null,
    val followRadiusMeters: Double = FOLLOW_RADIUS_METERS,
    val defaultZoom: Int = FIT_MAX_ZOOM,
    /** 줌마다 다른 발자국(표식 배치 결과, #170). 있으면 [footprints] 대신 쓴다. */
    val footprintsAt: ((Int) -> List<Footprint>)? = null,
    /**
     * 지도가 실제로 갈 수 있는 가장 작은 줌(#276). 카카오 지도는 SDK 값(`KakaoMap.getMinZoomLevel`·`getCameraMinLevel` 중 큰 값), 테스트 지도는 [FIT_MIN_ZOOM].
     * 정책은 이보다 작은 줌을 요청하지 않는다: 카카오 지도는 더 작은 요청을 최소 줌에서 멈추는데, 가운데 보정은 요청한 줌 기준이라 경로가 보이는 영역 밖으로 밀렸다.
     */
    val minZoom: Int = FIT_MIN_ZOOM,
)

/** [at] 둘레 2×반경 범위를 보이는 영역에 넣는 가장 큰 줌에서 [at]을 보이는 영역 가운데에 둔다(#146 따라가기, #183 재생 중 맞춤). */
private fun frameAround(at: LatLng, input: CameraInput): CameraPosition? {
    val zoom = fitCamera(followBounds(at, input.followRadiusMeters).map { Footprint(it) }, input.viewport, input.scale, 0f, minZoom = input.minZoom)?.zoom ?: return null
    return centerCamera(at, zoom, input.viewport, input.scale)
}

/**
 * #247: 맞춤의 근거. 같은 맞춤 요청이라도 뷰 크기·배율·발자국(표식 크기, 글자 크기에 따라 바뀜)이 달라지면 맞는 카메라가 달라진다.
 * 보이는 영역(덮는 부품)은 넣지 않는다: 그것만 바뀌면 카메라를 옮기지 않는다(#148).
 */
internal data class FitBasis(val width: Float, val height: Float, val scale: MapScale, val footprints: List<Footprint>) {
    /** 배율은 잴 때마다 아주 조금 다르다(실기기·에뮬레이터 1e-11 수준). [SCALE_TOLERANCE]보다 작은 차이는 같은 배율로 본다. */
    fun sameAs(other: FitBasis): Boolean = width == other.width && height == other.height && footprints == other.footprints &&
        kotlin.math.abs(scale.worldPxAtZero / other.scale.worldPxAtZero - 1) <= SCALE_TOLERANCE

    companion object {
        const val SCALE_TOLERANCE = 0.01
    }
}

internal val CameraInput.fitBasis: FitBasis get() = FitBasis(viewport.width, viewport.height, scale, footprints)

/** #277: 따라가기 맞춤의 근거. 차량 둘레(2×반경)는 표식 발자국을 쓰지 않으므로 뷰 크기·배율만 본다(글자 크기만 바뀌면 다시 맞추지 않는다). */
internal val CameraInput.followBasis: FitBasis get() = FitBasis(viewport.width, viewport.height, scale, emptyList())

/**
 * #247: 정책이 맞춘 뒤([CameraMode.Fitted]) 맞춤의 근거가 [basis]에서 바뀌었으면 지금 입력으로 다시 맞춘 카메라. 그대로면 null.
 * 카카오 지도는 새로 만든 직후 잰 첫 배율이 틀릴 수 있고(재구성 직후 SDK 줌과 화면 투영이 아직 다른 카메라), 카메라 이동이 끝나야 바른 값을 잰다.
 * 글자 크기가 바뀌면 표식 크기가 바뀐다. 사용자가 옮긴 지도·가운데 두기는 건드리지 않는다.
 *
 * #277: 따라가는 중([CameraMode.Following])에는 따라가기를 맞춘 뒤 뷰 크기·배율([followBasis])이 바뀌었을 때만 차량 둘레를 다시 맞춘다(FRAME_FOLLOW).
 * 따라가기는 시작할 때 잰 배율로 줌을 정하고 이후에는 가운데만 옮기므로(#146), 첫 배율이 틀리면 틀린 줌이 남았다. 배율이 같으면 줌을 그대로 둔다.
 */
internal fun refitCamera(mode: CameraMode, basis: FitBasis?, input: CameraInput): CameraPosition? {
    if (basis == null) return null
    val move = when (mode) {
        is CameraMode.Fitted -> if (basis.sameAs(input.fitBasis)) null else cameraPolicy(mode, CameraRequest.Fit(FitReason.INITIAL), input).move
        CameraMode.Following -> if (basis.sameAs(input.followBasis)) null else input.followTarget?.let { at -> frameAround(at, input) }
        else -> null
    }
    return move?.takeIf { it != input.current }
}

/** 정책 결과: 옮길 카메라(없으면 그대로)와 다음 모드. */
internal data class CameraDecision(val move: CameraPosition?, val mode: CameraMode)

/**
 * 카메라 정책: 지금 모드와 요청, 보이는 영역·발자국으로 카메라 이동과 다음 모드를 정한다. 맞출 수 없으면(발자국 없음·뷰 크기 모름) 옮기지 않고 모드도 그대로다.
 */
internal fun cameraPolicy(mode: CameraMode, request: CameraRequest, input: CameraInput): CameraDecision {
    val (action, next) = cameraAction(mode, request)
    val move = when (action) {
        CameraAction.NONE -> null
        CameraAction.FIT -> input.fitAround?.let { at -> frameAround(at, input) }
            ?: input.footprintsAt?.let { fitCamera(it, input.viewport, input.scale, input.gap, minZoom = input.minZoom) }
            ?: fitCamera(input.footprints, input.viewport, input.scale, input.gap, minZoom = input.minZoom)
        CameraAction.FRAME_FOLLOW -> (if (request is CameraRequest.FollowStart) request.target else input.followTarget)?.let { at -> frameAround(at, input) }
        CameraAction.RECENTER_FOLLOW -> (request as CameraRequest.FollowTo).target.let { at ->
            input.current?.let { centerCamera(at, it.zoom, input.viewport, input.scale) }
                ?: frameAround(at, input)
        }
        CameraAction.CENTER -> (request as CameraRequest.CenterOn).let { center ->
            if (!input.viewport.ready) null
            else centerCamera(center.location, (center.zoom ?: input.current?.zoom ?: input.defaultZoom).coerceAtLeast(input.minZoom), input.viewport, input.scale)
        }
    }
    // 이동해야 하는데 못 하면(발자국 없음·뷰 크기 모름) 모드를 바꾸지 않는다. 사용자 이동·따라가기 멈춤은 이동 없이 바뀐다.
    val after = when {
        action == CameraAction.NONE -> next
        move == null -> mode
        action == CameraAction.FIT -> CameraMode.Fitted(input.fitTarget)
        else -> next
    }
    return CameraDecision(move, after)
}
