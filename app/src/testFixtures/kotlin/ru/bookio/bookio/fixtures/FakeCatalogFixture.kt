package ru.bookio.bookio.fixtures

import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Instant
import ru.bookio.bookio.domain.repository.AuthRepository

class FakeCatalogFixture(
    authRepository: AuthRepository,
    overdueStudentIds: Set<UUID> = emptySet(),
    now: () -> Instant = { Clock.System.now() },
) {
    val bookRepository = FakeBookRepository(
        authRepository,
        books = defaultFakeBooks() + ratingSortFakeBooks(),
        now = now,
        refreshReservations = ::refreshReservations,
        initialReviews = ratingSortFakeReviews(),
    )
    val reservationRepository = FakeReservationRepository(authRepository, bookRepository, overdueStudentIds, now)

    private suspend fun refreshReservations() {
        reservationRepository.refreshStatuses()
    }
}
