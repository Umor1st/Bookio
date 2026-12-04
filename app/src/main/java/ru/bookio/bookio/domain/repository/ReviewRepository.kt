package ru.bookio.bookio.domain.repository

import java.util.UUID
import ru.bookio.bookio.domain.model.BookReview
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.ReviewRating
import ru.bookio.bookio.domain.model.ReviewWriteResult

data class SaveMyReviewParams(val bookId: UUID, val rating: ReviewRating, val text: String)

sealed interface ReviewResult<out T> {
    data class Success<T>(val value: T) : ReviewResult<T>
    data class Failure(val error: ReviewError) : ReviewResult<Nothing>
}

enum class ReviewError {
    INVALID_DATA,
    INVALID_SESSION,
    FORBIDDEN,
    ACCOUNT_NOT_APPROVED,
    BOOK_NOT_FOUND,
    REVIEW_NOT_ALLOWED,
    UNSUPPORTED_MEDIA_TYPE,
    TEMPORARY_FAILURE,
    UNKNOWN,
}

interface ReviewRepository {
    suspend fun listBookReviews(bookId: UUID, limit: Int, offset: Int): ReviewResult<CatalogPage<BookReview>>
    suspend fun saveMyReview(params: SaveMyReviewParams): ReviewResult<ReviewWriteResult>
    suspend fun deleteMyReview(bookId: UUID): ReviewResult<ReviewWriteResult>
}
