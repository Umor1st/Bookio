package ru.bookio.bookio.di

import java.util.UUID
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant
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
import ru.bookio.bookio.domain.model.CloseReason
import ru.bookio.bookio.domain.model.LibrarianReservation
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.domain.model.ReservationPage
import ru.bookio.bookio.domain.model.ReservationStatus
import ru.bookio.bookio.domain.model.StudentBrief
import ru.bookio.bookio.domain.model.StudentReservation
import ru.bookio.bookio.domain.repository.ApproveReservationParams
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookChange.Set
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LibrarianReservationsQuery
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.RejectReservationParams
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.domain.repository.ReservationResult
import ru.bookio.bookio.domain.repository.UpdateBookParams

class FakeReservationRepositoryTest {
    private val firstStudent = defaultFakeUsers().first { it.login == "student" }
    private val secondStudent = firstStudent.copy(id = "10000000-0000-4000-8000-000000000005", login = "another")
    private val auth = FakeAuthRepository(defaultFakeUsers() + secondStudent)
    private var time = Instant.parse("2026-12-01T10:00:00Z")
    private val dependencies = FakeCatalogDependencies(auth, now = { time })
    private val reservations = dependencies.reservations
    private val decisions = dependencies.reservationDecisions
    private val circulation = dependencies.reservationCirculation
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

    @Test fun approvesEitherDurationAndReturnsTheUpdatedReservation() = runBlocking {
        for (duration in LoanDuration.entries) {
            login(if (duration == LoanDuration.DAYS_14) "student" else "another")
            val requested = LoanDuration.entries.single { it != duration }
            val created = success(reservations.createReservation(params(available.id, requested))).reservation
            login("librarian")
            val approval = ApproveReservationParams(created.id, duration)
            val approved = success(decisions.approveReservation(approval))
            assertEquals(
                created.copy(
                    status = ReservationStatus.APPROVED,
                    approvedDurationDays = duration,
                    approvedAt = time,
                    pickupDeadlineAt = time + 72.hours,
                ),
                approved.reservation,
            )
            assertEquals(approved, success(reservations.getReservation(created.id)))
            assertTrue(approved in success(reservations.listReservations()).items)
            assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), decisions.approveReservation(approval))
        }
        assertEquals(2, stock().reservedCopies)
    }

    @Test fun rejectsWithTrimmedOptionalReasonAndReleasesStock() = runBlocking {
        for ((input, expected) in listOf("  Нет экземпляра  " to "Нет экземпляра", null to null, " \t" to null)) {
            login("student")
            val created = success(reservations.createReservation(params(available.id))).reservation
            login("librarian")
            val tooLong = RejectReservationParams(created.id, "x".repeat(501))
            assertEquals(failure(ReservationError.INVALID_DATA), decisions.rejectReservation(tooLong))
            assertEquals(1, stock().reservedCopies)

            val rejection = if (input == null) RejectReservationParams(created.id) else RejectReservationParams(created.id, input)
            val rejected = success(decisions.rejectReservation(rejection))
            assertEquals(
                created.copy(status = ReservationStatus.REJECTED, closedAt = time, rejectionReason = expected),
                rejected.reservation,
            )
            assertEquals(rejected, success(reservations.getReservation(created.id)))
            assertTrue(success(reservations.listReservations()).items.isEmpty())
            assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), decisions.rejectReservation(rejection))
        }
        assertEquals(BookStock(3), stock())
    }

    @Test fun cancelsAsOwnerAndLibrarianPreservingApprovalFields() = runBlocking {
        login("student")
        val first = success(reservations.createReservation(params(available.id))).reservation
        val studentCancellation = success(decisions.cancelReservation(first.id))
        assertEquals(
            StudentReservation(first.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = time,
                closeReason = CloseReason.CANCELLED_BY_STUDENT,
            )),
            studentCancellation,
        )
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), decisions.cancelReservation(first.id))
        assertEquals(
            listOf(studentCancellation),
            success(reservations.listMyReservations(MyReservationsQuery(ReservationGroup.COMPLETED))).items,
        )

        val second = success(reservations.createReservation(params(available.id))).reservation
        login("librarian")
        val approved = success(decisions.approveReservation(ApproveReservationParams(second.id, LoanDuration.DAYS_28)))
        time = checkNotNull(approved.reservation.pickupDeadlineAt) - 1.nanoseconds
        val librarianCancellation = success(decisions.cancelReservation(second.id))
        assertEquals(
            approved.copy(reservation = approved.reservation.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = time,
                closeReason = CloseReason.CANCELLED_BY_LIBRARIAN,
            )),
            librarianCancellation,
        )
        assertEquals(BookStock(3), stock())
    }

    @Test fun expiresAtPickupDeadlineAndReturnsConflictOnEveryCancellationAttempt() = runBlocking {
        login("student")
        val id = success(reservations.createReservation(params(available.id))).reservation.id
        login("librarian")
        val approved = success(decisions.approveReservation(ApproveReservationParams(id, LoanDuration.DAYS_14)))
        time = checkNotNull(approved.reservation.pickupDeadlineAt)
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), decisions.cancelReservation(id))
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), decisions.cancelReservation(id))

        val expired = approved.reservation.copy(
            status = ReservationStatus.COMPLETED,
            closedAt = time,
            closeReason = CloseReason.PICKUP_EXPIRED,
        )
        assertEquals(approved.copy(reservation = expired), success(reservations.getReservation(id)))
        assertTrue(success(reservations.listReservations()).items.isEmpty())
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), decisions.rejectReservation(RejectReservationParams(id)))
        login("student")
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), decisions.cancelReservation(id))
        assertEquals(
            listOf(StudentReservation(expired)),
            success(reservations.listMyReservations(MyReservationsQuery(ReservationGroup.COMPLETED))).items,
        )
        assertEquals(BookStock(3), stock())
        assertTrue(reservations.createReservation(params(available.id)) is ReservationResult.Success)
    }

    @Test fun refreshesExpiredStockBeforeCatalogOperationsAndChecksDecisionAccess() = runBlocking {
        val approveMissing = ApproveReservationParams(UUID(0, 1), LoanDuration.DAYS_14)
        assertEquals(failure(ReservationError.INVALID_SESSION), decisions.approveReservation(approveMissing))
        login("pending")
        assertEquals(failure(ReservationError.ACCOUNT_NOT_APPROVED), decisions.cancelReservation(approveMissing.reservationId))
        login("student")
        val id = success(reservations.createReservation(params(available.id))).reservation.id
        val approve = approveMissing.copy(reservationId = id)
        assertEquals(failure(ReservationError.FORBIDDEN), decisions.approveReservation(approve))
        assertEquals(failure(ReservationError.FORBIDDEN), decisions.rejectReservation(RejectReservationParams(id)))
        login("another")
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), decisions.cancelReservation(id))
        login("librarian")
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), decisions.approveReservation(approveMissing))
        success(decisions.approveReservation(approve))
        time += 72.hours
        assertTrue(catalog.archiveBook(available.id) is BookResult.Success)
        val expired = success(reservations.getReservation(id)).reservation
        assertEquals(CloseReason.PICKUP_EXPIRED, expired.closeReason)
        assertTrue(expired.book.archived)
    }

    @Test fun issuesForApprovedDurationFromIssueTimeAndRejectsRepeatedIssue() = runBlocking {
        for (duration in LoanDuration.entries) {
            val student = if (duration == LoanDuration.DAYS_14) "student" else "another"
            val requested = LoanDuration.entries.single { it != duration }
            val approved = approveForCirculation(duration, student, requested)
            val id = approved.reservation.id
            time = checkNotNull(approved.reservation.pickupDeadlineAt) - 1.nanoseconds

            val issued = success(circulation.issueReservation(id))
            assertEquals(
                approved.copy(reservation = approved.reservation.copy(
                    status = ReservationStatus.ISSUED,
                    issuedAt = time,
                    dueAt = time + duration.days.days,
                )),
                issued,
            )
            assertEquals(issued, success(reservations.getReservation(id)))
            assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), circulation.issueReservation(id))
        }
        assertEquals(BookStock(3, borrowedCopies = 2), stock())
    }

    @Test fun completesReturnBeforeDueAtAndRejectsRepeatedReturn() = runBlocking {
        val approved = approveForCirculation(LoanDuration.DAYS_14)
        val id = approved.reservation.id
        val issued = success(circulation.issueReservation(id))
        time = checkNotNull(issued.reservation.dueAt) - 1.nanoseconds
        assertEquals(issued, success(reservations.getReservation(id)))

        val returned = success(circulation.completeReservation(id))
        assertEquals(
            issued.copy(reservation = issued.reservation.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = time,
                closeReason = CloseReason.RETURNED,
            )),
            returned,
        )
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), circulation.completeReservation(id))
        assertTrue(success(reservations.listReservations()).items.isEmpty())
        assertEquals(BookStock(3), stock())
        login("student")
        val history = success(reservations.listMyReservations(MyReservationsQuery(ReservationGroup.COMPLETED)))
        assertEquals(listOf(StudentReservation(returned.reservation)), history.items)
    }

    @Test fun showsOverdueAtDueAtAndUnblocksBookingsAfterReturn() = runBlocking {
        val approved = approveForCirculation(LoanDuration.DAYS_14)
        val id = approved.reservation.id
        val issued = success(circulation.issueReservation(id))
        time = checkNotNull(issued.reservation.dueAt)
        val overdue = issued.copy(reservation = issued.reservation.copy(status = ReservationStatus.OVERDUE))
        val overdueQuery = LibrarianReservationsQuery(status = ReservationStatus.OVERDUE)
        assertEquals(listOf(overdue), success(reservations.listReservations(overdueQuery)).items)
        assertEquals(overdue, success(reservations.getReservation(id)))
        assertEquals(BookStock(3, borrowedCopies = 1), stock())

        login("student")
        assertEquals(listOf(StudentReservation(overdue.reservation)), success(reservations.listMyReservations()).items)
        assertEquals(failure(ReservationError.OVERDUE_BLOCK), reservations.createReservation(params(available.id)))

        login("librarian")
        time += 1.hours
        val returned = success(circulation.completeReservation(id))
        assertEquals(
            overdue.copy(reservation = overdue.reservation.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = time,
                closeReason = CloseReason.RETURNED,
            )),
            returned,
        )
        assertTrue(success(reservations.listReservations(overdueQuery)).items.isEmpty())
        assertEquals(BookStock(3), stock())
        login("student")
        assertTrue(reservations.createReservation(params(available.id)) is ReservationResult.Success)
    }

    @Test fun refusesIssueAtPickupDeadlineAndOnSubsequentAttempts() = runBlocking {
        val approved = approveForCirculation(LoanDuration.DAYS_28)
        val id = approved.reservation.id
        val deadline = checkNotNull(approved.reservation.pickupDeadlineAt)
        time = deadline
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), circulation.issueReservation(id))
        time += 1.hours
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), circulation.issueReservation(id))
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), circulation.completeReservation(id))
        assertEquals(
            approved.copy(reservation = approved.reservation.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = deadline,
                closeReason = CloseReason.PICKUP_EXPIRED,
            )),
            success(reservations.getReservation(id)),
        )
        assertEquals(BookStock(3), stock())
    }

    @Test fun refusesIssueAndReturnForUnauthorizedOrMissingReservations() = runBlocking {
        val missing = UUID(0, 1)
        assertEquals(failure(ReservationError.INVALID_SESSION), circulation.issueReservation(missing))
        assertEquals(failure(ReservationError.INVALID_SESSION), circulation.completeReservation(missing))
        login("student")
        val id = success(reservations.createReservation(params(available.id))).reservation.id
        assertEquals(failure(ReservationError.FORBIDDEN), circulation.issueReservation(id))
        assertEquals(failure(ReservationError.FORBIDDEN), circulation.completeReservation(id))
        login("librarian")
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), circulation.issueReservation(missing))
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), circulation.completeReservation(missing))
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), circulation.issueReservation(id))
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), circulation.completeReservation(id))
        assertEquals(BookStock(3, reservedCopies = 1), stock())
    }

    private suspend fun approveForCirculation(
        duration: LoanDuration,
        student: String = "student",
        requested: LoanDuration = LoanDuration.DAYS_14,
    ): LibrarianReservation {
        login(student)
        val id = success(reservations.createReservation(params(available.id, requested))).reservation.id
        login("librarian")
        return success(decisions.approveReservation(ApproveReservationParams(id, duration)))
    }

    private suspend fun stock() = (catalog.getBook(available.id) as BookResult.Success).value.summary.stock

    private suspend fun login(login: String) {
        assertTrue(auth.login(LoginParams(login, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun params(bookId: UUID, duration: LoanDuration = LoanDuration.DAYS_14) =
        CreateReservationParams(bookId, duration)

    private fun <T> success(result: ReservationResult<T>): T = (result as ReservationResult.Success).value

    private fun failure(error: ReservationError) = ReservationResult.Failure(error)
}
