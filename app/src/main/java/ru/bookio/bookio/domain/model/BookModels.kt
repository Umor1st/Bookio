package ru.bookio.bookio.domain.model

import java.util.UUID
import kotlin.time.Instant

data class Genre(val id: UUID, val name: String)

data class BookStock(
    val totalCopies: Int,
    val reservedCopies: Int = 0,
    val borrowedCopies: Int = 0,
    val availableCopies: Int = totalCopies - reservedCopies - borrowedCopies,
)

data class BookSummary(
    val id: UUID,
    val title: String,
    val authors: List<String>,
    val genres: List<String>,
    val coverUrl: String?,
    val stock: BookStock,
    val acceptingReservations: Boolean,
    val averageRating: Double? = null,
    val reviewCount: Int = 0,
)

data class BookDetail(
    val summary: BookSummary,
    val publisher: String,
    val publicationYear: Int,
    val series: String?,
    val description: String?,
    val isbn: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val archivedAt: Instant? = null,
    val isFavorite: Boolean = false,
    val canReview: Boolean = false,
    val myReview: BookReview? = null,
)

data class BookReview(
    val id: UUID,
    val author: String,
    val bookId: UUID,
    val rating: Int,
    val text: String,
    val createdAt: Instant,
    val updatedAt: Instant,
)

data class CatalogPage<T>(
    val items: List<T>,
    val total: Int,
    val limit: Int,
    val offset: Int,
)
