package ru.bookio.bookio.data.repository

import java.util.UUID
import kotlin.time.Instant
import ru.bookio.bookio.data.local.CatalogCache
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.repository.CatalogReadResult
import ru.bookio.bookio.domain.repository.CatalogReader
import ru.bookio.bookio.domain.repository.CatalogSource
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import ru.bookio.bookio.data.remote.BookRemoteDataSource
import ru.bookio.bookio.data.remote.RemoteApiFailure
import ru.bookio.bookio.data.remote.parseApiUuid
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
    private val cache: CatalogCache? = null,
) : BookRepository, FavoritesRepository, CatalogReader {
    override suspend fun listBooks(query: BookListQuery) = readBooks(query, null).toBookResult()

    override suspend fun getBook(bookId: UUID) = readBook(bookId, null).toBookResult()

    override suspend fun listGenres(limit: Int, offset: Int) = readGenres(limit, offset, null).toBookResult()

    override suspend fun books(query: BookListQuery, source: CatalogSource) = readBooks(query, source)

    override suspend fun book(bookId: UUID, source: CatalogSource) = readBook(bookId, source)

    override suspend fun genres(limit: Int, offset: Int, source: CatalogSource) = readGenres(limit, offset, source)

    private suspend fun readBooks(query: BookListQuery, source: CatalogSource?) = read(
        source = source,
        cacheable = !query.archived,
        fetch = { remote.list(it, query) },
        load = { scope, now -> cache?.books(scope, query, now) },
        sequence = if (query.offset > 0) ({ scope, now -> cache?.booksSequence(scope, query, now) }) else null,
        save = { scope, page, sequence, now -> cache?.saveBooks(scope, query, page, sequence, now) },
    )

    private suspend fun readGenres(limit: Int, offset: Int, source: CatalogSource?) = read(
        source = source,
        fetch = { remote.listGenres(it, limit, offset) },
        load = { scope, now -> cache?.genres(scope, limit, offset, now) },
        sequence = if (offset > 0) ({ scope, now -> cache?.genresSequence(scope, limit, now) }) else null,
        save = { scope, page, sequence, now ->
            if (page.limit == limit && page.offset == offset) cache?.saveGenres(scope, page, sequence, now)
        },
    )

    private suspend fun readBook(bookId: UUID, source: CatalogSource?) = read(
        source = source,
        bookId = bookId,
        fetch = { remote.get(it, bookId) },
        load = { scope, now -> cache?.book(scope, bookId, now) },
        save = { scope, detail, _, now ->
            if (detail.summary.id == bookId) cache?.saveBook(scope, detail, now)
        },
    )

    private suspend fun <Online, Local> read(
        source: CatalogSource?,
        cacheable: Boolean = true,
        bookId: UUID? = null,
        fetch: suspend (String) -> Online,
        load: suspend (UUID, Instant) -> CatalogReadResult.Snapshot<Local>?,
        sequence: (suspend (UUID, Instant) -> String?)? = null,
        save: suspend (UUID, Online, String?, Instant) -> Unit,
    ): CatalogReadResult<Online, Local> {
        val session = protectedRequests.auth
        if (source == CatalogSource.LOCAL_ONLY) {
            return if (cacheable) session.readLocal(action = load) ?: CatalogReadResult.NoSnapshot
            else CatalogReadResult.NoSnapshot
        }

        val ticket = try {
            session.catalogRequest()
        } catch (failure: RemoteApiFailure) {
            return CatalogReadResult.Failure(failure.toBookError())
        }
        try {
            val group = if (cacheable && sequence != null && !ticket.writing) {
                session.catalogResponse(ticket) { scope, now -> scope?.let { catalogIo { sequence(it, now) } } }
            } else null
            val value = protectedRequests.runCatalog(ticket, bookId, fetch)
            val archived = (value as? BookDetail)?.takeIf { it.archivedAt != null }?.summary?.id
            return session.catalogResponse(ticket, hiddenBook = archived) { scope, now ->
                if (scope != null && cacheable) catalogIo { save(scope, value, group, now) }
                CatalogReadResult.Server(value)
            }
        } catch (failure: RemoteApiFailure) {
            if (source == CatalogSource.SERVER_WITH_FALLBACK && cacheable && failure.connectionFailureBeforeResponse) {
                val local = session.readLocal(ticket) { scope, now ->
                    catalogIo { load(scope, now) } ?: CatalogReadResult.NoSnapshot
                }
                if (local != null) return local
            }
            return CatalogReadResult.Failure(failure.toBookError())
        }
    }

    override suspend fun listFavorites(limit: Int, offset: Int) =
        withSession { remote.listFavorites(it, limit, offset) }

    override suspend fun addFavorite(bookId: UUID) = withSession { remote.addFavorite(it, bookId) }

    override suspend fun removeFavorite(bookId: UUID) = withSession { remote.removeFavorite(it, bookId) }

    override suspend fun createBook(params: CreateBookParams) =
        write(null, genres = true) { remote.create(it, params) }

    override suspend fun updateBook(bookId: UUID, params: UpdateBookParams) =
        write(bookId, genres = true) { remote.update(it, bookId, params) }

    override suspend fun archiveBook(bookId: UUID) = write(bookId, genres = true) { remote.archive(it, bookId) }

    override suspend fun restoreBook(bookId: UUID) = write(bookId, genres = true) { remote.restore(it, bookId) }

    private suspend fun <T> write(bookId: UUID?, genres: Boolean, request: suspend (String) -> T) =
        withSession { token -> protectedRequests.catalogWrite(bookId, genres) { request(token) } }

    private suspend fun <T> withSession(request: suspend (String) -> T): BookResult<T> = try {
        BookResult.Success(protectedRequests.run(request = request))
    } catch (failure: RemoteApiFailure) {
        BookResult.Failure(failure.toBookError())
    }

    private fun <T> CatalogReadResult<T, *>.toBookResult(): BookResult<T> = when (this) {
        is CatalogReadResult.Server -> BookResult.Success(value)
        is CatalogReadResult.Failure -> BookResult.Failure(error)
        else -> BookResult.Failure(BookError.TemporaryFailure)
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
            BookError.IsbnAlreadyExists(parseApiUuid(bookId), archived)
        } catch (_: IllegalArgumentException) {
            BookError.Unknown
        }
    }
}
