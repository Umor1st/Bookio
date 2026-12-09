package ru.bookio.bookio.presentation.bookcovers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.bookio.bookio.domain.repository.BookCoverServerError
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.domain.usecase.UploadBookCover
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.repository.BookError
import ru.bookio.bookio.domain.repository.BookResult

data class BookCoverState(val selected: Boolean = false, val busy: Boolean = false, val error: String? = null, val refreshRequired: Boolean = false)
sealed interface BookCoverIntent {
    data class Select(val image: SelectedBookCover) : BookCoverIntent
    data class Upload(val bookId: UUID) : BookCoverIntent
    data object Reset : BookCoverIntent
}
sealed interface BookCoverEffect { data class Saved(val book: BookDetail) : BookCoverEffect; data object SignInRequired : BookCoverEffect }

class BookCoverViewModel(private val upload: UploadBookCover, private val getBook: GetBook) : ViewModel() {
    private val mutableState = MutableStateFlow(BookCoverState())
    val state = mutableState.asStateFlow()
    private val channel = Channel<BookCoverEffect>(Channel.BUFFERED)
    val effects = channel.receiveAsFlow()
    private var selectedImage: SelectedBookCover? = null

    fun accept(intent: BookCoverIntent) {
        when (intent) {
            BookCoverIntent.Reset -> if (!state.value.busy) { selectedImage = null; mutableState.value = BookCoverState() }
            is BookCoverIntent.Select -> if (!state.value.busy && !state.value.refreshRequired) { selectedImage = intent.image; mutableState.value = BookCoverState(selected = true) }
            is BookCoverIntent.Upload -> {
                if (state.value.busy) return
                val image = selectedImage
                if (!state.value.refreshRequired && image == null) return
                val refreshOnly = state.value.refreshRequired
                mutableState.update { it.copy(busy = true, error = null) }
                viewModelScope.launch {
                    if (!refreshOnly) when (val result = upload(intent.bookId, checkNotNull(image))) {
                        BookCoverUploadResult.Success -> { selectedImage = null; mutableState.update { it.copy(refreshRequired = true) } }
                        else -> {
                            val error = when (result) {
                                BookCoverUploadResult.PreparationFailed -> "Не удалось обработать изображение. Выберите другой файл."
                                BookCoverUploadResult.NetworkFailure -> "Нет связи с сервером. Повторите попытку."
                                is BookCoverUploadResult.ServerRejected -> when (result.error) {
                                    BookCoverServerError.InvalidSession -> "Сессия завершена. Войдите снова."
                                    BookCoverServerError.InvalidImage, BookCoverServerError.UnsupportedMediaType -> "Формат изображения не поддерживается."
                                    BookCoverServerError.PayloadTooLarge -> "Изображение слишком большое."
                                    else -> "Не удалось загрузить обложку. Попробуйте ещё раз."
                                }
                                else -> "Не удалось загрузить обложку."
                            }
                            mutableState.update { it.copy(busy = false, error = error) }
                            if (result is BookCoverUploadResult.ServerRejected && result.error == BookCoverServerError.InvalidSession) channel.send(BookCoverEffect.SignInRequired)
                            return@launch
                        }
                    }
                    when (val result = getBook(intent.bookId)) {
                        is BookResult.Success -> { mutableState.value = BookCoverState(); channel.send(BookCoverEffect.Saved(result.value)) }
                        is BookResult.Failure -> {
                            mutableState.update { it.copy(busy = false, refreshRequired = true, error = "Обложка загружена, но не удалось обновить карточку книги. Повторите обновление.") }
                            if (result.error == BookError.InvalidSession) channel.send(BookCoverEffect.SignInRequired)
                        }
                    }
                }
            }
        }
    }
}
