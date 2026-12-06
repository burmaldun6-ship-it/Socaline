package com.socaline.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.socaline.app.R
import com.socaline.app.core.network.UrlValidator
import com.socaline.app.core.soundcloud.SoundCloudClient
import com.socaline.app.core.soundcloud.SoundCloudParser
import com.socaline.app.core.soundcloud.models.Artist
import com.socaline.app.core.soundcloud.models.Playlist
import com.socaline.app.core.soundcloud.models.SearchTab
import com.socaline.app.core.soundcloud.models.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

sealed interface SearchResultItem {
    val stableKey: String

    data class TrackItem(val track: Track) : SearchResultItem {
        override val stableKey: String = "t${track.id}"
    }

    data class ArtistItem(val artist: Artist) : SearchResultItem {
        override val stableKey: String = "a${artist.id}"
    }

    data class PlaylistItem(val playlist: Playlist) : SearchResultItem {
        override val stableKey: String = "p${playlist.id}"
    }
}

sealed interface SearchEffect {
    data class OpenTrack(val track: Track) : SearchEffect
    data class OpenArtist(val artist: Artist) : SearchEffect
    data class OpenPlaylist(val playlistId: Long, val title: String) : SearchEffect
    data class ShowError(val messageRes: Int) : SearchEffect
}

data class SearchUiState(
    val query: String = "",
    val selectedTab: SearchTab = SearchTab.ALL,
    val results: List<SearchResultItem> = emptyList(),
    val isSearching: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val hasSearched: Boolean = false,
    val history: List<String> = emptyList()
)

class SearchViewModel(
    private val scClient: SoundCloudClient,
    defaultTab: SearchTab,
    initialHistory: List<String> = emptyList(),
    private val onHistoryChanged: (List<String>) -> Unit = {},
    private val onSessionQueryChanged: (String) -> Unit = {}
) : ViewModel() {
    companion object {
        private const val SEARCH_PAGE_SIZE = 20
        private const val MAX_HISTORY = 20
    }

    private val _uiState = MutableStateFlow(SearchUiState(selectedTab = defaultTab, history = initialHistory))
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<SearchEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<SearchEffect> = _effects.asSharedFlow()

    private var searchJob: Job? = null
    private val loadMoreGuard = AtomicBoolean(false)
    private var lastHandledDeepScanToken = 0

    fun onQueryChanged(text: String) {
        _uiState.update { it.copy(query = text) }
        val trimmed = text.trim()
        if (UrlValidator.isSoundCloudWebUrl(trimmed)) {
            performSearch()
        } else if (trimmed.isBlank()) {
            searchJob?.cancel()
            searchJob = null
            _uiState.update { it.copy(isSearching = false) }
        } else if (text.endsWith(" ")) {
            performSearch()
        }
    }

    fun onTabSelected(tab: SearchTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        performSearch()
    }

    fun restoreQuery(text: String) {
        if (UrlValidator.isSoundCloudWebUrl(text.trim())) return
        _uiState.update { it.copy(query = text) }
        performSearch()
    }

    fun clearQuery() {
        onSessionQueryChanged("")
        searchJob?.cancel()
        searchJob = null
        _uiState.update {
            it.copy(
                query = "",
                results = emptyList(),
                isSearching = false,
                isLoadingMore = false,
                hasMore = false,
                hasSearched = false
            )
        }
    }

    fun onDeepScanSuccess(token: Int) {
        if (token <= lastHandledDeepScanToken || _uiState.value.query.isBlank()) return
        lastHandledDeepScanToken = token
        performSearch()
    }

    fun onHistorySelected(query: String) {
        _uiState.update { it.copy(query = query) }
        performSearch()
    }

    fun removeHistoryItem(query: String) {
        val updated = _uiState.value.history.filterNot { it.equals(query, ignoreCase = true) }
        _uiState.update { it.copy(history = updated) }
        onHistoryChanged(updated)
    }

    fun clearHistory() {
        _uiState.update { it.copy(history = emptyList()) }
        onHistoryChanged(emptyList())
    }

    private fun rememberQuery(query: String) {
        val current = _uiState.value.history
        val updated = (listOf(query) + current.filterNot { it.equals(query, ignoreCase = true) })
            .take(MAX_HISTORY)
        if (updated != current) {
            _uiState.update { it.copy(history = updated) }
            onHistoryChanged(updated)
        }
    }

    fun performSearch() {
        val snapshot = _uiState.value
        val currentQuery = snapshot.query.trim()
        if (currentQuery.isBlank()) {
            clearQuery()
            return
        }
        val isUrl = UrlValidator.isSoundCloudWebUrl(currentQuery)
        onSessionQueryChanged(currentQuery)
        if (!isUrl) rememberQuery(currentQuery)
        searchJob?.cancel()
        _uiState.update { it.copy(isSearching = true, hasSearched = true, hasMore = false) }

        searchJob = viewModelScope.launch {
            // Небольшой дебаунс для вставки ссылки (было 500 мс — ссылка открывалась заметно медленнее).
            if (isUrl) delay(200)
            try {
                val found = mapResults(scClient.search(currentQuery, _uiState.value.selectedTab, limit = SEARCH_PAGE_SIZE))
                if (isUrl && found.size == 1) {
                    when (val item = found.first()) {
                        is SearchResultItem.TrackItem -> {
                            _effects.tryEmit(SearchEffect.OpenTrack(item.track))
                            _uiState.update { it.copy(results = emptyList(), hasSearched = false) }
                        }
                        is SearchResultItem.ArtistItem -> {
                            _effects.tryEmit(SearchEffect.OpenArtist(item.artist))
                            _uiState.update { it.copy(results = emptyList(), hasSearched = false) }
                        }
                        is SearchResultItem.PlaylistItem -> {
                            _effects.tryEmit(SearchEffect.OpenPlaylist(item.playlist.id, item.playlist.title))
                            _uiState.update { it.copy(results = emptyList(), hasSearched = false) }
                        }
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            results = found.distinctBy { item -> item.stableKey },
                            hasMore = found.size >= SEARCH_PAGE_SIZE
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SoundCloudParser.DeepScanRequiredException) {
                _uiState.update { if (it.results.isEmpty()) it.copy(hasSearched = false) else it }
            } catch (_: Exception) {
                _effects.tryEmit(SearchEffect.ShowError(R.string.toast_search_failed))
                _uiState.update { if (it.results.isEmpty()) it.copy(hasSearched = false) else it }
            } finally {
                if (isActive) {
                    _uiState.update { it.copy(isSearching = false) }
                }
            }
        }
    }

    fun loadMore() {
        val snapshot = _uiState.value
        val currentQuery = snapshot.query.trim()
        if (currentQuery.isBlank() || snapshot.isLoadingMore || snapshot.isSearching || !snapshot.hasMore) return
        if (UrlValidator.isSoundCloudWebUrl(currentQuery)) return
        if (!loadMoreGuard.compareAndSet(false, true)) return

        _uiState.update { it.copy(isLoadingMore = true) }
        viewModelScope.launch {
            try {
                val offset = _uiState.value.results.size
                val found = mapResults(
                    scClient.search(currentQuery, _uiState.value.selectedTab, limit = SEARCH_PAGE_SIZE, offset = offset)
                )
                _uiState.update { state ->
                    state.copy(
                        results = (state.results + found).distinctBy { it.stableKey },
                        hasMore = found.size >= SEARCH_PAGE_SIZE
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(hasMore = false) }
            } finally {
                loadMoreGuard.set(false)
                _uiState.update { it.copy(isLoadingMore = false) }
            }
        }
    }

    private fun mapResults(raw: List<Any>): List<SearchResultItem> = raw.mapNotNull { item ->
        when (item) {
            is Track -> SearchResultItem.TrackItem(item)
            is Artist -> SearchResultItem.ArtistItem(item)
            is Playlist -> SearchResultItem.PlaylistItem(item)
            else -> null
        }
    }
}
