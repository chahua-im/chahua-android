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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppLocale
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.UploadUrlRequest
import net.paigu.chahua.data.models.displayName
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.main.formatBytes
import net.paigu.chahua.ui.theme.ChahuaTheme
import net.paigu.chahua.ui.theme.setUpEdgeToEdge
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

    /** 附件在卡片上的描述行（文件名 · 体积）；在 IO 上算好后回填，避免 composition 里查 provider。 */
    private var attachmentLabels by mutableStateOf<List<String>>(emptyList())

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase, AppGraph.settings.snapshot().language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setUpEdgeToEdge()
        payload = ShareIntents.readPayload(this, intent)
        setContent {
            ChahuaTheme {
                val chats by AppGraph.store.chats.collectAsState()
                ShareTargetScreen(
                    payload = payload,
                    attachmentLabels = attachmentLabels,
                    chats = chats,
                    sending = sending,
                    onPick = ::sendTo,
                    onCancel = { finish() },
                )
            }
        }
        lifecycleScope.launch {
            // 只读一次：provider 的 cursor 可能很慢，超时就先不显示明细，卡片仍然可用。
            attachmentLabels = withTimeoutOrNull(3_000) {
                withContext(Dispatchers.IO) {
                    payload.uris.take(MAX_ATTACHMENT_LABELS).map { describeAttachment(this@ShareReceiverActivity, it) }
                }
            }.orEmpty()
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

    /**
     * 单个附件：申请预签名地址 → 上传 → 返回 attachmentId。
     *
     * 三条路径按文件形态分流，避免把大文件读进内存、也避免给服务端一个 0 字节的 size：
     * - 图片 / 小文件：一次读进内存，顺便拿像素尺寸（图片消息要靠宽高排版）；
     * - 视频、超过 [ShareIntents.MAX_BUFFER_BYTES] 的文件、以及**大小未知**的文件
     *   （部分文件管理器 / 网盘 provider 不暴露 `OpenableColumns.SIZE`）：先落到缓存目录，
     *   拿到准确字节数后再流式上传，成功后删掉临时文件；
     * - 打不开或 0 字节：直接报「读不到文件 / 空文件」，而不是传一个空附件上去。
     */
    private suspend fun upload(uri: Uri): Uploaded {
        val resolver = contentResolver
        val declaredName = queryDisplayName(uri)
        val mime = resolveMimeType(uri, declaredName)
        val fileName = declaredName ?: defaultFileName(mime)
        val isImage = mime.startsWith("image/")
        val isVideo = mime.startsWith("video/")
        val declaredSize = querySize(uri)

        val bufferable =
            !isVideo && declaredSize != null && declaredSize in 1..ShareIntents.MAX_BUFFER_BYTES
        val bytes = if (bufferable) {
            runCatching {
                resolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }

        var staged: java.io.File? = null
        try {
            val size: Long
            val bounds: Pair<Int, Int>?
            if (bytes != null) {
                size = bytes.size.toLong()
                bounds = if (isImage) imageBounds(bytes) else null
            } else {
                val placeholder = java.io.File(
                    cacheDir,
                    "share-${System.currentTimeMillis()}-${fileName.toSafeFileName()}",
                )
                val copied = runCatching {
                    resolver.openInputStream(uri)?.use { input ->
                        placeholder.outputStream().use { output -> input.copyTo(output) }
                    } ?: throw IllegalStateException(getString(R.string.share_read_failed))
                }
                if (copied.isFailure) {
                    placeholder.delete()
                    throw copied.exceptionOrNull() ?: IllegalStateException(getString(R.string.share_read_failed))
                }
                if (placeholder.length() <= 0L) {
                    placeholder.delete()
                    throw IllegalStateException(getString(R.string.share_file_empty))
                }
                staged = placeholder
                size = placeholder.length()
                bounds = if (isImage) imageBounds(placeholder) else null
            }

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
                val source = staged!!.let { it }
                AppGraph.api.uploadStream(
                    uploadUrl = ticket.uploadUrl,
                    headers = ticket.uploadHeaders,
                    content = { source.inputStream() },
                    contentType = mime,
                    contentLength = size,
                )
            }
            return Uploaded(attachmentId = ticket.attachmentId, isMedia = isImage || isVideo)
        } finally {
            staged?.delete()
        }
    }

    /**
     * 分享方给的 MIME 经常是 null 或 `application/octet-stream`（文件管理器很常见），
     * 这种情况按文件名后缀兜底，否则会话里会显示成"未知文件"且无法正确预览。
     */
    private fun resolveMimeType(uri: Uri, name: String?): String {
        val fromResolver = runCatching { contentResolver.getType(uri) }.getOrNull()
        if (!fromResolver.isNullOrBlank() && fromResolver != "application/octet-stream") {
            return fromResolver
        }
        val extension = name
            ?.substringAfterLast('.', "")
            ?.takeIf { it.isNotBlank() }
            ?.lowercase()
        val fromName = extension?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
        return fromName ?: fromResolver ?: "application/octet-stream"
    }

    /** 缓存目录里的临时文件名只保留安全字符，避免 provider 给的名字带路径分隔符。 */
    private fun String.toSafeFileName(): String {
        val cleaned = replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.', '_')
        return cleaned.take(64).ifEmpty { "attachment" }
    }

    /**
     * 读一列元数据，按候选列名依次尝试。
     *
     * 各家 provider 的列名不一致：DocumentsProvider 用 `OpenableColumns`（`display_name` / `size`），
     * MediaStore 只认 `_display_name` / `_size`，传错列名会直接抛 IllegalArgumentException。
     * 之前只用 `size` 查，MediaStore 一律失败 → 所有文件都被当成"大小未知"整个读进内存，
     * 大文件直接 OOM；这里逐个列名兜底。
     */
    private fun queryLongColumn(uri: Uri, vararg columns: String): Long? =
        columns.firstNotNullOfOrNull { column ->
            runCatching {
                contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst() && cursor.columnCount > 0 && !cursor.isNull(0)) {
                        cursor.getLong(0)
                    } else {
                        null
                    }
                }
            }.getOrNull()
        }

    private fun queryStringColumn(uri: Uri, vararg columns: String): String? =
        columns.firstNotNullOfOrNull { column ->
            runCatching {
                contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst() && cursor.columnCount > 0 && !cursor.isNull(0)) {
                        cursor.getString(0)
                    } else {
                        null
                    }
                }
            }.getOrNull()?.takeIf { it.isNotBlank() }
        }

    private fun queryDisplayName(uri: Uri): String? =
        queryStringColumn(uri, OpenableColumns.DISPLAY_NAME, "_display_name")

    private fun querySize(uri: Uri): Long? =
        queryLongColumn(uri, OpenableColumns.SIZE, "_size")?.takeIf { it > 0L }

    private fun imageBounds(bytes: ByteArray): Pair<Int, Int>? = runCatching {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth > 0 && options.outHeight > 0) {
            options.outWidth to options.outHeight
        } else {
            null
        }
    }.getOrNull()

    /** 大图走临时文件时用文件解一次宽高，避免为了拿尺寸再读一遍内存。 */
    private fun imageBounds(file: java.io.File): Pair<Int, Int>? = runCatching {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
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
    attachmentLabels: List<String>,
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
                SharePayloadCard(
                    payload = payload,
                    labels = attachmentLabels,
                    modifier = Modifier.padding(16.dp),
                )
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
private fun SharePayloadCard(
    payload: SharedPayload,
    labels: List<String>,
    modifier: Modifier = Modifier,
) {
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
                // 文件名与体积由 Activity 在 IO 上查好；这里只负责展示，最多列三条。
                labels.forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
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

/** 分享卡片上最多列几个附件名，剩下的用「N 个附件」概括。 */
private const val MAX_ATTACHMENT_LABELS = 3

/**
 * 一行附件描述：`文件名 · 体积`。
 *
 * 文件管理器 / 网盘分享过来的名字经常只有 URI 末段，provider 也可能不给 SIZE，
 * 两种情况都退化成能看懂的文案，绝不让卡片显示成空白。
 */
private fun describeAttachment(context: Context, uri: Uri): String {
    val resolver = context.contentResolver
    val name = listOf(OpenableColumns.DISPLAY_NAME, "_display_name").firstNotNullOfOrNull { column ->
        runCatching {
            resolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && cursor.columnCount > 0 && !cursor.isNull(0)) {
                    cursor.getString(0)
                } else {
                    null
                }
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
    val size = listOf(OpenableColumns.SIZE, "_size").firstNotNullOfOrNull { column ->
        runCatching {
            resolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && cursor.columnCount > 0 && !cursor.isNull(0)) {
                    cursor.getLong(0)
                } else {
                    null
                }
            }
        }.getOrNull()
    }?.takeIf { it > 0L }

    val label = name
        ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
        ?: uri.toString()
    return if (size != null) "$label · ${formatBytes(size)}" else label
}

