package com.sunseat.app.ui.result

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 공유 인텐트에 이미지 카드와 글이 함께 들어가는지, 카드 파일이 앱 캐시에서 FileProvider로 넘어가는지(#223). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class ShareIntentTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val text = "서울역 → 광화문 (11/16 09:00 출발)\n— 햇빛 좌석"

    private fun Intent.target(): Intent {
        val target = IntentCompat.getParcelableExtra(this, Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(target)
        return target!!
    }

    @Test fun imageAndTextGoTogetherWithReadGrant() {
        val image = Uri.parse("content://${shareAuthority(context)}/shared/$SHARE_FILE")
        val chooser = shareIntent(text, image, "자리 추천 공유")

        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.target()
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        assertEquals(image, IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(text, send.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(image, send.clipData?.getItemAt(0)?.uri)
        // 선택 창이 고른 앱까지 읽기 권한을 넘기도록 선택 창에도 ClipData와 권한 플래그가 실린다.
        assertEquals(image, chooser.clipData?.getItemAt(0)?.uri)
        assertTrue(chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertFalse("쓰기 권한은 넘기지 않는다", send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
    }

    @Test fun withoutImageOnlyTextIsShared() {
        val send = shareIntent(text, null, "자리 추천 공유").target()
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals(text, send.getStringExtra(Intent.EXTRA_TEXT))
        assertNull(IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        assertNull(send.clipData)
    }

    @Test fun cardIsWrittenToAppCacheAndServedByFileProvider() {
        val bitmap = Bitmap.createBitmap(36, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val uri = saveShareImage(context, bitmap)

        assertEquals("content", uri.scheme)
        assertEquals("${context.packageName}.share", uri.authority)
        val file = File(File(context.cacheDir, SHARE_DIR), SHARE_FILE)
        assertTrue(file.isFile && file.length() > 0)
        // 다른 앱이 받는 주소로 같은 PNG를 읽을 수 있다.
        val decoded = context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
        assertEquals(36, decoded.width)
        assertEquals(20, decoded.height)
        assertEquals("image/png", context.contentResolver.getType(uri))

        // 다시 공유하면 같은 파일을 덮어써 캐시에 한 장만 남긴다.
        saveShareImage(context, bitmap)
        assertEquals(listOf(SHARE_FILE), File(context.cacheDir, SHARE_DIR).list()!!.toList())
    }
}
