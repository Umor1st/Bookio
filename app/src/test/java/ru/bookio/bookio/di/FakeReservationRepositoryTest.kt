package ru.bookio.bookio.di

import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.domain.model.BookForReservation
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.LibrarianReservation
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.domain.model.ReservationPage
import ru.bookio.bookio.domain.model.ReservationStatus
import ru.bookio.bookio.domain.model.StudentBrief
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookChange.Set
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LibrarianReservationsQuery
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.domain.repository.ReservationResult
import ru.bookio.bookio.domain.repository.UpdateBookParams

class FakeReservationRepositoryTest {
    private val firstStudent = defaultFakeUsers().first { it.login == "student" }
    private val secondStudent = firstStudent.copy(id = "10000000-0000-4000-8000-000000000005", login = "another")
    private val auth = FakeAuthRepository(defaultFakeUsers() + secondStudent)
    private val dependencies = FakeCatalogDependencies(auth)
    private val reservations = dependencies.reservations
    private val catalog = dependencies.catalog
    private val books = defaultFakeBooks()
    private val available = books[0].summary
    private val paused = books[1].summary
    private val outOfStock = books[2].summary
    private val archived = books[3].summary

    @Test fun createsBothDurationsAndReturnsRoleSpecificDetails() = runBlocking {
        assertEquals(listOf(14, 28), LoanDuration.entries.map { it.days })
        login("student")
        val short = success(reservations.createReservation(params(available.id, LoanDuration.DAYS_14)))
        with(short.reservation) {
            assertEquals(LoanDuration.DAYS_14, requestedDurationDays)
            assertEquals(ReservationStatus.PROCESSING, status)
            assertEquals(available.id, bookId)
            assertEquals(
                BookForReservation(available.id, available.title, available.authors, available.coverUrl, false),
                book,
            )
            assertNull(approvedDurationDays)
            assertNull(approvedAt)
            assertNull(pickupDeadlineAt)
            assertNull(issuedAt)
            assertNull(dueAt)
            assertNull(closedAt)
            assertNull(closeReason)
            assertNull(rejectionReason)
        }
        assertFalse(short.isFavorite)
        assertFalse(short.hasMyReview)
        assertEquals(short, success(reservations.getReservation(short.reservation.id)))
        assertEquals(listOf(short), success(reservations.listMyReservations()).items)

        login("another")
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), reservations.getReservation(short.reservation.id))
        assertTrue(success(reservations.listMyReservations()).items.isEmpty())
        val long = success(reservations.createReservation(params(available.id, LoanDuration.DAYS_28)))
        assertEquals(LoanDuration.DAYS_28, long.reservation.requestedDurationDays)
        assertEquals(listOf(long), success(reservations.listMyReservations()).items)
        assertEquals(BookStock(3, reservedCopies = 2), (catalog.getBook(available.id) as BookResult.Success).value.summary.stock)

        login("librarian")
        val expected = LibrarianReservation(
            short.reservation,
            StudentBrief(UUID.fromString(firstStudent.id), "Петрова", "Анна", null, 9, "Б"),
        )
        assertEquals(expected, success(reservations.getReservation(short.reservation.id)))
        val query = LibrarianReservationsQuery(status = ReservationStatus.PROCESSING, limit = 1)
        val firstPage = success(reservations.listReservations(query))
        val secondPage = success(reservations.listReservations(query.copy(offset = 1)))
        assertEquals(2, firstPage.total)
        assertEquals(2, secondPage.total)
        val items = firstPage.items + secondPage.items
        assertEquals(items, success(reservations.listReservations()).items)
        assertTrue(expected in items)
        assertEquals(long.reservation, items.single { it.student.id == UUID.fromString(secondStudent.id) }.reservation)
        assertEquals(0, success(reservations.listReservations(query.copy(status = ReservationStatus.APPROVED))).total)
    }

    @Test fun readsCurrentBookInformationForBothRoles() = runBlocking {
        login("student")
        val created = success(reservations.createReservation(params(available.id)))
        login("librarian")
        val updated = catalog.updateBook(available.id, UpdateBookParams(title = Set("Новое название")))
        assertTrue(updated is BookResult.Success)
        val book = created.reservation.book.copy(title = "Новое название")
        assertEquals(book, success(reservations.listReservations()).items.single().reservation.book)
        login("student")
        assertEquals(book, success(reservations.getReservation(created.reservation.id)).reservation.book)
    }

    @Test fun handlesEmptyListsAndAccessRules() = runBlocking {
        assertEquals(failure(ReservationError.INVALID_SESSION), reservations.listMyReservations())
        login("pending")
        assertEquals(failure(ReservationError.ACCOUNT_NOT_APPROVED), reservations.createReservation(params(available.id)))
        login("student")
        assertEquals(ReservationPage<Nothing>(emptyList(), 0, 20, 0), success(reservations.listMyReservations()))
        assertEquals(failure(ReservationError.INVALID_DATA), reservations.listMyReservations(MyReservationsQuery(limit = 101)))
        assertEquals(failure(ReservationError.FORBIDDEN), reservations.listReservations())
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), reservations.getReservation(UUID(0, 1)))
        success(reservations.createReservation(params(available.id)))
        val history = MyReservationsQuery(ReservationGroup.COMPLETED, limit = 5, offset = 1)
        assertEquals(ReservationPage<Nothing>(emptyList(), 0, 5, 1), success(reservations.listMyReservations(history)))
        login("librarian")
        assertEquals(failure(ReservationError.FORBIDDEN), reservations.listMyReservations())
        assertEquals(failure(ReservationError.FORBIDDEN), reservations.createReservation(params(available.id)))
        assertEquals(failure(ReservationError.INVALID_DATA), reservations.listReservations(LibrarianReservationsQuery(offset = -1)))
    }

    @Test fun checksBookingConflictsInContractOrderAndKeepsStockConsistent() = runBlocking {
        login("librarian")
        assertTrue(catalog.updateBook(available.id, UpdateBookParams(totalCopies = Set(1))) is BookResult.Success)
        login("student")
        val results = List(2) { async { reservations.createReservation(params(available.id)) } }.awaitAll()
        assertEquals(1, results.count { it is ReservationResult.Success })
        assertEquals(1, results.count { it == failure(ReservationError.ACTIVE_RESERVATION_EXISTS) })
        assertEquals(failure(ReservationError.BOOK_NOT_ACCEPTING_RESERVATIONS), reservations.createReservation(params(paused.id)))
        assertEquals(failure(ReservationError.NO_AVAILABLE_COPIES), reservations.createReservation(params(outOfStock.id)))
        assertEquals(failure(ReservationError.BOOK_NOT_FOUND), reservations.createReservation(params(archived.id)))

        login("another")
        assertEquals(failure(ReservationError.NO_AVAILABLE_COPIES), reservations.createReservation(params(available.id)))
        assertEquals(BookStock(1, reservedCopies = 1), (catalog.getBook(available.id) as BookResult.Success).value.summary.stock)

        val overdue = FakeCatalogDependencies(auth, setOf(UUID.fromString(secondStudent.id))).reservations
        assertEquals(failure(ReservationError.OVERDUE_BLOCK), overdue.createReservation(params(paused.id)))
        assertEquals(failure(ReservationError.OVERDUE_BLOCK), overdue.createReservation(params(outOfStock.id)))
        assertEquals(failure(ReservationError.BOOK_NOT_FOUND), overdue.createReservation(params(archived.id)))
        assertTrue(success(overdue.listMyReservations()).items.isEmpty())
    }

    private suspend fun login(login: String) {
        assertTrue(auth.login(LoginParams(login, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun params(bookId: UUID, duration: LoanDuration = LoanDuration.DAYS_14) =
        CreateReservationParams(bookId, duration)

    private fun <T> success(result: ReservationResult<T>): T = (result as ReservationResult.Success).value

    private fun failure(error: ReservationError) = ReservationResult.Failure(error)
}
