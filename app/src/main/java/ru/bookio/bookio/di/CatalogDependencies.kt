package ru.bookio.bookio.di

import ru.bookio.bookio.domain.repository.AuthRepository
import ru.bookio.bookio.domain.repository.BookRepository
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CreateBook
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListGenres
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.domain.usecase.UpdateBook

class CatalogDependencies(repository: BookRepository) {
    val listBooks = ListBooks(repository)
    val getBook = GetBook(repository)
    val listGenres = ListGenres(repository)
    val createBook = CreateBook(repository)
    val updateBook = UpdateBook(repository)
    val archiveBook = ArchiveBook(repository)
    val restoreBook = RestoreBook(repository)

    companion object {
        fun fake(authRepository: AuthRepository) = CatalogDependencies(FakeBookRepository(authRepository))
    }
}
