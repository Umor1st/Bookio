package ru.bookio.bookio.data.local

import java.util.UUID
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.CachedBookDetail
import ru.bookio.bookio.domain.repository.CachedCatalogPage
import ru.bookio.bookio.domain.repository.CatalogReadResult

internal val catalogMaxAge = 24.hours

internal fun Instant.isCatalogFresh(now: Instant): Boolean = this <= now && now - this < catalogMaxAge

internal interface CatalogCache {
    suspend fun books(scope: UUID, query: BookListQuery, now: Instant):
        CatalogReadResult.Snapshot<CachedCatalogPage<BookSummary>>?

    suspend fun genres(scope: UUID, limit: Int, offset: Int, now: Instant):
        CatalogReadResult.Snapshot<CachedCatalogPage<Genre>>?

    suspend fun book(scope: UUID, id: UUID, now: Instant): CatalogReadResult.Snapshot<CachedBookDetail>?

    suspend fun booksSequence(scope: UUID, query: BookListQuery, now: Instant): String?
    suspend fun genresSequence(scope: UUID, limit: Int, now: Instant): String?

    suspend fun saveBooks(
        scope: UUID, query: BookListQuery, page: CatalogPage<BookSummary>, sequence: String?, at: Instant,
    )

    suspend fun saveGenres(scope: UUID, page: CatalogPage<Genre>, sequence: String?, at: Instant)
    suspend fun saveBook(scope: UUID, detail: BookDetail, at: Instant)
    suspend fun invalidate(bookId: UUID?, allPages: Boolean = true, genres: Boolean = false)
    suspend fun dropScope(scope: UUID)
}
