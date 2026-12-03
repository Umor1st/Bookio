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

class FakeFavoritesTest {
    private val anotherStudent = defaultFakeUsers().first { it.login == "student" }.copy(
        id = "10000000-0000-4000-8000-000000000005",
        login = "another",
    )
    private val auth = FakeAuthRepository(defaultFakeUsers() + anotherStudent)
    private val dependencies = FakeCatalogDependencies(auth)
    private val favorites = dependencies.favorites
    private val catalog = dependencies.catalog
    private val reservations = dependencies.reservations
    private val history = MyReservationsQuery(ReservationGroup.COMPLETED)
    private val books = defaultFakeBooks()
    private val bookId = books[0].summary.id
    private val paused = books[1].summary
    private val archivedId = books[3].summary.id

    @Test fun listsCurrentCatalogBooksWithPaginationAndIdempotentChanges() = runBlocking {
        login("student")
        assertEquals(CatalogPage<Nothing>(emptyList(), 0, 20, 0), success(favorites.listFavorites()))
        success(favorites.addFavorite(paused.id))
        success(favorites.addFavorite(bookId))
        success(favorites.addFavorite(paused.id))

        val firstPage = success(favorites.listFavorites(limit = 1))
        assertEquals(CatalogPage(listOf(paused), 2, 1, 0), firstPage)
        assertFalse(firstPage.items.single().acceptingReservations)
        assertEquals(CatalogPage(listOf(books[0].summary), 2, 1, 1), success(favorites.listFavorites(1, 1)))
        assertTrue(success(catalog.getBook(bookId)).isFavorite)

        success(favorites.removeFavorite(bookId))
        success(favorites.removeFavorite(bookId))
        assertFalse(success(catalog.getBook(bookId)).isFavorite)
        assertEquals(listOf(paused), success(favorites.listFavorites()).items)
    }

    @Test fun isolatesFavoritesAndChecksAccessAndInput() = runBlocking {
        assertEquals(BookResult.Failure(BookError.InvalidSession), favorites.listFavorites())
        login("pending")
        assertEquals(BookResult.Failure(BookError.AccountNotApproved), favorites.addFavorite(bookId))
        login("student")
        assertEquals(BookResult.Failure(BookError.InvalidData), favorites.listFavorites(limit = 101))
        assertEquals(BookResult.Failure(BookError.InvalidData), favorites.listFavorites(offset = -1))
        val missing = BookResult.Failure(BookError.BookNotFound)
        assertEquals(missing, favorites.addFavorite(UUID(0, 1)))
        assertEquals(missing, favorites.removeFavorite(UUID(0, 1)))
        assertEquals(missing, favorites.addFavorite(archivedId))
        success(favorites.removeFavorite(archivedId))
        success(favorites.addFavorite(bookId))

        login("another")
        assertTrue(success(favorites.listFavorites()).items.isEmpty())
        success(favorites.removeFavorite(bookId))
        assertFalse(success(catalog.getBook(bookId)).isFavorite)

        login("librarian")
        assertEquals(BookResult.Failure(BookError.Forbidden), favorites.listFavorites())
        assertFalse(success(catalog.getBook(bookId)).isFavorite)

        login("student")
        assertTrue(success(catalog.getBook(bookId)).isFavorite)
    }

    @Test fun retainsArchivedFavoriteInHistoryAndRestoresItInList() = runBlocking {
        val reservationId = archiveFavoriteWithHistory()
        assertEquals(BookResult.Failure(BookError.BookNotFound), catalog.getBook(bookId))
        assertEquals(BookResult.Failure(BookError.BookNotFound), favorites.addFavorite(bookId))
        assertEquals(0, success(favorites.listFavorites()).total)
        val archived = historyItem(reservationId)
        assertTrue(archived.reservation.book.archived)
        assertTrue(archived.isFavorite)
        assertFalse(archived.hasMyReview)

        login("librarian")
        success(catalog.restoreBook(bookId))
        login("student")
        val card = success(catalog.getBook(bookId))
        assertFalse(card.summary.acceptingReservations)
        assertTrue(card.isFavorite)
        assertEquals(listOf(card.summary), success(favorites.listFavorites()).items)
        val restored = historyItem(reservationId)
        assertFalse(restored.reservation.book.archived)
        assertTrue(restored.isFavorite)
    }

    @Test fun removingArchivedFavoriteUpdatesHistoryAndSurvivesRestore() = runBlocking {
        val reservationId = archiveFavoriteWithHistory()
        repeat(2) { success(favorites.removeFavorite(bookId)) }
        val archived = historyItem(reservationId)
        assertTrue(archived.reservation.book.archived)
        assertFalse(archived.isFavorite)

        login("librarian")
        success(catalog.restoreBook(bookId))
        login("student")
        assertFalse(success(catalog.getBook(bookId)).isFavorite)
        assertTrue(success(favorites.listFavorites()).items.isEmpty())
        val restored = historyItem(reservationId)
        assertFalse(restored.reservation.book.archived)
        assertFalse(restored.isFavorite)
    }

    private suspend fun archiveFavoriteWithHistory(): UUID {
        login("student")
        success(favorites.addFavorite(bookId))
        val created = (reservations.createReservation(CreateReservationParams(bookId, LoanDuration.DAYS_14))
            as ReservationResult.Success).value
        assertTrue(created.isFavorite)
        val reservationId = created.reservation.id
        val cancelled = (dependencies.reservationDecisions.cancelReservation(reservationId)
            as ReservationResult.Success).value as StudentReservation
        assertTrue(cancelled.isFavorite)
        login("librarian")
        success(catalog.archiveBook(bookId))
        login("student")
        return reservationId
    }

    private suspend fun historyItem(reservationId: UUID): StudentReservation {
        val fromList = (reservations.listMyReservations(history) as ReservationResult.Success).value.items.single()
        val fromDetail = (reservations.getReservation(reservationId) as ReservationResult.Success).value
        assertEquals(fromDetail, fromList)
        assertEquals(bookId, fromList.reservation.bookId)
        return fromList
    }

    private suspend fun login(name: String) {
        assertTrue(auth.login(LoginParams(name, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun <T> success(result: BookResult<T>): T = (result as BookResult.Success).value
}
