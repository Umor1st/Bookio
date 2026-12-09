package ru.bookio.bookio.presentation.reviews

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.BookDetail
import ru.bookio.bookio.domain.model.BookReview
import ru.bookio.bookio.domain.repository.ReviewError
import ru.bookio.bookio.presentation.ui.theme.*

@Composable
fun ReviewsSection(book: BookDetail, state: ReviewsState, onIntent: (ReviewsIntent) -> Unit, student: Boolean) {
    val c = bookioCatalogColors()
    Surface(color = c.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Оценки и рецензии", color = c.text, fontWeight = BookioFontWeight.bold)
            Spacer(Modifier.height(8.dp))
            Text(if (book.summary.averageRating != null) "★ ${book.summary.averageRating} · Рецензий: ${book.summary.reviewCount}" else "Оценок пока нет", color = c.muted)
            if (student) {
                val own = book.myReview
                if (own != null) {
                    Spacer(Modifier.height(14.dp)); Text("Моя рецензия", color = c.text, fontWeight = BookioFontWeight.medium); Spacer(Modifier.height(8.dp))
                    ReviewBody(own)
                    Row {
                        if (book.canReview) TextButton(onClick = { onIntent(ReviewsIntent.Edit(own)) }, enabled = !state.busy) { Text("Изменить", color = c.accent) }
                        TextButton(onClick = { onIntent(ReviewsIntent.AskDelete) }, enabled = !state.busy) { Text("Удалить", color = BookioColors.error) }
                    }
                } else if (book.canReview) {
                    Spacer(Modifier.height(8.dp)); TextButton(onClick = { onIntent(ReviewsIntent.Edit(null)) }) { Text("Написать рецензию", color = c.accent) }
                } else {
                    Spacer(Modifier.height(8.dp)); Text("Рецензию можно оставить после получения книги в библиотеке.", color = c.muted, fontSize = BookioTextSize.helper)
                }
            }
            Spacer(Modifier.height(12.dp)); Text("Отзывы читателей", color = c.text, fontWeight = BookioFontWeight.medium)
            when {
                state.loading && state.reviews.isEmpty() -> { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(Modifier.size(24.dp), color = c.primary) }
                state.listError != null && state.reviews.isEmpty() -> { Spacer(Modifier.height(8.dp)); Text(reviewError(state.listError), color = c.muted); TextButton(onClick = { onIntent(ReviewsIntent.Reload) }) { Text("Повторить", color = c.accent) } }
                state.reviews.isEmpty() -> { Spacer(Modifier.height(8.dp)); Text("Рецензий пока нет.", color = c.muted) }
                else -> {
                    state.reviews.filterNot { it.id == book.myReview?.id }.forEach { review -> Spacer(Modifier.height(12.dp)); ReviewBody(review) }
                    if (state.reviews.all { it.id == book.myReview?.id }) { Spacer(Modifier.height(8.dp)); Text("Других рецензий пока нет.", color = c.muted) }
                    if (state.listError != null) Text(reviewError(state.listError), color = BookioColors.error)
                    if (state.hasMore) TextButton(onClick = { onIntent(ReviewsIntent.LoadMore) }, enabled = !state.loadingMore) { Text(if (state.loadingMore) "Загрузка…" else if (state.listError != null) "Повторить" else "Показать ещё", color = c.accent) }
                    else if (state.listError != null) TextButton(onClick = { onIntent(ReviewsIntent.Reload) }) { Text("Повторить", color = c.accent) }
                }
            }
        }
    }
    if (state.editing) {
        AlertDialog(onDismissRequest = { onIntent(ReviewsIntent.CloseEditor) }, title = { Text(if (book.myReview == null) "Новая рецензия" else "Изменить рецензию") }, text = {
            Column {
                Text("Ваша оценка", color = c.text)
                Row { (1..5).forEach { value -> TextButton(onClick = { onIntent(ReviewsIntent.Rating(value)) }, enabled = !state.busy, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(42.dp)) { Text(if (value <= state.rating) "★" else "☆", color = c.accent, fontSize = BookioTextSize.title) } } }
                OutlinedTextField(value = state.text, onValueChange = { onIntent(ReviewsIntent.Text(it)) }, label = { Text("Рецензия") }, modifier = Modifier.fillMaxWidth(), minLines = 3, enabled = !state.busy, isError = state.text.isNotBlank() && state.text.trim().codePointCount(0, state.text.trim().length) > 1000, supportingText = { Text("От 1 до 1000 символов") })
                state.actionError?.let { Text(reviewError(it), color = BookioColors.error) }
            }
        }, confirmButton = { TextButton(onClick = { onIntent(ReviewsIntent.Save) }, enabled = state.valid && !state.busy) { Text(if (state.busy) "Сохраняем…" else "Сохранить") } }, dismissButton = { TextButton(onClick = { onIntent(ReviewsIntent.CloseEditor) }, enabled = !state.busy) { Text("Отмена") } })
    }
    if (state.confirmingDelete) {
        AlertDialog(onDismissRequest = { onIntent(ReviewsIntent.CancelDelete) }, title = { Text("Удалить рецензию?") }, text = { Column { Text("Ваша оценка и текст будут удалены."); state.actionError?.let { Text(reviewError(it), color = BookioColors.error) } } }, confirmButton = { TextButton(onClick = { onIntent(ReviewsIntent.Delete) }, enabled = !state.busy) { Text(if (state.busy) "Удаляем…" else "Удалить", color = BookioColors.error) } }, dismissButton = { TextButton(onClick = { onIntent(ReviewsIntent.CancelDelete) }, enabled = !state.busy) { Text("Отмена") } })
    }
}
@Composable private fun ReviewBody(review: BookReview) {
    val c = bookioCatalogColors()
    Surface(color = c.reviewSurface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(review.author, color = c.text, fontWeight = BookioFontWeight.medium, fontSize = BookioTextSize.bodySmall)
            Spacer(Modifier.height(3.dp))
            Text((1..5).joinToString("") { if (it <= review.rating) "★" else "☆" }, color = c.reviewStar, fontSize = BookioTextSize.bodySmall)
            Spacer(Modifier.height(10.dp))
            Text(review.text, color = c.muted, fontSize = BookioTextSize.bodySmall)
        }
    }
}
private fun reviewError(error: ReviewError) = when (error) {
    ReviewError.TEMPORARY_FAILURE -> "Нет связи с сервером. Проверьте подключение и повторите."
    ReviewError.REVIEW_NOT_ALLOWED -> "Оставить рецензию можно после выдачи книги. Обновите карточку."
    ReviewError.INVALID_DATA -> "Проверьте оценку и текст рецензии."
    ReviewError.BOOK_NOT_FOUND -> "Книга недоступна. Обновите карточку."
    ReviewError.INVALID_SESSION -> "Сессия завершена. Войдите снова."
    else -> "Не удалось выполнить действие. Попробуйте ещё раз."
}

@Preview(name = "Рецензия — светлая", showBackground = true, widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Рецензия — тёмная", showBackground = true, widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun ReviewPreview() {
    val now = kotlin.time.Instant.parse("2026-01-01T00:00:00Z")
    val summary = ru.bookio.bookio.domain.model.BookSummary(java.util.UUID(0, 1), "Маленький принц", listOf("Антуан де Сент-Экзюпери"), emptyList(), null, ru.bookio.bookio.domain.model.BookStock(2), true)
    ReviewsSection(BookDetail(summary, "АСТ", 2022, null, null, null, now, now, canReview = true), ReviewsState(editing = true, rating = 4, text = "Хорошая книга"), {}, true)
}

@Preview(name = "Отзывы читателей — светлая", showBackground = true, widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Отзывы читателей — тёмная", showBackground = true, widthDp = 390, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun ReviewCardsPreview() {
    val now = kotlin.time.Instant.parse("2026-01-01T00:00:00Z")
    val id = java.util.UUID(0, 1)
    val summary = ru.bookio.bookio.domain.model.BookSummary(id, "Маленький принц", listOf("Антуан де Сент-Экзюпери"), emptyList(), null, ru.bookio.bookio.domain.model.BookStock(2), true, averageRating = 4.5, reviewCount = 2)
    val reviews = listOf(
        BookReview(java.util.UUID(0, 2), "Мария П.", id, 5, "Очень добрая и глубокая история. Хочется перечитать ещё раз.", now, now),
        BookReview(java.util.UUID(0, 3), "Дмитрий С.", id, 4, "Книга заставляет задуматься о дружбе и ответственности.", now, now),
    )
    ReviewsSection(BookDetail(summary, "АСТ", 2022, null, null, null, now, now), ReviewsState(bookId = id, reviews = reviews), {}, false)
}
