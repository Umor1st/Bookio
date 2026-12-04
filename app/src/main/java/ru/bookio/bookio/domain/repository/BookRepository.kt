package ru.bookio.bookio.domain.repository

import java.util.UUID
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre

enum class BookSort {
    DEFAULT,
    RATING_DESC,
    RATING_ASC,
}

data class BookListQuery(
    val search: String? = null,
    val author: String? = null,
    val publisher: String? = null,
    val year: Int? = null,
    val genreIds: Set<UUID> = emptySet(),
    val archived: Boolean = false,
    val limit: Int = 20,
    val offset: Int = 0,
    val sort: BookSort = BookSort.DEFAULT,
)

data class CreateBookParams(
    val title: String,
    val authors: List<String>,
    val genres: List<String>,
    val publisher: String,
    val publicationYear: Int,
    val totalCopies: Int,
    val acceptingReservations: Boolean,
    val series: String? = null,
    val description: String? = null,
    val isbn: String? = null,
)

sealed interface BookChange<out T> {
    data object Unchanged : BookChange<Nothing>
    data class Set<T>(val value: T) : BookChange<T>
}

/** Set(null) clears a nullable field. Setting authors or genres replaces the entire list. */
data class UpdateBookParams(
    val title: BookChange<String> = BookChange.Unchanged,
    val authors: BookChange<List<String>> = BookChange.Unchanged,
    val genres: BookChange<List<String>> = BookChange.Unchanged,
    val publisher: BookChange<String> = BookChange.Unchanged,
    val publicationYear: BookChange<Int> = BookChange.Unchanged,
    val totalCopies: BookChange<Int> = BookChange.Unchanged,
    val acceptingReservations: BookChange<Boolean> = BookChange.Unchanged,
    val series: BookChange<String?> = BookChange.Unchanged,
    val description: BookChange<String?> = BookChange.Unchanged,
    val isbn: BookChange<String?> = BookChange.Unchanged,
)

sealed interface BookResult<out T> {
    data class Success<T>(val value: T) : BookResult<T>
    data class Failure(val error: BookError) : BookResult<Nothing>
}

sealed interface BookError {
    data object InvalidData : BookError
    data object InvalidSession : BookError
    data object Forbidden : BookError
    data object AccountNotApproved : BookError
    data object BookNotFound : BookError
    data class IsbnAlreadyExists(val bookId: UUID, val archived: Boolean) : BookError
    data object StockBelowCommitted : BookError
    data object BookHasActiveReservations : BookError
    data object UnsupportedMediaType : BookError
    data object TemporaryFailure : BookError
    data object Unknown : BookError
}

interface BookRepository {
    suspend fun listBooks(query: BookListQuery): BookResult<CatalogPage<BookSummary>>
    suspend fun getBook(bookId: UUID): BookResult<BookDetail>
    suspend fun listGenres(limit: Int, offset: Int): BookResult<CatalogPage<Genre>>
    suspend fun createBook(params: CreateBookParams): BookResult<BookDetail>
    suspend fun updateBook(bookId: UUID, params: UpdateBookParams): BookResult<BookDetail>
    suspend fun archiveBook(bookId: UUID): BookResult<Unit>
    suspend fun restoreBook(bookId: UUID): BookResult<BookDetail>
}
