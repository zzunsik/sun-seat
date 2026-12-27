package com.sunseat.app.ui.theme

import android.app.Application
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 어절 줄바꿈 값은 `Type.kt` 한 곳에만 둔다(#284, docs/DESIGN.md 4.4).
 * 다른 파일이 어절 단위(`WordBreak.Phrase`)를 직접 주면 Android 13 이하 대체 경로가 그 글을 놓친다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class WordBreakRuleSourceTest {
    @Test fun phraseWordBreakIsWrittenOnlyInTypeKt() {
        val root = File("src/main/java")
        val sources = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("소스를 찾지 못함: ${root.absolutePath}", sources.size > 10)
        val typeKt = sources.single { it.invariantSeparatorsPath.endsWith("com/sunseat/app/ui/theme/Type.kt") }
        assertTrue("Type.kt에 어절 규칙이 없음", PhraseWordBreak.containsMatchIn(code(typeKt)))
        val outside = sources.filter { it != typeKt && PhraseWordBreak.containsMatchIn(code(it)) }
            .map { it.relativeTo(root).invariantSeparatorsPath }
        assertEquals("Type.kt 밖에서 WordBreak.Phrase를 쓰는 파일(Type.kt의 어절 규칙을 쓴다)", emptyList<String>(), outside)
    }

    /** 모으기 전 네 곳(차량 패널·새 버전 대화상자·저장한 경로·출발 시각 칩)이 쓰던 값과 같아야 줄이 바뀌지 않는다. */
    @Test fun normalByWordsKeepsTheValuesTheScreensUsedBefore() {
        val style = TextStyle().normalByWords().textStyle(joiner = false)
        assertEquals(LineBreak(LineBreak.Strategy.HighQuality, LineBreak.Strictness.Normal, LineBreak.WordBreak.Phrase), style.lineBreak)
        assertEquals(LocaleList("ko-KR"), style.localeList)
    }

    private companion object {
        val PhraseWordBreak = Regex("""WordBreak\s*\.\s*(Companion\s*\.\s*)?Phrase""")
        val Comments = Regex("""/\*.*?\*/|//[^\n]*""", RegexOption.DOT_MATCHES_ALL)

        /** 주석은 뺀다. 주석에서 값 이름을 설명하는 것은 괜찮다. */
        fun code(file: File): String = file.readText().replace(Comments, "")
    }
}
