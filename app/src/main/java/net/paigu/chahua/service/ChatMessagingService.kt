package net.paigu.chahua.service

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.IBinder
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.ui.common.renderMentionsAsText

/**
 * 后台消息收发服务（前台 Service）：
 * 持有 WebSocket 连接，应用退到后台后仍保持实时接收；有新消息时展示通知。
 * “常驻通知”开关只控制通知栏常驻通知的显示/隐藏，不影响服务运行与消息推送。
 *
 * 通知样式与 id 规则见 [ChatNotifications]，与 FCM 后台推送共用。
 */
class ChatMessagingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        /** 会话通知 id；与 [ChatNotifications.notifyMessage] 保持一致，便于标记已读后取消。 */
        fun chatNotificationId(chatId: String): Int = ChatNotifications.chatNotificationId(chatId)

        /** 话题通知 id；与 [ChatNotifications.notifyMessage] 保持一致。 */
        fun threadNotificationId(chatId: String, threadRootId: String): Int =
            ChatNotifications.threadNotificationId(chatId, threadRootId)
    }

    override fun onCreate() {
        super.onCreate()
        ChatNotifications.ensureChannels(this)
        AppGraph.engine.start()
        // 先满足前台服务启动要求，再按开关决定是否移除常驻通知。
        applyPersistentNotificationPreference()
        scope.launch {
            AppGraph.store.incoming.collect { msg ->
                val settings = AppGraph.settings.snapshot()
                if (!AppGraph.engine.appActive &&
                    settings.notificationsEnabled &&
                    settings.pushMethodOption.showsLocalNotifications
                ) {
                    notifyNewMessage(msg)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 任何经 startForegroundService 到达的命令都必须先调用 startForeground，
        // 否则超时会被系统判为 ForegroundServiceDidNotStartInTimeException 并杀进程。
        applyPersistentNotificationPreference()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * 从最近任务里划掉应用时回调。国产 ROM 往往在这里把进程一并杀掉，
     * `START_STICKY` 不保证服务真的回来，所以立刻再请求一次启动，并约一次兜底闹钟。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        AppLog.i("ChatMessaging", "task removed: 申请重启并预约兜底闹钟")
        MessagingRestart.restart(this)
        MessagingRestart.schedule(this)
    }

    override fun onDestroy() {
        AppGraph.engine.stop()
        super.onDestroy()
    }

    /** 先启动前台（满足系统要求），再按“常驻通知”开关决定是否隐藏常驻通知。 */
    private fun applyPersistentNotificationPreference() {
        startForegroundCompat(getString(R.string.service_running))
        if (!AppGraph.settings.snapshot().persistentNotificationEnabled) {
            hideForegroundNotification()
        }
    }

    /** 移除前台通知但保持服务与 WebSocket 继续运行。 */
    private fun hideForegroundNotification() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    /** 按群聊/话题分别推送：同一群聊或话题只保留一条通知，内容为 "user：message"。 */
    private fun notifyNewMessage(msg: MessageDto) {
        val myUid = AppGraph.session.snapshot().me?.uid
        // 自己发的消息（比如后台重试补发）不推给自己。
        if (myUid != null && msg.sender.uid == myUid) return
        val sender = msg.sender.name?.takeIf { it.isNotBlank() }
            ?: getString(R.string.message_sender_unknown)
        val title = resolveTitle(msg)
        val preview = previewText(msg)
        // 被 @ 或被引用时换个说法，让「跟我有关」的消息在通知栏里一眼可见。
        val content = if (
            ChatNotifications.mentionsMe(
                mentionUids = msg.mentions.map { it.uid },
                replyToSenderUid = msg.replyToMessage?.sender?.uid,
                myUid = myUid,
            )
        ) {
            getString(R.string.notification_mention_you, sender, preview)
        } else {
            getString(R.string.message_sender_format, sender, preview)
        }
        val avatarUrl = resolveAvatarUrl(msg)
        if (avatarUrl == null) {
            postMessageNotification(msg, title, content, null)
            return
        }
        // 头像要下载解码，放到 IO 协程里做，不阻塞消息处理；失败就用默认通知图标。
        scope.launch {
            postMessageNotification(msg, title, content, loadAvatarBitmap(avatarUrl))
        }
    }

    private fun postMessageNotification(
        msg: MessageDto,
        title: String,
        content: String,
        largeIcon: Bitmap?,
    ) {
        ChatNotifications.notifyMessage(
            context = this,
            chatId = msg.chatId,
            threadRootId = msg.replyRootId,
            title = title,
            content = content,
            largeIcon = largeIcon,
        )
    }

    /** 会话头像地址：群聊用群头像，私聊用对端头像。 */
    private fun resolveAvatarUrl(msg: MessageDto): String? {
        val chat = AppGraph.store.chats.value.firstOrNull { it.id == msg.chatId } ?: return null
        return chat.avatar?.takeIf { it.isNotBlank() }
            ?: chat.peer?.avatarUrl?.takeIf { it.isNotBlank() }
    }

    /** 用全应用共用的 Coil ImageLoader（带鉴权头和缓存）把头像解成通知大图标。 */
    private suspend fun loadAvatarBitmap(url: String): Bitmap? = runCatching {
        val request = ImageRequest.Builder(this)
            .data(url)
            .size(192)
            .allowHardware(false)
            .build()
        val result = AppGraph.imageLoader.execute(request)
        (result as? SuccessResult)?.image?.toBitmap()
    }.getOrNull()

    /**
     * 通知标题：话题用所属群名；私聊用对方昵称（服务端下发的 `chat.name` 在私聊里
     * 是服务端名称，不能直接当标题），对端信息缺失时退回消息发送者昵称。
     */
    private fun resolveTitle(msg: MessageDto): String {
        val thread = msg.replyRootId?.let { rootId ->
            AppGraph.store.threads.value.firstOrNull {
                it.chatId == msg.chatId && it.threadRootMessage?.id == rootId
            }
        }
        val chat = AppGraph.store.chats.value.firstOrNull { it.id == msg.chatId }
        return ChatNotifications.titleFor(
            threadChatName = thread?.chatName,
            chat = chat,
            senderName = msg.sender.name,
        ) ?: msg.chatId
    }

    private fun previewText(msg: MessageDto): String {
        // 通知正文同样要还原 @用户名，不能把 @[uid:N] 直接甩给用户。
        if (!msg.message.isNullOrBlank()) return renderMentionsAsText(msg.message, msg.mentions)
        if (!msg.sticker?.emoji.isNullOrBlank()) return msg.sticker!!.emoji
        return when (msg.messageType) {
            "image" -> getString(R.string.chat_image)
            "video" -> getString(R.string.chat_video)
            "audio" -> getString(R.string.chat_audio)
            "file" -> getString(R.string.chat_file)
            "sticker" -> getString(R.string.chat_sticker)
            else -> getString(R.string.chat_message)
        }
    }

    private fun startForegroundCompat(text: String) {
        val notification: Notification = ChatNotifications.foregroundNotification(this, text)
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            startForeground(
                ChatNotifications.FOREGROUND_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(ChatNotifications.FOREGROUND_NOTIFICATION_ID, notification)
        }
    }
}
