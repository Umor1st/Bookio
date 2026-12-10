package ru.bookio.bookio.presentation.catalog

import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.bookio.bookio.domain.model.BookSummary
import ru.bookio.bookio.domain.model.BookStock
import java.util.UUID
import ru.bookio.bookio.presentation.ui.theme.CatalogColors
import ru.bookio.bookio.presentation.ui.theme.BookioTextSize
import ru.bookio.bookio.presentation.ui.theme.BookioFontWeight
import ru.bookio.bookio.presentation.ui.theme.BookioColors
import ru.bookio.bookio.presentation.components.BookioFloatingLabel
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.bookioCatalogColors
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.presentation.bookcovers.SelectedCoverPreview
import ru.bookio.bookio.presentation.bookcovers.RemoteCoverImage

@Composable
fun LibrarianCatalogScreen(state: LibrarianCatalogState, onIntent: (CatalogIntent) -> Unit, onProfile: () -> Unit, onStudents: (() -> Unit)? = null, selectedCover: ((Uri) -> SelectedBookCover)? = null, onRequests: (() -> Unit)? = null, reviews: @Composable (ru.bookio.bookio.domain.model.BookDetail) -> Unit = {}) {
    val c = bookioCatalogColors()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && selectedCover != null && state.form != null && !state.actionBusy && !state.coverRefreshRequired) onIntent(CatalogIntent.SelectCover(selectedCover(uri), uri.toString()))
    }
    val chooseCover = { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }
    BackHandler(enabled = state.details.open || state.form != null || state.archived) {
        if (!state.actionBusy) onIntent(when {
            state.form != null -> CatalogIntent.CloseForm
            state.details.open -> CatalogIntent.CloseBook
            else -> CatalogIntent.SetArchived(false)
        })
    }
    state.actionError?.let { message -> AlertDialog(onDismissRequest = { onIntent(CatalogIntent.DismissActionError) }, text = { Text(message) }, confirmButton = { TextButton(onClick = { onIntent(CatalogIntent.DismissActionError) }) { Text("Понятно") } }) }
    if (state.archiveConfirmation) AlertDialog(onDismissRequest = { onIntent(CatalogIntent.DismissArchive) }, title = { Text("Архивировать книгу?") }, text = { Text("«${state.details.book?.summary?.title.orEmpty()}»\n\nКнига исчезнет из каталога, но история заявок сохранится.") }, confirmButton = { Button(onClick = { onIntent(CatalogIntent.Archive) }, colors = ButtonDefaults.buttonColors(containerColor = BookioColors.error)) { Text("В архив") } }, dismissButton = { TextButton(onClick = { onIntent(CatalogIntent.DismissArchive) }) { Text("Отмена") } })
    CatalogFilters(state.browse, c, onIntent)
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        when {
            state.savedBookPendingCover != null -> CoverAfterCreate(state, c, onIntent, if (selectedCover != null) chooseCover else null)
            state.form != null -> LibrarianBookForm(state, c, onIntent, if (selectedCover != null) chooseCover else null)
            state.details.open -> BookDetailsScreen(state.details, c, onIntent, showEdit = !state.archived, editEnabled = !state.actionBusy, reviews = reviews,
                details = { book ->
                    Text("Экземпляры", color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(color = c.insetSurface, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f)) { Text("Доступно\n${book.summary.stock.availableCopies}", Modifier.padding(12.dp), color = c.accent) }
                        Surface(color = c.insetSurface, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f)) { Text("Выдано\n${book.summary.stock.borrowedCopies}", Modifier.padding(12.dp), color = c.accent) }
                    }
                    Text("Всего: ${book.summary.stock.totalCopies} · Зарезервировано: ${book.summary.stock.reservedCopies}", color = c.muted, fontSize = BookioTextSize.helper)
                },
                actions = { book ->
                    if (!state.archived) {
                        TextButton(onClick = { onIntent(CatalogIntent.ConfirmArchive) }, enabled = !state.actionBusy) { Text("В архив", color = BookioColors.error) }
                    } else Button(onClick = { onIntent(CatalogIntent.RestoreBook) }, enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.actionBusy) "Восстанавливаем…" else "Восстановить") }
                })
            else -> {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (state.archived) "Архив" else "Каталог", Modifier.weight(1f), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                    TextButton(onClick = { onIntent(CatalogIntent.SetArchived(!state.archived)) }) { Text(if (state.archived) "Каталог" else "Архив", color = c.accent) }
                    if (!state.archived) Button(onClick = { onIntent(CatalogIntent.Create) }, colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("+ Добавить") }
                }
                CatalogSearch(state.browse, c, onIntent)
                Spacer(Modifier.height(16.dp))
                CatalogBookGrid(state.browse, c, onIntent, Modifier.weight(1f), librarian = true)
                if (WindowInsets.ime.getBottom(LocalDensity.current) == 0) BookioNavigationBar(c, onCatalog = {}, onProfile = onProfile, librarian = true, profileSelected = false, onStudents = onStudents, onRequests = onRequests)
            }
        }
    }
}

@Composable internal fun LibrarianBookForm(state: LibrarianCatalogState, c: CatalogColors, onIntent: (CatalogIntent) -> Unit, onChooseCover: (() -> Unit)? = null) {
    val form = state.form ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("←", Modifier.clickable(enabled = !state.actionBusy) { onIntent(CatalogIntent.CloseForm) }.padding(end = 20.dp), color = c.accent, fontSize = BookioTextSize.toolbarTitle)
            Text(if (state.editingId == null) "Добавление книги" else "Редактирование книги", color = c.text, fontSize = BookioTextSize.profileName, fontWeight = BookioFontWeight.bold)
        }
        Spacer(Modifier.height(20.dp))
        if (onChooseCover != null) {
            val currentCover = state.details.book?.summary?.coverUrl.takeIf { state.editingId != null }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = c.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.width(72.dp).height(96.dp).semantics { contentDescription = if (state.coverUri == null && currentCover == null) "Добавить обложку" else "Изменить обложку" }.clickable(enabled = !state.actionBusy) { onChooseCover() }) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.coverUri != null) SelectedCoverPreview(state.coverUri, Modifier.fillMaxSize())
                        else if (currentCover != null) RemoteCoverImage(currentCover, form.title, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("+", color = c.accent, fontSize = BookioTextSize.toolbarTitle) } }
                        else Text("+", color = c.accent, fontSize = BookioTextSize.toolbarTitle)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    TextButton(onClick = onChooseCover, enabled = !state.actionBusy) { Text(if (state.coverUri == null && currentCover == null) "Добавить обложку" else "Изменить обложку", color = c.accent) }
                    if (state.coverUri != null) TextButton(onClick = { onIntent(CatalogIntent.RemoveCover) }, enabled = !state.actionBusy) { Text(if (currentCover != null) "Отменить выбор" else "Удалить", color = c.muted) }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
        @Composable fun Field(value: String, label: String, field: BookFormField, change: (String) -> BookForm) {
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val error = if (field in state.touchedFormFields) form.fieldError(field) else null
            OutlinedTextField(value = value, onValueChange = { onIntent(CatalogIntent.ChangeForm(change(it), field)) },
                label = { BookioFloatingLabel(label, focused || value.isNotEmpty(), c.surface) },
                interactionSource = interaction, isError = error != null,
                supportingText = error?.let { { Text(it, color = BookioColors.error) } },
                enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), singleLine = field != BookFormField.DESCRIPTION,
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = c.surface, unfocusedContainerColor = c.surface,
                    disabledContainerColor = c.surface, errorContainerColor = c.surface,
                    focusedTextColor = c.text, unfocusedTextColor = c.text,
                    focusedBorderColor = BookioColors.fieldFocus, unfocusedBorderColor = BookioColors.fieldOutline,
                    errorBorderColor = BookioColors.error, errorLabelColor = BookioColors.error, errorCursorColor = BookioColors.error))
        }
        Field(form.title, "Название", BookFormField.TITLE) { form.copy(title = it) }
        Field(form.authors, "Автор(ы), через запятую", BookFormField.AUTHORS) { form.copy(authors = it) }
        Field(form.genres, "Жанры, через запятую", BookFormField.GENRES) { form.copy(genres = it) }
        Field(form.publisher, "Издательство", BookFormField.PUBLISHER) { form.copy(publisher = it) }
        Field(form.year, "Год издания", BookFormField.YEAR) { form.copy(year = it) }
        Field(form.isbn, "ISBN (необязательно)", BookFormField.ISBN) { form.copy(isbn = it) }
        Field(form.copies, "Количество экземпляров", BookFormField.COPIES) { form.copy(copies = it) }
        Field(form.series, "Серия (необязательно)", BookFormField.SERIES) { form.copy(series = it) }
        Field(form.description, "Аннотация", BookFormField.DESCRIPTION) { form.copy(description = it) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Принимать новые заявки", color = c.text)
            Switch(checked = form.accepting, onCheckedChange = { onIntent(CatalogIntent.ChangeForm(form.copy(accepting = it))) }, enabled = !state.actionBusy)
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = { onIntent(CatalogIntent.SaveBook) }, enabled = !state.actionBusy && form.isValid(), modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.actionBusy) "Сохраняем…" else "Сохранить книгу") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable private fun CoverAfterCreate(state: LibrarianCatalogState, c: CatalogColors, onIntent: (CatalogIntent) -> Unit, onChooseCover: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(if (state.editingId == null) "Добавление книги" else "Редактирование книги", color = c.text, fontSize = BookioTextSize.sectionTitle, fontWeight = BookioFontWeight.bold)
        Spacer(Modifier.height(40.dp))
        Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("Книга сохранена", color = c.text, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(12.dp))
                Text(state.coverFailure ?: if (state.coverRefreshRequired) "Обновляем карточку книги…" else "Загружаем обложку…", color = c.muted)
                if (state.actionBusy) { Spacer(Modifier.height(16.dp)); CircularProgressIndicator(color = c.primary) }
            }
        }
        Spacer(Modifier.weight(1f))
        if (!state.actionBusy) {
            Button(onClick = { onIntent(CatalogIntent.RetryCover) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.coverRefreshRequired) "Обновить карточку" else "Повторить загрузку") }
            if (!state.coverRefreshRequired && onChooseCover != null) TextButton(onClick = onChooseCover, modifier = Modifier.fillMaxWidth()) { Text("Выбрать другое изображение", color = c.accent) }
            TextButton(onClick = { onIntent(CatalogIntent.ContinueWithoutCover) }, modifier = Modifier.fillMaxWidth()) { Text(if (state.coverRefreshRequired || state.editingId != null) "Продолжить" else "Продолжить без обложки", color = c.accent) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Preview(name = "Каталог библиотекаря — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Каталог библиотекаря — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun LibrarianCatalogPreview() {
    val books = listOf("Маленький принц" to "Антуан де Сент-Экзюпери", "Мастер и Маргарита" to "Михаил Булгаков")
        .mapIndexed { index, (title, author) -> BookSummary(UUID(0, index.toLong()), title, listOf(author), emptyList(), null, BookStock(totalCopies = 2), true) }
    LibrarianCatalogScreen(CatalogState(books = books).librarianState(), {}, {})
}

@Preview(name = "Добавление книги с обложкой — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Добавление книги с обложкой — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun LibrarianBookFormCoverPreview() {
    val colors = bookioCatalogColors()
    Box(Modifier.fillMaxSize().background(colors.background)) {
        LibrarianBookForm(CatalogState(form = BookForm()).librarianState(), colors, {}, {})
    }
}

