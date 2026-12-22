package ru.bookio.bookio.presentation.favorites

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.UUID
import ru.bookio.bookio.presentation.catalog.BookCard
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.components.RefreshableList
import ru.bookio.bookio.presentation.ui.theme.*

@Composable fun FavoritesRoute(viewModel: FavoritesViewModel, onCatalog: () -> Unit, onProfile: () -> Unit, onReservations: () -> Unit, onBook: (UUID) -> Unit, onSignInRequired: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.accept(FavoritesIntent.Load); viewModel.effects.collect { if (it is FavoritesEffect.SignInRequired) onSignInRequired() } }
    FavoritesScreen(state, viewModel::accept, onCatalog, onProfile, onReservations, onBook)
}

@Composable fun FavoritesScreen(state: FavoritesState, onIntent: (FavoritesIntent) -> Unit, onCatalog: () -> Unit, onProfile: () -> Unit, onReservations: () -> Unit, onBook: (UUID) -> Unit) {
    val c = bookioCatalogColors()
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        Text(stringResource(R.string.nav_favorites), Modifier.padding(start = 16.dp, top = 20.dp, bottom = 16.dp), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
        RefreshableList(refreshing = state.loading, empty = state.books.isEmpty(), onRefresh = { onIntent(FavoritesIntent.Load) }, modifier = Modifier.weight(1f).fillMaxWidth(), canRefresh = !state.loadingMore) {
            when {
                state.loading && state.books.isEmpty() -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.primary)
                state.error != null && state.books.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(state.error), color = c.text); Spacer(Modifier.height(16.dp)); Button(onClick = { onIntent(FavoritesIntent.Load) }) { Text(stringResource(R.string.ui_povtorit)) }
                }
                state.books.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.ui_v_izbrannom_poka_pusto), color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.ui_dobavlyayte_knigi_iz_kataloga_chtoby_bystro_nahodit_ih), color = c.muted)
                    Spacer(Modifier.height(16.dp)); Button(onClick = onCatalog) { Text(stringResource(R.string.ui_v_katalog)) }
                }
                else -> LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.books, key = { it.id }) { book -> BookCard(book, c) { onBook(book.id) } }
                    if (state.hasMore) item { TextButton(onClick = { onIntent(FavoritesIntent.LoadMore) }, enabled = !state.loadingMore) { Text(if (state.loadingMore) stringResource(R.string.ui_zagruzka) else if (state.error != null) stringResource(R.string.ui_povtorit) else stringResource(R.string.ui_pokazat_eschyo), color = c.accent) } }
                    else if (state.error != null) item { TextButton(onClick = { onIntent(FavoritesIntent.Load) }) { Text(stringResource(R.string.ui_obnovit_spisok), color = c.accent) } }
                }
            }
        }
        BookioNavigationBar(c, onCatalog, onProfile, librarian = false, profileSelected = false, onReservations = onReservations, onFavorites = {}, favoritesSelected = true)
    }
}
