package ru.bookio.bookio.presentation.reservations

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import ru.bookio.bookio.presentation.bookcovers.RemoteCoverImage
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ru.bookio.bookio.domain.model.*
import ru.bookio.bookio.domain.repository.ReservationError
import ru.bookio.bookio.presentation.components.BookioNavigationBar
import ru.bookio.bookio.presentation.ui.theme.*
import ru.bookio.bookio.presentation.reviews.ReviewsEffect
import ru.bookio.bookio.presentation.reviews.ReviewsIntent
import ru.bookio.bookio.presentation.reviews.ReviewsViewModel

@Composable
fun ReservationRoute(viewModel: ReservationViewModel, onBack: () -> Unit, onProfile: () -> Unit, onSignInRequired: () -> Unit, onFavorites: (() -> Unit)? = null, reviewsViewModel: ReviewsViewModel? = null, onCatalog: () -> Unit = onBack) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { when (it) {
            ReservationEffect.Created -> { viewModel.accept(ReservationIntent.Load(ReservationGroup.ACTIVE)) }
            ReservationEffect.SignInRequired -> onSignInRequired()
        } }
    }
    val reviewsState = reviewsViewModel?.state?.collectAsState()?.value
    LaunchedEffect(reviewsViewModel) {
        reviewsViewModel?.effects?.collect { effect -> when (effect) {
            ReviewsEffect.SignInRequired -> onSignInRequired()
            is ReviewsEffect.Updated -> viewModel.accept(ReservationIntent.Load(viewModel.state.value.group))
            is ReviewsEffect.RefreshBook -> Unit
        } }
    }
    if (reviewsState?.confirmingDelete == true) {
        AlertDialog(onDismissRequest = { reviewsViewModel?.accept(ReviewsIntent.CancelDelete) },
            title = { Text("Удалить рецензию?") },
            text = { Column { Text("Ваша оценка и текст будут удалены."); if (reviewsState.actionError != null) Text("Не удалось удалить рецензию. Попробуйте ещё раз.", color = BookioColors.error) } },
            confirmButton = { TextButton(onClick = { reviewsViewModel?.accept(ReviewsIntent.Delete) }, enabled = !reviewsState.busy) { Text(if (reviewsState.busy) "Удаляем…" else "Удалить") } },
            dismissButton = { TextButton(onClick = { reviewsViewModel?.accept(ReviewsIntent.CancelDelete) }, enabled = !reviewsState.busy) { Text("Отмена") } })
    }
    ReservationScreen(state, viewModel::accept, onBack, onProfile, onFavorites, reviewsViewModel?.let { vm -> { id -> vm.accept(ReviewsIntent.OpenBook(id)); vm.accept(ReviewsIntent.AskDelete) } }, onCatalog)
}

@Composable
fun ReservationScreen(state: ReservationState, onIntent: (ReservationIntent) -> Unit, onBack: () -> Unit, onProfile: () -> Unit, onFavorites: (() -> Unit)? = null, onDeleteArchivedReview: ((java.util.UUID) -> Unit)? = null, onCatalog: () -> Unit = onBack) {
    val c = bookioCatalogColors()
    val back = {
        when {
            state.confirmingCancel -> onIntent(ReservationIntent.DismissCancel)
            state.selected != null -> onIntent(ReservationIntent.CloseDetails)
            state.book != null && !state.submitting -> { onIntent(ReservationIntent.CloseCreate); onBack() }
            state.book == null -> onBack()
        }
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding()) {
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(20.dp))
            if (state.book != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("‹", Modifier.clickable(enabled = !state.submitting) { back() }.padding(end = 20.dp), color = c.text, fontSize = BookioTextSize.toolbarTitle)
                    Text("Бронирование", color = c.text, fontSize = BookioTextSize.sectionTitle, fontWeight = BookioFontWeight.bold)
                }
                Spacer(Modifier.height(24.dp))
                if (state.error != null) {
                    Text(if (state.uncertain) "Не удалось получить ответ" else "Не удалось отправить заявку", color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(16.dp))
                    ReservationPanel { Text(reservationError(state.error), color = c.text) }
                } else {
                    ReservationPanel {
                        Text(state.book.title, color = c.text, fontWeight = BookioFontWeight.bold)
                        Spacer(Modifier.height(6.dp))
                        Text(state.book.authors.joinToString(", "), color = c.muted, fontSize = BookioTextSize.bodySmall)
                        Spacer(Modifier.height(22.dp))
                        Text("Доступно для бронирования", color = c.accent, fontSize = BookioTextSize.helper)
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("На какой срок нужна книга?", color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(16.dp))
                    LoanDuration.entries.forEach { duration ->
                        Surface(color = c.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable(enabled = !state.submitting) { onIntent(ReservationIntent.SelectDuration(duration)) }) {
                            Row(Modifier.height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = state.duration == duration, onClick = { onIntent(ReservationIntent.SelectDuration(duration)) }, enabled = !state.submitting, colors = RadioButtonDefaults.colors(selectedColor = c.text))
                                Text("${duration.days} дней", color = c.text)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Окончательный срок подтвердит библиотекарь при одобрении.", color = c.muted, fontSize = BookioTextSize.helper)
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = {
                    if (state.uncertain) { onIntent(ReservationIntent.CloseCreate); onIntent(ReservationIntent.Load(ReservationGroup.ACTIVE)) }
                    else if (state.error != null) { onIntent(ReservationIntent.CloseCreate); onBack() }
                    else onIntent(ReservationIntent.Submit)
                }, enabled = !state.submitting, modifier = Modifier.fillMaxWidth().height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) {
                    Text(if (state.submitting) "Отправляем…" else if (state.uncertain) "Мои бронирования" else if (state.error != null) "Обновить карточку книги" else "Отправить заявку")
                }
                Spacer(Modifier.height(24.dp))
            } else if (state.selected != null) {
                TextButton(onClick = { if (state.confirmingCancel) onIntent(ReservationIntent.DismissCancel) else onIntent(ReservationIntent.CloseDetails) }, enabled = !state.actionBusy) { Text(if (state.confirmingCancel) "‹   Отмена бронирования" else "‹   Моя заявка", color = c.text) }
                Spacer(Modifier.height(24.dp))
                Text(if (state.confirmingCancel) "Отменить заявку?" else statusTitle(state.selected.reservation.status), color = c.text, fontWeight = BookioFontWeight.bold)
                Spacer(Modifier.height(16.dp))
                ReservationPanel {
                    val reservation = state.selected.reservation
                    Text(reservation.book.title, color = c.text, fontWeight = BookioFontWeight.bold)
                    Spacer(Modifier.height(8.dp))
                    Text("Запрошенный срок: ${reservation.requestedDurationDays.days} дней", color = c.muted)
                    reservation.approvedDurationDays?.let { Text("Подтверждённый срок: ${it.days} дней", color = c.muted) }
                    reservation.pickupDeadlineAt?.let { Text("Получить до: ${reservationDate(it)}", color = c.muted) }
                    reservation.issuedAt?.let { Text("Выдана: ${reservationDate(it)}", color = c.muted) }
                    reservation.dueAt?.let { Text("Вернуть до: ${reservationDate(it)}", color = if (reservation.status == ReservationStatus.OVERDUE) BookioColors.error else c.muted) }
                    reservation.closedAt?.let { Text("Завершена: ${reservationDate(it)}", color = c.muted) }
                    reservation.closeReason?.let { Text(closeReasonText(it), color = c.muted) }
                    if (reservation.status == ReservationStatus.OVERDUE) Text("Верните просроченную книгу в библиотеку.", color = BookioColors.error)
                    reservation.rejectionReason?.let { Text("Причина: $it", color = c.muted) }
                    if (state.confirmingCancel) { Spacer(Modifier.height(12.dp)); Text("После отмены резерв будет освобождён.", color = c.muted) }
                }
                state.actionError?.let { error -> Spacer(Modifier.height(12.dp)); Text(if (error == ReservationError.TEMPORARY_FAILURE) "Не удалось получить ответ. Обновите заявку перед повтором." else "Состояние заявки могло измениться. Обновите данные.", color = BookioColors.error) }
                if (state.actionBusy) { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(color = c.primary) }
                Spacer(Modifier.weight(1f))
                if (state.refreshRequired) Button(onClick = { onIntent(ReservationIntent.RefreshSelected) }, enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("Обновить заявку") }
                else if (state.confirmingCancel) Button(onClick = { onIntent(ReservationIntent.ConfirmCancel) }, enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = BookioColors.error)) { Text(if (state.actionBusy) "Выполняется…" else "Отменить бронирование") }
                else if (state.selected.reservation.status in setOf(ReservationStatus.PROCESSING, ReservationStatus.APPROVED)) Button(onClick = { onIntent(ReservationIntent.AskCancel) }, enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("Отменить заявку") }
                Spacer(Modifier.height(24.dp))
            } else {
                Text("Мои бронирования", color = c.text, fontSize = BookioTextSize.screenTitle, fontWeight = BookioFontWeight.bold)
                if (state.created != null) {
                    Spacer(Modifier.height(12.dp))
                    ReservationPanel { Text("Заявка успешно отправлена", color = c.accent) }
                }
                Row(Modifier.fillMaxWidth()) {
                    ReservationGroup.entries.forEach { group -> TextButton(onClick = { onIntent(ReservationIntent.Load(group)) }, enabled = !state.loading) { Text(if (group == ReservationGroup.ACTIVE) "Активные" else "Завершённые", color = if (state.group == group) c.accent else c.muted) } }
                }
                when {
                    state.loading && state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.primary) }
                    state.error != null && state.items.isEmpty() -> Column(Modifier.fillMaxWidth().padding(top = 48.dp)) {
                        ReservationPanel { Text(if (state.error == ReservationError.TEMPORARY_FAILURE) "Не удалось загрузить заявки. Проверьте подключение и повторите попытку." else reservationError(state.error), color = c.text) }
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { onIntent(ReservationIntent.Load(state.group)) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = c.primary)) { Text("Повторить") }
                    }
                    state.items.isEmpty() -> Column(Modifier.padding(top = 48.dp)) { ReservationPanel(minHeight = 220) { Text("Заявок пока нет", color = c.text, fontWeight = BookioFontWeight.bold); Spacer(Modifier.height(20.dp)); Text("Здесь появятся данные, когда они будут доступны.", color = c.muted, fontSize = BookioTextSize.bodySmall) } }
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.items, key = { it.reservation.id }) { item ->
                            Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable { onIntent(ReservationIntent.OpenDetails(item)) }) {
                                Column(Modifier.padding(14.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Заявка от ${item.reservation.createdAt.toString().take(10)}", color = c.muted, fontSize = BookioTextSize.helper)
                                        Column(horizontalAlignment = Alignment.End) {
                                            Surface(color = c.primary.copy(alpha = .35f), shape = RoundedCornerShape(6.dp)) {
                                                Text(statusTitle(item.reservation.status), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = c.accent, fontSize = BookioTextSize.helper)
                                            }
                                            if (item.reservation.status == ReservationStatus.COMPLETED) item.reservation.closeReason?.let {
                                                Text(closeReasonText(it), color = c.muted, fontSize = BookioTextSize.helper)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(verticalAlignment = Alignment.Top) {
                                        RemoteCoverImage(item.reservation.book.coverUrl, item.reservation.book.title, Modifier.width(50.dp).height(72.dp).clip(RoundedCornerShape(5.dp)).background(c.primary)) {}
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(item.reservation.book.title, color = c.text, fontWeight = BookioFontWeight.medium, fontSize = BookioTextSize.bodySmall)
                                            Spacer(Modifier.height(4.dp))
                                            Text(item.reservation.book.authors.joinToString(", "), color = c.muted, fontSize = BookioTextSize.helper)
                                            Spacer(Modifier.height(8.dp))
                                            Text(when (item.reservation.status) {
                                                ReservationStatus.PROCESSING -> "Ожидайте подтверждения"
                                                ReservationStatus.APPROVED -> "Заявка одобрена"
                                                ReservationStatus.ISSUED -> "Книга выдана"
                                                ReservationStatus.OVERDUE -> "Срок возврата истёк"
                                                ReservationStatus.REJECTED -> "Заявка отклонена"
                                                ReservationStatus.COMPLETED -> "Заявка завершена"
                                            }, color = c.accent, fontSize = BookioTextSize.helper)
                                        }
                                    }
                                    if (item.reservation.book.archived && item.hasMyReview && onDeleteArchivedReview != null) {
                                        TextButton(onClick = { onDeleteArchivedReview(item.reservation.bookId) }) { Text("Удалить мою рецензию", color = c.accent) }
                                    }
                                }
                            }
                        }
                        if (state.hasMore) item { TextButton(onClick = { onIntent(ReservationIntent.LoadMore) }, enabled = !state.loading) { Text(if (state.loading) "Загрузка…" else if (state.error != null) "Не удалось загрузить ещё. Повторить" else "Показать ещё", color = c.accent) } }
                    }
                }
            }
        }
        BookioNavigationBar(c,
            onCatalog = { onIntent(ReservationIntent.CloseCreate); onIntent(ReservationIntent.CloseDetails); onCatalog() },
            onProfile = { onIntent(ReservationIntent.CloseCreate); onIntent(ReservationIntent.CloseDetails); onProfile() },
            librarian = false, profileSelected = false,
            onReservations = {
                if (state.book != null) onIntent(ReservationIntent.CloseCreate)
                if (state.selected != null) onIntent(ReservationIntent.CloseDetails)
                onIntent(ReservationIntent.Load(ReservationGroup.ACTIVE))
            }, reservationsSelected = true, enabled = !state.submitting && !state.actionBusy, onFavorites = onFavorites?.let { navigate -> { onIntent(ReservationIntent.CloseCreate); onIntent(ReservationIntent.CloseDetails); navigate() } })
    }
}

internal fun closeReasonText(reason: CloseReason): String = when (reason) {
    CloseReason.RETURNED -> "Книга возвращена"
    CloseReason.CANCELLED_BY_STUDENT -> "Отменено учеником"
    CloseReason.CANCELLED_BY_LIBRARIAN -> "Отменено библиотекарем"
    CloseReason.PICKUP_EXPIRED -> "Истёк срок получения"
}

@Composable private fun ReservationPanel(minHeight: Int = 0, content: @Composable ColumnScope.() -> Unit) {
    val c = bookioCatalogColors()
    Surface(color = c.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.heightIn(min = minHeight.dp).padding(16.dp), content = content) }
}

private fun statusTitle(status: ReservationStatus): String = when (status) {
    ReservationStatus.PROCESSING -> "В обработке"
    ReservationStatus.APPROVED -> "Одобрено"
    ReservationStatus.ISSUED -> "Выдано"
    ReservationStatus.OVERDUE -> "Просрочено"
    ReservationStatus.REJECTED -> "Отклонено"
    ReservationStatus.COMPLETED -> "Завершено"
}
private fun reservationError(error: ReservationError): String = when (error) {
    ReservationError.TEMPORARY_FAILURE -> "Состояние заявки неизвестно. Проверьте свои бронирования перед повторной отправкой."
    ReservationError.ACTIVE_RESERVATION_EXISTS -> "У вас уже есть действующая заявка на эту книгу."
    ReservationError.NO_AVAILABLE_COPIES -> "Свободных экземпляров больше нет. Обновите карточку книги."
    ReservationError.OVERDUE_BLOCK -> "Верните просроченные книги, прежде чем создавать новую заявку."
    ReservationError.BOOK_NOT_ACCEPTING_RESERVATIONS -> "Бронирование этой книги приостановлено."
    ReservationError.INVALID_SESSION -> "Сессия завершена. Войдите снова."
    else -> "Не удалось выполнить действие. Обновите данные и попробуйте ещё раз."
}

@Preview(name = "Бронирования — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Бронирования — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun ReservationsPreview() { ReservationScreen(ReservationState(), {}, {}, {}) }

@Preview(name = "Выбор срока — светлая", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Выбор срока — тёмная", showBackground = true, widthDp = 390, heightDp = 844, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun ReservationCreatePreview() {
    val book = BookSummary(java.util.UUID(0, 1), "Маленький принц", listOf("Антуан де Сент-Экзюпери"), emptyList(), null, BookStock(totalCopies = 2), true)
    ReservationScreen(ReservationState(book = book), {}, {}, {})
}
