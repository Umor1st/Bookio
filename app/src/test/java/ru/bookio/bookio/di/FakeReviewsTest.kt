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

class FakeReviewsTest {
    private val users = defaultFakeUsers()
    private val student = users.single { it.login == "student" }
    private val otherStudents = (5..7).map { number ->
        student.copy(id = "10000000-0000-4000-8000-00000000000$number", login = "student$number")
    }
    private val auth = FakeAuthRepository(users + otherStudents)
    private var time = Instant.parse("2026-12-01T10:00:00Z")
    private val dependencies = FakeCatalogDependencies(auth, now = { time })
    private val reviews = dependencies.reviews
    private val bookId = defaultFakeBooks().first().summary.id
    private val draft = SaveMyReviewParams(bookId, ReviewRating.FIVE, "  Советую прочитать.  ")

    @Test fun requiresActualIssueForThisStudentAndBook() = runBlocking {
        assertEquals(ReviewResult.Failure(ReviewError.INVALID_SESSION), reviews.listBookReviews(bookId))
        login("pending")
        assertEquals(ReviewResult.Failure(ReviewError.ACCOUNT_NOT_APPROVED), reviews.listBookReviews(bookId))

        login("student")
        assertNoReviewPermission()
        val reservationId = createReservation()
        assertNoReviewPermission()
        login("librarian")
        approve(reservationId)
        assertEquals(ReviewResult.Failure(ReviewError.FORBIDDEN), reviews.saveMyReview(draft))
        login("student")
        assertNoReviewPermission()

        login("librarian")
        reservationSuccess(dependencies.reservationCirculation.issueReservation(reservationId))
        login("student5")
        assertNoReviewPermission()
        login("student")
        assertTrue(card().canReview)
        assertFalse(card(defaultFakeBooks()[1].summary.id).canReview)
        assertEquals(CatalogPage<BookReview>(emptyList(), 0, 20, 0), reviewSuccess(reviews.listBookReviews(bookId)))
    }

    @Test fun savesOneReviewAndKeepsIdentityAndDatesOnNormalizedRetry() = runBlocking {
        val reservationId = borrowAndReturn("student")
        assertTrue(card().canReview)
        assertEquals(ReviewResult.Failure(ReviewError.INVALID_DATA), reviews.saveMyReview(draft.copy(text = "  ")))
        assertEquals(ReviewResult.Failure(ReviewError.INVALID_DATA), reviews.saveMyReview(draft.copy(text = "x".repeat(1001))))
        val saved = reviewSuccess(reviews.saveMyReview(draft))
        val review = checkNotNull(saved.myReview)
        assertEquals(BookReview(review.id, "Анна П.", bookId, 5, "Советую прочитать.", time, time), review)
        assertEquals(ReviewWriteResult(review, 5.0, 1), saved)
        assertEquals(review, card().myReview)
        assertEquals(5.0, card().summary.averageRating)
        assertTrue(history(reservationId).hasMyReview)
        assertEquals(listOf(review), reviewSuccess(reviews.listBookReviews(bookId)).items)

        time += 1.minutes
        assertEquals(saved, reviewSuccess(reviews.saveMyReview(draft.copy(text = review.text))))
        login("librarian")
        assertFalse(card().canReview)
        assertNull(card().myReview)
        assertEquals(listOf(review), reviewSuccess(reviews.listBookReviews(bookId)).items)
    }

    @Test fun updatesRoundedAggregatesWithoutChangingReviewOrderOrCount() = runBlocking {
        borrowAndReturn("student")
        val first = checkNotNull(reviewSuccess(reviews.saveMyReview(draft)).myReview)
        otherStudents.forEach { other ->
            time += 1.minutes
            borrowAndReturn(other.login)
            reviewSuccess(reviews.saveMyReview(draft.copy(rating = ReviewRating.FOUR)))
        }
        assertEquals(4.3, card().summary.averageRating) // 4.25 rounds up.
        login("student")
        time += 1.minutes
        val edited = first.copy(rating = 2, updatedAt = time)
        val result = reviewSuccess(reviews.saveMyReview(draft.copy(rating = ReviewRating.TWO)))
        assertEquals(ReviewWriteResult(edited, 3.5, 4), result)
        assertEquals(edited, card().myReview)
        assertEquals(3.5, card().summary.averageRating)
        assertEquals(4, card().summary.reviewCount)
        val lastPage = reviewSuccess(reviews.listBookReviews(bookId, limit = 1, offset = 3))
        assertEquals(CatalogPage(listOf(edited), 4, 1, 3), lastPage)
        assertEquals(ReviewResult.Failure(ReviewError.INVALID_DATA), reviews.listBookReviews(bookId, limit = 101))
    }

    @Test fun deletesOnlyOwnReviewAndClearsAggregatesAfterLastDeletion() = runBlocking {
        val reservationId = borrowAndReturn("student")
        reviewSuccess(reviews.saveMyReview(draft))
        login("student5")
        assertEquals(ReviewWriteResult(null, 5.0, 1), reviewSuccess(reviews.deleteMyReview(bookId)))
        login("student")
        assertEquals(ReviewWriteResult(null, null, 0), reviewSuccess(reviews.deleteMyReview(bookId)))
        assertEquals(ReviewWriteResult(null, null, 0), reviewSuccess(reviews.deleteMyReview(bookId)))
        assertNull(card().myReview)
        assertNull(card().summary.averageRating)
        assertEquals(0, card().summary.reviewCount)
        assertTrue(card().canReview)
        assertFalse(history(reservationId).hasMyReview)
        assertTrue(reviewSuccess(reviews.listBookReviews(bookId)).items.isEmpty())
    }

    @Test fun deletesOwnArchivedReviewFromHistoryWithoutRemovingOtherReviews() = runBlocking {
        val firstReservation = borrowAndReturn("student")
        reviewSuccess(reviews.saveMyReview(draft))
        borrowAndReturn("student5")
        val otherReview = checkNotNull(reviewSuccess(reviews.saveMyReview(draft.copy(rating = ReviewRating.THREE))).myReview)

        login("librarian")
        assertTrue(dependencies.catalog.archiveBook(bookId) is BookResult.Success)
        assertEquals(ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND), reviews.listBookReviews(bookId))
        login("student")
        assertTrue(history(firstReservation).reservation.book.archived)
        assertTrue(history(firstReservation).hasMyReview)
        assertEquals(ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND), reviews.saveMyReview(draft))
        assertEquals(ReviewWriteResult(null, 3.0, 1), reviewSuccess(reviews.deleteMyReview(bookId)))
        assertFalse(history(firstReservation).hasMyReview)
        assertEquals(ReviewResult.Failure(ReviewError.BOOK_NOT_FOUND), reviews.deleteMyReview(UUID(0, 1)))

        login("librarian")
        assertTrue(dependencies.catalog.restoreBook(bookId) is BookResult.Success)
        assertEquals(listOf(otherReview), reviewSuccess(reviews.listBookReviews(bookId)).items)
    }

    private suspend fun assertNoReviewPermission() {
        assertFalse(card().canReview)
        assertNull(card().myReview)
        assertEquals(ReviewResult.Failure(ReviewError.REVIEW_NOT_ALLOWED), reviews.saveMyReview(draft))
    }

    private suspend fun borrowAndReturn(login: String): UUID {
        login(login)
        val id = createReservation()
        login("librarian")
        approve(id)
        reservationSuccess(dependencies.reservationCirculation.issueReservation(id))
        reservationSuccess(dependencies.reservationCirculation.completeReservation(id))
        login(login)
        return id
    }

    private suspend fun createReservation(): UUID = reservationSuccess(
        dependencies.reservations.createReservation(CreateReservationParams(bookId, LoanDuration.DAYS_14)),
    ).reservation.id

    private suspend fun approve(id: UUID) {
        reservationSuccess(dependencies.reservationDecisions.approveReservation(ApproveReservationParams(id, LoanDuration.DAYS_14)))
    }

    private suspend fun card(id: UUID = bookId) = (dependencies.catalog.getBook(id) as BookResult.Success).value

    private suspend fun history(id: UUID) = reservationSuccess(
        dependencies.reservations.listMyReservations(MyReservationsQuery(ReservationGroup.COMPLETED)),
    ).items.single { it.reservation.id == id }

    private suspend fun login(login: String) {
        assertTrue(auth.login(LoginParams(login, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun <T> reviewSuccess(result: ReviewResult<T>): T = (result as ReviewResult.Success).value
    private fun <T> reservationSuccess(result: ReservationResult<T>): T = (result as ReservationResult.Success).value
}
