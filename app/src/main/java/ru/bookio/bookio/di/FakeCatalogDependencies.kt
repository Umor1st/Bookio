package ru.bookio.bookio.di

import java.util.UUID
import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.usecase.UploadBookCover

class FakeCatalogDependencies(
    authRepository: AuthRepository,
    overdueStudentIds: Set<UUID> = emptySet(),
) {
    private val repository = FakeBookRepository(authRepository)
    private val reservationRepository = FakeReservationRepository(authRepository, repository, overdueStudentIds)

    val catalog = CatalogDependencies(repository)
    val uploadBookCover = UploadBookCover(repository)
    val reservations = ReservationDependencies(reservationRepository, reservationRepository)

    suspend fun failNextCoverUpload(failure: BookCoverUploadResult.Failure) {
        repository.failNextCoverUpload(failure)
    }
}
