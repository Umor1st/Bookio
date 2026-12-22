package ru.bookio.bookio.presentation.favorites

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import ru.bookio.bookio.R

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.repository.BookError
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.usecase.ListFavorites

data class FavoritesState(val books: List<BookSummary> = emptyList(), val loading: Boolean = false, val loadingMore: Boolean = false, val hasMore: Boolean = false, val error: Int? = null)
sealed interface FavoritesIntent { data object Load : FavoritesIntent; data object LoadMore : FavoritesIntent }
sealed interface FavoritesEffect { data object SignInRequired : FavoritesEffect }

@HiltViewModel
class FavoritesViewModel @Inject constructor(private val listFavorites: ListFavorites) : ViewModel() {
    private val mutableState = MutableStateFlow(FavoritesState())
    val state = mutableState.asStateFlow()
    private val channel = Channel<FavoritesEffect>(Channel.BUFFERED)
    val effects = channel.receiveAsFlow()
    private var loadJob: Job? = null
    fun accept(intent: FavoritesIntent) {
        when (intent) {
            FavoritesIntent.Load -> load(false)
            FavoritesIntent.LoadMore -> if (state.value.hasMore) load(true)
        }
    }
    private fun load(more: Boolean) {
        if (more && (state.value.loading || state.value.loadingMore)) return
        loadJob?.cancel()
        val offset = if (more) state.value.books.size else 0
        mutableState.update { it.copy(loading = !more, loadingMore = more, error = null) }
        loadJob = viewModelScope.launch {
            when (val result = listFavorites(offset = offset)) {
                is BookResult.Success -> mutableState.update {
                    val books = if (more) (it.books + result.value.items).distinctBy(BookSummary::id) else result.value.items
                    it.copy(books = books, loading = false, loadingMore = false, hasMore = offset + result.value.items.size < result.value.total && result.value.items.isNotEmpty())
                }
                is BookResult.Failure -> {
                    mutableState.update { it.copy(loading = false, loadingMore = false, error = if (result.error == BookError.TemporaryFailure) R.string.ui_net_svyazi_s_serverom_proverte_podklyuchenie_i_povtorit else R.string.ui_ne_udalos_zagruzit_izbrannoe_poprobuyte_eschyo_raz) }
                    if (result.error == BookError.InvalidSession) channel.send(FavoritesEffect.SignInRequired)
                }
            }
        }
    }
}
