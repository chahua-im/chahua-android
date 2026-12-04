package net.paigu.chahua.data

import android.util.Log
import java.util.ArrayDeque
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.paigu.chahua.R

/** 开发者菜单中可切换的日志输出等级。*/
enum class LogLevelOption(
    val key: String,
    val displayNameRes: Int,
) {
    DEBUG("debug", R.string.settings_log_level_debug),
    INFO("info", R.string.settings_log_level_info),
    WARN("warn", R.string.settings_log_level_warn),
    ERROR("error", R.string.settings_log_level_error),
    OFF("off", R.string.settings_log_level_off),
    ;

    companion object {
        fun from(key: String): LogLevelOption =
            entries.firstOrNull { it.key == key } ?: INFO
    }
}

/** 应用日志的一条记录；只保存在内存里，重启即清空。 */
data class LogEntry(
    val timeMillis: Long,
    val level: LogLevelOption,
    val tag: String,
    val message: String,
    /**
     * 由 [AppLog] 分配的单调递增序号。
     *
     * 同一条消息可能在同一毫秒内重复出现，[timeMillis] + 内容不足以唯一标识记录；
     * 日志列表以它作为 LazyColumn 的稳定 key。
     */
    val seq: Long = 0L,
)

/**
 * 全局日志出口：所有业务日志统一走这里，按开发者设置的等级过滤。
 *
 * 除了写 Logcat，还维护一个内存环形缓冲（最近 [MAX_ENTRIES] 条），
 * 供开发者菜单里的「应用日志」查看与复制；[minLevel] 为 OFF 时不记录。
 */
object AppLog {

    /** 内存缓冲上限：足够覆盖一次故障排查，又不会拖慢长会话。 */
    const val MAX_ENTRIES = 2000

    @Volatile
    var minLevel: LogLevelOption = LogLevelOption.INFO

    private val buffer = ArrayDeque<LogEntry>(MAX_ENTRIES)
    private val lock = Any()
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())

    /** 进程内单调递增，清空缓冲后继续累加，保证 key 不会被复用。 */
    private var nextSeq = 0L

    /** 最近的应用日志（旧 → 新）。订阅方自己决定展示顺序。 */
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun d(tag: String, message: String) {
        log(LogLevelOption.DEBUG, tag, message)
    }

    fun i(tag: String, message: String) {
        log(LogLevelOption.INFO, tag, message)
    }

    fun w(tag: String, message: String) {
        log(LogLevelOption.WARN, tag, message)
    }

    fun e(tag: String, message: String) {
        log(LogLevelOption.ERROR, tag, message)
    }

    fun e(tag: String, message: String, throwable: Throwable) {
        log(
            LogLevelOption.ERROR,
            tag,
            "$message: ${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()}",
        )
    }

    /** 判断当前等级下是否真的会输出（供调用方跳过昂贵的字符串拼接）。 */
    fun isEnabled(level: LogLevelOption): Boolean =
        minLevel != LogLevelOption.OFF && minLevel.ordinal <= level.ordinal

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    private fun log(level: LogLevelOption, tag: String, message: String) {
        if (!isEnabled(level)) return
        when (level) {
            LogLevelOption.DEBUG -> Log.d(tag, message)
            LogLevelOption.INFO -> Log.i(tag, message)
            LogLevelOption.WARN -> Log.w(tag, message)
            LogLevelOption.ERROR -> Log.e(tag, message)
            LogLevelOption.OFF -> return
        }
        val entry = LogEntry(
            timeMillis = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message,
        )
        synchronized(lock) {
            // 单条日志过长（例如整段诊断）会挤占缓冲：截断到 8KB 以内。
            val trimmed = if (entry.message.length > MAX_MESSAGE_CHARS) {
                entry.copy(message = entry.message.take(MAX_MESSAGE_CHARS) + "…")
            } else {
                entry
            }
            while (buffer.size >= MAX_ENTRIES) buffer.removeFirst()
            buffer.addLast(trimmed.copy(seq = nextSeq++))
            _entries.value = buffer.toList()
        }
    }

    private const val MAX_MESSAGE_CHARS = 8_000
}
