package net.paigu.chahua.ui.media

import org.junit.Assert.assertEquals
import org.junit.Test

/** 保存到相册 / 下载目录时的 MIME 与文件名处理。 */
class MediaFileNamingTest {

    @Test
    fun `generic kind gets image mime from filename instead of hardcoded jpeg`() {
        assertEquals(
            "image/png",
            galleryMimeType("image", "photo.png", "https://cdn.example.com/abc", false),
        )
        assertEquals(
            "image/gif",
            galleryMimeType("image", "anim.GIF", "https://cdn.example.com/abc", false),
        )
        assertEquals(
            "image/webp",
            galleryMimeType("image", "sticker.webp", "https://cdn.example.com/abc", false),
        )
        assertEquals(
            "video/quicktime",
            galleryMimeType("video", "clip.mov", "https://cdn.example.com/abc", true),
        )
    }

    @Test
    fun `mime falls back to url extension`() {
        assertEquals(
            "image/avif",
            galleryMimeType("image", "", "https://cdn.example.com/a/b/pic.avif?x=1", false),
        )
        assertEquals(
            "video/webm",
            galleryMimeType("video", null, "https://cdn.example.com/clip.webm", true),
        )
    }

    @Test
    fun `precise kind mime wins and image defaults stay unchanged`() {
        assertEquals(
            "image/png",
            galleryMimeType("image/png", "photo.jpg", "https://cdn.example.com/photo.jpg", false),
        )
        assertEquals(
            "image/jpeg",
            galleryMimeType("image", "photo", "https://cdn.example.com/photo", false),
        )
        assertEquals(
            "video/mp4",
            galleryMimeType("video", "clip", "https://cdn.example.com/clip", true),
        )
    }

    @Test
    fun `gallery name uses matching source extension`() {
        assertEquals(
            "photo.png",
            galleryDisplayName("https://cdn.example.com/abc", "photo.png", false, "image/png"),
        )
        assertEquals(
            "clip.mov",
            galleryDisplayName("https://cdn.example.com/abc", "clip.mov", true, "video/quicktime"),
        )
        assertEquals(
            "foo.jpeg",
            galleryDisplayName("https://cdn.example.com/abc", "foo.jpeg", false, "image/jpeg"),
        )
    }

    @Test
    fun `gallery name replaces mismatched or missing extension`() {
        assertEquals(
            "photo.png",
            galleryDisplayName("https://cdn.example.com/abc", "photo.jpg", false, "image/png"),
        )
        assertEquals(
            "photo.gif",
            galleryDisplayName("https://cdn.example.com/photo.gif", "photo", false, "image/gif"),
        )
        assertEquals(
            "image_1234.jpg",
            galleryDisplayName("https://cdn.example.com/", null, false, "image/jpeg", 1234L),
        )
        assertEquals(
            "video_5678.webm",
            galleryDisplayName("https://cdn.example.com/", "", true, "video/webm", 5678L),
        )
    }

    @Test
    fun `gallery name strips paths and illegal characters`() {
        assertEquals(
            "my_photo.png",
            galleryDisplayName("https://cdn.example.com/abc", "my photo?.png", false, "image/png"),
        )
        assertEquals(
            "vacation.jpg",
            galleryDisplayName(
                "https://cdn.example.com/abc",
                "C:\\Users\\me\\vacation.jpg",
                false,
                "image/jpeg",
            ),
        )
    }

    @Test
    fun `long gallery name is truncated without losing extension`() {
        val name = galleryDisplayName(
            url = "https://cdn.example.com/abc",
            fileName = "a".repeat(200) + ".png",
            isVideo = false,
            mime = "image/png",
        )

        assertEquals(80 + ".png".length, name.length)
        assertEquals(true, name.endsWith(".png"))
    }

    @Test
    fun `download file mime falls back from generic kind to extension`() {
        assertEquals("application/pdf", downloadMimeType("file", "report.pdf", "https://x/abc"))
        assertEquals(
            "application/zip",
            downloadMimeType("file", "", "https://x/files/archive.zip?x=1"),
        )
        assertEquals(
            "application/octet-stream",
            downloadMimeType("file", null, "https://x/download"),
        )
        assertEquals(
            "application/pdf",
            downloadMimeType("application/pdf", null, "https://x/download"),
        )
    }

    @Test
    fun `numbered filename keeps extension`() {
        assertEquals("photo.png", numberedFileName("photo.png", 0))
        assertEquals("photo(1).png", numberedFileName("photo.png", 1))
        assertEquals("archive.tar(2).gz", numberedFileName("archive.tar.gz", 2))
        assertEquals("noext(1)", numberedFileName("noext", 1))
    }
}
