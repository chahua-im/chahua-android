package net.paigu.chahua.ui.main

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.StickerPrecacheState
import net.paigu.chahua.data.models.StickerPackDetailResponse
import net.paigu.chahua.data.models.StickerPackSummaryDto
import net.paigu.chahua.data.models.UpdateStickerPackOrderItemBody

data class StickerPacksUiState(
    val packs: List<StickerPackSummaryDto> = emptyList(),
    val ownedIds: Set<String> = emptySet(),
    val loading: Boolean = false,
    val creating: Boolean = false,
    val error: String? = null,
)

data class StickerPackDetailUiState(
    val detail: StickerPackDetailResponse? = null,
    val loading: Boolean = false,
    val uploading: Boolean = false,
    val working: Boolean = false,
    val error: String? = null,
)

class StickersViewModel(application: Application) : AndroidViewModel(application) {

    private val api = AppGraph.api

    private val _packsState = MutableStateFlow(StickerPacksUiState())
    val packsState: StateFlow<StickerPacksUiState> = _packsState.asStateFlow()

    private val _detailState = MutableStateFlow(StickerPackDetailUiState())
    val detailState: StateFlow<StickerPackDetailUiState> = _detailState.asStateFlow()

    /** 表情包预缓存进度：进入 App 后自动跑一轮，设置页也可以手动补一次。 */
    val precacheState: StateFlow<StickerPrecacheState> = AppGraph.stickerPrecache.state

    /** 重新触发一轮预缓存（已缓存的图片会被跳过，只补缺失的）。 */
    fun precacheStickers() {
        AppGraph.stickerPrecache.start(force = true)
    }

    /** 加载收藏（订阅）的表情包，自己创建的排在前面。 */
    fun loadPacks() {
        viewModelScope.launch {
            _packsState.value = _packsState.value.copy(loading = true, error = null)
            runCatching {
                val owned = api.ownedStickerPacks().packs
                val subscribed = api.subscribedStickerPacks().packs
                val ownedIds = owned.mapTo(HashSet()) { it.id }
                owned + subscribed.filterNot { it.id in ownedIds }
            }
                .onSuccess { packs ->
                    _packsState.value = _packsState.value.copy(
                        packs = packs,
                        ownedIds = packs.filter { it.ownerUid == meUid() }.mapTo(HashSet()) { it.id },
                        loading = false,
                    )
                }
                .onFailure {
                    _packsState.value = _packsState.value.copy(loading = false, error = it.message)
                }
        }
    }

    fun createPack(name: String, onCreated: (StickerPackSummaryDto) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _packsState.value = _packsState.value.copy(creating = true, error = null)
            runCatching { api.createStickerPack(trimmed) }
                .onSuccess { pack ->
                    _packsState.value = _packsState.value.copy(
                        creating = false,
                        packs = listOf(pack) + _packsState.value.packs,
                        ownedIds = _packsState.value.ownedIds + pack.id,
                    )
                    onCreated(pack)
                }
                .onFailure {
                    _packsState.value = _packsState.value.copy(creating = false, error = it.message)
                }
        }
    }

    fun loadDetail(packId: String) {
        viewModelScope.launch {
            _detailState.value = _detailState.value.copy(loading = true, error = null)
            runCatching { api.stickerPackDetail(packId) }
                .onSuccess { detail ->
                    _detailState.value = _detailState.value.copy(detail = detail, loading = false)
                }
                .onFailure {
                    _detailState.value = _detailState.value.copy(loading = false, error = it.message)
                }
        }
    }

    fun unsubscribePack(packId: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _detailState.value = _detailState.value.copy(working = true, error = null)
            runCatching { api.unsubscribeStickerPack(packId) }
                .onSuccess {
                    _detailState.value = _detailState.value.copy(working = false)
                    _packsState.value = _packsState.value.copy(
                        packs = _packsState.value.packs.filterNot { it.id == packId },
                        ownedIds = _packsState.value.ownedIds - packId,
                    )
                    onDone()
                }
                .onFailure {
                    _detailState.value = _detailState.value.copy(working = false, error = it.message)
                }
        }
    }

    /** 从相册 Uri 读取图片并上传到表情包。 */
    fun uploadSticker(
        packId: String,
        uri: Uri,
        emoji: String,
        name: String?,
        onDone: () -> Unit,
    ) {
        val cleanEmoji = emoji.trim()
        if (cleanEmoji.isEmpty()) return
        viewModelScope.launch {
            _detailState.value = _detailState.value.copy(uploading = true, error = null)
            val read = runCatching {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val fileName = queryDisplayName(resolver, uri) ?: "sticker"
                    val contentType = resolver.getType(uri) ?: inferContentType(fileName)
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("cannot read sticker file")
                    Triple(fileName, contentType, bytes)
                }
            }
            read
                .onSuccess { (fileName, contentType, bytes) ->
                    runCatching {
                        api.uploadStickerToPack(
                            packId = packId,
                            fileName = fileName,
                            contentType = contentType,
                            bytes = bytes,
                            emoji = cleanEmoji,
                            name = name,
                        )
                    }
                        .onSuccess { sticker ->
                            val prev = _detailState.value.detail
                            if (prev != null && prev.id == packId) {
                                _detailState.value = _detailState.value.copy(
                                    detail = prev.copy(
                                        stickerCount = prev.stickerCount + 1,
                                        stickers = prev.stickers + sticker,
                                    ),
                                )
                            }
                            _detailState.value = _detailState.value.copy(uploading = false)
                            onDone()
                        }
                        .onFailure { e ->
                            _detailState.value = _detailState.value.copy(uploading = false, error = e.message)
                        }
                }
                .onFailure { e ->
                    _detailState.value = _detailState.value.copy(uploading = false, error = e.message)
                }
        }
    }

    /** 保存自己贴纸包的名称/简介/可见性；成功后就地更新列表与详情。 */
    fun updatePack(
        packId: String,
        name: String?,
        description: String?,
        visibility: String?,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        viewModelScope.launch {
            _detailState.value = _detailState.value.copy(working = true, error = null)
            runCatching { api.updateStickerPack(packId, name, description, visibility) }
                .onSuccess { saved ->
                    val detail = _detailState.value.detail
                    if (detail != null && detail.id == packId) {
                        _detailState.value = _detailState.value.copy(
                            working = false,
                            detail = detail.copy(
                                name = saved.name,
                                description = saved.description,
                                visibility = saved.visibility,
                            ),
                        )
                    } else {
                        _detailState.value = _detailState.value.copy(working = false)
                    }
                    _packsState.value = _packsState.value.copy(
                        packs = _packsState.value.packs.map {
                            if (it.id == packId) {
                                it.copy(
                                    name = saved.name,
                                    description = saved.description,
                                    visibility = saved.visibility,
                                )
                            } else {
                                it
                            }
                        },
                    )
                    onDone()
                }
                .onFailure {
                    _detailState.value = _detailState.value.copy(working = false, error = it.message)
                    onError(it.message ?: "failed")
                }
        }
    }

    /** 删除自己创建的贴纸包；订阅者会收到实时通知。 */
    fun deletePack(packId: String, onDone: () -> Unit = {}, onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            _detailState.value = _detailState.value.copy(working = true, error = null)
            runCatching { api.deleteStickerPack(packId) }
                .onSuccess {
                    _detailState.value = StickerPackDetailUiState()
                    _packsState.value = _packsState.value.copy(
                        packs = _packsState.value.packs.filterNot { it.id == packId },
                        ownedIds = _packsState.value.ownedIds - packId,
                    )
                    onDone()
                }
                .onFailure {
                    _detailState.value = _detailState.value.copy(working = false, error = it.message)
                    onError(it.message ?: "failed")
                }
        }
    }

    /**
     * 从聊天图片消息生成贴纸（服务端复用附件原图，不再上传）。
     *
     * 只存在于实时通道（`stickers.createFromMessage`）：未连接时按「能力不可用」报错，
     * 不做 REST 兜底，避免重复上传造成内容不一致。
     */
    fun createStickerFromMessage(
        chatId: String,
        messageId: String,
        packId: String,
        emoji: String,
        name: String?,
        description: String?,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        val cleanEmoji = emoji.trim()
        if (cleanEmoji.isEmpty()) return
        viewModelScope.launch {
            _detailState.value = _detailState.value.copy(uploading = true, error = null)
            val params = buildJsonObject {
                put("packId", packId)
                put("chatId", chatId)
                put("messageId", messageId)
                put("emoji", cleanEmoji)
                name?.takeIf { it.isNotBlank() }?.let { put("name", it) }
                description?.takeIf { it.isNotBlank() }?.let { put("description", it) }
            }
            val result = net.paigu.chahua.core.AppGraph.engine.rpcCall(
                "stickers.createFromMessage",
                params,
            )
            if (result == null) {
                _detailState.value = _detailState.value.copy(uploading = false)
                onError(getApplication<Application>().getString(net.paigu.chahua.R.string.sticker_needs_realtime))
                return@launch
            }
            runCatching {
                net.paigu.chahua.data.ApiJson.instance.decodeFromString(
                    net.paigu.chahua.data.models.StickerSummaryDto.serializer(),
                    result.toString(),
                )
            }
                .onSuccess {
                    _detailState.value = _detailState.value.copy(uploading = false)
                    onDone()
                }
                .onFailure {
                    _detailState.value = _detailState.value.copy(uploading = false)
                    onError(it.message ?: "failed")
                }
        }
    }

    fun dismissPacksError() {
        _packsState.value = _packsState.value.copy(error = null)
    }

    fun dismissDetailError() {
        _detailState.value = _detailState.value.copy(error = null)
    }

    /**
     * 拖拽重排：把 [fromIndex] 的贴纸包插到 [toIndex]，只给被移动的包算新的 `lastUsedOn`。
     *
     * 算法与 PWA 一致：取移动后相邻两个包的 `lastUsedOn` 中点；相邻值相同或只有一侧时
     * 用 ±10000 的偏移保证严格单调；无法判定时用当前时间。
     */
    fun reorderPack(
        fromIndex: Int,
        toIndex: Int,
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {},
    ) {
        val packs = _packsState.value.packs
        if (fromIndex !in packs.indices || toIndex !in packs.indices || fromIndex == toIndex) return
        val moved = packs[fromIndex]
        val reordered = packs.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        val order = AppGraph.session.snapshot().me?.stickerPackOrder.orEmpty()
        val lastUsedOf = { packId: String -> order.firstOrNull { it.stickerPackId == packId }?.lastUsedOn }
        val prev = lastUsedOf(reordered.getOrNull(toIndex - 1)?.id ?: "")
        val next = lastUsedOf(reordered.getOrNull(toIndex + 1)?.id ?: "")
        val lastUsedOn = nextLastUsedOn(prev, next, System.currentTimeMillis())

        // 本地先按新顺序显示，服务端失败时用 loadPacks() 回滚。
        _packsState.value = _packsState.value.copy(packs = reordered)

        viewModelScope.launch {
            val nextOrder = order
                .filterNot { it.stickerPackId == moved.id }
                .plus(net.paigu.chahua.data.models.StickerPackOrderItemDto(moved.id, lastUsedOn))
            runCatching {
                api.updateStickerPackOrder(
                    nextOrder.map {
                        UpdateStickerPackOrderItemBody(
                            stickerPackId = it.stickerPackId,
                            lastUsedOn = it.lastUsedOn,
                        )
                    },
                )
            }
                .onSuccess {
                    runCatching { AppGraph.session.setMe(AppGraph.api.me()) }
                    loadPacks()
                    onDone()
                }
                .onFailure {
                    loadPacks()
                    onError(it.message ?: "failed")
                }
        }
    }

    /** 把一个贴纸包移动到排序最前（同步到服务端）。 */
    fun movePackToTop(packId: String, onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            val current = AppGraph.session.snapshot().me?.stickerPackOrder.orEmpty()
            val maxLastUsed = current.maxOfOrNull { it.lastUsedOn } ?: 0L
            val next = listOf(
                net.paigu.chahua.data.models.StickerPackOrderItemDto(
                    stickerPackId = packId,
                    lastUsedOn = maxLastUsed + 1L,
                ),
            ) + current.filterNot { it.stickerPackId == packId }
            runCatching {
                api.updateStickerPackOrder(
                    next.map {
                        UpdateStickerPackOrderItemBody(
                            stickerPackId = it.stickerPackId,
                            lastUsedOn = it.lastUsedOn,
                        )
                    },
                )
            }
                .onSuccess {
                    runCatching { AppGraph.session.setMe(AppGraph.api.me()) }
                    loadPacks()
                }
                .onFailure { onError(it.message ?: "failed") }
        }
    }

    private fun meUid(): Int = AppGraph.session.snapshot().me?.uid ?: -1

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun inferContentType(fileName: String): String = when (
        fileName.substringAfterLast('.', "").lowercase()
    ) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "webm" -> "video/webm"
        else -> "image/png"
    }
}

/**
 * 拖拽后给被移动的贴纸包算一个新的 `lastUsedOn`。
 *
 * 排序按 `lastUsedOn` 降序：[prev] 是插入位置上方邻居（更大），[next] 是下方邻居（更小）。
 * 两侧相等时用一个更小的值把移动项稳定排在上方邻居之后。
 */
internal fun nextLastUsedOn(prev: Long?, next: Long?, now: Long): Long = when {
    prev != null && next != null -> if (prev == next) prev - 10_000 else (prev + next) / 2
    prev != null -> prev - 10_000
    next != null -> next + 10_000
    else -> now
}
