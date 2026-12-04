package net.paigu.chahua.ui.share

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppLocale
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.UploadUrlRequest
import net.paigu.chahua.data.models.displayName
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.theme.ChahuaTheme
import java.util.UUID

/**
 * 系统分享接收端：其它应用把文本 / 图片 / 视频 / 文件分享过来时，本页选一个会话并投递。
 *
 * 设计取舍：
 * - 不经过 [net.paigu.chahua.ui.main.MainActivity]（那会打断发送方应用的任务栈，也会让分享
 *   落进主界面再手动转发）；这里是一个独立的小页面，选完会话立刻发送并 `finish()`；
 * - 发送路径直接用 [AppGraph.engine] + [AppGraph.api]（[net.paigu.chahua.ui.chat.ChatViewModel]
 *   绑定单个会话，复用不了），因此本地不做乐观占位气泡：失败时用 Toast 提示并留在本页重试；
 * - 附件上传规则与聊天页一致：图片 / 视频可以带文字（`text` 消息），普通文件必须发 `file`
 *   消息且不能附文字，所以「文件 + 文字」会拆成两条消息。
 */
class ShareReceiverActivity : ComponentActivity() {

    /** 从启动 intent 里解析出的分享内容。 */
    private lateinit var payload: SharedPayload

    /** 是否正在发送（发送中禁用列表，避免重复投递）。 */
    private var sending by mutableStateOf(false)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase, AppGraph.settings.snapshot().language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        payload = ShareIntents.readPayload(this, intent)
        setContent {
            ChahuaTheme {
                val chats by AppGraph.store.chats.collectAsState()
                ShareTargetScreen(
                    payload = payload,
                    chats = chats,
                    sending = sending,
                    onPick = ::sendTo,
                    onCancel = { finish() },
                )
            }
        }
        lifecycleScope.launch { guardState() }
    }

    /** 未登录 / 空内容时给提示后直接退出，不让用户停在无意义的页面上。 */
    private suspend fun guardState() {
        if (!AppGraph.session.current().hasSession) {
            toast(getString(R.string.share_login_required))
            finish()
            return
        }
        if (payload.isEmpty) {
            toast(getString(R.string.share_no_content))
            finish()
            return
        }
        // 从别的应用冷启动时，会话列表可能一次都没同步过：先拉一遍，否则选择列表是空的。
        if (AppGraph.store.chats.value.isEmpty()) {
            runCatching { AppGraph.syncManager.syncAll() }
        }
    }

    private fun sendTo(chat: ChatDto) {
        if (sending) return
        sending = true
        val name = chat.displayName ?: chat.name ?: chat.id
        lifecycleScope.launch {
            val result = runCatching { dispatch(chat) }
            sending = false
            result
                .onSuccess {
                    toast(getString(R.string.share_sent_toast, name))
                    finish()
                }
                .onFailure { error ->
                    toast(
                        getString(
                            R.string.share_failed_toast,
                            error.message ?: error.javaClass.simpleName,
                        ),
                    )
                }
        }
    }

    /** 真正投递：先上传附件，再按后端规则发一条或多条消息。 */
    private suspend fun dispatch(chat: ChatDto) {
        val text = payload.text?.trim().orEmpty()
        val attachmentIds = mutableListOf<String>()
        var hasPlainFile = false
        for (uri in payload.uris) {
            val uploaded = upload(uri)
            attachmentIds += uploaded.attachmentId
            if (!uploaded.isMedia) hasPlainFile = true
        }

        if (attachmentIds.isEmpty()) {
            if (text.isEmpty()) throw IllegalStateException(getString(R.string.share_no_content))
            AppGraph.engine.sendMessage(
                chatId = chat.id,
                text = text,
                clientGeneratedId = newClientGeneratedId(),
            ).getOrThrow()
            return
        }

        if (hasPlainFile && text.isNotEmpty()) {
            AppGraph.engine.sendMessage(
                chatId = chat.id,
                text = text,
                clientGeneratedId = newClientGeneratedId(),
            ).getOrThrow()
        }
        AppGraph.engine.sendMessage(
            chatId = chat.id,
            text = if (hasPlainFile) null else text.takeIf { it.isNotEmpty() },
            attachmentIds = attachmentIds,
            messageType = if (hasPlainFile) "file" else "text",
            clientGeneratedId = newClientGeneratedId(),
        ).getOrThrow()
    }

    private data class Uploaded(val attachmentId: String, val isMedia: Boolean)

    /** 单个附件：申请预签名地址 → 上传 → 返回 attachmentId。 */
    private suspend fun upload(uri: Uri): Uploaded {
        val resolver = contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val isImage = mime.startsWith("image/")
        val isVideo = mime.startsWith("video/")
        var size = querySize(uri) ?: 0L
        val fileName = queryDisplayName(uri) ?: defaultFileName(mime)

        // 图片和普通文件一般不大：一次性读进内存，顺便拿到准确大小和像素尺寸（图片消息
        // 要靠宽高排版）；视频可能几百 MB，一律流式上传，避免 OOM。
        val bytes = if (!isVideo && (size <= 0L || size <= ShareIntents.MAX_BUFFER_BYTES)) {
            resolver.openInputStream(uri)?.use { it.readBytes() }
        } else {
            null
        }
        if (bytes != null) size = bytes.size.toLong()
        val bounds = if (isImage && bytes != null) imageBounds(bytes) else null

        val ticket = AppGraph.api.uploadUrl(
            UploadUrlRequest(
                filename = fileName,
                contentType = mime,
                size = size,
                width = bounds?.first,
                height = bounds?.second,
            ),
        )
        if (bytes != null) {
            AppGraph.api.uploadFile(ticket.uploadUrl, ticket.uploadHeaders, bytes, mime)
        } else {
            AppGraph.api.uploadStream(
                uploadUrl = ticket.uploadUrl,
                headers = ticket.uploadHeaders,
                content = {
                    resolver.openInputStream(uri)
                        ?: throw IllegalStateException(getString(R.string.share_read_failed))
                },
                contentType = mime,
                contentLength = size.takeIf { it > 0L },
            )
        }
        return Uploaded(attachmentId = ticket.attachmentId, isMedia = isImage || isVideo)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun querySize(uri: Uri): Long? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) {
                    cursor.getLong(index)
                } else {
                    null
                }
            }
    }.getOrNull()?.takeIf { it > 0L }

    private fun imageBounds(bytes: ByteArray): Pair<Int, Int>? = runCatching {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth > 0 && options.outHeight > 0) {
            options.outWidth to options.outHeight
        } else {
            null
        }
    }.getOrNull()

    private fun defaultFileName(mime: String): String {
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        val suffix = extension?.let { ".$it" }.orEmpty()
        return "share_${System.currentTimeMillis()}$suffix"
    }

    private fun newClientGeneratedId(): String = "android-share-${UUID.randomUUID()}"

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareTargetScreen(
    payload: SharedPayload,
    chats: List<ChatDto>,
    sending: Boolean,
    onPick: (ChatDto) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }

    // 会话按最近活跃排序（lastMessageAt 是 ISO 时间串，字典序与时间序一致）。
    val sorted = remember(chats) {
        chats.sortedWith(
            compareByDescending<ChatDto> { it.lastMessageAt.orEmpty() }
                .thenBy { it.displayName.orEmpty() },
        )
    }
    val filtered = remember(sorted, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            sorted
        } else {
            sorted.filter { chat ->
                chat.displayName.orEmpty().contains(keyword, ignoreCase = true) ||
                    chat.name.orEmpty().contains(keyword, ignoreCase = true) ||
                    chat.id == keyword
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.share_pick_chat_title)) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.share_cancel),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(modifier = Modifier.fillMaxSize()) {
                SharePayloadCard(payload = payload, modifier = Modifier.padding(16.dp))
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    placeholder = { Text(stringResource(R.string.share_pick_chat_search_hint)) },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.share_pick_chat_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                        items(items = filtered, key = { it.id }) { chat ->
                            ShareChatRow(
                                chat = chat,
                                enabled = !sending,
                                onClick = { onPick(chat) },
                            )
                        }
                    }
                }
            }

            if (sending) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                    Spacer(modifier = Modifier.size(12.dp))
                    Text(
                        text = stringResource(R.string.share_sending),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun SharePayloadCard(payload: SharedPayload, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = stringResource(R.string.share_content_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = payload.summary(context),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (payload.hasAttachments) {
                Text(
                    text = stringResource(R.string.share_attachment_count, payload.uris.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ShareChatRow(chat: ChatDto, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(
            url = chat.avatar ?: chat.peer?.avatarUrl,
            name = chat.displayName,
            size = 44.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = chat.displayName ?: chat.id,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
