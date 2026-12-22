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
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CreateBook
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListGenres
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.Logout
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.domain.usecase.UpdateBook
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeBookRepository
import ru.bookio.bookio.fixtures.defaultFakeBooks

class FakeBookRepositoryTest {
    private val authRepository = FakeAuthRepository()
    private val bookRepository = FakeBookRepository(authRepository)

    @Test fun filtersByCoauthorAndAnySelectedGenreBeforePagination() = runBlocking {
        login("student")
        val genres = success(ListGenres(bookRepository)())
        assertEquals(listOf("Классика", "Сатира"), genres.items.map { it.name })
        val query = BookListQuery(
            search = "  пЕТрОв ",
            author = " евгений петров ",
            publisher = " школьная библиотека ",
            year = 2020,
            genreIds = genres.items.map { it.id }.toSet() + UUID(0, 1),
            limit = 1,
        )

        val first = success(ListBooks(bookRepository)(query))
        val second = success(ListBooks(bookRepository)(query.copy(offset = 1)))
        val beyond = success(ListBooks(bookRepository)(query.copy(offset = Int.MAX_VALUE)))
        assertEquals(listOf("Золотой телёнок", "Двенадцать стульев"), (first.items + second.items).map { it.title })
        assertEquals(listOf("Илья Ильф", "Евгений Петров"), second.items.single().authors)
        assertFalse(first.items.single().acceptingReservations)
        assertEquals(listOf(2, 2, 2), listOf(first.total, second.total, beyond.total))
        assertEquals(1, beyond.limit)
        assertEquals(Int.MAX_VALUE, beyond.offset)
        assertTrue(beyond.items.isEmpty())

        assertEquals(0, success(ListBooks(bookRepository)(query.copy(author = "Петров"))).total)
        assertEquals(0, success(ListBooks(bookRepository)(query.copy(year = 2021))).total)
        assertEquals(0, success(ListBooks(bookRepository)(query.copy(publisher = "Библиотека"))).total)
        assertEquals(0, success(ListBooks(bookRepository)(query.copy(search = "Петр%"))).total)
        assertEquals(0, success(ListBooks(bookRepository)(query.copy(genreIds = setOf(UUID(0, 1))))).total)
        assertEquals(3, success(ListBooks(bookRepository)(BookListQuery(search = "  "))).total)
        assertEquals(failure(BookError.InvalidData), ListBooks(bookRepository)(query.copy(limit = 101)))
        assertEquals(failure(BookError.InvalidData), ListBooks(bookRepository)(query.copy(offset = -1)))
        assertEquals(failure(BookError.InvalidData), ListBooks(bookRepository)(query.copy(year = 0)))
        assertEquals(failure(BookError.InvalidData), ListGenres(bookRepository)(0))
        val genrePage = success(ListGenres(bookRepository)(limit = 1, offset = 1))
        assertEquals(2, genrePage.total)
        assertEquals(genres.items.last(), genrePage.items.single())
    }

    @Test fun librarianReadsArchivesAndRestoresWithoutReopeningReservations() = runBlocking {
        login("librarian")
        val archiveQuery = BookListQuery(archived = true)
        val entry = success(ListBooks(bookRepository)(archiveQuery)).items.single()
        val archived = success(GetBook(bookRepository)(entry.id))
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
        assertEquals(failure(BookError.BookNotFound), UpdateBook(bookRepository)(entry.id, UpdateBookParams(title = Set("Новое название"))))

        login("student")
        assertEquals(failure(BookError.Forbidden), ListBooks(bookRepository)(archiveQuery))
        assertEquals(failure(BookError.BookNotFound), GetBook(bookRepository)(entry.id))
        assertEquals(failure(BookError.Forbidden), RestoreBook(bookRepository)(entry.id))

        login("librarian")
        val restored = success(RestoreBook(bookRepository)(entry.id))
        assertEquals(archived.copy(archivedAt = null, updatedAt = restored.updatedAt), restored)
        assertFalse(restored.summary.acceptingReservations)
        assertTrue(success(ListBooks(bookRepository)()).items.contains(entry))
        assertTrue(success(ListBooks(bookRepository)(archiveQuery)).items.isEmpty())
        assertEquals("Детектив", success(ListGenres(bookRepository)()).items.first().name)
        assertEquals(restored, success(RestoreBook(bookRepository)(entry.id)))

        val reopened = success(UpdateBook(bookRepository)(entry.id, UpdateBookParams(acceptingReservations = Set(true))))
        assertTrue(reopened.summary.acceptingReservations)
        assertEquals(reopened, success(RestoreBook(bookRepository)(entry.id)))
        success(ArchiveBook(bookRepository)(entry.id))
        val archivedAgain = success(GetBook(bookRepository)(entry.id))
        assertNotNull(archivedAgain.archivedAt)
        assertFalse(archivedAgain.summary.acceptingReservations)
        success(ArchiveBook(bookRepository)(entry.id))
        assertEquals(archivedAgain, success(GetBook(bookRepository)(entry.id)))
        assertEquals(failure(BookError.BookNotFound), ArchiveBook(bookRepository)(UUID(0, 0)))
    }

    @Test fun patchDistinguishesOmissionFromClearingAndPreservesAtomicity() = runBlocking {
        login("librarian")
        val entry = success(ListBooks(bookRepository)(BookListQuery(search = "Двенадцать"))).items.single()
        val before = success(GetBook(bookRepository)(entry.id))
        assertEquals(failure(BookError.InvalidData), UpdateBook(bookRepository)(entry.id, UpdateBookParams()))
        assertEquals(failure(BookError.InvalidData), UpdateBook(bookRepository)(entry.id, UpdateBookParams(authors = Set(listOf(" ")))))
        val archived = success(ListBooks(bookRepository)(BookListQuery(archived = true))).items.single()
        assertEquals(
            failure(BookError.IsbnAlreadyExists(archived.id, archived = true)),
            UpdateBook(bookRepository)(entry.id, UpdateBookParams(title = Set("Изменено"), isbn = Set("0-14-043907-2"))),
        )
        assertEquals(before, success(GetBook(bookRepository)(entry.id)))

        val updated = success(UpdateBook(bookRepository)(entry.id, UpdateBookParams(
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
        assertEquals(failure(BookError.IsbnAlreadyExists(entry.id, archived = false)), CreateBook(bookRepository)(params))
        val cleared = success(UpdateBook(bookRepository)(entry.id, UpdateBookParams(isbn = Set(null))))
        assertNull(cleared.isbn)
        val created = success(CreateBook(bookRepository)(params))
        assertEquals("Будущая книга", created.summary.title)
        assertEquals(listOf("Сатира"), created.summary.genres)
        assertEquals("9780306406157", created.isbn)
        assertEquals(created.summary, success(ListBooks(bookRepository)()).items.first())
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
        val id = committed.summary.id
        assertEquals(failure(BookError.BookHasActiveReservations), ArchiveBook(repository)(id))
        assertEquals(failure(BookError.StockBelowCommitted), UpdateBook(repository)(id, UpdateBookParams(totalCopies = Set(1))))
        assertEquals(committed, success(GetBook(repository)(id)))
        assertEquals(0, success(UpdateBook(repository)(id, UpdateBookParams(totalCopies = Set(2)))).summary.stock.availableCopies)
        repository.failNext()
        assertEquals(failure(BookError.TemporaryFailure), GetBook(repository)(id))
        assertEquals(id, success(GetBook(repository)(id)).summary.id)
    }

    @Test fun catalogUsesCurrentAuthSessionAndRejectsBothInactiveStudentStatuses() = runBlocking {
        assertEquals(failure(BookError.InvalidSession), ListBooks(bookRepository)())
        for (account in listOf("pending", "rejected")) {
            login(account)
            assertEquals(failure(BookError.AccountNotApproved), ListBooks(bookRepository)())
            assertEquals(failure(BookError.Forbidden), ListBooks(bookRepository)(BookListQuery(archived = true)))
        }
        login("student")
        assertEquals(3, success(ListBooks(bookRepository)()).total)
        Logout(authRepository)()
        assertEquals(failure(BookError.InvalidSession), ListGenres(bookRepository)())
    }

    private suspend fun login(account: String) {
        assertTrue(Login(authRepository)(LoginParams(account, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun failure(error: BookError) = BookResult.Failure(error)

    private fun <T> success(result: BookResult<T>): T = (result as BookResult.Success).value
}
