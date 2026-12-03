package ru.bookio.bookio.domain.repository

import java.util.UUID
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage

interface FavoritesRepository {
    suspend fun listFavorites(limit: Int, offset: Int): BookResult<CatalogPage<BookSummary>>
    suspend fun addFavorite(bookId: UUID): BookResult<Unit>
    suspend fun removeFavorite(bookId: UUID): BookResult<Unit>
}
