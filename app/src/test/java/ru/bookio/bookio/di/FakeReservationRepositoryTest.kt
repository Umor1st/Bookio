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
import ru.bookio.bookio.domain.usecase.ApproveReservation
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CancelReservation
import ru.bookio.bookio.domain.usecase.CompleteReservation
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.GetReservation
import ru.bookio.bookio.domain.usecase.IssueReservation
import ru.bookio.bookio.domain.usecase.ListMyReservations
import ru.bookio.bookio.domain.usecase.ListReservations
import ru.bookio.bookio.domain.usecase.RejectReservation
import ru.bookio.bookio.domain.usecase.UpdateBook
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.fixtures.defaultFakeBooks
import ru.bookio.bookio.fixtures.defaultFakeUsers

class FakeReservationRepositoryTest {
    private val firstStudent = defaultFakeUsers().first { it.login == "student" }
    private val secondStudent = firstStudent.copy(id = "10000000-0000-4000-8000-000000000005", login = "another")
    private val auth = FakeAuthRepository(defaultFakeUsers() + secondStudent)
    private var time = Instant.parse("2026-12-01T10:00:00Z")
    private val fixture = FakeCatalogFixture(auth, now = { time })
    private val reservationRepository = fixture.reservationRepository
    private val bookRepository = fixture.bookRepository
    private val books = defaultFakeBooks()
    private val available = books[0].summary
    private val paused = books[1].summary
    private val outOfStock = books[2].summary
    private val archived = books[3].summary

    @Test fun createsBothDurationsAndReturnsRoleSpecificDetails() = runBlocking {
        assertEquals(listOf(14, 28), LoanDuration.entries.map { it.days })
        login("student")
        val short = success(CreateReservation(reservationRepository)(params(available.id, LoanDuration.DAYS_14)))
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
        assertEquals(short, success(GetReservation(reservationRepository)(short.reservation.id)))
        assertEquals(listOf(short), success(ListMyReservations(reservationRepository)()).items)

        login("another")
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), GetReservation(reservationRepository)(short.reservation.id))
        assertTrue(success(ListMyReservations(reservationRepository)()).items.isEmpty())
        val long = success(CreateReservation(reservationRepository)(params(available.id, LoanDuration.DAYS_28)))
        assertEquals(LoanDuration.DAYS_28, long.reservation.requestedDurationDays)
        assertEquals(listOf(long), success(ListMyReservations(reservationRepository)()).items)
        assertEquals(BookStock(3, reservedCopies = 2), (GetBook(bookRepository)(available.id) as BookResult.Success).value.summary.stock)

        login("librarian")
        val expected = LibrarianReservation(
            short.reservation,
            StudentBrief(UUID.fromString(firstStudent.id), "Петрова", "Анна", null, 9, "Б"),
        )
        assertEquals(expected, success(GetReservation(reservationRepository)(short.reservation.id)))
        val query = LibrarianReservationsQuery(status = ReservationStatus.PROCESSING, limit = 1)
        val firstPage = success(ListReservations(reservationRepository)(query))
        val secondPage = success(ListReservations(reservationRepository)(query.copy(offset = 1)))
        assertEquals(2, firstPage.total)
        assertEquals(2, secondPage.total)
        val items = firstPage.items + secondPage.items
        assertEquals(items, success(ListReservations(reservationRepository)()).items)
        assertTrue(expected in items)
        assertEquals(long.reservation, items.single { it.student.id == UUID.fromString(secondStudent.id) }.reservation)
        assertEquals(0, success(ListReservations(reservationRepository)(query.copy(status = ReservationStatus.APPROVED))).total)
    }

    @Test fun readsCurrentBookInformationForBothRoles() = runBlocking {
        login("student")
        val created = success(CreateReservation(reservationRepository)(params(available.id)))
        login("librarian")
        val updated = UpdateBook(bookRepository)(available.id, UpdateBookParams(title = Set("Новое название")))
        assertTrue(updated is BookResult.Success)
        val book = created.reservation.book.copy(title = "Новое название")
        assertEquals(book, success(ListReservations(reservationRepository)()).items.single().reservation.book)
        login("student")
        assertEquals(book, success(GetReservation(reservationRepository)(created.reservation.id)).reservation.book)
    }

    @Test fun handlesEmptyListsAndAccessRules() = runBlocking {
        assertEquals(failure(ReservationError.INVALID_SESSION), ListMyReservations(reservationRepository)())
        login("pending")
        assertEquals(failure(ReservationError.ACCOUNT_NOT_APPROVED), CreateReservation(reservationRepository)(params(available.id)))
        login("student")
        assertEquals(ReservationPage<Nothing>(emptyList(), 0, 20, 0), success(ListMyReservations(reservationRepository)()))
        assertEquals(failure(ReservationError.INVALID_DATA), ListMyReservations(reservationRepository)(MyReservationsQuery(limit = 101)))
        assertEquals(failure(ReservationError.FORBIDDEN), ListReservations(reservationRepository)())
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), GetReservation(reservationRepository)(UUID(0, 1)))
        success(CreateReservation(reservationRepository)(params(available.id)))
        val history = MyReservationsQuery(ReservationGroup.COMPLETED, limit = 5, offset = 1)
        assertEquals(ReservationPage<Nothing>(emptyList(), 0, 5, 1), success(ListMyReservations(reservationRepository)(history)))
        login("librarian")
        assertEquals(failure(ReservationError.FORBIDDEN), ListMyReservations(reservationRepository)())
        assertEquals(failure(ReservationError.FORBIDDEN), CreateReservation(reservationRepository)(params(available.id)))
        assertEquals(failure(ReservationError.INVALID_DATA), ListReservations(reservationRepository)(LibrarianReservationsQuery(offset = -1)))
    }

    @Test fun checksBookingConflictsInContractOrderAndKeepsStockConsistent() = runBlocking {
        login("librarian")
        assertTrue(UpdateBook(bookRepository)(available.id, UpdateBookParams(totalCopies = Set(1))) is BookResult.Success)
        login("student")
        val results = List(2) { async { CreateReservation(reservationRepository)(params(available.id)) } }.awaitAll()
        assertEquals(1, results.count { it is ReservationResult.Success })
        assertEquals(1, results.count { it == failure(ReservationError.ACTIVE_RESERVATION_EXISTS) })
        assertEquals(failure(ReservationError.BOOK_NOT_ACCEPTING_RESERVATIONS), CreateReservation(reservationRepository)(params(paused.id)))
        assertEquals(failure(ReservationError.NO_AVAILABLE_COPIES), CreateReservation(reservationRepository)(params(outOfStock.id)))
        assertEquals(failure(ReservationError.BOOK_NOT_FOUND), CreateReservation(reservationRepository)(params(archived.id)))

        login("another")
        assertEquals(failure(ReservationError.NO_AVAILABLE_COPIES), CreateReservation(reservationRepository)(params(available.id)))
        assertEquals(BookStock(1, reservedCopies = 1), (GetBook(bookRepository)(available.id) as BookResult.Success).value.summary.stock)

        val overdue = FakeCatalogFixture(auth, setOf(UUID.fromString(secondStudent.id))).reservationRepository
        assertEquals(failure(ReservationError.OVERDUE_BLOCK), CreateReservation(overdue)(params(paused.id)))
        assertEquals(failure(ReservationError.OVERDUE_BLOCK), CreateReservation(overdue)(params(outOfStock.id)))
        assertEquals(failure(ReservationError.BOOK_NOT_FOUND), CreateReservation(overdue)(params(archived.id)))
        assertTrue(success(ListMyReservations(overdue)()).items.isEmpty())
    }

    @Test fun approvesEitherDurationAndReturnsTheUpdatedReservation() = runBlocking {
        for (duration in LoanDuration.entries) {
            login(if (duration == LoanDuration.DAYS_14) "student" else "another")
            val requested = LoanDuration.entries.single { it != duration }
            val created = success(CreateReservation(reservationRepository)(params(available.id, requested))).reservation
            login("librarian")
            val approval = ApproveReservationParams(created.id, duration)
            val approved = success(ApproveReservation(reservationRepository)(approval))
            assertEquals(
                created.copy(
                    status = ReservationStatus.APPROVED,
                    approvedDurationDays = duration,
                    approvedAt = time,
                    pickupDeadlineAt = time + 72.hours,
                ),
                approved.reservation,
            )
            assertEquals(approved, success(GetReservation(reservationRepository)(created.id)))
            assertTrue(approved in success(ListReservations(reservationRepository)()).items)
            assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), ApproveReservation(reservationRepository)(approval))
        }
        assertEquals(2, stock().reservedCopies)
    }

    @Test fun rejectsWithTrimmedOptionalReasonAndReleasesStock() = runBlocking {
        for ((input, expected) in listOf("  Нет экземпляра  " to "Нет экземпляра", null to null, " \t" to null)) {
            login("student")
            val created = success(CreateReservation(reservationRepository)(params(available.id))).reservation
            login("librarian")
            val tooLong = RejectReservationParams(created.id, "x".repeat(501))
            assertEquals(failure(ReservationError.INVALID_DATA), RejectReservation(reservationRepository)(tooLong))
            assertEquals(1, stock().reservedCopies)

            val rejection = if (input == null) RejectReservationParams(created.id) else RejectReservationParams(created.id, input)
            val rejected = success(RejectReservation(reservationRepository)(rejection))
            assertEquals(
                created.copy(status = ReservationStatus.REJECTED, closedAt = time, rejectionReason = expected),
                rejected.reservation,
            )
            assertEquals(rejected, success(GetReservation(reservationRepository)(created.id)))
            assertTrue(success(ListReservations(reservationRepository)()).items.isEmpty())
            assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), RejectReservation(reservationRepository)(rejection))
        }
        assertEquals(BookStock(3), stock())
    }

    @Test fun cancelsAsOwnerAndLibrarianPreservingApprovalFields() = runBlocking {
        login("student")
        val first = success(CreateReservation(reservationRepository)(params(available.id))).reservation
        val studentCancellation = success(CancelReservation(reservationRepository)(first.id))
        assertEquals(
            StudentReservation(first.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = time,
                closeReason = CloseReason.CANCELLED_BY_STUDENT,
            )),
            studentCancellation,
        )
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), CancelReservation(reservationRepository)(first.id))
        assertEquals(
            listOf(studentCancellation),
            success(ListMyReservations(reservationRepository)(MyReservationsQuery(ReservationGroup.COMPLETED))).items,
        )

        val second = success(CreateReservation(reservationRepository)(params(available.id))).reservation
        login("librarian")
        val approved = success(ApproveReservation(reservationRepository)(ApproveReservationParams(second.id, LoanDuration.DAYS_28)))
        time = checkNotNull(approved.reservation.pickupDeadlineAt) - 1.nanoseconds
        val librarianCancellation = success(CancelReservation(reservationRepository)(second.id))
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
        val id = success(CreateReservation(reservationRepository)(params(available.id))).reservation.id
        login("librarian")
        val approved = success(ApproveReservation(reservationRepository)(ApproveReservationParams(id, LoanDuration.DAYS_14)))
        time = checkNotNull(approved.reservation.pickupDeadlineAt)
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), CancelReservation(reservationRepository)(id))
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), CancelReservation(reservationRepository)(id))

        val expired = approved.reservation.copy(
            status = ReservationStatus.COMPLETED,
            closedAt = time,
            closeReason = CloseReason.PICKUP_EXPIRED,
        )
        assertEquals(approved.copy(reservation = expired), success(GetReservation(reservationRepository)(id)))
        assertTrue(success(ListReservations(reservationRepository)()).items.isEmpty())
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), RejectReservation(reservationRepository)(RejectReservationParams(id)))
        login("student")
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), CancelReservation(reservationRepository)(id))
        assertEquals(
            listOf(StudentReservation(expired)),
            success(ListMyReservations(reservationRepository)(MyReservationsQuery(ReservationGroup.COMPLETED))).items,
        )
        assertEquals(BookStock(3), stock())
        assertTrue(CreateReservation(reservationRepository)(params(available.id)) is ReservationResult.Success)
    }

    @Test fun refreshesExpiredStockBeforeCatalogOperationsAndChecksDecisionAccess() = runBlocking {
        val approveMissing = ApproveReservationParams(UUID(0, 1), LoanDuration.DAYS_14)
        assertEquals(failure(ReservationError.INVALID_SESSION), ApproveReservation(reservationRepository)(approveMissing))
        login("pending")
        assertEquals(failure(ReservationError.ACCOUNT_NOT_APPROVED), CancelReservation(reservationRepository)(approveMissing.reservationId))
        login("student")
        val id = success(CreateReservation(reservationRepository)(params(available.id))).reservation.id
        val approve = approveMissing.copy(reservationId = id)
        assertEquals(failure(ReservationError.FORBIDDEN), ApproveReservation(reservationRepository)(approve))
        assertEquals(failure(ReservationError.FORBIDDEN), RejectReservation(reservationRepository)(RejectReservationParams(id)))
        login("another")
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), CancelReservation(reservationRepository)(id))
        login("librarian")
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), ApproveReservation(reservationRepository)(approveMissing))
        success(ApproveReservation(reservationRepository)(approve))
        time += 72.hours
        assertTrue(ArchiveBook(bookRepository)(available.id) is BookResult.Success)
        val expired = success(GetReservation(reservationRepository)(id)).reservation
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

            val issued = success(IssueReservation(reservationRepository)(id))
            assertEquals(
                approved.copy(reservation = approved.reservation.copy(
                    status = ReservationStatus.ISSUED,
                    issuedAt = time,
                    dueAt = time + duration.days.days,
                )),
                issued,
            )
            assertEquals(issued, success(GetReservation(reservationRepository)(id)))
            assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), IssueReservation(reservationRepository)(id))
        }
        assertEquals(BookStock(3, borrowedCopies = 2), stock())
    }

    @Test fun completesReturnBeforeDueAtAndRejectsRepeatedReturn() = runBlocking {
        val approved = approveForCirculation(LoanDuration.DAYS_14)
        val id = approved.reservation.id
        val issued = success(IssueReservation(reservationRepository)(id))
        time = checkNotNull(issued.reservation.dueAt) - 1.nanoseconds
        assertEquals(issued, success(GetReservation(reservationRepository)(id)))

        val returned = success(CompleteReservation(reservationRepository)(id))
        assertEquals(
            issued.copy(reservation = issued.reservation.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = time,
                closeReason = CloseReason.RETURNED,
            )),
            returned,
        )
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), CompleteReservation(reservationRepository)(id))
        assertTrue(success(ListReservations(reservationRepository)()).items.isEmpty())
        assertEquals(BookStock(3), stock())
        login("student")
        val history = success(ListMyReservations(reservationRepository)(MyReservationsQuery(ReservationGroup.COMPLETED)))
        assertEquals(listOf(StudentReservation(returned.reservation)), history.items)
    }

    @Test fun showsOverdueAtDueAtAndUnblocksBookingsAfterReturn() = runBlocking {
        val approved = approveForCirculation(LoanDuration.DAYS_14)
        val id = approved.reservation.id
        val issued = success(IssueReservation(reservationRepository)(id))
        time = checkNotNull(issued.reservation.dueAt)
        val overdue = issued.copy(reservation = issued.reservation.copy(status = ReservationStatus.OVERDUE))
        val overdueQuery = LibrarianReservationsQuery(status = ReservationStatus.OVERDUE)
        assertEquals(listOf(overdue), success(ListReservations(reservationRepository)(overdueQuery)).items)
        assertEquals(overdue, success(GetReservation(reservationRepository)(id)))
        assertEquals(BookStock(3, borrowedCopies = 1), stock())

        login("student")
        assertEquals(listOf(StudentReservation(overdue.reservation)), success(ListMyReservations(reservationRepository)()).items)
        assertEquals(failure(ReservationError.OVERDUE_BLOCK), CreateReservation(reservationRepository)(params(available.id)))

        login("librarian")
        time += 1.hours
        val returned = success(CompleteReservation(reservationRepository)(id))
        assertEquals(
            overdue.copy(reservation = overdue.reservation.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = time,
                closeReason = CloseReason.RETURNED,
            )),
            returned,
        )
        assertTrue(success(ListReservations(reservationRepository)(overdueQuery)).items.isEmpty())
        assertEquals(BookStock(3), stock())
        login("student")
        assertTrue(CreateReservation(reservationRepository)(params(available.id)) is ReservationResult.Success)
    }

    @Test fun refusesIssueAtPickupDeadlineAndOnSubsequentAttempts() = runBlocking {
        val approved = approveForCirculation(LoanDuration.DAYS_28)
        val id = approved.reservation.id
        val deadline = checkNotNull(approved.reservation.pickupDeadlineAt)
        time = deadline
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), IssueReservation(reservationRepository)(id))
        time += 1.hours
        assertEquals(failure(ReservationError.PICKUP_EXPIRED), IssueReservation(reservationRepository)(id))
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), CompleteReservation(reservationRepository)(id))
        assertEquals(
            approved.copy(reservation = approved.reservation.copy(
                status = ReservationStatus.COMPLETED,
                closedAt = deadline,
                closeReason = CloseReason.PICKUP_EXPIRED,
            )),
            success(GetReservation(reservationRepository)(id)),
        )
        assertEquals(BookStock(3), stock())
    }

    @Test fun refusesIssueAndReturnForUnauthorizedOrMissingReservations() = runBlocking {
        val missing = UUID(0, 1)
        assertEquals(failure(ReservationError.INVALID_SESSION), IssueReservation(reservationRepository)(missing))
        assertEquals(failure(ReservationError.INVALID_SESSION), CompleteReservation(reservationRepository)(missing))
        login("student")
        val id = success(CreateReservation(reservationRepository)(params(available.id))).reservation.id
        assertEquals(failure(ReservationError.FORBIDDEN), IssueReservation(reservationRepository)(id))
        assertEquals(failure(ReservationError.FORBIDDEN), CompleteReservation(reservationRepository)(id))
        login("librarian")
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), IssueReservation(reservationRepository)(missing))
        assertEquals(failure(ReservationError.RESERVATION_NOT_FOUND), CompleteReservation(reservationRepository)(missing))
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), IssueReservation(reservationRepository)(id))
        assertEquals(failure(ReservationError.INVALID_RESERVATION_STATE), CompleteReservation(reservationRepository)(id))
        assertEquals(BookStock(3, reservedCopies = 1), stock())
    }

    private suspend fun approveForCirculation(
        duration: LoanDuration,
        student: String = "student",
        requested: LoanDuration = LoanDuration.DAYS_14,
    ): LibrarianReservation {
        login(student)
        val id = success(CreateReservation(reservationRepository)(params(available.id, requested))).reservation.id
        login("librarian")
        return success(ApproveReservation(reservationRepository)(ApproveReservationParams(id, duration)))
    }

    private suspend fun stock() = (GetBook(bookRepository)(available.id) as BookResult.Success).value.summary.stock

    private suspend fun login(login: String) {
        assertTrue(auth.login(LoginParams(login, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun params(bookId: UUID, duration: LoanDuration = LoanDuration.DAYS_14) =
        CreateReservationParams(bookId, duration)

    private fun <T> success(result: ReservationResult<T>): T = (result as ReservationResult.Success).value

    private fun failure(error: ReservationError) = ReservationResult.Failure(error)
}
