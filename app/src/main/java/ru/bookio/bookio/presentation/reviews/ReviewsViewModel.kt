package ru.bookio.bookio.presentation.reviews

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.bookio.bookio.domain.model.BookReview
import ru.bookio.bookio.domain.model.ReviewRating
import ru.bookio.bookio.domain.model.ReviewWriteResult
import ru.bookio.bookio.domain.repository.ReviewError
import ru.bookio.bookio.domain.repository.ReviewResult
import ru.bookio.bookio.domain.repository.SaveMyReviewParams
import ru.bookio.bookio.domain.usecase.ListBookReviews
import ru.bookio.bookio.domain.usecase.SaveMyReview
import ru.bookio.bookio.domain.usecase.DeleteMyReview

data class ReviewsState(
    val bookId: UUID? = null, val reviews: List<BookReview> = emptyList(), val loading: Boolean = false,
    val loadingMore: Boolean = false, val hasMore: Boolean = false, val listError: ReviewError? = null,
    val editing: Boolean = false, val rating: Int = 0, val text: String = "", val busy: Boolean = false,
    val actionError: ReviewError? = null, val confirmingDelete: Boolean = false,
) {
    val valid: Boolean get() = rating in 1..5 && text.trim().let { it.codePointCount(0, it.length) in 1..1000 }
}
sealed interface ReviewsIntent {
    data class OpenBook(val id: UUID) : ReviewsIntent
    data object Reload : ReviewsIntent
    data object LoadMore : ReviewsIntent
    data class Edit(val review: BookReview?) : ReviewsIntent
    data object CloseEditor : ReviewsIntent
    data class Rating(val value: Int) : ReviewsIntent
    data class Text(val value: String) : ReviewsIntent
    data object Save : ReviewsIntent
    data object AskDelete : ReviewsIntent
    data object CancelDelete : ReviewsIntent
    data object Delete : ReviewsIntent
}
sealed interface ReviewsEffect {
    data object SignInRequired : ReviewsEffect
    data class Updated(val bookId: UUID, val result: ReviewWriteResult) : ReviewsEffect
    data class RefreshBook(val bookId: UUID) : ReviewsEffect
}
@HiltViewModel
class ReviewsViewModel @Inject constructor(private val list: ListBookReviews, private val save: SaveMyReview, private val delete: DeleteMyReview) : ViewModel() {
    private val mutableState = MutableStateFlow(ReviewsState())
    val state = mutableState.asStateFlow()
    private val channel = Channel<ReviewsEffect>(Channel.BUFFERED)
    val effects = channel.receiveAsFlow()
    private var listJob: Job? = null
    fun accept(intent: ReviewsIntent) { when (intent) {
        is ReviewsIntent.OpenBook -> { if (state.value.bookId != intent.id) { listJob?.cancel(); mutableState.value = ReviewsState(bookId = intent.id) }; load(false) }
        ReviewsIntent.Reload -> load(false)
        ReviewsIntent.LoadMore -> if (state.value.hasMore) load(true)
        is ReviewsIntent.Edit -> if (!state.value.busy) mutableState.update { it.copy(editing = true, rating = intent.review?.rating ?: 0, text = intent.review?.text.orEmpty(), actionError = null) }
        ReviewsIntent.CloseEditor -> if (!state.value.busy) mutableState.update { it.copy(editing = false, actionError = null) }
        is ReviewsIntent.Rating -> if (!state.value.busy && intent.value in 1..5) mutableState.update { it.copy(rating = intent.value) }
        is ReviewsIntent.Text -> if (!state.value.busy) mutableState.update { it.copy(text = intent.value, actionError = null) }
        ReviewsIntent.Save -> write(false)
        ReviewsIntent.AskDelete -> if (!state.value.busy) mutableState.update { it.copy(confirmingDelete = true, actionError = null) }
        ReviewsIntent.CancelDelete -> if (!state.value.busy) mutableState.update { it.copy(confirmingDelete = false, actionError = null) }
        ReviewsIntent.Delete -> write(true)
    } }
    private fun load(more: Boolean) {
        val current = state.value
        val id = current.bookId ?: return
        if (more && (current.loading || current.loadingMore)) return
        listJob?.cancel()
        val offset = if (more) current.reviews.size else 0
        mutableState.update { it.copy(loading = !more, loadingMore = more, listError = null) }
        listJob = viewModelScope.launch { when (val result = list(id, offset = offset)) {
            is ReviewResult.Success -> mutableState.update { s ->
                val reviews = if (more) (s.reviews + result.value.items).distinctBy(BookReview::id) else result.value.items
                s.copy(reviews = reviews, loading = false, loadingMore = false, hasMore = result.value.items.isNotEmpty() && offset + result.value.items.size < result.value.total)
            }
            is ReviewResult.Failure -> { mutableState.update { it.copy(loading = false, loadingMore = false, listError = result.error) }; if (result.error == ReviewError.INVALID_SESSION) channel.send(ReviewsEffect.SignInRequired) }
        } }
    }
    private fun write(removing: Boolean) {
        val current = state.value; val id = current.bookId ?: return
        if (current.busy || (!removing && !current.valid)) return
        val rating = ReviewRating.entries.firstOrNull { it.stars == current.rating }
        if (!removing && rating == null) return
        mutableState.update { it.copy(busy = true, actionError = null) }
        viewModelScope.launch {
            val result = if (removing) delete(id) else save(SaveMyReviewParams(id, rating!!, current.text.trim()))
            when (result) {
                is ReviewResult.Success -> {
                    channel.send(ReviewsEffect.Updated(id, result.value))
                    if (state.value.bookId == id) { mutableState.update { it.copy(busy = false, editing = false, confirmingDelete = false) }; load(false) }
                }
                is ReviewResult.Failure -> {
                    if (state.value.bookId == id) mutableState.update { it.copy(busy = false, actionError = result.error) }
                    if (result.error == ReviewError.INVALID_SESSION) channel.send(ReviewsEffect.SignInRequired)
                    if (result.error == ReviewError.REVIEW_NOT_ALLOWED) channel.send(ReviewsEffect.RefreshBook(id))
                }
            }
        }
    }
}
