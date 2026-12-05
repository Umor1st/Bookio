package ru.bookio.bookio.domain.model

import java.util.UUID
import kotlin.time.Instant

data class BookReview(
    val id: UUID,
    val author: String,
    val bookId: UUID,
    val rating: Int,
    val text: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)

enum class ReviewRating(val stars: Int) {
    ONE(1),
    TWO(2),
    THREE(3),
    FOUR(4),
    FIVE(5),
}

/** После удаления рецензии [myReview] равен null, а рейтинг и число рецензий уже обновлены. */
data class ReviewWriteResult(
    val myReview: BookReview?,
    val averageRating: Double?,
    val reviewCount: Int,
)
