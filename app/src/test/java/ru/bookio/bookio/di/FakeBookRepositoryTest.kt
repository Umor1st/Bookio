package ru.bookio.bookio.di

import java.util.UUID
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookChange.Set
import ru.bookio.bookio.domain.repository.BookError
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.CreateBookParams
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.UpdateBookParams

class FakeBookRepositoryTest {
    private val authRepository = FakeAuthRepository()
    private val auth = AuthDependencies(authRepository)
    private val catalog = CatalogDependencies.fake(authRepository)

    @Test fun filtersByCoauthorAndAnySelectedGenreBeforePagination() = runBlocking {
        login("student")
        val genres = success(catalog.listGenres())
        assertEquals(listOf("Классика", "Сатира"), genres.items.map { it.name })
        val query = BookListQuery(
            search = "  пЕТрОв ",
            author = " евгений петров ",
            publisher = " школьная библиотека ",
            year = 2020,
            genreIds = genres.items.map { it.id }.toSet() + UUID(0, 1),
            limit = 1,
        )

        val first = success(catalog.listBooks(query))
        val second = success(catalog.listBooks(query.copy(offset = 1)))
        val beyond = success(catalog.listBooks(query.copy(offset = Int.MAX_VALUE)))
        assertEquals(listOf("Золотой телёнок", "Двенадцать стульев"), (first.items + second.items).map { it.title })
        assertEquals(listOf("Илья Ильф", "Евгений Петров"), second.items.single().authors)
        assertFalse(first.items.single().acceptingReservations)
        assertEquals(listOf(2, 2, 2), listOf(first.total, second.total, beyond.total))
        assertEquals(1, beyond.limit)
        assertEquals(Int.MAX_VALUE, beyond.offset)
        assertTrue(beyond.items.isEmpty())

        assertEquals(0, success(catalog.listBooks(query.copy(author = "Петров"))).total)
        assertEquals(0, success(catalog.listBooks(query.copy(year = 2021))).total)
        assertEquals(0, success(catalog.listBooks(query.copy(publisher = "Библиотека"))).total)
        assertEquals(0, success(catalog.listBooks(query.copy(search = "Петр%"))).total)
        assertEquals(0, success(catalog.listBooks(query.copy(genreIds = setOf(UUID(0, 1))))).total)
        assertEquals(3, success(catalog.listBooks(BookListQuery(search = "  "))).total)
        assertEquals(failure(BookError.InvalidData), catalog.listBooks(query.copy(limit = 101)))
        assertEquals(failure(BookError.InvalidData), catalog.listBooks(query.copy(offset = -1)))
        assertEquals(failure(BookError.InvalidData), catalog.listBooks(query.copy(year = 0)))
        assertEquals(failure(BookError.InvalidData), catalog.listGenres(0))
        val genrePage = success(catalog.listGenres(limit = 1, offset = 1))
        assertEquals(2, genrePage.total)
        assertEquals(genres.items.last(), genrePage.items.single())
    }

    @Test fun librarianReadsArchivesAndRestoresWithoutReopeningReservations() = runBlocking {
        login("librarian")
        val archiveQuery = BookListQuery(archived = true)
        val entry = success(catalog.listBooks(archiveQuery)).items.single()
        val archived = success(catalog.getBook(entry.id))
        assertNotNull(archived.archivedAt)
        assertFalse(archived.summary.acceptingReservations)
        assertEquals(0, archived.summary.stock.reservedCopies)
        assertEquals(0, archived.summary.stock.borrowedCopies)
        assertEquals(archived.summary.stock.totalCopies, archived.summary.stock.availableCopies)
        assertNull(archived.summary.averageRating)
        assertEquals(0, archived.summary.reviewCount)
        assertFalse(archived.isFavorite)
        assertFalse(archived.canReview)
        assertNull(archived.myReview)
        assertEquals(failure(BookError.BookNotFound), catalog.updateBook(entry.id, UpdateBookParams(title = Set("Новое название"))))

        login("student")
        assertEquals(failure(BookError.Forbidden), catalog.listBooks(archiveQuery))
        assertEquals(failure(BookError.BookNotFound), catalog.getBook(entry.id))
        assertEquals(failure(BookError.Forbidden), catalog.restoreBook(entry.id))

        login("librarian")
        val restored = success(catalog.restoreBook(entry.id))
        assertEquals(archived.copy(archivedAt = null, updatedAt = restored.updatedAt), restored)
        assertFalse(restored.summary.acceptingReservations)
        assertTrue(success(catalog.listBooks()).items.contains(entry))
        assertTrue(success(catalog.listBooks(archiveQuery)).items.isEmpty())
        assertEquals("Детектив", success(catalog.listGenres()).items.first().name)
        assertEquals(restored, success(catalog.restoreBook(entry.id)))

        val reopened = success(catalog.updateBook(entry.id, UpdateBookParams(acceptingReservations = Set(true))))
        assertTrue(reopened.summary.acceptingReservations)
        assertEquals(reopened, success(catalog.restoreBook(entry.id)))
        success(catalog.archiveBook(entry.id))
        val archivedAgain = success(catalog.getBook(entry.id))
        assertNotNull(archivedAgain.archivedAt)
        assertFalse(archivedAgain.summary.acceptingReservations)
        success(catalog.archiveBook(entry.id))
        assertEquals(archivedAgain, success(catalog.getBook(entry.id)))
        assertEquals(failure(BookError.BookNotFound), catalog.archiveBook(UUID(0, 0)))
    }

    @Test fun patchDistinguishesOmissionFromClearingAndPreservesAtomicity() = runBlocking {
        login("librarian")
        val entry = success(catalog.listBooks(BookListQuery(search = "Двенадцать"))).items.single()
        val before = success(catalog.getBook(entry.id))
        assertEquals(failure(BookError.InvalidData), catalog.updateBook(entry.id, UpdateBookParams()))
        assertEquals(failure(BookError.InvalidData), catalog.updateBook(entry.id, UpdateBookParams(authors = Set(listOf(" ")))))
        val archived = success(catalog.listBooks(BookListQuery(archived = true))).items.single()
        assertEquals(
            failure(BookError.IsbnAlreadyExists(archived.id, archived = true)),
            catalog.updateBook(entry.id, UpdateBookParams(title = Set("Изменено"), isbn = Set("0-14-043907-2"))),
        )
        assertEquals(before, success(catalog.getBook(entry.id)))

        val updated = success(catalog.updateBook(entry.id, UpdateBookParams(
            authors = Set(listOf(" Новый Автор ", "новый автор", "Соавтор")),
            genres = Set(listOf("сатира", "Приключения", " приключения ")),
            series = Set(null),
            description = Set("  "),
            totalCopies = Set(0),
            acceptingReservations = Set(false),
        )))
        assertEquals(before.isbn, updated.isbn)
        assertEquals(before.publisher, updated.publisher)
        assertNull(updated.series)
        assertNull(updated.description)
        assertEquals(listOf("Новый Автор", "Соавтор"), updated.summary.authors)
        assertEquals(listOf("Приключения", "Сатира"), updated.summary.genres)
        assertEquals(0, updated.summary.stock.availableCopies)
        assertFalse(updated.summary.acceptingReservations)

        val params = CreateBookParams(
            title = " Будущая книга ", authors = listOf("Автор"), genres = listOf(" САТИРА "),
            publisher = "Издательство", publicationYear = 2026, totalCopies = 1,
            acceptingReservations = true, isbn = "0-306-40615-2",
        )
        assertEquals(failure(BookError.IsbnAlreadyExists(entry.id, archived = false)), catalog.createBook(params))
        val cleared = success(catalog.updateBook(entry.id, UpdateBookParams(isbn = Set(null))))
        assertNull(cleared.isbn)
        val created = success(catalog.createBook(params))
        assertEquals("Будущая книга", created.summary.title)
        assertEquals(listOf("Сатира"), created.summary.genres)
        assertEquals("9780306406157", created.isbn)
        assertEquals(created.summary, success(catalog.listBooks()).items.first())
    }

    @Test fun existingCommitmentsBlockArchiveAndStockReduction() = runBlocking {
        login("librarian")
        val initial = defaultFakeBooks().first()
        val committed = initial.copy(summary = initial.summary.copy(
            stock = initial.summary.stock.copy(reservedCopies = 1, borrowedCopies = 1, availableCopies = 1),
        ))
        val repository = FakeBookRepository(authRepository, listOf(committed)) {
            Instant.parse("2026-02-02T00:00:00Z")
        }
        val catalog = CatalogDependencies(repository)
        val id = committed.summary.id
        assertEquals(failure(BookError.BookHasActiveReservations), catalog.archiveBook(id))
        assertEquals(failure(BookError.StockBelowCommitted), catalog.updateBook(id, UpdateBookParams(totalCopies = Set(1))))
        assertEquals(committed, success(catalog.getBook(id)))
        assertEquals(0, success(catalog.updateBook(id, UpdateBookParams(totalCopies = Set(2)))).summary.stock.availableCopies)
        repository.failNext()
        assertEquals(failure(BookError.TemporaryFailure), catalog.getBook(id))
        assertEquals(id, success(catalog.getBook(id)).summary.id)
    }

    @Test fun catalogUsesCurrentAuthSessionAndRejectsBothInactiveStudentStatuses() = runBlocking {
        assertEquals(failure(BookError.InvalidSession), catalog.listBooks())
        for (account in listOf("pending", "rejected")) {
            login(account)
            assertEquals(failure(BookError.AccountNotApproved), catalog.listBooks())
            assertEquals(failure(BookError.Forbidden), catalog.listBooks(BookListQuery(archived = true)))
        }
        login("student")
        assertEquals(3, success(catalog.listBooks()).total)
        auth.logout()
        assertEquals(failure(BookError.InvalidSession), catalog.listGenres())
    }

    private suspend fun login(account: String) {
        assertTrue(auth.login(LoginParams(account, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun failure(error: BookError) = BookResult.Failure(error)

    private fun <T> success(result: BookResult<T>): T = (result as BookResult.Success).value
}
