package ru.bookio.bookio.di

import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Instant
import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.usecase.UploadBookCover

class FakeCatalogDependencies(
    authRepository: AuthRepository,
    overdueStudentIds: Set<UUID> = emptySet(),
    now: () -> Instant = { Clock.System.now() },
) {
    internal val bookRepository = FakeBookRepository(
        authRepository,
        books = defaultFakeBooks() + ratingSortFakeBooks(),
        now = now,
        refreshReservations = ::refreshReservations,
        initialReviews = ratingSortFakeReviews(),
    )
    internal val reservationRepository = FakeReservationRepository(authRepository, bookRepository, overdueStudentIds, now)

    val catalog = CatalogDependencies(bookRepository)
    val favorites = FavoritesDependencies(bookRepository)
    val reviews = ReviewDependencies(bookRepository)
    val uploadBookCover = UploadBookCover(bookRepository)
    val reservations = ReservationDependencies(reservationRepository, reservationRepository)
    val reservationDecisions = ReservationDecisionDependencies(reservationRepository)
    val reservationCirculation = ReservationCirculationDependencies(reservationRepository)

    private suspend fun refreshReservations() {
        reservationRepository.refreshStatuses()
    }

    suspend fun failNextCoverUpload(failure: BookCoverUploadResult.Failure) {
        bookRepository.failNextCoverUpload(failure)
    }
}
