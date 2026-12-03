package ru.bookio.bookio.data.repository

import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.data.remote.parseCatalogId
import ru.bookio.bookio.domain.repository.BookError
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookRepository
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.CreateBookParams
import ru.bookio.bookio.domain.repository.FavoritesRepository
import ru.bookio.bookio.domain.repository.UpdateBookParams

internal class DefaultBookRepository(
    private val remote: BookRemoteDataSource,
    private val protectedRequests: ProtectedRequests,
) : BookRepository, FavoritesRepository {
    override suspend fun listBooks(query: BookListQuery) = withSession { remote.list(it, query) }

    override suspend fun getBook(bookId: UUID) = withSession { remote.get(it, bookId) }

    override suspend fun listFavorites(limit: Int, offset: Int) =
        withSession { remote.listFavorites(it, limit, offset) }

    override suspend fun addFavorite(bookId: UUID) = withSession { remote.addFavorite(it, bookId) }

    override suspend fun removeFavorite(bookId: UUID) = withSession { remote.removeFavorite(it, bookId) }

    override suspend fun listGenres(limit: Int, offset: Int) = withSession { remote.listGenres(it, limit, offset) }

    override suspend fun createBook(params: CreateBookParams) = withSession { remote.create(it, params) }

    override suspend fun updateBook(bookId: UUID, params: UpdateBookParams) =
        withSession { remote.update(it, bookId, params) }

    override suspend fun archiveBook(bookId: UUID) = withSession { remote.archive(it, bookId) }

    override suspend fun restoreBook(bookId: UUID) = withSession { remote.restore(it, bookId) }

    private suspend fun <T> withSession(request: suspend (String) -> T): BookResult<T> = try {
        BookResult.Success(protectedRequests.run(request))
    } catch (failure: RemoteApiFailure) {
        BookResult.Failure(failure.toBookError())
    }

    private fun RemoteApiFailure.toBookError(): BookError = when {
        isTemporary -> BookError.TemporaryFailure
        isInvalidSession -> BookError.InvalidSession
        isAccountNotApproved -> BookError.AccountNotApproved
        httpStatus == 400 && apiCode == "INVALID_DATA" -> BookError.InvalidData
        httpStatus == 403 && apiCode == "FORBIDDEN" -> BookError.Forbidden
        httpStatus == 404 && apiCode == "BOOK_NOT_FOUND" -> BookError.BookNotFound
        httpStatus == 409 && apiCode == "ISBN_ALREADY_EXISTS" -> isbnConflict()
        httpStatus == 409 && apiCode == "STOCK_BELOW_COMMITTED" -> BookError.StockBelowCommitted
        httpStatus == 409 && apiCode == "BOOK_HAS_ACTIVE_RESERVATIONS" -> BookError.BookHasActiveReservations
        httpStatus == 415 && apiCode == "UNSUPPORTED_MEDIA_TYPE" -> BookError.UnsupportedMediaType
        else -> BookError.Unknown
    }

    private fun RemoteApiFailure.isbnConflict(): BookError {
        val payload = details as? JsonObject ?: return BookError.Unknown
        val bookId = (payload["bookId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: return BookError.Unknown
        val archived = (payload["archived"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
            ?: return BookError.Unknown
        return try {
            BookError.IsbnAlreadyExists(parseCatalogId(bookId), archived)
        } catch (_: IllegalArgumentException) {
            BookError.Unknown
        }
    }
}
