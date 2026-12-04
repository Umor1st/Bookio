package ru.bookio.bookio.di

import ru.bookio.bookio.domain.repository.ReviewRepository
import ru.bookio.bookio.domain.usecase.DeleteMyReview
import ru.bookio.bookio.domain.usecase.ListBookReviews
import ru.bookio.bookio.domain.usecase.SaveMyReview

class ReviewDependencies(repository: ReviewRepository) {
    val listBookReviews = ListBookReviews(repository)
    val saveMyReview = SaveMyReview(repository)
    val deleteMyReview = DeleteMyReview(repository)
}
