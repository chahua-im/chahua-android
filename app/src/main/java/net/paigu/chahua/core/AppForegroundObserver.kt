package net.paigu.chahua.core

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.launch

/** 前后台切换：上报 appState、检查连接是否假死并触发一次列表元数据同步。 */
class AppForegroundObserver : DefaultLifecycleObserver {
    override fun onStart(owner: LifecycleOwner) {
        AppGraph.engine.appActive = true
        AppGraph.engine.setAppState("active")
        AppGraph.engine.onForeground()
        if (AppGraph.session.snapshot().hasSession) {
            AppGraph.scope.launch { AppGraph.syncManager.syncAll() }
            AppGraph.conversationWatches.setUnreadViews(
                net.paigu.chahua.data.realtime.ConversationViews.forTabs(
                    showThreadsInAllTab = !AppGraph.settings.snapshot().hideThreadsInAllTab,
                ),
            )
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        AppGraph.engine.setAppState("inactive")
        // 进程随时可能被回收：离开前台时把还没到防抖时间的聊天记录立刻落库。
        AppGraph.scope.launch { AppGraph.flushMessageCache() }
    }
}
