package ru.bookio.bookio.presentation.reviews

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.di.*
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.presentation.catalog.CatalogIntent
import ru.bookio.bookio.presentation.catalog.CatalogViewModel

@RunWith(AndroidJUnit4::class)
class ReviewsFlowTest {
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(20) }
    @Test fun studentCanWriteEditAndDeleteAfterIssue() = runBlocking {
        val auth = FakeAuthRepository()
        val fake = FakeCatalogDependencies(auth)
        suspend fun login(name: String) { assertTrue(auth.login(LoginParams(name, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success) }
        login("student")
        val book = defaultFakeBooks().first().summary
        val reservation = (fake.reservations.createReservation(CreateReservationParams(book.id, LoanDuration.DAYS_14)) as ReservationResult.Success).value.reservation.id
        login("librarian")
        assertTrue(fake.reservationDecisions.approveReservation(ApproveReservationParams(reservation, LoanDuration.DAYS_14)) is ReservationResult.Success)
        assertTrue(fake.reservationCirculation.issueReservation(reservation) is ReservationResult.Success)
        login("student")
        lateinit var vm: ReviewsViewModel
        lateinit var catalog: CatalogViewModel
        onMain {
            val d = fake.catalog
            catalog = CatalogViewModel(d.listBooks, d.getBook, d.listGenres, d.createBook, d.updateBook, d.archiveBook, d.restoreBook)
            vm = ReviewsViewModel(fake.reviews.listBookReviews, fake.reviews.saveMyReview, fake.reviews.deleteMyReview)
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
        val detail = (fake.catalog.getBook(book.id) as BookResult.Success).value
        assertNull(detail.myReview)
    }
}
