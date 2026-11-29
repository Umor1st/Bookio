package ru.bookio.bookio.domain.usecase

import java.util.UUID
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookRepository
import ru.bookio.bookio.domain.repository.CreateBookParams
import ru.bookio.bookio.domain.repository.UpdateBookParams

class ListBooks(private val repository: BookRepository) {
    suspend operator fun invoke(query: BookListQuery = BookListQuery()) = repository.listBooks(query)
}

class GetBook(private val repository: BookRepository) {
    suspend operator fun invoke(bookId: UUID) = repository.getBook(bookId)
}

class ListGenres(private val repository: BookRepository) {
    suspend operator fun invoke(limit: Int = 20, offset: Int = 0) = repository.listGenres(limit, offset)
}

class CreateBook(private val repository: BookRepository) {
    suspend operator fun invoke(params: CreateBookParams) = repository.createBook(params)
}

class UpdateBook(private val repository: BookRepository) {
    suspend operator fun invoke(bookId: UUID, params: UpdateBookParams) = repository.updateBook(bookId, params)
}

class ArchiveBook(private val repository: BookRepository) {
    suspend operator fun invoke(bookId: UUID) = repository.archiveBook(bookId)
}

class RestoreBook(private val repository: BookRepository) {
    suspend operator fun invoke(bookId: UUID) = repository.restoreBook(bookId)
}
