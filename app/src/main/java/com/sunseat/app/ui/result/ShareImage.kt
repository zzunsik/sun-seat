package com.sunseat.app.ui.result

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.core.content.FileProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** 공유 이미지 카드 파일이 놓이는 앱 캐시 하위 폴더. `res/xml/share_paths.xml`의 cache-path와 같아야 한다. */
internal const val SHARE_DIR = "shared"

/** 공유 이미지 카드 파일 이름. 공유할 때마다 덮어써 캐시에 한 장만 남긴다. */
internal const val SHARE_FILE = "sun-seat-share.png"

/** 화면 밖 카드가 그려지기를 기다리는 최대 시간. 넘기면 글만 공유한다. */
private const val CAPTURE_TIMEOUT_MS = 2_000L

/** 공유 이미지 FileProvider 권한 이름. 매니페스트의 `${applicationId}.share`와 같다. */
internal fun shareAuthority(context: Context): String = context.packageName + ".share"

/**
 * [content]를 화면에 보이지 않게 그려 그림으로 떠서 [onCaptured]에 넘긴다(#223 공유 카드).
 * 부모에게는 크기 0으로 알려 화면 배치를 바꾸지 않고, 내용은 제약 없이 자기 크기로 배치한다.
 * 그린 것은 레이어에만 기록하고 화면에는 그리지 않으며, 낭독 트리에서도 뺀다.
 * 그림을 뜨지 못하면(크기 0, 레이어 오류) null을 넘긴다. 호출한 쪽은 글만 공유한다.
 */
@Composable
internal fun OffscreenCapture(onCaptured: (ImageBitmap?) -> Unit, content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer()
    val recorded = remember { CompletableDeferred<Unit>() }
    val callback by rememberUpdatedState(onCaptured)
    Box(
        Modifier
            .clearAndSetSemantics {}
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints())
                layout(0, 0) { placeable.place(0, 0) }
            }
            .drawWithContent {
                // 레이어에 기록만 하고 화면에는 그리지 않는다(drawLayer 호출 없음).
                layer.record { this@drawWithContent.drawContent() }
                recorded.complete(Unit)
            },
    ) { content() }
    LaunchedEffect(Unit) {
        // 내용이 레이어에 처음 기록된 뒤에 뜬다. 끝내 그려지지 않으면 그림 없이(글만) 공유한다.
        val bitmap = withTimeoutOrNull(CAPTURE_TIMEOUT_MS) { recorded.await() }?.let {
            runCatching { if (layer.size.width > 0 && layer.size.height > 0) layer.toImageBitmap() else null }.getOrNull()
        }
        callback(bitmap)
    }
}

/** 공유 카드 그림을 앱 캐시에 PNG로 쓰고 다른 앱이 읽을 content:// 주소를 돌려준다. 저장소 권한이 필요 없다. */
internal fun saveShareImage(context: Context, bitmap: Bitmap): Uri {
    val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
    val file = File(dir, SHARE_FILE)
    // 하드웨어 비트맵(Picture에서 뜬 그림)은 바로 압축하지 못할 수 있어 일반 비트맵으로 옮긴다.
    val source = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
    file.outputStream().use { check(source.compress(Bitmap.CompressFormat.PNG, 100, it)) { "PNG 저장 실패" } }
    return FileProvider.getUriForFile(context, shareAuthority(context), file)
}

/**
 * 공유 인텐트(선택 창으로 감싼 `ACTION_SEND`). [image]가 있으면 이미지와 글을 함께 보낸다(`EXTRA_STREAM` + `EXTRA_TEXT`).
 * 받는 앱이 이미지를 읽을 수 있게 ClipData와 읽기 권한 플래그를 붙인다(선택 창이 고른 앱까지 권한을 넘긴다).
 * 이미지를 받지 않는 앱은 글만 읽는다. [image]가 없으면(그림을 뜨지 못함) 지금처럼 글만 보낸다.
 */
internal fun shareIntent(text: String, image: Uri?, chooserTitle: String): Intent {
    val send = Intent(Intent.ACTION_SEND).apply {
        putExtra(Intent.EXTRA_TEXT, text)
        if (image != null) {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, image)
            clipData = ClipData.newRawUri(chooserTitle, image)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            type = "text/plain"
        }
    }
    return Intent.createChooser(send, chooserTitle)
}
