package net.paigu.chahua.ui.common

/** 未读数展示上限：再大就显示 9999+，避免角标被长数字撑开。 */
private const val UNREAD_COUNT_CAP = 9999

/**
 * 未读数文案：会话列表、标签页汇总、归档与话题共用一套规则。
 */
internal fun formatUnreadCount(count: Long): String =
    if (count > UNREAD_COUNT_CAP) "$UNREAD_COUNT_CAP+" else count.toString()
