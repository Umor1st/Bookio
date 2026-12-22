package ru.bookio.bookio.presentation.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.repository.*
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CreateBook
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListGenres
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.domain.usecase.UpdateBook
import ru.bookio.bookio.domain.usecase.UploadBookCover
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.fixtures.defaultFakeBooks
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class EditBookCoverTest {
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(10_000.milliseconds) { while (!condition()) delay(
        20.milliseconds
    ) }
    @Test fun editSavesBookAndRetriesCover() = runBlocking {
        val auth = FakeAuthRepository()
        assertTrue(auth.login(LoginParams("librarian", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
        val fake = FakeCatalogFixture(auth)
        val bookRepository = fake.bookRepository
        val id = defaultFakeBooks().first().summary.id
        val image = SelectedBookCover { error("Fake does not read image") }
        lateinit var vm: CatalogViewModel
        onMain { vm = CatalogViewModel(ListBooks(bookRepository), GetBook(bookRepository), ListGenres(bookRepository), CreateBook(bookRepository), UpdateBook(bookRepository), ArchiveBook(bookRepository), RestoreBook(bookRepository), UploadBookCover(fake.bookRepository)); vm.accept(CatalogIntent.OpenBook(id)) }
        waitUntil { vm.state.value.detail != null }
        onMain { vm.accept(CatalogIntent.Edit) }
        val form = vm.state.value.form!!
        fake.bookRepository.failNextCoverUpload(BookCoverUploadResult.NetworkFailure)
        onMain { vm.accept(CatalogIntent.ChangeForm(form.copy(title = "Новое название"))); vm.accept(CatalogIntent.SelectCover(image, "content://test/cover")); vm.accept(CatalogIntent.SaveBook) }
        waitUntil { !vm.state.value.actionBusy && vm.state.value.coverFailure != null }
        assertEquals("Новое название", (GetBook(bookRepository)(id) as BookResult.Success).value.summary.title)
        assertNotNull(vm.state.value.savedBookPendingCover)
        onMain { vm.accept(CatalogIntent.RetryCover) }
        waitUntil { !vm.state.value.actionBusy && vm.state.value.savedBookPendingCover == null && vm.state.value.form == null }
        assertNotNull(vm.state.value.detail?.summary?.coverUrl)
        assertEquals("Новое название", vm.state.value.detail?.summary?.title)
    }
}
