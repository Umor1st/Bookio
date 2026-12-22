package ru.bookio.bookio.presentation.favorites

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.domain.usecase.AddFavorite
import ru.bookio.bookio.domain.usecase.ArchiveBook
import ru.bookio.bookio.domain.usecase.CreateBook
import ru.bookio.bookio.domain.usecase.GetBook
import ru.bookio.bookio.domain.usecase.ListBooks
import ru.bookio.bookio.domain.usecase.ListFavorites
import ru.bookio.bookio.domain.usecase.ListGenres
import ru.bookio.bookio.domain.usecase.Login
import ru.bookio.bookio.domain.usecase.RemoveFavorite
import ru.bookio.bookio.domain.usecase.RestoreBook
import ru.bookio.bookio.domain.usecase.UpdateBook
import ru.bookio.bookio.domain.usecase.UploadBookCover
import ru.bookio.bookio.fixtures.FakeAuthRepository
import ru.bookio.bookio.fixtures.FakeCatalogFixture
import ru.bookio.bookio.presentation.catalog.CatalogIntent
import ru.bookio.bookio.presentation.catalog.CatalogViewModel
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class FavoritesFlowTest {
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(predicate: () -> Boolean) = withTimeout(10_000.milliseconds) { while (!predicate()) delay(
        20.milliseconds
    ) }

    @Test fun changingFavoriteFromBookUpdatesServerList() = runBlocking {
        val auth = FakeAuthRepository()
        assertTrue(Login(auth)(LoginParams("student", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
        val fake = FakeCatalogFixture(auth)
        val bookRepository = fake.bookRepository
        val book = (ListBooks(bookRepository)() as BookResult.Success).value.items.first()
        lateinit var catalog: CatalogViewModel
        lateinit var favorites: FavoritesViewModel
        onMain {
            catalog = CatalogViewModel(ListBooks(bookRepository), GetBook(bookRepository), ListGenres(bookRepository), CreateBook(bookRepository), UpdateBook(bookRepository), ArchiveBook(bookRepository), RestoreBook(bookRepository), UploadBookCover(fake.bookRepository), AddFavorite(fake.bookRepository), RemoveFavorite(fake.bookRepository))
            favorites = FavoritesViewModel(ListFavorites(fake.bookRepository))
            catalog.accept(CatalogIntent.OpenBook(book.id))
        }
        waitUntil { catalog.state.value.detail != null }
        assertFalse(catalog.state.value.detail!!.isFavorite)
        onMain { catalog.accept(CatalogIntent.ToggleFavorite) }
        waitUntil { !catalog.state.value.favoriteBusy && catalog.state.value.detail?.isFavorite == true }
        onMain { favorites.accept(FavoritesIntent.Load) }
        waitUntil { !favorites.state.value.loading && favorites.state.value.books.any { it.id == book.id } }
        onMain { catalog.accept(CatalogIntent.ToggleFavorite) }
        waitUntil { !catalog.state.value.favoriteBusy && catalog.state.value.detail?.isFavorite == false }
        onMain { favorites.accept(FavoritesIntent.Load) }
        waitUntil { !favorites.state.value.loading && favorites.state.value.books.none { it.id == book.id } }
    }
}
