package com.sunseat.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sunseat.app.R

private fun pretendard(weight: Int) = Font(
    resId = R.font.pretendard_variable,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Pretendard 가변 글꼴. docs/DESIGN.md 3 */
val Pretendard = FontFamily(
    pretendard(400),
    pretendard(500),
    pretendard(600),
    pretendard(700),
    pretendard(800),
)

private fun style(size: Int, line: Int, weight: Int, tracking: Double = 0.0) = TextStyle(
    fontFamily = Pretendard,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = FontWeight(weight),
    letterSpacing = tracking.em,
    fontFeatureSettings = "tnum",
)

internal val SunSeatTypography = Typography(
    displayLarge = style(48, 56, 800, -0.02),
    displayMedium = style(42, 50, 800, -0.02),
    displaySmall = style(36, 44, 800, -0.02),
    headlineLarge = style(32, 40, 800, -0.02),
    headlineMedium = style(28, 36, 800, -0.02),
    headlineSmall = style(24, 32, 700, -0.01),
    titleLarge = style(20, 28, 700, -0.01),
    titleMedium = style(17, 24, 700),
    titleSmall = style(15, 22, 600),
    bodyLarge = style(16, 24, 400),
    bodyMedium = style(15, 22, 400),
    bodySmall = style(13, 18, 400),
    labelLarge = style(16, 20, 700),
    labelMedium = style(13, 16, 600),
    labelSmall = style(12, 16, 500),
)

/**
 * 어절 단위 줄바꿈: 어절 단위(`WordBreak.Phrase`) + 글 언어 `ko-KR`. 줄을 채우는 방식만 [lineBreak]로 고른다.
 * 언어를 주지 않으면 어절 줄바꿈이 적용되지 않고 "왼 / 쪽에"처럼 음절에서 꺾인다. 한 어절이 줄보다 길면 어절 안에서라도 끊어 잘리지 않는다.
 * docs/DESIGN.md 4.4 (#233)
 */
private fun TextStyle.byWords(lineBreak: LineBreak): TextStyle =
    copy(lineBreak = lineBreak.copy(wordBreak = LineBreak.WordBreak.Phrase), localeList = LocaleList("ko-KR"))

/**
 * 어절 규칙을 붙인 글 스타일(#284). `TextStyle`이 아니라서 `Text`에 바로 넘길 수 없고, 글 변환과 함께 가는
 * [com.sunseat.app.ui.components.WordText](그리기)·[com.sunseat.app.ui.components.measureWords](재기)로만 쓴다.
 * - Android 14 이상: 어절 단위(`Phrase`) + `ko-KR`([byWords]). 글은 원문 그대로다.
 * - Android 13 이하(대체 경로, [com.sunseat.app.ui.components.WordJoiner]): 이 버전들은 `Phrase`를 무시하므로 어절 단위를 빼고
 *   (`WordBreak.Default`, 줄 채우는 방식·엄격도·`ko-KR`은 같다) 화면 글의 어절 안 글자 사이에 단어 결합 문자를 넣어 어절을 지킨다.
 * docs/DESIGN.md 4.4 (#249, #284)
 */
@Immutable
class WordStyle internal constructor(private val base: TextStyle, private val lineBreak: LineBreak) {
    /** 그릴 때·잴 때 쓰는 스타일. [joiner]면 대체 경로다. 그리기·재기 부품만 부른다(`WordTextSourceTest`). */
    internal fun textStyle(joiner: Boolean): TextStyle =
        if (joiner) base.copy(lineBreak = lineBreak.copy(wordBreak = LineBreak.WordBreak.Default), localeList = LocaleList("ko-KR"))
        else base.byWords(lineBreak)

    override fun equals(other: Any?): Boolean = other is WordStyle && base == other.base && lineBreak == other.lineBreak
    override fun hashCode(): Int = 31 * base.hashCode() + lineBreak.hashCode()
}

/** 제목(결과 결론 문장·카드 제목) 줄바꿈: 균형 줄바꿈(`LineBreak.Heading`) + 어절 단위([byWords]). docs/DESIGN.md 4.4 (#233) */
fun TextStyle.headingByWords(): WordStyle = WordStyle(this, LineBreak.Heading)

/**
 * 줄 수를 제한하고 말줄임하는 글(축약 여정 바의 "출발 → 도착") 줄바꿈: 앞줄부터 채우는 줄바꿈(`LineBreak.Simple`) + 어절 단위([byWords]).
 * 균형 줄바꿈은 잘리기 전의 모든 줄을 고르게 맞추므로, 2줄에서 자르면 첫 줄이 덜 차고 보이는 이름이 줄어든다.
 * 줄 수를 제한하지 않는 글인 축약 여정 바의 조건 줄("대중교통 · 22:30 출발 · 22:52 도착")도 이 줄바꿈을 쓴다. 이 줄은 말줄임하지 않고 다음 줄로 넘긴다.
 * docs/DESIGN.md 4.4 (#242)
 */
fun TextStyle.ellipsizedByWords(): WordStyle = WordStyle(this, LineBreak.Simple)

/** 카드 설명 글(본문) 줄바꿈: 문단 줄바꿈(`LineBreak.Paragraph`) + 어절 단위([byWords]). docs/DESIGN.md 4.4 (#243) */
fun TextStyle.bodyByWords(): WordStyle = WordStyle(this, LineBreak.Paragraph)

/**
 * 문단 줄바꿈의 엄격도만 보통(`Strictness.Normal`)으로 둔 어절 단위 줄바꿈([byWords]).
 * 차량 패널(#161), 새 버전 대화상자·새 기능 안내(#260), 저장한 경로(#222), 출발 시각 칩이 쓴다.
 * 이 글들은 처음부터 엄격도 보통으로 그려 왔으므로 [bodyByWords](엄격)로 바꾸면 줄이 달라질 수 있어 그대로 둔다.
 * 어절 줄바꿈 값은 이 파일에만 둔다(`WordBreakRuleSourceTest`). docs/DESIGN.md 4.4 (#284)
 */
fun TextStyle.normalByWords(): WordStyle = WordStyle(this, LineBreak.Paragraph.copy(strictness = LineBreak.Strictness.Normal))
