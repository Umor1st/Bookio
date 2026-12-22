package ru.bookio.bookio.presentation.reservationdecisions

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.ApproveReservation
import ru.bookio.bookio.domain.usecase.CancelReservation
import ru.bookio.bookio.domain.usecase.CompleteReservation
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.GetReservation
import ru.bookio.bookio.domain.usecase.IssueReservation
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListReservations
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.RejectReservation
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class ReservationCirculationTest {
    private var now = Instant.parse("2026-12-09T10:00:00Z")
    private val authRepository = FakeAuthRepository()
    private val fake = FakeCatalogFixture(authRepository, now = { now })
    private val reservationRepository = fake.reservationRepository

    private suspend fun approved(): LibrarianReservation {
        assertTrue(Login(authRepository)(LoginParams("student", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
        val book = (ListBooks(fake.bookRepository)() as BookResult.Success).value.items.first { it.stock.availableCopies > 0 && it.acceptingReservations }
        val created = (CreateReservation(reservationRepository)(CreateReservationParams(book.id, LoanDuration.DAYS_14)) as ReservationResult.Success).value
        assertTrue(Login(authRepository)(LoginParams("librarian", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
        return (ApproveReservation(reservationRepository)(ApproveReservationParams(created.reservation.id, LoanDuration.DAYS_14)) as ReservationResult.Success).value
    }
    private fun createVm() = LibrarianRequestsViewModel(
        ListReservations(reservationRepository),
        GetReservation(reservationRepository),
        ApproveReservation(reservationRepository),
        RejectReservation(reservationRepository),
        CancelReservation(reservationRepository),
        IssueReservation(reservationRepository),
        CompleteReservation(reservationRepository),
    )
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(8_000.milliseconds) { while (!condition()) delay(
        20.milliseconds
    ) }
    private suspend fun open(item: LibrarianReservation): LibrarianRequestsViewModel {
        lateinit var vm: LibrarianRequestsViewModel
        onMain { vm = createVm() }
        waitUntil { !vm.state.value.loading }
        onMain { vm.accept(LibrarianRequestsIntent.Open(item.reservation.id)) }
        waitUntil { vm.state.value.selected != null && !vm.state.value.busy }
        return vm
    }

    @Test fun issuesThenReturnsBookAndShowsServerDates() = runBlocking {
        val item = approved()
        val vm = open(item)
        onMain { vm.accept(LibrarianRequestsIntent.Issue) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.ISSUED && !vm.state.value.busy }
        assertEquals(now, vm.state.value.selected?.reservation?.issuedAt)
        assertEquals(now + 14.days, vm.state.value.selected?.reservation?.dueAt)
        onMain { vm.accept(LibrarianRequestsIntent.Return) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.COMPLETED && !vm.state.value.busy }
        assertEquals(CloseReason.RETURNED, vm.state.value.selected?.reservation?.closeReason)
        val book = (GetBook(fake.bookRepository)(item.reservation.bookId) as BookResult.Success).value
        assertEquals(0, book.summary.stock.borrowedCopies)
    }

    @Test fun overdueStatusComesFromServerAndReturnCompletes() = runBlocking {
        val item = approved()
        val vm = open(item)
        onMain { vm.accept(LibrarianRequestsIntent.Issue) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.ISSUED && !vm.state.value.busy }
        now += 15.days
        onMain { vm.accept(LibrarianRequestsIntent.RefreshDetail) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.OVERDUE && !vm.state.value.busy }
        onMain { vm.accept(LibrarianRequestsIntent.Return) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.COMPLETED && !vm.state.value.busy }
        assertEquals(CloseReason.RETURNED, vm.state.value.selected?.reservation?.closeReason)
    }

    @Test fun changedStatusRefreshesOnConflictWithoutReportingAnotherIssue() = runBlocking {
        val item = approved()
        val vm = open(item)
        assertTrue(IssueReservation(reservationRepository)(item.reservation.id) is ReservationResult.Success)
        onMain { vm.accept(LibrarianRequestsIntent.Issue) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.ISSUED && !vm.state.value.busy }
        assertFalse(vm.state.value.refreshRequired)
        assertNotNull(vm.state.value.notice)
    }
}
