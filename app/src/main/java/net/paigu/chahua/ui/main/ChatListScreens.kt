package net.paigu.chahua.ui.main

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Badge
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.fragment.app.viewModels
import androidx.window.embedding.SplitController
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.DownloadManager
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.FriendRequestHistoryEntryDto
import net.paigu.chahua.data.models.FriendResponse
import net.paigu.chahua.data.models.MemberSummaryDto
import net.paigu.chahua.data.models.ThreadDto
import net.paigu.chahua.data.models.UserDto
import net.paigu.chahua.data.models.displayName
import net.paigu.chahua.data.models.isDm
import net.paigu.chahua.data.models.isDm as isDmThread
import net.paigu.chahua.data.realtime.ConversationViews
import net.paigu.chahua.ui.chat.ChatActivity
import net.paigu.chahua.ui.chat.ChatScreen
import net.paigu.chahua.ui.chat.ChatViewModel
import net.paigu.chahua.ui.download.DownloadsActivity
import net.paigu.chahua.ui.common.ChatListSkeleton
import net.paigu.chahua.ui.common.EmptyState
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.common.UserProfileDialog
import net.paigu.chahua.ui.common.formatListTime
import net.paigu.chahua.ui.common.formatUnreadCount
import net.paigu.chahua.ui.common.messagePreviewText
import net.paigu.chahua.ui.common.messagePreviewWithSender
import net.paigu.chahua.ui.group.GroupInfoActivity
import net.paigu.chahua.ui.invite.InviteRedeemActivity
import net.paigu.chahua.ui.media.MediaViewerActivity
import net.paigu.chahua.ui.theme.LocalAppSettings
import net.paigu.chahua.ui.theme.ChahuaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

private enum class ChatTab(val titleRes: Int) {
    ALL(net.paigu.chahua.R.string.tab_all),
    GROUP(net.paigu.chahua.R.string.tab_group),
    THREADS(net.paigu.chahua.R.string.tab_threads),
    FRIENDS(net.paigu.chahua.R.string.tab_friends),
}

/** 待处理好友请求数的前台轮询间隔。 */
private const val FRIEND_REQUEST_POLL_MS = 60_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    viewModel: ChatListViewModel,
    onOpenChat: (chatId: String, title: String) -> Unit,
    onOpenThread: (ThreadDto) -> Unit,
    onOpenArchivedThread: (ThreadDto) -> Unit,
    onOpenInvite: () -> Unit,
    /**
     * 列表自己是否要吃掉返回键。双栏布局里右侧已经打开了会话时传 false：
     * 那一层由会话自己处理返回（先关会话），列表的标签层级排在它后面。
     */
    consumeBack: Boolean = true,
) {
    val settings = LocalAppSettings.current
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var showFriendRequests by rememberSaveable { mutableStateOf(false) }
    var profileUser by remember { mutableStateOf<UserDto?>(null) }
    val tabs = buildList {
        if (settings.showAllTab) add(ChatTab.ALL)
        add(ChatTab.GROUP)
        add(ChatTab.THREADS)
        add(ChatTab.FRIENDS)
    }
    val safeIndex = tabIndex.coerceIn(0, tabs.lastIndex.coerceAtLeast(0))
    val tab = tabs[safeIndex]
    val pagerState = rememberPagerState(initialPage = safeIndex) { tabs.size }
    val chats by viewModel.chats.collectAsState()
    val threads by viewModel.threads.collectAsState()
    val groupChats = chats.filterNot { it.isDm }
    // 标签角标：优先使用服务端 `conversations.watchUnread` 的汇总（排除静音会话、
    // 不受客户端只加载 100 条分页影响）；同步不可用/尚未收到快照时回退本地求和。
    val unreadSummaries by viewModel.unreadSummaries.collectAsState()
    val allViewKey = if (settings.hideThreadsInAllTab) {
        ConversationViews.KEY_ALL
    } else {
        ConversationViews.KEY_ALL_WITH_THREADS
    }
    fun serverUnread(key: String): Long =
        unreadSummaries[key]?.unreadUnmutedMessageCount ?: 0L

    val hasServerSummaries = unreadSummaries.isNotEmpty()
    val groupUnread = if (hasServerSummaries) {
        serverUnread(ConversationViews.KEY_GROUP)
    } else {
        groupChats.sumOf { it.unreadCount }
    }
    val dmUnread = if (hasServerSummaries) {
        serverUnread(ConversationViews.KEY_FRIENDS)
    } else {
        chats.filter { it.isDm }.sumOf { it.unreadCount }
    }
    val threadUnread = if (hasServerSummaries) {
        serverUnread(ConversationViews.KEY_THREADS)
    } else {
        threads.sumOf { it.unreadCount }
    }
    val allUnread = if (hasServerSummaries) {
        serverUnread(allViewKey)
    } else {
        groupUnread + dmUnread + if (settings.hideThreadsInAllTab) 0L else threadUnread
    }
    val archivedChats by viewModel.archivedChats.collectAsState()
    val archivedThreads by viewModel.archivedThreads.collectAsState()
    val archivedUnread = if (hasServerSummaries) {
        serverUnread(ConversationViews.KEY_GROUP + "-archived") +
            serverUnread(ConversationViews.KEY_THREADS + "-archived") +
            serverUnread(ConversationViews.KEY_FRIENDS + "-archived")
    } else {
        archivedChats.sumOf { it.unreadCount } + archivedThreads.sumOf { it.unreadCount }
    }
    val loading by viewModel.loading.collectAsState()
    val error by viewModel.error.collectAsState()
    val friendsLoading by viewModel.friendsLoading.collectAsState()
    // 待处理好友请求：好友标签上显示红点。
    val pendingFriendRequestCount by viewModel.pendingCount.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val errorText = error
    val latencyMs by viewModel.latencyMs.collectAsState()
    val downloadTasks by DownloadManager.tasks.collectAsState()
    val hasDownloadActivity = downloadTasks.any { it.isActive }
    val downloadRotation by rememberInfiniteTransition(label = "downloadActivity").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "downloadRotation",
    )
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showCreateDialog by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    val permissions = AppGraph.session.snapshot().me?.permissions.orEmpty()
    val canCreateChat = permissions.any { it == "permission.all" || it == "chat.create" }

    // 左右滑动切换标签：页面变化时同步顶部标签选中态。
    LaunchedEffect(pagerState.currentPage) {
        tabIndex = pagerState.currentPage
    }

    LaunchedEffect(safeIndex, settings.showAllTab) {
        if (pagerState.currentPage != safeIndex) {
            pagerState.scrollToPage(safeIndex)
        }
        when (tab) {
            ChatTab.ALL -> viewModel.loadAll()
            ChatTab.GROUP -> viewModel.loadChats()
            ChatTab.THREADS -> viewModel.loadThreads()
            ChatTab.FRIENDS -> viewModel.loadFriends()
        }
    }

    // 设置变化会改变“全部”标签是否包含话题，未读视图定义需要重新发布。
    LaunchedEffect(settings.hideThreadsInAllTab) {
        viewModel.refreshRealtimeWatches()
    }

    LaunchedEffect(tab) {
        if (tab != ChatTab.FRIENDS) showFriendRequests = false
    }

    // 返回键逐级退出主页，而不是直接关掉 App：
    // 1) 好友请求页（好友标签下的子页）先退回好友列表；
    // 2) 其它非首个标签先退回最左侧的第一个标签（双栏里右侧开着会话时让会话先处理）；
    // 3) 再往下才交给 MainActivity（设置标签回聊天标签 / 退出 App）。
    BackHandler(enabled = tab == ChatTab.FRIENDS && showFriendRequests) {
        showFriendRequests = false
    }
    BackHandler(enabled = consumeBack && safeIndex != 0 && !showFriendRequests) {
        tabIndex = 0
    }

    // 好友请求没有实时推送，只能主动拉：前台期间每分钟轮询一次待处理数，
    // 回到前台 / 进入页面时立刻拉一次，用于「好友」标签上的红点。
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                viewModel.refreshPendingCount()
                delay(FRIEND_REQUEST_POLL_MS)
            }
        }
    }

    LaunchedEffect(showFriendRequests) {
        if (showFriendRequests) viewModel.loadFriendRequests()
    }

    LaunchedEffect(viewModel.friendsError) {
        viewModel.friendsError.value?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.dismissFriendsError()
        }
    }

    /**
     * 手动刷新（下拉 / 错误条上的「重试」）：绕过新鲜度窗口强制回源。
     *
     * 切标签走的是 LaunchedEffect 里的 loadXxx()，命中缓存窗口时不再请求服务器。
     */
    fun refresh() {
        when (tab) {
            ChatTab.ALL -> viewModel.loadAll(force = true)
            ChatTab.GROUP -> viewModel.loadChats(force = true)
            ChatTab.THREADS -> viewModel.loadThreads(force = true)
            ChatTab.FRIENDS -> viewModel.loadFriends(force = true)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_chats)) },
                actions = {
                    if (settings.showLatency) {
                        Text(
                            text = latencyMs?.let { stringResource(R.string.chat_latency_value, it) } ?: "--",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            context.startActivity(DownloadsActivity.createIntent(context))
                        },
                    ) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = stringResource(R.string.downloads_title),
                            modifier = Modifier.rotate(
                                if (hasDownloadActivity) downloadRotation else 0f,
                            ),
                        )
                    }
                    IconButton(
                        onClick = {
                            if (canCreateChat) {
                                showCreateDialog = true
                            } else {
                                onOpenInvite()
                            }
                        },
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = stringResource(R.string.invite_join_group),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SecondaryTabRow(selectedTabIndex = safeIndex) {
                tabs.forEachIndexed { index, item ->
                    val unread = when (item) {
                        ChatTab.ALL -> allUnread
                        ChatTab.GROUP -> groupUnread
                        ChatTab.THREADS -> threadUnread
                        ChatTab.FRIENDS -> dmUnread
                    }
                    // 没有未读消息但有新的好友请求时，好友标签仍给一个红点。
                    val friendRequestOnly = item == ChatTab.FRIENDS &&
                        unread == 0L && pendingFriendRequestCount > 0
                    Tab(
                        selected = safeIndex == index,
                        onClick = { tabIndex = index },
                        text = {
                            Box {
                                Text(
                                    text = stringResource(item.titleRes),
                                    modifier = Modifier.padding(horizontal = 2.dp),
                                )
                                if (unread > 0) {
                                    Badge(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 12.dp, y = (-9).dp),
                                    ) {
                                        Text(formatUnreadCount(unread))
                                    }
                                } else if (friendRequestOnly) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(8.dp)
                                            .offset(x = 4.dp, y = (-4).dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.error),
                                    )
                                }
                            }
                        },
                    )
                }
            }
            if (tab == ChatTab.FRIENDS && showFriendRequests) {
                FriendRequestsContent(
                    viewModel = viewModel,
                    onBack = { showFriendRequests = false },
                    onOpenProfile = { profileUser = it.toUserDto() },
                )
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val pageTab = tabs.getOrNull(page) ?: return@HorizontalPager
                    val pageEmpty = when (pageTab) {
                        ChatTab.ALL -> chats.isEmpty() && threads.isEmpty()
                        ChatTab.GROUP -> groupChats.isEmpty()
                        ChatTab.THREADS -> threads.isEmpty()
                        ChatTab.FRIENDS -> false
                    }
                    PullToRefreshBox(
                        isRefreshing = if (pageTab == ChatTab.FRIENDS) {
                            friendsLoading
                        } else {
                            loading && !pageEmpty
                        },
                        onRefresh = { refresh() },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (pageTab == ChatTab.FRIENDS) {
                                FriendsTabContent(
                                    viewModel = viewModel,
                                    dmChats = chats.filter { it.isDm },
                                    onOpenRequests = { showFriendRequests = true },
                                    onOpenFriend = { member ->
                                        viewModel.openDmWith(
                                            uid = member.uid,
                                            onFound = { chatId, title ->
                                                context.startActivity(
                                                    ChatActivity.createIntent(context, chatId, title),
                                                )
                                            },
                                            onError = { msg ->
                                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                            },
                                        )
                                    },
                                )
                            } else if (loading && pageEmpty) {
                                // 首屏没有任何内容时用骨架屏代替转圈：列表结构一眼可见，
                                // 切分类 / 下拉刷新仍走顶部的刷新指示器。
                                ChatListSkeleton()
                            } else if (!errorText.isNullOrBlank() && pageEmpty) {
                                PullRefreshableCenteredContent {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = errorText,
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        TextButton(onClick = { refresh() }) {
                                            Text(stringResource(R.string.retry))
                                        }
                                    }
                                }
                            } else {
                                when (pageTab) {
                                    ChatTab.ALL -> AllTabList(
                                        chats = chats,
                                        threads = threads,
                                        onOpenChat = onOpenChat,
                                        onOpenThread = onOpenThread,
                                        hideThreads = settings.hideThreadsInAllTab,
                                        sortByLatest = settings.sortAllByLatest,
                                    )
                                    ChatTab.GROUP -> {
                                        if (groupChats.isEmpty()) {
                                            PullRefreshableCenteredContent {
                                                EmptyState(stringResource(R.string.empty_chats))
                                            }
                                        } else {
                                            LazyColumn {
                                                items(groupChats, key = { it.id }) { chat ->
                                                    val title = chat.displayName
                                                        ?: stringResource(R.string.tab_group)
                                                    ChatItem(
                                                        chat = chat,
                                                        onClick = { onOpenChat(chat.id, title) },
                                                    )
                                                    HorizontalDivider()
                                                }
                                            }
                                        }
                                    }
                                    ChatTab.THREADS -> {
                                        if (showArchived) {
                                            ArchivedList(
                                                archivedChats = archivedChats,
                                                archivedThreads = archivedThreads,
                                                onBack = { showArchived = false },
                                                onOpenChat = onOpenChat,
                                                onOpenThread = onOpenArchivedThread,
                                            )
                                        } else {
                                            LazyColumn {
                                                if (archivedChats.isNotEmpty() || archivedThreads.isNotEmpty()) {
                                                    item(key = "archived_entry") {
                                                        ArchivedEntry(
                                                            unreadCount = archivedUnread,
                                                            onClick = { showArchived = true },
                                                        )
                                                    }
                                                }
                                                if (threads.isEmpty()) {
                                                    item(key = "threads_empty") {
                                                        Box(
                                                            modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            Text(
                                                                text = stringResource(R.string.empty_threads),
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                        }
                                                    }
                                                }
                                                items(
                                                    threads,
                                                    key = { "${it.chatId}:${it.threadRootMessage?.id}" },
                                                ) { thread ->
                                                    ThreadItem(thread = thread, onClick = { onOpenThread(thread) })
                                                    HorizontalDivider()
                                                }
                                            }
                                        }
                                    }
                                    ChatTab.FRIENDS -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    profileUser?.let { user ->
        UserProfileDialog(
            user = user,
            onDismiss = { profileUser = null },
            onMessage = {
                profileUser = null
                viewModel.openDmWith(
                    uid = user.uid,
                    onFound = { chatId, title ->
                        context.startActivity(ChatActivity.createIntent(context, chatId, title))
                    },
                    onError = { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    },
                )
            },
        )
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { if (!creating) showCreateDialog = false },
            title = { Text(stringResource(R.string.chat_create_chat)) },
            text = {
                Column {
                    if (canCreateChat) {
                        OutlinedTextField(
                            value = createName,
                            onValueChange = { createName = it },
                            label = { Text(stringResource(R.string.chat_create_name_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.chat_create_permission_denied),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = {
                            showCreateDialog = false
                            onOpenInvite()
                        },
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text(stringResource(R.string.invite_join_group))
                    }
                }
            },
            confirmButton = {
                if (canCreateChat) {
                    TextButton(
                        enabled = createName.isNotBlank() && !creating,
                        onClick = {
                            creating = true
                            scope.launch {
                                val created = runCatching {
                                    AppGraph.api.createChat(createName.trim())
                                }
                                creating = false
                                created
                                    .onSuccess { chat ->
                                        showCreateDialog = false
                                        createName = ""
                                        // 新建会话属于结构变化：强制回源，别等新鲜度窗口过期。
                                        viewModel.loadChats(force = true)
                                        onOpenChat(chat.id, chat.name ?: chat.id)
                                    }
                                    .onFailure {
                                        Toast.makeText(
                                            context,
                                            it.message
                                                ?: context.getString(R.string.chat_create_failed),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                            }
                        },
                    ) {
                        Text(stringResource(R.string.chat_create))
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !creating,
                    onClick = { showCreateDialog = false },
                ) {
                    Text(stringResource(R.string.chat_cancel))
                }
            },
        )
    }
}

@Composable
private fun AllTabList(
    chats: List<ChatDto>,
    threads: List<ThreadDto>,
    onOpenChat: (chatId: String, title: String) -> Unit,
    onOpenThread: (ThreadDto) -> Unit,
    hideThreads: Boolean,
    sortByLatest: Boolean,
) {
    // “使用最新消息排序”：去掉分组标题，群聊 / 好友私聊 / 话题合并成一条
    // 按最新动态时间倒序的列表，不再区分类型。
    if (sortByLatest) {
        AllConversationsList(
            chats = chats,
            threads = if (hideThreads) emptyList() else threads,
            onOpenChat = onOpenChat,
            onOpenThread = onOpenThread,
        )
        return
    }
    val groupChats = chats.filterNot { it.isDm }
    val dmChats = chats.filter { it.isDm }
    val showThreads = !hideThreads && threads.isNotEmpty()
    if (groupChats.isEmpty() && dmChats.isEmpty() && !showThreads) {
        PullRefreshableCenteredContent {
            EmptyState(stringResource(R.string.empty_all))
        }
        return
    }
    LazyColumn {
        if (groupChats.isNotEmpty()) {
            item(key = "header_chats") {
                SectionHeader(text = stringResource(R.string.tab_group))
            }
            items(groupChats, key = { "chat:${it.id}" }) { chat ->
                val title = chat.name ?: stringResource(R.string.tab_group)
                ChatItem(chat = chat, onClick = { onOpenChat(chat.id, title) })
                HorizontalDivider()
            }
        }
        if (dmChats.isNotEmpty()) {
            item(key = "header_dms") {
                SectionHeader(text = stringResource(R.string.friends_section))
            }
            items(dmChats, key = { "dm:${it.id}" }) { chat ->
                val title = chat.displayName ?: stringResource(R.string.friends_section)
                ChatItem(chat = chat, onClick = { onOpenChat(chat.id, title) })
                HorizontalDivider()
            }
        }
        if (showThreads) {
            item(key = "header_threads") {
                SectionHeader(text = stringResource(R.string.tab_threads))
            }
            items(threads, key = { "thread:${it.chatId}:${it.threadRootMessage?.id}" }) { thread ->
                ThreadItem(thread = thread, onClick = { onOpenThread(thread) })
                HorizontalDivider()
            }
        }
    }
}

/** 扁平化的会话条目（不区分群聊 / 好友私聊 / 话题）。 */
private data class AllConversationItem(
    val key: String,
    val avatarUrl: String?,
    val avatarName: String,
    val title: String,
    val preview: String,
    val timeIso: String?,
    val unreadCount: Long,
    val unreadMentions: Long,
    val unreadReactions: Long,
    val onClick: () -> Unit,
    val overlayAvatarUrl: String? = null,
    val overlayAvatarName: String? = null,
)

@Composable
private fun AllConversationsList(
    chats: List<ChatDto>,
    threads: List<ThreadDto>,
    onOpenChat: (chatId: String, title: String) -> Unit,
    onOpenThread: (ThreadDto) -> Unit,
) {
    val unknownSender = stringResource(R.string.message_sender_unknown)
    val groupFallback = stringResource(R.string.tab_group)
    val items = buildList {
        chats.forEach { chat ->
            val title = chat.displayName ?: groupFallback
            add(
                AllConversationItem(
                    key = "chat:${chat.id}",
                    avatarUrl = if (chat.isDm) chat.peer?.avatarUrl else chat.avatar,
                    avatarName = title,
                    title = title,
                    preview = messagePreviewWithSender(chat.lastMessage, unknownSender),
                    timeIso = chat.lastMessageAt,
                    unreadCount = chat.unreadCount,
                    unreadMentions = if (chat.isDm) 0L else chat.unreadMentions,
                    unreadReactions = chat.unreadReactions,
                    onClick = { onOpenChat(chat.id, title) },
                ),
            )
        }
        threads.forEach { thread ->
            val root = thread.threadRootMessage
            val title = messagePreviewText(root?.message, root?.messageType)
                .takeIf { it.isNotBlank() }
                ?: thread.chatName
            add(
                AllConversationItem(
                    key = "thread:${thread.chatId}:${root?.id}",
                    avatarUrl = thread.chatAvatar,
                    avatarName = thread.chatName,
                    title = title,
                    preview = messagePreviewWithSender(
                        thread.lastReply ?: root,
                        unknownSender,
                    ),
                    timeIso = thread.lastReplyAt ?: root?.createdAt,
                    unreadCount = thread.unreadCount,
                    unreadMentions = if (thread.isDmThread) 0L else thread.unreadMentions,
                    unreadReactions = thread.unreadReactions,
                    onClick = { onOpenThread(thread) },
                    overlayAvatarUrl = root?.sender?.avatarUrl,
                    overlayAvatarName = root?.sender?.name,
                ),
            )
        }
    }
    if (items.isEmpty()) {
        PullRefreshableCenteredContent {
            EmptyState(stringResource(R.string.empty_all))
        }
        return
    }
    val sortedItems = items.sortedByDescending {
        parseListInstantOrNull(it.timeIso) ?: Instant.MIN
    }
    LazyColumn {
        items(sortedItems, key = { it.key }) { item ->
            ConversationRow(
                avatarUrl = item.avatarUrl,
                avatarName = item.avatarName,
                title = item.title,
                preview = item.preview,
                timeText = formatListTime(item.timeIso),
                unreadCount = item.unreadCount,
                unreadMentions = item.unreadMentions,
                unreadReactions = item.unreadReactions,
                onClick = item.onClick,
                overlayAvatarUrl = item.overlayAvatarUrl,
                overlayAvatarName = item.overlayAvatarName,
            )
            HorizontalDivider()
        }
    }
}

private fun parseListInstantOrNull(iso: String?): Instant? =
    iso?.let { value ->
        runCatching { Instant.parse(value) }.getOrNull()
    }

@Composable
private fun PullRefreshableCenteredContent(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun ChatItem(chat: ChatDto, onClick: () -> Unit) {
    val title = chat.displayName ?: stringResource(R.string.tab_group)
    val presence by AppGraph.store.userPresence.collectAsState()
    ConversationRow(
        avatarUrl = if (chat.isDm) chat.peer?.avatarUrl else chat.avatar,
        avatarName = title,
        title = title,
        preview = messagePreviewWithSender(
            chat.lastMessage,
            stringResource(R.string.message_sender_unknown),
        ),
        timeText = formatListTime(chat.lastMessageAt),
        unreadCount = chat.unreadCount,
        unreadMentions = if (chat.isDm) 0L else chat.unreadMentions,
        unreadReactions = chat.unreadReactions,
        online = chat.isDm && chat.peer?.uid?.let { presence[it]?.online } == true,
        onClick = onClick,
    )
}

/**
 * 会话通用列表行：头像 + 标题 + 消息预览 + 右侧时间/未读。
 * “全部”“好友”页面共用同一布局，保证两处列表显示一致。
 * 话题可传 overlay* 在群头像上叠加发起人头像。
 */
@Composable
internal fun ConversationRow(
    avatarUrl: String?,
    avatarName: String?,
    title: String,
    preview: String,
    timeText: String,
    unreadCount: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    overlayAvatarUrl: String? = null,
    overlayAvatarName: String? = null,
    /** 私聊对端在线时在头像右下角画一个绿点。 */
    online: Boolean = false,
    /** 未读 @ 提及数（DM 由调用方传 0 隐藏；群聊/话题才有）。 */
    unreadMentions: Long = 0,
    /** 未读表态数（心形角标）；独立于消息未读数。 */
    unreadReactions: Long = 0,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(48.dp)) {
            UserAvatar(
                url = avatarUrl,
                name = avatarName,
                size = 48.dp,
                showBackground = false,
            )
            if (overlayAvatarUrl != null || overlayAvatarName != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(1.dp),
                ) {
                    UserAvatar(
                        url = overlayAvatarUrl,
                        name = overlayAvatarName,
                        size = 24.dp,
                    )
                }
            }
            if (online) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(1.5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF34C759)),
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            ConversationBadges(
                unreadCount = unreadCount,
                unreadMentions = unreadMentions,
                unreadReactions = unreadReactions,
            )
        }
    }
}

/**
 * 会话行的角标组：`@` 提及（仅群聊/话题）→ 心形表态 → 数字未读数。
 *
 * 与 PWA `chat-list-item.html` 的三个独立角标一致；没有任何未读时不占位。
 */
@Composable
private fun ConversationBadges(
    unreadCount: Long,
    unreadMentions: Long,
    unreadReactions: Long,
) {
    if (unreadMentions <= 0 && unreadReactions <= 0 && unreadCount <= 0) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (unreadMentions > 0) {
            ConversationMarkerBadge {
                Text(
                    text = "@",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        if (unreadReactions > 0) {
            ConversationMarkerBadge {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = stringResource(R.string.chat_jump_reactions),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
        if (unreadCount > 0) {
            Badge {
                Text(formatUnreadCount(unreadCount))
            }
        }
    }
}

/** 圆形主色角标（@ / 心形）；语义由内部文本/图标的 contentDescription 提供。 */
@Composable
private fun ConversationMarkerBadge(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun ThreadItem(thread: ThreadDto, onClick: () -> Unit) {
    val root = thread.threadRootMessage
    val title = messagePreviewText(root?.message, root?.messageType)
        .takeIf { it.isNotBlank() }
        ?: thread.chatName
    val initiator = root?.sender
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(48.dp)) {
            UserAvatar(url = thread.chatAvatar, name = thread.chatName, size = 48.dp)
            if (initiator != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(1.dp),
                ) {
                    UserAvatar(
                        url = initiator.avatarUrl,
                        name = initiator.name,
                        size = 24.dp,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = messagePreviewWithSender(
                    thread.lastReply ?: thread.threadRootMessage,
                    stringResource(R.string.message_sender_unknown),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = stringResource(R.string.thread_reply_count, thread.replyCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            ConversationBadges(
                unreadCount = thread.unreadCount,
                unreadMentions = if (thread.isDmThread) 0L else thread.unreadMentions,
                unreadReactions = thread.unreadReactions,
            )
        }
    }
}

@Composable
private fun ArchivedEntry(unreadCount: Long, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Archive,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.archived_entry_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.archived_entry_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (unreadCount > 0) {
            Spacer(modifier = Modifier.width(8.dp))
            Badge {
                Text(if (unreadCount > 99) "99+" else unreadCount.toString())
            }
        }
    }
}

@Composable
private fun ArchivedList(
    archivedChats: List<ChatDto>,
    archivedThreads: List<ThreadDto>,
    onBack: () -> Unit,
    onOpenChat: (chatId: String, title: String) -> Unit,
    onOpenThread: (ThreadDto) -> Unit,
) {
    LazyColumn {
        item(key = "archived_back") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onBack)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.settings_back),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.archived_back),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            HorizontalDivider()
        }
        if (archivedChats.isEmpty() && archivedThreads.isEmpty()) {
            item(key = "archived_empty") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.archived_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            if (archivedChats.isNotEmpty()) {
                item(key = "archived_chats_header") {
                    SectionHeader(text = stringResource(R.string.tab_group))
                }
                items(archivedChats, key = { "archived_chat:${it.id}" }) { chat ->
                    val title = chat.displayName ?: stringResource(R.string.tab_group)
                    ChatItem(chat = chat, onClick = { onOpenChat(chat.id, title) })
                    HorizontalDivider()
                }
            }
            if (archivedThreads.isNotEmpty()) {
                item(key = "archived_threads_header") {
                    SectionHeader(text = stringResource(R.string.tab_threads))
                }
                items(
                    archivedThreads,
                    key = { "archived_thread:${it.chatId}:${it.threadRootMessage?.id}" },
                ) { thread ->
                    ThreadItem(thread = thread, onClick = { onOpenThread(thread) })
                    HorizontalDivider()
                }
            }
        }
    }
}
