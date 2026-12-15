package com.sunseat.app.ui.components

import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import com.sunseat.app.BuildConfig
import com.sunseat.app.ui.theme.WordStyle

/** 단어 결합 문자(U+2060). 글자 사이에 두면 그 사이에서 줄을 바꾸지 않는다. 폭이 없고 보이지 않는다. */
internal const val WORD_JOINER = '⁠'

/**
 * 어절(띄어쓰기로 나눈 덩어리) 안 글자 사이에 단어 결합 문자([WORD_JOINER])를 넣어, 줄이 띄어쓰기 사이에서만 바뀌게 한다.
 * 한 어절이 줄보다 길면 텍스트 엔진이 어절 안에서라도 끊으므로 잘리지 않는다. 줄바꿈 문자는 어절 경계로 둔다(앞뒤에 넣지 않는다).
 * 이음 공백(U+00A0)은 어절 안 글자로 본다("모형 2번"처럼 한 덩어리로 둔 글은 그대로 한 덩어리다).
 * 공유 카드(#223, 모든 버전)와 Android 13 이하의 어절 규칙 화면 글(#284, [WordText])이 이 함수 하나를 쓴다. docs/DESIGN.md 4.4
 */
fun keepWords(text: String): String = text.split('\n').joinToString("\n") { line ->
    line.split(' ').joinToString(" ") { word -> word.codePoints().toArray().joinToString(WORD_JOINER.toString()) { String(Character.toChars(it)) } }
}

/**
 * Android 13(API 33) 이하 대체 경로를 쓸지(#284, docs/DESIGN.md 4.4). 어절 단위 줄바꿈(`WordBreak.Phrase` + `ko-KR`)은
 * Android 14 이상에서만 지켜지므로, 13 이하에서는 화면 글에 단어 결합 문자를 넣는다([keepWords]). 낭독 글은 원문이다.
 *
 * 확인용 강제 켜기: debug 빌드는 시스템 속성 `debug.sunseat.wordjoiner`가 `1`이면 Android 14 이상에서도 대체 경로를 쓴다
 * (`adb shell setprop debug.sunseat.wordjoiner 1` 뒤 앱을 완전히 다시 시작. 프로세스에서 처음 그릴 때 한 번만 읽는다).
 * release 빌드는 이 속성을 읽지 않는다. 테스트는 [forced]로 켜고 끈다. docs/device-smoke.md "어절 대체 경로 강제 켜기"
 */
object WordJoiner {
    /** 테스트용 강제 값. null이면 기기(버전·debug 속성)를 따른다. */
    @VisibleForTesting
    @Volatile
    internal var forced: Boolean? = null

    private val platform: Boolean by lazy {
        wordJoinerNeeded(Build.VERSION.SDK_INT, BuildConfig.DEBUG, ::systemProperty).also {
            // debug 빌드만 남긴다: 강제 켜기를 확인할 때 `adb logcat -s SunSeatWordJoiner`로 본다.
            if (BuildConfig.DEBUG) Log.i("SunSeatWordJoiner", "enabled=$it sdk=${Build.VERSION.SDK_INT}")
        }
    }

    /** 지금 대체 경로를 쓰는지. */
    val enabled: Boolean get() = forced ?: platform
}

/** debug 빌드에서 대체 경로를 강제로 켜는 시스템 속성 이름. */
const val WORD_JOINER_PROPERTY = "debug.sunseat.wordjoiner"

/**
 * [sdk]가 Android 13(API 33) 이하이면 대체 경로를 쓴다. [debug] 빌드에서만 [property]로 읽은 [WORD_JOINER_PROPERTY]가 `1`이면 14 이상에서도 쓴다.
 * release([debug] 거짓)에서는 속성을 읽지도 않는다.
 */
internal fun wordJoinerNeeded(sdk: Int, debug: Boolean, property: (String) -> String?): Boolean =
    sdk <= Build.VERSION_CODES.TIRAMISU || (debug && property(WORD_JOINER_PROPERTY)?.trim() == "1")

/** 시스템 속성 값(`getprop`). 읽지 못하면 null. debug 빌드에서 프로세스마다 한 번만 부른다. */
private fun systemProperty(name: String): String? = try {
    val process = ProcessBuilder("getprop", name).redirectErrorStream(true).start()
    process.inputStream.bufferedReader().use { it.readText() }.also { process.waitFor() }
} catch (_: Exception) {
    null
}

/**
 * 어절 규칙([WordStyle])을 쓰는 글의 공통 부품(#284). 글 변환과 스타일을 함께 적용한다.
 * 대체 경로([WordJoiner])면 화면에 그리는 글에만 단어 결합 문자를 넣고, 낭독 글(semantics `text`)은 원문 [text]로 둔다
 * (`onNodeWithText(원문)`으로 찾힌다). Android 14 이상은 원문을 어절 단위 줄바꿈으로 그린다. docs/DESIGN.md 4.4
 */
@Composable
fun WordText(
    text: String,
    modifier: Modifier = Modifier,
    style: WordStyle,
    color: Color = Color.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val joiner = WordJoiner.enabled
    val shown = remember(text, joiner) { if (joiner) keepWords(text) else text }
    Text(
        shown,
        if (shown == text) modifier else modifier.semantics { this.text = AnnotatedString(text) },
        color = color,
        overflow = overflow,
        maxLines = maxLines,
        onTextLayout = onTextLayout,
        style = style.textStyle(joiner),
    )
}

/**
 * [WordText]가 그릴 글과 같은 글·스타일로 잰다(#284). 줄 수·나눔 판단(축약 여정 바, [ReflowRow])이 그리는 글과 어긋나지 않는다.
 * 대체 경로면 잰 배치의 글(`layoutInput.text`)에 단어 결합 문자가 들어 있다. 낭독 글로 쓰지 않는다.
 */
fun TextMeasurer.measureWords(
    text: String,
    style: WordStyle,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    constraints: Constraints = Constraints(),
): TextLayoutResult {
    val joiner = WordJoiner.enabled
    return measure(if (joiner) keepWords(text) else text, style.textStyle(joiner), overflow, softWrap, maxLines, constraints = constraints)
}
