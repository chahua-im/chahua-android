package net.paigu.chahua.ui.share

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 分享入口的解析规则：SEND / SEND_MULTIPLE / ClipData / 「打开方式」的 data URI。
 *
 * 真实分享面板会给 ClipData 授权，但文件管理器、QQ 的文件详情这类场景更常见的是
 * `ACTION_VIEW` + `content://`，URI 只放在 `intent.data` 上——那条路径必须也能收。
 */
@RunWith(AndroidJUnit4::class)
class ShareIntentsTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val first = Uri.parse("content://media/external/file/1")
    private val second = Uri.parse("content://media/external/file/2")

    @Test
    fun sendWithOneStream() {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, first)

        val payload = ShareIntents.readPayload(context, intent)

        assertEquals(listOf(first), payload.uris)
    }

    @Test
    fun sendMultipleWithSeveralStreams() {
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("application/pdf")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(first, second))

        val payload = ShareIntents.readPayload(context, intent)

        assertEquals(listOf(first, second), payload.uris)
    }

    @Test
    fun clipDataOnlyShareStillWorks() {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .apply {
                clipData = ClipData.newRawUri("shared", first)
            }

        val payload = ShareIntents.readPayload(context, intent)

        assertEquals(listOf(first), payload.uris)
    }

    @Test
    fun viewWithContentDataIsTreatedAsAttachment() {
        // 「打开方式」场景：action 是 VIEW，URI 在 data 上，没有 EXTRA_STREAM。
        // 注意必须用 setDataAndType：单独 setType 会把 data 清空。
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(first, "image/png")

        val payload = ShareIntents.readPayload(context, intent)

        assertEquals(listOf(first), payload.uris)
    }

    @Test
    fun textShareDoesNotPickUpDataUriAsAttachment() {
        val intent = Intent(Intent.ACTION_SEND)
            .setDataAndType(first, "text/plain")
            .putExtra(Intent.EXTRA_TEXT, "https://chahua.app/m/abc")

        val payload = ShareIntents.readPayload(context, intent)

        assertEquals(emptyList<Uri>(), payload.uris)
        assertNull(payload.subject)
    }

    @Test
    fun duplicatesAreRemoved() {
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("image/png")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(first, first, second))

        val payload = ShareIntents.readPayload(context, intent)

        assertEquals(listOf(first, second), payload.uris)
    }
}
