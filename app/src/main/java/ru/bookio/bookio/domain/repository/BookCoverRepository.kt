package ru.bookio.bookio.domain.repository

import java.io.InputStream
import java.util.UUID

/** Opens a fresh stream for each read. The caller closes the stream. */
fun interface SelectedBookCover {
    fun openStream(): InputStream
}

sealed interface BookCoverUploadResult {
    /** The caller can now read the new URL using GetBook. */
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
