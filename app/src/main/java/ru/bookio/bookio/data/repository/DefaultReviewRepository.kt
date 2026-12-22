package ru.bookio.bookio.data.repository

import java.util.UUID
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.domain.repository.ReviewError
import ru.bookio.bookio.domain.repository.ReviewRepository
import ru.bookio.bookio.domain.repository.ReviewResult
import ru.bookio.bookio.domain.repository.SaveMyReviewParams

internal class DefaultReviewRepository(
    private val remote: BookRemoteDataSource,
    private val protectedRequests: ProtectedRequests,
) : ReviewRepository {
    override suspend fun listBookReviews(bookId: UUID, limit: Int, offset: Int) =
        withSession(bookId) { remote.listReviews(it, bookId, limit, offset) }

    override suspend fun saveMyReview(params: SaveMyReviewParams) =
        withSession(params.bookId) { token ->
            protectedRequests.catalogWrite(params.bookId) { remote.saveMyReview(token, params) }
        }

    override suspend fun deleteMyReview(bookId: UUID) =
        withSession(bookId) { token ->
            protectedRequests.catalogWrite(bookId) { remote.deleteMyReview(token, bookId) }
        }

    private suspend fun <T> withSession(bookId: UUID, request: suspend (String) -> T): ReviewResult<T> = try {
        ReviewResult.Success(protectedRequests.run(bookId, request))
    } catch (failure: RemoteApiFailure) {
        ReviewResult.Failure(failure.toReviewError())
    }

    private fun RemoteApiFailure.toReviewError(): ReviewError = when {
        isTemporary -> ReviewError.TEMPORARY_FAILURE
        isInvalidSession -> ReviewError.INVALID_SESSION
        isAccountNotApproved -> ReviewError.ACCOUNT_NOT_APPROVED
        httpStatus == 400 && apiCode == "INVALID_DATA" -> ReviewError.INVALID_DATA
        httpStatus == 403 && apiCode == "FORBIDDEN" -> ReviewError.FORBIDDEN
        httpStatus == 404 && apiCode == "BOOK_NOT_FOUND" -> ReviewError.BOOK_NOT_FOUND
        httpStatus == 409 && apiCode == "REVIEW_NOT_ALLOWED" -> ReviewError.REVIEW_NOT_ALLOWED
        httpStatus == 415 && apiCode == "UNSUPPORTED_MEDIA_TYPE" -> ReviewError.UNSUPPORTED_MEDIA_TYPE
        else -> ReviewError.UNKNOWN
    }
}
