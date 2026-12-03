package net.paigu.chahua.data.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 阶段 3 新增的服务端设置 DTO。
 *
 * 字段真值源（后端）：
 * - 隐私：`backend/src/dto/friends.rs`（`/friends/me/presence-settings`、
 *   `/friends/me/read-receipt-settings`、`/friends/me/privacy-exceptions`）；
 * - 拉黑：`backend/src/dto/blocks.rs`；
 * - 通知：`backend/src/dto/users.rs`（`/users/me/notification-settings`）、
 *   `backend/src/dto/groups.rs`（`/users/me/notification-exceptions`）；
 * - 聊天偏好：`backend/src/dto/users.rs`（`/users/me/chat-settings`）；
 * - 贴纸发现：`backend/src/dto/stickers.rs`（`/stickers/packs`）。
 *
 * 所有枚举都以服务端序列化后的字符串保存（`lowercase` / `camelCase` / `snake_case`），
 * 客户端只用常量比较，避免旧客户端遇到未知值时反序列化失败。
 */

// ---- 在线状态 / 已读回执（全局策略）----

/** `GET/PUT /friends/me/presence-settings`；visibility: everyone | friends | nobody。 */
@Serializable
data class PresenceSettingsResponse(
    val visibility: String = "everyone",
    val exceptionCount: Long = 0,
)

@Serializable
data class UpdatePresenceSettingsBody(
    val visibility: String,
)

/** `GET/PUT /friends/me/read-receipt-settings`；visibility: friends | nobody。 */
@Serializable
data class ReadReceiptSettingsResponse(
    val visibility: String = "friends",
    val exceptionCount: Long = 0,
)

@Serializable
data class UpdateReadReceiptSettingsBody(
    val visibility: String,
)

/** 单个好友的覆盖值：inherit | share | hide（`override` 是 Kotlin 关键字，需改名）。 */
@Serializable
data class FriendPrivacyOverrideResponse(
    @SerialName("override") val overrideValue: String = "inherit",
)

@Serializable
data class UpdateFriendPrivacyOverrideBody(
    @SerialName("override") val overrideValue: String,
)

/** 一条隐私例外：该好友被显式允许（share=true）或禁止（share=false）查看。 */
@Serializable
data class PrivacyException(
    val user: MemberSummaryDto,
    val share: Boolean = true,
)

@Serializable
data class PrivacyExceptionsResponse(
    val exceptions: List<PrivacyException> = emptyList(),
)

// ---- 拉黑 ----

@Serializable
data class BlockEntry(
    val user: MemberSummaryDto,
    val since: String? = null,
)

@Serializable
data class ListBlocksResponse(
    val blocks: List<BlockEntry> = emptyList(),
)

@Serializable
data class BlockUserBody(
    val uid: Int,
)

// ---- 账号级通知默认值 ----

/** `GET/PATCH /users/me/notification-settings`。 */
@Serializable
data class NotificationDefaultsResponse(
    val muteGroupChatsByDefault: Boolean = false,
    val muteDirectChatsByDefault: Boolean = false,
)

/** PATCH 语义：只提交非空字段，其余保持服务端已存值。 */
@Serializable
data class UpdateNotificationDefaultsBody(
    val muteGroupChatsByDefault: Boolean? = null,
    val muteDirectChatsByDefault: Boolean? = null,
)

/**
 * 一条通知例外（会话级设置快照）。
 *
 * 服务端把 `ChatNotificationSettingResponse` 展平后与 `name/avatar/peer` 并列返回：
 * `{ chatId, kind, archived, mutedUntil, muteOverride, isMuted, name, avatar, peer }`。
 */
@Serializable
data class NotificationExceptionEntry(
    val chatId: String,
    val kind: String = "group",
    val archived: Boolean = false,
    val mutedUntil: String? = null,
    /** null 表示跟随账号默认值；true 永久静音；false 永久通知。 */
    val muteOverride: Boolean? = null,
    val isMuted: Boolean = false,
    val name: String = "",
    val avatar: String? = null,
    val peer: MemberSummaryDto? = null,
) {
    val isDm: Boolean get() = kind == "dm"

    /** 会话展示名：DM 优先对端用户名。 */
    val displayName: String
        get() = if (isDm) peer?.username?.takeIf { it.isNotBlank() } ?: name else name
}

@Serializable
data class NotificationExceptionsResponse(
    val exceptions: List<NotificationExceptionEntry> = emptyList(),
    val totalCount: Long = 0,
    val nextCursor: String? = null,
)

@Serializable
data class NotificationExceptionsCleared(
    val kind: String = "group",
    val chatIds: List<String> = emptyList(),
)

// ---- 会话级通知设置（PUT /group/{chatId}/notification-setting）----

object NotificationSettingMode {
    const val INHERIT = "inherit"
    const val ALWAYS_MUTED = "alwaysMuted"
    const val ALWAYS_UNMUTED = "alwaysUnmuted"
    const val TEMPORARILY_MUTED = "temporarilyMuted"

    /** 四种临时静音时长（秒），与 PWA 的快捷选项一致。 */
    val TEMPORARY_DURATIONS = listOf(
        3_600L to "1h",
        28_800L to "8h",
        86_400L to "1d",
        604_800L to "7d",
    )
}

@Serializable
data class UpdateNotificationSettingBody(
    val mode: String,
    val durationSeconds: Long? = null,
)

/** 服务端返回的会话通知设置绝对快照。 */
@Serializable
data class ChatNotificationSettingResponse(
    val chatId: String,
    val kind: String = "group",
    val archived: Boolean = false,
    val mutedUntil: String? = null,
    val muteOverride: Boolean? = null,
    val isMuted: Boolean = false,
)

// ---- 账号级聊天偏好（PUT /users/me/chat-settings）----

/**
 * 显示偏好：
 * - [showMembershipMessages]：群里显示成员进出消息；
 * - [showUnreadMessageCount]：false 按会话计未读（默认），true 按消息条数计。
 */
@Serializable
data class ChatSettingsResponse(
    val showMembershipMessages: Boolean = true,
    val showUnreadMessageCount: Boolean = false,
)

@Serializable
data class UpdateChatSettingsBody(
    val showMembershipMessages: Boolean? = null,
    val showUnreadMessageCount: Boolean? = null,
)

// ---- 贴纸发现 ----

/** 发现页条目：贴纸包摘要 + 订阅统计 + 预览贴纸。 */
@Serializable
data class StickerPackDiscoveryItem(
    val id: String,
    val ownerUid: Int = 0,
    val ownerName: String? = null,
    val name: String = "",
    val description: String? = null,
    val visibility: String = "public",
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val stickerCount: Long = 0,
    val isSubscribed: Boolean = false,
    val previewSticker: StickerPackPreviewStickerDto? = null,
    val subscriberCount: Long = 0,
    val recentSubscriberCount: Long = 0,
    val previewStickers: List<StickerPackPreviewStickerDto> = emptyList(),
)

@Serializable
data class StickerPackDiscoveryResponse(
    val packs: List<StickerPackDiscoveryItem> = emptyList(),
    val hasMore: Boolean = false,
    val recentWindowDays: Long = 30,
    val statsUpdatedAt: String? = null,
)

/** sort: trending | subscribers。 */
@Serializable
data class UpdateStickerPackBody(
    val name: String? = null,
    val description: String? = null,
    val visibility: String? = null,
)

/** `stickers.createFromMessage`（实时通道）参数。 */
@Serializable
data class CreateStickerFromMessageBody(
    val chatId: String,
    val messageId: String,
    val emoji: String,
    val name: String? = null,
    val description: String? = null,
)
