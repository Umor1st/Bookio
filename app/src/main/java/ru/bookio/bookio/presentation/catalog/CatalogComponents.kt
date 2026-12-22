package ru.bookio.bookio.presentation.catalog

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.presentation.ui.theme.*
import ru.bookio.bookio.domain.repository.BookSort
import ru.bookio.bookio.presentation.components.RefreshableList

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun CatalogFilters(state: CatalogBrowseState, c: CatalogColors, onIntent: (CatalogIntent) -> Unit) {
    if (!state.filtersOpen) return
    var author by remember { mutableStateOf(state.author) }
    var year by remember { mutableStateOf(state.year) }
    var publisher by remember { mutableStateOf(state.publisher) }
    var selectedGenres by remember { mutableStateOf(state.selectedGenres) }
    var genreText by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = { onIntent(CatalogIntent.CloseFilters) }, containerColor = c.surface) {
        val darkTheme = isSystemInDarkTheme()
        val fieldColors = if (darkTheme) OutlinedTextFieldDefaults.colors(
            focusedTextColor = c.text, unfocusedTextColor = c.text,
            focusedLabelColor = c.text, unfocusedLabelColor = c.text,
            focusedTrailingIconColor = c.text, unfocusedTrailingIconColor = c.text,
            cursorColor = c.accent,
        ) else OutlinedTextFieldDefaults.colors()
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_filtry), modifier = Modifier.weight(1f), color = c.text, fontSize = BookioTextSize.sheetTitle, fontWeight = BookioFontWeight.bold)
                TextButton(onClick = { onIntent(CatalogIntent.CloseFilters) }) { Text("×", color = c.text) }
            }
            Spacer(Modifier.height(16.dp))
            var expanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(value = genreText, onValueChange = { genreText = it; expanded = true }, singleLine = true,
                    label = { Text(stringResource(R.string.ui_zhanry)) }, placeholder = { Text(stringResource(R.string.ui_nayti_ili_vybrat_zhanry)) }, modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable), trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) }, colors = fieldColors)
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = if (darkTheme) c.surface else MaterialTheme.colorScheme.surfaceContainer) {
                    val suggestions = genreSuggestions(state.genres, genreText)
                    if (state.genresLoading) DropdownMenuItem(text = { Text(stringResource(R.string.ui_zagruzhaem_zhanry), color = c.muted) }, onClick = {}, enabled = false)
                    if (state.genresError) DropdownMenuItem(text = { Text(stringResource(R.string.ui_ne_udalos_zagruzit_zhanry_povtorit), color = c.text) }, onClick = { onIntent(CatalogIntent.RetryGenres) })
                    if (suggestions.isEmpty() && !state.genresLoading && !state.genresError) DropdownMenuItem(text = { Text(stringResource(R.string.ui_zhanry_ne_naydeny), color = c.muted) }, onClick = {}, enabled = false)
                    suggestions.forEach { item -> DropdownMenuItem(
                        text = { Text(item.name, color = c.text) },
                        leadingIcon = { Checkbox(checked = item.id in selectedGenres, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = c.primary)) },
                        onClick = { selectedGenres = if (item.id in selectedGenres) selectedGenres - item.id else selectedGenres + item.id },
                    ) }
                }
            }
            if (selectedGenres.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.genres.filter { it.id in selectedGenres }.forEach { item ->
                        AssistChip(onClick = { selectedGenres = selectedGenres - item.id }, label = { Text("${item.name} ×") })
                    }
                }
            }
            OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text(stringResource(R.string.ui_avtor)) }, modifier = Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors)
            OutlinedTextField(value = year, onValueChange = { year = it.filter(Char::isDigit).take(4) }, label = { Text(stringResource(R.string.ui_god_vypuska)) }, modifier = Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors)
            OutlinedTextField(value = publisher, onValueChange = { publisher = it }, label = { Text(stringResource(R.string.ui_izdatelstvo)) }, modifier = Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors)
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { author = ""; year = ""; publisher = ""; selectedGenres = emptySet(); genreText = ""; onIntent(CatalogIntent.Reset) }) { Text(stringResource(R.string.ui_sbrosit), color = c.accent) }
                Button(onClick = { onIntent(CatalogIntent.Author(author)); onIntent(CatalogIntent.Year(year)); onIntent(CatalogIntent.Publisher(publisher)); onIntent(CatalogIntent.Genres(selectedGenres)); onIntent(CatalogIntent.ApplyFilters) }, colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_primenit)) }
            }
        }
    }
}

@Composable internal fun CatalogSearch(state: CatalogBrowseState, c: CatalogColors, onIntent: (CatalogIntent) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(c.surface, RoundedCornerShape(50)), verticalAlignment = Alignment.CenterVertically) {
        TextField(value = state.search, onValueChange = { onIntent(CatalogIntent.Search(it)) }, modifier = Modifier.weight(1f), singleLine = true,
            placeholder = { Text(stringResource(R.string.ui_nazvanie_ili_avtor), fontSize = BookioTextSize.bodySmall) }, leadingIcon = { CatalogSearchIcon(c.accent, Modifier.size(20.dp)) },
            colors = TextFieldDefaults.colors(focusedContainerColor = BookioColors.transparent, unfocusedContainerColor = BookioColors.transparent, focusedIndicatorColor = BookioColors.transparent, unfocusedIndicatorColor = BookioColors.transparent, focusedTextColor = c.text, unfocusedTextColor = c.text))
        val filterDescription = stringResource(R.string.a11y_catalog_filters)
        IconButton(onClick = { onIntent(CatalogIntent.OpenFilters) }, modifier = Modifier.semantics { contentDescription = filterDescription }) { CatalogFilterIcon(c.accent) }
        val sortDescription = when (state.sort) {
            BookSort.DEFAULT -> stringResource(R.string.a11y_sort_default)
            BookSort.RATING_DESC -> stringResource(R.string.a11y_sort_rating_descending)
            BookSort.RATING_ASC -> stringResource(R.string.a11y_sort_rating_ascending)
        }
        IconButton(onClick = { onIntent(CatalogIntent.CycleSort) }, modifier = Modifier.semantics { contentDescription = sortDescription }) { CatalogSortIcon(c.accent, state.sort) }
    }
}

@Composable internal fun CatalogBookGrid(state: CatalogBrowseState, c: CatalogColors, onIntent: (CatalogIntent) -> Unit, modifier: Modifier = Modifier, librarian: Boolean = false) {
    RefreshableList(refreshing = state.loading, empty = state.books.isEmpty(), onRefresh = { onIntent(CatalogIntent.Retry) }, modifier = modifier.fillMaxWidth(), canRefresh = !state.loadingMore) {
        when {
            state.loading -> CatalogLoading(c)
            state.error != null && state.books.isEmpty() -> CatalogError(state.error, c) { onIntent(CatalogIntent.Retry) }
            state.books.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CatalogSearchIcon(c.accent, Modifier.size(24.dp)); Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.ui_knigi_ne_naydeny), color = c.text, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.sectionTitle)
                Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.ui_poprobuyte_izmenit_poiskovyy_zapros_ili_sbrosit_filtry), color = c.muted, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp)); Button(onClick = { onIntent(CatalogIntent.Reset) }, colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_sbrosit_filtry)) }
            }
            else -> LazyVerticalGrid(columns = GridCells.Fixed(2), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.books, key = { it.id }) { book -> BookCard(book, c, librarian) { onIntent(CatalogIntent.OpenBook(book.id)) } }
                if (state.hasMore || state.error != null) item(span = { GridItemSpan(2) }) {
                    TextButton(onClick = { onIntent(if (state.error != null) CatalogIntent.Retry else CatalogIntent.LoadMore) }, enabled = !state.loadingMore, modifier = Modifier.fillMaxWidth()) { Text(if (state.loadingMore) stringResource(R.string.ui_zagruzka) else if (state.error != null) stringResource(R.string.ui_povtorit) else stringResource(R.string.ui_pokazat_eschyo), color = c.accent) }
                }
            }
        }
    }
}

@Composable private fun CatalogSearchIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = 2.dp.toPx()
        drawCircle(color, radius = size.minDimension * .27f, center = Offset(size.width * .42f, size.height * .42f), style = Stroke(stroke))
        drawLine(color, Offset(size.width * .62f, size.height * .62f), Offset(size.width * .83f, size.height * .83f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable private fun CatalogFilterIcon(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val stroke = 2.dp.toPx()
        val topLeft = Offset(size.width * .14f, size.height * .18f)
        val topRight = Offset(size.width * .86f, size.height * .18f)
        val neckLeft = Offset(size.width * .42f, size.height * .52f)
        val neckRight = Offset(size.width * .58f, size.height * .52f)
        drawLine(color, topLeft, topRight, stroke, cap = StrokeCap.Round)
        drawLine(color, topLeft, neckLeft, stroke, cap = StrokeCap.Round)
        drawLine(color, topRight, neckRight, stroke, cap = StrokeCap.Round)
        drawLine(color, neckLeft, Offset(size.width * .42f, size.height * .82f), stroke, cap = StrokeCap.Round)
        drawLine(color, neckRight, Offset(size.width * .58f, size.height * .73f), stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(size.width * .42f, size.height * .82f), Offset(size.width * .58f, size.height * .73f), stroke, cap = StrokeCap.Round)
    }
}

@Composable private fun CatalogSortIcon(color: Color, sort: BookSort) {
    Canvas(Modifier.size(20.dp)) {
        val stroke = 2.dp.toPx()
        val lengths = if (sort == BookSort.RATING_ASC) listOf(.35f, .55f, .75f) else listOf(.75f, .55f, .35f)
        lengths.forEachIndexed { index, length ->
            val y = size.height * (.27f + index * .22f)
            drawLine(color, Offset(size.width * .15f, y), Offset(size.width * ( .15f + length), y), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        if (sort != BookSort.DEFAULT) drawCircle(color, radius = 1.5.dp.toPx(), center = Offset(size.width * .86f, size.height * .8f))
    }
}

@Composable internal fun CatalogLoading(c: CatalogColors) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) } }
@Composable internal fun CatalogError(message: Int, c: CatalogColors, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.Center) {
        Surface(color = c.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.heightIn(min = 180.dp).padding(20.dp)) {
                Text(stringResource(R.string.ui_ne_udalos_zagruzit_katalog), color = c.text, fontSize = BookioTextSize.sectionTitle, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(16.dp))
                Text(stringResource(message), color = c.muted)
            }
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = retry, modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_povtorit)) }
    }
}
