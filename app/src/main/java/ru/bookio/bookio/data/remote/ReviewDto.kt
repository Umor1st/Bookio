package ru.bookio.bookio.data.remote

import kotlin.time.Instant
import kotlinx.serialization.Serializable
import ru.bookio.bookio.domain.model.BookReview
import ru.bookio.bookio.domain.model.ReviewWriteResult

@Serializable
internal class ReviewRequest(val rating: Int, val text: String)

@Serializable
internal class BookReviewResponse(
    val id: String,
    val author: String,
    val bookId: String,
    val rating: Int,
    val text: String,
    val createdAt: String,
    val updatedAt: String,
) {
    fun toDomain() = BookReview(
        parseCatalogId(id), author, parseCatalogId(bookId), rating, text,
        Instant.parse(createdAt), Instant.parse(updatedAt),
    )
}

@Serializable
internal class ReviewWriteResponse(val myReview: BookReviewResponse?, val averageRating: Double?, val reviewCount: Int) {
    fun toDomain(): ReviewWriteResult {
        require(reviewCount >= 0)
        require(if (reviewCount == 0) averageRating == null else averageRating != null && averageRating in 1.0..5.0)
        return ReviewWriteResult(myReview?.toDomain(), averageRating, reviewCount)
    }
}
