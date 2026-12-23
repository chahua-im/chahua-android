package net.paigu.chahua.core

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import coil3.EventListener
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import coil3.util.DebugLogger
import coil3.gif.GifDecoder
import com.github.awxkee.avifcoil.decoder.HeifDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.paigu.chahua.data.ApiClient
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.CacheCatalog
import net.paigu.chahua.data.CacheLimits
import net.paigu.chahua.data.ChatApi
import net.paigu.chahua.data.ChatEngine
import net.paigu.chahua.data.ChatStore
import net.paigu.chahua.data.DownloadManager
import net.paigu.chahua.data.ErrorLoggingInterceptor
import net.paigu.chahua.data.PushRegistration
import net.paigu.chahua.data.SessionManager
import net.paigu.chahua.data.SettingsManager
import net.paigu.chahua.data.shouldAutoPrecacheStickers
import net.paigu.chahua.data.StickerPrecache
import net.paigu.chahua.data.SyncManager
import net.paigu.chahua.data.UserAgentInterceptor
import net.paigu.chahua.data.VideoCache
import net.paigu.chahua.data.VoiceCache
import net.paigu.chahua.data.local.LocalCacheStore
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.realtime.ConversationWatchManager
import net.paigu.chahua.data.realtime.MessageSyncManager
import net.paigu.chahua.data.realtime.PrefsSyncCursorStore
import net.paigu.chahua.data.realtime.PresenceManager
import net.paigu.chahua.service.ChatMessagingService
import net.paigu.chahua.R
import net.paigu.chahua.ui.media.MediaSaver
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 图片缓存分组：普通聊天图片有上限，头像 / 表情包使用独立缓存。 */
enum class ImageCacheGroup { GENERAL, STABLE }

/**
 * 轻量手动依赖注入容器：应用启动时初始化一次，供 ViewModel / Service / 图片加载共享。
 */
object AppGraph {

    /** 沿用 Coil 在 Android 上的默认缓存目录，升级后仍可复用已有普通图片缓存。 */
    private const val CHAT_IMAGE_CACHE_DIR = "coil3_disk_cache"
    private const val STABLE_IMAGE_CACHE_DIR = "stable_image_cache"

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

    /** 头像、表情包等几乎不变的图片使用独立 ImageLoader 和独立磁盘缓存。 */
    lateinit var stableImageLoader: ImageLoader
        private set

    /** 聊天图片的 ImageLoader 可能因修改缓存上限被重建，Compose 通过它自动换用新实例。 */
    private val _chatImageLoader = MutableStateFlow<ImageLoader?>(null)
    val chatImageLoader: StateFlow<ImageLoader?> = _chatImageLoader.asStateFlow()

    lateinit var stickerPrecache: StickerPrecache
        private set

    /** 会话列表、好友、好友申请和完整聊天记录的 SQLite 本地缓存。 */
    lateinit var localCache: LocalCacheStore
        private set

    /** 待发队列（持久化、串行、带重试与上传进度）。 */
    lateinit var outbox: net.paigu.chahua.data.outbox.MessageOutbox
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun init(application: Application) {
        app = application
        CacheCatalog.init(application)
        session = SessionManager(application)
        settings = SettingsManager(application)
        apiClient = ApiClient(session, application)
        api = ChatApi(apiClient, session)
        DownloadManager.init(application) { url, fileName, mime, onProgress ->
            MediaSaver.downloadFile(application, url, fileName, mime, onProgress)
        }
        store = ChatStore()
        store.currentUid = { session.snapshot().me?.uid ?: -1 }
        localCache = LocalCacheStore(application)
        // 旧版 JSON 缓存一次性导入 SQLite；导入失败的损坏文件允许丢弃（缓存本身可重建）。
        runCatching {
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                localCache.importLegacyJsonCaches(application.filesDir)
            }
            File(application.filesDir, "message-cache").deleteRecursively()
            File(application.filesDir, "chat-list-cache").deleteRecursively()
        }
        observeChatListCache()
        observeMessageCache()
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
                scope.launch { localCache.clearAccount(cacheAccount) }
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
        val initialSettings = settings.snapshot()
        imageLoader = buildImageLoader(
            application,
            session,
            buildDiskCache(
                application,
                CHAT_IMAGE_CACHE_DIR,
                CacheLimits.bytesFromMb(initialSettings.chatImageCacheLimitMb),
            ),
            ImageCacheGroup.GENERAL,
        )
        _chatImageLoader.value = imageLoader
        stableImageLoader = buildImageLoader(
            application,
            session,
            buildDiskCache(application, STABLE_IMAGE_CACHE_DIR, Long.MAX_VALUE),
            ImageCacheGroup.STABLE,
        )
        stickerPrecache = StickerPrecache(application, api, session, stableImageLoader)
        // 视频缓存：预缓存与播放共用；只有服务端同源地址才带鉴权头。
        VideoCache.init(
            context = application,
            userAgent = application.getString(R.string.x_user_agent),
            headersFor = session::authHeadersFor,
            maxCacheBytes = CacheLimits.bytesFromMb(initialSettings.videoCacheLimitMb),
        )
        VoiceCache.init(
            context = application,
            client = apiClient.okHttpClient,
            headersFor = session::authHeadersFor,
            maxCacheBytes = CacheLimits.bytesFromMb(initialSettings.voiceCacheLimitMb),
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
                    runCatching { localCache.saveChats(key, chats, threads) }
                }
        }
    }

    private val messageCacheJobs = ConcurrentHashMap<String, Job>()
    private val dirtyMessageTimelines = ConcurrentHashMap.newKeySet<String>()

    /**
     * 全局消息写穿：不再依赖聊天页 ViewModel 存活，后台会话收到的新消息、编辑、
     * 撤回、追加的老历史都会进入 SQLite。每个时间线防抖一次写盘。
     */
    private fun observeMessageCache() {
        scope.launch {
            var previous: Map<String, List<MessageDto>> = emptyMap()
            store.messages.collect { current ->
                current.forEach { (timelineKey, list) ->
                    if (list.isNotEmpty() && previous[timelineKey] != list) {
                        dirtyMessageTimelines.add(timelineKey)
                        scheduleMessageCacheWrite(timelineKey)
                    }
                }
                previous = current
            }
        }
    }

    private fun scheduleMessageCacheWrite(timelineKey: String) {
        messageCacheJobs[timelineKey]?.cancel()
        messageCacheJobs[timelineKey] = scope.launch {
            delay(MESSAGE_CACHE_WRITE_DEBOUNCE_MS)
            val list = store.messages.value[timelineKey] ?: return@launch
            if (list.isEmpty()) return@launch
            val (chatId, threadId) = parseTimelineKey(timelineKey)
            localCache.saveMessages(messageCacheAccount(), chatId, threadId, list)
            dirtyMessageTimelines.remove(timelineKey)
            messageCacheJobs.remove(timelineKey)
        }
    }

    /** 应用进入后台 / 离开前调用：立刻把还没落盘的脏时间线写入数据库。 */
    suspend fun flushMessageCache() {
        val keys = dirtyMessageTimelines.toList()
        if (keys.isEmpty()) return
        keys.forEach { key -> messageCacheJobs.remove(key)?.cancel() }
        val account = messageCacheAccount()
        val messages = store.messages.value
        keys.forEach { key ->
            val list = messages[key] ?: return@forEach
            if (list.isNotEmpty()) {
                val (chatId, threadId) = parseTimelineKey(key)
                localCache.saveMessages(account, chatId, threadId, list)
            }
        }
        dirtyMessageTimelines.removeAll(keys.toSet())
    }

    private fun parseTimelineKey(key: String): Pair<String, String?> {
        val index = key.indexOf(':')
        return if (index < 0) {
            key to null
        } else {
            key.substring(0, index) to key.substring(index + 1)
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
        if (!settings.snapshot().shouldAutoPrecacheStickers(isMeteredNetwork(app))) return
        stickerPrecache.start()
    }

    /** 表情预缓存开关或计费网络设置变化后调用：条件允许就补跑，否则停止当前轮。 */
    fun applyStickerPrecacheSettings() {
        if (settings.snapshot().shouldAutoPrecacheStickers(isMeteredNetwork(app))) {
            stickerPrecache.start()
        } else {
            stickerPrecache.cancel()
        }
    }

    fun imageLoaderFor(group: ImageCacheGroup): ImageLoader = when (group) {
        ImageCacheGroup.GENERAL -> imageLoader
        ImageCacheGroup.STABLE -> stableImageLoader
    }

    /**
     * 聊天图片缓存上限变更后调用：关闭旧缓存（释放 journal 锁），按新上限在同一目录重建
     * ImageLoader，并通过 [chatImageLoader] 通知 Compose 换用新实例。
     */
    @Synchronized
    fun applyChatImageCacheLimit() {
        val newLimitBytes = CacheLimits.bytesFromMb(settings.snapshot().chatImageCacheLimitMb)
        val previous = imageLoader
        previous.memoryCache?.clear()
        previous.diskCache?.shutdown()
        val diskCache = buildDiskCache(app, CHAT_IMAGE_CACHE_DIR, newLimitBytes)
        imageLoader = buildImageLoader(
            app,
            session,
            diskCache,
            ImageCacheGroup.GENERAL,
        )
        _chatImageLoader.value = imageLoader
        triggerDiskCacheTrim(diskCache)
    }

    /** 视频缓存上限变更后调用，保留已有缓存数据并按新上限重新打开 SimpleCache。 */
    fun applyVideoCacheLimit() {
        VideoCache.setMaxCacheBytes(CacheLimits.bytesFromMb(settings.snapshot().videoCacheLimitMb))
    }

    /** 语音缓存上限变更后调用，按新上限做 LRU 裁剪。 */
    fun applyVoiceCacheLimit() {
        VoiceCache.setMaxCacheBytes(CacheLimits.bytesFromMb(settings.snapshot().voiceCacheLimitMb))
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

    private fun buildDiskCache(
        context: Context,
        dirName: String,
        maxSizeBytes: Long,
    ): DiskCache = DiskCache.Builder()
        .directory(File(context.cacheDir, dirName).toOkioPath())
        .maxSizeBytes(maxSizeBytes)
        .build()

    /**
     * Coil 只在写入提交后的后台清理里按 maxSize 收缩。调低上限并重建缓存后，
     * 写一个临时条目触发清理，让已有缓存不必等到下一次正常图片写入才被裁剪。
     */
    private fun triggerDiskCacheTrim(diskCache: DiskCache) {
        val key = "__cache_limit_trim_${System.nanoTime()}"
        runCatching {
            val editor = diskCache.openEditor(key) ?: return
            editor.data.toFile().writeBytes(ByteArray(1))
            editor.commit()
            diskCache.remove(key)
        }
    }

    private fun buildImageLoader(
        context: Context,
        session: SessionManager,
        diskCache: DiskCache,
        cacheGroup: ImageCacheGroup,
    ): ImageLoader {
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
            .diskCache(diskCache)
            .eventListener(object : EventListener() {
                override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                    val url = request.data as? String ?: return
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        CacheCatalog.recordImage(url, stable = cacheGroup == ImageCacheGroup.STABLE)
                    }
                }
            })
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

/** 会话列表落库的防抖窗口：实时消息密集时避免每次变化都写数据库。 */
private const val CHAT_LIST_CACHE_DEBOUNCE_MS = 800L

/** 消息写库的防抖窗口；页面退后台时会强制 flush。 */
private const val MESSAGE_CACHE_WRITE_DEBOUNCE_MS = 500L
