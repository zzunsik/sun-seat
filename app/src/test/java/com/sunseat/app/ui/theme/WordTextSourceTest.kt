package com.sunseat.app.ui.theme

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 어절 규칙을 쓰는 글은 글 변환과 스타일이 함께 가는 공통 부품으로만 그리고 잰다(#284, docs/DESIGN.md 4.4).
 * - 어절 규칙 스타일([WordStyle])은 `TextStyle`이 아니라서 `Text`·`TextMeasurer.measure`에 바로 넘기면 컴파일되지 않는다.
 * - 그 스타일을 `TextStyle`로 꺼내는 길(`textStyle(`)은 `WordText.kt`(그리기 `WordText`·재기 `measureWords`)에만 둔다.
 *   다른 파일이 꺼내 `Text`에 넘기면 Android 13 이하에서 글 변환(단어 결합 문자)이 빠진다.
 * - 단어 결합 문자와 글 변환(`keepWords`)은 공통 부품과 공유 카드에만 둔다(낭독 글에 섞이지 않게).
 */
class WordTextSourceTest {
    private val root = File("src/main/java")
    private val sources by lazy {
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList().also {
            assertTrue("소스를 찾지 못함: ${root.absolutePath}", it.size > 10)
        }
    }

    private fun usersOf(pattern: Regex): List<String> =
        sources.filter { pattern.containsMatchIn(code(it)) }.map { it.relativeTo(root).invariantSeparatorsPath }.sorted()

    @Test fun onlyTheSharedPartsTurnWordStylesIntoTextStyles() {
        assertEquals(
            "어절 규칙 스타일을 TextStyle로 꺼내는 파일(WordText·measureWords를 쓴다)",
            listOf("com/sunseat/app/ui/components/WordText.kt", "com/sunseat/app/ui/theme/Type.kt"),
            usersOf(Regex("""\btextStyle\s*\(""")),
        )
    }

    @Test fun wordStylesAreUsedOnlyWithTheSharedParts() {
        // 어절 규칙 스타일을 만드는 파일은 모두 공통 부품(WordText·measureWords·SectionCard의 titleStyle·ReflowRow의 headlines)을 쓴다.
        val styleUsers = usersOf(Regex("""\b(headingByWords|ellipsizedByWords|bodyByWords|normalByWords)\s*\(\s*\)"""))
            .filterNot { it.endsWith("ui/theme/Type.kt") }
        assertTrue("어절 규칙을 쓰는 화면이 없음", styleUsers.size >= 10)
        val sharedParts = Regex("""\b(WordText|measureWords|SectionCard|ReflowRow)\s*\(""")
        val withoutSharedParts = styleUsers.filterNot { path -> sharedParts.containsMatchIn(code(File(root, path))) }
        assertEquals("어절 규칙 스타일을 만들지만 공통 부품으로 그리지 않는 파일", emptyList<String>(), withoutSharedParts)
    }

    @Test fun wordJoinersAndTheTransformLiveOnlyInTheSharedPartAndTheShareCard() {
        val allowed = listOf("com/sunseat/app/ui/components/WordText.kt", "com/sunseat/app/ui/result/ShareCard.kt")
        assertEquals("단어 결합 문자를 쓰는 파일", listOf("com/sunseat/app/ui/components/WordText.kt"), usersOf(Regex("""\\u2060|\u2060""")))
        val transformUsers = usersOf(Regex("""\bkeepWords\s*\("""))
        assertEquals("글 변환(keepWords)을 쓰는 파일", allowed, transformUsers)
    }

    private companion object {
        val Comments = Regex("""/\*.*?\*/|//[^\n]*""", RegexOption.DOT_MATCHES_ALL)

        /** 주석은 뺀다. 주석에서 값 이름을 설명하는 것은 괜찮다. */
        fun code(file: File): String = file.readText().replace(Comments, "")
    }
}
