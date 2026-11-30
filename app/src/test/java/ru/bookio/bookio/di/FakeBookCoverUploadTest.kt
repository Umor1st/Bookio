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

class FakeBookCoverUploadTest {
    private val authRepository = FakeAuthRepository()
    private val auth = AuthDependencies(authRepository)
    private val dependencies = FakeCatalogDependencies(authRepository)
    private val catalog = dependencies.catalog
    private val image = SelectedBookCover { error("Fake uploads do not read the selected image") }

    @Test fun successfulUploadAndReplacementAreVisibleThroughGetBook() = runBlocking {
        login("librarian")
        val bookId = success(catalog.listBooks()).items.first().id
        assertNull(success(catalog.getBook(bookId)).summary.coverUrl)

        assertEquals(BookCoverUploadResult.Success, dependencies.uploadBookCover(bookId, image))
        val firstUrl = success(catalog.getBook(bookId)).summary.coverUrl
        assertNotNull(firstUrl)
        assertEquals(firstUrl, success(catalog.listBooks()).items.first().coverUrl)

        assertEquals(BookCoverUploadResult.Success, dependencies.uploadBookCover(bookId, image))
        val secondUrl = success(catalog.getBook(bookId)).summary.coverUrl
        assertNotNull(secondUrl)
        assertNotEquals(firstUrl, secondUrl)
    }

    @Test fun failedUploadPreservesThePreviousCoverAndCanBeRetried() = runBlocking {
        login("librarian")
        val bookId = success(catalog.listBooks()).items.first().id
        assertEquals(BookCoverUploadResult.Success, dependencies.uploadBookCover(bookId, image))

        val failures = listOf(
            BookCoverUploadResult.PreparationFailed,
            BookCoverUploadResult.ServerRejected(BookCoverServerError.InvalidImage),
            BookCoverUploadResult.NetworkFailure,
        )
        for (failure in failures) {
            val before = success(catalog.getBook(bookId))
            dependencies.failNextCoverUpload(failure)

            assertEquals(failure, dependencies.uploadBookCover(bookId, image))
            assertEquals(before, success(catalog.getBook(bookId)))

            assertEquals(BookCoverUploadResult.Success, dependencies.uploadBookCover(bookId, image))
            assertNotEquals(before.summary.coverUrl, success(catalog.getBook(bookId)).summary.coverUrl)
        }
    }

    @Test fun requiresLibrarianAndRejectsUnknownOrArchivedBooks() = runBlocking {
        val bookId = defaultFakeBooks().first().summary.id
        assertEquals(rejection(BookCoverServerError.InvalidSession), dependencies.uploadBookCover(bookId, image))

        login("student")
        assertEquals(rejection(BookCoverServerError.Forbidden), dependencies.uploadBookCover(bookId, image))

        login("librarian")
        val archived = success(catalog.listBooks(BookListQuery(archived = true))).items.single()
        assertEquals(rejection(BookCoverServerError.BookNotFound), dependencies.uploadBookCover(archived.id, image))
        assertEquals(rejection(BookCoverServerError.BookNotFound), dependencies.uploadBookCover(UUID(0, 0), image))
        assertNull(success(catalog.getBook(bookId)).summary.coverUrl)
    }

    private suspend fun login(account: String) {
        assertTrue(auth.login(LoginParams(account, FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
    }

    private fun rejection(error: BookCoverServerError) = BookCoverUploadResult.ServerRejected(error)

    private fun <T> success(result: BookResult<T>): T = (result as BookResult.Success).value
}
