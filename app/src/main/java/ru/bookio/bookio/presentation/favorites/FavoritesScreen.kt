package ru.bookio.bookio.presentation.favorites

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.util.UUID
import ru.bookio.bookio.presentation.catalog.BookCard
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.*

@Composable fun FavoritesRoute(viewModel: FavoritesViewModel, onCatalog: () -> Unit, onProfile: () -> Unit, onReservations: () -> Unit, onBook: (UUID) -> Unit, onSignInRequired: () -> Unit) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) { viewModel.accept(FavoritesIntent.Load); viewModel.effects.collect { if (it is FavoritesEffect.SignInRequired) onSignInRequired() } }
    FavoritesScreen(state, viewModel::accept, onCatalog, onProfile, onReservations, onBook)
}

@Composable fun FavoritesScreen(state: FavoritesState, onIntent: (FavoritesIntent) -> Unit, onCatalog: () -> Unit, onProfile: () -> Unit, onReservations: () -> Unit, onBook: (UUID) -> Unit) {
    val c = bookioCatalogColors()
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        Text("Избранное", Modifier.padding(start = 16.dp, top = 20.dp, bottom = 16.dp), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading && state.books.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.primary)
                state.error != null && state.books.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.error, color = c.text); Spacer(Modifier.height(16.dp)); Button(onClick = { onIntent(FavoritesIntent.Load) }) { Text("Повторить") }
                }
                state.books.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("В избранном пока пусто", color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(8.dp)); Text("Добавляйте книги из каталога, чтобы быстро находить их здесь.", color = c.muted)
                    Spacer(Modifier.height(16.dp)); Button(onClick = onCatalog) { Text("В каталог") }
                }
                else -> LazyVerticalGrid(columns = GridCells.Fixed(2), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.books, key = { it.id }) { book -> BookCard(book, c) { onBook(book.id) } }
                    if (state.hasMore) item { TextButton(onClick = { onIntent(FavoritesIntent.LoadMore) }, enabled = !state.loadingMore) { Text(if (state.loadingMore) "Загрузка…" else if (state.error != null) "Повторить" else "Показать ещё", color = c.accent) } }
                    else if (state.error != null) item { TextButton(onClick = { onIntent(FavoritesIntent.Load) }) { Text("Обновить список", color = c.accent) } }
                }
            }
        }
        BookioNavigationBar(c, onCatalog, onProfile, librarian = false, profileSelected = false, onReservations = onReservations, onFavorites = {}, favoritesSelected = true)
    }
}

@Preview(name = "Избранное — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Избранное — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun FavoritesPreview() { FavoritesScreen(FavoritesState(), {}, {}, {}, {}, {}) }
