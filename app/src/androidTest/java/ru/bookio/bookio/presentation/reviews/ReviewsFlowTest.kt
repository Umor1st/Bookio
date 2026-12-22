package ru.bookio.bookio.presentation.reviews

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.ApproveReservation
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CreateBook
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.DeleteMyReview
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.IssueReservation
import ru.bookio.bookio.domain.usecase.ListBookReviews
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListGenres
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.domain.usecase.SaveMyReview
import ru.bookio.bookio.domain.usecase.UpdateBook
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.fixtures.defaultFakeBooks
import ru.bookio.bookio.presentation.catalog.CatalogIntent
import ru.bookio.bookio.presentation.catalog.CatalogViewModel
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class ReviewsFlowTest {
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(10_000.milliseconds) { while (!condition()) delay(
        20.milliseconds
    ) }
    @Test fun studentCanWriteEditAndDeleteAfterIssue() = runBlocking {
        val auth = FakeAuthRepository()
        val fake = FakeCatalogFixture(auth)
        suspend fun login(name: String) { assertTrue(auth.login(LoginParams(name, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success) }
        login("student")
        val book = defaultFakeBooks().first().summary
        val reservation = (CreateReservation(fake.reservationRepository)(CreateReservationParams(book.id, LoanDuration.DAYS_14)) as ReservationResult.Success).value.reservation.id
        login("librarian")
        assertTrue(ApproveReservation(fake.reservationRepository)(ApproveReservationParams(reservation, LoanDuration.DAYS_14)) is ReservationResult.Success)
        assertTrue(IssueReservation(fake.reservationRepository)(reservation) is ReservationResult.Success)
        login("student")
        lateinit var vm: ReviewsViewModel
        lateinit var catalog: CatalogViewModel
        onMain {
            val bookRepository = fake.bookRepository
            catalog = CatalogViewModel(ListBooks(bookRepository), GetBook(bookRepository), ListGenres(bookRepository), CreateBook(bookRepository), UpdateBook(bookRepository), ArchiveBook(bookRepository), RestoreBook(bookRepository))
            vm = ReviewsViewModel(ListBookReviews(fake.bookRepository), SaveMyReview(fake.bookRepository), DeleteMyReview(fake.bookRepository))
            vm.accept(ReviewsIntent.OpenBook(book.id))
            catalog.accept(CatalogIntent.OpenBook(book.id))
        }
        waitUntil { !vm.state.value.loading }
        waitUntil { catalog.state.value.detail != null && !catalog.state.value.loading }
        onMain { vm.accept(ReviewsIntent.Edit(null)); vm.accept(ReviewsIntent.Rating(5)); vm.accept(ReviewsIntent.Text("Отличная книга")); vm.accept(ReviewsIntent.Save) }
        waitUntil { !vm.state.value.busy && !vm.state.value.editing && vm.state.value.reviews.any { it.text == "Отличная книга" } }
        onMain { catalog.accept(CatalogIntent.CloseBook) }
        waitUntil { !catalog.state.value.loading && catalog.state.value.books.any { it.id == book.id && it.averageRating == 5.0 } }
        val review = vm.state.value.reviews.first { it.text == "Отличная книга" }
        onMain { vm.accept(ReviewsIntent.Edit(review)); vm.accept(ReviewsIntent.Rating(4)); vm.accept(ReviewsIntent.Text("Интересная книга")); vm.accept(ReviewsIntent.Save) }
        waitUntil { !vm.state.value.busy && vm.state.value.reviews.any { it.id == review.id && it.rating == 4 } }
        onMain { vm.accept(ReviewsIntent.AskDelete); vm.accept(ReviewsIntent.Delete) }
        waitUntil { !vm.state.value.busy && !vm.state.value.confirmingDelete && vm.state.value.reviews.none { it.id == review.id } }
        val detail = (GetBook(fake.bookRepository)(book.id) as BookResult.Success).value
        assertNull(detail.myReview)
    }
}
