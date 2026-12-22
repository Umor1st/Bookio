package ru.bookio.bookio.data.repository

import java.util.UUID
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.domain.repository.BookCoverRepository
import ru.bookio.bookio.domain.repository.BookCoverServerError
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.repository.SelectedBookCover

internal class DefaultBookCoverRepository(
    private val remote: BookRemoteDataSource,
    private val protectedRequests: ProtectedRequests,
    private val prepare: suspend (SelectedBookCover) -> ByteArray?,
) : BookCoverRepository {
    override suspend fun uploadBookCover(bookId: UUID, image: SelectedBookCover): BookCoverUploadResult {
        return try {
            protectedRequests.run { token ->
                val webp = prepare(image) ?: return@run BookCoverUploadResult.PreparationFailed
                protectedRequests.catalogWrite(bookId) { remote.uploadCover(token, bookId, webp) }
                BookCoverUploadResult.Success
            }
        } catch (failure: RemoteApiFailure) {
            if (failure.networkFailure) BookCoverUploadResult.NetworkFailure
            else BookCoverUploadResult.ServerRejected(failure.toCoverError())
        }
    }

    private fun RemoteApiFailure.toCoverError() = when {
        isInvalidSession -> BookCoverServerError.InvalidSession
        isAccountNotApproved -> BookCoverServerError.AccountNotApproved
        httpStatus == 400 && apiCode == "INVALID_DATA" -> BookCoverServerError.InvalidData
        httpStatus == 400 && apiCode == "INVALID_IMAGE" -> BookCoverServerError.InvalidImage
        httpStatus == 403 && apiCode == "FORBIDDEN" -> BookCoverServerError.Forbidden
        httpStatus == 404 && apiCode == "BOOK_NOT_FOUND" -> BookCoverServerError.BookNotFound
        httpStatus == 413 && apiCode == "PAYLOAD_TOO_LARGE" -> BookCoverServerError.PayloadTooLarge
        httpStatus == 415 && apiCode == "UNSUPPORTED_MEDIA_TYPE" -> BookCoverServerError.UnsupportedMediaType
        httpStatus == 500 && apiCode == "INTERNAL_ERROR" -> BookCoverServerError.InternalError
        else -> BookCoverServerError.Unknown
    }
}
