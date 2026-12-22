package ru.bookio.bookio.data

import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.data.local.CatalogDatabase
import ru.bookio.bookio.data.local.RoomCatalogCache
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.Genre
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookSort

@RunWith(AndroidJUnit4::class)
class RoomCatalogCacheTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun diskReopenPreservesOrderPagesEmptyResultsAndExactKeys() = runBlocking {
        val name = "catalog-test-${UUID.randomUUID()}.db"
        val query = BookListQuery(
            search = "two", author = "Author", publisher = "Press", year = 2020,
            genreIds = linkedSetOf(GENRE_A.id, GENRE_B.id), sort = BookSort.RATING_ASC, limit = 2,
        )
        val secondQuery = query.copy(offset = 2)
        val emptyQuery = query.copy(search = "none")
        val firstPage = CatalogPage(listOf(BOOK_B, BOOK_A), 3, 2, 0)
        val secondPage = CatalogPage(listOf(BOOK_C), 3, 2, 2)
        val emptyPage = CatalogPage<BookSummary>(emptyList(), 0, 2, 0)
        try {
            open(name).useDatabase { db ->
                val cache = RoomCatalogCache(db, ORIGIN)
                cache.saveBooks(SCOPE, query, firstPage, null, NOW)
                assertNull(cache.books(SCOPE, query, NOW)?.value?.nextOffset)
                assertNull(cache.books(SCOPE, secondQuery, NOW))
                val sequence = cache.booksSequence(SCOPE, secondQuery, NOW)
                assertNotNull(sequence)
                cache.saveBooks(SCOPE, secondQuery, secondPage, sequence, NOW)
                cache.saveBooks(SCOPE, emptyQuery, emptyPage, null, NOW)

                cache.saveGenres(SCOPE, CatalogPage(listOf(GENRE_B), 2, 1, 0), null, NOW)
                cache.saveGenres(SCOPE, CatalogPage(listOf(GENRE_A), 2, 1, 1), cache.genresSequence(SCOPE, 1, NOW), NOW)
                cache.saveBook(SCOPE, card(BOOK_A), NOW)
            }

            open(name).useDatabase { db ->
                val cache = RoomCatalogCache(db, ORIGIN)
                val reordered = query.copy(genreIds = linkedSetOf(GENRE_B.id, GENRE_A.id))
                assertEquals(firstPage, cache.books(SCOPE, reordered, NOW)?.value?.page)
                assertEquals(2, cache.books(SCOPE, reordered, NOW)?.value?.nextOffset)
                assertEquals(NOW, cache.books(SCOPE, reordered, NOW)?.loadedAt)
                assertEquals(secondPage, cache.books(SCOPE, secondQuery, NOW)?.value?.page)
                assertEquals(emptyPage, cache.books(SCOPE, emptyQuery, NOW)?.value?.page)
                assertEquals(listOf(GENRE_B), cache.genres(SCOPE, 1, 0, NOW)?.value?.page?.items)
                assertEquals(1, cache.genres(SCOPE, 1, 0, NOW)?.value?.nextOffset)
                assertEquals(listOf(GENRE_A), cache.genres(SCOPE, 1, 1, NOW)?.value?.page?.items)
                assertEquals(BOOK_A.coverUrl, cache.book(SCOPE, BOOK_A.id, NOW)?.value?.summary?.coverUrl)

                for (other in listOf(
                    query.copy(search = "Two"), query.copy(author = null), query.copy(publisher = null),
                    query.copy(year = 2021), query.copy(genreIds = setOf(GENRE_A.id)),
                    query.copy(sort = BookSort.RATING_DESC), query.copy(archived = true),
                    query.copy(limit = 3), query.copy(offset = 1),
                )) assertNull(cache.books(SCOPE, other, NOW))
                assertNull(cache.genres(SCOPE, 2, 0, NOW))
                assertNull(cache.books(UUID.randomUUID(), query, NOW))
                assertNull(RoomCatalogCache(db, "https://other.example").books(SCOPE, query, NOW))
                assertNull(cache.books(SCOPE, query, NOW + 24.hours))
                assertNull(cache.book(SCOPE, BOOK_A.id, NOW + 24.hours))

                val nextTime = NOW + 1.seconds
                val oldSequence = cache.booksSequence(SCOPE, secondQuery, NOW)
                cache.saveBooks(SCOPE, query, firstPage, null, nextTime)
                cache.saveBooks(SCOPE, secondQuery, secondPage, oldSequence, nextTime)
                assertNull(cache.books(SCOPE, query, nextTime)?.value?.nextOffset)
                assertNull(cache.books(SCOPE, secondQuery, nextTime))
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun corruptAndArchivedRowsAreUnavailableAndMissingBookInvalidatesItsSequence() = runBlocking {
        Room.inMemoryDatabaseBuilder(context, CatalogDatabase::class.java).build().useDatabase { db ->
            val cache = RoomCatalogCache(db, ORIGIN)
            val query = BookListQuery(limit = 1)
            val secondQuery = query.copy(offset = 1)
            cache.saveBooks(SCOPE, query, CatalogPage(listOf(BOOK_A), 2, 1, 0), null, NOW)
            val sequence = cache.booksSequence(SCOPE, secondQuery, NOW)
            cache.saveBooks(SCOPE, secondQuery, CatalogPage(listOf(BOOK_B), 2, 1, 1), sequence, NOW)
            cache.saveBook(SCOPE, card(BOOK_B), NOW)
            cache.saveBook(SCOPE, card(BOOK_C).copy(archivedAt = NOW), NOW)
            assertNull(cache.book(SCOPE, BOOK_C.id, NOW))

            val raw = db.snapshots().rows(ORIGIN, SCOPE.toString(), "card", BOOK_B.id.toString()).single()
            assertFalse(raw.payload.contains("isFavorite"))
            assertFalse(raw.payload.contains("canReview"))
            assertFalse(raw.payload.contains("myReview"))
            db.snapshots().put(raw.copy(payload = "{truncated"))
            assertNull(cache.book(SCOPE, BOOK_B.id, NOW))

            cache.invalidate(BOOK_B.id, allPages = false, genres = true)
            assertNull(cache.books(SCOPE, query, NOW))
            assertNull(cache.books(SCOPE, secondQuery, NOW))
            assertNull(cache.book(SCOPE, BOOK_B.id, NOW))
        }
    }

    @Test fun failedFirstPageWriteRollsBackReplacementAndPreservesPreviousChain() = runBlocking {
        Room.inMemoryDatabaseBuilder(context, CatalogDatabase::class.java).build().useDatabase { db ->
            val cache = RoomCatalogCache(db, ORIGIN)
            val query = BookListQuery(limit = 1)
            val secondQuery = query.copy(offset = 1)
            val first = CatalogPage(listOf(BOOK_A), 2, 1, 0)
            val second = CatalogPage(listOf(BOOK_B), 2, 1, 1)
            cache.saveBooks(SCOPE, query, first, null, NOW)
            cache.saveBooks(SCOPE, secondQuery, second, cache.booksSequence(SCOPE, secondQuery, NOW), NOW)

            db.openHelper.writableDatabase.execSQL("""
                CREATE TRIGGER reject_snapshot BEFORE INSERT ON catalog_snapshots
                BEGIN SELECT RAISE(ABORT, 'snapshot write failed'); END
            """.trimIndent())
            val failedWrite = runCatching {
                cache.saveBooks(SCOPE, query, CatalogPage(listOf(BOOK_C), 1, 1, 0), null, NOW + 1.seconds)
            }
            assertTrue(failedWrite.exceptionOrNull() is SQLiteException)
            assertEquals(first, cache.books(SCOPE, query, NOW)?.value?.page)
            assertEquals(1, cache.books(SCOPE, query, NOW)?.value?.nextOffset)
            assertEquals(second, cache.books(SCOPE, secondQuery, NOW)?.value?.page)
        }
    }

    private fun open(name: String) = Room.databaseBuilder(context, CatalogDatabase::class.java, name).build()

    private suspend inline fun CatalogDatabase.useDatabase(block: (CatalogDatabase) -> Unit) {
        try {
            block(this)
        } finally {
            close()
        }
    }

    private fun card(summary: BookSummary) =
        BookDetail(summary, "Press", 2020, null, "Description", null, NOW, NOW, isFavorite = true, canReview = true)

    private companion object {
        const val ORIGIN = "https://catalog.example"
        val NOW = Instant.parse("2026-12-22T12:00:00Z")
        val SCOPE: UUID = UUID.randomUUID()
        val GENRE_A = Genre(UUID.randomUUID(), "A")
        val GENRE_B = Genre(UUID.randomUUID(), "B")
        val BOOK_A = BookSummary(UUID.randomUUID(), "A", listOf("Author"), listOf("A"), "https://cdn.example/a", BookStock(2), true)
        val BOOK_B = BOOK_A.copy(id = UUID.randomUUID(), title = "B")
        val BOOK_C = BOOK_A.copy(id = UUID.randomUUID(), title = "C")
    }
}
