package ru.bookio.bookio.di

import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookCoverServerError
import ru.bookio.bookio.domain.repository.BookCoverUploadResult
import ru.bookio.bookio.domain.repository.BookListQuery
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.UploadBookCover
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.fixtures.defaultFakeBooks

class FakeBookCoverUploadTest {
    private val authRepository = FakeAuthRepository()
    private val bookRepository = FakeCatalogFixture(authRepository).bookRepository
    private val image = SelectedBookCover { error("Fake uploads do not read the selected image") }

    @Test fun successfulUploadAndReplacementAreVisibleThroughGetBook() = runBlocking {
        login("librarian")
        val bookId = success(ListBooks(bookRepository)()).items.first().id
        assertNull(success(GetBook(bookRepository)(bookId)).summary.coverUrl)

        assertEquals(BookCoverUploadResult.Success, UploadBookCover(bookRepository)(bookId, image))
        val firstUrl = success(GetBook(bookRepository)(bookId)).summary.coverUrl
        assertNotNull(firstUrl)
        assertEquals(firstUrl, success(ListBooks(bookRepository)()).items.first().coverUrl)

        assertEquals(BookCoverUploadResult.Success, UploadBookCover(bookRepository)(bookId, image))
        val secondUrl = success(GetBook(bookRepository)(bookId)).summary.coverUrl
        assertNotNull(secondUrl)
        assertNotEquals(firstUrl, secondUrl)
    }

    @Test fun failedUploadPreservesThePreviousCoverAndCanBeRetried() = runBlocking {
        login("librarian")
        val bookId = success(ListBooks(bookRepository)()).items.first().id
        assertEquals(BookCoverUploadResult.Success, UploadBookCover(bookRepository)(bookId, image))

        val failures = listOf(
            BookCoverUploadResult.PreparationFailed,
            BookCoverUploadResult.ServerRejected(BookCoverServerError.InvalidImage),
            BookCoverUploadResult.NetworkFailure,
        )
        for (failure in failures) {
            val before = success(GetBook(bookRepository)(bookId))
            bookRepository.failNextCoverUpload(failure)

            assertEquals(failure, UploadBookCover(bookRepository)(bookId, image))
            assertEquals(before, success(GetBook(bookRepository)(bookId)))

            assertEquals(BookCoverUploadResult.Success, UploadBookCover(bookRepository)(bookId, image))
            assertNotEquals(before.summary.coverUrl, success(GetBook(bookRepository)(bookId)).summary.coverUrl)
        }
    }

    @Test fun requiresLibrarianAndRejectsUnknownOrArchivedBooks() = runBlocking {
        val bookId = defaultFakeBooks().first().summary.id
        assertEquals(rejection(BookCoverServerError.InvalidSession), UploadBookCover(bookRepository)(bookId, image))

        login("student")
        assertEquals(rejection(BookCoverServerError.Forbidden), UploadBookCover(bookRepository)(bookId, image))

        login("librarian")
        val archived = success(ListBooks(bookRepository)(BookListQuery(archived = true))).items.single()
        assertEquals(rejection(BookCoverServerError.BookNotFound), UploadBookCover(bookRepository)(archived.id, image))
        assertEquals(rejection(BookCoverServerError.BookNotFound), UploadBookCover(bookRepository)(UUID(0, 0), image))
        assertNull(success(GetBook(bookRepository)(bookId)).summary.coverUrl)
    }

    private suspend fun login(account: String) {
        assertTrue(Login(authRepository)(LoginParams(account, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun rejection(error: BookCoverServerError) = BookCoverUploadResult.ServerRejected(error)

    private fun <T> success(result: BookResult<T>): T = (result as BookResult.Success).value
}
