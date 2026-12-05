package ru.bookio.bookio.domain.repository

import java.io.InputStream
import java.util.UUID

/** Для каждого чтения открывается новый поток. Его закрывает вызывающая сторона. */
fun interface SelectedBookCover {
    fun openStream(): InputStream
}

sealed interface BookCoverUploadResult {
    /** После загрузки новый URL обложки доступен через GetBook. */
    data object Success : BookCoverUploadResult

    sealed interface Failure : BookCoverUploadResult

    data object PreparationFailed : Failure
    data class ServerRejected(val error: BookCoverServerError) : Failure
    data object NetworkFailure : Failure
}

enum class BookCoverServerError {
    InvalidData,
    InvalidImage,
    InvalidSession,
    Forbidden,
    AccountNotApproved,
    BookNotFound,
    PayloadTooLarge,
    UnsupportedMediaType,
    InternalError,
    Unknown,
}

fun interface BookCoverRepository {
    suspend fun uploadBookCover(bookId: UUID, image: SelectedBookCover): BookCoverUploadResult
}
