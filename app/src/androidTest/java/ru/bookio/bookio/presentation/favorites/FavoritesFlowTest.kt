package ru.bookio.bookio.presentation.favorites

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.bookio.bookio.di.AuthDependencies
import ru.bookio.bookio.di.FakeAuthRepository
import ru.bookio.bookio.di.FakeCatalogDependencies
import ru.bookio.bookio.domain.repository.AuthResult
import ru.bookio.bookio.domain.repository.BookResult
import ru.bookio.bookio.domain.repository.LoginParams
import ru.bookio.bookio.presentation.catalog.CatalogIntent
import ru.bookio.bookio.presentation.catalog.CatalogViewModel

@RunWith(AndroidJUnit4::class)
class FavoritesFlowTest {
    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private suspend fun waitUntil(predicate: () -> Boolean) = withTimeout(10_000) { while (!predicate()) delay(20) }

    @Test fun changingFavoriteFromBookUpdatesServerList() = runBlocking {
        val auth = FakeAuthRepository()
        assertTrue(AuthDependencies(auth).login(LoginParams("student", FakeAuthRepository.FAKE_PASSWORD)) is AuthResult.Success)
        val fake = FakeCatalogDependencies(auth)
        val d = fake.catalog
        val book = (d.listBooks() as BookResult.Success).value.items.first()
        lateinit var catalog: CatalogViewModel
        lateinit var favorites: FavoritesViewModel
        onMain {
            catalog = CatalogViewModel(d.listBooks, d.getBook, d.listGenres, d.createBook, d.updateBook, d.archiveBook, d.restoreBook, fake.uploadBookCover, fake.favorites.addFavorite, fake.favorites.removeFavorite)
            favorites = FavoritesViewModel(fake.favorites.listFavorites)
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
