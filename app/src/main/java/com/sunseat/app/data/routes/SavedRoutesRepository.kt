package com.sunseat.app.data.routes

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sunseat.app.data.settings.userPreferences
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray

/** 저장한 경로의 고정 장소(이름·좌표). */
@Serializable
data class SavedPlace(val name: String, val lat: Double, val lng: Double) {
    val location: LatLng get() = LatLng(lat, lng)
    fun asNamedPlace() = NamedPlace(name, location)
    internal fun valid() = name.isNotBlank() && lat.isFinite() && lat in -90.0..90.0 && lng.isFinite() && lng in -180.0..180.0
    companion object { fun of(place: NamedPlace) = SavedPlace(place.name, place.location.latitude, place.location.longitude) }
}

/**
 * 자주 가는 경로 하나(#222): 출발·도착·수단·햇빛 목적. 출발 시각은 저장하지 않는다(누를 때마다 지금 출발).
 * [origin]이 null이면 출발은 "현재 위치"이고, 누를 때 위치를 새로 받는다(좌표를 남기지 않는다).
 */
@Serializable
data class SavedRoute(
    val id: String,
    val name: String,
    val origin: SavedPlace?,
    val destination: SavedPlace,
    val mode: TravelMode,
    val goal: SunGoal,
    val createdAt: Long,
) {
    val fromCurrentLocation: Boolean get() = origin == null
    fun matches(draft: SavedRouteDraft): Boolean =
        origin?.location == draft.origin?.location && destination.location == draft.destination.location && mode == draft.mode && goal == draft.goal
}

/** 저장할 경로. [origin]이 null이면 현재 위치 출발. 이름이 비지 않게 부르는 쪽이 기본 이름("출발 → 도착")을 넣는다. */
data class SavedRouteDraft(val name: String, val origin: SavedPlace?, val destination: SavedPlace, val mode: TravelMode, val goal: SunGoal)

sealed interface SaveRouteResult {
    data class Saved(val route: SavedRoute) : SaveRouteResult
    /** 출발·도착·수단·햇빛 목적이 같은 경로가 이미 있다. 새로 만들지 않는다. */
    data class AlreadySaved(val route: SavedRoute) : SaveRouteResult
}

data class RemovedSavedRoute(val route: SavedRoute, val index: Int)
class SavedRouteLimitException : IllegalStateException()

interface SavedRoutesRepository {
    val routes: StateFlow<List<SavedRoute>>
    suspend fun save(draft: SavedRouteDraft): SaveRouteResult
    suspend fun rename(id: String, name: String)
    suspend fun remove(id: String): RemovedSavedRoute?
    suspend fun restore(removed: RemovedSavedRoute)
}

/** 설정과 같은 DataStore의 독립 키에 저장한다. 기기에만 두고 서버로 보내지 않는다(docs/requirements.md 4.1·4.5). */
class DataStoreSavedRoutesRepository(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) : SavedRoutesRepository {
    constructor(context: Context, scope: CoroutineScope) : this(context.applicationContext.userPreferences, scope)
    private val current = MutableStateFlow<List<SavedRoute>>(emptyList())
    override val routes = current.asStateFlow()
    private val json = Json { ignoreUnknownKeys = true }

    init {
        scope.launch {
            store.data.retryWhen { cause, _ -> if (cause is IOException) { delay(1_000); true } else false }.collect { current.value = decode(it) }
        }
    }

    override suspend fun save(draft: SavedRouteDraft): SaveRouteResult {
        require(draft.destination.valid() && draft.origin?.valid() != false)
        require(draft.origin?.location != draft.destination.location)
        require(cleanName(draft.name).isNotEmpty())
        var result: SaveRouteResult? = null
        mutate { list ->
            val existing = list.firstOrNull { it.matches(draft) }
            if (existing != null) { result = SaveRouteResult.AlreadySaved(existing); return@mutate list }
            if (list.size >= MAX_ROUTES) throw SavedRouteLimitException()
            val route = SavedRoute(UUID.randomUUID().toString(), cleanName(draft.name), draft.origin, draft.destination, draft.mode, draft.goal, now())
            result = SaveRouteResult.Saved(route)
            listOf(route) + list
        }
        return result!!
    }

    /** 빈 이름은 무시한다(이름 없는 칩을 만들지 않는다). */
    override suspend fun rename(id: String, name: String) {
        val cleaned = cleanName(name)
        if (cleaned.isEmpty()) return
        mutate { list -> list.map { if (it.id == id) it.copy(name = cleaned) else it } }
    }

    override suspend fun remove(id: String): RemovedSavedRoute? {
        var removed: RemovedSavedRoute? = null
        mutate { list ->
            val index = list.indexOfFirst { it.id == id }
            if (index >= 0) removed = RemovedSavedRoute(list[index], index)
            list.filterNot { it.id == id }
        }
        return removed
    }

    /** 지운 자리에 되살린다. 그사이 같은 경로를 다시 저장했으면 그대로 두고, 10개가 찼으면 되살리지 않는다. */
    override suspend fun restore(removed: RemovedSavedRoute) {
        mutate { list ->
            val route = removed.route
            if (list.any { it.id == route.id || it.matches(route.draft()) }) list
            else {
                if (list.size >= MAX_ROUTES) throw SavedRouteLimitException()
                list.toMutableList().apply { add(removed.index.coerceIn(0, size), route) }
            }
        }
    }

    private fun SavedRoute.draft() = SavedRouteDraft(name, origin, destination, mode, goal)
    private fun cleanName(name: String) = name.replace(Regex("\\s+"), " ").trim().take(MAX_NAME)

    private suspend fun mutate(transform: (List<SavedRoute>) -> List<SavedRoute>) {
        store.edit { prefs -> prefs[KEY] = json.encodeToString(transform(decode(prefs))) }
    }

    private fun decode(prefs: Preferences): List<SavedRoute> = runCatching {
        json.parseToJsonElement(prefs[KEY] ?: "[]").jsonArray.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(SavedRoute.serializer(), element) }.getOrNull()?.takeIf {
                it.id.isNotBlank() && it.name.isNotBlank() && it.destination.valid() && it.origin?.valid() != false
            }
        }.distinctBy { it.id }.take(MAX_ROUTES)
    }.getOrDefault(emptyList())

    companion object {
        const val MAX_ROUTES = 10
        const val MAX_NAME = 30
        private val KEY = stringPreferencesKey("saved_routes_json")
    }
}
