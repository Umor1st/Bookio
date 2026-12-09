package ru.bookio.bookio.presentation.catalog

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.util.UUID
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.*
import android.net.Uri
import ru.bookio.bookio.domain.repository.SelectedBookCover
// import ru.bookio.bookio.presentation.reviews.* // этап рецензий

@Composable fun CatalogRoute(viewModel: CatalogViewModel, librarian: Boolean, onProfile: () -> Unit, onSignInRequired: () -> Unit, onStudents: (() -> Unit)? = null, onReserve: ((BookSummary) -> Unit)? = null, onReservations: (() -> Unit)? = null, selectedCover: ((Uri) -> SelectedBookCover)? = null, onRequests: (() -> Unit)? = null, onFavorites: (() -> Unit)? = null /* , reviewsViewModel: ReviewsViewModel? = null */) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) { viewModel.accept(CatalogIntent.Retry) }
    LaunchedEffect(viewModel) { viewModel.effects.collect { if (it is CatalogEffect.SignInRequired) onSignInRequired() } }
    /* Подключение рецензий — этап 3.
    LaunchedEffect(reviewsViewModel) { reviewsViewModel?.effects?.collect { effect -> when (effect) {
        ReviewsEffect.SignInRequired -> onSignInRequired()
        is ReviewsEffect.Updated -> viewModel.accept(CatalogIntent.ReviewUpdated(effect.bookId, effect.result))
        is ReviewsEffect.RefreshBook -> if (viewModel.state.value.detail?.summary?.id == effect.bookId) viewModel.accept(CatalogIntent.RetryBook)
    } } }
    val reviews: @Composable (ru.bookio.bookio.domain.model.BookDetail) -> Unit = { book ->
        if (reviewsViewModel != null) {
            val reviewState by reviewsViewModel.state.collectAsState()
            LaunchedEffect(book.summary.id) { reviewsViewModel.accept(ReviewsIntent.OpenBook(book.summary.id)) }
            ReviewsSection(book, if (reviewState.bookId == book.summary.id) reviewState else ReviewsState(loading = true), reviewsViewModel::accept, !librarian)
        }
    }
    */
    val reviews: @Composable (ru.bookio.bookio.domain.model.BookDetail) -> Unit = {}
    if (librarian) LibrarianCatalogScreen(state.librarianState(), viewModel::accept, onProfile, onStudents, selectedCover, onRequests, reviews)
    else CatalogScreen(state.studentState(), viewModel::accept, onProfile, onReserve, onReservations, onFavorites, reviews)
}

@Composable fun CatalogScreen(state: StudentCatalogState, onIntent: (CatalogIntent) -> Unit, onProfile: () -> Unit, onReserve: ((BookSummary) -> Unit)? = null, onReservations: (() -> Unit)? = null, onFavorites: (() -> Unit)? = null, reviews: @Composable (ru.bookio.bookio.domain.model.BookDetail) -> Unit = {}) {
    val c = bookioCatalogColors()
    BackHandler(enabled = state.details.open) { onIntent(CatalogIntent.CloseBook) }
    CatalogFilters(state.browse, c, onIntent)
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        if (state.details.open) {
            Column(Modifier.weight(1f)) {
            // Избранное подключается на этапе 3: showFavorite = true.
            BookDetailsScreen(state.details, c, onIntent, showFavorite = false, reviews = reviews,
                details = { book -> Surface(color = c.insetSurface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) { Text("★ ${book.summary.averageRating ?: "—"}   ·   ${if (book.summary.stock.availableCopies > 0) "В наличии: ${book.summary.stock.availableCopies}" else "Нет свободных экземпляров"}", Modifier.padding(10.dp), color = c.accent) } },
                actions = { book ->
                    Button(onClick = { onReserve?.invoke(book.summary) }, enabled = onReserve != null && book.summary.acceptingReservations && book.summary.stock.availableCopies > 0, modifier = Modifier.fillMaxWidth()) { Text(if (!book.summary.acceptingReservations || book.summary.stock.availableCopies <= 0) "Недоступно" else "Забронировать") }
                    Spacer(Modifier.height(8.dp))
                    if (!book.summary.acceptingReservations || book.summary.stock.availableCopies <= 0) Text(if (!book.summary.acceptingReservations) "Бронирование приостановлено библиотекарем" else "Нет свободных экземпляров книги", color = c.muted, fontSize = BookioTextSize.helper)
                })
            }
            BookioNavigationBar(c, onCatalog = { onIntent(CatalogIntent.CloseBook) }, onProfile = onProfile, librarian = false, profileSelected = false, onReservations = onReservations, onFavorites = onFavorites)
        } else {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Каталог", Modifier.weight(1f), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
            }
            CatalogSearch(state.browse, c, onIntent)
            Spacer(Modifier.height(16.dp))
            CatalogBookGrid(state.browse, c, onIntent, Modifier.weight(1f))
            if (WindowInsets.ime.getBottom(LocalDensity.current) == 0) BookioNavigationBar(c, onCatalog = {}, onProfile = onProfile, librarian = false, profileSelected = false, onReservations = onReservations, onFavorites = onFavorites)
        }
    }
}

@Preview(name = "Каталог ученика — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Каталог ученика — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun CatalogPreview() {
    val books = listOf("Маленький принц" to "Антуан де Сент-Экзюпери", "Мастер и Маргарита" to "Михаил Булгаков")
        .mapIndexed { index, (title, author) -> BookSummary(UUID(0, index.toLong()), title, listOf(author), emptyList(), null, BookStock(totalCopies = 2), true) }
    CatalogScreen(CatalogState(books = books).studentState(), {}, {})
}
