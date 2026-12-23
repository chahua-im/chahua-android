package net.paigu.chahua.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.LogEntry
import net.paigu.chahua.data.NetworkLogEntry
import net.paigu.chahua.data.NetworkLogStore

/**
 * 开发者菜单的日志查看器状态。
 *
 * 日志本体由 [AppLog] / [NetworkLogStore] 的环形缓冲提供；
 * 这里只持有筛选条件与清空动作，避免把缓冲复制到 ViewModel。
 */
class LogViewerViewModel(application: Application) : AndroidViewModel(application) {

    private val _levelFilter = MutableStateFlow(LEVEL_ALL)
    val levelFilter: StateFlow<String> = _levelFilter.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val appLogs: StateFlow<List<LogEntry>> = AppLog.entries
    val networkLogs: StateFlow<List<NetworkLogEntry>> = NetworkLogStore.entries

    fun setLevelFilter(level: String) {
        _levelFilter.value = level
    }

    fun setQuery(query: String) {
        _query.value = query
    }

    fun clearAppLogs() {
        AppLog.clear()
    }

    fun clearNetworkLogs() {
        NetworkLogStore.clear()
    }

    /** 清空所有本地日志（开发者菜单的「清空日志」）。 */
    fun clearAll() {
        viewModelScope.launch {
            AppLog.clear()
            NetworkLogStore.clear()
        }
    }

    companion object {
        const val LEVEL_ALL = "all"
    }
}
