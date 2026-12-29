package com.sunseat.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** 그린 글의 실제 배치. 낭독 글이 원문([text]) 그대로인지도 함께 본다(대체 경로의 단어 결합 문자가 섞이지 않는다). */
fun SemanticsNodeInteraction.wordLayout(text: String): TextLayoutResult {
    val node = fetchSemanticsNode()
    assertEquals("spoken text is the original", listOf(text), node.config[SemanticsProperties.Text].map { it.text })
    val layouts = mutableListOf<TextLayoutResult>()
    node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
    val layout = layouts.single()
    assertEquals("the whole height of '$text' is drawn", layout.size.height.toFloat(), node.boundsInRoot.height, 1f)
    return layout
}

/** 줄마다 그린 글(단어 결합 문자는 뺀다). */
fun TextLayoutResult.shownLines(): List<String> =
    (0 until lineCount).map { layoutInput.text.text.substring(getLineStart(it), getLineEnd(it)).withoutWordJoiners().trim() }

/** 글이 끝까지 보인다: 말줄임·높이 잘림이 없고 줄이 폭 안에 있다. */
fun TextLayoutResult.assertShownInFull(what: String) {
    val last = lineCount - 1
    assertFalse("$what: not ellipsized ${shownLines()}", isLineEllipsized(last))
    assertEquals("$what: shown to the end", layoutInput.text.text.length, getLineEnd(last))
    assertFalse("$what: not cut in height", didOverflowHeight)
    for (line in 0 until lineCount) assertTrue("$what: line $line stays inside the width", getLineRight(line) <= size.width + 0.5f)
}

/** 줄이 바뀌는 자리가 모두 띄어쓰기(또는 줄바꿈 문자)이고 글이 끝까지 보인다. */
fun TextLayoutResult.assertBreaksOnlyBetweenWords(what: String) {
    val shown = layoutInput.text.text
    for (line in 0 until lineCount - 1) {
        val end = getLineEnd(line)
        assertTrue("$what: breaks inside a word at line $line: ${shownLines()}", shown[end - 1].isWhitespace() || shown[end].isWhitespace())
    }
    assertShownInFull(what)
}
