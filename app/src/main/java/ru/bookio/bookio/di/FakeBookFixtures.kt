package ru.bookio.bookio.di

import java.util.UUID
import kotlin.time.Instant
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.BookSummary

internal fun defaultFakeBooks(): List<BookDetail> = listOf(
    fakeBook(
        number = 1,
        title = "Двенадцать стульев",
        authors = listOf("Илья Ильф", "Евгений Петров"),
        genres = listOf("Классика", "Сатира"),
        totalCopies = 3,
        isbn = "9780306406157",
        series = "Русская классика",
        description = "Роман о поисках двенадцати стульев.",
    ),
    fakeBook(
        number = 2,
        title = "Золотой телёнок",
        authors = listOf("Илья Ильф", "Евгений Петров"),
        genres = listOf("Сатира"),
        totalCopies = 2,
        acceptingReservations = false,
    ),
    fakeBook(
        number = 3,
        title = "Капитанская дочка",
        authors = listOf("Александр Пушкин"),
        genres = listOf("Классика"),
        totalCopies = 0,
    ),
    fakeBook(
        number = 4,
        title = "Приключения Шерлока Холмса",
        authors = listOf("Артур Конан Дойл"),
        genres = listOf("Детектив"),
        totalCopies = 1,
        isbn = "9780140439076",
        acceptingReservations = false,
        archivedAt = Instant.parse("2026-02-01T00:00:00Z"),
    ),
)

private fun fakeBook(
    number: Int,
    title: String,
    authors: List<String>,
    genres: List<String>,
    totalCopies: Int,
    acceptingReservations: Boolean = true,
    isbn: String? = null,
    series: String? = null,
    description: String? = null,
    archivedAt: Instant? = null,
): BookDetail {
    val createdAt = Instant.parse("2026-01-0${number}T00:00:00Z")
    return BookDetail(
        summary = BookSummary(
            id = UUID.fromString("30000000-0000-4000-8000-00000000000$number"),
            title = title,
            authors = authors,
            genres = genres,
            coverUrl = null,
            stock = BookStock(totalCopies),
            acceptingReservations = acceptingReservations,
        ),
        publisher = "Школьная библиотека",
        publicationYear = 2020,
        series = series,
        description = description,
        isbn = isbn,
        createdAt = createdAt,
        updatedAt = archivedAt ?: createdAt,
        archivedAt = archivedAt,
    )
}
