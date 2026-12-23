package net.paigu.chahua.ui.chat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppLocale
import net.paigu.chahua.data.models.ForwardedMessageDto
import net.paigu.chahua.ui.common.formatTime
import net.paigu.chahua.ui.common.renderMentionsAsText
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.theme.ChahuaTheme
import net.paigu.chahua.ui.theme.setUpEdgeToEdge

/**
 * 转发记录（聊天记录）只读页：展示一条合并转发里的全部原始消息。
 *
 * 对齐 PWA 的 `forwarded-records` 路由：只有来源会话的成员能打开，
 * 服务端按可达消息束校验；页面本身不提供任何写操作（不能回复 / 撤回 / 转发）。
 */
class ForwardedRecordsActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase, AppGraph.settings.snapshot().language))
    }

    companion object {
        private const val EXTRA_CHAT_ID = "chat_id"
        private const val EXTRA_MESSAGE_ID = "message_id"
        private const val EXTRA_BUNDLE_ID = "bundle_id"

        /** 来源是一条收藏消息（`/chats/saved/{savedId}/forwarded`）。 */
        private const val EXTRA_SAVED_MESSAGE_ID = "saved_message_id"

        fun createIntent(
            context: Context,
            chatId: String,
            messageId: String,
            bundleId: String? = null,
        ): Intent = Intent(context, ForwardedRecordsActivity::class.java)
            .putExtra(EXTRA_CHAT_ID, chatId)
            .putExtra(EXTRA_MESSAGE_ID, messageId)
            .putExtra(EXTRA_BUNDLE_ID, bundleId)

        /** 收藏消息的转发记录：后端走 `/saved-messages/...`，没有 chat 上下文。 */
        fun createSavedIntent(
            context: Context,
            savedMessageId: String,
            bundleId: String? = null,
        ): Intent = Intent(context, ForwardedRecordsActivity::class.java)
            .putExtra(EXTRA_SAVED_MESSAGE_ID, savedMessageId)
            .putExtra(EXTRA_BUNDLE_ID, bundleId)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setUpEdgeToEdge()
        val savedMessageId = intent.getStringExtra(EXTRA_SAVED_MESSAGE_ID)
        val chatId = intent.getStringExtra(EXTRA_CHAT_ID)
        val messageId = intent.getStringExtra(EXTRA_MESSAGE_ID)
        val bundleId = intent.getStringExtra(EXTRA_BUNDLE_ID)
        // 两种来源至少要凑齐一组，否则没有任何可展示的内容。
        if (savedMessageId.isNullOrBlank() && (chatId.isNullOrBlank() || messageId.isNullOrBlank())) {
            finish()
            return
        }
        setContent {
            ChahuaTheme {
                ForwardedRecordsScreen(
                    chatId = chatId,
                    messageId = messageId,
                    savedMessageId = savedMessageId,
                    bundleId = bundleId,
                    onBack = { finish() },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ForwardedRecordsScreen(
    chatId: String?,
    messageId: String?,
    savedMessageId: String?,
    bundleId: String?,
    onBack: () -> Unit,
) {
    val sourceKey = savedMessageId ?: "${chatId.orEmpty()}|${messageId.orEmpty()}"
    var records by remember(sourceKey, bundleId) { mutableStateOf<List<ForwardedMessageDto>>(emptyList()) }
    var total by remember(sourceKey, bundleId) { mutableStateOf(0) }
    var loading by remember(sourceKey, bundleId) { mutableStateOf(true) }
    var failed by remember(sourceKey, bundleId) { mutableStateOf(false) }

    LaunchedEffect(sourceKey, bundleId) {
        loading = true
        failed = false
        runCatching {
            when {
                !savedMessageId.isNullOrBlank() && bundleId.isNullOrBlank() ->
                    AppGraph.api.savedForwardedMessages(savedMessageId)

                !savedMessageId.isNullOrBlank() ->
                    AppGraph.api.savedForwardedBundleMessages(savedMessageId, bundleId!!)

                bundleId.isNullOrBlank() ->
                    AppGraph.api.forwardedMessages(chatId!!, messageId!!)

                else ->
                    AppGraph.api.forwardedBundleMessages(chatId!!, messageId!!, bundleId)
            }
        }
            .onSuccess {
                records = it.messages
                total = it.total
            }
            .onFailure { failed = true }
        loading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.chat_forwarded_records), maxLines = 1)
                        if (total > 0) {
                            Text(
                                text = stringResource(R.string.chat_forwarded_count, total),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.chat_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                failed || records.isEmpty() -> Text(
                    text = stringResource(R.string.chat_forwarded_unavailable),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items = records, key = { it.originalMessageId }) { record ->
                        ForwardedRecordRow(record)
                    }
                }
            }
        }
    }
}

@Composable
private fun ForwardedRecordRow(record: ForwardedMessageDto) {
    Row(modifier = Modifier.fillMaxWidth()) {
        UserAvatar(
            url = record.sender.avatarUrl,
            name = record.sender.name,
            size = 32.dp,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = record.sender.name ?: stringResource(R.string.chat_forward_unknown_user),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = formatTime(record.originalCreatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Row {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = recordText(record),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun recordText(record: ForwardedMessageDto): String {
    if (!record.message.isNullOrBlank()) {
        return renderMentionsAsText(record.message, record.mentions)
    }
    return when (record.messageType) {
        "sticker" -> stringResource(R.string.chat_sticker)
        "audio" -> stringResource(R.string.chat_audio)
        "file" -> stringResource(R.string.chat_file)
        "placeholder" -> stringResource(R.string.chat_placeholder_unknown)
        "forwarded" -> stringResource(R.string.chat_forwarded_records)
        else -> stringResource(R.string.chat_message)
    }
}
