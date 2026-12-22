package ru.bookio.bookio.domain.usecase

import java.util.UUID
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.CatalogReader
import ru.bookio.bookio.domain.repository.CatalogSource
import ru.bookio.bookio.domain.repository.CatalogStartup

class ReadCatalogBooks(private val catalog: CatalogReader) {
    suspend operator fun invoke(
        query: BookListQuery = BookListQuery(),
        source: CatalogSource = CatalogSource.SERVER_WITH_FALLBACK,
    ) = catalog.books(query, source)
}

class ReadCatalogGenres(private val catalog: CatalogReader) {
    suspend operator fun invoke(
        limit: Int = 20,
        offset: Int = 0,
        source: CatalogSource = CatalogSource.SERVER_WITH_FALLBACK,
    ) = catalog.genres(limit, offset, source)
}

class ReadCatalogBook(private val catalog: CatalogReader) {
    suspend operator fun invoke(
        bookId: UUID,
        source: CatalogSource = CatalogSource.SERVER_WITH_FALLBACK,
    ) = catalog.book(bookId, source)
}

class RestoreCatalog(private val startup: CatalogStartup) {
    suspend operator fun invoke() = startup.restoreCatalog()
}
