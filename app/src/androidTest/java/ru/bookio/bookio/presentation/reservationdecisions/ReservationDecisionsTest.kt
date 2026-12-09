package ru.bookio.bookio.presentation.reservationdecisions

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import ru.bookio.bookio.presentation.reservations.ReservationIntent
import ru.bookio.bookio.presentation.reservations.ReservationViewModel

@RunWith(AndroidJUnit4::class)
class ReservationDecisionsTest {
    private val authRepository = FakeAuthRepository()
    private val auth = AuthDependencies(authRepository)
    private val fake = FakeCatalogDependencies(authRepository)

    private suspend fun login(role: String) { assertTrue(auth.login(LoginParams(role, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success) }
    private suspend fun create(): StudentReservation {
        login("student")
        val book = (fake.catalog.listBooks() as BookResult.Success).value.items.first { it.stock.availableCopies > 0 && it.acceptingReservations }
        return (fake.reservations.createReservation(CreateReservationParams(book.id, LoanDuration.DAYS_14)) as ReservationResult.Success).value
    }
    private fun requestsVm() = LibrarianRequestsViewModel(fake.reservations.listReservations, fake.reservations.getReservation, fake.reservationDecisions.approveReservation, fake.reservationDecisions.rejectReservation, fake.reservationDecisions.cancelReservation, fake.reservationCirculation.issueReservation, fake.reservationCirculation.completeReservation)
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(8_000) { while (!condition()) delay(20) }

    @Test fun librarianApprovesWithChosenDurationAndCanCancel() = runBlocking {
        val reservation = create()
        login("librarian")
        lateinit var vm: LibrarianRequestsViewModel
        onMain { vm = requestsVm() }
        waitUntil { !vm.state.value.loading }
        onMain { vm.accept(LibrarianRequestsIntent.Open(reservation.reservation.id)) }
        waitUntil { vm.state.value.selected != null && !vm.state.value.busy }
        onMain { vm.accept(LibrarianRequestsIntent.AskApprove); vm.accept(LibrarianRequestsIntent.Duration(LoanDuration.DAYS_28)); vm.accept(LibrarianRequestsIntent.Confirm) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.APPROVED && !vm.state.value.busy }
        assertEquals(LoanDuration.DAYS_28, vm.state.value.selected?.reservation?.approvedDurationDays)
        onMain { vm.accept(LibrarianRequestsIntent.AskCancel); vm.accept(LibrarianRequestsIntent.Confirm) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.COMPLETED && !vm.state.value.busy }
        assertEquals(CloseReason.CANCELLED_BY_LIBRARIAN, vm.state.value.selected?.reservation?.closeReason)
    }

    @Test fun librarianRejectsWithReason() = runBlocking {
        val reservation = create()
        login("librarian")
        lateinit var vm: LibrarianRequestsViewModel
        onMain { vm = requestsVm() }
        waitUntil { !vm.state.value.loading }
        onMain { vm.accept(LibrarianRequestsIntent.Open(reservation.reservation.id)) }
        waitUntil { vm.state.value.selected != null && !vm.state.value.busy }
        onMain { vm.accept(LibrarianRequestsIntent.AskReject); vm.accept(LibrarianRequestsIntent.Reason("Нет книги")); vm.accept(LibrarianRequestsIntent.Confirm) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.REJECTED && !vm.state.value.busy }
        assertEquals("Нет книги", vm.state.value.selected?.reservation?.rejectionReason)
    }

    @Test fun studentCancelsOwnReservation() = runBlocking {
        val reservation = create()
        val vm = ReservationViewModel(fake.reservations.createReservation, fake.reservations.listMyReservations, fake.reservationDecisions.cancelReservation, fake.reservations.getReservation)
        onMain { vm.accept(ReservationIntent.OpenDetails(reservation)); vm.accept(ReservationIntent.AskCancel); vm.accept(ReservationIntent.ConfirmCancel) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.COMPLETED && !vm.state.value.actionBusy }
        assertEquals(CloseReason.CANCELLED_BY_STUDENT, vm.state.value.selected?.reservation?.closeReason)
    }
}
