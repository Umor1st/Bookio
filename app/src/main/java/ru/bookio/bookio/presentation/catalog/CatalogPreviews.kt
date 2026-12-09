package ru.bookio.bookio.presentation.catalog

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import java.util.UUID
import kotlin.time.Instant
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookStock
import ru.bookio.bookio.domain.model.BookSummary

private val previewBook = BookSummary(UUID(0, 1), "Маленький принц", listOf("Антуан де Сент-Экзюпери"), listOf("Сказка"), null, BookStock(totalCopies = 3), true)
private val previewDetail = BookDetail(previewBook, "АСТ", 2022, null, "История о дружбе и верности.", null, Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"))

private class StudentCatalogPreviewStates : PreviewParameterProvider<StudentCatalogState> {
    override val values = sequenceOf(
        CatalogState(loading = true), CatalogState(), CatalogState(error = "Нет связи с сервером."),
        CatalogState(books = listOf(previewBook), filtersOpen = true), CatalogState(detailOpen = true, detailLoading = true),
        CatalogState(detailOpen = true, detailError = "Не удалось загрузить книгу."), CatalogState(detailOpen = true, detail = previewDetail),
    ).map { it.studentState() }
}
private class LibrarianCatalogPreviewStates : PreviewParameterProvider<LibrarianCatalogState> {
    override val values = sequenceOf(
        CatalogState(loading = true), CatalogState(), CatalogState(error = "Нет связи с сервером."),
        CatalogState(books = listOf(previewBook), filtersOpen = true), CatalogState(detailOpen = true, detail = previewDetail),
        CatalogState(detailOpen = true, detail = previewDetail, archiveConfirmation = true), CatalogState(form = BookForm()),
        CatalogState(form = BookForm(title = "Маленький принц"), editingId = previewBook.id),
        CatalogState(actionError = "Проверьте заполнение полей книги."),
    ).map { it.librarianState() }
}

@Preview(name = "Ученик: состояния — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Ученик: состояния — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun StudentStatesPreview(@PreviewParameter(StudentCatalogPreviewStates::class) state: StudentCatalogState) { CatalogScreen(state, {}, {}) }

@Preview(name = "Библиотекарь: состояния — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Библиотекарь: состояния — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun LibrarianStatesPreview(@PreviewParameter(LibrarianCatalogPreviewStates::class) state: LibrarianCatalogState) { LibrarianCatalogScreen(state, {}, {}) }
