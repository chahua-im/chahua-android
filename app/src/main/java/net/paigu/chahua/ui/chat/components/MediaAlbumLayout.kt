package net.paigu.chahua.ui.chat.components

import net.paigu.chahua.data.models.AttachmentDto

/** 相册最多展示的格子数：超出部分用「+N」表示。 */
internal const val MAX_ALBUM_CELLS = 9

/** 竖图为主的相册统一使用 4:5 的格子，和 TG 的六图竖图效果一致。 */
internal const val PORTRAIT_ALBUM_CELL_ASPECT = 4f / 5f

/** 非竖图为主的相册使用方格。 */
internal const val SQUARE_ALBUM_CELL_ASPECT = 1f

private const val MIN_ALBUM_ASPECT_RATIO = 0.6f
private const val MAX_ALBUM_ASPECT_RATIO = 1.8f

/**
 * 一组媒体在聊天气泡里的排版计划。
 *
 * [rows] 里是相册原始顺序的格子下标；[isFeatured] 为 true 时是三图的
 * 「左边一大格 + 右边上下两小格」布局，此时 [rows] 只用来描述顺序。
 */
internal data class MediaAlbumPlan(
    val rows: List<List<Int>>,
    val portraitHeavy: Boolean,
    val isFeatured: Boolean = false,
) {
    val visibleCount: Int get() = rows.sumOf { it.size }

    /** 相册内普通格子的统一宽高比（宽 / 高）。 */
    val cellAspectRatio: Float
        get() = if (portraitHeavy) {
            PORTRAIT_ALBUM_CELL_ASPECT
        } else {
            SQUARE_ALBUM_CELL_ASPECT
        }
}

/**
 * 根据前 [MAX_ALBUM_CELLS] 张媒体的宽高比生成固定排版。
 *
 * 规则故意保持确定性，不依赖实测文字宽度：
 * - 2 张一行两格，4 张 2×2；
 * - 3 张走「一大两小」特色布局；
 * - 5～8 张按竖图 / 非竖图选 2/3 列的满行组合；
 * - 9 张固定 3×3；每行只放实际格子，不补空位。
 *
 * [ratios] 中的 null 或非法值不参与竖图投票，按 `1:1` 视觉占位；竖图判断使用
 * 已知比例的中位数，只有中位数严格小于 1 才走竖图布局。
 */
internal fun planMediaAlbum(ratios: List<Float?>): MediaAlbumPlan {
    require(ratios.size <= MAX_ALBUM_CELLS) {
        "album plan accepts at most $MAX_ALBUM_CELLS visible cells: ${ratios.size}"
    }
    val knownRatios = ratios.mapNotNull { ratio ->
        ratio?.takeIf { it.isFinite() && it > 0f }
    }
    val portraitHeavy = medianOf(knownRatios)?.let { it < 1f } == true
    val rowSizes = when (ratios.size) {
        0 -> emptyList()
        1 -> listOf(1)
        2 -> listOf(2)
        3 -> listOf(1, 2)
        4 -> listOf(2, 2)
        5 -> if (portraitHeavy) listOf(2, 3) else listOf(3, 2)
        6 -> if (portraitHeavy) listOf(2, 2, 2) else listOf(3, 3)
        7 -> if (portraitHeavy) listOf(2, 2, 3) else listOf(3, 2, 2)
        8 -> if (portraitHeavy) listOf(2, 3, 3) else listOf(3, 3, 2)
        else -> listOf(3, 3, 3)
    }
    var nextIndex = 0
    val rows = rowSizes.map { size ->
        List(size) { nextIndex++ }
    }
    return MediaAlbumPlan(
        rows = rows,
        portraitHeavy = portraitHeavy,
        isFeatured = ratios.size == 3,
    )
}

/** 附件声明的宽高比；缺少或非法宽高返回 null。比例会限制在可排版区间。 */
internal fun AttachmentDto.albumAspectRatio(): Float? = albumAspectRatio(width, height)

/** 实测图片 / 视频封面得到的宽高比，使用与附件声明相同的归一化规则。 */
internal fun albumAspectRatio(width: Int?, height: Int?): Float? {
    if (width == null || height == null || width <= 0 || height <= 0) return null
    return (width.toFloat() / height.toFloat())
        .coerceIn(MIN_ALBUM_ASPECT_RATIO, MAX_ALBUM_ASPECT_RATIO)
}

private fun medianOf(values: List<Float>): Float? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) {
        sorted[mid]
    } else {
        (sorted[mid - 1] + sorted[mid]) / 2f
    }
}
