package net.paigu.chahua.ui.chat.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.paigu.chahua.data.models.AttachmentDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 相册格子的真实布局与手势用例。
 *
 * 图片 URL 留空，避免测试依赖网络加载；[MediaAlbumGrid] 的格子尺寸、下标回调和
 * 长按入口不依赖封面是否加载完成，因此可以直接在设备上量真实像素位置。
 */
@RunWith(AndroidJUnit4::class)
class MediaAlbumGridTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun image(index: Int, width: Int? = 800, height: Int? = 1000) = AttachmentDto(
        id = "photo-$index",
        url = "",
        kind = "image",
        fileName = "photo-$index.jpg",
        width = width,
        height = height,
    )

    private fun boundsOf(index: Int): Rect =
        composeRule.onNodeWithContentDescription("photo-$index.jpg")
            .fetchSemanticsNode()
            .boundsInRoot

    private fun assertClose(message: String, expected: Float, actual: Float, tolerance: Float = 2f) {
        assertTrue("$message: expected $expected, actual $actual", kotlin.math.abs(expected - actual) <= tolerance)
    }

    @Test
    fun sixPortraitPhotosUseTwoColumnsThreeRowsAtFourToFive() {
        val attachments = (0 until 6).map { image(it) }
        composeRule.setContent {
            Box(modifier = Modifier.width(280.dp)) {
                MediaAlbumGrid(attachments = attachments, onClick = { _, _ -> }, onLongClick = {})
            }
        }

        composeRule.onAllNodes(hasClickAction()).assertCountEquals(6)
        val cells = (0 until 6).map(::boundsOf)

        // 两列三行：0/1 同排，2/3 同排，4/5 同排。
        assertClose("first row top", cells[0].top, cells[1].top)
        assertClose("first row bottom", cells[0].bottom, cells[1].bottom)
        assertTrue("second column is to the right", cells[1].left > cells[0].right)
        assertClose("column width", cells[0].width, cells[1].width)
        assertTrue("second row is below the first", cells[2].top > cells[0].bottom)
        assertTrue("third row is below the second", cells[4].top > cells[2].bottom)
        assertClose("third row top", cells[4].top, cells[5].top)

        // 不再是 1:1 方格，而是截图里的 4:5 竖格。
        assertClose("portrait cell ratio", 4f / 5f, cells[0].width / cells[0].height, 0.03f)

        // 相册吃满 280dp，不应被旧的 260dp 上限截断。
        val expectedWidth = with(composeRule.density) { 280.dp.toPx() }
        assertClose("album width", expectedWidth, cells[1].right - cells[0].left, 3f)
    }

    @Test
    fun fivePortraitPhotosFillBothRowsWithoutPlaceholderCells() {
        val attachments = (0 until 5).map { image(it) }
        composeRule.setContent {
            Box(modifier = Modifier.width(280.dp)) {
                MediaAlbumGrid(attachments = attachments, onClick = { _, _ -> }, onLongClick = {})
            }
        }

        composeRule.onAllNodes(hasClickAction()).assertCountEquals(5)
        val cells = (0 until 5).map(::boundsOf)

        // 2 + 3：最后一行的第三格一直铺到右边框，而不是在右侧留空盒。
        assertTrue("first row has wider cells", cells[0].width > cells[2].width)
        assertClose("top row right edge", cells[1].right, cells[4].right, 3f)
        assertClose("bottom row columns align", cells[2].top, cells[3].top)
        assertClose("bottom row third cell top", cells[2].top, cells[4].top)
        assertTrue("bottom row spans all three columns", cells[4].left > cells[3].right)
    }

    @Test
    fun threePhotosUseOneLargeLeftAndTwoStackedRight() {
        val attachments = (0 until 3).map { image(it) }
        composeRule.setContent {
            Box(modifier = Modifier.width(280.dp)) {
                MediaAlbumGrid(attachments = attachments, onClick = { _, _ -> }, onLongClick = {})
            }
        }

        val cells = (0 until 3).map(::boundsOf)

        assertTrue("large left cell is wider", cells[0].width > cells[1].width)
        assertTrue("large left cell spans both right cells", cells[0].height > cells[1].height * 1.8f)
        assertClose("left and top right share a top", cells[0].top, cells[1].top)
        assertClose("left and bottom right share a bottom", cells[0].bottom, cells[2].bottom)
        assertClose("right column lefts align", cells[1].left, cells[2].left)
        assertTrue("right cells stack vertically", cells[2].top > cells[1].bottom)
        val gap = with(composeRule.density) { 2.dp.toPx() }
        assertClose(
            "left column height covers both right cells and gutter",
            cells[0].height,
            cells[1].height + cells[2].height + gap,
            tolerance = 3f,
        )
    }

    @Test
    fun extraPhotosShowPlusNCountAndKeepOriginalViewerIndex() {
        var clickedIndex = -1
        var longPresses = 0
        val attachments = (0 until 12).map { image(it) }
        composeRule.setContent {
            Box(modifier = Modifier.width(280.dp)) {
                MediaAlbumGrid(
                    attachments = attachments,
                    onClick = { index, _ -> clickedIndex = index },
                    onLongClick = { longPresses++ },
                )
            }
        }

        composeRule.onAllNodes(hasClickAction()).assertCountEquals(MAX_ALBUM_CELLS)
        composeRule.onNodeWithText("+3").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("photo-8.jpg").performClick()
        composeRule.runOnIdle { assertEquals(8, clickedIndex) }

        composeRule.onNodeWithContentDescription("photo-3.jpg")
            .performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.runOnIdle { assertEquals(1, longPresses) }
    }

    @Test
    fun missingDimensionsAreRecoveredFromLoadedImageSize() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "album-fallback.png")
        val bitmap = Bitmap.createBitmap(80, 100, Bitmap.Config.ARGB_8888)
        FileOutputStream(file).use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        bitmap.recycle()
        val url = Uri.fromFile(file).toString()
        val attachments = (0 until 6).map {
            image(it, width = null, height = null).copy(url = url)
        }
        composeRule.setContent {
            Box(modifier = Modifier.width(280.dp)) {
                MediaAlbumGrid(attachments = attachments, onClick = { _, _ -> }, onLongClick = {})
            }
        }

        // 缺宽高时先按方格 3×2 占位；图片解码成功后按实测 4:5 重排为 2×3。
        composeRule.waitUntil(timeoutMillis = 10_000) {
            val first = boundsOf(0)
            val third = boundsOf(2)
            third.top > first.bottom
        }
        val cells = (0 until 6).map(::boundsOf)
        assertClose("measured portrait cell ratio", 4f / 5f, cells[0].width / cells[0].height, 0.03f)
        assertClose("measured layout uses two columns", cells[0].top, cells[1].top)
        assertTrue("third cell starts the second row", cells[2].top > cells[0].bottom)
        file.delete()
    }
}
