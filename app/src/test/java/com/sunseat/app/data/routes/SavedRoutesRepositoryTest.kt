package com.sunseat.app.data.routes

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 자주 가는 경로 저장소(#222): 추가·중복·10개 제한·삭제 되돌리기·이름 변경·현재 위치 출발. 장소는 지어낸 이름·좌표다. */
class SavedRoutesRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun store(file: File, scope: CoroutineScope) = PreferenceDataStoreFactory.create(storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file.absolutePath.toPath() }, scope = scope)
    private fun repository(scope: CoroutineScope, name: String = "routes") = DataStoreSavedRoutesRepository(store(File(temporary.root, "$name.preferences_pb"), scope), scope)
    private fun place(index: Int) = SavedPlace("견본 장소 $index", 37.0 + index / 100.0, 127.0)
    private fun draft(from: Int?, to: Int, mode: TravelMode = TravelMode.TRANSIT, goal: SunGoal = SunGoal.AVOID, name: String = "경로 $to") =
        SavedRouteDraft(name, from?.let(::place), place(to), mode, goal)

    @Test fun addsNewestFirstWithoutDepartureTime() = runTest {
        val repository = repository(backgroundScope)
        val first = repository.save(draft(1, 2)) as SaveRouteResult.Saved
        val second = repository.save(draft(3, 4, TravelMode.CAR, SunGoal.SEEK)) as SaveRouteResult.Saved
        val list = repository.routes.first { it.size == 2 }
        assertEquals(listOf(second.route.id, first.route.id), list.map { it.id })
        assertEquals(TravelMode.CAR, list[0].mode)
        assertEquals(SunGoal.SEEK, list[0].goal)
        assertEquals(place(3), list[0].origin)
        assertEquals(place(4), list[0].destination)
    }

    @Test fun duplicateRouteIsNotAddedAgainButDifferentModeOrGoalIs() = runTest {
        val repository = repository(backgroundScope)
        val saved = repository.save(draft(1, 2, name = "출근")) as SaveRouteResult.Saved
        val again = repository.save(draft(1, 2, name = "다른 이름"))
        assertEquals(SaveRouteResult.AlreadySaved(saved.route), again)
        repository.save(draft(1, 2, mode = TravelMode.TAXI))
        repository.save(draft(1, 2, goal = SunGoal.SEEK))
        repository.save(draft(2, 1))
        val list = repository.routes.first { it.size == 4 }
        assertEquals(1, list.count { it.name == "출근" })
        assertTrue(list.none { it.name == "다른 이름" })
    }

    @Test fun limitIsTenAndAFullListStillReportsDuplicates() = runTest {
        val repository = repository(backgroundScope)
        repeat(DataStoreSavedRoutesRepository.MAX_ROUTES) { repository.save(draft(0, it + 1)) }
        try { repository.save(draft(0, 99)); fail("10개를 넘겨 저장했다") } catch (_: SavedRouteLimitException) { }
        assertTrue(repository.save(draft(0, 1)) is SaveRouteResult.AlreadySaved)
        assertEquals(10, repository.routes.first { it.size == 10 }.size)
    }

    @Test fun removeThenUndoRestoresSamePositionAndId() = runTest {
        val repository = repository(backgroundScope)
        listOf(1, 2, 3).forEach { repository.save(draft(0, it)) }
        val before = repository.routes.first { it.size == 3 }
        val removed = repository.remove(before[1].id)!!
        assertEquals(1, removed.index)
        repository.routes.first { it.size == 2 }
        repository.restore(removed)
        assertEquals(before, repository.routes.first { it.size == 3 })
        assertNull(repository.remove("없는 경로"))
    }

    @Test fun undoIsSkippedForDuplicateAndRejectedWhenFull() = runTest {
        val repository = repository(backgroundScope)
        repository.save(draft(0, 1))
        val removed = repository.remove(repository.routes.first { it.size == 1 }.single().id)!!
        // 지운 뒤 같은 경로를 다시 저장했으면 되살리지 않는다(중복 없음).
        repository.save(draft(0, 1, name = "다시 저장"))
        repository.restore(removed)
        assertEquals(listOf("다시 저장"), repository.routes.first { it.size == 1 }.map { it.name })
        val other = repository.remove(repository.routes.value.single().id)!!
        repeat(DataStoreSavedRoutesRepository.MAX_ROUTES) { repository.save(draft(5, it + 10)) }
        repository.routes.first { it.size == 10 }
        try { repository.restore(other); fail("10개가 찬 뒤에 되살렸다") } catch (_: SavedRouteLimitException) { }
    }

    @Test fun renameTrimsLimitsLengthAndIgnoresBlank() = runTest {
        val repository = repository(backgroundScope)
        val id = (repository.save(draft(1, 2)) as SaveRouteResult.Saved).route.id
        repository.rename(id, "  출근   길  ")
        assertEquals("출근 길", repository.routes.first { it.single().name == "출근 길" }.single().name)
        repository.rename(id, "   ")
        assertEquals("출근 길", repository.routes.first().single().name)
        repository.rename(id, "가".repeat(40))
        assertEquals(DataStoreSavedRoutesRepository.MAX_NAME, repository.routes.first { it.single().name.startsWith("가") }.single().name.length)
    }

    @Test fun currentLocationOriginIsStoredWithoutCoordinatesAndSurvivesReopen() = runTest {
        val file = File(temporary.root, "reopen.preferences_pb")
        val dispatcher = StandardTestDispatcher(testScheduler)
        val firstScope = CoroutineScope(SupervisorJob() + dispatcher)
        val first = DataStoreSavedRoutesRepository(store(file, firstScope), firstScope)
        val saved = (first.save(draft(null, 2, name = "현재 위치 → 견본 장소 2")) as SaveRouteResult.Saved).route
        assertTrue(saved.fromCurrentLocation)
        // 현재 위치 출발은 고정 출발과 다른 경로다.
        assertTrue(first.save(draft(1, 2)) is SaveRouteResult.Saved)
        assertTrue(first.save(draft(null, 2)) is SaveRouteResult.AlreadySaved)
        first.routes.first { it.size == 2 }
        firstScope.coroutineContext[Job]!!.cancelAndJoin()

        val secondScope = CoroutineScope(SupervisorJob() + dispatcher)
        val reopened = DataStoreSavedRoutesRepository(store(file, secondScope), secondScope)
        val restored = reopened.routes.first { it.size == 2 }.first { it.id == saved.id }
        assertNull(restored.origin)
        assertTrue(restored.fromCurrentLocation)
        assertEquals(place(2), restored.destination)
        secondScope.coroutineContext[Job]!!.cancelAndJoin()
    }

    @Test fun invalidDraftsAreRejected() = runTest {
        val repository = repository(backgroundScope)
        listOf(
            draft(1, 1),
            draft(1, 2, name = "  "),
            SavedRouteDraft("이상한 좌표", place(1), SavedPlace("견본", 91.0, 127.0), TravelMode.TRANSIT, SunGoal.AVOID),
        ).forEach { invalid ->
            try { repository.save(invalid); fail("잘못된 경로를 저장했다: $invalid") } catch (_: IllegalArgumentException) { }
        }
    }
}
