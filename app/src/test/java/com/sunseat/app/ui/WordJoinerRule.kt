package com.sunseat.app.ui

import com.sunseat.app.ui.components.WORD_JOINER
import com.sunseat.app.ui.components.WordJoiner
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * 어절 줄바꿈의 Android 13 이하 대체 경로(#284, docs/DESIGN.md 4.4)를 [enabled]로 고정하고, 테스트가 끝나면 기기 판단으로 되돌린다.
 * Robolectric(sdk 36)은 기본으로 Android 14 이상 경로(`WordBreak.Phrase`)를 탄다. 참이면 화면 글에 단어 결합 문자를 넣고 어절 단위를 뺀다.
 */
class WordJoinerRule(private val enabled: Boolean) : TestWatcher() {
    override fun starting(description: Description) { WordJoiner.forced = enabled }
    override fun finished(description: Description) { WordJoiner.forced = null }
}

/** 줄바꿈 테스트가 두 경로(기본 = 거짓, 대체 = 참)를 모두 돌게 하는 매개변수. */
val wordJoinerPaths: List<Array<Any>> = listOf(arrayOf(false), arrayOf(true))

/** 화면 글(대체 경로면 단어 결합 문자가 든 글)에서 단어 결합 문자를 뺀 글. 낭독 글·원문과 견줄 때 쓴다. */
fun String.withoutWordJoiners(): String = replace(WORD_JOINER.toString(), "")
