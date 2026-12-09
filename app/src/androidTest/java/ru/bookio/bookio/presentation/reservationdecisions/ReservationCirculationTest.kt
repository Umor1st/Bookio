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
import ru.bookio.bookio.di.AuthDependencies
import ru.bookio.bookio.di.FakeAuthRepository
import ru.bookio.bookio.di.FakeCatalogDependencies
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.*

@RunWith(AndroidJUnit4::class)
class ReservationCirculationTest {
    private var now = Instant.parse("2026-12-09T10:00:00Z")
    private val authRepository = FakeAuthRepository()
    private val auth = AuthDependencies(authRepository)
    private val fake = FakeCatalogDependencies(authRepository, now = { now })

    private suspend fun approved(): LibrarianReservation {
        assertTrue(auth.login(LoginParams("student", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
        val book = (fake.catalog.listBooks() as BookResult.Success).value.items.first { it.stock.availableCopies > 0 && it.acceptingReservations }
        val created = (fake.reservations.createReservation(CreateReservationParams(book.id, LoanDuration.DAYS_14)) as ReservationResult.Success).value
        assertTrue(auth.login(LoginParams("librarian", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
        return (fake.reservationDecisions.approveReservation(ApproveReservationParams(created.reservation.id, LoanDuration.DAYS_14)) as ReservationResult.Success).value
    }
    private fun createVm() = LibrarianRequestsViewModel(fake.reservations.listReservations, fake.reservations.getReservation, fake.reservationDecisions.approveReservation, fake.reservationDecisions.rejectReservation, fake.reservationDecisions.cancelReservation, fake.reservationCirculation.issueReservation, fake.reservationCirculation.completeReservation)
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(8_000) { while (!condition()) delay(20) }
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
        val book = (fake.catalog.getBook(item.reservation.bookId) as BookResult.Success).value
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
        assertTrue(fake.reservationCirculation.issueReservation(item.reservation.id) is ReservationResult.Success)
        onMain { vm.accept(LibrarianRequestsIntent.Issue) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.ISSUED && !vm.state.value.busy }
        assertFalse(vm.state.value.refreshRequired)
        assertNotNull(vm.state.value.notice)
    }
}
