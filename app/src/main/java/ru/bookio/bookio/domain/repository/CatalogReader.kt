package ru.bookio.bookio.domain.repository

import java.util.UUID
import kotlin.time.Instant
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre

enum class CatalogSource { SERVER_WITH_FALLBACK, LOCAL_ONLY }

sealed interface CatalogReadResult<out Online, out Local> {
    data class Server<T>(val value: T) : CatalogReadResult<T, Nothing>
    data class Snapshot<T>(val value: T, val loadedAt: Instant) : CatalogReadResult<Nothing, T>
    data object NoSnapshot : CatalogReadResult<Nothing, Nothing>
    data class Failure(val error: BookError) : CatalogReadResult<Nothing, Nothing>
}

data class CachedCatalogPage<T>(val page: CatalogPage<T>, val nextOffset: Int?)

data class CachedBookDetail(
    val summary: BookSummary,
    val publisher: String,
    val publicationYear: Int,
    val series: String?,
    val description: String?,
    val isbn: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

sealed interface CatalogStartupResult {
    data class Online(val result: RestoreSessionResult) : CatalogStartupResult
    data class LocalRead(
        val firstPage: CatalogReadResult.Snapshot<CachedCatalogPage<BookSummary>>,
    ) : CatalogStartupResult
}

interface CatalogReader {
    suspend fun books(query: BookListQuery, source: CatalogSource):
        CatalogReadResult<CatalogPage<BookSummary>, CachedCatalogPage<BookSummary>>

    suspend fun genres(limit: Int, offset: Int, source: CatalogSource):
        CatalogReadResult<CatalogPage<Genre>, CachedCatalogPage<Genre>>

    suspend fun book(bookId: UUID, source: CatalogSource): CatalogReadResult<BookDetail, CachedBookDetail>
}

interface CatalogStartup {
    suspend fun restoreCatalog(): CatalogStartupResult
}
