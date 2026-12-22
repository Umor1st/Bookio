package ru.bookio.bookio.presentation.reservationdecisions

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import ru.bookio.bookio.domain.usecase.GetReservation
import ru.bookio.bookio.domain.usecase.IssueReservation
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListMyReservations
import ru.bookio.bookio.domain.usecase.ListReservations
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.RejectReservation
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.presentation.reservations.ReservationIntent
import ru.bookio.bookio.presentation.reservations.ReservationViewModel
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class ReservationDecisionsTest {
    private val authRepository = FakeAuthRepository()
    private val fake = FakeCatalogFixture(authRepository)
    private val reservationRepository = fake.reservationRepository

    private suspend fun login(role: String) { assertTrue(Login(authRepository)(LoginParams(role, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success) }
    private suspend fun create(): StudentReservation {
        login("student")
        val book = (ListBooks(fake.bookRepository)() as BookResult.Success).value.items.first { it.stock.availableCopies > 0 && it.acceptingReservations }
        return (CreateReservation(reservationRepository)(CreateReservationParams(book.id, LoanDuration.DAYS_14)) as ReservationResult.Success).value
    }
    private fun requestsVm() = LibrarianRequestsViewModel(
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
        val vm = ReservationViewModel(
            CreateReservation(reservationRepository),
            ListMyReservations(reservationRepository),
            CancelReservation(reservationRepository),
            GetReservation(reservationRepository),
        )
        onMain { vm.accept(ReservationIntent.OpenDetails(reservation)); vm.accept(ReservationIntent.AskCancel); vm.accept(ReservationIntent.ConfirmCancel) }
        waitUntil { vm.state.value.selected?.reservation?.status == ReservationStatus.COMPLETED && !vm.state.value.actionBusy }
        assertEquals(CloseReason.CANCELLED_BY_STUDENT, vm.state.value.selected?.reservation?.closeReason)
    }
}
