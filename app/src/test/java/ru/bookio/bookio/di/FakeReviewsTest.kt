package ru.bookio.bookio.di

import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.domain.model.BookReview
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.domain.model.ReviewRating
import ru.bookio.bookio.domain.model.ReviewWriteResult
import ru.bookio.bookio.domain.repository.ApproveReservationParams
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.ReservationResult
import ru.bookio.bookio.domain.repository.ReviewError
import ru.bookio.bookio.domain.repository.ReviewResult
import ru.bookio.bookio.domain.repository.SaveMyReviewParams
import ru.bookio.bookio.domain.usecase.ApproveReservation
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CompleteReservation
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.DeleteMyReview
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.IssueReservation
import ru.bookio.bookio.domain.usecase.ListBookReviews
import ru.bookio.bookio.domain.usecase.ListMyReservations
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.domain.usecase.SaveMyReview
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.fixtures.defaultFakeBooks
import ru.bookio.bookio.fixtures.defaultFakeUsers

class FakeReviewsTest {
    private val users = defaultFakeUsers()
    private val student = users.single { it.login == "student" }
    private val otherStudents = (5..7).map { number ->
        student.copy(id = "10000000-0000-4000-8000-00000000000$number", login = "student$number")
    }
    private val auth = FakeAuthRepository(users + otherStudents)
    private var time = Instant.parse("2026-12-01T10:00:00Z")
    private val fixture = FakeCatalogFixture(auth, now = { time })
    private val reviews = fixture.bookRepository
    private val bookId = defaultFakeBooks().first().summary.id
    private val draft = SaveMyReviewParams(bookId, ReviewRating.FIVE, "  Советую прочитать.  ")

    @Test fun requiresActualIssueForThisStudentAndBook() = runBlocking {
        assertEquals(ReviewResult.Failure(ReviewError.INVALID_SESSION), ListBookReviews(reviews)(bookId))
        login("pending")
        assertEquals(ReviewResult.Failure(ReviewError.ACCOUNT_NOT_APPROVED), ListBookReviews(reviews)(bookId))

        login("student")
        assertNoReviewPermission()
        val reservationId = createReservation()
        assertNoReviewPermission()
        login("librarian")
        approve(reservationId)
        assertEquals(ReviewResult.Failure(ReviewError.FORBIDDEN), SaveMyReview(reviews)(draft))
        login("student")
        assertNoReviewPermission()

        login("librarian")
        reservationSuccess(IssueReservation(fixture.reservationRepository)(reservationId))
        login("student5")
        assertNoReviewPermission()
        login("student")
        assertTrue(card().canReview)
        assertFalse(card(defaultFakeBooks()[1].summary.id).canReview)
        assertEquals(CatalogPage<BookReview>(emptyList(), 0, 20, 0), reviewSuccess(ListBookReviews(reviews)(bookId)))
    }

    @Test fun savesOneReviewAndKeepsIdentityAndDatesOnNormalizedRetry() = runBlocking {
        val reservationId = borrowAndReturn("student")
        assertTrue(card().canReview)
        assertEquals(ReviewResult.Failure(ReviewError.INVALID_DATA), SaveMyReview(reviews)(draft.copy(text = "  ")))
        assertEquals(ReviewResult.Failure(ReviewError.INVALID_DATA), SaveMyReview(reviews)(draft.copy(text = "x".repeat(1001))))
        val saved = reviewSuccess(SaveMyReview(reviews)(draft))
        val review = checkNotNull(saved.myReview)
        assertEquals(BookReview(review.id, "Анна П.", bookId, 5, "Советую прочитать.", time, time), review)
        assertEquals(ReviewWriteResult(review, 5.0, 1), saved)
        assertEquals(review, card().myReview)
        assertEquals(5.0, card().summary.averageRating)
        assertTrue(history(reservationId).hasMyReview)
        assertEquals(listOf(review), reviewSuccess(ListBookReviews(reviews)(bookId)).items)

        time += 1.minutes
        assertEquals(saved, reviewSuccess(SaveMyReview(reviews)(draft.copy(text = review.text))))
        login("librarian")
        assertFalse(card().canReview)
        assertNull(card().myReview)
        assertEquals(listOf(review), reviewSuccess(ListBookReviews(reviews)(bookId)).items)
    }

    @Test fun updatesRoundedAggregatesWithoutChangingReviewOrderOrCount() = runBlocking {
        borrowAndReturn("student")
        val first = checkNotNull(reviewSuccess(SaveMyReview(reviews)(draft)).myReview)
        otherStudents.forEach { other ->
            time += 1.minutes
            borrowAndReturn(other.login)
            reviewSuccess(SaveMyReview(reviews)(draft.copy(rating = ReviewRating.FOUR)))
        }
        assertEquals(4.3, card().summary.averageRating)
        login("student")
        time += 1.minutes
        val edited = first.copy(rating = 2, updatedAt = time)
        val result = reviewSuccess(SaveMyReview(reviews)(draft.copy(rating = ReviewRating.TWO)))
        assertEquals(ReviewWriteResult(edited, 3.5, 4), result)
        assertEquals(edited, card().myReview)
        assertEquals(3.5, card().summary.averageRating)
        assertEquals(4, card().summary.reviewCount)
        val lastPage = reviewSuccess(ListBookReviews(reviews)(bookId, limit = 1, offset = 3))
        assertEquals(CatalogPage(listOf(edited), 4, 1, 3), lastPage)
        assertEquals(ReviewResult.Failure(ReviewError.INVALID_DATA), ListBookReviews(reviews)(bookId, limit = 101))
    }

    @Test fun deletesOnlyOwnReviewAndClearsAggregatesAfterLastDeletion() = runBlocking {
        val reservationId = borrowAndReturn("student")
        reviewSuccess(SaveMyReview(reviews)(draft))
        login("student5")
        assertEquals(ReviewWriteResult(null, 5.0, 1), reviewSuccess(DeleteMyReview(reviews)(bookId)))
        login("student")
        assertEquals(ReviewWriteResult(null, null, 0), reviewSuccess(DeleteMyReview(reviews)(bookId)))
        assertEquals(ReviewWriteResult(null, null, 0), reviewSuccess(DeleteMyReview(reviews)(bookId)))
        assertNull(card().myReview)
        assertNull(card().summary.averageRating)
        assertEquals(0, card().summary.reviewCount)
        assertTrue(card().canReview)
        assertFalse(history(reservationId).hasMyReview)
        assertTrue(reviewSuccess(ListBookReviews(reviews)(bookId)).items.isEmpty())
    }

    @Test fun deletesOwnArchivedReviewFromHistoryWithoutRemovingOtherReviews() = runBlocking {
        val firstReservation = borrowAndReturn("student")
        reviewSuccess(SaveMyReview(reviews)(draft))
        borrowAndReturn("student5")
        val otherReview = checkNotNull(reviewSuccess(SaveMyReview(reviews)(draft.copy(rating = ReviewRating.THREE))).myReview)

        login("librarian")
        assertTrue(ArchiveBook(fixture.bookRepository)(bookId) is BookResult.Success)
        assertEquals(ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND), ListBookReviews(reviews)(bookId))
        login("student")
        assertTrue(history(firstReservation).reservation.book.archived)
        assertTrue(history(firstReservation).hasMyReview)
        assertEquals(ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND), SaveMyReview(reviews)(draft))
        assertEquals(ReviewWriteResult(null, 3.0, 1), reviewSuccess(DeleteMyReview(reviews)(bookId)))
        assertFalse(history(firstReservation).hasMyReview)
        assertEquals(ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND), DeleteMyReview(reviews)(UUID(0, 1)))

        login("librarian")
        assertTrue(RestoreBook(fixture.bookRepository)(bookId) is BookResult.Success)
        assertEquals(listOf(otherReview), reviewSuccess(ListBookReviews(reviews)(bookId)).items)
    }

    private suspend fun assertNoReviewPermission() {
        assertFalse(card().canReview)
        assertNull(card().myReview)
        assertEquals(ReviewResult.Failure(ReviewError.REVIEW_NOT_ALLOWED), SaveMyReview(reviews)(draft))
    }

    private suspend fun borrowAndReturn(login: String): UUID {
        login(login)
        val id = createReservation()
        login("librarian")
        approve(id)
        reservationSuccess(IssueReservation(fixture.reservationRepository)(id))
        reservationSuccess(CompleteReservation(fixture.reservationRepository)(id))
        login(login)
        return id
    }

    private suspend fun createReservation(): UUID = reservationSuccess(
        CreateReservation(fixture.reservationRepository)(CreateReservationParams(bookId, LoanDuration.DAYS_14)),
    ).reservation.id

    private suspend fun approve(id: UUID) {
        reservationSuccess(ApproveReservation(fixture.reservationRepository)(ApproveReservationParams(id, LoanDuration.DAYS_14)))
    }

    private suspend fun card(id: UUID = bookId) = (GetBook(fixture.bookRepository)(id) as BookResult.Success).value

    private suspend fun history(id: UUID) = reservationSuccess(
        ListMyReservations(fixture.reservationRepository)(MyReservationsQuery(ReservationGroup.COMPLETED)),
    ).items.single { it.reservation.id == id }

    private suspend fun login(login: String) {
        assertTrue(auth.login(LoginParams(login, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun <T> reviewSuccess(result: ReviewResult<T>): T = (result as ReviewResult.Success).value
    private fun <T> reservationSuccess(result: ReservationResult<T>): T = (result as ReservationResult.Success).value
}
