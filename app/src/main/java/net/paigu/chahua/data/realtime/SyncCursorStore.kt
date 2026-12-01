package net.paigu.chahua.data.realtime

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 消息增量同步游标的持久化。
 *
 * 游标是不透明字符串，按“账号 + 会话”保存；账号切换时旧账号的游标不应被复用。
 * 默认实现使用独立的 DataStore 文件，与登录会话和设置隔离。
 */
interface SyncCursorStore {
    suspend fun load(uid: Int): Map<String, String>

    suspend fun save(uid: Int, cursors: Map<String, String>)

    suspend fun clear(uid: Int)
}

private val Context.syncDataStore: DataStore<Preferences> by preferencesDataStore(name = "chahua_sync")

/** DataStore 实现：整账号游标序列化成一个 JSON 对象，简化跨进程一致性。 */
class PrefsSyncCursorStore(context: Context) : SyncCursorStore {

    private val json = Json { ignoreUnknownKeys = true }
    private val prefs = context.applicationContext.syncDataStore

    override suspend fun load(uid: Int): Map<String, String> {
        val raw = prefs.data.first()[key(uid)] ?: return emptyMap()
        return try {
            val value = json.parseToJsonElement(raw) as? JsonObject ?: return emptyMap()
            value.mapNotNull { (chatId, cursor) ->
                cursor.jsonPrimitive.contentOrNull?.let { chatId to it }
            }.toMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    override suspend fun save(uid: Int, cursors: Map<String, String>) {
        val encoded = buildJsonObject {
            cursors.forEach { (chatId, cursor) -> put(chatId, cursor) }
        }.toString()
        prefs.edit { it[key(uid)] = encoded }
    }

    override suspend fun clear(uid: Int) {
        prefs.edit { it.remove(key(uid)) }
    }

    private fun key(uid: Int) = stringPreferencesKey("message_sync_cursors_$uid")
}
