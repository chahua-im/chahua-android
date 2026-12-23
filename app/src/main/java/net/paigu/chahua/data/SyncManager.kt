package net.paigu.chahua.data

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 会话列表元数据同步。
 *
 * 自消息增量同步接入后，消息本身不再由这里全量重拉；这里只负责会话列表 / 话题列表的
 * **元数据**（群名、头像、成员关系、最后一条消息指针等 REST 投影）。触发点：
 * - 首次连接与回前台：`syncAll()`；
 * - 入群 / 退群 / 话题订阅变化等实时事件：`scheduleRefresh()`（合并 300ms 内的多次触发）。
 *
 * 失败静默：实时连接与消息同步不依赖这里成功。
 */
class SyncManager(
    private val api: ChatApi,
    private val store: ChatStore,
    private val scope: CoroutineScope,
) {

    private val mutex = Mutex()
    private val refreshScheduled = AtomicBoolean(false)
    private var refreshJob: Job? = null

    /** 立即刷新会话与话题列表（失败静默）。 */
    suspend fun syncAll() {
        mutex.withLock {
            runCatching { store.setChats(api.chats(limit = 100).chats) }
            runCatching { store.setThreads(api.threads(limit = 100).threads) }
        }
    }

    /** 合并短时间内的多次刷新请求。 */
    fun scheduleRefresh() {
        if (!refreshScheduled.compareAndSet(false, true)) return
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(300)
            refreshScheduled.set(false)
            runCatching { syncAll() }
        }
    }

    fun cancel() {
        refreshJob?.cancel()
        refreshScheduled.set(false)
    }
}
