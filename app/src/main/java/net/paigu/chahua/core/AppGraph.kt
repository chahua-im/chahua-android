package net.paigu.chahua.core

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import coil3.util.DebugLogger
import coil3.gif.GifDecoder
import com.github.awxkee.avifcoil.decoder.HeifDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import net.paigu.chahua.data.ApiClient
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.ChatApi
import net.paigu.chahua.data.ChatEngine
import net.paigu.chahua.data.ChatStore
import net.paigu.chahua.data.ErrorLoggingInterceptor
import net.paigu.chahua.data.PushRegistration
import net.paigu.chahua.data.SessionManager
import net.paigu.chahua.data.SettingsManager
import net.paigu.chahua.data.StickerPrecache
import net.paigu.chahua.data.SyncManager
import net.paigu.chahua.data.UserAgentInterceptor
import net.paigu.chahua.data.VideoCache
import net.paigu.chahua.data.local.MessageCacheStore
import net.paigu.chahua.data.realtime.ConversationWatchManager
import net.paigu.chahua.data.realtime.MessageSyncManager
import net.paigu.chahua.data.realtime.PrefsSyncCursorStore
import net.paigu.chahua.data.realtime.PresenceManager
import net.paigu.chahua.service.ChatMessagingService
import net.paigu.chahua.R
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * 轻量手动依赖注入容器：应用启动时初始化一次，供 ViewModel / Service / 图片加载共享。
 */
object AppGraph {

    lateinit var app: Application
        private set

    lateinit var session: SessionManager
        private set

    lateinit var settings: SettingsManager
        private set

    lateinit var apiClient: ApiClient
        private set

    lateinit var api: ChatApi
        private set

    lateinit var store: ChatStore
        private set

    lateinit var engine: ChatEngine
        private set

    lateinit var syncManager: SyncManager
        private set

    lateinit var messageSync: MessageSyncManager
        private set

    lateinit var conversationWatches: ConversationWatchManager
        private set

    lateinit var presence: PresenceManager
        private set

    lateinit var pushRegistration: PushRegistration
        private set

    lateinit var imageLoader: ImageLoader
        private set

    lateinit var stickerPrecache: StickerPrecache
        private set

    /** 会话消息的磁盘缓存（按服务器 + 账号隔离）。 */
    lateinit var messageCache: MessageCacheStore
        private set

    /** 会话列表（群聊 / 话题 / 已归档）的磁盘缓存，冷启动先铺底再回源。 */
    lateinit var chatListCache: net.paigu.chahua.data.local.ChatListCacheStore
        private set

    /** 待发队列（持久化、串行、带重试与上传进度）。 */
    lateinit var outbox: net.paigu.chahua.data.outbox.MessageOutbox
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun init(application: Application) {
        app = application
        session = SessionManager(application)
        settings = SettingsManager(application)
        apiClient = ApiClient(session, application)
        api = ChatApi(apiClient, session)
        store = ChatStore()
        store.currentUid = { session.snapshot().me?.uid ?: -1 }
        messageCache = MessageCacheStore(java.io.File(application.filesDir, "message-cache"))
        chatListCache = net.paigu.chahua.data.local.ChatListCacheStore(
            java.io.File(application.filesDir, "chat-list-cache"),
        )
        observeChatListCache()
        syncManager = SyncManager(api, store, scope)
        messageSync = MessageSyncManager(PrefsSyncCursorStore(application), store, scope)
        conversationWatches = ConversationWatchManager(store, scope)
        presence = PresenceManager(store, scope)
        engine = ChatEngine(
            apiClient = apiClient,
            api = api,
            store = store,
            messageSync = messageSync,
            conversationWatches = conversationWatches,
            presence = presence,
            appVersion = application.getString(R.string.x_app_version),
            latencyEnabled = { settings.snapshot().showLatency },
            onSessionInvalidated = { reason ->
                // 会话被撤销：先停服务与登录态，再通知界面跳转登录页；
                // 不清空 store 的 sessionInvalidated 标记（engine 在回调后写入）。
                stopMessaging(application)
                runCatching { pushRegistration.unregister() }
                val cacheAccount = messageCacheAccount()
                session.clear()
                scope.launch {
                    messageCache.clearAccount(cacheAccount)
                    chatListCache.clearAccount(cacheAccount)
                }
                net.paigu.chahua.data.local.ChatListSyncClock.reset()
                messageSync.reset(clearPersisted = true)
                conversationWatches.reset()
                presence.reset()
                store.clear()
                // 会话被撤销后队列里的消息已无意义，连磁盘副本一起清掉。
                scope.launch { runCatching { outbox.reset(cacheAccount) } }
                AppLog.w("AppGraph", "session invalidated: $reason")
            },
            onConversationListStale = { syncManager.scheduleRefresh() },
        )
        pushRegistration = PushRegistration(application, api, session, settings)
        outbox = net.paigu.chahua.data.outbox.MessageOutbox(
            api = api,
            engine = engine,
            store = net.paigu.chahua.data.outbox.OutboxStore(
                java.io.File(application.filesDir, "outbox"),
            ),
            resolver = application.contentResolver,
            accountKey = ::messageCacheAccount,
            scope = scope,
        )
        // 启动时恢复上次没发完的队列（上传状态作废，附件会重新上传）。
        scope.launch { runCatching { outbox.restore() } }
        engine.onConnected = {
            scope.launch { syncManager.syncAll() }
            // 重连后立刻重试队列里失败的消息（退避时间清空）。
            outbox.onReconnected()
        }
        // 旧协议事件的统一解码与落库（消息 / 同步 / 未读事件已由引擎先行路由）。
        engine.extraEventDispatcher = { type, params ->
            val event = net.paigu.chahua.data.realtime.RealtimeEvents.decode(type, params)
            store.onRealtimeEvent(event)
            when (event) {
                is net.paigu.chahua.data.realtime.RealtimeEvent.MembershipMessagePolicyChanged ->
                    syncManager.scheduleRefresh()

                is net.paigu.chahua.data.realtime.RealtimeEvent.ReadReceiptChanged -> {
                    val payload = event.payload
                    // 事件只携带“已读游标前进/隐私变化”的失效信号，游标本身仍走 REST。
                    if (payload.privacyChanged != true) {
                        scope.launch {
                            runCatching { api.readReceipt(payload.chatId, payload.threadRootId) }
                                .onSuccess { store.setReadReceipt(payload.chatId, it.lastReadMessageId) }
                        }
                    }
                }

                else -> Unit
            }
        }
        imageLoader = buildImageLoader(application, session)
        stickerPrecache = StickerPrecache(application, api, session, imageLoader)
        // 视频缓存：预缓存与播放共用；只有服务端同源地址才带鉴权头。
        VideoCache.init(
            context = application,
            userAgent = application.getString(R.string.x_user_agent),
            headersFor = session::authHeadersFor,
        )
    }

    /**
     * 会话列表变化（实时新消息、未读、改名、归档）防抖落盘。
     *
     * 冷启动时 [ChatListViewModel] 用这份快照铺底，切标签也不再每次都空等网络。
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeChatListCache() {
        scope.launch {
            combine(store.chats, store.threads) { chats, threads -> chats to threads }
                .debounce(CHAT_LIST_CACHE_DEBOUNCE_MS)
                .collect { (chats, threads) ->
                    if (chats.isEmpty() && threads.isEmpty()) return@collect
                    val key = messageCacheAccount()
                    runCatching { chatListCache.saveChats(key, chats, threads) }
                }
        }
    }

    /**
     * 消息缓存目录的账号标识：服务器 host + uid。
     *
     * 不含鉴权信息；同一服务器同一账号换设备仍会重新建立缓存（本地缓存不跨设备）。
     */
    fun messageCacheAccount(): String {
        val snapshot = session.snapshot()
        return "${net.paigu.chahua.data.Diagnostics.hostOf(snapshot.serverUrl)}-${snapshot.me?.uid ?: -1}"
    }

    /** 启动后台消息 Service（前台服务，负责 WebSocket 收发与推送通知）。 */
    fun startMessaging(context: Context) {
        val intent = Intent(context, ChatMessagingService::class.java)
        ContextCompat.startForegroundService(context, intent)
    }

    /** 进入 App 后触发表情包预缓存（后台执行，失败静默，下次进入自动重试）。 */
    fun startStickerPrecache() {
        stickerPrecache.start()
    }

    /** 登录态下补齐 FCM 推送订阅（后台执行，失败静默；令牌刷新由 FCM 回调上报）。 */
    fun registerPushNotifications() {
        scope.launch {
            runCatching { pushRegistration.registerIfPossible() }
        }
    }

    fun stopMessaging(context: Context) {
        context.stopService(Intent(context, ChatMessagingService::class.java))
    }

    /** 只切换“常驻通知”的显示/隐藏，不停止后台服务。 */
    fun setPersistentNotification(context: Context, enabled: Boolean) {
        // 服务会按当前“常驻通知”设置自动显示/隐藏，这里只需保证服务在运行。
        startMessaging(context)
    }

    private fun buildImageLoader(context: Context, session: SessionManager): ImageLoader {
        val authInterceptor = Interceptor { chain ->
            val request = chain.request()
            val headers = session.authHeadersFor(request.url)
            val builder = request.newBuilder().apply {
                headers.forEach { (k, v) -> header(k, v) }
            }
            chain.proceed(builder.build())
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .addInterceptor(ErrorLoggingInterceptor())
            .addInterceptor(UserAgentInterceptor(context.getString(R.string.x_user_agent)))
            .build()
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(client))
                add(GifDecoder.Factory())
                // 服务端默认头像为 noavatar.svg，需注册 SVG 解码器。
                add(SvgDecoder.Factory())
                // 仅 Android 12 以下注册 avif-coder 软解兜底 AVIF/HEIC，
                // 新设备不加载该解码器，完全走系统解码路径。
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    add(HeifDecoder.Factory())
                }
            }
            .crossfade(true)
            .logger(DebugLogger())
            .build()
    }
}

/** 会话列表落盘的防抖窗口：实时消息密集时避免每条都写一次 JSON。 */
private const val CHAT_LIST_CACHE_DEBOUNCE_MS = 800L
