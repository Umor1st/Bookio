package ru.bookio.bookio.presentation.catalog

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.presentation.ui.theme.*

@Composable internal fun BookDetailsScreen(state: BookDetailsState, c: CatalogColors, onIntent: (CatalogIntent) -> Unit, showFavorite: Boolean = false, showEdit: Boolean = false, editEnabled: Boolean = true, reviews: @Composable (BookDetail) -> Unit = {}, details: @Composable ColumnScope.(BookDetail) -> Unit, actions: @Composable ColumnScope.(BookDetail) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("←", Modifier.clickable { onIntent(CatalogIntent.CloseBook) }.padding(end = 20.dp), color = c.accent, fontSize = BookioTextSize.toolbarTitle)
        Text(stringResource(R.string.ui_o_knige), modifier = Modifier.weight(1f), color = c.text, fontSize = BookioTextSize.sectionTitle, fontWeight = BookioFontWeight.semibold)
        if (showFavorite && state.book != null) {
            val favorite = state.book.isFavorite
            val favoriteDescription = stringResource(if (favorite) R.string.a11y_remove_favorite else R.string.a11y_add_favorite)
            IconButton(onClick = { onIntent(CatalogIntent.ToggleFavorite) }, enabled = !state.favoriteBusy, modifier = Modifier.size(40.dp).semantics { contentDescription = favoriteDescription }) {
                if (state.favoriteBusy) CircularProgressIndicator(Modifier.size(20.dp), color = c.accent, strokeWidth = 2.dp)
                else Canvas(Modifier.size(20.dp)) {
                    val bookmark = Path().apply {
                        moveTo(size.width * .2f, size.height * .1f)
                        lineTo(size.width * .8f, size.height * .1f)
                        lineTo(size.width * .8f, size.height * .9f)
                        lineTo(size.width * .5f, size.height * .7f)
                        lineTo(size.width * .2f, size.height * .9f)
                        close()
                    }
                    if (favorite) drawPath(bookmark, c.accent) else drawPath(bookmark, c.accent, style = Stroke(1.7.dp.toPx()))
                }
            }
        }
        if (showEdit && state.book != null) {
            val editDescription = stringResource(R.string.a11y_edit_book)
            IconButton(onClick = { onIntent(CatalogIntent.Edit) }, enabled = editEnabled, modifier = Modifier.size(40.dp).semantics { contentDescription = editDescription }) {
                Canvas(Modifier.size(20.dp)) {
                    val pencil = Path().apply {
                        moveTo(size.width * .16f, size.height * .24f)
                        lineTo(size.width * .29f, size.height * .11f)
                        lineTo(size.width * .76f, size.height * .58f)
                        lineTo(size.width * .86f, size.height * .84f)
                        lineTo(size.width * .60f, size.height * .74f)
                        close()
                    }
                    drawPath(pencil, c.accent, style = Stroke(1.5.dp.toPx()))
                    drawLine(c.accent, Offset(size.width * .23f, size.height * .18f), Offset(size.width * .68f, size.height * .63f), strokeWidth = 1.dp.toPx())
                }
            }
        }
    }
    state.favoriteError?.let { Text(stringResource(it), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = BookioColors.error) }
    when {
        state.loading -> CatalogLoading(c)
        state.error != null -> CatalogError(state.error, c) { onIntent(CatalogIntent.RetryBook) }
        state.book != null -> {
            val book = state.book
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BookCover(book.summary, Modifier.width(164.dp).height(216.dp))
                Spacer(Modifier.height(12.dp))
                Surface(color = c.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(book.summary.title, color = c.text, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.title)
                        Text(book.summary.authors.joinToString(", "), color = c.muted, fontSize = BookioTextSize.bodySmall)
                        book.series?.takeIf { it.isNotBlank() }?.let { Text(stringResource(R.string.ui_seriya, it.toString()), color = c.muted, fontSize = BookioTextSize.bodySmall) }
                        Spacer(Modifier.height(14.dp)); details(book)
                        Spacer(Modifier.height(20.dp)); Text(stringResource(R.string.ui_o_knige), color = c.text, fontWeight = BookioFontWeight.bold)
                        Spacer(Modifier.height(8.dp)); Text(book.description ?: stringResource(R.string.ui_opisanie_poka_ne_dobavleno), color = c.muted)
                        Spacer(Modifier.height(20.dp)); Text(stringResource(R.string.book_metadata, book.summary.genres.joinToString(", ").ifEmpty { "—" }, book.publisher, book.publicationYear.toString()), color = c.text)
                    }
                }
                Spacer(Modifier.height(24.dp)); actions(book)
                Spacer(Modifier.height(24.dp))
                reviews(book)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

