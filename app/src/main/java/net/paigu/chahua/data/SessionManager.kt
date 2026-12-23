package net.paigu.chahua.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import net.paigu.chahua.R
import net.paigu.chahua.data.models.MeResponse
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "chahua_session")

/**
 * 登录会话管理：服务器地址、登录 key（JWT 或开发模式 UID）、客户端 ID、当前用户信息，
 * 以及同一设备上保存的多个已登录账号（[AccountSummary]）。
 *
 * 认证策略与后端一致：
 * - 输入为 JWT 时使用 `Authorization: Bearer <jwt>`；
 * - 否则视为开发模式 UID，使用 `X-User-Id` + `X-Client-Id` 头（AUTH_METHOD=UIDHeader）。
 *
 * 多账号：顶层 `server_url` / `auth_key` / `auth_mode` / `me_json` 始终表示「当前登录态」，
 * `accounts` 只是同一设备上保存的其它账号凭证，切换账号就是把顶层键替换成目标账号的那一份。
 * 账号 key 为 `<server host>#<uid>`，与消息磁盘缓存的账号目录口径一致。
 */
class SessionManager(context: Context) {

    companion object {
        /** 默认后端端URL。 */
        const val DEFAULT_SERVER_URL = "https://chahui.app/_api"

        /**
         * 页面域（PWA 站点源）。
         *
         * 站内链接（消息永久链接 `/m/{encoded}`、会话深链 `/chats/chat/{id}`、
         * 邀请链接 `/chats/join/{code}`）一律使用页面域，而不是带 `/_api` 的 API 域：
         * 分享出去的链接要在浏览器里能直接打开，并且与 App Links / assetlinks.json 的
         * host 声明保持一致。
         */
        const val PAGE_ORIGIN = "https://chahua.app"

        fun looksLikeJwt(input: String): Boolean {
            val s = input.trim()
            return s.count { it == '.' } == 2 && s.split('.').all { it.isNotBlank() }
        }
    }

    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val SERVER_URLS = stringPreferencesKey("server_urls")
        val AUTH_KEY = stringPreferencesKey("auth_key")
        val AUTH_MODE = stringPreferencesKey("auth_mode") // "jwt" | "uid"
        val CLIENT_ID = stringPreferencesKey("client_id")
        val ME_JSON = stringPreferencesKey("me_json")

        /** 已保存的账号列表（JSON 数组，元素见 [AccountRecord]）。 */
        val ACCOUNTS = stringPreferencesKey("accounts")

        /** 当前账号的 key（`<server host>#<uid>`）。 */
        val ACTIVE_ACCOUNT = stringPreferencesKey("active_account")
    }

    /** 账号列表里的一条记录：切换账号所需的全部信息，UI 不直接解码 me。 */
    data class AccountSummary(
        val key: String,
        val serverUrl: String,
        val uid: Int,
        val username: String,
        val avatarUrl: String?,
        val active: Boolean,
    )

    data class SessionState(
        val serverUrl: String = DEFAULT_SERVER_URL,
        val serverUrls: List<String> = emptyList(),
        val authKey: String? = null,
        val isJwt: Boolean = false,
        val clientId: String? = null,
        val me: MeResponse? = null,
        /** 同一设备上已保存的全部账号（含当前账号），顺序为添加顺序，最后一个最近添加。 */
        val accounts: List<AccountSummary> = emptyList(),
    ) {
        val hasSession: Boolean get() = !authKey.isNullOrBlank()
    }

    private val json = ApiJson.instance
    // 必须早于下面的 init（flow 收集）初始化，否则首帧 map 可能读到未初始化的序列化器。
    private val accountRecordListSerializer = ListSerializer(AccountRecord.serializer())
    private val appContext = context.applicationContext
    private val prefs = appContext.dataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 客户端 ID（UUID），构造时同步创建，保证首个请求即可携带。 */
    val clientId: String = runBlocking {
        prefs.data.first()[Keys.CLIENT_ID] ?: UUID.randomUUID().toString().also {
            prefs.edit { p -> p[Keys.CLIENT_ID] = it }
        }
    }

    /** 当前会话状态流。 */
    val sessionState: Flow<SessionState> = prefs.data.map { p -> stateFrom(p) }

    /**
     * 把 DataStore 的原始键解析成 [SessionState]。
     *
     * 写操作完成后也用它在内存里刷新 [snapshot]，保证 flow 与快照的推导口径一致
     * （尤其是 [SessionState.accounts] 的 active 标记）。
     */
    private fun stateFrom(p: Preferences): SessionState {
        val serverUrl = p[Keys.SERVER_URL] ?: DEFAULT_SERVER_URL
        val storedUrls = p[Keys.SERVER_URLS]
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            ?.distinct()
            .orEmpty()
        val authKey = p[Keys.AUTH_KEY]
        val me = decodeMe(p[Keys.ME_JSON])
        // 顶层登录键就是「当前是谁登录」的唯一真相：active 标记以它为准，
        // active_account 仅在顶层缺少 me 时兜底。
        val currentKey = if (!authKey.isNullOrBlank() && me != null) {
            accountKey(serverUrl, me.uid)
        } else {
            null
        }
        val activeKey = currentKey ?: p[Keys.ACTIVE_ACCOUNT]
        val records = decodeAccounts(p[Keys.ACCOUNTS])
        val accounts = buildList {
            records.forEach { record ->
                add(
                    AccountSummary(
                        key = record.key,
                        serverUrl = record.serverUrl,
                        uid = record.me?.uid ?: -1,
                        username = record.me?.username.orEmpty(),
                        avatarUrl = record.me?.avatarUrl,
                        active = record.key == activeKey,
                    ),
                )
            }
            // 升级前的旧版单账号数据只写了顶层键：先补一个展示用的条目，
            // 下次 setMe / 切换账号时就会自然落进 accounts 列表。
            if (currentKey != null && me != null && records.none { it.key == currentKey }) {
                add(
                    0,
                    AccountSummary(
                        key = currentKey,
                        serverUrl = serverUrl,
                        uid = me.uid,
                        username = me.username,
                        avatarUrl = me.avatarUrl,
                        active = true,
                    ),
                )
            }
        }
        return SessionState(
            serverUrl = serverUrl,
            serverUrls = if (serverUrl in storedUrls) storedUrls else storedUrls + serverUrl,
            authKey = authKey,
            isJwt = p[Keys.AUTH_MODE] == "jwt",
            clientId = p[Keys.CLIENT_ID],
            me = me,
            accounts = accounts,
        )
    }

    /** 供非挂起场景（如请求拦截器）读取的最近一次会话快照。 */
    @Volatile
    private var snapshot: SessionState = SessionState()

    init {
        scope.launch {
            sessionState.collect { snapshot = it }
        }
    }

    suspend fun current(): SessionState = sessionState.first()

    fun snapshot(): SessionState = snapshot

    /** 获取（或创建）客户端 ID。 */
    suspend fun clientId(): String {
        val existing = prefs.data.first()[Keys.CLIENT_ID]
        if (!existing.isNullOrBlank()) return existing
        val id = UUID.randomUUID().toString()
        prefs.edit { p -> p[Keys.CLIENT_ID] = id }
        return id
    }

    /** 保存用户输入的 key（自动判断 JWT / UID）。 */
    suspend fun saveKey(input: String) {
        val key = input.trim()
        val mode = if (looksLikeJwt(key)) "jwt" else "uid"
        prefs.edit { p ->
            p[Keys.AUTH_KEY] = key
            p[Keys.AUTH_MODE] = mode
        }
        snapshot = snapshot.copy(authKey = key, isJwt = mode == "jwt")
    }

    /** 保存升级得到的 JWT。 */
    suspend fun saveJwt(token: String) {
        prefs.edit { p ->
            p[Keys.AUTH_KEY] = token.trim()
            p[Keys.AUTH_MODE] = "jwt"
        }
        snapshot = snapshot.copy(authKey = token.trim(), isJwt = true)
    }

    /**
     * 保存当前用户信息，并按 key = `<host>#<uid>` 把 (服务器, 凭证, 用户信息)
     * 写进多账号列表，同时把这个账号标记为当前账号。
     *
     * 旧版单账号数据升级后 accounts 还是空的，这里第一次 setMe 就会自然补齐，
     * 不需要单独的迁移步骤。
     */
    suspend fun setMe(me: MeResponse) {
        var newState: SessionState? = null
        prefs.edit { p ->
            val serverUrl = p[Keys.SERVER_URL] ?: DEFAULT_SERVER_URL
            val authKey = p[Keys.AUTH_KEY].orEmpty()
            val isJwt = p[Keys.AUTH_MODE] == "jwt"
            val key = accountKey(serverUrl, me.uid)
            val existing = decodeAccounts(p[Keys.ACCOUNTS])
            val record = AccountRecord(
                key = key,
                serverUrl = serverUrl,
                authKey = authKey,
                isJwt = isJwt,
                me = me,
                // 更新已有账号时保留首次添加时间：列表顺序即添加顺序，最后一个最近添加。
                addedAt = existing.firstOrNull { it.key == key }?.addedAt
                    ?: System.currentTimeMillis(),
            )
            val records = if (existing.any { it.key == key }) {
                existing.map { if (it.key == key) record else it }
            } else {
                existing + record
            }
            p[Keys.ME_JSON] = json.encodeToString(MeResponse.serializer(), me)
            p[Keys.ACCOUNTS] = encodeAccounts(records)
            p[Keys.ACTIVE_ACCOUNT] = key
            newState = stateFrom(p)
        }
        snapshot = newState ?: snapshot.copy(me = me)
    }

    suspend fun setServerUrl(url: String) {
        val normalized = normalizeServerUrl(url)
        val urls = readServerUrls().let { existing ->
            if (normalized in existing) existing else existing + normalized
        }
        prefs.edit { p ->
            p[Keys.SERVER_URL] = normalized
            p[Keys.SERVER_URLS] = urls.joinToString("\n")
        }
        snapshot = snapshot.copy(serverUrl = normalized, serverUrls = urls)
    }

    /** 新增一个服务器地址到列表（不切换当前服务器）。返回是否真正新增。 */
    suspend fun addServerUrl(url: String): Boolean {
        val normalized = normalizeServerUrl(url)
        val existing = readServerUrls()
        if (normalized in existing) return false
        val urls = existing + normalized
        prefs.edit { p -> p[Keys.SERVER_URLS] = urls.joinToString("\n") }
        snapshot = snapshot.copy(serverUrls = urls)
        return true
    }

    /** 从列表删除服务器地址；若删除的是当前地址，则切换到列表中第一个（或默认地址）。 */
    suspend fun removeServerUrl(url: String) {
        val normalized = normalizeServerUrl(url)
        val existing = readServerUrls().filterNot { it == normalized }
        val urls = if (existing.isEmpty()) listOf(DEFAULT_SERVER_URL) else existing
        val current = snapshot.serverUrl
        val next = if (current == normalized) urls.first() else current
        prefs.edit { p ->
            p[Keys.SERVER_URL] = next
            p[Keys.SERVER_URLS] = urls.joinToString("\n")
        }
        snapshot = snapshot.copy(serverUrl = next, serverUrls = urls)
    }

    /**
     * 切换到已保存的账号：原子写入顶层 server_url / auth_key / auth_mode / me_json，
     * 并把该账号标记为当前账号。列表里没有这个 key 时返回 false（不改动任何数据）。
     *
     * 调用方负责切换后的连接重建（同步游标、会话监听、内存 store）。
     */
    suspend fun switchAccount(key: String): Boolean {
        var newState: SessionState? = null
        var found = false
        prefs.edit { p ->
            val record = decodeAccounts(p[Keys.ACCOUNTS]).firstOrNull { it.key == key }
            if (record != null) {
                found = true
                p[Keys.SERVER_URL] = record.serverUrl
                p[Keys.AUTH_KEY] = record.authKey
                p[Keys.AUTH_MODE] = if (record.isJwt) "jwt" else "uid"
                val me = record.me
                if (me != null) {
                    p[Keys.ME_JSON] = json.encodeToString(MeResponse.serializer(), me)
                } else {
                    p.remove(Keys.ME_JSON)
                }
                p[Keys.ACTIVE_ACCOUNT] = record.key
                newState = stateFrom(p)
            }
        }
        newState?.let { snapshot = it }
        return found
    }

    /**
     * 从多账号列表移除某个账号（「退出该账号」）。
     *
     * 移除的是当前账号时，同时清掉顶层登录键，让会话回到「未登录」；
     * 仍有其它账号时**不自动切换**，由调用方决定（例如退出登录时切到最近添加的账号）。
     * 返回移除后剩余的账号数。
     */
    suspend fun removeAccount(key: String): Int {
        var newState: SessionState? = null
        var remaining = 0
        prefs.edit { p ->
            val currentKey = currentAccountKey(p)
            val records = decodeAccounts(p[Keys.ACCOUNTS]).filterNot { it.key == key }
            p[Keys.ACCOUNTS] = encodeAccounts(records)
            if (p[Keys.ACTIVE_ACCOUNT] == key) p.remove(Keys.ACTIVE_ACCOUNT)
            if (currentKey == key) {
                p.remove(Keys.AUTH_KEY)
                p.remove(Keys.AUTH_MODE)
                p.remove(Keys.ME_JSON)
            }
            remaining = records.size
            newState = stateFrom(p)
        }
        newState?.let { snapshot = it }
        return remaining
    }

    /**
     * 清掉顶层登录态（退出当前账号），同时把当前账号从多账号列表移除：
     * 「退出登录」＝退出这个账号，其它账号的凭证仍然保留在本机。
     */
    suspend fun clear() {
        var newState: SessionState? = null
        prefs.edit { p ->
            val currentKey = currentAccountKey(p)
            p.remove(Keys.AUTH_KEY)
            p.remove(Keys.AUTH_MODE)
            p.remove(Keys.ME_JSON)
            if (!currentKey.isNullOrBlank()) {
                p[Keys.ACCOUNTS] = encodeAccounts(
                    decodeAccounts(p[Keys.ACCOUNTS]).filterNot { it.key == currentKey },
                )
                if (p[Keys.ACTIVE_ACCOUNT] == currentKey) p.remove(Keys.ACTIVE_ACCOUNT)
            }
            newState = stateFrom(p)
        }
        snapshot = newState ?: snapshot.copy(authKey = null, isJwt = false, me = null)
    }

    /** 生成当前会话的认证请求头。 */
    fun authHeaders(): Map<String, String> {
        val s = snapshot
        val headers = mutableMapOf(
            "Accept" to "application/json",
            "X-App-Version" to appContext.getString(R.string.x_app_version),
        )
        headers["X-Client-Id"] = clientId
        val key = s.authKey
        if (key.isNullOrBlank()) return headers
        if (s.isJwt) {
            headers["Authorization"] = "Bearer $key"
        } else {
            headers["X-User-Id"] = key
        }
        return headers
    }

    /**
     * 按 URL 取本次请求应附加的认证头：只有服务端同源地址才带，
     * 避免把凭证发给第三方 CDN / 预签名对象存储地址。
     *
     * 图片加载（Coil）、视频缓存（ExoPlayer）与保存下载共用这一份判断。
     */
    fun authHeadersFor(url: String): Map<String, String> =
        url.toHttpUrlOrNull()?.let(::authHeadersFor).orEmpty()

    /** [authHeadersFor] 的重载：调用方已有 [HttpUrl] 时避免重复解析。 */
    fun authHeadersFor(url: HttpUrl): Map<String, String> {
        val apiHost = snapshot.serverUrl.toHttpUrlOrNull()?.host
        return if (apiHost != null && url.host == apiHost) authHeaders() else emptyMap()
    }

    private suspend fun readServerUrls(): List<String> =
        prefs.data.first()[Keys.SERVER_URLS]
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            ?.distinct()
            .orEmpty()

    private fun normalizeServerUrl(url: String): String {
        var normalized = url.trim().trimEnd('/')
        if (normalized.isBlank()) return DEFAULT_SERVER_URL
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) {
            normalized = "http://$normalized"
        }
        return normalized
    }

    /** 账号标识：`<server host>#<uid>`，host 口径与 `AppGraph.messageCacheAccount()` 一致。 */
    private fun accountKey(serverUrl: String, uid: Int): String =
        "${Diagnostics.hostOf(serverUrl)}#$uid"

    /** 从顶层键推导当前账号 key；只有 me 缺失时才回落到 active_account。 */
    private fun currentAccountKey(p: Preferences): String? {
        val authKey = p[Keys.AUTH_KEY]
        if (authKey.isNullOrBlank()) return null
        val serverUrl = p[Keys.SERVER_URL] ?: DEFAULT_SERVER_URL
        val me = decodeMe(p[Keys.ME_JSON])
        return if (me != null) accountKey(serverUrl, me.uid) else p[Keys.ACTIVE_ACCOUNT]
    }

    private fun decodeMe(raw: String?): MeResponse? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString(MeResponse.serializer(), raw)
        }.getOrNull()
    }

    private fun decodeAccounts(raw: String?): List<AccountRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(accountRecordListSerializer, raw)
        }.getOrDefault(emptyList())
    }

    private fun encodeAccounts(records: List<AccountRecord>): String =
        json.encodeToString(accountRecordListSerializer, records)

}

/**
 * 多账号列表里持久化的一条账号记录。
 *
 * 只存在 DataStore 的 `accounts` 键里；对外暴露给 UI 的是 [SessionManager.AccountSummary]，
 * 这样界面不需要解码 me，也不会误拿到本地保存的凭证。
 */
@Serializable
private data class AccountRecord(
    val key: String,
    val serverUrl: String,
    val authKey: String,
    val isJwt: Boolean = false,
    val me: MeResponse? = null,
    val addedAt: Long = 0L,
)
