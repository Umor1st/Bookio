package ru.bookio.bookio.di

import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.domain.model.CatalogPage
import ru.bookio.bookio.domain.model.LoanDuration
import ru.bookio.bookio.domain.model.ReservationGroup
import ru.bookio.bookio.domain.model.StudentReservation
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookError
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.CreateReservationParams
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.MyReservationsQuery
import ru.bookio.bookio.domain.repository.ReservationResult
import ru.bookio.bookio.domain.usecase.AddFavorite
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CancelReservation
import ru.bookio.bookio.domain.usecase.CreateReservation
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.GetReservation
import ru.bookio.bookio.domain.usecase.ListFavorites
import ru.bookio.bookio.domain.usecase.ListMyReservations
import ru.bookio.bookio.domain.usecase.RemoveFavorite
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.fixtures.defaultFakeBooks
import ru.bookio.bookio.fixtures.defaultFakeUsers

class FakeFavoritesTest {
    private val anotherStudent = defaultFakeUsers().first { it.login == "student" }.copy(
        id = "10000000-0000-4000-8000-000000000005",
        login = "another",
    )
    private val auth = FakeAuthRepository(defaultFakeUsers() + anotherStudent)
    private val fixture = FakeCatalogFixture(auth)
    private val bookRepository = fixture.bookRepository
    private val reservations = fixture.reservationRepository
    private val history = MyReservationsQuery(ReservationGroup.COMPLETED)
    private val books = defaultFakeBooks()
    private val bookId = books[0].summary.id
    private val paused = books[1].summary
    private val archivedId = books[3].summary.id

    @Test fun listsCurrentCatalogBooksWithPaginationAndIdempotentChanges() = runBlocking {
        login("student")
        assertEquals(CatalogPage<Nothing>(emptyList(), 0, 20, 0), success(ListFavorites(bookRepository)()))
        success(AddFavorite(bookRepository)(paused.id))
        success(AddFavorite(bookRepository)(bookId))
        success(AddFavorite(bookRepository)(paused.id))

        val firstPage = success(ListFavorites(bookRepository)(limit = 1))
        assertEquals(CatalogPage(listOf(paused), 2, 1, 0), firstPage)
        assertFalse(firstPage.items.single().acceptingReservations)
        assertEquals(CatalogPage(listOf(books[0].summary), 2, 1, 1), success(ListFavorites(bookRepository)(1, 1)))
        assertTrue(success(GetBook(bookRepository)(bookId)).isFavorite)

        success(RemoveFavorite(bookRepository)(bookId))
        success(RemoveFavorite(bookRepository)(bookId))
        assertFalse(success(GetBook(bookRepository)(bookId)).isFavorite)
        assertEquals(listOf(paused), success(ListFavorites(bookRepository)()).items)
    }

    @Test fun isolatesFavoritesAndChecksAccessAndInput() = runBlocking {
        assertEquals(BookResult.Failure(BookError.InvalidSession), ListFavorites(bookRepository)())
        login("pending")
        assertEquals(BookResult.Failure(BookError.AccountNotApproved), AddFavorite(bookRepository)(bookId))
        login("student")
        assertEquals(BookResult.Failure(BookError.InvalidData), ListFavorites(bookRepository)(limit = 101))
        assertEquals(BookResult.Failure(BookError.InvalidData), ListFavorites(bookRepository)(offset = -1))
        val missing = BookResult.Failure(BookError.BookNotFound)
        assertEquals(missing, AddFavorite(bookRepository)(UUID(0, 1)))
        assertEquals(missing, RemoveFavorite(bookRepository)(UUID(0, 1)))
        assertEquals(missing, AddFavorite(bookRepository)(archivedId))
        success(RemoveFavorite(bookRepository)(archivedId))
        success(AddFavorite(bookRepository)(bookId))

        login("another")
        assertTrue(success(ListFavorites(bookRepository)()).items.isEmpty())
        success(RemoveFavorite(bookRepository)(bookId))
        assertFalse(success(GetBook(bookRepository)(bookId)).isFavorite)

        login("librarian")
        assertEquals(BookResult.Failure(BookError.Forbidden), ListFavorites(bookRepository)())
        assertFalse(success(GetBook(bookRepository)(bookId)).isFavorite)

        login("student")
        assertTrue(success(GetBook(bookRepository)(bookId)).isFavorite)
    }

    @Test fun retainsArchivedFavoriteInHistoryAndRestoresItInList() = runBlocking {
        val reservationId = archiveFavoriteWithHistory()
        assertEquals(BookResult.Failure(BookError.BookNotFound), GetBook(bookRepository)(bookId))
        assertEquals(BookResult.Failure(BookError.BookNotFound), AddFavorite(bookRepository)(bookId))
        assertEquals(0, success(ListFavorites(bookRepository)()).total)
        val archived = historyItem(reservationId)
        assertTrue(archived.reservation.book.archived)
        assertTrue(archived.isFavorite)
        assertFalse(archived.hasMyReview)

        login("librarian")
        success(RestoreBook(bookRepository)(bookId))
        login("student")
        val card = success(GetBook(bookRepository)(bookId))
        assertFalse(card.summary.acceptingReservations)
        assertTrue(card.isFavorite)
        assertEquals(listOf(card.summary), success(ListFavorites(bookRepository)()).items)
        val restored = historyItem(reservationId)
        assertFalse(restored.reservation.book.archived)
        assertTrue(restored.isFavorite)
    }

    @Test fun removingArchivedFavoriteUpdatesHistoryAndSurvivesRestore() = runBlocking {
        val reservationId = archiveFavoriteWithHistory()
        repeat(2) { success(RemoveFavorite(bookRepository)(bookId)) }
        val archived = historyItem(reservationId)
        assertTrue(archived.reservation.book.archived)
        assertFalse(archived.isFavorite)

        login("librarian")
        success(RestoreBook(bookRepository)(bookId))
        login("student")
        assertFalse(success(GetBook(bookRepository)(bookId)).isFavorite)
        assertTrue(success(ListFavorites(bookRepository)()).items.isEmpty())
        val restored = historyItem(reservationId)
        assertFalse(restored.reservation.book.archived)
        assertFalse(restored.isFavorite)
    }

    private suspend fun archiveFavoriteWithHistory(): UUID {
        login("student")
        success(AddFavorite(bookRepository)(bookId))
        val created = (CreateReservation(reservations)(CreateReservationParams(bookId, LoanDuration.DAYS_14))
            as ReservationResult.Success).value
        assertTrue(created.isFavorite)
        val reservationId = created.reservation.id
        val cancelled = (CancelReservation(fixture.reservationRepository)(reservationId)
            as ReservationResult.Success).value as StudentReservation
        assertTrue(cancelled.isFavorite)
        login("librarian")
        success(ArchiveBook(bookRepository)(bookId))
        login("student")
        return reservationId
    }

    private suspend fun historyItem(reservationId: UUID): StudentReservation {
        val fromList = (ListMyReservations(reservations)(history) as ReservationResult.Success).value.items.single()
        val fromDetail = (GetReservation(reservations)(reservationId) as ReservationResult.Success).value
        assertEquals(fromDetail, fromList)
        assertEquals(bookId, fromList.reservation.bookId)
        return fromList
    }

    private suspend fun login(name: String) {
        assertTrue(auth.login(LoginParams(name, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun <T> success(result: BookResult<T>): T = (result as BookResult.Success).value
}
