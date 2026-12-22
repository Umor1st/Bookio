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
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.UploadBookCover
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class BookCoverViewModelTest {
    private val authRepository = FakeAuthRepository()
    private val fake = FakeCatalogFixture(authRepository)
    private val image = SelectedBookCover { error("Fake does not read image bytes") }

    @Test fun failedUploadCanBeRetriedWithoutLosingSelection() = runBlocking {
        Login(authRepository)(LoginParams("librarian", FakeAuthRepository.FAKE_PASSWORD))
        val book = (ListBooks(fake.bookRepository)() as BookResult.Success).value.items.first()
        val vm = BookCoverViewModel(UploadBookCover(fake.bookRepository), GetBook(fake.bookRepository))
        fake.bookRepository.failNextCoverUpload(BookCoverUploadResult.NetworkFailure)
        onMain { vm.accept(BookCoverIntent.Select(image)); vm.accept(BookCoverIntent.Upload(book.id)) }
        withTimeout(5_000.milliseconds) { while (vm.state.value.error == null) delay(20.milliseconds) }
        assertTrue(vm.state.value.selected)
        assertFalse(vm.state.value.refreshRequired)
        onMain { vm.accept(BookCoverIntent.Upload(book.id)) }
        val effect = withTimeout(5_000.milliseconds) { vm.effects.first() }
        assertNotNull((effect as BookCoverEffect.Saved).book.summary.coverUrl)
    }

    @Test fun afterUploadSuccessRefreshRetryDoesNotUploadAgain() = runBlocking {
        Login(authRepository)(LoginParams("librarian", FakeAuthRepository.FAKE_PASSWORD))
        val book = (ListBooks(fake.bookRepository)() as BookResult.Success).value.items.first()
        var failRead = true
        val reader = object : BookRepository {
            override suspend fun getBook(bookId: UUID): BookResult<BookDetail> = if (failRead) {
                failRead = false
                BookResult.Failure(BookError.TemporaryFailure)
            } else GetBook(fake.bookRepository)(bookId)
            override suspend fun listBooks(query: BookListQuery): BookResult<CatalogPage<BookSummary>> = error("Not used")
            override suspend fun listGenres(limit: Int, offset: Int): BookResult<CatalogPage<Genre>> = error("Not used")
            override suspend fun createBook(params: CreateBookParams): BookResult<BookDetail> = error("Not used")
            override suspend fun updateBook(bookId: UUID, params: UpdateBookParams): BookResult<BookDetail> = error("Not used")
            override suspend fun archiveBook(bookId: UUID): BookResult<Unit> = error("Not used")
            override suspend fun restoreBook(bookId: UUID): BookResult<BookDetail> = error("Not used")
        }
        val vm = BookCoverViewModel(UploadBookCover(fake.bookRepository), GetBook(reader))
        onMain { vm.accept(BookCoverIntent.Select(image)); vm.accept(BookCoverIntent.Upload(book.id)) }
        withTimeout(5_000.milliseconds) { while (vm.state.value.error == null) delay(20.milliseconds) }
        assertTrue(vm.state.value.refreshRequired)
        val savedUrl = (GetBook(fake.bookRepository)(book.id) as BookResult.Success).value.summary.coverUrl
        assertNotNull(savedUrl)
        fake.bookRepository.failNextCoverUpload(BookCoverUploadResult.NetworkFailure)
        onMain { vm.accept(BookCoverIntent.Upload(book.id)) }
        val effect = withTimeout(5_000.milliseconds) { vm.effects.first() } as BookCoverEffect.Saved
        assertEquals(savedUrl, effect.book.summary.coverUrl)
        assertEquals(BookCoverUploadResult.NetworkFailure, UploadBookCover(fake.bookRepository)(book.id, image))
    }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
}
