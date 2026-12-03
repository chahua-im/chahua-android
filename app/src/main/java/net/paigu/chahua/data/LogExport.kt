package net.paigu.chahua.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormatter: DateTimeFormatter = DateTimeFormatter
    .ofPattern("HH:mm:ss.SSS")
    .withZone(ZoneId.systemDefault())

private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter
    .ofPattern("yyyy-MM-dd HH:mm:ss")
    .withZone(ZoneId.systemDefault())

/** 应用日志的单行格式：`12:34:56.789 W/Tag message`（多行消息保留换行）。 */
fun formatLogEntry(entry: LogEntry): String {
    val level = when (entry.level) {
        LogLevelOption.DEBUG -> "D"
        LogLevelOption.INFO -> "I"
        LogLevelOption.WARN -> "W"
        LogLevelOption.ERROR -> "E"
        LogLevelOption.OFF -> "-"
    }
    return "${timeFormatter.format(Instant.ofEpochMilli(entry.timeMillis))} $level/${entry.tag} ${entry.message}"
}

/** 复制到剪贴板的应用日志全文。 */
fun buildAppLogExport(entries: List<LogEntry>): String =
    entries.joinToString(separator = "\n") { formatLogEntry(it) }

/** 网络日志的单行摘要（详情另起一行缩进）。 */
fun formatNetworkEntry(entry: NetworkLogEntry): String = buildString {
    append(dateTimeFormatter.format(Instant.ofEpochMilli(entry.timeMillis)))
    append(' ')
    append(entry.method)
    append(' ')
    append(entry.url)
    append(" → ")
    append(entry.status?.toString() ?: "ERR")
    append(" (")
    append(entry.durationMs)
    append("ms")
    entry.requestBytes?.let { append(", req ${it}B") }
    entry.responseBytes?.let { append(", res ${it}B") }
    append(')')
    entry.error?.let { append("\n  ").append(it) }
    entry.bodySnippet?.let { append("\n  ").append(it) }
}

/** 复制到剪贴板的网络日志全文。 */
fun buildNetworkLogExport(entries: List<NetworkLogEntry>): String =
    entries.joinToString(separator = "\n") { formatNetworkEntry(it) }
