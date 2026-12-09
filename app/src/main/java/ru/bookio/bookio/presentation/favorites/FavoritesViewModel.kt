package ru.bookio.bookio.presentation.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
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

data class FavoritesState(val books: List<BookSummary> = emptyList(), val loading: Boolean = false, val loadingMore: Boolean = false, val hasMore: Boolean = false, val error: String? = null)
sealed interface FavoritesIntent { data object Load : FavoritesIntent; data object LoadMore : FavoritesIntent }
sealed interface FavoritesEffect { data object SignInRequired : FavoritesEffect }

class FavoritesViewModel(private val listFavorites: ListFavorites) : ViewModel() {
    private val mutableState = MutableStateFlow(FavoritesState())
    val state = mutableState.asStateFlow()
    private val channel = Channel<FavoritesEffect>(Channel.BUFFERED)
    val effects = channel.receiveAsFlow()
    fun accept(intent: FavoritesIntent) {
        when (intent) {
            FavoritesIntent.Load -> load(false)
            FavoritesIntent.LoadMore -> if (state.value.hasMore) load(true)
        }
    }
    private fun load(more: Boolean) {
        if (state.value.loading || state.value.loadingMore) return
        val offset = if (more) state.value.books.size else 0
        mutableState.update { it.copy(loading = !more, loadingMore = more, error = null) }
        viewModelScope.launch {
            when (val result = listFavorites(offset = offset)) {
                is BookResult.Success -> mutableState.update {
                    val books = if (more) (it.books + result.value.items).distinctBy(BookSummary::id) else result.value.items
                    it.copy(books = books, loading = false, loadingMore = false, hasMore = offset + result.value.items.size < result.value.total && result.value.items.isNotEmpty())
                }
                is BookResult.Failure -> {
                    mutableState.update { it.copy(loading = false, loadingMore = false, error = if (result.error == BookError.TemporaryFailure) "Нет связи с сервером. Проверьте подключение и повторите." else "Не удалось загрузить избранное. Попробуйте ещё раз.") }
                    if (result.error == BookError.InvalidSession) channel.send(FavoritesEffect.SignInRequired)
                }
            }
        }
    }
}
