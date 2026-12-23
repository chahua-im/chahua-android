package net.paigu.chahua.core

import android.content.Context
import android.net.ConnectivityManager

/**
 * 当前网络是否按流量计费（移动网络 / 计费热点）。
 * 判断不出来时按「计费」处理：宁可少下一次，也不白白消耗用户流量。
 */
internal fun isMeteredNetwork(context: Context): Boolean = runCatching {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    manager.isActiveNetworkMetered
}.getOrDefault(true)
