package net.paigu.chahua.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import net.paigu.chahua.R
import net.paigu.chahua.data.realtime.GroupPresenceSnapshot
import net.paigu.chahua.data.realtime.UserPresence
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 在线状态的展示文案（对齐 Web 端 `presence-display.ts`）。
 *
 * 服务端已经按隐私规则过滤过：
 * - `online = true` → 在线；
 * - `away = true` → 离开（精确可见但无活动连接、仍在宽限期内）；
 * - 只有 `lastSeenBucket` → 模糊档位（最近 / 一周内 / 一个月内 / 很久以前）；
 * - 精确可见时给 `lastSeenAt`，这里再细分成 刚刚 / N 分钟 / N 小时 / 今天 / 昨天 / 日期。
 */
@Composable
fun presenceText(presence: UserPresence?, nowMillis: Long = System.currentTimeMillis()): String? {
    if (presence == null) return null
    if (presence.online) return stringResource(R.string.presence_online)
    if (presence.away == true) return stringResource(R.string.presence_away)
    presence.lastSeenBucket?.let { bucket ->
        return when (bucket) {
            "recently" -> stringResource(R.string.presence_last_seen_recently)
            "withinWeek" -> stringResource(R.string.presence_last_seen_within_week)
            "withinMonth" -> stringResource(R.string.presence_last_seen_within_month)
            "longAgo" -> stringResource(R.string.presence_last_seen_long_ago)
            else -> null
        }
    }
    val lastSeenAt = presence.lastSeenAt ?: return null
    val instant = runCatching { Instant.parse(lastSeenAt) }.getOrNull() ?: return null
    val zone = ZoneId.systemDefault()
    val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
    val seen = instant.atZone(zone)
    val minutes = Duration.between(instant, Instant.ofEpochMilli(nowMillis)).toMinutes().coerceAtLeast(0)
    if (minutes < 1) return stringResource(R.string.presence_last_seen_just_now)
    if (minutes < 60) return stringResource(R.string.presence_last_seen_minutes, minutes.toInt())
    val hours = minutes / 60
    if (hours < 12) return stringResource(R.string.presence_last_seen_hours, hours.toInt())
    val clock = seen.format(DateTimeFormatter.ofPattern(clockPattern(), Locale.getDefault()))
    val today = now.toLocalDate()
    if (seen.toLocalDate() == today) {
        return stringResource(R.string.presence_last_seen_today, clock)
    }
    if (seen.toLocalDate() == today.minusDays(1)) {
        return stringResource(R.string.presence_last_seen_yesterday, clock)
    }
    val date = seen.format(DateTimeFormatter.ofPattern(dayPattern(seen.toLocalDate(), today), Locale.getDefault()))
    return stringResource(R.string.presence_last_seen_date, date, clock)
}

/** 群聚合在线状态：「N 位成员，M 人在线」。 */
@Composable
fun groupPresenceText(presence: GroupPresenceSnapshot?): String? =
    presence?.let { stringResource(R.string.presence_group_summary, it.memberCount, it.onlineCount) }

/**
 * 消息时间轴上某一天的分隔标签（2026年12月3日 / 12月3日）。
 *
 * 与 Web 端一致：同年只显示月日，跨年显示完整日期。
 */
@Composable
fun messageDayLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    date.format(DateTimeFormatter.ofPattern(dayPattern(date, today), Locale.getDefault()))

@Composable
private fun clockPattern(): String = stringResource(R.string.time_format_clock)

@Composable
private fun dayPattern(date: LocalDate, today: LocalDate): String =
    if (date.year == today.year) {
        stringResource(R.string.time_format_month_day)
    } else {
        stringResource(R.string.time_format_year_month_day)
    }

/** 把 ISO 时间串转成本地日期；解析失败返回 null。 */
fun localDateOf(iso: String?): LocalDate? {
    if (iso.isNullOrBlank()) return null
    return runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
}
