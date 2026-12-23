package net.paigu.chahua.data

/** 聊天图片与视频缓存上限（用户输入单位 MB）的默认值、范围与换算。 */
object CacheLimits {
    const val MIN_MB = 10
    const val MAX_MB = 10_240
    const val DEFAULT_CHAT_IMAGE_MB = 256
    const val DEFAULT_VIDEO_MB = 512
    const val DEFAULT_VOICE_MB = 100

    private const val BYTES_PER_MB = 1024L * 1024L

    fun normalizeMb(value: Int): Int = value.coerceIn(MIN_MB, MAX_MB)

    /** 数字输入框的校验：只接受范围内的整数 MB。 */
    fun parseMb(text: String): Int? =
        text.trim().toIntOrNull()?.takeIf { it in MIN_MB..MAX_MB }

    fun bytesFromMb(value: Int): Long = value.toLong() * BYTES_PER_MB
}
