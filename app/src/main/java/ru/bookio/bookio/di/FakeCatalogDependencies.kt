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
    private val repository = FakeBookRepository(
        authRepository,
        books = defaultFakeBooks() + ratingSortFakeBooks(),
        now = now,
        refreshReservations = ::refreshReservations,
        initialReviews = ratingSortFakeReviews(),
    )
    private val reservationRepository = FakeReservationRepository(authRepository, repository, overdueStudentIds, now)

    val catalog = CatalogDependencies(repository)
    val favorites = FavoritesDependencies(repository)
    val reviews = ReviewDependencies(repository)
    val uploadBookCover = UploadBookCover(repository)
    val reservations = ReservationDependencies(reservationRepository, reservationRepository)
    val reservationDecisions = ReservationDecisionDependencies(reservationRepository)
    val reservationCirculation = ReservationCirculationDependencies(reservationRepository)

    private suspend fun refreshReservations() {
        reservationRepository.refreshStatuses()
    }

    suspend fun failNextCoverUpload(failure: BookCoverUploadResult.Failure) {
        repository.failNextCoverUpload(failure)
    }
}
