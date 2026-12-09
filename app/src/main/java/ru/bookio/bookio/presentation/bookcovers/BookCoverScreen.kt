package ru.bookio.bookio.presentation.bookcovers

import android.content.res.Configuration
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.bookio.bookio.domain.repository.SelectedBookCover
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.presentation.ui.theme.*

@Composable
fun BookCoverRoute(bookId: UUID, viewModel: BookCoverViewModel, selectedCover: (Uri) -> SelectedBookCover, onBack: () -> Unit, onSaved: (BookDetail) -> Unit, onSignInRequired: () -> Unit) {
    val state by viewModel.state.collectAsState()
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
        TextButton(onClick = onBack, enabled = !state.busy) { Text("‹   Обложка книги", color = c.text) }
        Spacer(Modifier.height(24.dp))
        Text(if (state.refreshRequired) "Обновление карточки" else if (state.busy) "Подготовка и загрузка" else if (state.selected) "Изображение выбрано" else "Нет обложки", color = c.text, fontWeight = BookioFontWeight.bold, fontSize = BookioTextSize.sectionTitle)
        Spacer(Modifier.height(16.dp))
        Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(if (state.refreshRequired) "Обложка загружена" else if (state.busy) "Обрабатываем изображение" else if (state.error != null) "Не удалось загрузить обложку" else if (state.selected) "Предпросмотр обложки" else "Изображение не выбрано", color = c.text, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(8.dp))
                Text(state.error ?: if (state.busy) "Пожалуйста, подождите." else if (state.selected) "Изображение с устройства" else "Выберите изображение на устройстве.", color = c.muted)
                if (state.busy) { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(color = c.primary) }
            }
        }
        if (preview != null) { Spacer(Modifier.height(24.dp)); Image(preview.asImageBitmap(), contentDescription = "Выбранная обложка", contentScale = ContentScale.Fit, modifier = Modifier.align(Alignment.CenterHorizontally).height(200.dp).fillMaxWidth()) }
        Spacer(Modifier.weight(1f))
        if (state.selected || state.refreshRequired) Button(onClick = onSave, enabled = !state.busy, colors = ButtonDefaults.buttonColors(containerColor = c.primary), modifier = Modifier.fillMaxWidth()) { Text(if (state.refreshRequired) "Обновить карточку" else if (state.error != null) "Повторить загрузку" else "Сохранить обложку") }
        if (!state.refreshRequired) TextButton(onClick = onChoose, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(if (state.selected) "Выбрать другую" else "Выбрать на устройстве", color = c.accent) }
        Spacer(Modifier.height(24.dp))
    }
}

@Preview(name = "Обложка — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Обложка — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun BookCoverPreview() { BookCoverScreen(BookCoverState(), null, {}, {}, {}) }

@Preview(name = "Обложка — ошибка", showBackground = true, widthDp = 390, heightDp = 844)
@Composable private fun BookCoverErrorPreview() { BookCoverScreen(BookCoverState(selected = true, error = "Нет связи с сервером. Повторите попытку."), null, {}, {}, {}) }

@Preview(name = "Обложка — загрузка", showBackground = true, widthDp = 390, heightDp = 844)
@Composable private fun BookCoverLoadingPreview() { BookCoverScreen(BookCoverState(selected = true, busy = true), null, {}, {}, {}) }
