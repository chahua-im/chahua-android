package net.paigu.chahua.data.local

/**
 * 会话列表的「最近一次成功同步」时间。
 *
 * 主页的 Fragment 每次切标签都会重建，ViewModel 里的状态活不过切页，
 * 所以「这份列表够不够新」必须放在进程级；按账号 key 隔离，切号 / 登出后自然失效。
 *
 * 语义：窗口内不再请求服务器，直接吃内存 + 磁盘缓存；超过窗口或用户手动刷新才回源。
 * 实时通道（新消息、会话变更）本来就会更新 store，不会因为跳过请求而停更。
 */
object ChatListSyncClock {

    /** 数据新鲜度窗口：窗口内切标签 / 重进主页都不再请求列表接口。 */
    const val FRESH_WINDOW_MS = 5 * 60_000L

    @Volatile
    private var accountKey: String? = null

    @Volatile
    private var chatsAt: Long = 0L

    @Volatile
    private var threadsAt: Long = 0L

    @Volatile
    private var archivedAt: Long = 0L

    @Volatile
    private var friendsAt: Long = 0L

    @Volatile
    private var requestsAt: Long = 0L

    fun chatsFresh(key: String): Boolean = fresh(key, chatsAt)

    fun threadsFresh(key: String): Boolean = fresh(key, threadsAt)

    fun archivedFresh(key: String): Boolean = fresh(key, archivedAt)

    fun friendsFresh(key: String): Boolean = fresh(key, friendsAt)

    fun requestsFresh(key: String): Boolean = fresh(key, requestsAt)

    /** 标记群聊列表刚同步过；[at] 用于从磁盘快照的 `savedAt` 续上新鲜度。 */
    @Synchronized
    fun markChats(key: String, at: Long = System.currentTimeMillis()) {
        switchAccount(key)
        chatsAt = at
    }

    @Synchronized
    fun markThreads(key: String, at: Long = System.currentTimeMillis()) {
        switchAccount(key)
        threadsAt = at
    }

    @Synchronized
    fun markArchived(key: String, at: Long = System.currentTimeMillis()) {
        switchAccount(key)
        archivedAt = at
    }

    @Synchronized
    fun markFriends(key: String, at: Long = System.currentTimeMillis()) {
        switchAccount(key)
        friendsAt = at
    }

    @Synchronized
    fun markRequests(key: String, at: Long = System.currentTimeMillis()) {
        switchAccount(key)
        requestsAt = at
    }

    /** 切号 / 登出 / 换服务器后重置，避免把上一个账号的新鲜度带过去。 */
    @Synchronized
    fun reset() {
        accountKey = null
        chatsAt = 0L
        threadsAt = 0L
        archivedAt = 0L
        friendsAt = 0L
        requestsAt = 0L
    }

    private fun switchAccount(key: String) {
        if (accountKey != key) {
            accountKey = key
            chatsAt = 0L
            threadsAt = 0L
            archivedAt = 0L
            friendsAt = 0L
            requestsAt = 0L
        }
    }

    private fun fresh(key: String, at: Long): Boolean {
        if (accountKey != key || at <= 0L) return false
        val age = System.currentTimeMillis() - at
        return age in 0 until FRESH_WINDOW_MS
    }
}
