package net.paigu.chahua.ui.chat

import android.Manifest
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.window.embedding.ActivityEmbeddingController
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.PinDto
import net.paigu.chahua.data.models.UserDto
import net.paigu.chahua.data.models.displayName
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.core.isMeteredNetwork
import net.paigu.chahua.data.AppLocale
import net.paigu.chahua.data.FontSizeOption
import net.paigu.chahua.data.VideoCache
import net.paigu.chahua.data.VoiceCache
import net.paigu.chahua.data.models.StickerSummaryDto
import net.paigu.chahua.ui.common.AuthAsyncImage
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.common.UserProfileDialog
import net.paigu.chahua.ui.common.formatTime
import net.paigu.chahua.ui.common.groupPresenceText
import net.paigu.chahua.ui.common.localDateOf
import net.paigu.chahua.ui.common.messagePreviewText
import net.paigu.chahua.ui.common.MessageListSkeleton
import net.paigu.chahua.ui.common.presenceText
import net.paigu.chahua.ui.common.messagePreviewText
import net.paigu.chahua.ui.common.renderMentionsAsText
import net.paigu.chahua.ui.chat.components.AttachMenuSheet
import net.paigu.chahua.ui.chat.components.DraftAttachmentPreview
import net.paigu.chahua.ui.chat.components.EditBanner
import net.paigu.chahua.ui.chat.components.MentionSuggestions
import net.paigu.chahua.ui.chat.components.MessageBubble
import net.paigu.chahua.ui.chat.components.PendingBubble
import net.paigu.chahua.ui.chat.components.ReplyBanner
import net.paigu.chahua.ui.chat.components.StickerPanel
import net.paigu.chahua.ui.chat.components.SystemMessageLine
import net.paigu.chahua.ui.chat.components.VoicePhase
import net.paigu.chahua.ui.chat.components.VoicePlaybackBar
import net.paigu.chahua.ui.chat.components.VoiceRecorderRef
import net.paigu.chahua.ui.chat.components.VoiceRecordingPanel
import net.paigu.chahua.ui.chat.components.VideoPlayback
import net.paigu.chahua.ui.chat.components.chatItemKey
import net.paigu.chahua.ui.group.GroupInfoActivity
import net.paigu.chahua.ui.invite.InviteRedeemActivity
import net.paigu.chahua.ui.main.MainActivity
import net.paigu.chahua.ui.media.MediaViewerActivity
import net.paigu.chahua.ui.media.MediaViewerItem
import net.paigu.chahua.ui.media.DownloadedFileActions
import net.paigu.chahua.ui.theme.ChahuaTheme
import net.paigu.chahua.data.ImageCompressor
import net.paigu.chahua.ui.theme.LocalAppSettings
import net.paigu.chahua.ui.theme.setUpEdgeToEdge
import java.io.File
import java.nio.ByteBuffer
import java.time.Duration
import java.time.Instant
import java.util.Base64
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 一次可选择的照片/视频数量上限。 */
private const val MAX_PICKED_ATTACHMENTS = 10

/** 单张图片上传上限：压缩后仍超过则拒绝发送。 */
private const val MAX_IMAGE_UPLOAD_BYTES = 20L * 1024 * 1024

/** 视频消息在屏幕上停留多久后开始预缓存。 */
private const val VIDEO_PRECACHE_DWELL_MS = 1_300L

/** 自动预缓存的大小上限：超过这个体积的视频不自动缓存，只能用户手动点开。 */
private const val MAX_AUTO_PRECACHE_BYTES = 100L * 1024 * 1024

class ChatActivity : ComponentActivity() {

    private val viewModel: ChatViewModel by viewModels()
    private val stickersViewModel: net.paigu.chahua.ui.main.StickersViewModel by viewModels()
    private val groupInfoLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            finishToHome()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase, AppGraph.settings.snapshot().language))
    }

    companion object {
        private const val EXTRA_CHAT_ID = "chat_id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_THREAD_ID = "thread_root_id"
        private const val EXTRA_REPLY_COUNT = "reply_count"
        private const val EXTRA_MESSAGE_ID = "message_id"
        private const val EXTRA_ARCHIVED = "archived"

        /** 直接展开置顶消息列表（`/chats/chat/{id}/pins` 深链用）。 */
        private const val EXTRA_OPEN_PINS = "open_pins"

        fun createIntent(
            context: Context,
            chatId: String,
            title: String,
            messageId: String? = null,
            openPins: Boolean = false,
        ): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_CHAT_ID, chatId)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_MESSAGE_ID, messageId)
                .putExtra(EXTRA_OPEN_PINS, openPins)

        fun createThreadIntent(
            context: Context,
            chatId: String,
            title: String,
            threadRootId: String?,
            replyCount: Long,
            messageId: String? = null,
            archived: Boolean = false,
            openPins: Boolean = false,
        ): Intent = Intent(context, ChatActivity::class.java)
            .putExtra(EXTRA_CHAT_ID, chatId)
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_THREAD_ID, threadRootId)
            .putExtra(EXTRA_REPLY_COUNT, replyCount)
            .putExtra(EXTRA_MESSAGE_ID, messageId)
            .putExtra(EXTRA_ARCHIVED, archived)
            .putExtra(EXTRA_OPEN_PINS, openPins)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setUpEdgeToEdge()
        val chatId = intent.getStringExtra(EXTRA_CHAT_ID) ?: run {
            finish()
            return
        }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: getString(R.string.tab_chats)
        val threadId = intent.getStringExtra(EXTRA_THREAD_ID)
        val replyCount = intent.getLongExtra(EXTRA_REPLY_COUNT, 0L)
        val messageId = intent.getStringExtra(EXTRA_MESSAGE_ID)
        val archived = intent.getBooleanExtra(EXTRA_ARCHIVED, false)
        val openPins = intent.getBooleanExtra(EXTRA_OPEN_PINS, false)
        viewModel.init(chatId, title, threadId, replyCount, messageId)

        // 嵌入到右栏时隐藏返回按钮，右栏独占屏幕；手机/窄屏仍显示返回键。
        val embedded = ActivityEmbeddingController.getInstance(this).isActivityEmbedded(this)

        setContent {
            ChahuaTheme {
                ChatScreen(
                    viewModel = viewModel,
                    stickersViewModel = stickersViewModel,
                    chatId = chatId,
                    threadId = threadId,
                    openPinsInitially = openPins,
                    onBack = if (embedded) null else ({ finishToHome() }),
                    onOpenGroupInfo = { groupInfoLauncher.launch(GroupInfoActivity.createIntent(this, chatId)) },
                    threadArchived = archived,
                    onArchiveDone = { finishToHome() },
                    onOpenThread = { rootId ->
                        startActivity(
                            ChatActivity.createThreadIntent(
                                context = this,
                                chatId = chatId,
                                title = title,
                                threadRootId = rootId,
                                replyCount = 0L,
                            ),
                        )
                    },
                    onOpenMedia = { items, index ->
                        // 视频：直接全屏播放，不先弹查看器控件。
                        val hideControls = items.getOrNull(index)?.kind?.startsWith("video") == true
                        startActivity(
                            MediaViewerActivity.createIntent(
                                context = this,
                                items = items,
                                index = index,
                                hideControls = hideControls,
                            ),
                        )
                    },
                )
            }
        }
    }

    /** 聊天页返回时先回主页：任务栈里有 MainActivity 时直接关闭；
     *  从通知冷启动时聊天页是栈根，则先拉起主页再关闭，保证下一次返回才退出。 */
    private fun finishToHome() {
        if (isTaskRoot()) {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK,
                ),
            )
        }
        finish()
    }
}

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun ChatScreen(
    viewModel: ChatViewModel,
    stickersViewModel: net.paigu.chahua.ui.main.StickersViewModel,
    chatId: String,
    threadId: String? = null,
    /** 深链直达：进入后立刻展开置顶列表（`/chats/chat/{id}[/thread/{root}]/pins`）。 */
    openPinsInitially: Boolean = false,
    onBack: (() -> Unit)?,
    onOpenGroupInfo: () -> Unit = {},
    onOpenThread: (String) -> Unit = {},
    threadArchived: Boolean = false,
    onArchiveDone: () -> Unit = {},
    onOpenMedia: (items: List<MediaViewerItem>, index: Int) -> Unit,
    consumeNavigationBarsInset: Boolean = true,
) {
    val uiState by viewModel.uiState.collectAsState()
    val messages by viewModel.messages.collectAsState()
    // 系统消息里的目标用户可能只带 uid（入群/退群/被添加）；用已加载消息的发送者与 DM 对端补全资料。
    val senderDirectory = remember(messages, uiState.peer) {
        buildMap {
            messages.forEach { item ->
                (item as? ChatItem.Server)?.message?.sender?.let { put(it.uid, it) }
            }
            uiState.peer?.let { put(it.uid, it.toUserDto()) }
        }
    }
    val connectionState by viewModel.connectionState.collectAsState()
    val latencyMs by viewModel.latencyMs.collectAsState()
    val quickReactions by viewModel.quickReactionEmojis.collectAsState()
    val pendingForward by viewModel.pendingForward.collectAsState()
    val readReceiptId by viewModel.readReceiptId.collectAsState()
    val peerPresence by viewModel.peerPresence.collectAsState()
    val groupPresence by viewModel.groupPresence.collectAsState()
    val mentionJumpIds by viewModel.mentionJumpIds.collectAsState()
    val reactionJumpIds by viewModel.reactionJumpIds.collectAsState()
    val voiceState by net.paigu.chahua.ui.chat.components.VoicePlayback.state.collectAsState()
    // 语音倍速是持久化设置：进入页面时把状态同步一次（未播放时也能显示正确的倍速）。
    LaunchedEffect(Unit) {
        net.paigu.chahua.ui.chat.components.VoicePlayback.syncSpeedWithSettings()
    }
    // 「N 分钟前」这类文案需要按时间推进重算：每 30 秒刷新一次时间戳即可。
    var presenceNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            presenceNow = System.currentTimeMillis()
        }
    }
    val context = LocalContext.current
    val me = viewModel.myUser()
    val appSettings = LocalAppSettings.current
    val enterToSend = appSettings.enterToSend
    val mentionCandidates by viewModel.mentionCandidates.collectAsState()
    val forwardForHere = pendingForward?.takeIf {
        it.targetChatId == chatId && it.targetThreadId == threadId
    }
    var showRecallConfirm by remember { mutableStateOf(false) }
    /** 从引用预览跳走前的落点：下箭头优先回到这里（PWA 的三级优先）。 */
    var returnTarget by remember { mutableStateOf<String?>(null) }

    var videoResumed by remember { mutableStateOf(false) }

    // 会话页可见时收到的新消息直接算已读（不可见时保留未读红点）。
    LifecycleResumeEffect(Unit) {
        viewModel.setVisible(true)
        videoResumed = true
        onPauseOrDispose {
            viewModel.setVisible(false)
            videoResumed = false
            VideoPlayback.setInlineVisible(context, null)
        }
    }

    // 多选模式下返回键先退出多选，而不是直接离开会话。
    BackHandler(enabled = uiState.selectionMode) { viewModel.exitSelection() }

    var input by remember { mutableStateOf(TextFieldValue("")) }
    // 输入框里 @名字 对应的 uid：发送时编码回 @[uid:N]，退格时用来整段删除。
    var mentionDirectory by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    // 草稿恢复 / 编辑历史消息时输入框里可能已经有别的 @名字，用时间线里出现过的用户兜底。
    val mentionNameIndex = remember(senderDirectory) {
        senderDirectory.values
            .mapNotNull { user ->
                user.name?.takeIf { it.isNotBlank() }?.let { name -> name to user.uid }
            }
            .toMap()
    }
    val activeMentionQuery = remember(input) { extractActiveMentionQuery(input.text) }

    // 换会话时清掉上一个会话的提及映射，避免同名不同 uid 串用。
    LaunchedEffect(viewModel, chatId, threadId) {
        mentionDirectory = emptyMap()
    }

    LaunchedEffect(Unit) {
        val restored = viewModel.loadDraft()
        if (restored.text.isNotBlank()) {
            input = TextFieldValue(restored.text, selection = TextRange(restored.text.length))
        }
        // 回复目标只存了消息 ID：消息还在时间线里就恢复引用条，找不到就静默放弃。
        restored.replyToId?.let { replyId ->
            val target = viewModel.messages.value
                .filterIsInstance<ChatItem.Server>()
                .firstOrNull { it.message.id == replyId }
                ?.message
            if (target != null) viewModel.setReplyTarget(target)
        }
    }
    LaunchedEffect(input.text) {
        delay(400)
        viewModel.saveDraft(input.text)
    }
    // 草稿里的链接预览：打字停顿后按需拉取（实时通道不可用时静默跳过）。
    LaunchedEffect(input.text) {
        delay(500)
        viewModel.loadDraftLinkPreviews(input.text)
    }
    LaunchedEffect(uiState.notice) {
        uiState.notice?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeNotice()
        }
    }

    LaunchedEffect(activeMentionQuery) {
        if (activeMentionQuery == null) {
            viewModel.clearMentionCandidates()
        } else {
            viewModel.searchMentionCandidates(activeMentionQuery)
        }
    }
    var editingMessage by remember { mutableStateOf<MessageDto?>(null) }
    var profileUser by remember { mutableStateOf<UserDto?>(null) }
    var stickerSource by remember { mutableStateOf<MessageDto?>(null) }
    var profileFriendStatus by remember { mutableStateOf<Boolean?>(null) }
    var showAddFriendSheet by remember { mutableStateOf(false) }
    var reactionDetailsMessage by remember { mutableStateOf<MessageDto?>(null) }
    var emojiPickerMessage by remember { mutableStateOf<MessageDto?>(null) }
    var stickerPreviewId by remember { mutableStateOf<String?>(null) }
    var showPinList by remember { mutableStateOf(openPinsInitially) }
    var drafts by remember { mutableStateOf<List<DraftAttachment>>(emptyList()) }
    // 有未发送的附件或正在编辑消息时，返回先确认再丢弃；纯文字草稿会自动保存，不打断。
    var showDiscardConfirm by remember { mutableStateOf(false) }
    BackHandler(
        enabled = !uiState.selectionMode && (drafts.isNotEmpty() || editingMessage != null),
    ) {
        showDiscardConfirm = true
    }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showEmojiPanel by remember { mutableStateOf(false) }
    var pendingVideoUri by remember { mutableStateOf<Uri?>(null) }
    var videoPickQueue by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showVideoDialog by remember { mutableStateOf(false) }
    var compressingVideo by remember { mutableStateOf(false) }
    var cameraPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var cameraVideoUri by remember { mutableStateOf<Uri?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val windowInfo = LocalWindowInfo.current
    val composerFocusRequester = remember { FocusRequester() }
    /** 自增该值即表示“让输入框重新获得焦点并弹出键盘”。 */
    var composerFocusSignal by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // 长消息折叠：只记「已展开」的消息 id。key 带话题开关，离开会话 / 切话题时组合销毁，状态自然清空。
    var expandedTextIds by remember(uiState.threadMode) { mutableStateOf(emptySet<String>()) }

    /** 切换某条消息正文的展开态（折叠状态按 message id，避免 LazyColumn 复用行串状态）。 */
    fun toggleTextExpanded(messageId: String) {
        expandedTextIds = if (messageId in expandedTextIds) {
            expandedTextIds - messageId
        } else {
            expandedTextIds + messageId
        }
    }

    /**
     * 滚动到指定消息（按当前时间线换算 LazyColumn 的反向下标）。
     *
     * 目标可能在折叠区里：先展开、等一帧重新测量行高，再滚过去。
     */
    fun scrollToMessage(messageId: String) {
        expandedTextIds = expandedTextIds + messageId
        scope.launch {
            withFrameNanos { }
            val index = messages.indexOfFirst { it is ChatItem.Server && it.message.id == messageId }
            if (index >= 0) {
                listState.animateScrollToItem(messages.lastIndex - index)
            }
        }
    }
    var restoreScrollKey by remember { mutableStateOf<String?>(null) }
    var voicePhase by remember { mutableStateOf<VoicePhase?>(null) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    var voiceDurationMs by remember { mutableStateOf(0L) }
    val voiceRecorderRef = remember { VoiceRecorderRef() }

    /** 输入框获得焦点并自动弹出键盘：引用消息、@提及等操作后调用。 */
    fun focusComposer() {
        showEmojiPanel = false
        composerFocusSignal++
    }

    LaunchedEffect(composerFocusSignal) {
        if (composerFocusSignal == 0) return@LaunchedEffect
        // 长按消息的操作浮层会抢占窗口焦点，需等它关闭后再聚焦，否则键盘不会弹出。
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        runCatching { composerFocusRequester.requestFocus() }
        // 等一帧让输入会话建立后再请求 IME，避免键盘被忽略。
        withFrameNanos { }
        keyboard?.show()
    }

    LaunchedEffect(profileUser) {
        val user = profileUser
        if (user == null) {
            profileFriendStatus = null
        } else {
            viewModel.isFriendWith(user.uid) { profileFriendStatus = it }
        }
    }

    fun beginVoiceRecording(appContext: Context) {
        if (voicePhase != null) return
        val dir = File(appContext.cacheDir, "voice").apply { mkdirs() }
        val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        val recorder = if (Build.VERSION.SDK_INT >= 31) {
            MediaRecorder(appContext)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        val started = runCatching {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioEncodingBitRate(128_000)
            recorder.setAudioSamplingRate(44_100)
            recorder.setOutputFile(file.absolutePath)
            recorder.prepare()
            recorder.start()
        }
        if (started.isSuccess) {
            voiceRecorderRef.recorder = recorder
            voiceFile = file
            voiceDurationMs = 0L
            voicePhase = VoicePhase.RECORDING
        } else {
            runCatching { recorder.release() }
            Toast.makeText(
                appContext,
                R.string.chat_voice_start_failed,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val recordAudioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            beginVoiceRecording(context)
        } else {
            Toast.makeText(
                context,
                R.string.chat_voice_permission_denied,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun finishVoiceRecording() {
        runCatching { voiceRecorderRef.recorder?.stop() }
        runCatching { voiceRecorderRef.recorder?.release() }
        voiceRecorderRef.recorder = null
        voicePhase = VoicePhase.RECORDED
    }

    fun cancelVoiceRecording() {
        runCatching { voiceRecorderRef.recorder?.stop() }
        runCatching { voiceRecorderRef.recorder?.release() }
        voiceRecorderRef.recorder = null
        voiceFile?.delete()
        voiceFile = null
        voicePhase = null
    }

    fun sendVoiceRecording() {
        val file = voiceFile?.takeIf { it.exists() } ?: return
        voicePhase = null
        runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
        }.onSuccess { uri ->
            viewModel.sendVoice(
                uriString = uri.toString(),
                mimeType = "audio/mp4",
                fileName = file.name,
                onDone = {
                    file.delete()
                    voiceFile = null
                },
            )
        }.onFailure {
            voiceFile = null
            Toast.makeText(
                context,
                context.getString(R.string.chat_voice_send_failed),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    LaunchedEffect(voicePhase) {
        while (voicePhase == VoicePhase.RECORDING) {
            delay(1000)
            voiceDurationMs += 1000
        }
    }

    fun requestVoiceRecording() {
        if (Build.VERSION.SDK_INT >= 23 &&
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            beginVoiceRecording(context)
        }
    }


    /** 私聊里自己发出的这条消息是否已被对方读到（群聊恒为 false）。 */
    fun readByPeer(message: MessageDto): Boolean {
        if (!uiState.isDm || message.sender.uid != viewModel.myUid()) return false
        val receipt = readReceiptId?.toLongOrNull() ?: return false
        val id = message.id.toLongOrNull() ?: return false
        return id <= receipt
    }

    fun sendCurrentMessage() {
        // 输入框里显示的是 @名字，发出去之前编码回协议里的 @[uid:N]；
        // 时间线里出现过的用户作为兜底，覆盖草稿恢复、编辑历史消息这类场景。
        val text = encodeMentionsForSend(
            input.text.trim(),
            mentionNameIndex + mentionDirectory +
                mentionCandidates.mapNotNull { user ->
                    user.name?.takeIf { it.isNotBlank() }?.let { it to user.uid }
                },
        )
        val attachments = drafts
        val editing = editingMessage
        // 待转发状态：输入框里的内容作为「附言」，随转发一起提交。
        if (viewModel.pendingForwardForCurrent() != null) {
            viewModel.sendPendingForward(text)
            // 只清空附言，保留已选附件：转发与附件是两件事，不能悄悄丢掉附件。
            input = TextFieldValue("")
            showEmojiPanel = false
            return
        }
        if (text.isEmpty() && attachments.isEmpty() && editing == null) return
        // 发言权限：被群策略或成员级限制挡住时只提示，不发请求（服务端仍会二次校验）。
        if (!viewModel.canSendHere() && viewModel.pendingForwardForCurrent() == null) {
            viewModel.notifySpeakingBlocked()
            return
        }
        if (editing != null) {
            if (text.isNotBlank()) {
                viewModel.editMessage(
                    messageId = editing.id,
                    newText = text,
                    attachmentIds = editing.attachments.map { it.id },
                )
            }
            editingMessage = null
            input = TextFieldValue("")
            drafts = emptyList()
            showEmojiPanel = false
            return
        }
        if (attachments.isEmpty()) {
            viewModel.sendDraft(text, null)
        } else {
            // 多张图片合并为一条消息发送；视频/文件仍各自发送。
            val images = attachments.filter { it.kind == "image" }
            val others = attachments.filter { it.kind != "image" }
            if (images.isNotEmpty()) {
                viewModel.sendImagesBatch(text, images)
            }
            others.forEachIndexed { index, attachment ->
                viewModel.sendDraft(
                    if (images.isEmpty() && index == 0) text else "",
                    attachment,
                )
            }
        }
        input = TextFieldValue("")
        drafts = emptyList()
        editingMessage = null
        showEmojiPanel = false
    }

    /** 真正把附件加到待发送列表；[mimeOverride] 用于压缩后已改写类型的场景。 */
    fun appendDraft(uri: Uri, kind: String, compressVideo: Boolean, mimeOverride: String?) {
        if (drafts.size >= MAX_PICKED_ATTACHMENTS) return
        val resolver = context.contentResolver
        val mime = mimeOverride ?: resolver.getType(uri) ?: when (kind) {
            "image" -> "image/jpeg"
            "video" -> "video/mp4"
            else -> "application/octet-stream"
        }
        val name = queryDisplayName(context, uri)
            ?: "file_${System.currentTimeMillis()}"
        drafts = drafts + DraftAttachment(
            uriString = uri.toString(),
            mimeType = mime,
            fileName = name,
            kind = kind,
            compressVideo = compressVideo,
        )
        showEmojiPanel = false
    }

    fun addDraft(uri: Uri, kind: String, compressVideo: Boolean = false) {
        if (drafts.size >= MAX_PICKED_ATTACHMENTS) return
        // 图片在入队前先压缩：发送时只上传压缩后的字节，弱网下也快得多。
        if (kind == "image" && appSettings.compressImages) {
            scope.launch {
                val prepared = ImageCompressor.compress(context, uri, MAX_IMAGE_UPLOAD_BYTES)
                if (prepared == null) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.chat_image_too_large),
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@launch
                }
                appendDraft(prepared.uri, kind, compressVideo, prepared.mimeType)
            }
            return
        }
        appendDraft(uri, kind, compressVideo, null)
    }

    /** 依次弹出待处理视频的压缩确认框。 */
    fun promptNextVideo() {
        val next = videoPickQueue.firstOrNull()
        if (next != null) {
            videoPickQueue = videoPickQueue.drop(1)
            pendingVideoUri = next
            showVideoDialog = true
        } else {
            pendingVideoUri = null
            showVideoDialog = false
        }
    }

    /** 在输入框光标处插入对 [user] 的 @提及；自己的 uid 视为无效（不插入）。 */
    fun insertMention(user: UserDto): Boolean {
        if (user.uid == viewModel.myUid()) return false
        val name = user.name?.takeIf { it.isNotBlank() } ?: return false
        val current = input
        val start = current.selection.start.coerceIn(0, current.text.length)
        val end = current.selection.end.coerceIn(start, current.text.length)
        val head = current.text.substring(0, start)
        val tail = current.text.substring(end)
        // 前后各留一个空格：避免「你好@张三」粘连，也方便退格整段删除。
        val prefix = if (head.isNotEmpty() && !head.last().isWhitespace()) " " else ""
        val suffix = if (tail.isNotEmpty() && tail.first().isWhitespace()) "" else " "
        val token = "@$name"
        val insert = prefix + token + suffix
        input = TextFieldValue(
            text = head + insert + tail,
            selection = TextRange(head.length + insert.length),
        )
        mentionDirectory = mentionDirectory + (name to user.uid)
        return true
    }

    /** 长按他人头像：在输入框光标处快速插入 @提及，并自动弹出键盘。 */
    fun quickMention(user: UserDto) {
        if (!insertMention(user)) return
        focusComposer()
    }

    /** 回复消息（右滑或菜单点选）后的处理：按设置决定是否自动插入 @对方，并弹出键盘。 */
    fun startReply(message: MessageDto) {
        viewModel.setReplyTarget(message)
        if (appSettings.replyWithMention) insertMention(message.sender)
        focusComposer()
    }

    val nearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            info.visibleItemsInfo.firstOrNull()?.index ?: 0 <= 3
        }
    }
    val needOlder by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 3 && info.totalItemsCount > 30
        }
    }

    LaunchedEffect(messages.size) {
        // 定位到未读位置之前不要吸底：首屏只有最近一页时吸底会把用户直接带到最新消息处，
        // 之后 scrollToMessageId 再滚回去，看起来就像「定位失败」。
        if (messages.isNotEmpty() &&
            uiState.scrollToMessageId == null &&
            !uiState.initialScrollPending &&
            nearBottom
        ) {
            listState.scrollToItem(0)
        }
    }
    LaunchedEffect(uiState.scrollToMessageId, messages) {
        val target = uiState.scrollToMessageId ?: return@LaunchedEffect
        val index = messages.indexOfFirst {
            it is ChatItem.Server && it.message.id == target
        }
        if (index >= 0) {
            // 跳转目标可能在折叠区里：先展开，等这一帧重新测量完再定位。
            expandedTextIds = expandedTextIds + target
            withFrameNanos { }
            listState.scrollToItem(messages.lastIndex - index)
            viewModel.clearScrollTarget()
        }
    }
    // 高亮动画与气泡内的 1.4s 淡出对齐，播完清掉标记避免重复触发。
    LaunchedEffect(uiState.highlightMessageId) {
        if (uiState.highlightMessageId != null) {
            delay(1_600)
            viewModel.clearHighlight()
        }
    }
    LaunchedEffect(messages) {
        val key = restoreScrollKey ?: return@LaunchedEffect
        val index = messages.indexOfFirst { chatItemKey(it) == key }
        if (index >= 0) {
            listState.scrollToItem(messages.lastIndex - index)
            restoreScrollKey = null
        }
    }
    LaunchedEffect(needOlder) {
        if (needOlder) viewModel.loadOlder()
    }

    // 浮动日期：滚动时在顶部显示当前可见消息的日期，停止滚动 1.2s 后淡出。
    val shortDayPattern = stringResource(R.string.time_format_month_day)
    val fullDayPattern = stringResource(R.string.time_format_year_month_day)
    val todayForDate = remember { java.time.LocalDate.now() }
    fun dayLabel(iso: String?): String? {
        val date = localDateOf(iso) ?: return null
        val pattern = if (date.year == todayForDate.year) shortDayPattern else fullDayPattern
        return date.format(java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.getDefault()))
    }
    var floatingDateText by remember { mutableStateOf<String?>(null) }
    var floatingDateVisible by remember { mutableStateOf(false) }
    val messagesForDate by rememberUpdatedState(messages)
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.isScrollInProgress }
            .collectLatest { (index, scrolling) ->
                val item = messagesForDate.getOrNull(messagesForDate.lastIndex - index)
                val iso = when (item) {
                    is ChatItem.Server -> item.message.createdAt
                    is ChatItem.Pending -> item.pending.createdAt
                    else -> null
                }
                dayLabel(iso)?.let { floatingDateText = it }
                if (scrolling) {
                    floatingDateVisible = true
                } else {
                    delay(1_200)
                    floatingDateVisible = false
                }
            }
    }
    // 视频预缓存：停留在包含视频的消息上约 1.3 秒（期间画面不再变化）后自动开始缓存；
    // 快速滑过不会触发，设置里可整体关闭以省流量；计费网络下是否自动缓存另有一项开关。
    val currentMessages by rememberUpdatedState(messages)
    val videoPrecacheEnabled = appSettings.videoPrecacheEnabled
    val videoPrecacheOnMetered = appSettings.videoPrecacheOnMetered
    LaunchedEffect(listState, videoPrecacheEnabled, videoPrecacheOnMetered) {
        if (!videoPrecacheEnabled) return@LaunchedEffect
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo
                .mapNotNull { info ->
                    (currentMessages.getOrNull(currentMessages.lastIndex - info.index)
                        as? ChatItem.Server)?.message
                }
                .flatMap { message -> message.attachments.filter { it.kind.startsWith("video") } }
                .map { Triple(it.url, it.size, it.fileName) }
                .distinct()
        }
            .debounce(VIDEO_PRECACHE_DWELL_MS)
            .collect { videos ->
                // 计费网络下是否自动缓存由设置决定（默认允许）。
                if (!videoPrecacheOnMetered && isMeteredNetwork(context)) return@collect
                videos.forEach { (url, size, fileName) ->
                    // 正在内嵌播放的视频已经由播放器的 CacheDataSource 边播边写，不能同时再起一路下载。
                    if (VideoPlayback.state.value.url == url) return@forEach
                    // 超过 100MB 的视频不自动缓存，交给用户手动点开（体积未知时按可缓存处理）。
                    if (size <= MAX_AUTO_PRECACHE_BYTES) {
                        VideoCache.preCache(
                            url = url,
                            totalHint = size,
                            fileName = fileName,
                            recordHistory = false,
                        )
                    }
                }
            }
    }
    // 静音内嵌自动播放：选可见区域内最靠近屏幕中心的那条视频（同一时刻只有一个），
    // 不要求先完整缓存；离开前台或滚出可见区域立即暂停。
    LaunchedEffect(listState, videoResumed) {
        if (!videoResumed) {
            VideoPlayback.setInlineVisible(context, null)
            return@LaunchedEffect
        }
        snapshotFlow {
            val info = listState.layoutInfo
            val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo
                .asSequence()
                .filter { it.size > 0 }
                .mapNotNull { visible ->
                    val message = (
                        currentMessages.getOrNull(currentMessages.lastIndex - visible.index)
                            as? ChatItem.Server
                        )?.message
                    val video = message?.attachments
                        ?.firstOrNull { it.kind.startsWith("video") }
                        ?: return@mapNotNull null
                    val itemCenter = visible.offset + visible.size / 2
                    video.url to kotlin.math.abs(itemCenter - viewportCenter)
                }
                .minByOrNull { it.second }
                ?.first
        }
            .distinctUntilChanged()
            .collect { url -> VideoPlayback.setInlineVisible(context, url) }
    }
    DisposableEffect(Unit) {
        onDispose { VideoPlayback.setInlineVisible(context, null) }
    }
    // 语音预缓存：进入聊天页后把当前时间线里已经加载出来的语音加入后台缓存，
    // 不做计费网络限制；再次进入或加载更多消息时会继续补缺。
    val voiceUrls = remember(messages) {
        messages.flatMap { item ->
            (item as? ChatItem.Server)?.message?.attachments
                .orEmpty()
                .filter { it.kind.startsWith("audio") }
                .map { it.url }
                .filter { it.isNotBlank() }
        }.distinct()
    }
    LaunchedEffect(voiceUrls) {
        if (voiceUrls.isNotEmpty()) VoiceCache.preload(voiceUrls)
    }
    LaunchedEffect(uiState.error) {
        uiState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.dismissError()
        }
    }

    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = MAX_PICKED_ATTACHMENTS,
        ),
    ) { uris ->
        uris.forEach { addDraft(it, "image") }
    }
    val pickVideos = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = MAX_PICKED_ATTACHMENTS,
        ),
    ) { uris ->
        if (uris.isNotEmpty()) {
            videoPickQueue = uris
            promptNextVideo()
        }
    }
    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) addDraft(uri, "file")
    }

    // 低版本系统没有系统相册选择器（Photo Picker 从 Android 13 开始自带），
    // 退化到 ACTION_GET_CONTENT 多选，行为与系统相册一致。
    val legacyPickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        uris.forEach { addDraft(it, "image") }
    }
    val legacyPickVideos = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            videoPickQueue = uris.take(MAX_PICKED_ATTACHMENTS)
            promptNextVideo()
        }
    }

    /** 高版本走系统 Photo Picker，低版本走 ACTION_GET_CONTENT 多选。 */
    fun launchImagePicker() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pickImages.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        } else {
            legacyPickImages.launch("image/*")
        }
    }

    fun launchVideoPicker() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pickVideos.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
            )
        } else {
            legacyPickVideos.launch("video/*")
        }
    }
    val takePhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { ok ->
        if (ok) cameraPhotoUri?.let { addDraft(it, "image") }
    }
    val takeVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.CaptureVideo(),
    ) { ok ->
        if (ok) cameraVideoUri?.let {
            videoPickQueue = listOf(it)
            promptNextVideo()
        }
    }

    Scaffold(
        contentWindowInsets = if (consumeNavigationBarsInset) {
            ScaffoldDefaults.contentWindowInsets
        } else {
            WindowInsets(0, 0, 0, 0)
        },
        topBar = {
            if (uiState.selectionMode) {
                SelectionTopBar(
                    count = uiState.selectedIds.size,
                    onExit = { viewModel.exitSelection() },
                    onForward = { viewModel.forwardSelection() },
                    onRecall = { showRecallConfirm = true },
                )
            } else {
            TopAppBar(
                title = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            // 点击标题栏：快速滚到已加载消息的顶部（最早一条）；
                            // 滚到顶后继续上滑仍会自动加载更早的历史。
                            // 可在「设置 → 通用」里关闭。
                            .clickable(
                                enabled = appSettings.tapTitleToScrollTop && messages.isNotEmpty(),
                                onClickLabel = stringResource(R.string.chat_scroll_to_top),
                            ) {
                                scope.launch {
                                    listState.animateScrollToItem(messages.lastIndex)
                                }
                            },
                    ) {
                        Text(
                            text = uiState.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // 第二行固定保留高度：话题显示回复数；私聊显示对端在线状态；
                        // 群聊显示「N 位成员，M 人在线」。没有内容时用空格占位，避免标题跳动。
                        val subtitle = when {
                            uiState.threadMode ->
                                stringResource(R.string.chat_thread_subtitle, uiState.threadReplyCount)

                            uiState.isDm -> presenceText(peerPresence, presenceNow)
                            else -> groupPresenceText(groupPresence)
                        } ?: " "
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (!uiState.threadMode && peerPresence?.online == true) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.chat_back),
                            )
                        }
                    }
                },
                actions = {
                    val statusText = when (connectionState) {
                        net.paigu.chahua.data.WsStatus.CONNECTED -> stringResource(R.string.chat_status_online)
                        net.paigu.chahua.data.WsStatus.CONNECTING -> stringResource(R.string.chat_status_connecting)
                        net.paigu.chahua.data.WsStatus.DISCONNECTED -> stringResource(R.string.chat_status_offline)
                    }
                    val latencyDisplay = if (appSettings.showLatency &&
                        connectionState == net.paigu.chahua.data.WsStatus.CONNECTED
                    ) {
                        latencyMs?.let { stringResource(R.string.chat_latency_value, it) } ?: "--"
                    } else {
                        null
                    }
                    val statusHeightModifier = if (uiState.threadMode) {
                        Modifier
                            .height(48.dp)
                            .wrapContentHeight(Alignment.CenterVertically)
                    } else {
                        Modifier
                    }
                    Row(
                        modifier = Modifier.padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = statusHeightModifier,
                            color = if (connectionState == net.paigu.chahua.data.WsStatus.CONNECTED) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (latencyDisplay != null) {
                            Text(
                                text = " · ",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = latencyDisplay,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = statusHeightModifier,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (uiState.threadMode) {
                        IconButton(
                            onClick = {
                                if (threadArchived) {
                                    viewModel.unarchiveCurrentThread(onArchiveDone)
                                } else {
                                    viewModel.archiveCurrentThread(onArchiveDone)
                                }
                            },
                        ) {
                            Icon(
                                Icons.Filled.NotificationsOff,
                                contentDescription = stringResource(
                                    if (threadArchived) {
                                        R.string.chat_unarchive
                                    } else {
                                        R.string.chat_archive
                                    },
                                ),
                            )
                        }
                    } else {
                        IconButton(
                            onClick = {
                                if (uiState.isDm) {
                                    uiState.peer?.let { profileUser = it.toUserDto() }
                                } else {
                                    onOpenGroupInfo()
                                }
                            },
                        ) {
                            Icon(
                                Icons.Filled.Info,
                                contentDescription = stringResource(R.string.chat_group_info),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
            }
        },
        bottomBar = {
            Column(
                // 输入区 Surface 延伸到透明导航栏后面（沉浸式），
                // 输入控件本身通过 Row 的 navigationBarsPadding 避开导航按钮。
                modifier = Modifier.imePadding(),
            ) {
                if (activeMentionQuery != null && mentionCandidates.isNotEmpty()) {
                    MentionSuggestions(
                        candidates = mentionCandidates,
                        onSelect = { user ->
                            val name = user.name.orEmpty()
                            if (name.isNotBlank()) {
                                input = replaceMentionToken(input, name)
                                mentionDirectory = mentionDirectory + (name to user.uid)
                            }
                            focusComposer()
                        },
                    )
                }
                forwardForHere?.let { pending ->
                    PendingForwardBanner(
                        pending = pending,
                        onChangeTarget = { viewModel.openForwardPicker() },
                        onCancel = { viewModel.cancelPendingForward() },
                    )
                }
                if (input.text.isNotBlank() && uiState.linkPreviews.isNotEmpty()) {
                    ComposerLinkPreviews(
                        previews = uiState.linkPreviews,
                        disabled = uiState.disabledLinkPreviews,
                        onToggle = viewModel::toggleLinkPreview,
                    )
                }
                editingMessage?.let { editing ->
                    EditBanner(
                        message = editing,
                        onDismiss = {
                            editingMessage = null
                            input = TextFieldValue("")
                        },
                    )
                }
                ReplyBanner(
                    replyTarget = uiState.replyTarget,
                    onDismiss = { viewModel.setReplyTarget(null) },
                )
                if (drafts.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        drafts.forEachIndexed { index, current ->
                            DraftAttachmentPreview(
                                draft = current,
                                onRemove = {
                                    drafts = drafts.filterIndexed { i, _ -> i != index }
                                },
                            )
                            if (index != drafts.lastIndex) {
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                        }
                    }
                }
                if (compressingVideo) {
                    Text(
                        text = stringResource(R.string.chat_video_compressing),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                AnimatedVisibility(
                    visible = showEmojiPanel,
                    enter = expandVertically(tween(durationMillis = 220)) + fadeIn(
                        tween(durationMillis = 180),
                    ),
                    exit = shrinkVertically(tween(durationMillis = 160)) + fadeOut(
                        tween(durationMillis = 120),
                    ),
                ) {
                    StickerPanel(
                        viewModel = viewModel,
                        onSendSticker = { sticker ->
                            viewModel.sendSticker(sticker)
                        },
                    )
                }
                if (voicePhase == null) {
                    Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (consumeNavigationBarsInset) {
                                    Modifier.navigationBarsPadding()
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        IconButton(
                            onClick = {
                                showAttachMenu = true
                                showEmojiPanel = false
                                keyboard?.hide()
                            },
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = stringResource(R.string.chat_attach),
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        TextField(
                            value = input,
                            onValueChange = { new ->
                                // 退格落在 @名字 上时整段删除，不留下「@张」这种半截提及。
                                // 草稿恢复的提及不在本次输入映射里，用时间线发送者与候选列表兜底。
                                input = applyMentionAwareEdit(
                                    old = input,
                                    new = new,
                                    names = mentionDirectory.keys +
                                        mentionNameIndex.keys +
                                        mentionCandidates.mapNotNull { it.name },
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(composerFocusRequester)
                                .onPreviewKeyEvent { event ->
                                    if (
                                        enterToSend &&
                                        event.type == KeyEventType.KeyDown &&
                                        event.key == Key.Enter &&
                                        !event.isShiftPressed
                                    ) {
                                        sendCurrentMessage()
                                        true
                                    } else {
                                        false
                                    }
                                },
                            placeholder = {
                                val hint = when {
                                    forwardForHere != null -> R.string.chat_forward_comment_hint
                                    viewModel.speakingPlaceholderRes() != null ->
                                        viewModel.speakingPlaceholderRes()!!
                                    else -> R.string.chat_input_placeholder
                                }
                                Text(stringResource(hint))
                            },
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(
                                imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default,
                            ),
                            keyboardActions = KeyboardActions(
                                onSend = { if (enterToSend) sendCurrentMessage() },
                            ),
                            shape = RoundedCornerShape(10.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                        )
                        IconButton(
                            onClick = {
                                showEmojiPanel = !showEmojiPanel
                                showAttachMenu = false
                                if (showEmojiPanel) keyboard?.hide()
                            },
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(
                                Icons.Filled.EmojiEmotions,
                                contentDescription = stringResource(R.string.chat_emoji),
                                tint = if (showEmojiPanel) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        IconButton(
                            onClick = { requestVoiceRecording() },
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(
                                Icons.Filled.Mic,
                                contentDescription = stringResource(R.string.chat_voice_record),
                            )
                        }
                        IconButton(
                            onClick = { sendCurrentMessage() },
                            enabled = (input.text.isNotBlank() || drafts.isNotEmpty() ||
                                forwardForHere != null) && !compressingVideo,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.chat_send),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                } else {
                    Surface(tonalElevation = 3.dp) {
                        VoiceRecordingPanel(
                            phase = voicePhase!!,
                            durationMs = voiceDurationMs,
                            onStop = { finishVoiceRecording() },
                            onCancel = { cancelVoiceRecording() },
                            onSend = { sendVoiceRecording() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (consumeNavigationBarsInset) {
                                        Modifier.navigationBarsPadding()
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // 点击消息区空白处：取消输入框聚焦、收起键盘与表情面板
                // （消息气泡/图片等自身消费点击的子项不受影响）。
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            focusManager.clearFocus()
                            keyboard?.hide()
                            showEmojiPanel = false
                        },
                    )
                },
        ) {
            if (uiState.loading && messages.isEmpty()) {
                MessageListSkeleton()
            } else if (messages.isEmpty()) {
                Text(
                    text = stringResource(R.string.chat_empty),
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    reverseLayout = true,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 12.dp,
                        top = if (uiState.pins.isNotEmpty() && !uiState.threadMode) 56.dp else 8.dp,
                        end = 12.dp,
                        bottom = 8.dp,
                    ),
                ) {
                    itemsIndexed(
                        items = messages.asReversed(),
                        key = { _, item ->
                            when (item) {
                                is ChatItem.Server -> "s:${item.message.id}"
                                is ChatItem.Pending -> "p:${item.pending.clientGeneratedId}"
                            }
                        },
                    ) { index, item ->
                        val grouping = !appSettings.showAvatarsInMessages
                        val chronologicalIndex = messages.lastIndex - index
                        val previousItem = messages.getOrNull(chronologicalIndex - 1)
                        val newerItem = messages.getOrNull(messages.lastIndex - index + 1)
                        fun sameSender(a: ChatItem, b: ChatItem): Boolean = when {
                            a is ChatItem.Server && b is ChatItem.Server ->
                                a.message.sender.uid == b.message.sender.uid
                            a is ChatItem.Pending && b is ChatItem.Pending -> true
                            a is ChatItem.Pending && b is ChatItem.Server ->
                                viewModel.myUid() == b.message.sender.uid
                            a is ChatItem.Server && b is ChatItem.Pending ->
                                a.message.sender.uid == viewModel.myUid()
                            else -> false
                        }
                        fun burstClose(a: ChatItem, b: ChatItem): Boolean {
                            val aTime = when (a) {
                                is ChatItem.Server -> a.message.createdAt
                                is ChatItem.Pending -> a.pending.createdAt
                            }
                            val bTime = when (b) {
                                is ChatItem.Server -> b.message.createdAt
                                is ChatItem.Pending -> b.pending.createdAt
                            }
                            if (aTime == null || bTime == null) return true
                            return try {
                                kotlin.math.abs(
                                    Duration.between(Instant.parse(aTime), Instant.parse(bTime)).toMinutes(),
                                ) <= 10
                            } catch (e: Exception) {
                                true
                            }
                        }
                        val sameSenderWithPrevious = previousItem != null &&
                            sameSender(item, previousItem) &&
                            burstClose(item, previousItem)
                        val sameSenderWithNext = newerItem != null &&
                            sameSender(item, newerItem) &&
                            burstClose(item, newerItem)
                        val showAvatar = !grouping || !sameSenderWithNext
                        val showSenderName = !grouping || !sameSenderWithPrevious
                        val itemModifier = Modifier
                            .padding(
                                top = if (grouping && sameSenderWithPrevious) 0.dp else 6.dp,
                            )
                        // 未读分隔线：进入会话时按服务端已读位置取一次，阅读过程中固定不动。
                        val showUnreadDivider = item is ChatItem.Server &&
                            item.message.id == uiState.unreadDividerBeforeId
                        // item 动画必须挂在 item 根节点上，挂在气泡上不生效（LazyColumn 只认
                        // 根节点的 parent data）。新消息淡入 + 已有消息位移都靠这一处。
                        Column(
                            modifier = Modifier.animateItem(
                                fadeInSpec = tween(durationMillis = 180),
                                fadeOutSpec = tween(durationMillis = 120),
                                placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            ),
                        ) {
                            if (showUnreadDivider) UnreadDivider()
                        when (item) {
                            is ChatItem.Server -> if (item.message.messageType == "system") {
                                // 系统消息：居中一行本地化文案，点击跳转被指向的消息 / 用户。
                                SystemMessageLine(
                                    message = item.message,
                                    onOpenMessage = { id -> viewModel.jumpToMessage(id) },
                                    onOpenUser = { user ->
                                        profileUser = senderDirectory[user.uid] ?: user
                                    },
                                    modifier = itemModifier,
                                )
                            } else MessageBubble(
                                message = item.message,
                                mine = item.message.sender.uid == viewModel.myUid(),
                                myAvatarUrl = me.avatarUrl,
                                myName = me.name,
                                myUid = viewModel.myUid(),
                                isAdmin = uiState.myRole == "admin",
                                isPinned = uiState.pins.any { it.message.id == item.message.id },
                                modifier = itemModifier,
                                showAvatar = showAvatar,
                                showSenderName = showSenderName,
                                threadMode = uiState.threadMode,
                                canPin = uiState.myRole == "admin" || uiState.isDm,
                                readByPeer = uiState.isDm && readByPeer(item.message),
                                isDm = uiState.isDm,
                                selectionMode = uiState.selectionMode,
                                selected = item.message.id in uiState.selectedIds,
                                highlighted = uiState.highlightMessageId == item.message.id,
                                textExpanded = item.message.id in expandedTextIds,
                                onToggleTextExpanded = { toggleTextExpanded(item.message.id) },
                                onToggleSelect = { viewModel.toggleSelection(item.message.id) },
                                onExtendSelection = { viewModel.extendSelectionTo(item.message.id) },
                                onEnterSelection = { viewModel.enterSelection(item.message.id) },
                                onForward = { viewModel.startForward(item.message) },
                                onShareMessage = { shared ->
                                    net.paigu.chahua.ui.share.ShareIntents.shareMessage(
                                        context = context,
                                        message = shared,
                                        chatName = uiState.title,
                                    )
                                },
                                onOpenForwardedRecords = {
                                    context.startActivity(
                                        ForwardedRecordsActivity.createIntent(
                                            context = context,
                                            chatId = item.message.chatId,
                                            messageId = item.message.id,
                                            bundleId = item.message.forwardedBundleId,
                                        ),
                                    )
                                },
                                onOpenInvite = { code ->
                                    context.startActivity(
                                        InviteRedeemActivity.createIntent(context, code),
                                    )
                                },
                                onOpenMedia = onOpenMedia,
                                onDownloadFile = { url, fileName, kind ->
                                    // 已下载的文件直接交给系统打开；下载仍由应用级作用域执行。
                                    DownloadedFileActions.onChatFileClick(
                                        context = context,
                                        url = url,
                                        fileName = fileName,
                                        kind = kind,
                                    ) { result ->
                                        result
                                            .onSuccess {
                                                Toast.makeText(
                                                    context,
                                                    context.getString(R.string.chat_file_downloaded),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                            .onFailure {
                                                Toast.makeText(
                                                    context,
                                                    context.getString(
                                                        R.string.chat_file_download_failed,
                                                        it.message,
                                                    ),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                    }
                                },
                                onOpenSticker = { stickerId -> stickerPreviewId = stickerId },
                                onReply = { startReply(item.message) },
                                onRepeat = { viewModel.repeatMessage(item.message) },
                                onOpenReply = {
                                    // 记录跳走前的落点：下箭头优先回到引用来源。
                                    val anchor = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String
                                    returnTarget = anchor
                                        ?.takeIf { it.startsWith("s:") }
                                        ?.removePrefix("s:")
                                    item.message.replyToMessage?.id?.let(viewModel::jumpToMessage)
                                },
                                onOpenThread = { onOpenThread(item.message.id) },
                                onAvatarClick = { profileUser = it },
                                onAvatarLongClick = { quickMention(it) },
                                onEdit = {
                                    editingMessage = item.message
                                    // 编辑框里也显示 @名字，而不是协议里的 @[uid:N]。
                                    val rendered = renderMentionsAsText(
                                        item.message.message,
                                        item.message.mentions,
                                    )
                                    input = TextFieldValue(
                                        text = rendered,
                                        selection = TextRange(rendered.length),
                                    )
                                    mentionDirectory = mentionDirectory + item.message.mentions
                                        .mapNotNull { mention ->
                                            mention.username?.takeIf { it.isNotBlank() }
                                                ?.let { it to mention.uid }
                                        }
                                    drafts = emptyList()
                                    showEmojiPanel = false
                                },
                                quickReactionEmojis = quickReactions,
                                onQuickReact = { emoji ->
                                    viewModel.toggleReaction(item.message, emoji)
                                },
                                onReactionToggle = { emoji ->
                                    viewModel.toggleReaction(item.message, emoji)
                                },
                                onOpenReactionDetails = {
                                    reactionDetailsMessage = item.message
                                },
                                onOpenEmojiPicker = {
                                    emojiPickerMessage = item.message
                                },
                                onDelete = {
                                    restoreScrollKey = listState.layoutInfo.visibleItemsInfo
                                        .firstOrNull()
                                        ?.key as? String
                                    viewModel.deleteMessage(item.message)
                                },
                                onSaveMessage = {
                                    viewModel.saveMessage(
                                        messageId = item.message.id,
                                        onDone = { toast ->
                                            Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
                                        },
                                        onError = { err ->
                                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                },
                                onPinMessage = {
                                    viewModel.togglePin(
                                        message = item.message,
                                        onDone = { toast ->
                                            Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
                                        },
                                        onError = { err ->
                                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                },
                                onSaveAsSticker = { stickerSource = item.message },
                                onFavoriteSticker = { favorite ->
                                    item.message.sticker?.id?.let { stickerId ->
                                        viewModel.setStickerFavorite(
                                            stickerId = stickerId,
                                            favorite = favorite,
                                            onDone = { toast ->
                                                Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
                                            },
                                            onError = { err ->
                                                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                            },
                                        )
                                    }
                                },
                            )
                            is ChatItem.Pending -> PendingBubble(
                                pending = item.pending,
                                myAvatarUrl = me.avatarUrl,
                                myName = me.name,
                                myUid = viewModel.myUid(),
                                modifier = itemModifier,
                                showAvatar = showAvatar,
                                onAvatarClick = { profileUser = it },
                                onRetry = { viewModel.retryPending(it) },
                                onCancel = { viewModel.cancelPending(it) },
                            )
                        }
                        }
                    }
                    // 向下补页：reverseLayout 下 index 0 在视觉底部，只有窗口之外
                    // 还有更新消息（newerCursor 非空）时才出现。
                    if (uiState.hasNewer) {
                        item(key = "load_newer") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (uiState.loadingNewer) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    TextButton(onClick = { viewModel.loadNewer() }) {
                                        Icon(
                                            Icons.Filled.ArrowDownward,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(R.string.conversation_load_newer))
                                    }
                                }
                            }
                        }
                    }
                    if (uiState.loadingOlder) {
                        item(key = "loading_older") {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(24.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    }
                }
                if (uiState.pins.isNotEmpty() && !uiState.threadMode) {
                    PinBanner(
                        pin = uiState.pins.first(),
                        onClick = { showPinList = true },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
                // 浮动日期压在置顶横幅下方，避免两块浮层重叠；吸顶语音条出现时再往下让位。
                FloatingDateLabel(
                    text = floatingDateText,
                    visible = floatingDateVisible,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(
                            top = when {
                                voiceState.url != null -> 64.dp
                                uiState.pins.isNotEmpty() && !uiState.threadMode -> 60.dp
                                else -> 6.dp
                            },
                        ),
                )
                VoicePlaybackBar(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            // 右下角浮层：未读 @ / 未读表态 / 回到最新，按可用性从下往上堆叠。
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (reactionJumpIds.isNotEmpty()) {
                    TargetJumpButton(
                        icon = Icons.Filled.Favorite,
                        count = reactionJumpIds.size,
                        contentDescription = stringResource(R.string.chat_jump_reactions),
                        onClick = { viewModel.jumpToNextReaction() },
                    )
                }
                if (mentionJumpIds.isNotEmpty()) {
                    TargetJumpButton(
                        icon = Icons.Filled.AlternateEmail,
                        count = mentionJumpIds.size,
                        contentDescription = stringResource(R.string.chat_jump_mentions),
                        onClick = { viewModel.jumpToNextMention() },
                    )
                }
                if (!nearBottom) {
                    FloatingActionButton(
                        onClick = {
                            // 三级优先：引用来源 → 未读起点 → 最新。
                            val target = returnTarget
                            val dividerId = uiState.unreadDividerBeforeId
                            val dividerIndex = messages.indexOfFirst {
                                it is ChatItem.Server && it.message.id == dividerId
                            }
                            val dividerLazyIndex = if (dividerIndex >= 0) messages.lastIndex - dividerIndex else -1
                            when {
                                target != null -> {
                                    returnTarget = null
                                    scrollToMessage(target)
                                }

                                dividerLazyIndex > listState.firstVisibleItemIndex ->
                                    scope.launch { listState.animateScrollToItem(dividerLazyIndex) }

                                else -> scope.launch { listState.scrollToItem(0) }
                            }
                        },
                        modifier = Modifier.size(40.dp),
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                    ) {
                        Icon(
                            Icons.Filled.ArrowDownward,
                            contentDescription = stringResource(R.string.chat_jump_to_latest),
                        )
                    }
                }
            }
        }
    }

    if (showAttachMenu) {
        AttachMenuSheet(
            onDismiss = { showAttachMenu = false },
            onPickPhoto = {
                showAttachMenu = false
                launchImagePicker()
            },
            onPickVideo = {
                showAttachMenu = false
                launchVideoPicker()
            },
            onTakePhoto = {
                showAttachMenu = false
                cameraPhotoUri = createTempUri(context, "jpg")
                takePhoto.launch(cameraPhotoUri!!)
            },
            onTakeVideo = {
                showAttachMenu = false
                cameraVideoUri = createTempUri(context, "mp4")
                takeVideo.launch(cameraVideoUri!!)
            },
            onPickFile = {
                showAttachMenu = false
                openDocument.launch(arrayOf("*/*"))
            },
        )
    }

    val videoUri = pendingVideoUri
    if (videoUri != null && showVideoDialog) {
        AlertDialog(
            onDismissRequest = {
                showVideoDialog = false
                pendingVideoUri = null
                promptNextVideo()
            },
            title = { Text(stringResource(R.string.chat_video_compress_title)) },
            text = { Text(stringResource(R.string.chat_video_compress_question)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showVideoDialog = false
                        pendingVideoUri = null
                        compressingVideo = true
                        viewModel.compressVideo(
                            uriString = videoUri.toString(),
                            onReady = { outputUri ->
                                compressingVideo = false
                                addDraft(
                                    uri = Uri.parse(outputUri),
                                    kind = "video",
                                    compressVideo = true,
                                )
                                pendingVideoUri = null
                                promptNextVideo()
                            },
                            onError = { message ->
                                compressingVideo = false
                                Toast.makeText(
                                    context,
                                    context.getString(
                                        R.string.chat_video_compress_failed,
                                        message,
                                    ),
                                    Toast.LENGTH_SHORT,
                                ).show()
                                pendingVideoUri = null
                                promptNextVideo()
                            },
                        )
                    },
                ) {
                    Text(stringResource(R.string.chat_video_compress))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showVideoDialog = false
                        addDraft(videoUri, "video")
                        pendingVideoUri = null
                        promptNextVideo()
                    },
                ) {
                    Text(stringResource(R.string.chat_video_no_compress))
                }
            },
        )
    }

    stickerSource?.let { message ->
        SaveAsStickerDialog(
            message = message,
            stickersViewModel = stickersViewModel,
            onDismiss = { stickerSource = null },
        )
    }

    profileUser?.let { user ->
        UserProfileDialog(
            user = user,
            onDismiss = { profileUser = null },
            onMessage = if (profileFriendStatus == true) {
                {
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
                }
            } else {
                null
            },
            onAddFriend = if (profileFriendStatus == false) {
                { showAddFriendSheet = true }
            } else {
                null
            },
        )
    }

    if (showAddFriendSheet) {
        val user = profileUser
        if (user != null) {
            AddFriendSheet(
                user = user,
                viewModel = viewModel,
                onDismiss = { showAddFriendSheet = false },
            )
        }
    }

    reactionDetailsMessage?.let { message ->
        ReactionDetailsSheet(
            messageId = message.id,
            loadDetails = { messageId -> viewModel.reactionDetails(messageId) },
            onDismiss = { reactionDetailsMessage = null },
            onAvatarClick = { profileUser = it },
        )
    }

    emojiPickerMessage?.let { message ->
        ReactionEmojiPickerSheet(
            onSelect = { emoji ->
                emojiPickerMessage = null
                viewModel.toggleReaction(message, emoji)
            },
            onDismiss = { emojiPickerMessage = null },
        )
    }

    stickerPreviewId?.let { stickerId ->
        StickerPreviewSheet(
            viewModel = viewModel,
            stickerId = stickerId,
            myUid = viewModel.myUid(),
            onDismiss = { stickerPreviewId = null },
            onManagePack = {
                stickerPreviewId = null
                Toast.makeText(
                    context,
                    context.getString(R.string.sticker_preview_manage_hint),
                    Toast.LENGTH_SHORT,
                ).show()
            },
        )
    }

    if (showPinList) {
        AlertDialog(
            onDismissRequest = { showPinList = false },
            title = { Text(stringResource(R.string.chat_pin_list)) },
            text = {
                if (uiState.pins.isEmpty()) {
                    Text(stringResource(R.string.chat_pin_empty))
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(
                            items = uiState.pins,
                            key = { it.id },
                        ) { pin ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showPinList = false
                                        viewModel.jumpToMessage(pin.message.id)
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PushPin,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp),
                                ) {
                                    Text(
                                        text = pin.message.sender.name
                                            ?: stringResource(R.string.chat_unknown_sender),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    val preview = when {
                                        !pin.message.message.isNullOrBlank() -> pin.message.message
                                        pin.message.sticker != null ->
                                            stringResource(R.string.chat_sticker_message)
                                        pin.message.attachments.isNotEmpty() ->
                                            stringResource(R.string.chat_attachment_message)
                                        else -> stringResource(R.string.chat_pinned_message)
                                    }
                                    Text(
                                        text = preview.orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (uiState.myRole == "admin") {
                                    TextButton(
                                        onClick = {
                                            viewModel.togglePin(
                                                message = pin.message,
                                                onDone = { toast ->
                                                    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
                                                },
                                                onError = { err ->
                                                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                                },
                                            )
                                        },
                                    ) {
                                        Text(stringResource(R.string.chat_unpin))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPinList = false }) {
                    Text(stringResource(R.string.chat_close))
                }
            },
        )
    }

    if (showRecallConfirm) {
        AlertDialog(
            onDismissRequest = { showRecallConfirm = false },
            title = { Text(stringResource(R.string.chat_selection_recall_title)) },
            text = {
                Text(
                    stringResource(
                        if (uiState.isDm) {
                            R.string.chat_selection_recall_confirm_dm
                        } else {
                            R.string.chat_selection_recall_confirm
                        },
                        uiState.selectedIds.size,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRecallConfirm = false
                        viewModel.recallSelected()
                    },
                ) {
                    Text(stringResource(R.string.chat_selection_recall))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRecallConfirm = false }) {
                    Text(stringResource(R.string.chat_selection_cancel))
                }
            },
        )
    }

    // 转发被服务端拒绝并要求确认占位替换（未转码语音 / 嵌套聊天记录）。
    uiState.forwardPlaceholderConfirm?.let { reason ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissForwardPlaceholderConfirm() },
            title = { Text(stringResource(R.string.chat_forward_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        when (reason) {
                            "PENDING_AUDIO" -> R.string.chat_forward_confirm_pending_audio
                            "NESTED_FORWARD" -> R.string.chat_forward_confirm_nested
                            else -> R.string.chat_forward_confirm_both
                        },
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmForwardPlaceholders() }) {
                    Text(stringResource(R.string.chat_forward_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissForwardPlaceholderConfirm() }) {
                    Text(stringResource(R.string.chat_selection_cancel))
                }
            },
        )
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text(stringResource(R.string.chat_discard_title)) },
            text = { Text(stringResource(R.string.chat_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        // 只丢弃附件与编辑态；文字草稿已自动保存，保留下来。
                        drafts = emptyList()
                        editingMessage = null
                        input = TextFieldValue("")
                        showEmojiPanel = false
                        (context as? android.app.Activity)?.finish()
                    },
                ) {
                    Text(
                        stringResource(R.string.chat_discard_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text(stringResource(R.string.chat_selection_cancel))
                }
            },
        )
    }

    if (uiState.forwardPickerOpen) {
        val chats by viewModel.chats.collectAsState()
        ForwardPickerSheet(
            chats = chats,
            onDismiss = { viewModel.closeForwardPicker() },
            onPick = { chat ->
                viewModel.chooseForwardTarget(chat.id, null)
                val movingElsewhere = chat.id != chatId || threadId != null
                if (movingElsewhere) {
                    context.startActivity(
                        ChatActivity.createIntent(
                            context = context,
                            chatId = chat.id,
                            title = chat.displayName ?: chat.name ?: chat.id,
                        ),
                    )
                }
            },
        )
    }
}

/** 置顶消息横幅：展示最近一条置顶内容，点击查看完整置顶列表。 */
@Composable
private fun PinBanner(
    pin: PinDto,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        tonalElevation = 2.dp,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.PushPin,
                contentDescription = stringResource(R.string.chat_pin),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            val preview = when {
                !pin.message.message.isNullOrBlank() -> pin.message.message
                pin.message.sticker != null -> stringResource(R.string.chat_sticker_message)
                pin.message.attachments.isNotEmpty() -> stringResource(R.string.chat_attachment_message)
                else -> stringResource(R.string.chat_pinned_message)
            }
            Text(
                text = preview.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
