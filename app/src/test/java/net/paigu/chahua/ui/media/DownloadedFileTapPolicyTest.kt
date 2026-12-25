package net.paigu.chahua.ui.media

import net.paigu.chahua.data.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadedFileTapPolicyTest {

    @Test
    fun `completed file with local record opens without downloading`() {
        assertEquals(
            DownloadedFileTapAction.OPEN_LOCAL,
            decideDownloadedFileTap(DownloadStatus.COMPLETED, hasLocalRecord = true),
        )
    }

    @Test
    fun `completed legacy file without record is resolved locally first`() {
        assertEquals(
            DownloadedFileTapAction.RESOLVE_LOCAL,
            decideDownloadedFileTap(DownloadStatus.COMPLETED, hasLocalRecord = false),
        )
    }

    @Test
    fun `existing local record still opens when history task failed or was cleared`() {
        assertEquals(
            DownloadedFileTapAction.OPEN_LOCAL,
            decideDownloadedFileTap(DownloadStatus.FAILED, hasLocalRecord = true),
        )
        assertEquals(
            DownloadedFileTapAction.OPEN_LOCAL,
            decideDownloadedFileTap(null, hasLocalRecord = true),
        )
    }

    @Test
    fun `active download ignores taps even when an older local file exists`() {
        assertEquals(
            DownloadedFileTapAction.IGNORE_RUNNING,
            decideDownloadedFileTap(DownloadStatus.RUNNING, hasLocalRecord = true),
        )
    }

    @Test
    fun `missing failed canceled or absent files start download`() {
        listOf(
            DownloadStatus.FAILED,
            DownloadStatus.CANCELED,
            DownloadStatus.MISSING,
            null,
        ).forEach { status ->
            assertEquals(
                DownloadedFileTapAction.START_DOWNLOAD,
                decideDownloadedFileTap(status, hasLocalRecord = false),
            )
        }
    }
}
