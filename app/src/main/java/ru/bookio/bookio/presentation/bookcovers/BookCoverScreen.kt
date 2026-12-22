package ru.bookio.bookio.presentation.bookcovers

import ru.bookio.bookio.R

import androidx.compose.ui.res.stringResource

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.presentation.ui.theme.*

@Composable
fun BookCoverRoute(bookId: UUID, viewModel: BookCoverViewModel, selectedCover: (Uri) -> SelectedBookCover, onBack: () -> Unit, onSaved: (BookDetail) -> Unit, onSignInRequired: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedUri by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri.toString()
            viewModel.accept(BookCoverIntent.Select(selectedCover(uri)))
        }
    }
    val preview by produceState<Bitmap?>(null, selectedUri) {
        value = selectedUri?.let { source -> withContext(Dispatchers.IO) { runCatching {
            val uri = Uri.parse(source)
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            options.inSampleSize = 1
            while (options.outWidth / options.inSampleSize > 1200 || options.outHeight / options.inSampleSize > 1200) options.inSampleSize *= 2
            options.inJustDecodeBounds = false
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull() } }
    }
    LaunchedEffect(viewModel) { viewModel.effects.collect { when (it) { is BookCoverEffect.Saved -> onSaved(it.book); BookCoverEffect.SignInRequired -> onSignInRequired() } } }
    val close = { viewModel.accept(BookCoverIntent.Reset); onBack() }
    BackHandler { if (!state.busy) close() }
    BookCoverScreen(state, preview, close, onChoose = { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }, onSave = { viewModel.accept(BookCoverIntent.Upload(bookId)) })
}

@Composable
private fun BookCoverScreen(state: BookCoverState, preview: Bitmap?, onBack: () -> Unit, onChoose: () -> Unit, onSave: () -> Unit) {
    val c = bookioCatalogColors()
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding().padding(16.dp)) {
        TextButton(onClick = onBack, enabled = !state.busy) { Text(stringResource(R.string.ui_oblozhka_knigi), color = c.text) }
        Spacer(Modifier.height(24.dp))
        Text(if (state.refreshRequired) stringResource(R.string.ui_obnovlenie_kartochki) else if (state.busy) stringResource(R.string.ui_podgotovka_i_zagruzka) else if (state.selected) stringResource(R.string.ui_izobrazhenie_vybrano) else stringResource(R.string.ui_net_oblozhki), color = c.text, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.sectionTitle)
        Spacer(Modifier.height(16.dp))
        Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(if (state.refreshRequired) stringResource(R.string.ui_oblozhka_zagruzhena) else if (state.busy) stringResource(R.string.ui_obrabatyvaem_izobrazhenie) else if (state.error != null) stringResource(R.string.ui_ne_udalos_zagruzit_oblozhku) else if (state.selected) stringResource(R.string.ui_predprosmotr_oblozhki) else stringResource(R.string.ui_izobrazhenie_ne_vybrano), color = c.text, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(8.dp))
                Text(state.error?.let { stringResource(it) } ?: if (state.busy) stringResource(R.string.ui_pozhaluysta_podozhdite) else if (state.selected) stringResource(R.string.ui_izobrazhenie_s_ustroystva) else stringResource(R.string.ui_vyberite_izobrazhenie_na_ustroystve), color = c.muted)
                if (state.busy) { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(color = c.primary) }
            }
        }
        if (preview != null) { Spacer(Modifier.height(24.dp)); Image(preview.asImageBitmap(), contentDescription = stringResource(R.string.a11y_selected_cover), contentScale = ContentScale.Fit, modifier = Modifier.align(Alignment.CenterHorizontally).height(200.dp).fillMaxWidth()) }
        Spacer(Modifier.weight(1f))
        if (state.selected || state.refreshRequired) Button(onClick = onSave, enabled = !state.busy, colors = ButtonDefaults.buttonColors(containerColor = c.primary), modifier = Modifier.fillMaxWidth()) { Text(if (state.refreshRequired) stringResource(R.string.ui_obnovit_kartochku) else if (state.error != null) stringResource(R.string.ui_povtorit_zagruzku) else stringResource(R.string.ui_sohranit_oblozhku)) }
        if (!state.refreshRequired) TextButton(onClick = onChoose, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(if (state.selected) stringResource(R.string.ui_vybrat_druguyu) else stringResource(R.string.ui_vybrat_na_ustroystve), color = c.accent) }
        Spacer(Modifier.height(24.dp))
    }
}
