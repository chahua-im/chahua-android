package net.paigu.chahua.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.FriendRequestHistoryEntryDto
import net.paigu.chahua.data.models.FriendResponse
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.ThreadDto

/** 会话列表的本地快照（群聊 + 话题同步保存）。 */
data class CachedChatList(
    val chats: List<ChatDto>,
    val threads: List<ThreadDto>,
    val savedAt: Long,
)

/** 好友列表快照。 */
data class CachedFriends(
    val friends: List<FriendResponse>,
    val pendingCount: Long,
    val savedAt: Long,
)

/** 好友申请历史快照。 */
data class CachedFriendRequests(
    val requests: List<FriendRequestHistoryEntryDto>,
    val pendingCount: Long,
    val savedAt: Long,
)

/**
 * 本地离线缓存：会话列表、话题、好友/好友申请和聊天记录统一存 SQLite。
 *
 * 设计：
 * - 所有表都带 accountKey（服务器 host + uid），切号 / 换服务器天然隔离；
 * - 会话/好友等列表按「整份快照」替换（行按 sort_index 排序）；
 * - 消息按 (account, chat, thread, messageId) 逐条 upsert，只增不删历史，
 *   因此加载过 / 收到过的历史可以继续离线往前翻；
 * - 列表对象以 JSON 存入 TEXT 列（完整保留可选字段，避免 schema 跟着服务端字段频繁迁移），
 *   但检索与排序字段都落在独立的 SQL 列上并建索引。
 */
class LocalCacheStore(
    context: Context,
    private val databaseName: String = DB_NAME,
) {

    private val helper = LocalCacheDb(context.applicationContext, databaseName)
    private val json = ApiJson.instance

    suspend fun loadChats(accountKey: String): CachedChatList? = read { db ->
        loadChatList(db, accountKey, archived = false)
    }

    suspend fun loadArchived(accountKey: String): CachedChatList? = read { db ->
        loadChatList(db, accountKey, archived = true)
    }

    suspend fun saveChats(
        accountKey: String,
        chats: List<ChatDto>,
        threads: List<ThreadDto>,
    ) = write { db -> replaceChatList(db, accountKey, archived = false, chats, threads) }

    suspend fun saveArchived(
        accountKey: String,
        chats: List<ChatDto>,
        threads: List<ThreadDto>,
    ) = write { db -> replaceChatList(db, accountKey, archived = true, chats, threads) }

    suspend fun loadFriends(accountKey: String): CachedFriends? = read { db ->
        val meta = queryFriendMeta(db, accountKey)
        if (meta == null || meta.friendsSavedAt <= 0L) return@read null
        val friends = mutableListOf<FriendResponse>()
        db.query(
            TABLE_FRIENDS,
            arrayOf(COL_PAYLOAD),
            "$COL_ACCOUNT_KEY = ?",
            arrayOf(accountKey),
            null,
            null,
            "$COL_SORT_INDEX ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                runCatching {
                    json.decodeFromString(FriendResponse.serializer(), cursor.getString(0))
                }.onSuccess(friends::add)
            }
        }
        CachedFriends(friends, meta.pendingCount, meta.friendsSavedAt)
    }

    suspend fun saveFriends(
        accountKey: String,
        friends: List<FriendResponse>,
        pendingCount: Long,
    ) = write { db ->
        db.beginTransaction()
        try {
            ensureFriendMeta(db, accountKey)
            db.delete(TABLE_FRIENDS, "$COL_ACCOUNT_KEY = ?", arrayOf(accountKey))
            friends.forEachIndexed { index, friend ->
                db.insertOrThrow(
                    TABLE_FRIENDS,
                    null,
                    ContentValues().apply {
                        put(COL_ACCOUNT_KEY, accountKey)
                        put(COL_SORT_INDEX, index)
                        put(COL_UUID, friend.user.uid)
                        put(COL_PAYLOAD, json.encodeToString(FriendResponse.serializer(), friend))
                    },
                )
            }
            db.update(
                TABLE_FRIEND_META,
                ContentValues().apply {
                    put(COL_FRIENDS_SAVED_AT, System.currentTimeMillis())
                    put(COL_PENDING_COUNT, pendingCount)
                },
                "$COL_ACCOUNT_KEY = ?",
                arrayOf(accountKey),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun loadFriendRequests(accountKey: String): CachedFriendRequests? = read { db ->
        val meta = queryFriendMeta(db, accountKey)
        if (meta == null || meta.requestsSavedAt <= 0L) return@read null
        val requests = mutableListOf<FriendRequestHistoryEntryDto>()
        db.query(
            TABLE_FRIEND_REQUESTS,
            arrayOf(COL_PAYLOAD),
            "$COL_ACCOUNT_KEY = ?",
            arrayOf(accountKey),
            null,
            null,
            "$COL_SORT_INDEX ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                runCatching {
                    json.decodeFromString(
                        FriendRequestHistoryEntryDto.serializer(),
                        cursor.getString(0),
                    )
                }.onSuccess(requests::add)
            }
        }
        CachedFriendRequests(requests, meta.pendingCount, meta.requestsSavedAt)
    }

    suspend fun saveFriendRequests(
        accountKey: String,
        requests: List<FriendRequestHistoryEntryDto>,
        pendingCount: Long,
    ) = write { db ->
        db.beginTransaction()
        try {
            ensureFriendMeta(db, accountKey)
            db.delete(TABLE_FRIEND_REQUESTS, "$COL_ACCOUNT_KEY = ?", arrayOf(accountKey))
            requests.forEachIndexed { index, request ->
                db.insertOrThrow(
                    TABLE_FRIEND_REQUESTS,
                    null,
                    ContentValues().apply {
                        put(COL_ACCOUNT_KEY, accountKey)
                        put(COL_SORT_INDEX, index)
                        put(COL_REQUEST_ID, request.id)
                        put(
                            COL_PAYLOAD,
                            json.encodeToString(
                                FriendRequestHistoryEntryDto.serializer(),
                                request,
                            ),
                        )
                    },
                )
            }
            db.update(
                TABLE_FRIEND_META,
                ContentValues().apply {
                    put(COL_REQUESTS_SAVED_AT, System.currentTimeMillis())
                    put(COL_PENDING_COUNT, pendingCount)
                },
                "$COL_ACCOUNT_KEY = ?",
                arrayOf(accountKey),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun savePendingCount(accountKey: String, pendingCount: Long) = write { db ->
        ensureFriendMeta(db, accountKey)
        db.update(
            TABLE_FRIEND_META,
            ContentValues().apply { put(COL_PENDING_COUNT, pendingCount) },
            "$COL_ACCOUNT_KEY = ?",
            arrayOf(accountKey),
        )
    }

    /**
     * 写入 / 更新一批消息；只 upsert 传入的消息，不会删除数据库里更早的历史。
     * 传入空列表时不做事。
     */
    suspend fun saveMessages(
        accountKey: String,
        chatId: String,
        threadId: String?,
        messages: List<MessageDto>,
    ) = write { db ->
        if (messages.isEmpty()) return@write
        val thread = threadId.orEmpty()
        db.beginTransaction()
        try {
            messages.forEach { message ->
                db.insertWithOnConflict(
                    TABLE_MESSAGES,
                    null,
                    ContentValues().apply {
                        put(COL_ACCOUNT_KEY, accountKey)
                        put(COL_CHAT_ID, chatId)
                        put(COL_THREAD_ID, thread)
                        put(COL_MESSAGE_ID, message.id)
                        put(COL_CREATED_AT, message.createdAt.orEmpty())
                        put(COL_PAYLOAD, json.encodeToString(MessageDto.serializer(), message))
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 最近 [limit] 条消息，升序返回（最后一条最新）。 */
    suspend fun loadRecentMessages(
        accountKey: String,
        chatId: String,
        threadId: String?,
        limit: Int,
    ): List<MessageDto> = read { db ->
        db.query(
            TABLE_MESSAGES,
            arrayOf(COL_PAYLOAD),
            "$COL_ACCOUNT_KEY = ? AND $COL_CHAT_ID = ? AND $COL_THREAD_ID = ?",
            arrayOf(accountKey, chatId, threadId.orEmpty()),
            null,
            null,
            "$COL_CREATED_AT DESC, $COL_MESSAGE_ID DESC",
            limit.toString(),
        ).use { cursor ->
            val messages = ArrayList<MessageDto>(cursor.count)
            while (cursor.moveToNext()) {
                runCatching {
                    json.decodeFromString(MessageDto.serializer(), cursor.getString(0))
                }.onSuccess(messages::add)
            }
            messages.asReversed()
        }
    }.orEmpty()

    /** 比 [beforeCreatedAt]/[beforeId] 更早的消息，升序返回；用于离线加载更早历史。 */
    suspend fun loadMessagesBefore(
        accountKey: String,
        chatId: String,
        threadId: String?,
        beforeCreatedAt: String,
        beforeId: String,
        limit: Int,
    ): List<MessageDto> = read { db ->
        db.query(
            TABLE_MESSAGES,
            arrayOf(COL_PAYLOAD),
            "$COL_ACCOUNT_KEY = ? AND $COL_CHAT_ID = ? AND $COL_THREAD_ID = ? AND " +
                "($COL_CREATED_AT < ? OR ($COL_CREATED_AT = ? AND $COL_MESSAGE_ID < ?))",
            arrayOf(
                accountKey,
                chatId,
                threadId.orEmpty(),
                beforeCreatedAt,
                beforeCreatedAt,
                beforeId,
            ),
            null,
            null,
            "$COL_CREATED_AT DESC, $COL_MESSAGE_ID DESC",
            limit.toString(),
        ).use { cursor ->
            val messages = ArrayList<MessageDto>(cursor.count)
            while (cursor.moveToNext()) {
                runCatching {
                    json.decodeFromString(MessageDto.serializer(), cursor.getString(0))
                }.onSuccess(messages::add)
            }
            messages.asReversed()
        }
    }.orEmpty()

    /** 比 [afterCreatedAt]/[afterId] 更新的消息，升序返回；用于离线向前补回最新区域。 */
    suspend fun loadMessagesAfter(
        accountKey: String,
        chatId: String,
        threadId: String?,
        afterCreatedAt: String,
        afterId: String,
        limit: Int,
    ): List<MessageDto> = read { db ->
        db.query(
            TABLE_MESSAGES,
            arrayOf(COL_PAYLOAD),
            "$COL_ACCOUNT_KEY = ? AND $COL_CHAT_ID = ? AND $COL_THREAD_ID = ? AND " +
                "($COL_CREATED_AT > ? OR ($COL_CREATED_AT = ? AND $COL_MESSAGE_ID > ?))",
            arrayOf(
                accountKey,
                chatId,
                threadId.orEmpty(),
                afterCreatedAt,
                afterCreatedAt,
                afterId,
            ),
            null,
            null,
            "$COL_CREATED_AT ASC, $COL_MESSAGE_ID ASC",
            limit.toString(),
        ).use { cursor ->
            val messages = ArrayList<MessageDto>(cursor.count)
            while (cursor.moveToNext()) {
                runCatching {
                    json.decodeFromString(MessageDto.serializer(), cursor.getString(0))
                }.onSuccess(messages::add)
            }
            messages
        }
    }.orEmpty()

    /** 删除某个会话 / 话题的本地消息历史（清空聊天、删除会话或测试清理用）。 */
    suspend fun deleteMessages(accountKey: String, chatId: String, threadId: String?) = write { db ->
        db.delete(
            TABLE_MESSAGES,
            "$COL_ACCOUNT_KEY = ? AND $COL_CHAT_ID = ? AND $COL_THREAD_ID = ?",
            arrayOf(accountKey, chatId, threadId.orEmpty()),
        )
    }

    suspend fun clearAccount(accountKey: String) = write { db ->
        db.beginTransaction()
        try {
            arrayOf(
                TABLE_CHAT_LIST_META,
                TABLE_CHATS,
                TABLE_THREADS,
                TABLE_FRIEND_META,
                TABLE_FRIENDS,
                TABLE_FRIEND_REQUESTS,
                TABLE_MESSAGES,
            ).forEach { table ->
                db.delete(table, "$COL_ACCOUNT_KEY = ?", arrayOf(accountKey))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun clearAll() = write { db ->
        db.beginTransaction()
        try {
            arrayOf(
                TABLE_CHAT_LIST_META,
                TABLE_CHATS,
                TABLE_THREADS,
                TABLE_FRIEND_META,
                TABLE_FRIENDS,
                TABLE_FRIEND_REQUESTS,
                TABLE_MESSAGES,
            ).forEach { table -> db.delete(table, null, null) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * 升级兼容：把 1.6.1 及之前版本留在 filesDir 里的 JSON 缓存一次性导入 SQLite。
     *
     * 旧格式只包含最近 200 条消息、最多 120 个时间线；导入后即获得继续离线翻页的能力，
     * 同时会被后续 SQLite 写入覆盖 / 扩展。调用方导入完成后会删除旧目录。
     */
    suspend fun importLegacyJsonCaches(filesDir: File) {
        val chatRoot = File(filesDir, "chat-list-cache")
        if (chatRoot.isDirectory) {
            val accountDirs = chatRoot.listFiles()?.filter { it.isDirectory }.orEmpty()
            for (dir in accountDirs) {
                val accountKey = dir.name
                val files = listOf("chats.json" to false, "archived.json" to true)
                for ((name, archived) in files) {
                    val file = File(dir, name)
                    if (!file.isFile) continue
                    runCatching {
                        val snapshot = json.decodeFromString(
                            LegacyChatListSnapshot.serializer(),
                            file.readText(),
                        )
                        if (snapshot.version == LEGACY_JSON_VERSION) {
                            write { db ->
                                replaceChatList(
                                    db,
                                    accountKey,
                                    archived,
                                    snapshot.chats,
                                    snapshot.threads,
                                )
                            }
                        }
                    }.onFailure {
                        AppLog.w(TAG, "legacy chat-list cache import skipped: ${it.message}")
                    }
                }
            }
        }

        val messageRoot = File(filesDir, "message-cache")
        if (messageRoot.isDirectory) {
            val accountDirs = messageRoot.listFiles()?.filter { it.isDirectory }.orEmpty()
            for (dir in accountDirs) {
                val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".json") }
                    .orEmpty()
                for (file in files) {
                    runCatching {
                        val timeline = json.decodeFromString(
                            LegacyMessageTimeline.serializer(),
                            file.readText(),
                        )
                        if (timeline.version == LEGACY_JSON_VERSION &&
                            timeline.chatId.isNotBlank() &&
                            timeline.messages.isNotEmpty()
                        ) {
                            saveMessages(
                                dir.name,
                                timeline.chatId,
                                timeline.threadId,
                                timeline.messages,
                            )
                        }
                    }.onFailure {
                        AppLog.w(TAG, "legacy message cache import skipped: ${it.message}")
                    }
                }
            }
        }
    }

    /** 仅用于测试 / 诊断：数据库文件路径。 */
    fun databaseName(): String = databaseName

    fun close() {
        runCatching { helper.close() }
    }

    private suspend fun <T> read(block: (SQLiteDatabase) -> T): T? = withContext(Dispatchers.IO) {
        runCatching { block(helper.readableDatabase) }
            .onFailure { AppLog.w(TAG, "local cache read failed: ${it.message}") }
            .getOrNull()
    }

    private suspend fun write(block: (SQLiteDatabase) -> Unit) {
        withContext(Dispatchers.IO) {
            runCatching { block(helper.writableDatabase) }
                .onFailure { AppLog.w(TAG, "local cache write failed: ${it.message}") }
        }
    }

    private fun loadChatList(
        db: SQLiteDatabase,
        accountKey: String,
        archived: Boolean,
    ): CachedChatList? {
        val savedAt = db.query(
            TABLE_CHAT_LIST_META,
            arrayOf(COL_SAVED_AT),
            "$COL_ACCOUNT_KEY = ? AND $COL_ARCHIVED = ?",
            arrayOf(accountKey, if (archived) "1" else "0"),
            null,
            null,
            null,
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else -1L
        }
        if (savedAt < 0L) return null

        val chats = mutableListOf<ChatDto>()
        db.query(
            TABLE_CHATS,
            arrayOf(COL_PAYLOAD),
            "$COL_ACCOUNT_KEY = ? AND $COL_ARCHIVED = ?",
            arrayOf(accountKey, if (archived) "1" else "0"),
            null,
            null,
            "$COL_SORT_INDEX ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                runCatching {
                    json.decodeFromString(ChatDto.serializer(), cursor.getString(0))
                }.onSuccess(chats::add)
            }
        }

        val threads = mutableListOf<ThreadDto>()
        db.query(
            TABLE_THREADS,
            arrayOf(COL_PAYLOAD),
            "$COL_ACCOUNT_KEY = ? AND $COL_ARCHIVED = ?",
            arrayOf(accountKey, if (archived) "1" else "0"),
            null,
            null,
            "$COL_SORT_INDEX ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                runCatching {
                    json.decodeFromString(ThreadDto.serializer(), cursor.getString(0))
                }.onSuccess(threads::add)
            }
        }
        return CachedChatList(chats, threads, savedAt)
    }

    private fun replaceChatList(
        db: SQLiteDatabase,
        accountKey: String,
        archived: Boolean,
        chats: List<ChatDto>,
        threads: List<ThreadDto>,
    ) {
        val archivedInt = if (archived) 1 else 0
        db.beginTransaction()
        try {
            db.delete(
                TABLE_CHATS,
                "$COL_ACCOUNT_KEY = ? AND $COL_ARCHIVED = ?",
                arrayOf(accountKey, archivedInt.toString()),
            )
            chats.forEachIndexed { index, chat ->
                db.insertOrThrow(
                    TABLE_CHATS,
                    null,
                    ContentValues().apply {
                        put(COL_ACCOUNT_KEY, accountKey)
                        put(COL_ARCHIVED, archivedInt)
                        put(COL_SORT_INDEX, index)
                        put(COL_CHAT_ID, chat.id)
                        put(COL_PAYLOAD, json.encodeToString(ChatDto.serializer(), chat))
                    },
                )
            }
            db.delete(
                TABLE_THREADS,
                "$COL_ACCOUNT_KEY = ? AND $COL_ARCHIVED = ?",
                arrayOf(accountKey, archivedInt.toString()),
            )
            threads.forEachIndexed { index, thread ->
                db.insertOrThrow(
                    TABLE_THREADS,
                    null,
                    ContentValues().apply {
                        put(COL_ACCOUNT_KEY, accountKey)
                        put(COL_ARCHIVED, archivedInt)
                        put(COL_SORT_INDEX, index)
                        put(COL_PAYLOAD, json.encodeToString(ThreadDto.serializer(), thread))
                    },
                )
            }
            db.insertWithOnConflict(
                TABLE_CHAT_LIST_META,
                null,
                ContentValues().apply {
                    put(COL_ACCOUNT_KEY, accountKey)
                    put(COL_ARCHIVED, archivedInt)
                    put(COL_SAVED_AT, System.currentTimeMillis())
                },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private data class FriendMeta(
        val friendsSavedAt: Long,
        val requestsSavedAt: Long,
        val pendingCount: Long,
    )

    private fun queryFriendMeta(db: SQLiteDatabase, accountKey: String): FriendMeta? =
        db.query(
            TABLE_FRIEND_META,
            arrayOf(COL_FRIENDS_SAVED_AT, COL_REQUESTS_SAVED_AT, COL_PENDING_COUNT),
            "$COL_ACCOUNT_KEY = ?",
            arrayOf(accountKey),
            null,
            null,
            null,
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                FriendMeta(cursor.getLong(0), cursor.getLong(1), cursor.getLong(2))
            } else {
                null
            }
        }

    private fun ensureFriendMeta(db: SQLiteDatabase, accountKey: String) {
        db.insertWithOnConflict(
            TABLE_FRIEND_META,
            null,
            ContentValues().apply { put(COL_ACCOUNT_KEY, accountKey) },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
    }

    private class LocalCacheDb(context: Context, databaseName: String) : SQLiteOpenHelper(
        context,
        databaseName,
        null,
        DB_VERSION,
    ) {
        init {
            setWriteAheadLoggingEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE $TABLE_CHAT_LIST_META (" +
                    "$COL_ACCOUNT_KEY TEXT NOT NULL, " +
                    "$COL_ARCHIVED INTEGER NOT NULL, " +
                    "$COL_SAVED_AT INTEGER NOT NULL, " +
                    "PRIMARY KEY($COL_ACCOUNT_KEY, $COL_ARCHIVED))",
            )
            db.execSQL(
                "CREATE TABLE $TABLE_CHATS (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "$COL_ACCOUNT_KEY TEXT NOT NULL, " +
                    "$COL_ARCHIVED INTEGER NOT NULL, " +
                    "$COL_SORT_INDEX INTEGER NOT NULL, " +
                    "$COL_CHAT_ID TEXT NOT NULL, " +
                    "$COL_PAYLOAD TEXT NOT NULL)",
            )
            db.execSQL(
                "CREATE INDEX idx_chats_list ON $TABLE_CHATS " +
                    "($COL_ACCOUNT_KEY, $COL_ARCHIVED, $COL_SORT_INDEX)",
            )
            db.execSQL(
                "CREATE TABLE $TABLE_THREADS (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "$COL_ACCOUNT_KEY TEXT NOT NULL, " +
                    "$COL_ARCHIVED INTEGER NOT NULL, " +
                    "$COL_SORT_INDEX INTEGER NOT NULL, " +
                    "$COL_PAYLOAD TEXT NOT NULL)",
            )
            db.execSQL(
                "CREATE INDEX idx_threads_list ON $TABLE_THREADS " +
                    "($COL_ACCOUNT_KEY, $COL_ARCHIVED, $COL_SORT_INDEX)",
            )
            db.execSQL(
                "CREATE TABLE $TABLE_FRIEND_META (" +
                    "$COL_ACCOUNT_KEY TEXT PRIMARY KEY NOT NULL, " +
                    "$COL_FRIENDS_SAVED_AT INTEGER NOT NULL DEFAULT 0, " +
                    "$COL_REQUESTS_SAVED_AT INTEGER NOT NULL DEFAULT 0, " +
                    "$COL_PENDING_COUNT INTEGER NOT NULL DEFAULT 0)",
            )
            db.execSQL(
                "CREATE TABLE $TABLE_FRIENDS (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "$COL_ACCOUNT_KEY TEXT NOT NULL, " +
                    "$COL_SORT_INDEX INTEGER NOT NULL, " +
                    "$COL_UUID INTEGER NOT NULL, " +
                    "$COL_PAYLOAD TEXT NOT NULL)",
            )
            db.execSQL(
                "CREATE INDEX idx_friends_list ON $TABLE_FRIENDS " +
                    "($COL_ACCOUNT_KEY, $COL_SORT_INDEX)",
            )
            db.execSQL(
                "CREATE TABLE $TABLE_FRIEND_REQUESTS (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "$COL_ACCOUNT_KEY TEXT NOT NULL, " +
                    "$COL_SORT_INDEX INTEGER NOT NULL, " +
                    "$COL_REQUEST_ID TEXT NOT NULL, " +
                    "$COL_PAYLOAD TEXT NOT NULL)",
            )
            db.execSQL(
                "CREATE INDEX idx_requests_list ON $TABLE_FRIEND_REQUESTS " +
                    "($COL_ACCOUNT_KEY, $COL_SORT_INDEX)",
            )
            db.execSQL(
                "CREATE TABLE $TABLE_MESSAGES (" +
                    "$COL_ACCOUNT_KEY TEXT NOT NULL, " +
                    "$COL_CHAT_ID TEXT NOT NULL, " +
                    "$COL_THREAD_ID TEXT NOT NULL, " +
                    "$COL_MESSAGE_ID TEXT NOT NULL, " +
                    "$COL_CREATED_AT TEXT NOT NULL, " +
                    "$COL_PAYLOAD TEXT NOT NULL, " +
                    "PRIMARY KEY($COL_ACCOUNT_KEY, $COL_CHAT_ID, $COL_THREAD_ID, $COL_MESSAGE_ID))",
            )
            db.execSQL(
                "CREATE INDEX idx_messages_timeline ON $TABLE_MESSAGES " +
                    "($COL_ACCOUNT_KEY, $COL_CHAT_ID, $COL_THREAD_ID, $COL_CREATED_AT, $COL_MESSAGE_ID)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // 目前只有 v1；未来 schema 变更在这里按版本迁移，不能直接删用户本地记录。
        }
    }

    @Serializable
    private data class LegacyChatListSnapshot(
        val version: Int = LEGACY_JSON_VERSION,
        val savedAt: Long = 0,
        val chats: List<ChatDto> = emptyList(),
        val threads: List<ThreadDto> = emptyList(),
    )

    @Serializable
    private data class LegacyMessageTimeline(
        val version: Int = LEGACY_JSON_VERSION,
        val savedAt: Long = 0,
        val chatId: String = "",
        val threadId: String? = null,
        val messages: List<MessageDto> = emptyList(),
    )

    private companion object {
        const val TAG = "LocalCache"
        const val LEGACY_JSON_VERSION = 1
        const val DB_NAME = "chahua_local_cache.db"
        const val DB_VERSION = 1

        const val TABLE_CHAT_LIST_META = "chat_list_meta"
        const val TABLE_CHATS = "cached_chats"
        const val TABLE_THREADS = "cached_threads"
        const val TABLE_FRIEND_META = "friend_meta"
        const val TABLE_FRIENDS = "cached_friends"
        const val TABLE_FRIEND_REQUESTS = "cached_friend_requests"
        const val TABLE_MESSAGES = "cached_messages"

        const val COL_ACCOUNT_KEY = "account_key"
        const val COL_ARCHIVED = "archived"
        const val COL_SAVED_AT = "saved_at"
        const val COL_SORT_INDEX = "sort_index"
        const val COL_CHAT_ID = "chat_id"
        const val COL_THREAD_ID = "thread_id"
        const val COL_MESSAGE_ID = "message_id"
        const val COL_CREATED_AT = "created_at"
        const val COL_PAYLOAD = "payload"
        const val COL_FRIENDS_SAVED_AT = "friends_saved_at"
        const val COL_REQUESTS_SAVED_AT = "requests_saved_at"
        const val COL_PENDING_COUNT = "pending_count"
        const val COL_UUID = "uid"
        const val COL_REQUEST_ID = "request_id"
    }
}
