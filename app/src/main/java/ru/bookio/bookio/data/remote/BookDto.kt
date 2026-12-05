package ru.bookio.bookio.data.remote

import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.repository.BookChange
import ru.bookio.bookio.domain.repository.CreateBookParams
import ru.bookio.bookio.domain.repository.UpdateBookParams

@Serializable
internal class CatalogPageResponse<T>(val items: List<T>, val total: Long, val limit: Int, val offset: Int) {
    fun <R> toDomain(map: (T) -> R): CatalogPage<R> {
        require(total in 0..Int.MAX_VALUE.toLong())
        return CatalogPage(items.map(map), total.toInt(), limit, offset)
    }
}

@Serializable
internal class GenreResponse(val id: String, val name: String) {
    fun toDomain() = Genre(parseApiUuid(id), name)
}

@Serializable
internal class BookSummaryResponse(
    val id: String,
    val title: String,
    val authors: List<String>,
    val genres: List<String>,
    val coverUrl: String?,
    val averageRating: Double?,
    val reviewCount: Int,
    val totalCopies: Int,
    val reservedCopies: Int,
    val borrowedCopies: Int,
    val availableCopies: Int,
    val acceptingReservations: Boolean,
) {
    fun toDomain() = BookSummary(
        id = parseApiUuid(id),
        title = title,
        authors = authors,
        genres = genres,
        coverUrl = coverUrl,
        stock = BookStock(totalCopies, reservedCopies, borrowedCopies, availableCopies),
        acceptingReservations = acceptingReservations,
        averageRating = averageRating,
        reviewCount = reviewCount,
    )
}

@Serializable
internal class BookDetailResponse(
    val id: String,
    val title: String,
    val authors: List<String>,
    val genres: List<String>,
    val coverUrl: String?,
    val averageRating: Double?,
    val reviewCount: Int,
    val totalCopies: Int,
    val reservedCopies: Int,
    val borrowedCopies: Int,
    val availableCopies: Int,
    val acceptingReservations: Boolean,
    val publisher: String,
    val publicationYear: Int,
    val series: String?,
    val description: String?,
    val isbn: String?,
    val createdAt: String,
    val updatedAt: String,
    val archivedAt: String?,
    val isFavorite: Boolean,
    val canReview: Boolean,
    val myReview: BookReviewResponse?,
) {
    fun toDomain() = BookDetail(
        summary = BookSummary(
            id = parseApiUuid(id),
            title = title,
            authors = authors,
            genres = genres,
            coverUrl = coverUrl,
            stock = BookStock(totalCopies, reservedCopies, borrowedCopies, availableCopies),
            acceptingReservations = acceptingReservations,
            averageRating = averageRating,
            reviewCount = reviewCount,
        ),
        publisher = publisher,
        publicationYear = publicationYear,
        series = series,
        description = description,
        isbn = isbn,
        createdAt = Instant.parse(createdAt),
        updatedAt = Instant.parse(updatedAt),
        archivedAt = archivedAt?.let(Instant::parse),
        isFavorite = isFavorite,
        canReview = canReview,
        myReview = myReview?.toDomain(),
    )
}

@Serializable
internal class BookCreateRequest(
    val title: String,
    val authors: List<String>,
    val genres: List<String>,
    val publisher: String,
    val publicationYear: Int,
    val totalCopies: Int,
    val acceptingReservations: Boolean,
    val series: String?,
    val description: String?,
    val isbn: String?,
)

internal fun CreateBookParams.toRequest() = BookCreateRequest(
    title, authors, genres, publisher, publicationYear, totalCopies, acceptingReservations,
    series, description, isbn,
)

internal fun UpdateBookParams.toRequest() = buildJsonObject {
    putChange("title", title, ::JsonPrimitive)
    putChange("authors", authors, ::jsonNames)
    putChange("genres", genres, ::jsonNames)
    putChange("publisher", publisher, ::JsonPrimitive)
    putChange("publicationYear", publicationYear, ::JsonPrimitive)
    putChange("totalCopies", totalCopies, ::JsonPrimitive)
    putChange("acceptingReservations", acceptingReservations, ::JsonPrimitive)
    putChange("series", series, ::nullableText)
    putChange("description", description, ::nullableText)
    putChange("isbn", isbn, ::nullableText)
}

private fun <T> JsonObjectBuilder.putChange(name: String, change: BookChange<T>, encode: (T) -> JsonElement) {
    if (change is BookChange.Set) put(name, encode(change.value))
}

private fun jsonNames(names: List<String>) = JsonArray(names.map(::JsonPrimitive))

private fun nullableText(value: String?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull
