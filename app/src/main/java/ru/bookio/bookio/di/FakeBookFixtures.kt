package ru.bookio.bookio.di

import java.util.UUID
import kotlin.time.Instant
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookReview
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

internal fun ratingSortFakeBooks(): List<BookDetail> = listOf(
    fakeBook(
        number = 7,
        title = "Станция на холме",
        authors = listOf("Анна Соколова"),
        genres = listOf("Сатира"),
        totalCopies = 2,
        createdAt = Instant.parse("2025-12-02T00:00:00Z"),
    ),
    fakeBook(
        number = 6,
        title = "Огни на берегу",
        authors = listOf("Анна Соколова"),
        genres = listOf("Классика", "Фантастика"),
        totalCopies = 2,
        createdAt = Instant.parse("2025-12-01T00:00:00Z"),
    ),
    fakeBook(
        number = 5,
        title = "Сад у реки",
        authors = listOf("Анна Соколова"),
        genres = listOf("Классика"),
        totalCopies = 2,
        createdAt = Instant.parse("2025-12-01T00:00:00Z"),
    ),
)

internal fun ratingSortFakeReviews(): List<BookReview> =
    fakeReviews(5, listOf(3, 5)) +
        fakeReviews(6, List(24) { 4 } + 5) +
        fakeReviews(7, listOf(4))

private fun fakeReviews(bookNumber: Int, ratings: List<Int>): List<BookReview> {
    val time = Instant.parse("2026-02-01T00:00:00Z")
    return ratings.mapIndexed { index, rating ->
        BookReview(
            id = UUID(bookNumber.toLong(), index.toLong()),
            author = "Читатель ${index + 1}",
            bookId = fakeBookId(bookNumber),
            rating = rating,
            text = "Рецензия на книгу.",
            createdAt = time,
            updatedAt = time,
        )
    }
}

private fun fakeBookId(number: Int): UUID = UUID.fromString("30000000-0000-4000-8000-00000000000$number")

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
    createdAt: Instant = Instant.parse("2026-01-0${number}T00:00:00Z"),
): BookDetail {
    return BookDetail(
        summary = BookSummary(
            id = fakeBookId(number),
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
