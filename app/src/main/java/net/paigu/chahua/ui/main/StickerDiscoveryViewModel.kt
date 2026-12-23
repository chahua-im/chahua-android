package net.paigu.chahua.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.models.StickerPackDiscoveryItem

/** 发现页排序（服务端 `StickerPackSort`）。 */
object StickerPackSort {
    const val TRENDING = "trending"
    const val SUBSCRIBERS = "subscribers"
}

data class StickerDiscoveryUiState(
    val query: String = "",
    val sort: String = StickerPackSort.TRENDING,
    val packs: List<StickerPackDiscoveryItem> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val failed: Boolean = false,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    /** 正在订阅的贴纸包 ID。 */
    val subscribing: Set<String> = emptySet(),
    val creating: Boolean = false,
    val message: String? = null,
)

/**
 * 贴纸发现页：公开贴纸包的搜索 / 排序 / 分页 / 订阅。
 *
 * 搜索防抖 300ms；切换排序或账号时重置分页。订阅成功后本地立刻标记，
 * 并同步到贴纸包列表（[StickersViewModel.loadPacks]）。
 */
class StickerDiscoveryViewModel(application: Application) : AndroidViewModel(application) {

    private val api = AppGraph.api
    private var searchJob: Job? = null
    private var nextOffset = 0

    private val _uiState = MutableStateFlow(StickerDiscoveryUiState())
    val uiState: StateFlow<StickerDiscoveryUiState> = _uiState.asStateFlow()

    fun setQuery(query: String) {
        if (query == _uiState.value.query) return
        _uiState.value = _uiState.value.copy(query = query)
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(300)
            load(reset = true)
        }
    }

    fun setSort(sort: String) {
        if (sort == _uiState.value.sort) return
        _uiState.value = _uiState.value.copy(sort = sort)
        load(reset = true)
    }

    fun load(reset: Boolean = false) {
        if (_uiState.value.loading || _uiState.value.loadingMore) return
        viewModelScope.launch {
            if (reset) {
                nextOffset = 0
                _uiState.value = _uiState.value.copy(packs = emptyList(), loaded = false)
            }
            _uiState.value = _uiState.value.copy(
                loading = true,
                failed = false,
            )
            val state = _uiState.value
            runCatching {
                api.discoverStickerPacks(
                    query = state.query,
                    sort = state.sort,
                    limit = PAGE_SIZE,
                    offset = nextOffset,
                )
            }
                .onSuccess { page ->
                    nextOffset += page.packs.size
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        loaded = true,
                        packs = if (reset) page.packs else (_uiState.value.packs + page.packs)
                            .distinctBy { it.id },
                        hasMore = page.hasMore,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(loading = false, failed = true)
                }
        }
    }

    fun loadMore() {
        if (!_uiState.value.hasMore || _uiState.value.loadingMore) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingMore = true)
            val state = _uiState.value
            runCatching {
                api.discoverStickerPacks(
                    query = state.query,
                    sort = state.sort,
                    limit = PAGE_SIZE,
                    offset = nextOffset,
                )
            }
                .onSuccess { page ->
                    nextOffset += page.packs.size
                    _uiState.value = _uiState.value.copy(
                        loadingMore = false,
                        packs = (state.packs + page.packs).distinctBy { it.id },
                        hasMore = page.hasMore,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(loadingMore = false)
                }
        }
    }

    fun subscribe(pack: StickerPackDiscoveryItem) {
        if (pack.id in _uiState.value.subscribing) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(subscribing = _uiState.value.subscribing + pack.id)
            runCatching { api.subscribeStickerPack(pack.id) }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        subscribing = _uiState.value.subscribing - pack.id,
                        packs = _uiState.value.packs.map {
                            if (it.id == pack.id) {
                                it.copy(isSubscribed = true, subscriberCount = it.subscriberCount + 1)
                            } else {
                                it
                            }
                        },
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        subscribing = _uiState.value.subscribing - pack.id,
                        message = getString(R.string.sticker_discovery_subscribe_failed),
                    )
                }
        }
    }

    /** 新建贴纸包后返回摘要，由调用方决定是否跳到详情页。 */
    fun createPack(
        name: String,
        description: String?,
        visibility: String,
        onCreated: (String) -> Unit,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || _uiState.value.creating) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(creating = true, message = null)
            runCatching { api.createStickerPack(trimmed, description?.trim(), visibility) }
                .onSuccess { pack ->
                    _uiState.value = _uiState.value.copy(creating = false)
                    onCreated(pack.id)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        creating = false,
                        message = getString(R.string.sticker_create_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    fun dismissMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    private fun getString(id: Int, vararg args: Any?): String =
        getApplication<Application>().getString(id, *args)

    private companion object {
        const val PAGE_SIZE = 20
    }
}
