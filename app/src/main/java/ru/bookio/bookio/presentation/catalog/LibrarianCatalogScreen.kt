package ru.bookio.bookio.presentation.catalog

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
    state.actionError?.let { message -> AlertDialog(onDismissRequest = { onIntent(CatalogIntent.DismissActionError) }, text = { Text(stringResource(message)) }, confirmButton = { TextButton(onClick = { onIntent(CatalogIntent.DismissActionError) }) { Text(stringResource(R.string.ui_ponyatno)) } }) }
    if (state.archiveConfirmation) AlertDialog(onDismissRequest = { onIntent(CatalogIntent.DismissArchive) }, title = { Text(stringResource(R.string.ui_arhivirovat_knigu)) }, text = { Text(stringResource(R.string.book_archive_confirmation, state.details.book?.summary?.title.orEmpty())) }, confirmButton = { Button(onClick = { onIntent(CatalogIntent.Archive) }, colors = ButtonDefaults.buttonColors(containerColor = BookioColors.error)) { Text(stringResource(R.string.ui_v_arhiv)) } }, dismissButton = { TextButton(onClick = { onIntent(CatalogIntent.DismissArchive) }) { Text(stringResource(R.string.ui_otmena)) } })
    CatalogFilters(state.browse, c, onIntent)
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        when {
            state.savedBookPendingCover != null -> CoverAfterCreate(state, c, onIntent, if (selectedCover != null) chooseCover else null)
            state.form != null -> LibrarianBookForm(state, c, onIntent, if (selectedCover != null) chooseCover else null)
            state.details.open -> BookDetailsScreen(state.details, c, onIntent, showEdit = !state.archived, editEnabled = !state.actionBusy, reviews = reviews,
                details = { book ->
                    Text(stringResource(R.string.ui_ekzemplyary), color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(color = c.insetSurface, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.book_stock_available, book.summary.stock.availableCopies.toString()), Modifier.padding(12.dp), color = c.accent) }
                        Surface(color = c.insetSurface, shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.book_stock_borrowed, book.summary.stock.borrowedCopies.toString()), Modifier.padding(12.dp), color = c.accent) }
                    }
                    Text(stringResource(R.string.ui_vsego_zarezervirovano, book.summary.stock.totalCopies.toString(), book.summary.stock.reservedCopies.toString()), color = c.muted, fontSize = BookioTextSize.helper)
                },
                actions = { book ->
                    if (!state.archived) {
                        TextButton(onClick = { onIntent(CatalogIntent.ConfirmArchive) }, enabled = !state.actionBusy) { Text(stringResource(R.string.ui_v_arhiv), color = BookioColors.error) }
                    } else Button(onClick = { onIntent(CatalogIntent.RestoreBook) }, enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.actionBusy) stringResource(R.string.ui_vosstanavlivaem) else stringResource(R.string.ui_vosstanovit)) }
                })
            else -> {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (state.archived) stringResource(R.string.ui_arhiv) else stringResource(R.string.nav_catalog), Modifier.weight(1f), color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                    TextButton(onClick = { onIntent(CatalogIntent.SetArchived(!state.archived)) }) { Text(if (state.archived) stringResource(R.string.nav_catalog) else stringResource(R.string.ui_arhiv), color = c.accent) }
                    if (!state.archived) Button(onClick = { onIntent(CatalogIntent.Create) }, colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(stringResource(R.string.ui_dobavit)) }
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
            Text(if (state.editingId == null) stringResource(R.string.ui_dobavlenie_knigi) else stringResource(R.string.ui_redaktirovanie_knigi), color = c.text, fontSize = BookioTextSize.profileName, fontWeight = BookioFontWeight.bold)
        }
        Spacer(Modifier.height(20.dp))
        if (onChooseCover != null) {
            val currentCover = state.details.book?.summary?.coverUrl.takeIf { state.editingId != null }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val coverDescription = stringResource(if (state.coverUri == null && currentCover == null) R.string.ui_dobavit_oblozhku else R.string.ui_izmenit_oblozhku)
                Surface(color = c.surface, shape = RoundedCornerShape(8.dp), modifier = Modifier.width(72.dp).height(96.dp).semantics { contentDescription = coverDescription }.clickable(enabled = !state.actionBusy) { onChooseCover() }) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.coverUri != null) SelectedCoverPreview(state.coverUri, Modifier.fillMaxSize())
                        else if (currentCover != null) RemoteCoverImage(currentCover, form.title, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("+", color = c.accent, fontSize = BookioTextSize.toolbarTitle) } }
                        else Text("+", color = c.accent, fontSize = BookioTextSize.toolbarTitle)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    TextButton(onClick = onChooseCover, enabled = !state.actionBusy) { Text(if (state.coverUri == null && currentCover == null) stringResource(R.string.ui_dobavit_oblozhku) else stringResource(R.string.ui_izmenit_oblozhku), color = c.accent) }
                    if (state.coverUri != null) TextButton(onClick = { onIntent(CatalogIntent.RemoveCover) }, enabled = !state.actionBusy) { Text(if (currentCover != null) stringResource(R.string.ui_otmenit_vybor) else stringResource(R.string.ui_udalit), color = c.muted) }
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
                supportingText = error?.let { { Text(stringResource(it), color = BookioColors.error) } },
                enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), singleLine = field != BookFormField.DESCRIPTION,
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = c.surface, unfocusedContainerColor = c.surface,
                    disabledContainerColor = c.surface, errorContainerColor = c.surface,
                    focusedTextColor = c.text, unfocusedTextColor = c.text,
                    focusedBorderColor = BookioColors.fieldFocus, unfocusedBorderColor = BookioColors.fieldOutline,
                    errorBorderColor = BookioColors.error, errorLabelColor = BookioColors.error, errorCursorColor = BookioColors.error))
        }
        Field(form.title, stringResource(R.string.ui_nazvanie), BookFormField.TITLE) { form.copy(title = it) }
        Field(form.authors, stringResource(R.string.ui_avtor_y_cherez_zapyatuyu), BookFormField.AUTHORS) { form.copy(authors = it) }
        Field(form.genres, stringResource(R.string.ui_zhanry_cherez_zapyatuyu), BookFormField.GENRES) { form.copy(genres = it) }
        Field(form.publisher, stringResource(R.string.ui_izdatelstvo), BookFormField.PUBLISHER) { form.copy(publisher = it) }
        Field(form.year, stringResource(R.string.ui_god_izdaniya), BookFormField.YEAR) { form.copy(year = it) }
        Field(form.isbn, stringResource(R.string.ui_isbn_neobyazatelno), BookFormField.ISBN) { form.copy(isbn = it) }
        Field(form.copies, stringResource(R.string.ui_kolichestvo_ekzemplyarov), BookFormField.COPIES) { form.copy(copies = it) }
        Field(form.series, stringResource(R.string.ui_seriya_neobyazatelno), BookFormField.SERIES) { form.copy(series = it) }
        Field(form.description, stringResource(R.string.ui_annotatsiya), BookFormField.DESCRIPTION) { form.copy(description = it) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.ui_prinimat_novye_zayavki), color = c.text)
            Switch(checked = form.accepting, onCheckedChange = { onIntent(CatalogIntent.ChangeForm(form.copy(accepting = it))) }, enabled = !state.actionBusy)
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = { onIntent(CatalogIntent.SaveBook) }, enabled = !state.actionBusy && form.isValid(), modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.actionBusy) stringResource(R.string.ui_sohranyaem) else stringResource(R.string.ui_sohranit_knigu)) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable private fun CoverAfterCreate(state: LibrarianCatalogState, c: CatalogColors, onIntent: (CatalogIntent) -> Unit, onChooseCover: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(if (state.editingId == null) stringResource(R.string.ui_dobavlenie_knigi) else stringResource(R.string.ui_redaktirovanie_knigi), color = c.text, fontSize = BookioTextSize.sectionTitle, fontWeight = BookioFontWeight.bold)
        Spacer(Modifier.height(40.dp))
        Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text(stringResource(R.string.ui_kniga_sohranena), color = c.text, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(12.dp))
                Text(state.coverFailure?.let { stringResource(it) } ?: if (state.coverRefreshRequired) stringResource(R.string.ui_obnovlyaem_kartochku_knigi) else stringResource(R.string.ui_zagruzhaem_oblozhku), color = c.muted)
                if (state.actionBusy) { Spacer(Modifier.height(16.dp)); CircularProgressIndicator(color = c.primary) }
            }
        }
        Spacer(Modifier.weight(1f))
        if (!state.actionBusy) {
            Button(onClick = { onIntent(CatalogIntent.RetryCover) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text(if (state.coverRefreshRequired) stringResource(R.string.ui_obnovit_kartochku) else stringResource(R.string.ui_povtorit_zagruzku)) }
            if (!state.coverRefreshRequired && onChooseCover != null) TextButton(onClick = onChooseCover, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_vybrat_drugoe_izobrazhenie), color = c.accent) }
            TextButton(onClick = { onIntent(CatalogIntent.ContinueWithoutCover) }, modifier = Modifier.fillMaxWidth()) { Text(if (state.coverRefreshRequired || state.editingId != null) stringResource(R.string.ui_prodolzhit) else stringResource(R.string.ui_prodolzhit_bez_oblozhki), color = c.accent) }
        }
        Spacer(Modifier.height(24.dp))
    }
}
