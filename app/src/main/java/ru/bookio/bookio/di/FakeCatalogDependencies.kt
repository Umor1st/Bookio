package ru.bookio.bookio.di

import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.usecase.UploadBookCover

class FakeCatalogDependencies(authRepository: AuthRepository) {
    private val repository = FakeBookRepository(authRepository)

    val catalog = CatalogDependencies(repository)
    val uploadBookCover = UploadBookCover(repository)

    suspend fun failNextCoverUpload(failure: BookCoverUploadResult.Failure) {
        repository.failNextCoverUpload(failure)
    }
}
