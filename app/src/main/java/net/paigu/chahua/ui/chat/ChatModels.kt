package net.paigu.chahua.ui.chat

import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.LinkPreviewDto
import net.paigu.chahua.data.models.MemberSummaryDto
import net.paigu.chahua.data.models.PinDto
import net.paigu.chahua.data.models.StickerDetailResponse
import net.paigu.chahua.data.models.StickerPackDetailResponse
import net.paigu.chahua.data.models.StickerPackOrderItemDto
import net.paigu.chahua.data.models.StickerPackSummaryDto
import net.paigu.chahua.data.models.StickerSummaryDto

/** 输入框中待发送的附件草稿。 */
data class DraftAttachment(
    val uriString: String,
    val mimeType: String,
    val fileName: String,
    val kind: String, // image | video | file
    val compressVideo: Boolean = false,
)

/**
 * 待发送消息的本地展示模型：由待发队列的记录投影而来。
 *
 * [state] / [uploadProgress] / [error] 用于气泡上的状态图标、进度环与重试入口。
 */
data class PendingMessage(
    val clientGeneratedId: String,
    val text: String?,
    val attachmentLocalUri: String?,
    val createdAt: String,
    val replyToId: String?,
    val attachmentKind: String = "image",
    /** 一条消息中合并发送的附件数量（本地预展示用）。 */
    val attachmentCount: Int = 1,
    val sticker: StickerSummaryDto? = null,
    /** 待发队列的阶段（queued / uploading / sending / failed）。 */
    val state: String = "queued",
    /** 附件上传进度 0..1；null 表示没有可展示的进度。 */
    val uploadProgress: Float? = null,
    /** 失败原因；非空时气泡显示重试按钮。 */
    val error: String? = null,
) {
    val failed: Boolean get() = state == "failed"

    val uploading: Boolean get() = state == "uploading"
}

sealed interface ChatItem {
    val sortKey: String

    data class Server(val message: MessageDto) : ChatItem {
        override val sortKey: String get() = message.createdAt ?: message.id
    }

    data class Pending(val pending: PendingMessage) : ChatItem {
        override val sortKey: String get() = pending.createdAt
    }
}

/**
 * 一次尚未提交的转发（数据层的 [net.paigu.chahua.data.models.PendingForward] 在这里重新导出，
 * 方便 UI 直接引用）。
 */
typealias PendingForward = net.paigu.chahua.data.models.PendingForward

data class ChatUiState(
    val loading: Boolean = false,
    val loadingOlder: Boolean = false,
    val error: String? = null,
    val replyTarget: MessageDto? = null,
    val threadMode: Boolean = false,
    val threadReplyCount: Long = 0,
    val title: String = "",
    val scrollToMessageId: String? = null,
    /**
     * 进入会话后还有一次「定位到未读位置」没完成。
     *
     * 定位目标要等 [resolveInitialScrollTarget] 拉完未读页才确定，这段空窗期里
     * 首屏消息会不断变化；如果照常吸底，会把用户直接带到最新消息处，
     * 随后的定位看起来就像没生效。
     */
    val initialScrollPending: Boolean = false,
    val myRole: String? = null,
    val isDm: Boolean = false,
    val peer: MemberSummaryDto? = null,
    val pins: List<PinDto> = emptyList(),
    /** 多选模式。 */
    val selectionMode: Boolean = false,
    /** 多选模式下已选中的消息 ID。 */
    val selectedIds: Set<String> = emptySet(),
    /** 转发目标选择器是否打开。 */
    val forwardPickerOpen: Boolean = false,
    /** 转发需要用户确认的占位替换原因；非 null 时弹确认框。 */
    val forwardPlaceholderConfirm: String? = null,
    /** 草稿中已取到的链接预览，key 为 URL。 */
    val linkPreviews: Map<String, LinkPreviewDto> = emptyMap(),
    /** 用户主动关闭预览的链接。 */
    val disabledLinkPreviews: Set<String> = emptySet(),
    /** 一次性提示（成功类），展示后清空。 */
    val notice: String? = null,
    /** 未读分隔线画在这条消息之前；进入会话时按已读位置取一次，之后固定不动。 */
    val unreadDividerBeforeId: String? = null,
    /** 当前窗口之外还有更新的消息（`newerCursor` 非空）。 */
    val hasNewer: Boolean = false,
    val loadingNewer: Boolean = false,
    /** 刚跳到 / 深链打开的消息：短暂高亮提示位置。 */
    val highlightMessageId: String? = null,
    /** 群级发言权限；DM 为 unrestricted。 */
    val speakingMode: String = net.paigu.chahua.data.models.SpeakingMode.UNRESTRICTED,
    /** 本人的个人发言限制（管理员恒为 unrestricted）。 */
    val mySpeakingMode: String = net.paigu.chahua.data.models.SpeakingMode.UNRESTRICTED,
    /** 群级与个人限制合并后的有效模式。 */
    val effectiveSpeakingMode: String = net.paigu.chahua.data.models.SpeakingMode.UNRESTRICTED,
    /** 本人能否看到成员变动消息（群策略 × 个人偏好，服务端算好）。 */
    val canViewMembershipMessages: Boolean = true,
) {
    /**
     * 当前输入框是否被发言权限挡住。
     *
     * 话题内回复属于 `ThreadReply`，只有「禁止发言」才拦；主聊天消息在
     * `threadsOnly` 及以上都会被拦。
     */
    val speakingBlocked: Boolean
        get() = if (threadMode) {
            effectiveSpeakingMode == net.paigu.chahua.data.models.SpeakingMode.READ_ONLY
        } else {
            effectiveSpeakingMode != net.paigu.chahua.data.models.SpeakingMode.UNRESTRICTED
        }
}

data class StickerPanelUiState(
    val favorites: List<StickerSummaryDto> = emptyList(),
    val packs: List<StickerPackSummaryDto> = emptyList(),
    val details: Map<String, StickerPackDetailResponse> = emptyMap(),
    val selectedPackId: String? = null,
    val loadingPacks: Boolean = false,
    val loadingPackId: String? = null,
    val error: String? = null,
)

/**
 * 收藏 / 取消收藏一张贴纸后，同步更新表情面板状态：
 * - 收藏时向“收藏”列表补充贴纸（已在列表中则不重复）；
 * - 取消收藏时从“收藏”列表移除；
 * - 各已加载表情包详情中的同款贴纸同步刷新收藏标记。
 */
internal fun applyStickerFavoriteToPanel(
    panel: StickerPanelUiState,
    stickerId: String,
    sticker: StickerSummaryDto?,
    favorite: Boolean,
): StickerPanelUiState {
    val favorites = if (favorite) {
        if (panel.favorites.any { it.id == stickerId }) {
            panel.favorites
        } else {
            panel.favorites + listOfNotNull(sticker)
        }
    } else {
        panel.favorites.filterNot { it.id == stickerId }
    }
    return panel.copy(
        favorites = favorites,
        details = panel.details.mapValues { (_, detail) ->
            detail.copy(
                stickers = detail.stickers.map {
                    if (it.id == stickerId) it.copy(isFavorited = favorite) else it
                },
            )
        },
    )
}

/** 聊天内贴纸预览弹窗状态。 */
data class StickerPreviewUiState(
    val stickerId: String? = null,
    val loading: Boolean = false,
    val detail: StickerDetailResponse? = null,
    val error: String? = null,
    val busyFavorite: Boolean = false,
    val busySubscribe: Boolean = false,
    val subscribed: Boolean = false,
)

/**
 * 合并服务端消息与本地待发送消息：
 * - 已被服务端确认（clientGeneratedId 已存在）的待发送项移除；
 * - 已删除消息不展示；
 * - 按时间排序。
 */
internal fun mergeChatItems(
    serverList: List<MessageDto>,
    pendingList: List<PendingMessage>,
): List<ChatItem> {
    val serverCgids = serverList.mapTo(HashSet()) { it.clientGeneratedId }
    val pending = pendingList.filterNot { it.clientGeneratedId in serverCgids }
    return (serverList.filterNot { it.isDeleted }.map { ChatItem.Server(it) as ChatItem } +
        pending.map { ChatItem.Pending(it) as ChatItem })
        .sortedBy { it.sortKey }
}

/** 按服务端记录的最后使用时间排序贴纸包（未记录的最后使用时间视为最旧）。 */
internal fun sortPacksByOrder(
    packs: List<StickerPackSummaryDto>,
    order: List<StickerPackOrderItemDto>,
): List<StickerPackSummaryDto> {
    val usedAt = order.associate { it.stickerPackId to it.lastUsedOn }
    return packs.sortedWith(
        compareByDescending<StickerPackSummaryDto> { usedAt[it.id] ?: Long.MIN_VALUE }
            .thenBy { it.name },
    )
}
