package net.paigu.chahua.ui.media

import java.util.Locale

/**
 * 保存到相册 / 下载目录时用到的 MIME 与文件名处理。
 *
 * 附件里的 `kind` 只有 `image` / `video` / `file` 这类大类，并不是 MIME；文件名则通常是
 * 用户上传时的原始名字，可能是 png、gif、webp、heic、mov 等。部分 ROM 的 MediaStore
 * 对 `DISPLAY_NAME` 的扩展名和 `MIME_TYPE` 是否一致有校验：一律写死 `image/jpeg`
 * 会让非 jpg 图片在 insert 时直接返回 null。
 */

private const val DEFAULT_IMAGE_MIME = "image/jpeg"
private const val DEFAULT_VIDEO_MIME = "video/mp4"
private const val DEFAULT_DOWNLOAD_MIME = "application/octet-stream"
private const val MAX_GALLERY_STEM_LENGTH = 80

private val MIME_BY_EXTENSION = mapOf(
    // 图片
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "jfif" to "image/jpeg",
    "png" to "image/png",
    "apng" to "image/apng",
    "gif" to "image/gif",
    "webp" to "image/webp",
    "bmp" to "image/bmp",
    "heic" to "image/heic",
    "heif" to "image/heif",
    "avif" to "image/avif",
    "svg" to "image/svg+xml",
    // 视频
    "mp4" to "video/mp4",
    "m4v" to "video/mp4",
    "mov" to "video/quicktime",
    "webm" to "video/webm",
    "mkv" to "video/x-matroska",
    "3gp" to "video/3gpp",
    "avi" to "video/x-msvideo",
    // 聊天分享的普通文件
    "pdf" to "application/pdf",
    "zip" to "application/zip",
    "txt" to "text/plain",
    "json" to "application/json",
    "doc" to "application/msword",
    "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "xls" to "application/vnd.ms-excel",
    "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "ppt" to "application/vnd.ms-powerpoint",
    "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "mp3" to "audio/mpeg",
    "m4a" to "audio/mp4",
    "wav" to "audio/wav",
    "ogg" to "audio/ogg",
)

private val EXTENSION_BY_MIME = mapOf(
    "image/jpeg" to ".jpg",
    "image/png" to ".png",
    "image/apng" to ".apng",
    "image/gif" to ".gif",
    "image/webp" to ".webp",
    "image/bmp" to ".bmp",
    "image/heic" to ".heic",
    "image/heif" to ".heif",
    "image/avif" to ".avif",
    "image/svg+xml" to ".svg",
    "video/mp4" to ".mp4",
    "video/quicktime" to ".mov",
    "video/webm" to ".webm",
    "video/x-matroska" to ".mkv",
    "video/3gpp" to ".3gp",
    "video/x-msvideo" to ".avi",
)

internal fun normalizeMimeType(mime: String): String {
    val bare = mime.substringBefore(';').trim().lowercase(Locale.ROOT)
    return when (bare) {
        "image/jpg", "image/pjpeg" -> "image/jpeg"
        "image/x-png" -> "image/png"
        else -> bare
    }
}

/** 文件名最后一个扩展名；要求是 1~8 位纯 ASCII 字母数字。 */
internal fun extensionOf(name: String?): String? {
    val value = name?.trim().orEmpty()
    val dot = value.lastIndexOf('.')
    if (dot <= 0 || dot == value.lastIndex) return null
    val extension = value.substring(dot + 1)
    if (extension.length !in 1..8) return null
    if (!extension.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }) return null
    return extension
}

internal fun mimeTypeForFileName(name: String?): String? {
    val extension = extensionOf(name) ?: return null
    return MIME_BY_EXTENSION[extension.lowercase(Locale.ROOT)]
}

internal fun fileNameFromUrl(url: String): String? =
    url.substringBefore('#')
        .substringBefore('?')
        .substringAfterLast('/')
        .takeIf { it.isNotBlank() }

/**
 * 图片 / 视频保存到相册时的 MIME：具体 MIME > 文件名扩展名 > URL 扩展名 > 默认值。
 *
 * `kind` 是 `image` / `video` 这种大类时不能直接当 MIME，必须从文件名或 URL 推断，
 * 否则 png / gif / webp 等会带着 `image/jpeg` 和原扩展名进入 MediaStore。
 */
internal fun galleryMimeType(
    kind: String,
    fileName: String?,
    url: String,
    isVideo: Boolean,
): String {
    val family = if (isVideo) "video/" else "image/"
    val kindMime = normalizeMimeType(kind)
    if (kindMime.startsWith(family) && kindMime.length > family.length && !kindMime.contains('*')) {
        return kindMime
    }
    val fromName = mimeTypeForFileName(fileName)
        ?: mimeTypeForFileName(fileNameFromUrl(url))
    if (fromName != null && fromName.startsWith(family)) return fromName
    return if (isVideo) DEFAULT_VIDEO_MIME else DEFAULT_IMAGE_MIME
}

/** 普通文件下载的 MIME：`kind` 为 `file` 时退回到文件名 / URL 的扩展名。 */
internal fun downloadMimeType(kindOrMime: String, fileName: String?, url: String): String {
    val value = normalizeMimeType(kindOrMime)
    if (value.contains('/') && !value.contains('*')) return value
    return mimeTypeForFileName(fileName)
        ?: mimeTypeForFileName(fileNameFromUrl(url))
        ?: DEFAULT_DOWNLOAD_MIME
}

internal fun galleryExtensionForMime(mime: String): String {
    val normalized = normalizeMimeType(mime)
    return EXTENSION_BY_MIME[normalized] ?: if (normalized.startsWith("video/")) ".mp4" else ".jpg"
}

/**
 * 生成相册 / 影片的最终显示名：保留原始文件名，但清洗非法字符、限制长度，
 * 并保证扩展名与 [mime] 一致（不匹配时改用该 MIME 的扩展名）。
 */
internal fun galleryDisplayName(
    url: String,
    fileName: String?,
    isVideo: Boolean,
    mime: String,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    val normalizedMime = normalizeMimeType(mime)
    val fallbackStem = if (isVideo) "video_$nowMillis" else "image_$nowMillis"
    val rawName = fileName
        ?.trim()
        ?.substringAfterLast('/')
        ?.substringAfterLast('\\')
        ?.takeIf { it.isNotBlank() }
        ?: fileNameFromUrl(url)
        ?: fallbackStem
    val rawExtension = extensionOf(rawName)
    val extension = if (
        rawExtension != null &&
        mimeTypeForFileName(rawName) == normalizedMime
    ) {
        ".${rawExtension.lowercase(Locale.ROOT)}"
    } else {
        galleryExtensionForMime(normalizedMime)
    }
    val rawStem = if (rawExtension != null) {
        rawName.dropLast(rawExtension.length + 1)
    } else {
        rawName
    }
    val stem = sanitizeFileStem(rawStem)
        .take(MAX_GALLERY_STEM_LENGTH)
        .trim('_', '.')
    return "${stem.ifBlank { fallbackStem }}$extension"
}

private fun sanitizeFileStem(raw: String): String =
    raw.map { ch ->
        if (ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '-') ch else '_'
    }.joinToString("")

/** 同名时生成 `name(1).ext` 形式；沿用旧存储去重命名风格。 */
internal fun numberedFileName(name: String, index: Int): String {
    if (index <= 0) return name
    val dot = name.lastIndexOf('.')
    val stem = if (dot > 0) name.substring(0, dot) else name
    val extension = if (dot > 0) name.substring(dot) else ""
    return "$stem($index)$extension"
}
