package ru.bookio.bookio.domain.usecase

import java.util.UUID
import ru.bookio.bookio.domain.repository.ReviewRepository
import ru.bookio.bookio.domain.repository.SaveMyReviewParams

class ListBookReviews(private val repository: ReviewRepository) {
    suspend operator fun invoke(bookId: UUID, limit: Int = 20, offset: Int = 0) =
        repository.listBookReviews(bookId, limit, offset)
}

class SaveMyReview(private val repository: ReviewRepository) {
    suspend operator fun invoke(params: SaveMyReviewParams) = repository.saveMyReview(params)
}

class DeleteMyReview(private val repository: ReviewRepository) {
    suspend operator fun invoke(bookId: UUID) = repository.deleteMyReview(bookId)
}
