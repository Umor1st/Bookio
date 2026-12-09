package ru.bookio.bookio.presentation.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.di.FakeAuthRepository
import ru.bookio.bookio.di.FakeCatalogDependencies
import ru.bookio.bookio.di.defaultFakeBooks
import ru.bookio.bookio.domain.repository.*

@RunWith(AndroidJUnit4::class)
class EditBookCoverTest {
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(20) }
    @Test fun editSavesBookAndRetriesCover() = runBlocking {
        val auth = FakeAuthRepository()
        assertTrue(auth.login(LoginParams("librarian", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
        val fake = FakeCatalogDependencies(auth)
        val d = fake.catalog
        val id = defaultFakeBooks().first().summary.id
        val image = SelectedBookCover { error("Fake does not read image") }
        lateinit var vm: CatalogViewModel
        onMain { vm = CatalogViewModel(d.listBooks, d.getBook, d.listGenres, d.createBook, d.updateBook, d.archiveBook, d.restoreBook, fake.uploadBookCover); vm.accept(CatalogIntent.OpenBook(id)) }
        waitUntil { vm.state.value.detail != null }
        onMain { vm.accept(CatalogIntent.Edit) }
        val form = vm.state.value.form!!
        fake.failNextCoverUpload(BookCoverUploadResult.NetworkFailure)
        onMain { vm.accept(CatalogIntent.ChangeForm(form.copy(title = "Новое название"))); vm.accept(CatalogIntent.SelectCover(image, "content://test/cover")); vm.accept(CatalogIntent.SaveBook) }
        waitUntil { !vm.state.value.actionBusy && vm.state.value.coverFailure != null }
        assertEquals("Новое название", (d.getBook(id) as BookResult.Success).value.summary.title)
        assertNotNull(vm.state.value.savedBookPendingCover)
        onMain { vm.accept(CatalogIntent.RetryCover) }
        waitUntil { !vm.state.value.actionBusy && vm.state.value.savedBookPendingCover == null && vm.state.value.form == null }
        assertNotNull(vm.state.value.detail?.summary?.coverUrl)
        assertEquals("Новое название", vm.state.value.detail?.summary?.title)
    }
}
