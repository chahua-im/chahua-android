package net.paigu.chahua.service

import android.content.Context
import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.PushMethodOption

/**
 * FCM 后台推送接收端（进程被系统回收、前台 WebSocket 不在线时的兜底通道）。
 *
 * 后端只发送 data-only 消息，通知由 App 自己渲染：
 * - 复用 [ChatNotifications] 的渠道 / 分组 / 点击跳转，与前台 WebSocket 通知完全一致；
 * - 通知文案在客户端本地化（后端只提供结构化预览）。
 */
class FcmMessagingService : FirebaseMessagingService() {

    private companion object {
        private const val TAG = "FcmMessagingService"
    }

    /**
     * Firebase 26 新增的注册回调；旧版 SDK 只会回调 [onNewToken]，两个都实现以覆盖不同版本。
     */
    override fun onRegistered(token: String) {
        registerToken(token)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        registerToken(token)
    }

    private fun registerToken(token: String) {
        AppGraph.scope.launch {
            runCatching { AppGraph.pushRegistration.registerToken(token) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // 系统会在后台线程直接回调这里，任何异常都会杀掉进程，因此整体兜底。
        runCatching { showNotification(message.data) }
            .onFailure { Log.w(TAG, "Failed to show FCM notification: ${it.message}") }
    }

    private fun showNotification(data: Map<String, String>) {
        val payload = FcmPayload.parse(data) ?: return
        val settings = AppGraph.settings.snapshot()
        // 已登出，或 App 在前台时由 WebSocket 直接展示，无须重复通知。
        if (!AppGraph.session.snapshot().hasSession) return
        if (AppGraph.engine.appActive) return
        if (!settings.notificationsEnabled) return
        // 开发者选择了「仅 WebSocket」时不再展示 FCM 通知。
        if (settings.pushMethodOption == PushMethodOption.WEBSOCKET) return

        ChatNotifications.ensureChannels(this)
        val sender = payload.senderName.takeIf { it.isNotBlank() }
            ?: getString(R.string.message_sender_unknown)
        ChatNotifications.notifyMessage(
            context = this,
            chatId = payload.chatId,
            threadRootId = payload.threadRootId,
            title = resolveTitle(payload),
            content = getString(R.string.message_sender_format, sender, payload.previewText(this)),
        )
    }

    /**
     * 通知标题：本地有会话数据时用展示名（私聊取对端昵称，群里是群名），
     * 进程被回收后由 FCM 拉起、拿不到本地会话时退回服务端下发的 chatName。
     */
    private fun resolveTitle(payload: FcmPayload): String {
        val chat = AppGraph.store.chats.value.firstOrNull { it.id == payload.chatId }
        return ChatNotifications.titleFor(
            threadChatName = null,
            chat = chat,
            senderName = payload.senderName,
        ) ?: payload.chatName.takeIf { it.isNotBlank() }
        ?: getString(R.string.app_name)
    }
}

/** 后端 `push` 服务的 FCM data 字段（全部为字符串，预览为嵌套 JSON 文本）。 */
private data class FcmPayload(
    val chatId: String,
    val threadRootId: String?,
    val senderName: String,
    val chatName: String,
    val body: String,
    val preview: FcmMessagePreview?,
) {
    companion object {
        fun parse(data: Map<String, String>): FcmPayload? {
            val chatId = data["chatId"]?.takeIf { it.isNotBlank() } ?: return null
            val preview = data["messagePreview"]?.let { raw ->
                runCatching {
                    ApiJson.instance.decodeFromString(FcmMessagePreview.serializer(), raw)
                }.getOrNull()
            }
            return FcmPayload(
                chatId = chatId,
                threadRootId = data["threadRootId"]?.takeIf { it.isNotBlank() },
                senderName = data["senderName"].orEmpty(),
                chatName = data["chatName"].orEmpty(),
                body = data["body"].orEmpty(),
                preview = preview,
            )
        }
    }

    /** 本地化的通知正文：与前台 WebSocket 通知的 [ChatMessagingService] 文案保持一致。 */
    fun previewText(context: Context): String {
        val preview = preview
        if (preview != null) {
            if (preview.isDeleted) return context.getString(R.string.chat_message)
            preview.message?.takeIf { it.isNotBlank() }?.let { return it }
            preview.sticker?.emoji?.takeIf { it.isNotBlank() }?.let { return it }
            val kind = preview.attachments.firstOrNull()?.kind
            return when {
                preview.messageType == "image" || kind?.startsWith("image/") == true ->
                    context.getString(R.string.chat_image)
                preview.messageType == "video" || kind?.startsWith("video/") == true ->
                    context.getString(R.string.chat_video)
                preview.messageType == "audio" || kind?.startsWith("audio/") == true ->
                    context.getString(R.string.chat_audio)
                preview.messageType == "sticker" ->
                    context.getString(R.string.chat_sticker)
                preview.messageType == "file" || kind != null ->
                    context.getString(R.string.chat_file)
                else -> body.ifBlank { context.getString(R.string.chat_message) }
            }
        }
        return body.ifBlank { context.getString(R.string.chat_message) }
    }
}

@Serializable
private data class FcmMessagePreview(
    val message: String? = null,
    val messageType: String = "text",
    val sticker: FcmSticker? = null,
    val attachments: List<FcmAttachment> = emptyList(),
    val isDeleted: Boolean = false,
)

@Serializable
private data class FcmSticker(
    val emoji: String = "",
)

@Serializable
private data class FcmAttachment(
    val kind: String = "",
)
