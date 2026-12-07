package com.sunseat.app.ui.theme

import androidx.compose.material3.Typography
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
 * 제목(결과 결론 문장·카드 제목) 줄바꿈: 균형 줄바꿈(`LineBreak.Heading`) + 어절 단위(`WordBreak.Phrase`) + 글 언어 `ko-KR`.
 * 언어를 주지 않으면 어절 줄바꿈이 적용되지 않고 "왼 / 쪽에"처럼 음절에서 꺾인다. 한 어절이 줄보다 길면 어절 안에서라도 끊어 잘리지 않는다.
 * docs/DESIGN.md 4.4 (#233)
 */
fun TextStyle.headingByWords(): TextStyle =
    copy(lineBreak = LineBreak.Heading.copy(wordBreak = LineBreak.WordBreak.Phrase), localeList = LocaleList("ko-KR"))
