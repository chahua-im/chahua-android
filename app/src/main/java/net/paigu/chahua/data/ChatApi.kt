package net.paigu.chahua.data

import java.io.InputStream
import net.paigu.chahua.data.models.AcknowledgeReactionsBody
import net.paigu.chahua.data.models.AddMemberBody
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
import net.paigu.chahua.data.models.FriendRelationshipDto
import net.paigu.chahua.data.models.FriendSettingsResponse
import net.paigu.chahua.data.models.ListFriendRequestHistoryResponse
import net.paigu.chahua.data.models.ListFriendsResponse
import net.paigu.chahua.data.models.GroupAvatarUploadUrlRequest
import net.paigu.chahua.data.models.GroupAvatarUploadUrlResponse
import net.paigu.chahua.data.models.GroupInfoDto
import net.paigu.chahua.data.models.GroupSpeakingModeResponseDto
import net.paigu.chahua.data.models.InviteResponse
import net.paigu.chahua.data.models.InvitePreviewResponse
import net.paigu.chahua.data.models.ListChatAttachmentsResponse
import net.paigu.chahua.data.models.ListChatsResponse
import net.paigu.chahua.data.models.ListChatThreadsResponse
import net.paigu.chahua.data.models.ListThreadParticipantsResponse
import net.paigu.chahua.data.models.ListGroupsResponse
import net.paigu.chahua.data.models.ListInvitesResponse
import net.paigu.chahua.data.models.ListMembersResponse
import net.paigu.chahua.data.models.ListMessagesResponse
import net.paigu.chahua.data.models.ListPinsResponse
import net.paigu.chahua.data.models.ListSavedMessagesResponse
import net.paigu.chahua.data.models.ListThreadsResponse
import net.paigu.chahua.data.models.MarkReadResponse
import net.paigu.chahua.data.models.MeResponse
import net.paigu.chahua.data.models.MemberDto
import net.paigu.chahua.data.models.MemberSpeakingModeResponseDto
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
import net.paigu.chahua.data.models.UpdateGroupSpeakingModeBody
import net.paigu.chahua.data.models.UpdateMemberRoleBody
import net.paigu.chahua.data.models.UpdateMemberSpeakingModeBody
import net.paigu.chahua.data.models.UpdateStickerPackOrderItemBody
import net.paigu.chahua.data.models.UpdateStickerPackOrderRequest
import net.paigu.chahua.data.models.UpdateFriendSettingsBody
import net.paigu.chahua.data.models.UnreadMentionIdsResponse
import net.paigu.chahua.data.models.UnreadReactionIdsResponse
import net.paigu.chahua.data.models.UnreadReactionsAckResponse
import net.paigu.chahua.data.models.UploadUrlRequest
import net.paigu.chahua.data.models.UploadUrlResponse

/**
 * REST API 灏佽锛氳鐩栬亰澶╁垪琛ㄣ€佹秷鎭€佺嚎绋嬨€佺兢缁勩€侀檮浠躲€佺敤鎴风瓑鏍稿績绔偣銆?
 * 鎵€鏈?ID 浠ュ瓧绗︿覆褰㈠紡浼犺緭锛堝悗绔?Snowflake i64 搴忓垪鍖栦负瀛楃涓诧級銆?
 */
class ChatApi(
    private val client: ApiClient,
    private val session: SessionManager,
) {

    // ---- 鐧诲綍 ----

    /** 閫氳繃 婀跨儹api 璐﹀彿瀵嗙爜鎹㈠彇 JWT锛堟帴鍙ｈ繑鍥炵函鏂囨湰 JWT锛夈€?*/
    suspend fun loginWithCredentials(username: String, password: String): String =
        client.loginWithCredentials(username, password)

    // ---- 鐢ㄦ埛 ----

    suspend fun me(): MeResponse = client.get("users/me")

    /** 鐢ㄥ綋鍓嶈璇佷笂涓嬫枃鎹㈠彇 JWT锛圲IDHeader 妯″紡鍗囩骇涓?JWT锛夈€?*/
    suspend fun authToken(): String = client.get<AuthTokenResponse>("users/auth-token").token

    // ---- WebSocket 绁ㄦ嵁 ----

    /** 宸叉湁 JWT 鏃剁洿鎺ュ鐢?JWT锛涘惁鍒欒皟鐢?/ws/ticket 鎹㈠彇鐭湡绁ㄦ嵁銆?*/
    suspend fun wsTicket(): String {
        val s = session.snapshot()
        return if (s.isJwt && !s.authKey.isNullOrBlank()) s.authKey
        else client.get<TicketResponse>("ws/ticket").ticket
    }

    // ---- 鑱婂ぉ鍒楄〃 / 璇濋鍒楄〃 ----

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

    // ---- 娑堟伅 ----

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
     * 鎵归噺鎾ゅ洖锛氫竴娆′簨鍔″唴鎾ゅ洖 1锝?00 鏉★紙`POST /chats/{chatId}/messages/bulk-delete`锛夈€?
     *
     * 宸叉挙鍥炵殑娑堟伅鍦ㄩ噸璇曟椂瑙嗕负鎴愬姛锛涜繑鍥炶鍒犻櫎鐨勬秷鎭?ID 涓庢槸鍚﹀凡瀹屾垚鍏冩暟鎹榻愩€?
     */
    suspend fun bulkDeleteMessages(chatId: String, messageIds: List<String>): BulkDeletedDto =
        client.post(
            "chats/$chatId/messages/bulk-delete",
            body = BulkDeleteMessagesBody(messageIds = messageIds),
        )

    // ---- 杞彂 ----

    /**
     * 鍗曟潯杞彂锛坄POST /chats/{destChatId}/messages/{messageId}/forward`锛夈€?
     *
     * 淇濈暀鍘熸秷鎭被鍨嬶紝鍙妸銆屾潵婧愩€嶆墎骞冲寲鍒?`forwardedFrom`銆?
     */
    suspend fun forwardMessage(
        destinationChatId: String,
        sourceMessageId: String,
        body: ForwardMessageBody,
    ): MessageDto = client.post(
        "chats/$destinationChatId/messages/$sourceMessageId/forward",
        body = body,
    )

    /** 鍚堝苟杞彂 2锝?00 鏉℃秷鎭紙`POST /chats/{destChatId}/messages/forward`锛夈€?*/
    suspend fun forwardMessages(destinationChatId: String, body: ForwardMessagesBody): MessageDto =
        client.post("chats/$destinationChatId/messages/forward", body = body)

    /** 璇诲彇涓€鏉″悎骞惰浆鍙戯紙鑱婂ぉ璁板綍锛夐噷鐨勫叏閮ㄥ師濮嬫秷鎭€?*/
    suspend fun forwardedMessages(chatId: String, messageId: String): ForwardedMessagesResponseDto =
        client.get("chats/$chatId/messages/$messageId/forwarded-messages")

    /** 璇诲彇銆岃浆鍙戦噷鐨勮浆鍙戙€嶏細鎸夊彲杈剧殑娑堟伅鏉?ID 灞曞紑銆?*/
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

    // ---- 鍙嶅簲 ----

    suspend fun addReaction(chatId: String, messageId: String, emoji: String) {
        client.noContent("PUT", "chats/$chatId/messages/$messageId/reactions/$emoji")
    }

    suspend fun removeReaction(chatId: String, messageId: String, emoji: String) {
        client.noContent("DELETE", "chats/$chatId/messages/$messageId/reactions/$emoji")
    }

    suspend fun reactionDetails(chatId: String, messageId: String): ReactionDetailResponse =
        client.get("chats/$chatId/messages/$messageId/reactions")

    // ---- 宸茶 ----

    suspend fun markChatRead(chatId: String, messageId: String): MarkReadResponse =
        client.post("chats/$chatId/read", body = ReadBody(messageId = messageId))

    suspend fun markThreadRead(threadRootId: String, messageId: String): MarkReadResponse =
        client.post("threads/$threadRootId/read", body = ReadBody(messageId = messageId))

    // ---- 鏈 @ / 琛ㄦ€?----

    /** 鏈 @ 鎻愬強鐨勬秷鎭?ID锛堢兢鑱婃湁鏁堬紱鏈€鏂板湪鍓嶏級銆?*/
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

    /** 鏈夋湭璇昏〃鎬佺殑娑堟伅 ID 涓庡揩鐓ц竟鐣岋紙鍚嚜宸卞湪缇?绉佽亰閲岃琛ㄦ€佺殑娑堟伅锛夈€?*/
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
     * 鎺ㄨ繘琛ㄦ€佸凡璇绘父鏍囷紙`POST /chats/{chatId}/reactions/ack`锛夈€?
     *
     * [readThrough] 鐪佺暐琛ㄧず銆宎ck 鍒板綋鍓嶆椂闂淬€嶁€斺€旂寮€浼氳瘽鏃朵娇鐢紱
     * 杩斿洖鎺ㄨ繘鍚庡墿浣欑殑鏈琛ㄦ€佹暟銆?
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
     * 璇诲彇 DM 瀵规柟鍦ㄥ綋鍓嶄綔鐢ㄥ煙鍐呭彲瑙佺殑鏈€鍚庡凡璇诲洖鎵э紙GET chats/{chatId}/read-receipt锛夈€?
     *
     * @param threadId 璇濋浣滅敤鍩燂紱鐪佺暐琛ㄧず涓讳細璇濄€?
     */
    suspend fun readReceipt(chatId: String, threadId: String? = null): ReadReceiptResponseDto =
        client.get(
            "chats/$chatId/read-receipt",
            buildMap { threadId?.let { put("threadId", it) } },
        )

    // ---- 闄勪欢 ----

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

    /** 流式上传并回报进度（待发队列的附件进度环）。 */
    suspend fun uploadStreamWithProgress(
        uploadUrl: String,
        headers: Map<String, String>,
        content: () -> InputStream,
        contentType: String,
        contentLength: Long?,
        onProgress: (written: Long, total: Long) -> Unit,
    ) {
        client.uploadStreamWithProgress(
            uploadUrl = uploadUrl,
            headers = headers,
            content = content,
            contentType = contentType,
            contentLength = contentLength,
            onProgress = onProgress,
        )
    }

    // ---- 缇ょ粍 ----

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

    // ---- 鍙戣█鏉冮檺锛堢兢绾?/ 鎴愬憳绾э級 ----

    /** 缇ょ骇鍙戣█鏉冮檺锛坄PUT /group/{chatId}/speaking-mode`锛屼粎绠＄悊鍛橈級銆?*/
    suspend fun updateGroupSpeakingMode(chatId: String, speakingMode: String): GroupSpeakingModeResponseDto =
        client.put(
            "group/$chatId/speaking-mode",
            body = UpdateGroupSpeakingModeBody(speakingMode = speakingMode),
        )

    /** 鎴愬憳绾у彂瑷€闄愬埗锛坄PUT /group/{chatId}/members/{uid}/speaking-mode`锛屼粎绠＄悊鍛橈級銆?*/
    suspend fun updateMemberSpeakingMode(
        chatId: String,
        uid: Int,
        speakingMode: String,
    ): MemberSpeakingModeResponseDto = client.put(
        "group/$chatId/members/$uid/speaking-mode",
        body = UpdateMemberSpeakingModeBody(speakingMode = speakingMode),
    )

    // ---- 鎴愬憳绠＄悊 ----

    /** 璁剧疆/瑙ｉ櫎绠＄悊鍛橈紙`PATCH /group/{chatId}/members/{uid}`锛屼笉鑳芥敼鑷繁锛夈€?*/
    suspend fun updateMemberRole(chatId: String, uid: Int, role: String): MemberDto =
        client.patch(
            "group/$chatId/members/$uid",
            body = UpdateMemberRoleBody(role = role),
        )

    /**
     * 绉婚櫎鎴愬憳锛坄DELETE /group/{chatId}/members/{uid}`锛夈€?
     *
     * 绉婚櫎浠栦汉闇€瑕佺鐞嗗憳锛涚Щ闄よ嚜宸卞嵆閫€缇ゃ€俒deleteMessages] 鍙绉婚櫎浠栦汉鐢熸晥锛?
     * 鍙?`last24h` 鎴?`all`锛岀渷鐣ヨ〃绀轰繚鐣欏巻鍙叉秷鎭€?
     */
    suspend fun removeMember(chatId: String, uid: Int, deleteMessages: String? = null) {
        client.noContent(
            "DELETE",
            "group/$chatId/members/$uid",
            buildMap { deleteMessages?.let { put("deleteMessages", it) } },
        )
    }

    /** 鐩存帴鍔犱汉杩涚兢锛坄POST /group/{chatId}/members`锛屼粎绠＄悊鍛橈級銆?*/
    suspend fun addMember(chatId: String, uid: Int, role: String? = null): MemberDto =
        client.post(
            "group/$chatId/members",
            body = AddMemberBody(uid = uid, role = role),
        )

    /** 瑙ｉ櫎濂藉弸锛坄DELETE /friends/{uid}`锛夛紱鍙垹濂藉弸鍏崇郴锛孌M 浼氳瘽淇濈暀涓哄彧璇汇€?*/
    suspend fun removeFriend(uid: Int) {
        client.noContent("DELETE", "friends/$uid")
    }

    /** 与某个用户的关系壳（是否好友、是否互相拉黑、能否私聊）。 */
    suspend fun friendRelationship(uid: Int): FriendRelationshipDto =
        client.get("friends/$uid")

    // ---- 缇ゅ唴璇濋 / 鍙備笌鑰?----

    /**
     * 缇ゅ唴璇濋鍒楄〃锛坄GET /chats/{chatId}/threads`锛夈€?
     *
     * 杩斿洖鐨勬槸璇濋鏍规秷鎭紝鎸夋牴娑堟伅 ID 鎺掑簭锛沎cursor] 涓轰笂涓€椤电殑 `nextCursor`銆?
     */
    suspend fun chatThreads(
        chatId: String,
        limit: Int = 20,
        cursor: String? = null,
        order: String = "newest",
    ): ListChatThreadsResponse = client.get(
        "chats/$chatId/threads",
        buildMap {
            put("limit", limit.toString())
            put("order", order)
            cursor?.let { put("cursor", it) }
        },
    )

    /** 璇濋鍙備笌鑰咃紙浣滆€呴泦鍚堬級锛孾cursor] 涓轰笂涓€椤电殑 `nextCursor`锛坲id锛夈€?*/
    suspend fun threadParticipants(
        chatId: String,
        threadRootId: String,
        limit: Int = 100,
        cursor: Int? = null,
    ): ListThreadParticipantsResponse = client.get(
        "chats/$chatId/threads/$threadRootId/participants",
        buildMap {
            put("limit", limit.toString())
            cursor?.let { put("cursor", it.toString()) }
        },
    )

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

    // ---- 閭€璇风爜 ----

    /** 鎸夐個璇风爜鏌ヨ缇よ亰棰勮锛岀敤浜庡姞鍏ュ墠纭銆?*/
    suspend fun invitePreview(code: String): InvitePreviewResponse =
        client.get("invites/invite", buildMap { put("inviteCode", code.trim()) })

    /** 鍏戞崲閭€璇风爜骞跺姞鍏ョ兢鑱娿€?*/
    suspend fun redeemInvite(code: String): RedeemInviteResponse =
        client.post("invites/redeem", body = RedeemInviteBody(code = code.trim()))

    // ---- 璐寸焊 / 琛ㄦ儏鍖?----

    suspend fun ownedStickerPacks(): StickerPackListResponse =
        client.get("stickers/packs/mine/owned")

    /** 褰撳墠鐢ㄦ埛鏀惰棌锛堣闃咃級鐨勮创绾稿寘銆?*/
    suspend fun subscribedStickerPacks(): StickerPackListResponse =
        client.get("stickers/packs/mine/subscribed")

    /** 鎴戞敹钘忕殑璐寸焊銆?*/
    suspend fun favoriteStickers(): FavoriteStickerListResponse =
        client.get("stickers/mine/favorites")

    suspend fun stickerPackDetail(packId: String): StickerPackDetailResponse =
        client.get("stickers/packs/$packId")

    /** 鍗曞紶璐寸焊璇︽儏锛堝惈鎵€灞炶创绾稿寘锛夛紝鐢ㄤ簬鑱婂ぉ鍐呰创绾搁瑙堛€?*/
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
     * 璐寸焊鍖呭彂鐜伴〉锛坄GET /stickers/packs`锛夈€?
     *
     * 鍙繑鍥炲叕寮€涓旈潪绌虹殑璐寸焊鍖咃紱[sort] 鍙?`trending`锛堣繎 30 澶╂柊澧炶闃咃級鎴?`subscribers`锛堟€昏闃咃級銆?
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

    /** 淇敼鑷繁鍒涘缓鐨勮创绾稿寘锛堝悕绉?/ 绠€浠?/ 鍙鎬э級锛涚渷鐣ョ殑瀛楁淇濇寔鍘熷€笺€?*/
    suspend fun updateStickerPack(
        packId: String,
        name: String? = null,
        description: String? = null,
        visibility: String? = null,
    ): StickerPackSummaryDto = client.patch(
        "stickers/packs/$packId",
        body = UpdateStickerPackBody(name = name, description = description, visibility = visibility),
    )

    /** 鍒犻櫎鑷繁鍒涘缓鐨勮创绾稿寘锛堣闃呰€呬細鏀跺埌瀹炴椂閫氱煡锛夈€?*/
    suspend fun deleteStickerPack(packId: String) {
        client.noContent("DELETE", "stickers/packs/$packId")
    }

    /** 璁㈤槄锛堟敹钘忥級涓€涓创绾稿寘銆?*/
    suspend fun subscribeStickerPack(packId: String) {
        client.noContent("PUT", "stickers/packs/$packId/subscription")
    }

    /** 鍙栨秷鏀惰棌锛堥€€璁級璐寸焊鍖呫€?*/
    suspend fun unsubscribeStickerPack(packId: String) {
        client.noContent("DELETE", "stickers/packs/$packId/subscription")
    }

    /** 鍚戣嚜宸辨嫢鏈夌殑璐寸焊鍖呬笂浼犱竴寮犺创绾革紙multipart锛夈€?*/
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

    /** 鏀惰棌 / 鍙栨秷鏀惰棌涓€寮犺创绾搞€?*/
    suspend fun favoriteSticker(stickerId: String) {
        client.noContent("PUT", "stickers/$stickerId/favorite")
    }

    suspend fun unfavoriteSticker(stickerId: String) {
        client.noContent("DELETE", "stickers/$stickerId/favorite")
    }

    /** 鍚屾璐寸焊鍖呮帓搴忋€?*/
    suspend fun updateStickerPackOrder(order: List<UpdateStickerPackOrderItemBody>) {
        client.noContentWithBody(
            "PUT",
            "users/me/stickerpack-order",
            UpdateStickerPackOrderRequest(order = order),
        )
    }

    // ---- 闅愮锛氬湪绾跨姸鎬?/ 宸茶鍥炴墽 / 渚嬪 ----

    /** 褰撳墠鐢ㄦ埛鐨勫湪绾跨姸鎬佸彲瑙佹€э紙`GET /friends/me/presence-settings`锛夈€?*/
    suspend fun presenceSettings(): PresenceSettingsResponse =
        client.get("friends/me/presence-settings")

    /** 鏇存柊鍦ㄧ嚎鐘舵€佸彲瑙佹€э紙everyone | friends | nobody锛夈€?*/
    suspend fun updatePresenceSettings(visibility: String): PresenceSettingsResponse =
        client.put(
            "friends/me/presence-settings",
            body = UpdatePresenceSettingsBody(visibility = visibility),
        )

    /** 褰撳墠鐢ㄦ埛鐨勫凡璇诲洖鎵у彲瑙佹€э紙`GET /friends/me/read-receipt-settings`锛夈€?*/
    suspend fun readReceiptSettings(): ReadReceiptSettingsResponse =
        client.get("friends/me/read-receipt-settings")

    /** 鏇存柊宸茶鍥炴墽鍙鎬э紙friends | nobody锛夈€?*/
    suspend fun updateReadReceiptSettings(visibility: String): ReadReceiptSettingsResponse =
        client.put(
            "friends/me/read-receipt-settings",
            body = UpdateReadReceiptSettingsBody(visibility = visibility),
        )

    /**
     * 闅愮渚嬪鍒楄〃銆?
     *
     * @param kind `presence` 鎴?`readReceipts`銆?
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

    /** 娓呯┖鏌愪竴绫婚殣绉佷緥澶栵紙鎶婃墍鏈変汉鎭㈠涓鸿窡闅忓叏灞€绛栫暐锛夈€?*/
    suspend fun clearPrivacyExceptions(kind: String) {
        client.noContent(
            "DELETE",
            "friends/me/privacy-exceptions",
            buildMap { put("kind", kind) },
        )
    }

    /** 鍗曚釜濂藉弸鐨勫湪绾跨姸鎬佽鐩栧€硷紙inherit | share | hide锛夈€?*/
    suspend fun friendPresenceOverride(uid: Int): FriendPrivacyOverrideResponse =
        client.get("friends/$uid/presence-settings")

    suspend fun updateFriendPresenceOverride(uid: Int, overrideValue: String): FriendPrivacyOverrideResponse =
        client.put(
            "friends/$uid/presence-settings",
            body = UpdateFriendPrivacyOverrideBody(overrideValue = overrideValue),
        )

    /** 鍗曚釜濂藉弸鐨勫凡璇诲洖鎵ц鐩栧€硷紙inherit | share | hide锛夈€?*/
    suspend fun friendReadReceiptOverride(uid: Int): FriendPrivacyOverrideResponse =
        client.get("friends/$uid/read-receipt-settings")

    suspend fun updateFriendReadReceiptOverride(uid: Int, overrideValue: String): FriendPrivacyOverrideResponse =
        client.put(
            "friends/$uid/read-receipt-settings",
            body = UpdateFriendPrivacyOverrideBody(overrideValue = overrideValue),
        )

    // ---- 鎷夐粦 ----

    /** 褰撳墠鐢ㄦ埛鎷夐粦鐨勪汉銆?*/
    suspend fun blocks(): ListBlocksResponse = client.get("blocks")

    suspend fun blockUser(uid: Int) {
        client.noContentWithBody("POST", "blocks", BlockUserBody(uid = uid))
    }

    suspend fun unblockUser(uid: Int) {
        client.noContent("DELETE", "blocks/$uid")
    }

    // ---- 閫氱煡榛樿鍊?/ 渚嬪 ----

    /** 璐﹀彿绾ч€氱煡榛樿鍊硷紙缇よ亰 / 绉佽亰榛樿闈欓煶锛夈€?*/
    suspend fun notificationDefaults(): NotificationDefaultsResponse =
        client.get("users/me/notification-settings")

    /** 鍙彁浜ら渶瑕佷慨鏀圭殑瀛楁锛屽搷搴斾负鍚堝苟鍚庣殑缁濆璁剧疆銆?*/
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
     * 閫氱煡渚嬪锛堝綋鍓嶆湁闈炵户鎵胯缃殑浼氳瘽锛夈€?
     *
     * @param kind `group` 鎴?`dm`銆?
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

    /** 娓呯┖鏌愪竴绫婚€氱煡渚嬪锛堝叏閮ㄦ仮澶嶄负璺熼殢璐﹀彿榛樿鍊硷級銆?*/
    suspend fun clearNotificationExceptions(kind: String): NotificationExceptionsCleared =
        client.delete(
            "users/me/notification-exceptions",
            buildMap { put("kind", kind) },
        )

    /**
     * 璁剧疆鍗曚釜浼氳瘽鐨勯€氱煡妯″紡銆?
     *
     * mode 鍙?[net.paigu.chahua.data.models.NotificationSettingMode] 閲岀殑甯搁噺锛?
     * `temporarilyMuted` 鏃堕渶瑕佸悓鏃剁粰鍑?[durationSeconds]銆?
     */
    suspend fun updateChatNotificationSetting(
        chatId: String,
        mode: String,
        durationSeconds: Long? = null,
    ): ChatNotificationSettingResponse = client.put(
        "group/$chatId/notification-setting",
        body = UpdateNotificationSettingBody(mode = mode, durationSeconds = durationSeconds),
    )

    // ---- 璐﹀彿绾ц亰澶╁亸濂?----

    /** 鏇存柊骞惰繑鍥炲悎骞跺悗鐨勮亰澶╂樉绀哄亸濂斤紙鏈彁浜ょ殑瀛楁淇濇寔鍘熷€硷級銆?*/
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

    // ---- 濂藉弸 ----

    /** 褰撳墠鐢ㄦ埛鐨勫ソ鍙嬮獙璇佽缃€?*/
    suspend fun friendSettings(): FriendSettingsResponse =
        client.get("friends/me/settings")

    /** 鏇存柊濂藉弸楠岃瘉璁剧疆锛坢ode: direct | need_message | question | forbid锛夈€?*/
    suspend fun updateFriendSettings(mode: String, question: String? = null): FriendSettingsResponse =
        client.put("friends/me/settings", body = UpdateFriendSettingsBody(mode = mode, question = question))

    /** 褰撳墠鐢ㄦ埛鐨勫ソ鍙嬪垪琛ㄣ€?*/
    suspend fun friends(): ListFriendsResponse =
        client.get("friends")

    /** 濂藉弸璇锋眰鍘嗗彶锛堝弻鍚戯級銆?*/
    suspend fun friendRequests(): ListFriendRequestHistoryResponse =
        client.get("friends/requests")

    /** 寰呭鐞嗭紙鏀跺埌鐨勶級濂藉弸璇锋眰鏁般€?*/
    suspend fun pendingFriendRequestCount(): PendingFriendRequestCountResponse =
        client.get("friends/requests/pending/count")

    /** 鎺ュ彈濂藉弸璇锋眰銆?*/
    suspend fun acceptFriendRequest(requestId: String): FriendRequestDto =
        client.post("friends/requests/$requestId/accept", body = EmptyBody())

    /** 鎷掔粷濂藉弸璇锋眰銆?*/
    suspend fun rejectFriendRequest(requestId: String): FriendRequestDto =
        client.post("friends/requests/$requestId/reject", body = EmptyBody())

    /** 鐩爣鐢ㄦ埛鐨勫ソ鍙嬮獙璇佽姹傦紙娣诲姞濂藉弸鍓嶈皟鐢級銆?*/
    suspend fun friendAddInfo(uid: Int): FriendAddInfoResponse =
        client.get("friends/add-info/$uid")

    /** 鍙戦€佸ソ鍙嬭姹傦紱message 涓洪獙璇佹秷鎭紙need_message锛夋垨闂绛旀锛坬uestion锛夈€?*/
    suspend fun createFriendRequest(toUid: Int, message: String? = null): FriendRequestDto =
        client.post("friends/requests", body = CreateFriendRequestBody(toUid = toUid, message = message))

    // ---- 鏀惰棌娑堟伅 ----

    /** 鍏ㄥ眬鏀惰棌娑堟伅鍒楄〃銆?*/
    suspend fun savedMessages(limit: Int = 50, before: String? = null): ListSavedMessagesResponse =
        client.get(
            "saved-messages",
            buildMap {
                put("limit", limit.toString())
                before?.let { put("before", it) }
            },
        )

    /** 鏀惰棌涓€鏉℃秷鎭€?*/
    suspend fun saveMessage(messageId: String): SavedMessageDto =
        client.putNoBody("saved-messages/$messageId")

    /** 鎸夊師娑堟伅 ID 鍙栨秷鏀惰棌銆?*/
    suspend fun unsaveMessage(messageId: String) {
        client.noContent("DELETE", "saved-messages/by-message/$messageId")
    }

    /** 鎸夋敹钘忚褰?ID 鍙栨秷鏀惰棌銆?*/
    suspend fun deleteSavedMessage(savedMessageId: String) {
        client.noContent("DELETE", "saved-messages/by-id/$savedMessageId")
    }

    /** 收藏消息展开后的转发记录（来源不是会话，走 `/saved-messages/...`）。 */
    suspend fun savedForwardedMessages(savedMessageId: String): ForwardedMessagesResponseDto =
        client.get("saved-messages/$savedMessageId/forwarded-messages")

    /** 收藏消息里某个转发合并包的全部原始消息。 */
    suspend fun savedForwardedBundleMessages(
        savedMessageId: String,
        bundleId: String,
    ): ForwardedMessagesResponseDto =
        client.get("saved-messages/$savedMessageId/forwarded-bundles/$bundleId/messages")

    // ---- 娑堟伅缃《 ----

    suspend fun pins(chatId: String): ListPinsResponse =
        client.get("chats/$chatId/pins")

    /** 话题内的置顶消息（`/chats/{id}/threads/{root}/pins`）。 */
    suspend fun threadPins(chatId: String, threadRootId: String): ListPinsResponse =
        client.get("chats/$chatId/threads/$threadRootId/pins")

    suspend fun createPin(chatId: String, messageId: String): PinDto =
        client.post("chats/$chatId/pins", body = CreatePinBody(messageId = messageId))

    suspend fun deletePin(chatId: String, pinId: String) {
        client.noContent("DELETE", "chats/$chatId/pins/$pinId")
    }

    // ---- 鏂板缓缇よ亰 / 缇よ祫鏂?----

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

    // ---- 閭€璇风鐞?----

    suspend fun invites(groupId: String, limit: Int = 100): ListInvitesResponse =
        client.get(
            "invites",
            buildMap {
                put("groupId", groupId)
                put("limit", limit.toString())
            },
        )

    /**
     * 创建邀请码。
     *
     * [inviteType] 取 `generic` / `targeted` / `membership`：
     * - `targeted` 必须给 [targetUid]；
     * - `membership` 必须给 [requiredChatId]（要求对方先在该群）。
     * [expiresAt] 是唯一的过期字段（RFC3339 UTC），省略表示永久有效。
     */
    suspend fun createInvite(
        chatId: String,
        inviteType: String = "generic",
        targetUid: Int? = null,
        requiredChatId: String? = null,
        expiresAt: String? = null,
    ): InviteResponse = client.post(
        "invites",
        body = CreateInviteBody(
            chatId = chatId,
            inviteType = inviteType,
            targetUid = targetUid,
            requiredChatId = requiredChatId,
            expiresAt = expiresAt,
        ),
    )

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

    // ---- 鎺ㄩ€侊紙FCM锛?----

    /** 鎶婂綋鍓嶈澶囩殑 FCM 浠ょ墝鐧昏涓哄悗绔帹閫佽闃呫€?*/
    suspend fun subscribeFcmPush(deviceToken: String) {
        client.noContentWithBody(
            "POST",
            "push/subscribe",
            PushSubscribeBody(provider = "fcm", deviceToken = deviceToken),
        )
    }

    /** 鍙栨秷褰撳墠璁惧鐨?FCM 鎺ㄩ€佽闃呫€?*/
    suspend fun unsubscribeFcmPush(deviceToken: String) {
        client.noContentWithBody(
            "POST",
            "push/unsubscribe",
            PushUnsubscribeBody(provider = "fcm", deviceToken = deviceToken),
        )
    }

    /** 鏌ヨ鍚庣鏄惁宸茶褰曡璁惧浠ょ墝鐨?FCM 璁㈤槄銆?*/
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
