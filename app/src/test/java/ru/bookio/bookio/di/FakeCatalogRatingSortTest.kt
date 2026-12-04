package ru.bookio.bookio.di

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.BookSort
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.ReviewResult

class FakeCatalogRatingSortTest {
    private val auth = FakeAuthRepository()
    private val dependencies = FakeCatalogDependencies(auth)
    private val catalog = dependencies.catalog

    @Test fun switchesModesUsingRawRatingAndUuidTieBreaks() = runBlocking {
        login()
        val default = success(catalog.listBooks()).items
        assertEquals(
            listOf(
                "Капитанская дочка", "Золотой телёнок", "Двенадцать стульев",
                "Станция на холме", "Сад у реки", "Огни на берегу",
            ),
            default.map { it.title },
        )
        val (station, garden, lights) = default.drop(3)
        val unrated = default.take(3).reversed()
        assertTrue(unrated.all { it.averageRating == null && it.reviewCount == 0 })
        assertEquals(listOf(4.0, 4.0, 4.0), listOf(station, garden, lights).map { it.averageRating })

        val descending = success(catalog.listBooks(BookListQuery(sort = BookSort.RATING_DESC))).items
        val ascending = success(catalog.listBooks(BookListQuery(sort = BookSort.RATING_ASC))).items
        assertEquals(listOf(lights, garden, station) + unrated, descending)
        assertEquals(listOf(garden, station, lights) + unrated, ascending)
        assertEquals(default, success(catalog.listBooks(BookListQuery(sort = BookSort.DEFAULT))).items)

        val reviews = dependencies.reviews.listBookReviews(lights.id, limit = 100) as ReviewResult.Success
        assertEquals(25, lights.reviewCount)
        assertEquals(lights.reviewCount, reviews.value.total)
        assertEquals(101, reviews.value.items.sumOf { it.rating })
    }

    @Test fun combinesSearchAndGenreFiltersBeforeSortingAndPaging() = runBlocking {
        login()
        val genres = success(catalog.listGenres()).items.associate { it.name to it.id }
        val query = BookListQuery(
            search = "  соколова ",
            genreIds = setOf(genres.getValue("Классика"), genres.getValue("Фантастика")),
            sort = BookSort.RATING_DESC,
            limit = 1,
        )
        val first = success(catalog.listBooks(query))
        val second = success(catalog.listBooks(query.copy(offset = 1)))
        val ascendingFirst = success(catalog.listBooks(query.copy(sort = BookSort.RATING_ASC)))

        assertEquals(listOf(2, 2, 2), listOf(first.total, second.total, ascendingFirst.total))
        assertEquals("Огни на берегу", first.items.single().title)
        assertEquals("Сад у реки", second.items.single().title)
        assertEquals(second.items, ascendingFirst.items)
    }

    private suspend fun login() {
        assertTrue(auth.login(LoginParams("student", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun <T> success(result: BookResult<T>): T = (result as BookResult.Success).value
}
