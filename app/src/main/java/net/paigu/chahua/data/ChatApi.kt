package net.paigu.chahua.data

import java.io.InputStream
import net.paigu.chahua.data.models.AcknowledgeReactionsBody
import net.paigu.chahua.data.models.AuthTokenResponse
import net.paigu.chahua.data.models.BlockUserBody
import net.paigu.chahua.data.models.BulkDeleteMessagesBody
import net.paigu.chahua.data.models.BulkDeletedDto
import net.paigu.chahua.data.models.ChatNotificationSettingResponse
import net.paigu.chahua.data.models.ChatSettingsResponse
import net.paigu.chahua.data.models.CreateStickerPackBody
import net.paigu.chahua.data.models.FriendPrivacyOverrideResponse
import net.paigu.chahua.data.models.ListBlocksResponse
import net.paigu.chahua.data.models.NotificationDefaultsResponse
import net.paigu.chahua.data.models.NotificationExceptionsCleared
import net.paigu.chahua.data.models.NotificationExceptionsResponse
import net.paigu.chahua.data.models.PresenceSettingsResponse
import net.paigu.chahua.data.models.PrivacyExceptionsResponse
import net.paigu.chahua.data.models.ReadReceiptSettingsResponse
import net.paigu.chahua.data.models.StickerPackDiscoveryResponse
import net.paigu.chahua.data.models.UpdateChatSettingsBody
import net.paigu.chahua.data.models.UpdateFriendPrivacyOverrideBody
import net.paigu.chahua.data.models.UpdateNotificationDefaultsBody
import net.paigu.chahua.data.models.UpdateNotificationSettingBody
import net.paigu.chahua.data.models.UpdatePresenceSettingsBody
import net.paigu.chahua.data.models.UpdateReadReceiptSettingsBody
import net.paigu.chahua.data.models.UpdateStickerPackBody
import net.paigu.chahua.data.models.CreateChatBody
import net.paigu.chahua.data.models.CreateChatResponse
import net.paigu.chahua.data.models.CreateFriendRequestBody
import net.paigu.chahua.data.models.CreateInviteBody
import net.paigu.chahua.data.models.CreateMessageBody
import net.paigu.chahua.data.models.CreatePinBody
import net.paigu.chahua.data.models.FavoriteStickerListResponse
import net.paigu.chahua.data.models.ForwardMessageBody
import net.paigu.chahua.data.models.ForwardMessagesBody
import net.paigu.chahua.data.models.ForwardedMessagesResponseDto
import net.paigu.chahua.data.models.FriendAddInfoResponse
import net.paigu.chahua.data.models.FriendRequestDto
import net.paigu.chahua.data.models.FriendSettingsResponse
import net.paigu.chahua.data.models.ListFriendRequestHistoryResponse
import net.paigu.chahua.data.models.ListFriendsResponse
import net.paigu.chahua.data.models.GroupAvatarUploadUrlRequest
import net.paigu.chahua.data.models.GroupAvatarUploadUrlResponse
import net.paigu.chahua.data.models.GroupInfoDto
import net.paigu.chahua.data.models.InviteResponse
import net.paigu.chahua.data.models.InvitePreviewResponse
import net.paigu.chahua.data.models.ListChatAttachmentsResponse
import net.paigu.chahua.data.models.ListChatsResponse
import net.paigu.chahua.data.models.ListGroupsResponse
import net.paigu.chahua.data.models.ListInvitesResponse
import net.paigu.chahua.data.models.ListMembersResponse
import net.paigu.chahua.data.models.ListMessagesResponse
import net.paigu.chahua.data.models.ListPinsResponse
import net.paigu.chahua.data.models.ListSavedMessagesResponse
import net.paigu.chahua.data.models.ListThreadsResponse
import net.paigu.chahua.data.models.MarkReadResponse
import net.paigu.chahua.data.models.MeResponse
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.MuteBody
import net.paigu.chahua.data.models.MuteResponse
import net.paigu.chahua.data.models.PinDto
import net.paigu.chahua.data.models.PendingFriendRequestCountResponse
import net.paigu.chahua.data.models.PushSubscribeBody
import net.paigu.chahua.data.models.PushSubscriptionStatusResponse
import net.paigu.chahua.data.models.PushUnsubscribeBody
import net.paigu.chahua.data.models.ReadReceiptResponseDto
import net.paigu.chahua.data.models.RedeemInviteBody
import net.paigu.chahua.data.models.RedeemInviteResponse
import net.paigu.chahua.data.models.ReactionDetailResponse
import net.paigu.chahua.data.models.SavedMessageDto
import net.paigu.chahua.data.models.SendInviteMessageBody
import net.paigu.chahua.data.models.StickerPackDetailResponse
import net.paigu.chahua.data.models.StickerPackListResponse
import net.paigu.chahua.data.models.StickerPackSummaryDto
import net.paigu.chahua.data.models.StickerDetailResponse
import net.paigu.chahua.data.models.StickerSummaryDto
import net.paigu.chahua.data.models.TicketResponse
import net.paigu.chahua.data.models.UpdateGroupBody
import net.paigu.chahua.data.models.UpdateStickerPackOrderItemBody
import net.paigu.chahua.data.models.UpdateStickerPackOrderRequest
import net.paigu.chahua.data.models.UpdateFriendSettingsBody
import net.paigu.chahua.data.models.UnreadMentionIdsResponse
import net.paigu.chahua.data.models.UnreadReactionIdsResponse
import net.paigu.chahua.data.models.UnreadReactionsAckResponse
import net.paigu.chahua.data.models.UploadUrlRequest
import net.paigu.chahua.data.models.UploadUrlResponse

/**
 * REST API 封装：覆盖聊天列表、消息、线程、群组、附件、用户等核心端点。
 * 所有 ID 以字符串形式传输（后端 Snowflake i64 序列化为字符串）。
 */
class ChatApi(
    private val client: ApiClient,
    private val session: SessionManager,
) {

    // ---- 登录 ----

    /** 通过 湿热api 账号密码换取 JWT（接口返回纯文本 JWT）。 */
    suspend fun loginWithCredentials(username: String, password: String): String =
        client.loginWithCredentials(username, password)

    // ---- 用户 ----

    suspend fun me(): MeResponse = client.get("users/me")

    /** 用当前认证上下文换取 JWT（UIDHeader 模式升级为 JWT）。 */
    suspend fun authToken(): String = client.get<AuthTokenResponse>("users/auth-token").token

    // ---- WebSocket 票据 ----

    /** 已有 JWT 时直接复用 JWT；否则调用 /ws/ticket 换取短期票据。 */
    suspend fun wsTicket(): String {
        val s = session.snapshot()
        return if (s.isJwt && !s.authKey.isNullOrBlank()) s.authKey
        else client.get<TicketResponse>("ws/ticket").ticket
    }

    // ---- 聊天列表 / 话题列表 ----

    suspend fun chats(limit: Int = 100, after: String? = null, archived: Boolean = false): ListChatsResponse =
        client.get(
            "chats",
            buildMap {
                put("limit", limit.toString())
                after?.let { put("after", it) }
                if (archived) put("archived", "true")
            },
        )

    suspend fun threads(limit: Int = 100, before: String? = null, archived: Boolean = false): ListThreadsResponse =
        client.get(
            "threads",
            buildMap {
                put("limit", limit.toString())
                before?.let { put("before", it) }
                if (archived) put("archived", "true")
            },
        )

    // ---- 消息 ----

    suspend fun messages(
        chatId: String,
        before: String? = null,
        after: String? = null,
        around: String? = null,
        threadId: String? = null,
        max: Int = 100,
    ): ListMessagesResponse = client.get(
        "chats/$chatId/messages",
        buildMap {
            put("max", max.toString())
            before?.let { put("before", it) }
            after?.let { put("after", it) }
            around?.let { put("around", it) }
            threadId?.let { put("threadId", it) }
        },
    )

    suspend fun message(chatId: String, messageId: String): MessageDto =
        client.get("chats/$chatId/messages/$messageId")

    suspend fun searchMessages(
        chatId: String,
        q: String,
        limit: Int = 20,
        offset: Int = 0,
        sort: String = "relevance",
    ): ListMessagesResponse = client.get(
        "chats/$chatId/messages/search",
        buildMap {
            put("q", q)
            put("limit", limit.toString())
            put("offset", offset.toString())
            put("sort", sort)
        },
    )

    suspend fun sendMessage(chatId: String, body: CreateMessageBody): MessageDto =
        client.post("chats/$chatId/messages", body = body)

    suspend fun sendThreadReply(chatId: String, threadRootId: String, body: CreateMessageBody): MessageDto =
        client.post("chats/$chatId/threads/$threadRootId/messages", body = body)

    suspend fun deleteMessage(chatId: String, messageId: String) {
        client.noContent("DELETE", "chats/$chatId/messages/$messageId")
    }

    /**
     * 批量撤回：一次事务内撤回 1～100 条（`POST /chats/{chatId}/messages/bulk-delete`）。
     *
     * 已撤回的消息在重试时视为成功；返回被删除的消息 ID 与是否已完成元数据对齐。
     */
    suspend fun bulkDeleteMessages(chatId: String, messageIds: List<String>): BulkDeletedDto =
        client.post(
            "chats/$chatId/messages/bulk-delete",
            body = BulkDeleteMessagesBody(messageIds = messageIds),
        )

    // ---- 转发 ----

    /**
     * 单条转发（`POST /chats/{destChatId}/messages/{messageId}/forward`）。
     *
     * 保留原消息类型，只把「来源」扁平化到 `forwardedFrom`。
     */
    suspend fun forwardMessage(
        destinationChatId: String,
        sourceMessageId: String,
        body: ForwardMessageBody,
    ): MessageDto = client.post(
        "chats/$destinationChatId/messages/$sourceMessageId/forward",
        body = body,
    )

    /** 合并转发 2～100 条消息（`POST /chats/{destChatId}/messages/forward`）。 */
    suspend fun forwardMessages(destinationChatId: String, body: ForwardMessagesBody): MessageDto =
        client.post("chats/$destinationChatId/messages/forward", body = body)

    /** 读取一条合并转发（聊天记录）里的全部原始消息。 */
    suspend fun forwardedMessages(chatId: String, messageId: String): ForwardedMessagesResponseDto =
        client.get("chats/$chatId/messages/$messageId/forwarded-messages")

    /** 读取「转发里的转发」：按可达的消息束 ID 展开。 */
    suspend fun forwardedBundleMessages(
        chatId: String,
        messageId: String,
        bundleId: String,
    ): ForwardedMessagesResponseDto =
        client.get("chats/$chatId/messages/$messageId/forwarded-bundles/$bundleId/messages")

    suspend fun editMessage(
        chatId: String,
        messageId: String,
        newText: String,
        attachmentIds: List<String> = emptyList(),
    ): MessageDto =
        client.patch(
            "chats/$chatId/messages/$messageId",
            body = EditMessageBody(message = newText, attachmentIds = attachmentIds),
        )

    // ---- 反应 ----

    suspend fun addReaction(chatId: String, messageId: String, emoji: String) {
        client.noContent("PUT", "chats/$chatId/messages/$messageId/reactions/$emoji")
    }

    suspend fun removeReaction(chatId: String, messageId: String, emoji: String) {
        client.noContent("DELETE", "chats/$chatId/messages/$messageId/reactions/$emoji")
    }

    suspend fun reactionDetails(chatId: String, messageId: String): ReactionDetailResponse =
        client.get("chats/$chatId/messages/$messageId/reactions")

    // ---- 已读 ----

    suspend fun markChatRead(chatId: String, messageId: String): MarkReadResponse =
        client.post("chats/$chatId/read", body = ReadBody(messageId = messageId))

    suspend fun markThreadRead(threadRootId: String, messageId: String): MarkReadResponse =
        client.post("threads/$threadRootId/read", body = ReadBody(messageId = messageId))

    // ---- 未读 @ / 表态 ----

    /** 未读 @ 提及的消息 ID（群聊有效；最新在前）。 */
    suspend fun unreadMentions(
        chatId: String,
        threadId: String? = null,
        max: Int = 100,
    ): UnreadMentionIdsResponse = client.get(
        "chats/$chatId/mentions",
        buildMap {
            put("max", max.toString())
            threadId?.let { put("threadId", it) }
        },
    )

    /** 有未读表态的消息 ID 与快照边界（含自己在群/私聊里被表态的消息）。 */
    suspend fun unreadReactions(
        chatId: String,
        threadId: String? = null,
        after: String? = null,
        max: Int = 100,
    ): UnreadReactionIdsResponse = client.get(
        "chats/$chatId/reactions",
        buildMap {
            put("max", max.toString())
            threadId?.let { put("threadId", it) }
            after?.let { put("after", it) }
        },
    )

    /**
     * 推进表态已读游标（`POST /chats/{chatId}/reactions/ack`）。
     *
     * [readThrough] 省略表示「ack 到当前时间」——离开会话时使用；
     * 返回推进后剩余的未读表态数。
     */
    suspend fun acknowledgeReactions(
        chatId: String,
        readThrough: String? = null,
        threadId: String? = null,
    ): UnreadReactionsAckResponse = client.post(
        "chats/$chatId/reactions/ack",
        body = AcknowledgeReactionsBody(readThrough = readThrough, threadId = threadId),
    )

    /**
     * 读取 DM 对方在当前作用域内可见的最后已读回执（GET chats/{chatId}/read-receipt）。
     *
     * @param threadId 话题作用域；省略表示主会话。
     */
    suspend fun readReceipt(chatId: String, threadId: String? = null): ReadReceiptResponseDto =
        client.get(
            "chats/$chatId/read-receipt",
            buildMap { threadId?.let { put("threadId", it) } },
        )

    // ---- 附件 ----

    suspend fun uploadUrl(request: UploadUrlRequest): UploadUrlResponse =
        client.post("attachments/upload-url", body = request)

    suspend fun uploadFile(uploadUrl: String, headers: Map<String, String>, bytes: ByteArray, contentType: String) {
        client.uploadBytes(uploadUrl, headers, bytes, contentType)
    }

    suspend fun uploadStream(
        uploadUrl: String,
        headers: Map<String, String>,
        content: () -> InputStream,
        contentType: String,
        contentLength: Long?,
    ) {
        client.uploadStream(uploadUrl, headers, content, contentType, contentLength)
    }

    // ---- 群组 ----

    suspend fun groupSearch(q: String? = null, limit: Int = 50): ListGroupsResponse =
        client.get(
            "group",
            buildMap {
                q?.takeIf { it.isNotBlank() }?.let { put("q", it) }
                put("limit", limit.toString())
            },
        )

    suspend fun groupInfo(chatId: String): GroupInfoDto =
        client.get("group/$chatId")

    suspend fun muteChat(chatId: String, durationSeconds: Long? = null): MuteResponse =
        client.put("group/$chatId/mute", body = MuteBody(durationSeconds = durationSeconds))

    suspend fun unmuteChat(chatId: String) {
        client.noContent("DELETE", "group/$chatId/mute")
    }

    suspend fun members(
        chatId: String,
        limit: Int = 50,
        after: Int? = null,
        q: String? = null,
    ): ListMembersResponse = client.get(
        "group/$chatId/members",
        buildMap {
            put("limit", limit.toString())
            after?.let { put("after", it.toString()) }
            q?.takeIf { it.isNotBlank() }?.let { put("q", it) }
        },
    )

    suspend fun leaveGroup(chatId: String, uid: Int) {
        client.noContent("DELETE", "group/$chatId/members/$uid")
    }

    suspend fun archiveChat(chatId: String) {
        client.noContent("PUT", "chats/$chatId/archive")
    }

    suspend fun unarchiveChat(chatId: String) {
        client.noContent("DELETE", "chats/$chatId/archive")
    }

    suspend fun archiveThread(chatId: String, threadRootId: String) {
        client.noContent("PUT", "chats/$chatId/threads/$threadRootId/archive")
    }

    suspend fun unarchiveThread(chatId: String, threadRootId: String) {
        client.noContent("DELETE", "chats/$chatId/threads/$threadRootId/archive")
    }

    suspend fun chatAttachments(
        chatId: String,
        kind: String = "all",
        limit: Int = 30,
        before: String? = null,
        after: String? = null,
    ): ListChatAttachmentsResponse = client.get(
        "chats/$chatId/attachments",
        buildMap {
            put("kind", kind)
            put("limit", limit.toString())
            before?.let { put("before", it) }
            after?.let { put("after", it) }
        },
    )

    suspend fun chatSavedMessages(
        chatId: String,
        limit: Int = 50,
        before: String? = null,
    ): ListSavedMessagesResponse = client.get(
        "chats/$chatId/saved-messages",
        buildMap {
            put("limit", limit.toString())
            before?.let { put("before", it) }
        },
    )

    // ---- 邀请码 ----

    /** 按邀请码查询群聊预览，用于加入前确认。 */
    suspend fun invitePreview(code: String): InvitePreviewResponse =
        client.get("invites/invite", buildMap { put("inviteCode", code.trim()) })

    /** 兑换邀请码并加入群聊。 */
    suspend fun redeemInvite(code: String): RedeemInviteResponse =
        client.post("invites/redeem", body = RedeemInviteBody(code = code.trim()))

    // ---- 贴纸 / 表情包 ----

    suspend fun ownedStickerPacks(): StickerPackListResponse =
        client.get("stickers/packs/mine/owned")

    /** 当前用户收藏（订阅）的贴纸包。 */
    suspend fun subscribedStickerPacks(): StickerPackListResponse =
        client.get("stickers/packs/mine/subscribed")

    /** 我收藏的贴纸。 */
    suspend fun favoriteStickers(): FavoriteStickerListResponse =
        client.get("stickers/mine/favorites")

    suspend fun stickerPackDetail(packId: String): StickerPackDetailResponse =
        client.get("stickers/packs/$packId")

    /** 单张贴纸详情（含所属贴纸包），用于聊天内贴纸预览。 */
    suspend fun stickerDetail(stickerId: String): StickerDetailResponse =
        client.get("stickers/$stickerId")

    suspend fun createStickerPack(
        name: String,
        description: String? = null,
        visibility: String? = null,
    ): StickerPackSummaryDto = client.post(
        "stickers/packs",
        body = CreateStickerPackBody(name = name, description = description, visibility = visibility),
    )

    /**
     * 贴纸包发现页（`GET /stickers/packs`）。
     *
     * 只返回公开且非空的贴纸包；[sort] 取 `trending`（近 30 天新增订阅）或 `subscribers`（总订阅）。
     */
    suspend fun discoverStickerPacks(
        query: String? = null,
        sort: String = "trending",
        limit: Int = 20,
        offset: Int = 0,
    ): StickerPackDiscoveryResponse = client.get(
        "stickers/packs",
        buildMap {
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { put("q", it) }
            put("sort", sort)
            put("limit", limit.toString())
            put("offset", offset.toString())
        },
    )

    /** 修改自己创建的贴纸包（名称 / 简介 / 可见性）；省略的字段保持原值。 */
    suspend fun updateStickerPack(
        packId: String,
        name: String? = null,
        description: String? = null,
        visibility: String? = null,
    ): StickerPackSummaryDto = client.patch(
        "stickers/packs/$packId",
        body = UpdateStickerPackBody(name = name, description = description, visibility = visibility),
    )

    /** 删除自己创建的贴纸包（订阅者会收到实时通知）。 */
    suspend fun deleteStickerPack(packId: String) {
        client.noContent("DELETE", "stickers/packs/$packId")
    }

    /** 订阅（收藏）一个贴纸包。 */
    suspend fun subscribeStickerPack(packId: String) {
        client.noContent("PUT", "stickers/packs/$packId/subscription")
    }

    /** 取消收藏（退订）贴纸包。 */
    suspend fun unsubscribeStickerPack(packId: String) {
        client.noContent("DELETE", "stickers/packs/$packId/subscription")
    }

    /** 向自己拥有的贴纸包上传一张贴纸（multipart）。 */
    suspend fun uploadStickerToPack(
        packId: String,
        fileName: String,
        contentType: String,
        bytes: ByteArray,
        emoji: String,
        name: String? = null,
    ): StickerSummaryDto {
        val raw = client.uploadMultipart(
            path = "stickers/packs/$packId/stickers",
            textFields = buildMap {
                put("emoji", emoji)
                name?.takeIf { it.isNotBlank() }?.let { put("name", it) }
            },
            fileFieldName = "file",
            fileName = fileName,
            contentType = contentType,
            bytes = bytes,
        )
        return ApiJson.instance.decodeFromString(StickerSummaryDto.serializer(), raw)
    }

    /** 收藏 / 取消收藏一张贴纸。 */
    suspend fun favoriteSticker(stickerId: String) {
        client.noContent("PUT", "stickers/$stickerId/favorite")
    }

    suspend fun unfavoriteSticker(stickerId: String) {
        client.noContent("DELETE", "stickers/$stickerId/favorite")
    }

    /** 同步贴纸包排序。 */
    suspend fun updateStickerPackOrder(order: List<UpdateStickerPackOrderItemBody>) {
        client.noContentWithBody(
            "PUT",
            "users/me/stickerpack-order",
            UpdateStickerPackOrderRequest(order = order),
        )
    }

    // ---- 隐私：在线状态 / 已读回执 / 例外 ----

    /** 当前用户的在线状态可见性（`GET /friends/me/presence-settings`）。 */
    suspend fun presenceSettings(): PresenceSettingsResponse =
        client.get("friends/me/presence-settings")

    /** 更新在线状态可见性（everyone | friends | nobody）。 */
    suspend fun updatePresenceSettings(visibility: String): PresenceSettingsResponse =
        client.put(
            "friends/me/presence-settings",
            body = UpdatePresenceSettingsBody(visibility = visibility),
        )

    /** 当前用户的已读回执可见性（`GET /friends/me/read-receipt-settings`）。 */
    suspend fun readReceiptSettings(): ReadReceiptSettingsResponse =
        client.get("friends/me/read-receipt-settings")

    /** 更新已读回执可见性（friends | nobody）。 */
    suspend fun updateReadReceiptSettings(visibility: String): ReadReceiptSettingsResponse =
        client.put(
            "friends/me/read-receipt-settings",
            body = UpdateReadReceiptSettingsBody(visibility = visibility),
        )

    /**
     * 隐私例外列表。
     *
     * @param kind `presence` 或 `readReceipts`。
     */
    suspend fun privacyExceptions(
        kind: String,
        after: String? = null,
        limit: Int = 50,
    ): PrivacyExceptionsResponse = client.get(
        "friends/me/privacy-exceptions",
        buildMap {
            put("kind", kind)
            after?.let { put("after", it) }
            put("limit", limit.toString())
        },
    )

    /** 清空某一类隐私例外（把所有人恢复为跟随全局策略）。 */
    suspend fun clearPrivacyExceptions(kind: String) {
        client.noContent(
            "DELETE",
            "friends/me/privacy-exceptions",
            buildMap { put("kind", kind) },
        )
    }

    /** 单个好友的在线状态覆盖值（inherit | share | hide）。 */
    suspend fun friendPresenceOverride(uid: Int): FriendPrivacyOverrideResponse =
        client.get("friends/$uid/presence-settings")

    suspend fun updateFriendPresenceOverride(uid: Int, overrideValue: String): FriendPrivacyOverrideResponse =
        client.put(
            "friends/$uid/presence-settings",
            body = UpdateFriendPrivacyOverrideBody(overrideValue = overrideValue),
        )

    /** 单个好友的已读回执覆盖值（inherit | share | hide）。 */
    suspend fun friendReadReceiptOverride(uid: Int): FriendPrivacyOverrideResponse =
        client.get("friends/$uid/read-receipt-settings")

    suspend fun updateFriendReadReceiptOverride(uid: Int, overrideValue: String): FriendPrivacyOverrideResponse =
        client.put(
            "friends/$uid/read-receipt-settings",
            body = UpdateFriendPrivacyOverrideBody(overrideValue = overrideValue),
        )

    // ---- 拉黑 ----

    /** 当前用户拉黑的人。 */
    suspend fun blocks(): ListBlocksResponse = client.get("blocks")

    suspend fun blockUser(uid: Int) {
        client.noContentWithBody("POST", "blocks", BlockUserBody(uid = uid))
    }

    suspend fun unblockUser(uid: Int) {
        client.noContent("DELETE", "blocks/$uid")
    }

    // ---- 通知默认值 / 例外 ----

    /** 账号级通知默认值（群聊 / 私聊默认静音）。 */
    suspend fun notificationDefaults(): NotificationDefaultsResponse =
        client.get("users/me/notification-settings")

    /** 只提交需要修改的字段，响应为合并后的绝对设置。 */
    suspend fun updateNotificationDefaults(
        groupMuted: Boolean? = null,
        directMuted: Boolean? = null,
    ): NotificationDefaultsResponse = client.patch(
        "users/me/notification-settings",
        body = UpdateNotificationDefaultsBody(
            muteGroupChatsByDefault = groupMuted,
            muteDirectChatsByDefault = directMuted,
        ),
    )

    /**
     * 通知例外（当前有非继承设置的会话）。
     *
     * @param kind `group` 或 `dm`。
     */
    suspend fun notificationExceptions(
        kind: String,
        after: String? = null,
        limit: Int = 20,
    ): NotificationExceptionsResponse = client.get(
        "users/me/notification-exceptions",
        buildMap {
            put("kind", kind)
            after?.let { put("after", it) }
            put("limit", limit.toString())
        },
    )

    /** 清空某一类通知例外（全部恢复为跟随账号默认值）。 */
    suspend fun clearNotificationExceptions(kind: String): NotificationExceptionsCleared =
        client.delete(
            "users/me/notification-exceptions",
            buildMap { put("kind", kind) },
        )

    /**
     * 设置单个会话的通知模式。
     *
     * mode 取 [net.paigu.chahua.data.models.NotificationSettingMode] 里的常量；
     * `temporarilyMuted` 时需要同时给出 [durationSeconds]。
     */
    suspend fun updateChatNotificationSetting(
        chatId: String,
        mode: String,
        durationSeconds: Long? = null,
    ): ChatNotificationSettingResponse = client.put(
        "group/$chatId/notification-setting",
        body = UpdateNotificationSettingBody(mode = mode, durationSeconds = durationSeconds),
    )

    // ---- 账号级聊天偏好 ----

    /** 更新并返回合并后的聊天显示偏好（未提交的字段保持原值）。 */
    suspend fun updateChatSettings(
        showMembershipMessages: Boolean? = null,
        showUnreadMessageCount: Boolean? = null,
    ): ChatSettingsResponse = client.put(
        "users/me/chat-settings",
        body = UpdateChatSettingsBody(
            showMembershipMessages = showMembershipMessages,
            showUnreadMessageCount = showUnreadMessageCount,
        ),
    )

    // ---- 好友 ----

    /** 当前用户的好友验证设置。 */
    suspend fun friendSettings(): FriendSettingsResponse =
        client.get("friends/me/settings")

    /** 更新好友验证设置（mode: direct | need_message | question | forbid）。 */
    suspend fun updateFriendSettings(mode: String, question: String? = null): FriendSettingsResponse =
        client.put("friends/me/settings", body = UpdateFriendSettingsBody(mode = mode, question = question))

    /** 当前用户的好友列表。 */
    suspend fun friends(): ListFriendsResponse =
        client.get("friends")

    /** 好友请求历史（双向）。 */
    suspend fun friendRequests(): ListFriendRequestHistoryResponse =
        client.get("friends/requests")

    /** 待处理（收到的）好友请求数。 */
    suspend fun pendingFriendRequestCount(): PendingFriendRequestCountResponse =
        client.get("friends/requests/pending/count")

    /** 接受好友请求。 */
    suspend fun acceptFriendRequest(requestId: String): FriendRequestDto =
        client.post("friends/requests/$requestId/accept", body = EmptyBody())

    /** 拒绝好友请求。 */
    suspend fun rejectFriendRequest(requestId: String): FriendRequestDto =
        client.post("friends/requests/$requestId/reject", body = EmptyBody())

    /** 目标用户的好友验证要求（添加好友前调用）。 */
    suspend fun friendAddInfo(uid: Int): FriendAddInfoResponse =
        client.get("friends/add-info/$uid")

    /** 发送好友请求；message 为验证消息（need_message）或问题答案（question）。 */
    suspend fun createFriendRequest(toUid: Int, message: String? = null): FriendRequestDto =
        client.post("friends/requests", body = CreateFriendRequestBody(toUid = toUid, message = message))

    // ---- 收藏消息 ----

    /** 全局收藏消息列表。 */
    suspend fun savedMessages(limit: Int = 50, before: String? = null): ListSavedMessagesResponse =
        client.get(
            "saved-messages",
            buildMap {
                put("limit", limit.toString())
                before?.let { put("before", it) }
            },
        )

    /** 收藏一条消息。 */
    suspend fun saveMessage(messageId: String): SavedMessageDto =
        client.putNoBody("saved-messages/$messageId")

    /** 按原消息 ID 取消收藏。 */
    suspend fun unsaveMessage(messageId: String) {
        client.noContent("DELETE", "saved-messages/by-message/$messageId")
    }

    /** 按收藏记录 ID 取消收藏。 */
    suspend fun deleteSavedMessage(savedMessageId: String) {
        client.noContent("DELETE", "saved-messages/by-id/$savedMessageId")
    }

    // ---- 消息置顶 ----

    suspend fun pins(chatId: String): ListPinsResponse =
        client.get("chats/$chatId/pins")

    suspend fun createPin(chatId: String, messageId: String): PinDto =
        client.post("chats/$chatId/pins", body = CreatePinBody(messageId = messageId))

    suspend fun deletePin(chatId: String, pinId: String) {
        client.noContent("DELETE", "chats/$chatId/pins/$pinId")
    }

    // ---- 新建群聊 / 群资料 ----

    suspend fun createChat(name: String?): CreateChatResponse =
        client.post("group", body = CreateChatBody(name = name))

    suspend fun updateGroupInfo(chatId: String, body: UpdateGroupBody): GroupInfoDto =
        client.patch("group/$chatId", body = body)

    suspend fun groupAvatarUploadUrl(
        chatId: String,
        filename: String,
        contentType: String,
        size: Long,
    ): GroupAvatarUploadUrlResponse = client.post(
        "group/$chatId/avatar/upload-url",
        body = GroupAvatarUploadUrlRequest(
            filename = filename,
            contentType = contentType,
            size = size,
        ),
    )

    // ---- 邀请管理 ----

    suspend fun invites(groupId: String, limit: Int = 100): ListInvitesResponse =
        client.get(
            "invites",
            buildMap {
                put("groupId", groupId)
                put("limit", limit.toString())
            },
        )

    suspend fun createInvite(chatId: String, inviteType: String = "generic"): InviteResponse =
        client.post("invites", body = CreateInviteBody(chatId = chatId, inviteType = inviteType))

    suspend fun deleteInvite(inviteId: String) {
        client.noContent("DELETE", "invites/invite/$inviteId")
    }

    suspend fun sendInviteMessage(
        sourceChatId: String,
        destinationChatId: String,
        inviteId: String?,
        clientGeneratedId: String,
    ): SendInviteMessageResponse = client.post(
        "invites/send",
        body = SendInviteMessageBody(
            sourceChatId = sourceChatId,
            destinationChatId = destinationChatId,
            inviteId = inviteId,
            clientGeneratedId = clientGeneratedId,
        ),
    )

    // ---- 推送（FCM） ----

    /** 把当前设备的 FCM 令牌登记为后端推送订阅。 */
    suspend fun subscribeFcmPush(deviceToken: String) {
        client.noContentWithBody(
            "POST",
            "push/subscribe",
            PushSubscribeBody(provider = "fcm", deviceToken = deviceToken),
        )
    }

    /** 取消当前设备的 FCM 推送订阅。 */
    suspend fun unsubscribeFcmPush(deviceToken: String) {
        client.noContentWithBody(
            "POST",
            "push/unsubscribe",
            PushUnsubscribeBody(provider = "fcm", deviceToken = deviceToken),
        )
    }

    /** 查询后端是否已记录该设备令牌的 FCM 订阅。 */
    suspend fun fcmPushSubscriptionStatus(deviceToken: String): PushSubscriptionStatusResponse =
        client.get(
            "push/subscription-status",
            buildMap {
                put("provider", "fcm")
                put("deviceToken", deviceToken)
            },
        )
}

@kotlinx.serialization.Serializable
data class SendInviteMessageResponse(
    val invite: net.paigu.chahua.data.models.InviteResponse,
    val message: net.paigu.chahua.data.models.MessageDto,
)

@kotlinx.serialization.Serializable
data class EditMessageBody(
    val message: String,
    val attachmentIds: List<String> = emptyList(),
)

@kotlinx.serialization.Serializable
data class ReadBody(
    val messageId: String,
)

@kotlinx.serialization.Serializable
data class EmptyBody(
    val unused: String? = null,
)
