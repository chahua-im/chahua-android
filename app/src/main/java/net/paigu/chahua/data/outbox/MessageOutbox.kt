package net.paigu.chahua.data.outbox

import android.content.ContentResolver
import android.net.Uri
import java.io.IOException
import java.time.Instant
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.paigu.chahua.data.ApiException
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.ChatApi
import net.paigu.chahua.data.ChatEngine
import net.paigu.chahua.data.models.UploadUrlRequest

/**
 * 待发队列。
 *
 * 与 PWA 的 MessageOutbox 对齐的核心语义：
 * - **同会话同话题串行**：同一 `chatId|threadId` 同时只有一条在发送，保证上屏顺序；
 * - **失败退避重试**：1s 起翻倍、封顶 30s；只有可重试的错误（网络、超时、5xx/429）
 *   才自动重试，4xx 语义错误（如发言受限）停在那里等用户处理；
 * - **幂等键不变**：整条记录生命周期内 `clientGeneratedId` 固定，重试由服务端去重；
 * - **附件先传后发**：上传成功就记住 `uploadedIds`，重试时不再重复上传。
 *
 * 与 PWA 的差异（Android 端更强的部分）：队列会持久化到磁盘，进程重启后恢复；
 * 每条记录带上传进度，气泡上能画进度环。
 */
class MessageOutbox(
    private val api: ChatApi,
    private val engine: ChatEngine,
    private val store: OutboxStore,
    private val resolver: ContentResolver,
    private val accountKey: () -> String,
    private val scope: CoroutineScope,
) {

    private val _entries = MutableStateFlow<List<OutboxEntry>>(emptyList())
    val entries: StateFlow<List<OutboxEntry>> = _entries.asStateFlow()

    /** 正在处理（上传/发送）的记录 ID，避免重复启动。 */
    private val inFlight = mutableSetOf<String>()

    private var loaded = false

    /** 启动时恢复磁盘队列；同一账号只加载一次。 */
    suspend fun restore() {
        if (loaded) return
        loaded = true
        val restored = runCatching { store.load(accountKey()) }.getOrDefault(emptyList())
        // 重启后进程内的上传状态作废：未确认上传的附件重新上传，失败的清掉退避时间立即重试。
        val normalized = restored.map { entry ->
            entry.copy(
                state = OutboxState.QUEUED.name,
                uploadProgress = null,
                nextAttemptAt = null,
            )
        }
        _entries.value = normalized
        persist()
        pump()
    }

    /** 切换账号/退出登录时清空内存与磁盘队列。 */
    suspend fun reset(accountKey: String? = null) {
        inFlight.clear()
        _entries.value = emptyList()
        loaded = false
        if (accountKey != null) runCatching { store.clearAccount(accountKey) }
    }

    /** 入队并立即尝试发送。 */
    fun submit(entry: OutboxEntry) {
        if (_entries.value.any { it.clientGeneratedId == entry.clientGeneratedId }) return
        _entries.update { it + entry }
        persist()
        pump()
    }

    /** 用户手动重试一条失败记录：清掉退避时间与错误。 */
    fun retry(clientGeneratedId: String) {
        _entries.update { list ->
            list.map {
                if (it.clientGeneratedId == clientGeneratedId) {
                    it.copy(state = OutboxState.QUEUED.name, error = null, nextAttemptAt = null)
                } else {
                    it
                }
            }
        }
        persist()
        pump()
    }

    /** 撤回一条还没发出去的记录（服务端不知道它，直接丢弃）。 */
    fun cancel(clientGeneratedId: String) {
        _entries.update { list -> list.filterNot { it.clientGeneratedId == clientGeneratedId } }
        persist()
    }

    /** 断线重连后立刻重试所有可重试的记录。 */
    fun onReconnected() {
        _entries.update { list ->
            list.map { entry ->
                if (entry.state == OutboxState.FAILED.name) {
                    entry.copy(nextAttemptAt = null, state = OutboxState.QUEUED.name)
                } else {
                    entry
                }
            }
        }
        persist()
        pump()
    }

    /** 某会话/话题的待发记录（按创建时间升序）。 */
    fun entriesFor(chatId: String, threadId: String?): List<OutboxEntry> = _entries.value
        .filter { it.chatId == chatId && it.threadId == threadId }
        .sortedBy { it.createdAt }

    // ---- 调度 ----

    private fun pump() {
        scope.launch {
            val now = System.currentTimeMillis()
            val busyKeys = mutableSetOf<String>()
            _entries.value.forEach { entry ->
                if (entry.clientGeneratedId in inFlight) {
                    busyKeys += entry.queueKey
                }
            }
            val ready = _entries.value.filter { entry ->
                entry.clientGeneratedId !in inFlight &&
                    entry.state != OutboxState.UPLOADING.name &&
                    entry.state != OutboxState.SENDING.name &&
                    (entry.nextAttemptAt ?: 0L) <= now
            }
            ready.forEach { entry ->
                if (entry.queueKey in busyKeys) return@forEach
                busyKeys += entry.queueKey
                inFlight += entry.clientGeneratedId
                scope.launch {
                    process(entry)
                }
            }
        }
    }

    private suspend fun process(entry: OutboxEntry) {
        try {
            val uploaded = entry.uploadedIds.toMutableList()
            if (entry.pendingAttachments.isNotEmpty()) {
                updateEntry(entry.clientGeneratedId) {
                    it.copy(state = OutboxState.UPLOADING.name, error = null)
                }
                val total = entry.attachments.size.toFloat().coerceAtLeast(1f)
                entry.attachments.drop(uploaded.size).forEachIndexed { index, attachment ->
                    val done = uploaded.size + index
                    val id = upload(attachment) { fraction ->
                        updateEntry(entry.clientGeneratedId) {
                            it.copy(
                                state = OutboxState.UPLOADING.name,
                                uploadProgress = ((done + fraction) / total).coerceIn(0f, 1f),
                            )
                        }
                    }
                    uploaded += id
                    updateEntry(entry.clientGeneratedId) {
                        it.copy(
                            uploadedIds = uploaded.toList(),
                            uploadProgress = ((uploaded.size) / total).coerceIn(0f, 1f),
                        )
                    }
                }
            }

            updateEntry(entry.clientGeneratedId) {
                it.copy(state = OutboxState.SENDING.name, uploadProgress = 1f, error = null)
            }
            val result = engine.sendMessage(
                chatId = entry.chatId,
                text = entry.text,
                replyToId = entry.replyToId,
                replyRootId = entry.threadId,
                attachmentIds = uploaded.toList(),
                messageType = outgoingMessageType(entry),
                stickerId = entry.stickerId,
                clientGeneratedId = entry.clientGeneratedId,
                metadata = entry.metadata,
            )
            result.fold(
                onSuccess = {
                    // 服务端确认后由 server 消息接替本地气泡，队列里这条可以移除。
                    _entries.update { list ->
                        list.filterNot { item -> item.clientGeneratedId == entry.clientGeneratedId }
                    }
                    persist()
                },
                onFailure = { markFailed(entry, it) },
            )
        } catch (e: Throwable) {
            markFailed(entry, e)
        } finally {
            inFlight -= entry.clientGeneratedId
            pump()
        }
    }

    /**
     * 文件类消息必须用 `file` 类型且不能带文字（服务端约束）；
     * 文字已在入队时按「先文字后文件」拆成两条记录，这里只按第一条附件定类型。
     */
    private fun outgoingMessageType(entry: OutboxEntry): String = when {
        entry.stickerId != null -> "sticker"
        entry.messageType == "file" -> "file"
        entry.attachments.all { it.kind == "voice" } && entry.attachments.isNotEmpty() -> "audio"
        else -> entry.messageType.ifBlank { "text" }
    }

    private suspend fun upload(attachment: OutboxAttachment, onProgress: (Float) -> Unit): String {
        val uri = Uri.parse(attachment.uri)
        val mime = attachment.mimeType.ifBlank {
            resolver.getType(uri) ?: "application/octet-stream"
        }
        val size = attachment.size ?: resolver.openInputStream(uri)?.use { it.available().toLong() }
        val upload = api.uploadUrl(
            UploadUrlRequest(
                filename = attachment.name.ifBlank { "file_${System.currentTimeMillis()}" },
                contentType = mime,
                size = size ?: 0L,
                width = attachment.width,
                height = attachment.height,
            ),
        )
        api.uploadStreamWithProgress(
            uploadUrl = upload.uploadUrl,
            headers = upload.uploadHeaders,
            content = {
                resolver.openInputStream(uri)
                    ?: throw IllegalStateException("cannot read attachment")
            },
            contentType = mime,
            contentLength = size,
        ) { written, total ->
            if (total > 0) onProgress((written.toFloat() / total.toFloat()).coerceIn(0f, 1f))
        }
        return upload.attachmentId
    }

    private fun markFailed(entry: OutboxEntry, error: Throwable) {
        val attempts = entry.attempts + 1
        val retryable = isRetryable(error)
        val backoff = min(30_000L, 1_000L * (1L shl min(attempts - 1, 5)))
        AppLog.w(TAG, "outbox send failed (attempt $attempts, retryable=$retryable): ${error.message}")
        updateEntry(entry.clientGeneratedId) {
            it.copy(
                state = OutboxState.FAILED.name,
                attempts = attempts,
                error = error.message,
                uploadProgress = if (retryable) it.uploadProgress else null,
                nextAttemptAt = if (retryable) System.currentTimeMillis() + backoff else null,
            )
        }
        if (retryable) {
            scope.launch {
                delay(backoff)
                pump()
            }
        }
    }

    /**
     * 可重试判定：
     * - 网络层 IO / 超时；
     * - 408 / 429 / 5xx；
     * - 其余 4xx（发言受限、内容非法、成员关系变化…）不重试，交给用户处理。
     */
    private fun isRetryable(error: Throwable): Boolean = when (error) {
        is ApiException -> error.statusCode == 408 || error.statusCode == 429 || error.statusCode >= 500
        is IOException -> true
        else -> false
    }

    private fun updateEntry(clientGeneratedId: String, transform: (OutboxEntry) -> OutboxEntry) {
        _entries.update { list ->
            list.map { if (it.clientGeneratedId == clientGeneratedId) transform(it) else it }
        }
        persist()
    }

    private fun persist() {
        val snapshot = _entries.value
        val key = accountKey()
        scope.launch { runCatching { store.save(key, snapshot) } }
    }

    /** 生成一条文字记录（供 UI 层组合出完整入队参数）。 */
    fun textEntry(
        chatId: String,
        threadId: String?,
        text: String,
        replyToId: String?,
        metadata: net.paigu.chahua.data.models.MessageMetadataInputDto? = null,
    ): OutboxEntry = OutboxEntry(
        clientGeneratedId = newClientGeneratedId(),
        chatId = chatId,
        threadId = threadId,
        messageType = "text",
        text = text,
        replyToId = replyToId,
        metadata = metadata,
        createdAt = Instant.now().toString(),
    )

    fun newClientGeneratedId(): String = "android-${java.util.UUID.randomUUID()}"

    private companion object {
        const val TAG = "Outbox"
    }
}
