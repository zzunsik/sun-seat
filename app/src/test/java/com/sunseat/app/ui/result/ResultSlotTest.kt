package com.sunseat.app.ui.result

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 결과 ViewModel 자리(#273): 지금 키의 ViewModel 하나만 남기고, 앞 키의 것은 새 키가 화면에 반영되면 정리한다. */
class ResultSlotTest {
    private class Probe : ViewModel() {
        var cleared = false
        init { addCloseable { cleared = true } }
    }

    private val factory = viewModelFactory { initializer { Probe() } }

    private fun ResultSlot.probe(key: String): Probe = ViewModelProvider.create(owner(key), factory)[Probe::class]

    @Test fun sameKeyKeepsTheViewModel() {
        val slot = ResultSlot()
        val first = slot.probe("a:0")
        // 화면 회전·재구성처럼 같은 키로 다시 물으면 같은 ViewModel을 그대로 준다.
        assertSame(first, slot.probe("a:0"))
        assertFalse(first.cleared)
    }

    @Test fun newKeyClearsThePreviousViewModelOnceShown() {
        val slot = ResultSlot()
        val created = mutableListOf<Probe>()
        listOf("a:0", "a:1", "a:2", "a:3").forEach { key ->
            val probe = slot.probe(key)
            // 새 키의 ViewModel을 만드는 동안에는 앞 키의 것을 남겨 둔다(화면에 반영되기 전).
            created.lastOrNull()?.let { assertFalse(it.cleared) }
            created += probe
            slot.keepOnly(key)
        }
        // 출발 시각을 세 번 바꾸면 앞 셋은 정리되고 마지막 하나만 남는다.
        assertEquals(listOf(true, true, true, false), created.map { it.cleared })
        assertNotSame(created[2], created[3])
        assertSame(created[3], slot.probe("a:3"))
    }

    @Test fun keepingTheSameKeyClearsNothing() {
        val slot = ResultSlot()
        val current = slot.probe("a:0")
        // 회전·재구성 뒤 같은 키로 다시 반영돼도 지금 ViewModel은 남는다.
        slot.keepOnly("a:0")
        assertFalse(current.cleared)
        assertSame(current, slot.probe("a:0"))
    }

    @Test fun clearingTheEntryClearsTheCurrentViewModel() {
        val entry = ViewModelStore()
        val owner = object : ViewModelStoreOwner { override val viewModelStore = entry }
        val slot = ViewModelProvider.create(owner, viewModelFactory { initializer { ResultSlot() } })[ResultSlot::class]
        val current = slot.probe("a:0")
        // 결과 화면을 떠나 내비게이션 항목이 정리되면 지금 ViewModel도 함께 정리된다.
        entry.clear()
        assertTrue(current.cleared)
    }
}
