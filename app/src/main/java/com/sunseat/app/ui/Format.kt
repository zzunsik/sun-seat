package com.sunseat.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.sunseat.app.R
import java.text.NumberFormat
import java.time.Duration
import java.util.Locale

/**
 * 화면에 보이는 분: 초는 버리고, [zeroOk]가 아니면 1분 미만도 1분이다. [formatDuration]이 이 값을 글로 바꾼다.
 * 보이는 시간끼리 견줄 때("가장 빠름")도 이 값을 써서 글과 판단이 어긋나지 않게 한다(#354).
 */
fun shownMinutes(d: Duration, zeroOk: Boolean = false): Long = d.toMinutes().coerceAtLeast(if (zeroOk) 0 else 1)

fun formatDuration(context: Context, d: Duration, zeroOk: Boolean = false): String {
    val total = shownMinutes(d, zeroOk)
    val h = total / 60
    val m = total % 60
    return when {
        h == 0L -> context.getString(R.string.common_minutes, m)
        m == 0L -> context.getString(R.string.common_hours, h)
        else -> context.getString(R.string.common_hours_minutes, h, m)
    }
}
@Composable fun formatDuration(d: Duration, zeroOk: Boolean = false): String = formatDuration(LocalContext.current, d, zeroOk)
fun formatWon(context: Context, won: Int): String = context.getString(R.string.common_won, NumberFormat.getNumberInstance(Locale.KOREA).format(won))
@Composable fun formatWon(won: Int): String = formatWon(LocalContext.current, won)
