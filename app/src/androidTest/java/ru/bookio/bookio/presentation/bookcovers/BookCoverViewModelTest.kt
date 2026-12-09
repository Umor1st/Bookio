package ru.bookio.bookio.presentation.bookcovers

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
import ru.bookio.bookio.domain.usecase.GetBook

@RunWith(AndroidJUnit4::class)
class BookCoverViewModelTest {
    private val authRepository = FakeAuthRepository()
    private val fake = FakeCatalogDependencies(authRepository)
    private val image = SelectedBookCover { error("Fake does not read image bytes") }

    @Test fun failedUploadCanBeRetriedWithoutLosingSelection() = runBlocking {
        AuthDependencies(authRepository).login(LoginParams("librarian", FakeAuthRepository.FAKE_PASSWORD))
        val book = (fake.catalog.listBooks() as BookResult.Success).value.items.first()
        val vm = BookCoverViewModel(fake.uploadBookCover, fake.catalog.getBook)
        fake.failNextCoverUpload(BookCoverUploadResult.NetworkFailure)
        onMain { vm.accept(BookCoverIntent.Select(image)); vm.accept(BookCoverIntent.Upload(book.id)) }
        withTimeout(5_000) { while (vm.state.value.error == null) delay(20) }
        assertTrue(vm.state.value.selected)
        assertFalse(vm.state.value.refreshRequired)
        onMain { vm.accept(BookCoverIntent.Upload(book.id)) }
        val effect = withTimeout(5_000) { vm.effects.first() }
        assertNotNull((effect as BookCoverEffect.Saved).book.summary.coverUrl)
    }

    @Test fun afterUploadSuccessRefreshRetryDoesNotUploadAgain() = runBlocking {
        AuthDependencies(authRepository).login(LoginParams("librarian", FakeAuthRepository.FAKE_PASSWORD))
        val book = (fake.catalog.listBooks() as BookResult.Success).value.items.first()
        var failRead = true
        val reader = object : BookRepository {
            override suspend fun getBook(bookId: UUID): BookResult<BookDetail> = if (failRead) {
                failRead = false
                BookResult.Failure(BookError.TemporaryFailure)
            } else fake.catalog.getBook(bookId)
            override suspend fun listBooks(query: BookListQuery): BookResult<CatalogPage<BookSummary>> = error("Not used")
            override suspend fun listGenres(limit: Int, offset: Int): BookResult<CatalogPage<Genre>> = error("Not used")
            override suspend fun createBook(params: CreateBookParams): BookResult<BookDetail> = error("Not used")
            override suspend fun updateBook(bookId: UUID, params: UpdateBookParams): BookResult<BookDetail> = error("Not used")
            override suspend fun archiveBook(bookId: UUID): BookResult<Unit> = error("Not used")
            override suspend fun restoreBook(bookId: UUID): BookResult<BookDetail> = error("Not used")
        }
        val vm = BookCoverViewModel(fake.uploadBookCover, GetBook(reader))
        onMain { vm.accept(BookCoverIntent.Select(image)); vm.accept(BookCoverIntent.Upload(book.id)) }
        withTimeout(5_000) { while (vm.state.value.error == null) delay(20) }
        assertTrue(vm.state.value.refreshRequired)
        val savedUrl = (fake.catalog.getBook(book.id) as BookResult.Success).value.summary.coverUrl
        assertNotNull(savedUrl)
        fake.failNextCoverUpload(BookCoverUploadResult.NetworkFailure)
        onMain { vm.accept(BookCoverIntent.Upload(book.id)) }
        val effect = withTimeout(5_000) { vm.effects.first() } as BookCoverEffect.Saved
        assertEquals(savedUrl, effect.book.summary.coverUrl)
        assertEquals(BookCoverUploadResult.NetworkFailure, fake.uploadBookCover(book.id, image))
    }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
}
